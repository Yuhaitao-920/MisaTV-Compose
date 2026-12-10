package com.misatv.compose.data

import android.content.Context
import com.misatv.compose.RuntimeLog
import com.misatv.compose.spider.SpiderArtifactInfo
import com.misatv.compose.spider.SpiderCallResult
import com.misatv.compose.spider.SpiderContext
import com.misatv.compose.spider.SpiderManager
import com.misatv.compose.spider.SpiderStateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class Repository private constructor(context: Context) {
    private val app = context.applicationContext
    val prefs = Prefs(app)
    private val spider = SpiderManager(app) { prefs.remoteSpider }

    private val _sites = MutableStateFlow(emptyList<SiteConfig>())
    val sites: StateFlow<List<SiteConfig>> = _sites.asStateFlow()

    private val _liveSources = MutableStateFlow(emptyList<LiveSource>())
    val liveSources: StateFlow<List<LiveSource>> = _liveSources.asStateFlow()

    private val _spiderState = MutableStateFlow(SpiderStateInfo())
    val spiderState: StateFlow<SpiderStateInfo> = _spiderState.asStateFlow()

    private val _history = MutableStateFlow(emptyList<HistoryItem>())
    val history: StateFlow<List<HistoryItem>> = _history.asStateFlow()

    private val _favorites = MutableStateFlow(emptyList<Vod>())
    val favorites: StateFlow<List<Vod>> = _favorites.asStateFlow()

    private val _downloads = MutableStateFlow(emptyList<DownloadItem>())
    val downloads: StateFlow<List<DownloadItem>> = _downloads.asStateFlow()

    init {
        _sites.value = runCatching {
            AppJson.parseToJsonElement(prefs.sitesJson).jsonArray.map { parseSite(it.jsonObject) }
        }.getOrDefault(emptyList())
        _liveSources.value = runCatching {
            AppJson.parseToJsonElement(prefs.liveSourcesJson).jsonArray.map { parseLiveSource(it.jsonObject) }
        }.getOrDefault(emptyList())
        _history.value = runCatching {
            AppJson.parseToJsonElement(prefs.historyJson).jsonArray.mapNotNull { parseHistory(it.jsonObject) }
        }.getOrDefault(emptyList())
        _favorites.value = runCatching {
            AppJson.parseToJsonElement(prefs.favoritesJson).jsonArray.mapNotNull {
                runCatching { AppJson.decodeFromJsonElement(Vod.serializer(), it) }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        @Volatile
        private var INSTANCE: Repository? = null
        @Volatile
        private var APP_CTX: Context? = null
        fun get(context: Context): Repository = INSTANCE ?: synchronized(this) {
            APP_CTX = context.applicationContext
            INSTANCE ?: Repository(context).also { INSTANCE = it }
        }
        /** 供无 Context 的工具类（如 XunleiApi）拿 applicationContext。 */
        fun appContext(): Context =
            APP_CTX ?: error("Repository 尚未初始化")

        /** 迅雷登录设备指纹（固定复用，避免风控）。返回 Pair(deviceId, peerId)。 */
        fun xunleiDevicePair(): Pair<String, String>? {
            val ctx = APP_CTX ?: return null
            val sp = ctx.getSharedPreferences("misatv_compose", Context.MODE_PRIVATE)
            val d = sp.getString("xl_device_id", "").orEmpty()
            val p = sp.getString("xl_peer_id", "").orEmpty()
            return if (d.isNotBlank() && p.isNotBlank()) d to p else null
        }
        fun saveXunleiDevicePair(deviceId: String, peerId: String) {
            val ctx = APP_CTX ?: return
            ctx.getSharedPreferences("misatv_compose", Context.MODE_PRIVATE).edit()
                .putString("xl_device_id", deviceId)
                .putString("xl_peer_id", peerId)
                .apply()
        }
    }

    /** 迅雷设备指纹读取（实例方法，委托 companion）。 */
    fun xunleiDevice(): Pair<String, String>? = xunleiDevicePair()

    /** 迅雷设备指纹保存（实例方法，委托 companion）。 */
    fun saveXunleiDevice(deviceId: String, peerId: String) = saveXunleiDevicePair(deviceId, peerId)

    private fun parseSite(o: JsonObject) = SiteConfig(
        key = o["key"]?.jsonPrimitive?.content.orEmpty(),
        name = o["name"]?.jsonPrimitive?.content.orEmpty(),
        api = o["api"]?.jsonPrimitive?.content.orEmpty(),
        ext = o["ext"]?.jsonPrimitive?.content.orEmpty(),
        type = o["type"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
        searchable = o["searchable"]?.jsonPrimitive?.content?.toIntOrNull() ?: 1,
        quickSearch = o["quickSearch"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
        filterable = o["filterable"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
        jar = o["jar"]?.jsonPrimitive?.content.orEmpty(),
        spider = o["spider"]?.jsonPrimitive?.content.orEmpty(),
    )

    private fun parseLiveSource(o: JsonObject) = LiveSource(
        name = o["name"]?.jsonPrimitive?.content.orEmpty(),
        url = (o["url"]?.jsonPrimitive?.content ?: o["api"]?.jsonPrimitive?.content).orEmpty(),
        ua = o["ua"]?.jsonPrimitive?.content.orEmpty(),
    )

    private fun parseHistory(o: JsonObject): HistoryItem? {
        val vod = runCatching { AppJson.decodeFromJsonElement(Vod.serializer(), o["vod"] ?: return null) }.getOrNull() ?: return null
        return HistoryItem(
            vod = vod,
            episodeIndex = o["episodeIndex"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
            position = o["position"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0,
            duration = o["duration"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0,
            updatedAt = o["updatedAt"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0,
        )
    }

    fun saveSites(list: List<SiteConfig>) {
        _sites.value = list
        prefs.sitesJson = AppJson.encodeToString(list)
    }

    private fun saveLiveSources(list: List<LiveSource>) {
        _liveSources.value = list
        prefs.liveSourcesJson = AppJson.encodeToString(list)
    }

    /**
     * 把订阅里的 m3u / TXT 直播源解析成频道列表。
     * 每个源单独容错：某个源失效不影响其他源。
     */
    suspend fun loadLiveChannels(): Result<List<LiveChannel>> = withContext(Dispatchers.IO) {
        runCatching {
            val sources = _liveSources.value
            if (sources.isEmpty()) return@runCatching emptyList()
            val t0 = System.currentTimeMillis()
            // 并行拉取所有直播源：原来 forEachIndexed 串行 Net.get，多源时耗时累加
            // （每个源可能 15s 连接 + 30s 读超时）。用 async 并发，取所有源里最慢的那个。
            val lists = sources.mapIndexed { index, source ->
                async {
                    runCatching {
                    val headers = if (source.ua.isNotBlank()) mapOf("User-Agent" to source.ua) else emptyMap()
                    val text = Net.getFast(source.url.trim(), headers)
                        val label = source.name.ifBlank { "线路${index + 1}" }
                        val parsed = parseLiveList(text, label)
                        RuntimeLog.log("Live", "直播源加载成功 name=$label count=${parsed.size}")
                        parsed
                    }.onFailure {
                        RuntimeLog.log("Live", "直播源加载失败 name=${source.name} url=${source.url.take(80)} err=${it.message}")
                    }.getOrDefault(emptyList())
                }
            }.awaitAll()
            val out = lists.flatten()
            RuntimeLog.log("Live", "直播源并行加载完成 sources=${sources.size} channels=${out.size} cost=${System.currentTimeMillis() - t0}ms")
            out.distinctBy { Triple(it.group, it.name, it.url) }
        }
    }

    // ── 网盘登录凭据 ───────────────────────────────────────────────────
    /** provider -> Cookie（夸克/uc/baidu/115/bili/thunder/guangya）。 */
    fun driveCookies(): Map<String, String> = runCatching {
        val obj = AppJson.parseToJsonElement(prefs.driveCookiesJson).jsonObject
        obj.entries.associate { it.key to it.value.toString().trim('"') }
    }.getOrDefault(emptyMap())

    /** 保存单个网盘凭据并立刻注入加固壳；cookie 为空表示清除。 */
    fun saveDriveCookie(provider: String, cookie: String) {
        val all = driveCookies().toMutableMap()
        if (cookie.isBlank()) all.remove(provider) else all[provider] = cookie.trim()
        prefs.driveCookiesJson = AppJson.encodeToString(all.toMap())
        if (provider == "quark") prefs.driveCookie = cookie.trim()
        spider.syncDrive(all.toMap())
        RuntimeLog.log("Drive", "已保存并注入凭据 provider=$provider len=${cookie.trim().length}")
    }

    /** 冷启动恢复：把已保存的凭据注入加固壳（在下一次取链时生效）。 */
    fun applyStoredDriveCookies() {
        val all = driveCookies()
        if (all.isNotEmpty()) spider.syncDrive(all)
    }

    suspend fun importSubscription(url: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            // 粘贴的订阅地址常带首尾空格/换行，不 trim 会导致首次请求失败、重输才成功。
            val cleanUrl = url.trim()
            com.misatv.compose.RuntimeLog.log("Import", "导入订阅 url=$cleanUrl")
            val t0 = System.currentTimeMillis()
            val text = Net.getFast(cleanUrl)
            RuntimeLog.log("Import", "订阅拉取完成 cost=${System.currentTimeMillis() - t0}ms size=${text.length}")
            val root = AppJson.parseToJsonElement(text).jsonObject
            val arr: JsonArray = root["sites"]?.jsonArray
                ?: root["list"]?.jsonArray
                ?: if (root.containsKey("key")) JsonArray(listOf(root)) else error("订阅中没有 sites 列表")
            val parsed = arr.mapNotNull { el ->
                runCatching { parseSite(el.jsonObject) }.getOrNull()?.takeIf { it.key.isNotBlank() }
            }
            saveSites(parsed)
            // 订阅里的 lives/live 是直播源（m3u/TXT），直播页要用它加载真实频道。
            val liveArr: JsonArray = root["lives"]?.jsonArray
                ?: root["live"]?.jsonArray
                ?: JsonArray(emptyList())
            val liveParsed = liveArr.mapNotNull { el ->
                runCatching { parseLiveSource(el.jsonObject) }.getOrNull()?.takeIf { it.url.isNotBlank() }
            }
            saveLiveSources(liveParsed)
            RuntimeLog.log("Live", "导入订阅直播源 count=${liveParsed.size}")
            prefs.subscriptionUrl = cleanUrl
            // TVBox 订阅常在顶层放全局 spider/jar（加固壳 JAR 地址），站点自身 api 只是 csp_ 类名。
            // 优先用站点自己的 token；否则回退到订阅顶层的 spider/jar，否则从 api 里的 csp_ 类名推断。
            val topSpider = root["spider"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            val topJar = root["jar"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            val artifact = parsed.asSequence().map { it.spiderToken }.firstOrNull { it.isNotBlank() }
                ?: topSpider ?: topJar
            if (artifact != null) {
                // 持久化，供应用冷启动后自动恢复（Spider 状态是内存态，重启必为 idle）。
                // 不再在此同步等待加固壳解包（native 解包约 16 秒会卡住导入按钮）；
                // 由 ViewModel 在后台 prepare 完成后再静默刷新首页。
                prefs.spiderArtifact = artifact
            }
            parsed.size
        }
    }

    suspend fun prepareSpider(token: String): SpiderStateInfo = withContext(Dispatchers.IO) {
        val info = SpiderArtifactInfo(
            url = token.substringBefore(';'),
            md5 = token.split(';').getOrNull(1)?.takeIf { it.length == 32 }
                ?: token.split(';').getOrNull(2)?.takeIf { it.length == 32 },
            name = token.split(';').getOrNull(1)?.takeIf { !it.equals("md5", true) && it.length != 32 },
            token = token,
        )
        // 与冷启动 ensureSpider 共用互斥：手动点加载时后台可能正在解包，
        // 两个 System.load 并发会崩溃。复用 SpiderManager 的 synchronized(lock) 已串行，
        // 这里额外同步状态流，避免 _spiderState 被旧结果覆盖。
        spider.prepare(info).also { _spiderState.value = it }
    }

    /** Spider 是否已加载完成（与站点自身 token 无关 —— 加固壳站点 token 为空但走全局 JAR）。 */
    fun spiderReady(): Boolean = spider.getState().status == SpiderManager.STATUS_READY

    /** 上次自动加载加固壳是否导致闪退；为真时冷启动不再自动解包。 */
    fun shellAutoLoadBlocked(): Boolean = spider.shellAutoLoadBlocked()

    /**
     * v27 冷启动单次：进程内自动恢复只尝试一次，避免 init/home/导入三处重复触发
     * 同一份加固壳解包。用户主动重试/切站点/手动加载会通过 allowShellAutoLoad 重置。
     */
    @Volatile
    private var autoEnsureAttempted = false

    /** 用户在设置里手动重试时解除屏蔽，并放开本进程的自动恢复限制。 */
    fun allowShellAutoLoad() {
        autoEnsureAttempted = false
        spider.clearShellAutoLoadBlock()
    }

    /**
     * 冷启动自动恢复：Spider 状态是内存态，重启后必为 idle。
     * 用持久化的 artifact（缓存命中则无需重新下载）自动 prepare，
     * 让加固壳站点无需用户每次手动点"加载 JAR"。
     * v27：进程内只自动尝试一次；用户主动重试不受限（见 allowShellAutoLoad）。
     */
    suspend fun ensureSpider(): SpiderStateInfo? = withContext(Dispatchers.IO) {
        if (!prefs.remoteSpider || spiderReady()) return@withContext null
        if (autoEnsureAttempted) {
            RuntimeLog.log("Spider", "自动恢复本进程已尝试过，跳过重复入口调用（去重生效）")
            return@withContext null
        }
        if (spider.shellAutoLoadBlocked()) {
            RuntimeLog.warn("Spider", "上次加固壳 native 解包导致闪退，已暂停自动恢复；请在设置 → Spider 手动重试")
            return@withContext null
        }
        var token = prefs.spiderArtifact
        // 旧版本导入时未持久化 artifact：用已保存的订阅 URL 重新解析一次顶层 JAR。
        if (token.isBlank() && prefs.subscriptionUrl.isNotBlank()) {
            runCatching {
                val root = AppJson.parseToJsonElement(Net.get(prefs.subscriptionUrl)).jsonObject
                val topSpider = root["spider"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                val topJar = root["jar"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                val fromSite = root["sites"]?.jsonArray?.asSequence()
                    ?.mapNotNull { runCatching { it.jsonObject["spider"]?.jsonPrimitive?.content }.getOrNull() }
                    ?.firstOrNull { it.isNotBlank() }
                token = fromSite ?: topSpider ?: topJar ?: ""
                if (token.isNotBlank()) prefs.spiderArtifact = token
            }
        }
        if (token.isBlank()) return@withContext null
        // 只有真正拿到 artifact 才标记「已尝试」：首次安装还没导入订阅时 token 为空，
        // 此时不能置位，否则导入订阅后 afterImport 的自动加载会被误挡。
        autoEnsureAttempted = true
        runCatching { prepareSpider(token) }.getOrNull()
    }

    // ── 首页内存缓存：切站点/分类/翻页秒开 ──────────────────────────
    private class HomeCacheEntry(val result: HomeResult, val at: Long)
    private val homeMemory = java.util.LinkedHashMap<String, HomeCacheEntry>()
    /** 内存缓存有效期：5 分钟内切回已访问页面直接秒显，过期才重新请求。 */
    private val homeCacheTtlMs = 5 * 60 * 1000L

    private fun homeCacheKey(siteKey: String?, category: String, page: Int) = "$siteKey|$category|$page"

    /**
     * 读取首页缓存（内存优先，覆盖所有分类/分页）。
     * maxAgeMs=0 表示忽略 TTL 只读内存里最新一条（冷启动秒显持久化缓存用）。
     */
    @Synchronized
    private fun readHomeMemory(key: String, maxAgeMs: Long): HomeResult? {
        val e = homeMemory[key] ?: return null
        if (maxAgeMs > 0 && System.currentTimeMillis() - e.at > maxAgeMs) return null
        return e.result.takeIf { it.items.isNotEmpty() }
    }

    @Synchronized
    private fun writeHomeMemory(key: String, result: HomeResult) {
        if (result.items.isEmpty()) return
        homeMemory[key] = HomeCacheEntry(result, System.currentTimeMillis())
        // 简易 LRU：超过 60 条淘汰最先插入的，避免长期运行内存膨胀。
        if (homeMemory.size > 60) {
            val oldest = homeMemory.entries.firstOrNull()?.key
            if (oldest != null) homeMemory.remove(oldest)
        }
    }

    /** 冷启动秒显：只读持久化缓存（推荐第一页），避免等待加固壳 16 秒。 */
    fun cachedHome(siteKey: String?): HomeResult? {
        if (siteKey.isNullOrBlank() || prefs.homeCacheSite != siteKey) return null
        return runCatching {
            val json = prefs.homeCacheJson
            if (json.isBlank()) null else AppJson.decodeFromString<HomeResult>(json)
        }.getOrNull()?.takeIf { it.items.isNotEmpty() }
    }

    /**
     * 切站点/分类秒显：先查内存缓存（TTL 内），未命中再降级到持久化缓存（仅推荐第一页）。
     */
    fun cachedHome(siteKey: String?, category: String, page: Int): HomeResult? {
        if (siteKey.isNullOrBlank()) return null
        readHomeMemory(homeCacheKey(siteKey, category, page), homeCacheTtlMs)?.let { return it }
        if (category == "推荐" && page == 1) return cachedHome(siteKey)
        return null
    }

    /** 首页加载成功后写入缓存：内存缓存所有分类/分页；持久化只存推荐第一页。 */
    fun cacheHome(siteKey: String?, category: String, page: Int, result: HomeResult) {
        if (siteKey.isNullOrBlank() || result.items.isEmpty()) return
        writeHomeMemory(homeCacheKey(siteKey, category, page), result)
        if (category != "推荐" || page != 1) return
        runCatching {
            prefs.homeCacheJson = AppJson.encodeToString(result)
            prefs.homeCacheSite = siteKey
        }.onFailure { RuntimeLog.warn("Home", "缓存首页失败: ${it.message}") }
    }

    suspend fun home(site: SiteConfig?, category: String, page: Int): HomeResult = withContext(Dispatchers.IO) {
        // 只有在完全没有站点时才用演示数据；导入订阅后绝不回退到假数据，避免"首页不显示真实内容"。
        if (site == null) return@withContext DemoCatalog.home(category, page)
        // 加固壳站点的 api 是 csp_类名、spiderToken 为空，JAR 地址在订阅顶层。
        // 因此是否走 Spider 取决于全局 JAR 是否就绪，而不是站点自身 token。
        if (site.api.startsWith("csp_") && !spiderReady() && prefs.remoteSpider &&
            !spider.shellAutoLoadBlocked()
        ) {
            ensureSpider() // 冷启动/未加载时尝试自动恢复 JAR
        }
        val token = site.spiderToken
        var spiderError: String? = null
        if (prefs.remoteSpider && (spiderReady() || token.isNotBlank())) {
            val ctx = SpiderContext(site.api, site.ext, site.type, site.canSearch, site.quickSearch != 0, site.filterable != 0)
            // "推荐" 是 UI 展示名，不是站点分类 ID：先走 homeContent；
            // 部分加固壳站点的 homeContent 只返回分类列表，此时再用首个分类 ID 取内容。
            val recommend = category == "推荐" || category.isBlank()
            val attempts = buildList {
                if (recommend) add("home" to mapOf("tid" to "1", "page" to page.toString()))
                add("category" to mapOf("tid" to category, "page" to page.toString()))
                if (recommend) add("category" to mapOf("tid" to "1", "page" to page.toString()))
            }
            var cachedCategories: List<Category> = emptyList()
            for ((method, extra) in attempts) {
                val result = runCatching { spider.call(method, ctx, extra) }.getOrElse {
                    SpiderCallResult(data = null, errorMessage = it.javaClass.name + ": " + it.message)
                }
                if (!result.errorMessage.isNullOrBlank()) {
                    spiderError = result.errorMessage
                    continue
                }
                val data = result.data
                if (data.isNullOrBlank()) continue
                val parsed = VodParser.parseHome(data, site.key)
                if (parsed.categories.isNotEmpty()) cachedCategories = parsed.categories
                val filtered = applyBlocked(parsed.items)
                if (filtered.isNotEmpty()) {
                    return@withContext parsed.copy(items = filtered, categories = parsed.categories.ifEmpty { cachedCategories })
                }
            }
        }
        if (site.api.startsWith("http")) {
            val url = buildString {
                append(site.api)
                append(if (site.api.contains('?')) '&' else '?')
                append("ac=list&at=26&pg=").append(page)
                if (category.isNotBlank() && category != "推荐") append("&t=").append(category)
            }
            val data = runCatching { Net.get(url) }.getOrNull()
            if (!data.isNullOrBlank()) {
                val parsed = VodParser.parseHome(data, site.key)
                val filtered = applyBlocked(parsed.items)
                if (filtered.isNotEmpty()) return@withContext parsed.copy(items = filtered)
            }
        }
        // 没有可用数据：抛出带诊断信息的错误，让 UI 显示"加载失败/重试"，而不是假装成功显示演示数据。
        val st = spider.getState()
        RuntimeLog.warn("Home", "加载失败 site=${site.name} api=${site.api.take(80)} category=$category spiderErr=${spiderError?.take(160) ?: "-"} jarStatus=${st.status} jarErr=${st.errorMessage?.take(160) ?: "-"}")
        throw IllegalStateException(
            buildString {
                append("站点「${site.name}」没有返回内容")
                if (!spiderError.isNullOrBlank()) append(" · Spider: ${spiderError.take(220)}")
                else if (site.api.startsWith("csp_")) {
                    append(" · 加固壳 JAR 状态：${st.status}")
                    if (!st.errorMessage.isNullOrBlank()) append("（${st.errorMessage}）")
                    else append(" · 请到 设置→Spider 状态 点『加载 JAR』")
                } else if (token.isBlank()) append(" · 该站点未配置 spider/JAR 且 api 不是 http 地址")
                else if (!prefs.remoteSpider) append(" · 远程 Spider 未开启")
            }
        )
    }

    /**
     * 全源搜索。v82：由串行 for 循环改为并发 + 单站点硬超时 + 实时回填。
     * 旧实现串行遍历 83 个站点，每个站点同步请求且无总超时；Spider 站点还带全局锁，
     * 任一站点卡住（坏链/等待解包/无响应）整批搜索就永远停在 loading，用户看到的就是一直转的骨架屏。
     * 现在：每个站点一个 async 协程 + withTimeout 兜底，任一站点超时只影响它自己；
     * 每有站点返回结果立刻通过 onBatch 回调推给 UI，边搜边显示，不再等最慢的站点。
     */
    suspend fun search(
        keyword: String,
        site: SiteConfig? = null,
        onBatch: ((List<Vod>) -> Unit)? = null,
    ): List<Vod> = withContext(Dispatchers.IO) {
        val targets = if (site != null) listOf(site) else _sites.value.filter { it.canSearch }
        val t0 = System.currentTimeMillis()
        RuntimeLog.log("Search", "开始 keyword=$keyword sites=${targets.size}")
        kotlinx.coroutines.coroutineScope {
            targets.map { s ->
                async {
                    runCatching {
                        // 单站点硬超时 12s：坏站点/慢响应不会拖垮整批，也不会让 UI 无限等待。
                        withTimeout(12_000) {
                            // 加固壳站点的 token 为空、api 是 csp_ 类名：只要全局 JAR 就绪就要走 Spider。
                            val items: List<Vod> = if (prefs.remoteSpider && (spiderReady() || s.spiderToken.isNotBlank())) {
                                val ctx = SpiderContext(s.api, s.ext, s.type, true, s.quickSearch != 0, s.filterable != 0)
                                val res = spider.call("search", ctx, mapOf("keyword" to keyword, "page" to "1"))
                                res.data?.let { VodParser.parseHome(it, s.key).items }.orEmpty()
                            } else if (s.api.startsWith("http")) {
                                val url = "${s.api}${if (s.api.contains('?')) '&' else '?'}ac=search&at=26&wd=${java.net.URLEncoder.encode(keyword, "UTF-8")}"
                                VodParser.parseHome(Net.get(url), s.key).items
                            } else emptyList()
                            if (items.isNotEmpty()) {
                                val batch = applyBlocked(items)
                                RuntimeLog.log("Search", "站点命中 name=${s.name} count=${batch.size}")
                                onBatch?.invoke(batch)
                                batch
                            } else emptyList()
                        }
                    }.onFailure { e ->
                        RuntimeLog.warn("Search", "站点失败/超时 name=${s.name} api=${s.api.take(60)} err=${e.message}")
                    }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten()
        }.let { found ->
            val result = applyBlocked(found).ifEmpty { DemoCatalog.search(keyword) }
            val distinct = result.distinctBy { it.id + it.name }
            RuntimeLog.log("Search", "完成 keyword=$keyword sites=${targets.size} results=${distinct.size} cost=${System.currentTimeMillis() - t0}ms")
            distinct
        }
    }

    suspend fun detail(vod: Vod): Vod = withContext(Dispatchers.IO) {
        val site = _sites.value.firstOrNull { it.key == vod.siteKey }
        if (site == null) return@withContext DemoCatalog.detail(vod.id) ?: vod
        if (prefs.remoteSpider && (spiderReady() || site.spiderToken.isNotBlank())) {
            val ctx = SpiderContext(site.api, site.ext, site.type, site.canSearch, site.quickSearch != 0, site.filterable != 0)
            val res = spider.call("detail", ctx, mapOf("id" to vod.id))
            res.data?.let { VodParser.parseDetail(it, site.key).firstOrNull() }?.let { return@withContext it }
        }
        if (site.api.startsWith("http")) {
            val url = "${site.api}${if (site.api.contains('?')) '&' else '?'}ac=detail&at=26&id=${java.net.URLEncoder.encode(vod.id, "UTF-8")}"
            val text = Net.get(url)
            VodParser.parseDetail(text, site.key).firstOrNull()?.let { return@withContext it }
        }
        vod
    }

    /**
     * 取链结果。[needLogin] 为需要登录的网盘 provider（夸克/uc/百度/115/bili/…），
     * 供 UI 精准引导"去登录夸克"而不是笼统报错。
     */
    data class PlayOutcome(val url: String = "", val needLogin: String = "", val message: String = "")

    /** 线路名/错误文案 -> 网盘 provider（对齐上游 driveHintFromMessage）。 */
    fun detectDriveProvider(hint: String): String {
        val h = hint.lowercase()
        return when {
            h.contains("quark") || h.contains("夸克") -> "quark"
            h.contains("uc") || h.contains("阿尔法") -> "uc"
            h.contains("baidu") || h.contains("百度") -> "baidu"
            h.contains("115") -> "115"
            h.contains("bili") || h.contains("哔哩") -> "bili"
            h.contains("thunder") || h.contains("迅雷") -> "thunder"
            h.contains("guangya") || h.contains("光鸭") -> "guangya"
            h.contains("ali") || h.contains("阿里") -> "aliyun"
            else -> ""
        }
    }

    suspend fun playUrl(vod: Vod, episode: Episode): PlayOutcome = withContext(Dispatchers.IO) {
        if (episode.url.startsWith("http")) {
            com.misatv.compose.RuntimeLog.log("Play", "剧集为直链，跳过 Spider: ${episode.url.take(160)}")
            return@withContext PlayOutcome(url = episode.url)
        }
        val site = _sites.value.firstOrNull { it.key == vod.siteKey } ?: run {
            com.misatv.compose.RuntimeLog.warn("Play", "播放失败：找不到站点 siteKey=${vod.siteKey}")
            return@withContext PlayOutcome(message = "找不到站点，请检查订阅")
        }
        val ctx = SpiderContext(site.api, site.ext, site.type, site.canSearch, site.quickSearch != 0, site.filterable != 0)
        // flag 必须用该集所属线路名（vod_play_from），硬编码"播放"会让加固壳取不到播放源。
        val flag = episode.flag.ifBlank { "播放" }
        com.misatv.compose.RuntimeLog.log("Play", "playerContent flag=$flag id=${episode.url.take(120)} api=${site.api}")
        val res = spider.call("play", ctx, mapOf("id" to episode.url, "flag" to flag))
        if (!res.errorMessage.isNullOrBlank()) {
            com.misatv.compose.RuntimeLog.error("Play", "playerContent 调用失败: ${res.errorMessage}")
        }
        val raw = res.data
        val url = raw?.let { VodParser.parsePlay(it)?.url }.orEmpty()
        if (url.isNotBlank()) {
            com.misatv.compose.RuntimeLog.log("Play", "播放地址: ${url.take(160)}")
            return@withContext PlayOutcome(url = url)
        }
        // 未解析出地址：判断是否需要网盘登录。
        val hintText = listOf(flag, raw.orEmpty(), res.errorMessage.orEmpty()).joinToString(" ")
        val need = detectDriveProvider(hintText)
        val authRequired = hintText.lowercase().let { it.contains("cookie") || it.contains("auth") || it.contains("登录") || it.contains("未配置") }
        com.misatv.compose.RuntimeLog.warn("Play", "playerContent 未解析出地址，raw=${raw?.take(200)} needLogin=$need")
        if (need.isNotBlank() && authRequired) {
            return@withContext PlayOutcome(needLogin = need, message = raw.orEmpty())
        }
        PlayOutcome(message = raw.orEmpty())
    }

    private fun applyBlocked(list: List<Vod>): List<Vod> {
        val words = prefs.blockedWords.split('\n', ',', ' ').map { it.trim() }.filter { it.length >= 2 }
        if (words.isEmpty()) return list
        return list.filterNot { v -> words.any { w -> v.name.contains(w, true) || v.description.contains(w, true) } }
    }

    fun toggleFavorite(vod: Vod) {
        val current = _favorites.value
        val next = if (current.any { it.id == vod.id }) current.filterNot { it.id == vod.id } else listOf(vod) + current
        _favorites.value = next
        prefs.favoritesJson = AppJson.encodeToString(next)
    }

    fun isFavorite(id: String): Boolean = _favorites.value.any { it.id == id }

    fun addHistory(item: HistoryItem) {
        val next = (listOf(item) + _history.value.filterNot { it.vod.id == item.vod.id }).take(200)
        _history.value = next
        prefs.historyJson = AppJson.encodeToString(next)
    }

    fun clearHistory() {
        _history.value = emptyList()
        prefs.historyJson = "[]"
    }

    /** 追片页单条历史右侧 X 删除：按 vod.id 精确移除，不影响其它记录。 */
    fun removeHistory(vodId: String) {
        val next = _history.value.filterNot { it.vod.id == vodId }
        _history.value = next
        prefs.historyJson = AppJson.encodeToString(next)
    }

    fun addDownload(item: DownloadItem) {
        _downloads.value = listOf(item) + _downloads.value
    }

    fun removeDownload(title: String) {
        _downloads.value = _downloads.value.filterNot { it.title == title }
    }
}
