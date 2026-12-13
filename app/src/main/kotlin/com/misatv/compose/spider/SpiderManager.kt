package com.misatv.compose.spider

import android.app.Application
import android.content.Context
import com.misatv.compose.RuntimeLog
import java.io.File
import java.io.InputStream
import java.lang.reflect.Modifier

/**
 * Owns the lifecycle of the dynamic spider artifact.
 *
 * Aligned with MisaTV upstream SpiderHostPlugin. SAFETY INVARIANTS:
 *  - [prepare] is the ONLY entry point that downloads or loads remote code.
 *  - Every code-loading path first checks [experimentalEnabled]; when false it
 *    returns a failed state without any network or classloader activity.
 *  - A single artifact failure is always captured into state, never thrown to
 *    the app's main path.
 *
 * For WexGuard-style hardened jars the visible dex only contains Init/DexNative
 * proxies plus `*Guard` stubs. The real spider lives in an encrypted asset and
 * is resolved inside the Guard constructor when the shell is initialized. We
 * therefore instantiate the Guard class per site (never call Init.getSpider
 * ourselves), exactly like upstream.
 */
class SpiderManager(
    private val context: Context,
    private val experimentalEnabled: () -> Boolean,
) {
    private val cache = SpiderCache(context)
    private val downloader = SpiderDownloader()
    private val lock = Any()
    /**
     * 加固壳 native 解包一旦崩溃（SIGSEGV / SIGABRT），Java 层来不及写日志进程就没了。
     * 加载前落盘标记、成功后清除；下次启动看到标记就跳过自动加载，避免闪退循环。
     */
    private val shellPendingMarker = File(context.applicationContext.filesDir, "spider_shell_pending")

    @Volatile
    private var state: SpiderStateInfo = idleState()
    /** v153：当前已登录网盘 Cookie 快照，供 init(Context, ext) 注入（对齐上游 driveTokens）。 */
    @Volatile
    private var driveTokens: Map<String, String> = emptyMap()
    @Volatile
    private var loader: ClassLoader? = null
    @Volatile
    private var instance: Spider? = null
    @Volatile
    private var currentMd5: String? = null
    @Volatile
    private var disabled: Boolean = false
    @Volatile
    private var lastArtifact: SpiderArtifact? = null
    @Volatile
    private var shellJar: File? = null
    @Volatile
    private var shellReady = false
    /** 同一 md5 的壳正在解包中：native Init.init/System.load 绝不能并发执行，
     *  多入口（冷启动 ensureSpider / afterImport / loadHome / home）同时解包会 SIGSEGV 闪退。 */
    private var preparingMd5: String? = null
    /**
     * 对齐上游 SpiderHostPlugin.initializedShells（第 884 行）：Init.init(Application) 会触发
     * DexNative.<clinit> 释放 ARM .so 并 System.load，再由 native 解密 .guard。
     * 对同一个 ClassLoader 重复 System.load 同一份 .so / 重复 Init.init，是 native SIGSEGV
     * 的经典诱因。这里记录「已成功跑过 Init.init 的那个 loader」，命中就直接复用、绝不二次解包。
     * 进程被 native 打死时随进程一起清空；Java 层失败时移除以允许重试。
     */
    @Volatile
    private var initializedShellLoader: ClassLoader? = null

    /**
     * Guard instances and their classes, keyed by site api class name.
     * v93: HashMap -> ConcurrentHashMap。call() 移除全局锁后，89 个搜索源并发地
     * 创建/读取各自的 Guard；普通 HashMap 并发写会破坏内部结构，必须换成并发容器。
     */
    private val guards = java.util.concurrent.ConcurrentHashMap<String, GuardHolder>()
    /**
     * v97 闪退根治：Guard 构造会调用加固壳 native `Init.getSpider(类名)` 解包真实 spider，
     * 该 native 解密缓冲区在同一进程内**不是线程安全的**。v93 移除全局锁后，89 个搜索源
     * 在同一毫秒并发构造 Guard（日志铁证：12:20:09 约 40ms 内密集出现 30+「已解析 Guard 类」），
     * 并发 native 解包触发 SIGSEGV——Java 层来不及写堆栈、进程直接重启（两次「应用启动」之间
     * 无任何异常）。上游 Flutter 用 isolate **跨进程** 并发（每进程独立 native 状态），我们把
     * 并发搬进同一进程才有此问题。用这把专用小锁只串行化「构造」阶段（每个几毫秒，89 个
     * 总计 <1s，不影响提速），dispatch(各 spider 独立 OkHttp 请求)仍全并发。
     */
    private val guardInitLock = Any()
    @Volatile
    private var activeHolder: GuardHolder? = null

    private class GuardHolder(val instance: Any, val clazz: Class<*>)

    /**
     * v28 ANR 根因修复：绝不能用 synchronized(lock) 读状态。
     * lock 在 prepare() 里被加固壳 Init.init 的 native 解包持有 7~16 秒，
     * 主线程 loadHome -> spiderReady -> getState() 一旦抢这把锁就会阻塞 >5 秒，
     * 触发系统 ANR "Input dispatching timed out" 并杀进程——这就是用户看到的"闪退"，
     * 与 native SIGSEGV 无关（实测 logcat: Killing ... after error: Input dispatching timed out）。
     * state 是 @Volatile，读单个引用天然线程安全，无需加锁。
     */
    fun getState(): SpiderStateInfo = state

    /** 本进程只判定一次崩溃屏蔽，避免多处查询各自消费标记造成状态漂移。 */
    @Volatile
    private var shellBlockChecked = false
    @Volatile
    private var shellBlockedThisLaunch = false

    /**
     * 上次冷启动加载加固壳是否留下了未清除的崩溃标记。
     *
     * v25 关键修正：native 解包在这台设备上是「高概率」崩溃（同一份 jar 有时 16s
     * 成功、有时 8s 崩）。v23/v24 的「单次屏蔽后自动重试」会形成
     *   自动加载 -> native 崩溃 -> 重启 -> 自动加载 -> 再崩
     * 的闪退死循环。改为按崩溃次数递增的退避：
     *   loading 残留 -> 计数+1、屏蔽本次、写 blocked(N)
     *   blocked(N)   -> N>=2 时继续屏蔽（不再自动重试），N<2 放行一次
     * 用户手动点「加载」/「重试」才清计数重新尝试，主动权交给用户，App 绝不再
     * 自己反复把进程打挂。
     */
    fun shellAutoLoadBlocked(): Boolean {
        if (shellBlockChecked) return shellBlockedThisLaunch
        shellBlockChecked = true
        val marker = shellPendingMarker
        if (!marker.exists()) {
            shellBlockedThisLaunch = false
            return false
        }
        val value = runCatching { marker.readText().trim() }.getOrDefault("")
        // 标记格式："loading:N"（上次 prepare 未走完=native 崩溃残留）或 "blocked:N"（已屏蔽）。
        val crashes = value.substringAfter(':').toIntOrNull() ?: 1
        val wasBlocked = value.startsWith("blocked")
        shellBlockedThisLaunch = when {
            !wasBlocked -> {
                // 首次发现 native 崩溃残留：清缓存、屏蔽本次，改写成 blocked:N。
                clearNativeCache()
                RuntimeLog.warn("Spider", "检测到加固壳 native 崩溃残留（第 $crashes 次），本次跳过自动加载")
                runCatching { marker.writeText("blocked:$crashes\n") }
                true
            }
            crashes >= AUTO_LOAD_MAX_CRASHES -> {
                // 连续崩溃已达上限：持续屏蔽，彻底切断「崩溃→重启→自动加载」死循环。
                RuntimeLog.warn("Spider", "加固壳已连续崩溃 $crashes 次（≥$AUTO_LOAD_MAX_CRASHES），停止自动加载；显示缓存，请手动重试或换源")
                true
            }
            else -> {
                // 未达上限：给一次自动重试机会，删标记让它重新走 loading:N+1 计数。
                runCatching { marker.delete() }
                false
            }
        }
        return shellBlockedThisLaunch
    }

    /** 删除 native 解包衍生的缓存目录（保留 jar 本体，避免重新下载）。 */
    private fun clearNativeCache() {
        for (name in arrayOf("guard_assets", "spider_dex")) {
            runCatching {
                val dir = File(context.applicationContext.cacheDir, name)
                if (dir.exists()) dir.deleteRecursively()
            }
        }
        runCatching {
            val dir = File(context.applicationContext.codeCacheDir, "spider_dex")
            if (dir.exists()) dir.deleteRecursively()
        }
    }

    /** 用户在设置里手动点「加载 JAR」时解除屏蔽，允许再试一次。 */
    fun clearShellAutoLoadBlock() {
        shellBlockChecked = true
        shellBlockedThisLaunch = false
        runCatching { if (shellPendingMarker.exists()) shellPendingMarker.delete() }
    }

    private fun markShellLoading() {
        runCatching {
            // 读取上一次崩溃计数并 +1：本次若正常完成会被 clear 删除归零；
            // 若在 native 阶段崩溃，这个递增计数会残留，供 shellAutoLoadBlocked 退避判断。
            val prev = runCatching { shellPendingMarker.readText().trim().substringAfter(':').toIntOrNull() }.getOrNull() ?: 0
            shellPendingMarker.writeText("loading:${prev + 1}\n")
        }
    }

    /**
     * 网盘凭据变更后调用：把 Cookie 写进加固壳读取的 SharedPreferences/文件，
     * 并清空已缓存的 Guard 实例——加固壳只在 init(Context, ext) 时读一次 Cookie，
     * 不清空的话新 Cookie 要等下次冷启动才生效（对齐上游 resetSpiders）。
     */
    fun syncDrive(cookies: Map<String, String>, seed: Map<String, String> = emptyMap()) {
        synchronized(lock) {
            driveTokens = cookies.mapNotNull { (k, v) ->
                val key = k.trim().lowercase()
                val value = v.trim()
                if (key.isEmpty() || value.isEmpty()) null else key to value
            }.toMap()
            DriveCookieSync.sync(context, cookies, seed)
            guards.clear()
            activeHolder = null
            RuntimeLog.log("Drive", "凭据已同步，Guard 实例已重建（下次取链使用新 Cookie）")
        }
    }

    /**
     * Explicit preparation. Called only from a user-initiated action in Flutter.
     * Never invoked from app startup or background refresh.
     */
    fun prepare(info: SpiderArtifactInfo): SpiderStateInfo {
        synchronized(lock) {
            if (disabled) {
                state = state.copy(status = STATUS_DISABLED, errorMessage = "Spider 源已被禁用")
                return state
            }
            if (!experimentalEnabled()) {
                state = state.copy(
                    status = STATUS_FAILED,
                    errorMessage = "实验功能未开启：请先在设置中手动开启远程 spider 加载",
                )
                return state
            }

            val artifact = SpiderArtifact.parse(info.token)
            if (artifact == null || artifact.url.isEmpty()) {
                state = state.copy(status = STATUS_FAILED, errorMessage = "spider 地址无效")
                RuntimeLog.warn("Spider", "prepare: spider 地址无效 token=${info.token.take(120)}")
                return state
            }
            lastArtifact = artifact
            RuntimeLog.log("Spider", "prepare 开始 url=${artifact.url.take(160)} md5=${artifact.md5 ?: "-"} name=${artifact.name ?: "-"}")

            try {
                // MD5 unchanged && loader already created -> reuse, no download.
                // v27 loader 复用：同一进程、同一 jar 直接复用已 Init 过的 ClassLoader，
                // 不再下载、不再 extractShellAssets、不再 System.load。
                if (artifact.md5 != null && artifact.md5 == currentMd5 && loader != null) {
                    RuntimeLog.log("Spider", "复用已就绪的 ClassLoader（md5 未变，跳过 native 解包）md5=$currentMd5")
                    state = state.copy(
                        status = STATUS_READY,
                        errorMessage = null,
                        cached = true,
                    )
                    return state
                }

                state = state.copy(
                    status = STATUS_DOWNLOADING,
                    errorMessage = null,
                    url = artifact.url,
                    md5 = artifact.md5 ?: "",
                )

                val file = resolveFile(artifact)
                state = state.copy(status = STATUS_VERIFYING)

                if (artifact.md5 != null) {
                    val actual = cache.md5(file)
                    if (!actual.equals(artifact.md5!!, ignoreCase = true)) {
                        throw SpiderLoadException("MD5 校验失败: expected=${artifact.md5}, actual=$actual")
                    }
                }

                state = state.copy(status = STATUS_LOADING)
                releaseLoader()

                val jars = listOf(file)
                val assetsDir = File(context.applicationContext.cacheDir, "guard_assets/${file.absolutePath.hashCode()}").apply { mkdirs() }
                extractShellAssets(file, assetsDir, ::makeReadOnly)
                // 对齐上游用 codeCacheDir 放 dexopt 产物：cacheDir 在低存储设备上
                // 可能被系统清理导致 odex 与 so 版本错配，诱发 native 加载失败。
                val optimizedDir = File(context.applicationContext.codeCacheDir, "spider_dex").apply { mkdirs() }

                val isShell = runCatching { ZipFileProbe.hasClass(file, SHELL_INIT_CLASS) }.getOrDefault(false)
                RuntimeLog.log("Spider", "JAR 就绪 file=${file.name} size=${file.length()} isShell=$isShell md5actual=${cache.md5(file)}")
                // 与上游 SpiderHostPlugin 对齐：把 assets 目录作为 native library 搜索路径。
                // WexGuard 的 Init.init -> DexNative.<clinit> 会 System.load 解出的 so，
                // 部分 ROM 上仅靠 TCCL + getResourceAsStream 不够，必须能按库名找到文件。
                val newLoader: ClassLoader = if (isShell) {
                    ShellSpiderClassLoader(
                        file.absolutePath,
                        optimizedDir.absolutePath,
                        assetsDir.absolutePath,
                        context.classLoader,
                        jars,
                    )
                } else {
                    dalvik.system.DexClassLoader(
                        file.absolutePath,
                        optimizedDir.absolutePath,
                        assetsDir.absolutePath,
                        context.classLoader,
                    )
                }

                // Initialize the hardened shell (Init.init(Application)) while the
                // thread context classloader points at the jar, so DexNative can
                // read assets/wexguard_v8.so and System.load the ARM lib.
                // 先落崩溃标记：native 解包若把进程打死，下次启动据此跳过自动加载。
                markShellLoading()
                val prevTccl = Thread.currentThread().contextClassLoader
                Thread.currentThread().contextClassLoader = newLoader
                try {
                    if (isShell) initShell(newLoader)
                } finally {
                    Thread.currentThread().contextClassLoader = prevTccl
                }

                loader = newLoader
                shellJar = file
                shellReady = isShell
                currentMd5 = artifact.md5
                // Non-shell jars resolved eagerly; shell guards are created per site.
                instance = if (!isShell) instantiate(newLoader, artifact, file) else null
                // 走到这里说明 native 解包与实例化都活着，解除闪退保护。
                clearShellAutoLoadBlock()
                // 加固壳 playerContent 可能返回 127.0.0.1/.../proxy 回放地址，必须先有
                // 进程内宿主代理承接它，否则播放器拿到的是壳已退出的旧端口 -> Source error。
                LocalSpiderProxy.start { params -> proxyRequest(params) }
                RuntimeLog.log("Spider", "prepare 成功 isShell=$isShell proxyPort=${LocalSpiderProxy.port()}")
                state = state.copy(
                    status = STATUS_READY,
                    errorMessage = null,
                    cached = true,
                )
                return state
            } catch (e: Throwable) {
                // Java/Kotlin 异常是可恢复的，不能让它变成永久屏蔽。
                clearShellAutoLoadBlock()
                releaseLoader()
                val message = errorChain(e)
                RuntimeLog.error("Spider", "prepare 失败", e)
                state = state.copy(status = STATUS_FAILED, errorMessage = message)
                return state
            }
        }
    }

    /** Initialize the WexGuard shell: find an init(...) overload and invoke it once. */
    private fun initShell(loader: ClassLoader) {
        // v27 去重：对齐上游 initializedShells —— 同一个 loader 只允许跑一次 Init.init。
        // 重复 System.load 同一份 ARM .so / 重复 native 初始化是 SIGSEGV 的经典诱因；
        // 冷启动自动加载 + home/导入多入口都汇到这里，命中即直接返回，绝不二次解包。
        if (initializedShellLoader === loader) {
            RuntimeLog.log("Spider", "Init.init 已在该 loader 执行过，跳过重复 native 解包（去重生效）")
            return
        }
        val initCls = Class.forName(SHELL_INIT_CLASS, false, loader)
        val methods = initCls.declaredMethods.filter { it.name == "init" }
        val target = methods.firstOrNull { m ->
            val ps = m.parameterTypes
            ps.size == 1 && ps[0].isAssignableFrom(Application::class.java)
        } ?: methods.firstOrNull { it.parameterTypes.isEmpty() }
            ?: methods.firstOrNull { it.parameterTypes.size == 1 && it.parameterTypes[0] == Context::class.java }
            ?: return // Init exists but no usable init: treat as plain jar.

        val app = applicationObject()
        target.isAccessible = true
        // Java 层失败要清掉去重标记，允许下一次重试；native 崩溃会直接杀进程，标记随进程消失。
        try {
            if (target.parameterTypes.isEmpty()) {
                if (Modifier.isStatic(target.modifiers)) target.invoke(null) else {
                    val holder = initCls.getDeclaredConstructor().newInstance()
                    target.invoke(holder)
                }
            } else {
                val arg: Any = if (target.parameterTypes[0].isAssignableFrom(Application::class.java)) {
                    app ?: throw SpiderLoadException("无法取得 Application（加固壳 Init.init 需要它）")
                } else {
                    context.applicationContext
                }
                if (Modifier.isStatic(target.modifiers)) target.invoke(null, arg) else {
                    val holder = initCls.getDeclaredConstructor().newInstance()
                    target.invoke(holder, arg)
                }
            }
            initializedShellLoader = loader
            RuntimeLog.log("Spider", "Init.init 成功，已登记去重标记（本进程不再重复解包）")
        } catch (t: Throwable) {
            initializedShellLoader = null
            throw t
        }
    }

    /** Flutter's applicationContext is usually the Application itself. */
    private fun applicationObject(): Application? {
        (context.applicationContext as? Application)?.let { return it }
        var c: Context? = context
        val seen = HashSet<Context>()
        while (c != null && seen.add(c)) {
            (c as? Application)?.let { return it }
            (c.applicationContext as? Application)?.let { return it }
            c = (c as? android.content.ContextWrapper)?.baseContext
        }
        for (spec in arrayOf(
            "android.app.ActivityThread" to "currentApplication",
            "android.app.AppGlobals" to "getInitialApplication",
        )) {
            try {
                val cls = Class.forName(spec.first)
                val m = cls.getDeclaredMethod(spec.second).apply { isAccessible = true }
                (m.invoke(null) as? Application)?.let { return it }
            } catch (_: Throwable) {
            }
        }
        return null
    }

    fun retry(): SpiderStateInfo {
        val artifact = lastArtifact ?: run {
            state = state.copy(status = STATUS_FAILED, errorMessage = "没有可重试的 spider")
            return state
        }
        return prepare(
            SpiderArtifactInfo(
                url = artifact.url,
                md5 = artifact.md5,
                name = artifact.name,
                token = artifact.token,
            ),
        )
    }

    fun clearCache(): SpiderStateInfo {
        synchronized(lock) {
            releaseLoader()
            cache.clear()
            currentMd5 = null
            lastArtifact = null
            state = idleState()
            return state
        }
    }

    fun setDisabled(value: Boolean): SpiderStateInfo {
        synchronized(lock) {
            disabled = value
            if (value) releaseLoader()
            state = state.copy(
                status = if (value) STATUS_DISABLED else STATUS_IDLE,
                disabled = value,
            )
            return state
        }
    }

    /**
     * v93 搜索提速核心修复：移除整个 synchronized(lock)。
     *
     * 日志铁证：89 个搜索源虽在 Repository 里用 async 并发发起，但每个 `call` 都卡在
     * 这把全局锁上，实际严格串行——一个 110 秒坏源（WexAiJuXiaFanGuard）把整轮搜索
     * 拖到 2 分半，35s 硬预算因锁内线程无法取消而完全失效。这与上游
     * search_service.dart「CMS 16 worker + spider 32 并发、全源同时发出」完全相悖。
     *
     * 线程安全依据：
     *  - loader/state/guards 均为 @Volatile 或 ConcurrentHashMap，读无需锁；
     *  - prepare() 仍持有 lock 串行执行 native 解包（同一时刻只解包一次），
     *    call() 只读 volatile loader，不会与解包产生数据竞争；
     *  - Guard 实例按站点 bare 名缓存，computeIfAbsent 保证并发创建唯一；
     *  - activeHolder 仅用于本地取流代理（proxyRequest），搜索期并发写无害，
     *    播放取链是单源调用，读到的一定是该源刚设置的 holder。
     */
    fun call(method: String, siteContext: SpiderContext, extra: Map<String, String>): SpiderCallResult {
        if (!experimentalEnabled()) {
            return errorResult("实验功能未开启，禁止执行远程 spider")
        }
        if (disabled) return errorResult("Spider 源已被禁用")
        val activeLoader = loader ?: return errorResult("Spider 尚未加载")
        RuntimeLog.log("Spider", "call method=$method api=${siteContext.api.orEmpty().take(120)} tid=${extra["tid"]} page=${extra["page"]} shellReady=$shellReady")

        // Resolve the spider for this site.
        val target: Any
        val guardClass: Class<*>
        if (shellReady) {
            val apiRaw = siteContext.api.orEmpty()
            val bare = apiRaw.removePrefix("csp_").trim()
            if (bare.isEmpty()) return errorResult("站点缺少 spider 类名(api)")
            // 关键：加固壳 DEX 里的 stub 类全名是 com.github.catvod.spider.XxxGuard，
            // 订阅 api 只写 csp_XxxGuard。DexClassLoader 不会解析简单类名，
            // 直接 Class.forName("NewDouBanGuard") 必然 ClassNotFoundException。
            // 必须补全 com.github.catvod.spider. 包名（TVBox/猫影视通用契约）。
            val classCandidates = buildList {
                if (bare.contains('.')) add(bare)          // api 已经是全限定名
                add("com.github.catvod.spider.$bare")      // 标准 TVBox 包
                add(bare)                                   // 兜底：默认包
            }.distinct()
            // 壳 stub 的构造函数会调用 Init.getSpider(类名) 拿真实实现，解包失败时
            // native 层直接抛 RuntimeException(类名)（例如 "NewDouBanGuard"）。
            // 这里必须兜住，否则裸异常会冒到 UI 上，只剩一个莫名其妙的类名。
            // v97：先无锁快读，命中直接返回（绝大多数 call 都走这里，不抢锁）。
            val holder = guards[bare] ?: try {
                // 未命中才进专用锁串行构造——native Init.getSpider 解包不可并发。
                synchronized(guardInitLock) {
                    guards[bare] ?: guards.computeIfAbsent(bare) {
                        val prevTccl = Thread.currentThread().contextClassLoader
                        Thread.currentThread().contextClassLoader = activeLoader
                        try {
                            var resolved: Class<*>? = null
                            var firstError: Throwable? = null
                            for (candidate in classCandidates) {
                                try {
                                    // loadClass 不触发初始化，避免候选试探时执行 stub 的 <clinit>。
                                    resolved = activeLoader.loadClass(candidate)
                                    break
                                } catch (e: Throwable) {
                                    if (firstError == null) firstError = e
                                }
                            }
                            val clazz = resolved ?: throw (firstError ?: ClassNotFoundException(bare))
                            RuntimeLog.log("Spider", "已解析 Guard 类 api=$apiRaw -> ${clazz.name}")
                            val obj = clazz.getDeclaredConstructor().newInstance()
                            // init(Context, ext) — shell spiders read cookies from ext.
                            // v153：对齐上游 enrichSpiderExt + Cloud-drive 通道，先按当前
                            // 登录态写 fty 系凭据文件，再把 provider Cookie 注入 ext JSON。
                            val tokens = driveTokens
                            DriveCookieSync.syncCloudDrive(context, tokens, siteContext.ext)
                            val enrichedExt = DriveCookieSync.enrichExt(siteContext.ext, tokens)
                            try {
                                clazz.getMethod("init", Context::class.java, String::class.java)
                                    .invoke(obj, context.applicationContext, enrichedExt)
                            } catch (_: NoSuchMethodException) {
                                try {
                                    clazz.getMethod("init", Context::class.java)
                                        .invoke(obj, context.applicationContext)
                                } catch (_: NoSuchMethodException) {
                                }
                            }
                            // 与上游对齐：可选 initApi(SpiderApi)，加固壳真实实现会用它
                            // 查询本地代理地址/端口，缺失时部分站点的 category 会失败。
                            try {
                                val apiCls = Class.forName("com.github.catvod.crawler.SpiderApi", true, activeLoader)
                                val api = apiCls.getDeclaredConstructor().newInstance()
                                clazz.getMethod("initApi", apiCls).invoke(obj, api)
                            } catch (_: Throwable) {
                            }
                            GuardHolder(obj, clazz)
                        } finally {
                            Thread.currentThread().contextClassLoader = prevTccl
                        }
                    }
                }
            } catch (e: Throwable) {
                guards.remove(bare)
                RuntimeLog.error("Spider", "Guard 实例化/调用失败 api=$apiRaw", e)
                return SpiderCallResult(data = null, errorMessage = errorChain(e))
            }
            target = holder.instance
            guardClass = holder.clazz
            // v93: activeHolder 仅供本地取流代理(proxyRequest)定位 spider。
            // 搜索/首页/分类并发 call 不再覆盖它，否则并发搜索会把播放代理目标
            // 改成最后一个搜索源，导致播放分片代理调用错 spider。只认 play 取链。
            if (method == "play") activeHolder = holder
        } else {
            if (method == "play") activeHolder = null
            val local = instance ?: return errorResult("Spider 尚未加载")
            // Wrap the local Spider in a reflective adapter so both paths share
            // the same method-dispatch code below.
            return invokeLocal(local, method, siteContext, extra)
        }

        val params = siteContext.toParams(extra)
        val prevTccl = Thread.currentThread().contextClassLoader
        Thread.currentThread().contextClassLoader = activeLoader
        try {
            val result = dispatch(guardClass, target, method, params)
            // 把壳返回的 127.0.0.1:<壳端口>/proxy... 改写到本进程代理端口。
            // 壳自身的 /chunk 多线程分片地址保持原样（上游同口径）。
            val rewritten = result.copy(data = LocalSpiderProxy.rewrite(result.data))
            RuntimeLog.log("Spider", "call 结果 method=$method class=${guardClass.name} dataLen=${rewritten.data?.length ?: -1} error=${rewritten.errorMessage ?: "-"}".take(300))
            return rewritten
        } catch (e: Throwable) {
            RuntimeLog.error("Spider", "call 分发失败 method=$method class=${guardClass.name}", e)
            return SpiderCallResult(data = null, errorMessage = errorChain(e))
        } finally {
            Thread.currentThread().contextClassLoader = prevTccl
        }
    }

    /**
     * 进程内宿主代理：把 /proxy?do=... 转给加固壳的 proxy(Map)。
     * 与上游一致：带 do 参数优先查全局 com.github.catvod.spider.Proxy，
     * 否则先查蜘蛛实例的 proxy/proxyLocal；返回 Object[]{status, contentType, body, headers}。
     */
    private fun proxyRequest(params: Map<String, String>): SpiderProxyResponse {
        val active = loader
        val holder = activeHolder
        val spider = holder?.instance ?: instance
        val clazz = holder?.clazz ?: spider?.javaClass
        if (active == null || spider == null || clazz == null) {
            return SpiderProxyResponse(
                500, "text/plain; charset=utf-8",
                "spider not loaded".toByteArray(Charsets.UTF_8), null, emptyMap(),
            )
        }
        val prev = Thread.currentThread().contextClassLoader
        Thread.currentThread().contextClassLoader = active
        try {
            fun globalProxy(): Any? = runCatching {
                Class.forName("com.github.catvod.spider.Proxy", true, active)
                    .getMethod("proxy", Map::class.java)
                    .invoke(null, params)
            }.getOrNull()

            fun spiderProxy(): Any? {
                var result = runCatching {
                    clazz.getMethod("proxy", Map::class.java).invoke(spider, params)
                }.getOrNull()
                if (result == null) {
                    result = runCatching {
                        clazz.getMethod("proxyLocal", Map::class.java).invoke(spider, params)
                    }.getOrNull()
                }
                return result
            }

            val returned = if (params.containsKey("do")) globalProxy() ?: spiderProxy()
            else spiderProxy() ?: globalProxy()
            val array = returned as? Array<*>
                ?: return SpiderProxyResponse(
                    500, "text/plain; charset=utf-8",
                    "bad proxy return".toByteArray(Charsets.UTF_8), null, emptyMap(),
                )
            val status = (array.getOrNull(0) as? Number)?.toInt() ?: 200
            val contentType = (array.getOrNull(1) as? String)?.takeIf { it.isNotBlank() }
            val headers = LinkedHashMap<String, String>()
            (array.getOrNull(3) as? Map<*, *>)?.forEach { (key, value) ->
                val k = key?.toString()?.trim()
                val v = value?.toString()?.trim()
                if (!k.isNullOrEmpty() && v != null) headers[k] = v
            }
            return when (val body = array.getOrNull(2)) {
                is InputStream -> SpiderProxyResponse(status, contentType, null, body, headers)
                is ByteArray -> SpiderProxyResponse(status, contentType, body, null, headers)
                is String -> SpiderProxyResponse(status, contentType, body.toByteArray(Charsets.UTF_8), null, headers)
                else -> SpiderProxyResponse(status, contentType, ByteArray(0), null, headers)
            }
        } catch (t: Throwable) {
            RuntimeLog.warn("SpiderProxy", "代理调用失败：${errorChain(t)}")
            return SpiderProxyResponse(
                500, "text/plain; charset=utf-8",
                errorChain(t).toByteArray(Charsets.UTF_8), null, emptyMap(),
            )
        } finally {
            Thread.currentThread().contextClassLoader = prev
        }
    }

    private fun invokeLocal(
        local: Spider,
        method: String,
        siteContext: SpiderContext,
        extra: Map<String, String>,
    ): SpiderCallResult {
        val params = siteContext.toParams(extra)
        return try {
            val json = when (method) {
                "home" -> local.home(params)
                "category" -> local.category(params)
                "search" -> local.search(params)
                "detail" -> local.detail(params)
                "play" -> local.play(params)
                "action" -> local.action(params["action"].orEmpty())
                else -> throw SpiderLoadException("未知 spider 方法: $method")
            }
            SpiderCallResult(data = LocalSpiderProxy.rewrite(json), errorMessage = null)
        } catch (e: Throwable) {
            SpiderCallResult(data = null, errorMessage = errorChain(e))
        }
    }

    /** Reflective dispatch aligning with MisaTV upstream / SpiderHost.java. */
    private fun dispatch(
        clazz: Class<*>,
        target: Any,
        method: String,
        params: Map<String, String>,
    ): SpiderCallResult {
        fun str(name: String, types: Array<Class<*>>, args: Array<Any?>): String {
            val m = clazz.getMethod(name, *types)
            m.isAccessible = true
            return m.invoke(target, *args) as? String ?: ""
        }
        val bool: Class<*> = java.lang.Boolean.TYPE
        val S = String::class.java
        val data = when (method) {
            "home" -> runCatching {
                str("homeContent", arrayOf(bool), arrayOf(true))
            }.getOrElse { str("homeVideoContent", emptyArray(), emptyArray()) }
            "category" -> {
                val tid = params["tid"] ?: "1"
                val page = params["page"] ?: "1"
                val raw = params["filter"].orEmpty()
                val extend = LinkedHashMap<String, String>()
                if (raw.contains('=')) {
                    raw.split('&').forEach { part ->
                        val pair = part.split('=', limit = 2)
                        if (pair.size == 2) extend[pair[0]] = pair[1]
                    }
                }
                str(
                    "categoryContent", arrayOf(S, S, bool, HashMap::class.java),
                    arrayOf(tid, page, true, extend),
                )
            }
            "search" -> {
                val keyword = params["keyword"].orEmpty()
                val page = params["page"] ?: "1"
                runCatching {
                    str("searchContent", arrayOf(S, bool, S), arrayOf(keyword, false, page))
                }.getOrElse {
                    str("searchContent", arrayOf(S, bool), arrayOf(keyword, false))
                }
            }
            "detail" -> {
                val id = params["id"].orEmpty()
                runCatching {
                    str("detailContent", arrayOf(List::class.java), arrayOf(listOf(id)))
                }.getOrElse { str("detailContent", arrayOf(S), arrayOf(id)) }
            }
            "play" -> {
                val flag = params["flag"].orEmpty()
                val id = params["id"].orEmpty()
                runCatching {
                    str("playerContent", arrayOf(S, S, List::class.java),
                        arrayOf(flag, id, emptyList<String>()))
                }.getOrElse {
                    str("playerContent", arrayOf(S, S), arrayOf(flag, id))
                }
            }
            // v127：TVBox/FongMi 的 action(String) —— 加固壳配置中心、网盘扫码登录。
            // 原生 Android 对话框由蜘蛛自己弹；这里只取它返回的 web/msg 文本。
            "action" -> runCatching {
                str("action", arrayOf(S), arrayOf(params["action"].orEmpty()))
            }.getOrDefault("")
            else -> throw SpiderLoadException("未知 spider 方法: $method")
        }
        return SpiderCallResult(data = data, errorMessage = null)
    }

    private fun resolveFile(artifact: SpiderArtifact): File {
        val file = cache.validCached(artifact) ?: run {
            val downloaded = downloader.download(
                artifact.url,
                File(context.applicationContext.cacheDir, "spider_dl").apply { mkdirs() },
            )
            cache.install(artifact, downloaded)
        }
        cache.makeReadOnly(file)
        return file
    }

    private fun makeReadOnly(file: File): Boolean {
        if (!file.exists()) return false
        if (file.canWrite()) file.setReadOnly()
        if (file.canWrite()) {
            try {
                Runtime.getRuntime().exec(arrayOf("/system/bin/chmod", "444", file.absolutePath)).waitFor()
            } catch (_: Throwable) {
            }
        }
        return !file.canWrite()
    }

    private fun instantiate(loader: ClassLoader, artifact: SpiderArtifact, file: File): Spider {
        val candidates = mutableListOf<String>()
        artifact.name?.takeIf { it.contains('.') }?.let { candidates.add(it) }
        candidates.add("com.misatv.compose.spider.SpiderImpl")
        candidates.add("com.github.catvod.spider.${artifact.name ?: ""}")

        for (className in candidates) {
            if (className.endsWith('.')) continue
            try {
                val clazz = loader.loadClass(className)
                if (Spider::class.java.isAssignableFrom(clazz)) {
                    return clazz.getDeclaredConstructor().newInstance() as Spider
                }
            } catch (_: Throwable) {
            }
        }
        return CatVodSpiderLoader.load(loader, artifact, file, context)
            ?: throw SpiderLoadException("未在 artifact 中找到实现 Spider 接口的类（含 CatVod/TVBox jar）")
    }

    private fun releaseLoader() {
        instance = null
        loader = null
        shellJar = null
        shellReady = false
        guards.clear()
        activeHolder = null
        LocalSpiderProxy.stop()
        currentMd5 = null
        // v27：loader 一旦释放，原来的 Init.init 状态随之失效；清掉去重标记，
        // 下次重建新 loader 时必须重新解包（否则新 loader 会因未 Init 而拿不到真实蜘蛛）。
        initializedShellLoader = null
    }

    private fun errorChain(t: Throwable): String {
        val parts = mutableListOf<String>()
        var cur: Throwable? = t
        var hops = 0
        while (cur != null && hops++ < 6) {
            val msg = cur.message
            parts.add(cur.javaClass.name + if (msg.isNullOrEmpty()) "" else ": $msg")
            cur = cur.cause
        }
        return parts.joinToString(" <- ")
    }

    private fun idleState() = SpiderStateInfo(
        status = STATUS_IDLE,
        errorMessage = null,
        url = "",
        md5 = "",
        cached = false,
        disabled = disabled,
    )

    private fun errorResult(message: String) = SpiderCallResult(data = null, errorMessage = message)

    companion object {
        private const val SHELL_INIT_CLASS = "com.github.catvod.spider.Init"

        /**
         * 连续 native 崩溃达到该次数后停止自动加载，切断闪退循环（用户手动不受限）。
         * 该设备 native 崩溃高概率，自动重试=又一次闪退体验，故崩一次即停、交给用户。
         */
        private const val AUTO_LOAD_MAX_CRASHES = 1

        const val STATUS_IDLE = "idle"
        const val STATUS_DOWNLOADING = "downloading"
        const val STATUS_VERIFYING = "verifying"
        const val STATUS_LOADING = "loading"
        const val STATUS_READY = "ready"
        const val STATUS_FAILED = "failed"
        const val STATUS_DISABLED = "disabled"
    }
}
