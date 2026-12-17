package com.misatv.desktop

import com.misatv.desktop.LiveData.LiveChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 站点 ext 字段的宽松解码器，对齐上游 site_config.dart::_extOf()。
 *
 * 订阅里的 ext 可能是普通字符串，也可能是 JSON 对象 / 数组（如
 * `"ext": {"config": "..."}`）。若声明成 String 直接 decode，对象型 ext 会报
 * "Expected beginning of the string, but got {" 导致整份订阅导入失败。
 *
 * 处理规则（与上游一致）：
 * - 字符串：原样返回（保证既有那批字符串 ext 的源行为不变）；
 * - 对象 / 数组：用 JsonElement.toString() 还原成合法紧凑 JSON 字符串，
 *   绝不能用 Kotlin 的 Map.toString()（会得到 {config=...} 这种非法 JSON，
 *   加固壳 JsonParser.parseString(ext) 会失败 → 全站 homeContent 挂掉）；
 * - 数字 / 布尔等标量：取 content 字符串。
 */
object ExtAsStringSerializer : KSerializer<String> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("ExtAsString", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): String {
        val jsonDecoder = decoder as? JsonDecoder ?: return decoder.decodeString()
        val element: JsonElement = jsonDecoder.decodeJsonElement()
        return when (element) {
            JsonNull -> ""
            is JsonPrimitive -> element.content
            else -> element.toString() // JsonObject / JsonArray → 合法紧凑 JSON
        }
    }

    override fun serialize(encoder: Encoder, value: String) = encoder.encodeString(value)
}

/** 站点配置（字段与上游订阅 JSON 对齐）。 */
@Serializable
data class Site(
    val key: String = "",
    val name: String = "",
    val api: String = "",
    @Serializable(with = ExtAsStringSerializer::class)
    val ext: String = "",
    val type: Int = 0,
    val searchable: Int = 1,
    val jar: String = "",
    val spider: String = "",
) {
    val displayName get() = name.ifBlank { key }
    val isJarSpider get() = spider.isNotBlank() || jar.isNotBlank()

    /** 蜘蛛类全名：csp_Xxx → com.github.catvod.spider.Xxx（对齐上游 _className）。 */
    val className: String
        get() {
            var a = api.substringBefore('?').trim()
            if (a.startsWith("csp_")) return "com.github.catvod.spider." + a.substring(4)
            if (a.contains('.')) return a
            return "com.github.catvod.spider.$a"
        }
}

/** 订阅里的单条直播线路（对齐上游 LiveBean：name/api/type/url/ua/epg...）。 */
@Serializable
data class LiveSource(
    val name: String = "",
    val url: String = "",
    @Serializable(with = ExtAsStringSerializer::class)
    val type: String = "0",
    val api: String = "",
    val ua: String = "",
    val epg: String = "",
    val logo: String = "",
) {
    val displayName get() = name.ifBlank { url }
}

/** 订阅对象包裹层（兼容 {"sites":[...]} / {"list":[...]} 等常见格式）。 */
@Serializable
data class SubscriptionWrapper(
    val sites: List<Site> = emptyList(),
    val list: List<Site> = emptyList(),
    val sources: List<Site> = emptyList(),
    val site: List<Site> = emptyList(),
    val spider: String = "",
    val lives: List<LiveSource> = emptyList(),
    val live: List<LiveSource> = emptyList(),
) {
    fun pick(): List<Site> = sites.ifEmpty { list.ifEmpty { sources.ifEmpty { site } } }
    fun pickLives(): List<LiveSource> = lives.ifEmpty { live }
}

/** 引擎状态：决定 UI 显示骨架还是真实内容。 */
enum class EngineState { Idle, Preparing, Ready, Failed }

/**
 * 应用全局状态：订阅导入/持久化、站点列表、JVM 桥生命周期。
 * ViewModel 职责，用 StateFlow 驱动 Compose。
 */
