package com.misatv.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** 站点配置（字段与上游订阅 JSON 对齐）。 */
@Serializable
data class Site(
    val key: String = "",
    val name: String = "",
    val api: String = "",
    val ext: String = "",
    val type: Int = 0,
    val searchable: Int = 1,
    val jar: String = "",
    val spider: String = "",
) {
    val displayName get() = name.ifBlank { key }
    val isJarSpider get() = spider.isNotBlank() || jar.isNotBlank()
}

/** 订阅对象包裹层（兼容 {"sites":[...]} / {"list":[...]} 等常见格式）。 */
@Serializable
data class SubscriptionWrapper(
    val sites: List<Site> = emptyList(),
    val list: List<Site> = emptyList(),
    val sources: List<Site> = emptyList(),
    val site: List<Site> = emptyList(),
    val spider: String = "",
) {
    fun pick(): List<Site> = sites.ifEmpty { list.ifEmpty { sources.ifEmpty { site } } }
}

/** 引擎状态：决定 UI 显示骨架还是真实内容。 */
enum class EngineState { Idle, Preparing, Ready, Failed }

/**
 * 应用全局状态：订阅导入/持久化、站点列表、JVM 桥生命周期。
 * ViewModel 职责，用 StateFlow 驱动 Compose。
 */
class AppState {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

    private val _sites = MutableStateFlow<List<Site>>(emptyList())
    val sites: StateFlow<List<Site>> = _sites.asStateFlow()

    private val _engine = MutableStateFlow(EngineState.Idle)
    val engine: StateFlow<EngineState> = _engine.asStateFlow()

    private val _status = MutableStateFlow("未导入订阅")
    val status: StateFlow<String> = _status.asStateFlow()

    // 订阅顶层 spider 字段（全局 JAR），prepareJar 时下载并交给引擎。
    @Volatile
    private var globalSpider = ""

    @Volatile
    var bridge: SpiderHostBridge? = null
        private set

    init {
        // 启动时读缓存订阅（离线秒显）
        val cached = DesktopPaths.subscriptionFile()
        if (cached.exists()) {
            runCatching {
                val text = cached.readText()
                val sites = parseSubscription(text)
                globalSpider = parseGlobalSpider(text)
                if (sites.isNotEmpty()) {
                    _sites.value = sites
                    _status.value = "${sites.size} 个站点（缓存，准备引擎…）"
                    DesktopLog.log("AppState", "载入缓存订阅 ${sites.size} 站")
                    startEngine() // 冷启动后台准备引擎（含 JAR 下载/转换，可能较慢）
                }
            }.onFailure { DesktopLog.warn("AppState", "缓存订阅解析失败: ${it.message}") }
        }
    }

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
                globalSpider = parseGlobalSpider(text)
                _sites.value = sites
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

    /** 解析订阅顶层 spider 字段（全局 JAR spec）。 */
    private fun parseGlobalSpider(text: String): String = runCatching {
        val raw = text.trim()
        if (raw.startsWith("[")) return@runCatching ""
        json.decodeFromString<SubscriptionWrapper>(raw).spider
    }.getOrDefault("")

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
                val bridge = SpiderHostBridge.create(jarList).getOrThrow()
                bridge.start()
                this@AppState.bridge = bridge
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
}