class AppState {
    companion object {
        /** 供下载/WebDAV/EPG/嗅探等短时网络服务复用的客户端。 */
        val sharedHttp: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

    private val _sites = MutableStateFlow<List<Site>>(emptyList())
    val sites: StateFlow<List<Site>> = _sites.asStateFlow()

    // 当前站点：对齐上游 AppScope.activeSite，首页直接浏览它的内容，而不是先点开站点弹窗。
    private val _activeSite = MutableStateFlow<Site?>(null)
    val activeSite: StateFlow<Site?> = _activeSite.asStateFlow()
    fun selectSite(site: Site?) {
        _activeSite.value = site
        // 主页固定站点：记住用户选择，重启后恢复。
        DesktopStore.saveActiveSiteKey(site?.key.orEmpty())
    }
    private fun ensureActiveSite(list: List<Site>) {
        if (list.isEmpty()) { _activeSite.value = null; return }
        val fixedKey = DesktopStore.loadActiveSiteKey()
        val fixed = if (fixedKey.isNotBlank()) list.firstOrNull { it.key == fixedKey } else null
        when {
            fixed != null -> _activeSite.value = fixed              // 固定站点仍存在 → 保持固定
            _activeSite.value == null || list.none { it.key == _activeSite.value?.key } ->
                _activeSite.value = list.first()                 // 固定站点失效 → 回落第一个
        }
    }

    private val _engine = MutableStateFlow(EngineState.Idle)
    val engine: StateFlow<EngineState> = _engine.asStateFlow()

    private val _status = MutableStateFlow("未导入订阅")
    val status: StateFlow<String> = _status.asStateFlow()

    // 蜘蛛原生对话框事件（扫码/配置弹窗）：UI 层收集后渲染，null 表示无弹窗。
    private val _dialog = MutableStateFlow<DialogEvent?>(null)
    val dialog: StateFlow<DialogEvent?> = _dialog.asStateFlow()

    // —— 追片（历史/收藏）——
    private val _history = MutableStateFlow<List<HistItem>>(DesktopStore.loadHistory())
    val history: StateFlow<List<HistItem>> = _history.asStateFlow()
    private val _favorites = MutableStateFlow<List<FavItem>>(DesktopStore.loadFavorites())
    val favorites: StateFlow<List<FavItem>> = _favorites.asStateFlow()
    private val _searchHistory = MutableStateFlow<List<String>>(DesktopStore.loadSearchHistory())
    val searchHistory: StateFlow<List<String>> = _searchHistory.asStateFlow()

    // —— 设置（无痕/内容过滤/直播 UA/播放器/实验开关）——
    private val _settings = MutableStateFlow<DesktopSettings>(DesktopStore.loadSettings())
    val settings: StateFlow<DesktopSettings> = _settings.asStateFlow()

    // —— 网盘登录凭据（对齐上游 drive 配置中心 + spider_env 文件通道）——
    private val _driveAccounts = MutableStateFlow<List<DriveAccount>>(DriveLogin.load())
    val driveAccounts: StateFlow<List<DriveAccount>> = _driveAccounts.asStateFlow()

    // —— 应用内夸克扫码登录会话（播放鉴权失败时自动弹出）——
    private val _qrLogin = MutableStateFlow<QrLoginUiState?>(null)
    val qrLogin: StateFlow<QrLoginUiState?> = _qrLogin.asStateFlow()
    @Volatile private var qrSession: QuarkQrLogin.Session? = null
    /** 扫码成功后要重播的上下文（播放鉴权失败时暂存）。 */
    @Volatile private var pendingReplay: (() -> Unit)? = null

    // —— 直播线路（订阅 lives 字段）——
    private val _liveSources = MutableStateFlow<List<LiveSource>>(emptyList())
    val liveSources: StateFlow<List<LiveSource>> = _liveSources.asStateFlow()

    // —— 全局搜索请求：详情页「全源搜索 / 演职员点击 / 相关推荐」跳到搜索 Tab 并带入关键词 ——
    private val _searchRequest = MutableStateFlow<String?>(null)
    val searchRequest: StateFlow<String?> = _searchRequest.asStateFlow()
    /** 从任意页面触发全源搜索（对齐上游 detail_page「全源搜索 / 点击演员」）。 */
    fun requestGlobalSearch(query: String) { _searchRequest.value = query }
    fun consumeSearchRequest() { _searchRequest.value = null }

    // —— 页面导航栈：空=主 Tab 根页面；非空=压入的二/三/四级页面（栈顶即当前显示）——
    private val _nav = MutableStateFlow<List<NavRoute>>(emptyList())
    val nav: StateFlow<List<NavRoute>> = _nav.asStateFlow()
    fun pushRoute(route: NavRoute) { _nav.value = _nav.value + route }
    fun popRoute() { if (_nav.value.isNotEmpty()) _nav.value = _nav.value.dropLast(1) }
    fun replaceTop(route: NavRoute) {
        _nav.value = if (_nav.value.isEmpty()) listOf(route) else _nav.value.dropLast(1) + route
    }
    fun popToRoot() { _nav.value = emptyList() }

    // 订阅顶层 spider 字段（全局 JAR），prepareJar 时下载并交给引擎。
    @Volatile
    private var globalSpider = ""

    // 已准备好的站点 JAR 绝对路径列表（--serve / --hold 共用）。
    @Volatile private var preparedJarList = ""

    @Volatile
    var bridge: SpiderHostBridge? = null
        private set

    // 防止并发请求同时触发多次引擎重启（JVM 进程只应有一个）。
    @Volatile private var engineRestarting = false

    init {
        // 启动时先把已保存的网盘登录态写进蜘蛛读取的通道，再起引擎。
        DriveLogin.sync(_driveAccounts.value, cachedExt())
        // 启动时读缓存订阅（离线秒显）
        val cached = DesktopPaths.subscriptionFile()
        if (cached.exists()) {
            runCatching {
                val text = cached.readText()
                val sites = parseSubscription(text)
                globalSpider = parseGlobalSpider(text)
                _liveSources.value = parseLiveSources(text)
                if (sites.isNotEmpty()) {
                    _sites.value = sites
                    ensureActiveSite(sites)
                    _status.value = "${sites.size} 个站点（缓存，准备引擎…）"
                    DesktopLog.log("AppState", "载入缓存订阅 ${sites.size} 站")
                    startEngine() // 冷启动后台准备引擎（含 JAR 下载/转换，可能较慢）
                }
            }.onFailure { DesktopLog.warn("AppState", "缓存订阅解析失败: ${it.message}") }
        }
    }

    /** 从缓存订阅里取当前站点 ext，用于 Cloud-drive 通道定位相对配置路径。 */
    private fun cachedExt(): String = runCatching {
        val f = DesktopPaths.subscriptionFile()
        if (!f.exists()) return ""
        val text = f.readText().trim()
        if (text.startsWith("[")) return ""
        json.decodeFromString<SubscriptionWrapper>(text).pick().firstOrNull()?.ext.orEmpty()
    }.getOrDefault("")

    // ==================== 网盘登录 ====================

    /** 保存Cookie/Token；返回 null 表示成功，否则为给用户看的校验错误。 */
    fun saveDriveCookie(provider: String, raw: String): String? {
        val error = DriveLogin.validate(provider, raw)
        if (error != null) return error
        val value = if (DriveLogin.provider(provider)?.token == true) {
            raw.trim().trim('"', '\'').removePrefix("Bearer ")
        } else DriveLogin.normalize(raw)
        val account = DriveAccount(provider, DriveLogin.provider(provider)?.label ?: provider,
            value, System.currentTimeMillis())
        val list = _driveAccounts.value.filterNot { it.provider.equals(provider, true) } + account
        _driveAccounts.value = list
        DriveLogin.save(list)
        DriveLogin.sync(list, cachedExt())
        DesktopLog.log("DriveLogin", "已保存 ${account.label} 登录态并同步到蜘蛛")
        return null
    }

    fun removeDriveCookie(provider: String) {
        val list = _driveAccounts.value.filterNot { it.provider.equals(provider, true) }
        _driveAccounts.value = list
        DriveLogin.save(list)
        DriveLogin.sync(list, cachedExt())
        DesktopLog.log("DriveLogin", "已清除 ${DriveLogin.provider(provider)?.label ?: provider} 登录态")
    }

    fun driveCookie(provider: String): String =
        _driveAccounts.value.firstOrNull { it.provider.equals(provider, true) }?.cookie.orEmpty()

    // ==================== 应用内扫码登录（夸克）====================

    /** 手动打开扫码登录（功能页入口）。 */
    fun startQrLogin(onLoggedIn: (() -> Unit)? = null) {
        pendingReplay = onLoggedIn
        _qrLogin.value = QrLoginUiState()
        scope.launch {
            when (val r = QuarkQrLogin.start()) {
                is QuarkQrLogin.StartResult.Ok -> {
                    qrSession = r.session
                    currentQrPng = r.png
                    _qrLogin.value = QrLoginUiState(message = "请用夸克 App 扫码登录", qrPng = r.png)
                    pollQrLoop(r.session)
                }
                is QuarkQrLogin.StartResult.Fail -> {
                    _qrLogin.value = QrLoginUiState(message = r.message, expired = true)
                }
            }
        }
    }

    private suspend fun pollQrLoop(session: QuarkQrLogin.Session) {
        var ticks = 0
        val maxTicks = 150 // 2s * 150 = 5 分钟
        while (ticks++ < maxTicks && qrSession === session) {
            kotlinx.coroutines.delay(2000)
            when (val r = QuarkQrLogin.poll(session)) {
                is QuarkQrLogin.Result.Progress -> {
                    _qrLogin.value = QrLoginUiState(message = r.message, qrPng = currentQrPng)
                }
                is QuarkQrLogin.Result.LoggedIn -> {
                    saveDriveCookie("quark", r.cookie)
                    _qrLogin.value = QrLoginUiState(message = "登录成功，正在加载…", loggedIn = true)
                    kotlinx.coroutines.delay(600)
                    closeQrLogin(launchReplay = true)
                    return
                }
                is QuarkQrLogin.Result.Expired -> {
                    _qrLogin.value = QrLoginUiState(message = r.message, expired = true)
                    return
                }
                is QuarkQrLogin.Result.Failed -> {
                    _qrLogin.value = QrLoginUiState(message = r.message, expired = true)
                    return
                }
            }
        }
    }

    /** 缓存当前二维码 PNG，轮询刷新文案时保留图片。 */
    @Volatile private var currentQrPng: ByteArray? = null

    /** 二维码过期后刷新。 */
    fun refreshQrLogin() {
        val replay = pendingReplay
        startQrLogin(replay)
    }

    fun closeQrLogin(launchReplay: Boolean = false) {
        qrSession?.close()
        qrSession = null
        currentQrPng = null
        _qrLogin.value = null
        val replay = pendingReplay
        pendingReplay = null
        if (launchReplay) replay?.invoke()
    }

    /** 取链结果是否为网盘鉴权失败（需要登录）。 */
    private fun isAuthRequired(raw: String): Boolean {
        val lower = raw.lowercase()
        return (lower.contains("auth") || lower.contains("cookie") || lower.contains("配置中心") ||
            lower.contains("登录")) && (lower.contains("quark") || lower.contains("夸克") ||
            lower.contains("uc") || lower.contains("baidu") || lower.contains("百度") ||
            lower.contains("115") || lower.contains("bili") || lower.contains("cookie"))
    }

    /** 检测到鉴权失败时弹出扫码框，登录成功后重播。返回 true 表示已拦截。 */
    fun maybePromptLoginOnAuthFailure(raw: String, replay: (() -> Unit)?): Boolean {
        if (!isAuthRequired(raw)) return false
        DesktopLog.log("DriveLogin", "检测到网盘鉴权失败，弹出扫码登录：$raw".take(160))
        startQrLogin(replay)
        return true
    }

    // 老板键：由 AppShell 的全局按键处理切换，隐藏后主界面显示空白。
    private val _bossHidden = MutableStateFlow(false)
    val bossHidden: StateFlow<Boolean> = _bossHidden.asStateFlow()
    fun toggleBossHidden() { _bossHidden.value = !_bossHidden.value }

    /** 从 URL 或本地文本导入订阅。 */
    fun importSubscription(input: String) {
        scope.launch {
            _status.value = "导入中…"
            runCatching {
                val text = if (input.trim().startsWith("http")) {
                    val req = Request.Builder().url(input.trim()).build()
                    http.newCall(req).execute().use { it.body?.string().orEmpty() }
                } else input
                if (text.isBlank()) throw IllegalStateException("订阅内容为空")
                val sites = parseSubscription(text)
                if (sites.isEmpty()) throw IllegalStateException("未解析出站点")
                DesktopPaths.subscriptionFile().writeText(text)
                DriveLogin.sync(_driveAccounts.value, cachedExt())
                globalSpider = parseGlobalSpider(text)
                _liveSources.value = parseLiveSources(text)
                _sites.value = sites
                ensureActiveSite(sites)
                _status.value = "已导入 ${sites.size} 个站点"
                DesktopLog.log("AppState", "导入订阅成功 ${sites.size} 站")
                // 就绪后后台启动引擎
                startEngine()
            }.onFailure { e ->
                _status.value = "导入失败: ${e.message?.take(40)}"
                DesktopLog.warn("AppState", "导入失败: ${e.message}")
            }
        }
    }

    /**
     * 导入预览（对齐上游 import_sheet.dart::_confirmPreview）：先拉取/解析订阅，
     * 与当前站点按 key 比对算出新增/删除/修改，确认后才落盘。全程不改动现有配置。
     */
    data class ImportPreview(
        val rawText: String,
        val name: String,
        val siteCount: Int,
        val liveCount: Int,
        val added: Int,
        val removed: Int,
        val changed: Int,
    )

    private suspend fun resolveSubscriptionInput(input: String): String {
        val trimmed = input.trim()
        return if (trimmed.startsWith("http", ignoreCase = true)) {
            val req = Request.Builder().url(trimmed).build()
            http.newCall(req).execute().use { it.body?.string().orEmpty() }
        } else trimmed
    }

    fun previewSubscription(input: String, name: String, onResult: (Result<ImportPreview>) -> Unit) {
        scope.launch {
            runCatching {
                val text = resolveSubscriptionInput(input)
                if (text.isBlank()) error("订阅内容为空")
                val sites = parseSubscription(text)
                if (sites.isEmpty()) error("未解析出站点")
                val old = _sites.value.associateBy { it.key }
                val newMap = sites.associateBy { it.key }
                val added = newMap.keys.count { it !in old }
                val removed = old.keys.count { it !in newMap }
                val changed = newMap.count { (k, v) ->
                    old[k]?.let { it.api != v.api || it.ext != v.ext || it.name != v.name } ?: false
                }
                ImportPreview(text, name, sites.size, parseLiveSources(text).size, added, removed, changed)
            }.onSuccess { onResult(Result.success(it)) }
                .onFailure { onResult(Result.failure(it)) }
        }
    }

    /** 确认预览后落盘：复用 importSubscription 的落盘与引擎启动流程。 */
    fun commitSubscription(preview: ImportPreview) {
        scope.launch {
            runCatching {
                DesktopPaths.subscriptionFile().writeText(preview.rawText)
                DriveLogin.sync(_driveAccounts.value, cachedExt())
                globalSpider = parseGlobalSpider(preview.rawText)
                _liveSources.value = parseLiveSources(preview.rawText)
                val sites = parseSubscription(preview.rawText)
                _sites.value = sites
                ensureActiveSite(sites)
                _status.value = "已导入 ${sites.size} 个站点"
                DesktopLog.log("AppState", "导入订阅成功 ${sites.size} 站（${preview.name}）")
                startEngine()
            }.onFailure { e ->
                _status.value = "导入失败: ${e.message?.take(40)}"
                DesktopLog.warn("AppState", "导入失败: ${e.message}")
            }
        }
    }

    /** 解析订阅顶层 spider 字段（全局 JAR spec）。 */
    private fun parseGlobalSpider(text: String): String = runCatching {
        val raw = text.trim()
        if (raw.startsWith("[")) return@runCatching ""
        json.decodeFromString<SubscriptionWrapper>(raw).spider
    }.getOrDefault("")

    /** 解析订阅里的直播线路（lives / live 字段）。 */
    private fun parseLiveSources(text: String): List<LiveSource> = runCatching {
        val raw = text.trim()
        if (raw.startsWith("[")) return@runCatching emptyList()
        json.decodeFromString<SubscriptionWrapper>(raw).pickLives()
    }.getOrDefault(emptyList())

    /** 解析订阅 JSON：用 @Serializable 直接 decode，兼容纯数组与常见包裹层。 */
    private fun parseSubscription(text: String): List<Site> {
        val raw = text.trim()
        val parsed = runCatching { json.decodeFromString<List<Site>>(raw).filter { it.key.isNotBlank() } }
            .getOrNull()
        if (parsed != null && parsed.isNotEmpty()) return parsed
        val wrapped = json.decodeFromString<SubscriptionWrapper>(raw).pick()
            .filter { it.key.isNotBlank() }
        if (wrapped.isEmpty()) throw IllegalStateException("未解析出站点")
        return wrapped
    }

    /** 启动 JVM 桥：把站点的 jar 拼成 classpath 交给 SpiderHost --serve。 */
    fun startEngine() {
        if (_engine.value == EngineState.Preparing || _engine.value == EngineState.Ready) return
        scope.launch {
            _engine.value = EngineState.Preparing
            _status.value = "正在准备解析引擎…"
            runCatching {
                val sites = _sites.value
                // 下载订阅声明的 JAR → dex2jar 转换 → 合并 assets → 拼绝对路径。
                // 加固壳 ARM .so 由 SpiderHost 内的 native-bridge + unidbg 首次解包。
                val jarList = JarManager.prepareJarList(sites, globalSpider) { msg ->
                    _status.value = msg
                }.getOrThrow()
                preparedJarList = jarList
                val bridge = SpiderHostBridge.create(jarList).getOrThrow()
                bridge.start()
                this@AppState.bridge = bridge
                // 收集蜘蛛对话框事件：dialogShown → 弹窗，dialogDismissed → 关闭。
                collectDialogEvents(bridge)
                _engine.value = if (bridge.isAlive()) EngineState.Ready else EngineState.Failed
                _status.value = if (bridge.isAlive()) "解析引擎就绪 · ${sites.size} 站" else "引擎启动失败"
                DesktopLog.log("AppState", "引擎状态 ${_engine.value}, jarList=${jarList.take(120)}")
            }.onFailure { e ->
                _engine.value = EngineState.Failed
                _status.value = "引擎失败: ${e.message?.take(40)}"
                DesktopLog.warn("AppState", "引擎启动失败: ${e.message}")
            }
        }
    }

    /**
     * 引擎自愈：常驻 JVM 意外退出后，复用已生成的 jarList 重建桥（不重复下载/解包）。
     * 并发请求共用一次重启，避免同时拉起多个 JVM。返回重建后是否就绪。
     */
    private suspend fun restartEngineBlocking(): Boolean {
        // 已有人正在重启：轮询等待其完成（最多 30 秒）。
        if (engineRestarting) {
            repeat(150) {
                if (!engineRestarting && bridge?.isAlive() == true) return true
                delay(200)
            }
            return bridge?.isAlive() == true
        }
        val jarList = preparedJarList
        if (jarList.isBlank()) {
            // 还没准备过 JAR（极端情况），走完整启动流程。
            startEngine()
            repeat(150) {
                if (bridge?.isAlive() == true) return true
                delay(200)
            }
            return false
        }
        engineRestarting = true
        _engine.value = EngineState.Preparing
        _status.value = "解析引擎已退出，正在自动重启…"
        val ok = try {
            val old = bridge
            runCatching { old?.shutdown() }
            val nb = SpiderHostBridge.create(jarList).getOrThrow()
            nb.start()
            bridge = nb
            collectDialogEvents(nb)
            val alive = nb.isAlive()
            DesktopLog.log("AppState", "引擎自动重启 ${if (alive) "成功" else "失败"}")
            alive
        } catch (e: Throwable) {
            DesktopLog.warn("AppState", "引擎自动重启失败: ${e.message}")
            false
        } finally {
            engineRestarting = false
        }
        _engine.value = if (ok) EngineState.Ready else EngineState.Failed
        _status.value = if (ok) "解析引擎已恢复 · ${_sites.value.size} 站" else "引擎重启失败，请重试"
        return ok
    }

    /**
     * 调用蜘蛛方法。args[0] 固定传 ext（SpiderHost 里 init 消费），真实参数随后。
     * 结果通过 onResult 回传（主线程由 Compose 负责切换）。
     * 若常驻 JVM 意外退出，自动重建引擎后重试一次，避免永久卡在「解析引擎未就绪」。
     */
    fun callSpider(
        site: Site,
        method: String,
        vararg realArgs: String,
        onResult: (Result<String>) -> Unit,
    ) {
        val current = bridge
        if (current == null || !current.isAlive()) {
            scope.launch {
                _status.value = "解析引擎已退出，正在恢复…"
                if (!restartEngineBlocking()) {
                    onResult(Result.failure(IllegalStateException("解析引擎未就绪")))
                    return@launch
                }
                invokeSpiderOnce(site, method, *realArgs, onResult = onResult)
            }
            return
        }
        scope.launch { invokeSpiderOnce(site, method, *realArgs, onResult = onResult) }
    }

    /** 单次蜘蛛调用；若调用过程中 JVM 退出，触发自愈并重试一次。 */
    private suspend fun invokeSpiderOnce(
        site: Site,
        method: String,
        vararg realArgs: String,
        onResult: (Result<String>) -> Unit,
        retried: Boolean = false,
    ) {
        val b = bridge ?: run {
            onResult(Result.failure(IllegalStateException("解析引擎未就绪")))
            return
        }
        val args = buildList { add(site.ext); addAll(realArgs) }
        val result = runCatching {
            val reply = b.call(site.className, method, args, timeoutMs = 60_000)
            if (!reply.ok) throw IllegalStateException(reply.data.take(200))
            reply.data
        }
        // JVM 进程在调用中退出 → 自愈后重试一次。
        if (!retried && result.exceptionOrNull()?.message?.contains("JVM 进程已退出") == true) {
            if (restartEngineBlocking()) {
                invokeSpiderOnce(site, method, *realArgs, onResult = onResult, retried = true)
                return
            }
        }
        onResult(result)
    }

    /** 蜘蛛调试：直接调用指定类/方法，不做首页解析。 */
    fun debugCall(className: String, method: String, args: List<String>, onResult: (Result<String>) -> Unit) {
        val b = bridge
        if (b == null || !b.isAlive()) {
            onResult(Result.failure(IllegalStateException("解析引擎未就绪")))
            return
        }
        scope.launch {
            runCatching {
                val reply = b.call(className, method, args, timeoutMs = 90_000)
                if (!reply.ok) throw IllegalStateException(reply.data.take(400))
                reply.data
            }.also(onResult)
        }
    }

    /** 拉取站点首页分类与视频列表。 */
    fun loadHome(site: Site, onResult: (Result<HomeResult>) -> Unit) {
        callSpider(site, "homeContent") { res ->
            onResult(res.map { parseDesktopHome(it) })
        }
    }

    /** 拉取分类内容（二级页：categoryContent(tid, page, extend)）。 */
    fun loadCategory(site: Site, categoryId: String, page: String = "1", filters: String = "", onResult: (Result<HomeResult>) -> Unit) {
        callSpider(site, "categoryContent", categoryId, page, filters) { res ->
            onResult(res.map { parseDesktopHome(it) })
        }
    }

    /** 拉取筛选配置（对齐上游 homeContent 的 filters 字段，供分类页筛选项用）。 */
    fun loadHomeWithFilters(site: Site, onResult: (Result<HomeResult>) -> Unit) {
        callSpider(site, "homeContent") { res -> onResult(res.map { parseDesktopHome(it) }) }
    }

    /**
     * 拉取影片详情（二级详情页）：detailContent(id)。
     * 对齐 Android AppViewModel.loadDetail —— 用详情返回的完整 Vod 覆盖列表里的简版条目。
     */
    fun loadDetail(site: Site, vod: VodBrief, onResult: (Result<VodBrief>) -> Unit) {
        callSpider(site, "detailContent", vod.id) { res ->
            onResult(res.map { raw ->
                parseDesktopDetail(raw, site.key).firstOrNull() ?: vod
            })
        }
    }

    // 当前对话框宿主：常驻桥为主，扫码取链期间切到 PlaybackScanSession。
    @Volatile private var scanSession: PlaybackScanSession? = null
    private val dialogTarget: DialogCommandTarget? get() = scanSession ?: bridge

    /** 把用户在蜘蛛对话框上的操作回传宿主（CoroutineScope 内发起，避免阻塞 UI）。 */
    fun dialogClick(node: String) = scope.launch { dialogTarget?.sendUiCommand("click", node = node) }
    fun dialogInput(node: String, text: String) = scope.launch { dialogTarget?.sendUiCommand("input", node = node, text = text) }
    fun dialogCheck(node: String, checked: Boolean) = scope.launch { dialogTarget?.sendUiCommand("check", node = node, checked = checked) }
    fun dialogButton(which: Int, dlg: String) = scope.launch { dialogTarget?.sendUiCommand("button", which = which, dlg = dlg) }
    fun dialogDismiss(dlg: String) = scope.launch {
        dialogTarget?.sendUiCommand(if (dialogCancelable) "cancel" else "dismiss", dlg = dlg)
        _dialog.value = null
    }

    /** 当前对话框是否允许点外部关闭（来自 dialogShown 事件）。 */
    private var dialogCancelable: Boolean = true

    /** 是否需要交互式扫码取链（对齐上游 _usesWindowsNativePlaybackScan：夸克/夸父/UC 智选）。 */
    private fun needsPlaybackScan(flag: String): Boolean {
        val lower = flag.lowercase()
        return flag.contains("夸父") || flag.contains("夸克") || lower.contains("quark") ||
            Regex("(优汐|uc).*智", RegexOption.IGNORE_CASE).containsMatchIn(flag)
    }

    /** 订阅扫码会话事件（复用常驻桥的事件收集逻辑）。 */
    private fun collectDialogEvents(target: DialogCommandTarget) {
        scope.launch {
            target.events.onEach { ev ->
                if (ev.ev == "dialogShown") {
                    dialogCancelable = ev.cancelable
                    _dialog.value = ev
                } else if (ev.ev == "dialogDismissed" && _dialog.value?.id == ev.id) {
                    _dialog.value = null
                }
            }.catch { e -> DesktopLog.warn("AppState", "对话框事件流异常: ${e.message}") }.collect()
        }
    }

    /** 取链并调用本机播放器播放。返回诊断信息。 */
    fun play(site: Site, flag: String, playId: String, title: String = "", vod: VodBrief? = null) {
        val onResult: (Result<String>) -> Unit = { res ->
            res.onSuccess { raw ->
                val pr = parseDesktopPlayResult(raw)
                if (!pr.url.isNullOrBlank()) {
                    if (vod != null) addHistory(site, vod, flag)
                    DesktopPlayer.play(
                        DesktopPlayer.PlayRequest(pr.url!!, pr.headers, title.ifBlank { site.displayName })
                    ).onFailure { e -> DesktopLog.warn("AppState", "播放失败: ${e.message}") }
                } else {
                    DesktopLog.warn("AppState", "取链结果无可播地址: ${raw.take(120)}")
                    // 网盘鉴权失败 → 自动弹扫码登录，成功后重播当前剧集。
                    val replay = { play(site, flag, playId, title, vod) }
                    if (!maybePromptLoginOnAuthFailure(raw, replay)) {
                        DesktopLog.warn("AppState", "取链失败（非鉴权）: ${raw.take(120)}")
                    }
                }
            }.onFailure { e -> DesktopLog.warn("AppState", "取链失败: ${e.message}") }
        }
        if (needsPlaybackScan(flag)) {
            // 交互式扫码：单独 --hold 会话（常驻桥同步执行会与 UI 命令读竞争死锁）。
            scope.launch {
                _status.value = "正在准备扫码取链…"
                val session = PlaybackScanSession.create(
                    preparedJarList, site.className, site.ext, flag, playId,
                ).getOrElse { e ->
                    onResult(Result.failure(e)); return@launch
                }
                scanSession = session
                session.start()
                collectDialogEvents(session)
                val result = runCatching { session.awaitResult().getOrThrow() }
                _status.value = "扫码取链完成"
                onResult(result)
                // 注意：不立即 close —— /chunk 取流服务活在该 JVM 内，需等播放结束。
            }
        } else {
            callSpider(site, "playerContent", flag, playId, "", onResult = onResult)
        }
    }

    /**
     * 播放器页专用：取链 + 启动带 IPC 的播放器，返回 controller 供 UI 控制进度/暂停/选集。
     * 取链失败或非 mpv 时返回 null（外部播放器仍可能独立播放）。
     */
    fun playWithControl(
        site: Site, flag: String, playId: String, title: String,
        hwnd: Long = 0L,
        onResult: (Result<MpvController?>) -> Unit,
    ) {
        val pipe = MpvController.newPipeName()
        val finish: (Result<String>) -> Unit = { res ->
            res.onSuccess { raw ->
                val pr = parseDesktopPlayResult(raw)
                if (!pr.url.isNullOrBlank()) {
                    val started = DesktopPlayer.play(
                        DesktopPlayer.PlayRequest(pr.url!!, pr.headers, title, ipcPipe = pipe, hwnd = hwnd)
                    )
                    started.onSuccess {
                        val ctrl = MpvController.attach(pipe)
                        // 连接管道可能要等 mpv 建好（首次释放 117MB 更慢），放到后台线程，
                        // 立即把 controller 交回 UI 进入播放态；进度/暂停等在连上后自然生效。
                        Thread({
                            ctrl.connect()
                            ctrl.startReader()
                        }, "mpv-ipc-connect").apply { isDaemon = true; start() }
                        onResult(Result.success(ctrl))
                    }.onFailure { e -> onResult(Result.failure(e)) }
                } else {
                    // 网盘鉴权失败 → 弹扫码登录，成功后重播（复用同一 onResult）。
                    val replay = { playWithControl(site, flag, playId, title, hwnd, onResult) }
                    if (!maybePromptLoginOnAuthFailure(raw, replay)) {
                        onResult(Result.failure(IllegalStateException("无可播地址: ${raw.take(100)}")))
                    }
                }
            }.onFailure { e -> onResult(Result.failure(e)) }
        }
        if (needsPlaybackScan(flag)) {
            scope.launch {
                _status.value = "正在准备扫码取链…"
                val session = PlaybackScanSession.create(preparedJarList, site.className, site.ext, flag, playId)
                    .getOrElse { onResult(Result.failure(it)); return@launch }
                scanSession = session; session.start(); collectDialogEvents(session)
                finish(session.awaitResult())
            }
        } else {
            callSpider(site, "playerContent", flag, playId, "", onResult = finish)
        }
    }

    /** 播放结束/切换时关闭扫码会话（释放壳内取流服务）。 */
    fun closeScanSession() {
        scanSession?.close()
        scanSession = null
        _dialog.value = null
    }

    // ==================== 追片：历史 / 收藏 ====================

    /** 记录一次播放到历史（无痕模式跳过）；站点+视频ID 去重，最新在前，上限 300。 */
    fun addHistory(site: Site, vod: VodBrief, episodeName: String = "") {
        if (_settings.value.incognito) {
            DesktopLog.log("History", "无痕模式：跳过记录 ${vod.name}")
            return
        }
        val item = HistItem(site.key, site.displayName, vod, episodeName, System.currentTimeMillis())
        val next = listOf(item) + _history.value.filterNot { it.key == item.key }
        _history.value = next.take(300)
        DesktopStore.saveHistory(_history.value)
    }

    fun removeHistory(key: String) {
        _history.value = _history.value.filterNot { it.key == key }
        DesktopStore.saveHistory(_history.value)
    }

    fun clearHistory() {
        _history.value = emptyList()
        DesktopStore.saveHistory(emptyList())
    }

    fun isFavorite(siteKey: String, vod: VodBrief): Boolean {
        val key = "$siteKey|${vod.id.ifBlank { vod.name }}"
        return _favorites.value.any { it.key == key }
    }

    /** 收藏/取消收藏，返回操作后是否为收藏态。 */
    fun toggleFavorite(site: Site, vod: VodBrief): Boolean {
        val item = FavItem(site.key, site.displayName, vod, System.currentTimeMillis())
        val existed = _favorites.value.any { it.key == item.key }
        _favorites.value = if (existed) {
            _favorites.value.filterNot { it.key == item.key }
        } else {
            listOf(item) + _favorites.value
        }
        DesktopStore.saveFavorites(_favorites.value)
        return !existed
    }

    fun removeFavorite(key: String) {
        _favorites.value = _favorites.value.filterNot { it.key == key }
        DesktopStore.saveFavorites(_favorites.value)
    }

    fun clearFavorites() {
        _favorites.value = emptyList()
        DesktopStore.saveFavorites(emptyList())
    }

    // ==================== 搜索历史 ====================

    fun addSearchHistory(keyword: String) {
        val k = keyword.trim()
        if (k.isEmpty()) return
        _searchHistory.value = (listOf(k) + _searchHistory.value.filterNot { it == k }).distinct().take(12)
        DesktopStore.saveSearchHistory(_searchHistory.value)
    }

    fun clearSearchHistory() {
        _searchHistory.value = emptyList()
        DesktopStore.saveSearchHistory(emptyList())
    }

    // ==================== 设置 ====================

    fun updateSettings(block: (DesktopSettings) -> DesktopSettings) {
        val next = block(_settings.value)
        _settings.value = next
        DesktopStore.saveSettings(next)
        // 播放器自定义路径同步给 DesktopPlayer（其 detect 优先读该文件或内置 mpv）。
        DesktopPaths.root().let { dir ->
            val f = java.io.File(dir, "player-path.txt")
            runCatching {
                if (next.playerPath.isBlank()) { if (f.exists()) f.delete() }
                else f.writeText(next.playerPath.trim().trim('"'))
            }
        }
    }

    /** 内容过滤（对齐上游 ContentFilter）：按片名屏蔽关键词，返回过滤后的列表。 */
    fun filterVods(vods: List<VodBrief>): List<VodBrief> {
        val s = _settings.value
        if (!s.filterEnabled || s.blockedList.isEmpty()) return vods
        return vods.filterNot { vod -> s.blockedList.any { w -> vod.name.contains(w, ignoreCase = true) } }
    }

    // ==================== 全站并发搜索 ====================

    data class SearchHit(val site: Site, val vod: VodBrief)

    /**
     * 全站并发搜索（对齐 Android Repository.search 的并发+分批回填）。
     * 每个可搜索站点并发调用 searchContent，任一站点出结果即通过 onBatch 回填；
     * generation 自增用于丢弃旧关键词的迟到结果。
     */
    fun searchAll(
        query: String,
        onBatch: (List<SearchHit>) -> Unit,
        onDone: (Int) -> Unit = {},
    ): Int {
        val gen = searchGeneration.incrementAndGet()
        val keywords = query.trim()
        if (keywords.isEmpty()) { onBatch(emptyList()); onDone(gen); return gen }
        addSearchHistory(keywords)
        val targets = _sites.value.filter { it.searchable != 0 }
        if (targets.isEmpty()) { onBatch(emptyList()); onDone(gen); return gen }
        val acc = java.util.Collections.synchronizedMap(LinkedHashMap<String, SearchHit>())
        var finished = java.util.concurrent.atomic.AtomicInteger(0)
        targets.forEach { site ->
            scope.launch {
                runCatching {
                    val reply = bridge?.takeIf { it.isAlive() }?.call(
                        site.className, "searchContent",
                        listOf(site.ext, keywords, "1"), timeoutMs = 45_000,
                    )
                    if (reply?.ok == true) {
                        val raw = reply.data.trim()
                        val listJson = if (raw.startsWith("{")) {
                            (json.parseToJsonElement(raw) as? kotlinx.serialization.json.JsonObject)
                                ?.get("list")?.toString() ?: "[]"
                        } else raw
                        val vods = runCatching {
                            json.decodeFromString<List<VodBrief>>(listJson)
                        }.getOrDefault(emptyList())
                        vods
                    } else emptyList()
                }.getOrDefault(emptyList()).let { vods ->
                    if (gen == searchGeneration.get()) {
                        val filtered = filterVods(vods)
                        filtered.forEach { vod ->
                            val key = "${site.key}|${vod.id.ifBlank { vod.name }}"
                            acc.putIfAbsent(key, SearchHit(site, vod))
                        }
                        onBatch(acc.values.toList())
                    }
                }
                if (finished.incrementAndGet() == targets.size && gen == searchGeneration.get()) {
                    onDone(gen)
                }
            }
        }
        return gen
    }

    private val searchGeneration = java.util.concurrent.atomic.AtomicInteger(0)

    // ==================== 直播 ====================

    /** 拉取单条直播线路清单并解析为频道（url 可为清单地址，也可是内联 m3u/txt）。 */
    fun loadLiveChannels(source: LiveSource, onResult: (Result<List<LiveChannel>>) -> Unit) {
        scope.launch {
            val res = runCatching {
                val content = source.url.trim().let { u ->
                    if (u.startsWith("http://") || u.startsWith("https://")) {
                        if (LiveData.isDirectPlaylist(u)) return@let ""
                        val req = Request.Builder().url(u).build()
                        http.newCall(req).execute().use { it.body?.string().orEmpty() }
                    } else u // 内联清单
                }
                if (LiveData.isDirectPlaylist(content) || content.isBlank()) {
                    LiveData.directStream(source.displayName, source.url, source.displayName)
                } else {
                    LiveData.parse(content, source.displayName, source.ua, "")
                }
            }
            onResult(res)
        }
    }

    /** 直播频道直连播放：url + 逐频道 header/ua/referer → 内置 mpv。 */
    fun playLiveChannel(ch: LiveChannel, title: String = "") {
        val headers = ch.header.toMutableMap()
        if (ch.ua.isNotBlank()) headers.putIfAbsent("User-Agent", ch.ua)
        if (ch.referer.isNotBlank()) headers.putIfAbsent("Referer", ch.referer)
        val globalUa = _settings.value.liveUaGlobal.trim()
        if (globalUa.isNotBlank()) headers.putIfAbsent("User-Agent", globalUa)
        DesktopPlayer.play(
            DesktopPlayer.PlayRequest(ch.url, headers, title.ifBlank { ch.name })
        ).onFailure { e -> DesktopLog.warn("Live", "直播播放失败: ${e.message}") }
    }

    /** 直播播放页专用：带 IPC 控制的频道播放。 */
    fun playLiveWithControl(ch: LiveChannel, title: String, hwnd: Long = 0L, onResult: (Result<MpvController?>) -> Unit) {
        val headers = ch.header.toMutableMap()
        if (ch.ua.isNotBlank()) headers.putIfAbsent("User-Agent", ch.ua)
        if (ch.referer.isNotBlank()) headers.putIfAbsent("Referer", ch.referer)
        val globalUa = _settings.value.liveUaGlobal.trim()
        if (globalUa.isNotBlank()) headers.putIfAbsent("User-Agent", globalUa)
        val pipe = MpvController.newPipeName()
        DesktopPlayer.play(DesktopPlayer.PlayRequest(ch.url, headers, title, ipcPipe = pipe, hwnd = hwnd))
            .onSuccess {
                val ctrl = MpvController.attach(pipe)
                Thread({
                    ctrl.connect(); ctrl.startReader()
                }, "mpv-ipc-connect-live").apply { isDaemon = true; start() }
                onResult(Result.success(ctrl))
            }
            .onFailure { onResult(Result.failure(it)) }
    }
}

/** 剧集条目（对齐 Android data.Episode / 上游 VodPlayUrl）。 */
@Serializable
data class Episode(
    val name: String = "",
    val url: String = "",
    val flag: String = "",
    val headers: Map<String, String> = emptyMap(),
)

/**
 * 视频条目（对齐 Android data.Vod / 上游 VodItem）。
 * 新增字段均带默认值，兼容历史/收藏旧 JSON 反序列化。
 */
@Serializable
data class VodBrief(
    @kotlinx.serialization.SerialName("vod_id") val id: String = "",
    @kotlinx.serialization.SerialName("vod_name") val name: String = "",
    @kotlinx.serialization.SerialName("vod_pic") val pic: String = "",
    @kotlinx.serialization.SerialName("vod_remarks") val remarks: String = "",
    @kotlinx.serialization.SerialName("vod_play_from") val playFrom: String = "",
    @kotlinx.serialization.SerialName("vod_play_url") val playUrl: String = "",
    @kotlinx.serialization.SerialName("vod_type") val type: String = "",
    @kotlinx.serialization.SerialName("vod_year") val year: String = "",
    @kotlinx.serialization.SerialName("vod_area") val area: String = "",
    @kotlinx.serialization.SerialName("vod_actor") val actor: String = "",
    @kotlinx.serialization.SerialName("vod_director") val director: String = "",
    @kotlinx.serialization.SerialName("vod_content") val description: String = "",
    @kotlinx.serialization.SerialName("type_id") val categoryId: String = "",
    @kotlinx.serialization.SerialName("vod_tag") val vodTag: String = "",
    val episodes: List<Episode> = emptyList(),
    val isFolder: Boolean = false,
    val action: String = "",
) {
    /** 首个播放源的 flag 与 playId（vod_play_url 形如 "集1$url1#集2$url2"）。 */
    fun firstPlay(): Pair<String, String> {
        val ep = episodes.firstOrNull()
        if (ep != null && ep.url.isNotBlank()) return ep.flag.ifBlank { flags().firstOrNull() ?: "播放" } to ep.url
        val sep = Char(36).toString().repeat(3) // TVBox 三美元分隔符（$），避免字符串模板解析
        val flags = flags()
        val flag = flags.firstOrNull() ?: return "" to ""
        val blocks = playUrl.split(sep)
        val firstUrlBlock = blocks.firstOrNull().orEmpty()
        val firstItem = firstUrlBlock.split('#').firstOrNull().orEmpty()
        val playId = if ('$' in firstItem) firstItem.substringAfter('$') else firstItem
        return flag to playId
    }

    fun flags(): List<String> =
        playFrom.split(Char(36).toString().repeat(3)).filter { it.isNotBlank() }
            .ifEmpty { episodes.map { it.flag }.distinct().filter { it.isNotBlank() } }

    val score get() = remarks.ifBlank { "暂无评分" }
}

/** 筛选组（对齐上游 filters：name=key，values=可展示的筛选项文本）。 */
data class FilterGroup(val name: String, val values: List<String>)

/** 分类项：保留 type_id，首页点分类可直接调 categoryContent(tid, page, extend)。 */
data class CategoryItem(
    val id: String,
    val name: String,
    val filters: List<FilterGroup> = emptyList(),
)

/** 首页解析结果：视频列表 + 分类名 + 分类项 + 筛选项 + 总页数。 */
data class HomeResult(
    val vods: List<VodBrief>,
    val categories: List<String>,
    val categoryItems: List<CategoryItem> = emptyList(),
    val filterGroups: List<FilterGroup> = emptyList(),
    val pageCount: Int = 1,
)

/** 解析 homeContent 返回 JSON（{"class":[...],"list":[...],"filters":{...}}）。 */
fun parseDesktopHome(raw: String): HomeResult = runCatching {
    val obj = playJson.parseToJsonElement(raw.trim()) as? kotlinx.serialization.json.JsonObject
        ?: return HomeResult(emptyList(), emptyList())
    fun primitive(o: kotlinx.serialization.json.JsonObject?, vararg keys: String): String {
        if (o == null) return ""
        for (k in keys) {
            val v = o[k] as? kotlinx.serialization.json.JsonPrimitive ?: continue
            if (v.content.isNotBlank()) return v.content
        }
        return ""
    }
    // filters 以 type_id 为键；与上游 SortClass.filters 一致，筛选项只取展示文本。
    val filterMap = mutableMapOf<String, List<FilterGroup>>()
    (obj["filters"] as? kotlinx.serialization.json.JsonObject)?.entries?.forEach { (tid, gv) ->
        val groups = mutableListOf<FilterGroup>()
        (gv as? kotlinx.serialization.json.JsonObject)?.entries?.forEach { (_, one) ->
            val g = one as? kotlinx.serialization.json.JsonObject ?: return@forEach
            val name = primitive(g, "key", "name").ifBlank { return@forEach }
            val values = mutableListOf<String>()
            g.entries.forEach { (k, v) ->
                if (k == "key" || k == "name") return@forEach
                (v as? kotlinx.serialization.json.JsonArray)?.forEach { pair ->
                    val arr = pair as? kotlinx.serialization.json.JsonArray ?: return@forEach
                    val label = (arr.getOrNull(1) as? kotlinx.serialization.json.JsonPrimitive)?.content
                        ?: (arr.getOrNull(0) as? kotlinx.serialization.json.JsonPrimitive)?.content
                    if (!label.isNullOrBlank()) values.add(label)
                }
            }
            if (values.isNotEmpty()) groups.add(FilterGroup(name, values))
        }
        if (groups.isNotEmpty()) filterMap[tid] = groups
    }
    // 分类支持数组与对象两种形态（对齐 Android VodParser.parseCategories）。
    val categoryItems = when (val c = obj["class"] ?: obj["classes"]) {
        is kotlinx.serialization.json.JsonArray -> c.mapNotNull { el ->
            val o = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            val name = primitive(o, "type_name", "name")
            if (name.isBlank()) return@mapNotNull null
            CategoryItem(primitive(o, "type_id", "id"), name, filterMap[primitive(o, "type_id", "id")].orEmpty())
        }
        is kotlinx.serialization.json.JsonObject -> c.entries.mapNotNull { (key, v) ->
            val o = v as? kotlinx.serialization.json.JsonObject
            val name = if (o != null) primitive(o, "type_name", "name") else (v as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
            if (name.isBlank()) return@mapNotNull null
            val id = if (o != null) primitive(o, "type_id", "id").ifBlank { key } else key
            CategoryItem(id, name, filterMap[id].orEmpty())
        }
        else -> emptyList()
    }.filter { it.name.isNotBlank() }
    val vods = runCatching {
        playJson.decodeFromString<List<VodBrief>>(obj["list"].toString())
    }.getOrDefault(emptyList())
    val pageCount = listOf("pagecount", "pageCount", "total_page")
        .firstNotNullOfOrNull { k -> (obj[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() }
        ?.coerceAtLeast(1) ?: 1
    HomeResult(vods, categoryItems.map { it.name }, categoryItems, filterMap.values.flatten(), pageCount)
}.getOrDefault(HomeResult(emptyList(), emptyList()))

/**
 * 解析 detailContent 返回 JSON（{"list":[{vod_*,vod_play_from,vod_play_url,vod_play_list}]}）。
 * 对齐 Android VodParser.parseDetail/parseVod/parseEpisodes。
 */
fun parseDesktopDetail(raw: String, siteKey: String = ""): List<VodBrief> = runCatching {
    val obj = playJson.parseToJsonElement(raw.trim()) as? kotlinx.serialization.json.JsonObject
        ?: return emptyList()
    val list = (obj["list"] as? kotlinx.serialization.json.JsonArray)
        ?: (obj["detail"] as? kotlinx.serialization.json.JsonArray)
        ?: return emptyList()
    list.mapNotNull { el ->
        runCatching {
            val o = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            fun s(key: String, alt: String = ""): String =
                (o[key] ?: o[alt])?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }?.trim().orEmpty()
            val episodes = parseDesktopEpisodes(o)
            val tag = s("vod_tag")
            VodBrief(
                id = s("vod_id"), name = s("vod_name", "name").ifBlank { "未命名" },
                pic = s("vod_pic", "pic"), remarks = s("vod_remarks"),
                playFrom = s("vod_play_from", "play_from"), playUrl = s("vod_play_url", "play_url"),
                type = s("vod_type"), year = s("vod_year"), area = s("vod_area"),
                actor = s("vod_actor"), director = s("vod_director"), description = s("vod_content"),
                categoryId = s("type_id"), vodTag = tag, episodes = episodes,
                isFolder = tag == "1" || tag.equals("folder", true) || s("vod_class").equals("folder", true),
                action = s("action"),
            )
        }.getOrNull()
    }
}.getOrDefault(emptyList())

/** 解析剧集：优先结构化 vod_play_list，其次 vod_play_url（$$$ 分线路、# 分集、单 $ 分集名与地址）。 */
private fun parseDesktopEpisodes(o: kotlinx.serialization.json.JsonObject): List<Episode> {
    val d = Char(36)
    val fromList = (o["vod_play_list"] as? kotlinx.serialization.json.JsonArray)?.flatMap { group ->
        val g = group as? kotlinx.serialization.json.JsonObject ?: return@flatMap emptyList()
        val flag = ((g["flag"] ?: g["name"]) as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "播放"
        val urls = g["urls"] as? kotlinx.serialization.json.JsonArray ?: return@flatMap emptyList()
        urls.mapNotNull { u ->
            val ue = u as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            fun us(k: String) = (ue[k] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
            Episode(us("name").ifBlank { "播放" }, us("url"), flag)
        }
    }.orEmpty()
    if (fromList.isNotEmpty()) return fromList

    val from = ((o["vod_play_from"] ?: o["play_from"]) as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
    val raw = ((o["vod_play_url"] ?: o["play_url"]) as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
    if (raw.isBlank()) return emptyList()
    val sep = "$d$d$d"
    val flags = from.split(sep)
    val blocks = raw.split(sep)
    val result = mutableListOf<Episode>()
    for (i in blocks.indices) {
        val flag = flags.getOrNull(i)?.trim()?.takeIf { it.isNotBlank() } ?: "播放"
        for (seg in blocks[i].split('#')) {
            if (seg.isBlank()) continue
            val idx = seg.indexOf(d)
            val name = (if (idx >= 0) seg.substring(0, idx) else seg).trim()
            val url = (if (idx >= 0) seg.substring(idx + 1) else "").trim()
            if (name.isEmpty() && url.isEmpty()) continue
            result += Episode(if (name.isEmpty()) "第${result.size + 1}集" else name, url, flag)
        }
    }
    return result
}

/** 桌面版取链结果（从 playerContent 的 JSON 解析，对齐 Android PlayResult）。 */
data class DesktopPlayResult(
    val url: String?,
    val headers: Map<String, String>,
    val parse: Int,
)

private val playJson = Json { ignoreUnknownKeys = true; isLenient = true }

fun parseDesktopPlayResult(raw: String): DesktopPlayResult {
    val text = raw.trim()
    if (!(text.startsWith("{") || text.startsWith("["))) {
        // 纯 URL，可能带 @Referer= @User-Agent=
        var url = text
        val headers = mutableMapOf<String, String>()
        Regex("""@([A-Za-z0-9-]+)=([^@]*)""").findAll(text).forEach { m ->
            val k = m.groupValues[1].lowercase()
            val v = m.groupValues[2].trim()
            if (k == "referer" || k == "referrer") headers["Referer"] = v
            if (k == "user-agent" || k == "ua") headers["User-Agent"] = v
            if (k == "cookie") headers["Cookie"] = v
        }
        val at = Regex("""@[A-Za-z0-9-]+=""").find(text)
        if (at != null && at.range.first > 0) url = text.substring(0, at.range.first)
        return DesktopPlayResult(url.ifBlank { null }, headers, 0)
    }
    return runCatching {
        val el = playJson.parseToJsonElement(text)
        val obj = el as? kotlinx.serialization.json.JsonObject
            ?: return DesktopPlayResult(null, emptyMap(), 0)
        fun str(key: String) = (obj[key] as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim().orEmpty()
        var url = str("url")
        val headers = mutableMapOf<String, String>()
        (obj["header"] as? kotlinx.serialization.json.JsonObject)?.let { h ->
            h.forEach { (k, v) ->
                (v as? kotlinx.serialization.json.JsonPrimitive)?.content?.let { headers[k] = it }
            }
        }
        // URL 内联头
        val at = Regex("""@[A-Za-z0-9-]+=""").find(url)
        if (at != null && at.range.first > 0) {
            val tail = url.substring(at.range.first + 1)
            url = url.substring(0, at.range.first)
            Regex("""([A-Za-z0-9-]+)=([^@]*)""").findAll(tail).forEach { m ->
                val k = m.groupValues[1].lowercase(); val v = m.groupValues[2].trim()
                if (k == "referer") headers.putIfAbsent("Referer", v)
                if (k == "user-agent" || k == "ua") headers.putIfAbsent("User-Agent", v)
                if (k == "cookie") headers.putIfAbsent("Cookie", v)
            }
        }
        DesktopPlayResult(url.ifBlank { null }, headers, str("parse").toIntOrNull() ?: 0)
    }.getOrDefault(DesktopPlayResult(null, emptyMap(), 0))
}
