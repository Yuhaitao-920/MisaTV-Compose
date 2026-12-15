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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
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

    @Volatile
    var bridge: SpiderHostBridge? = null
        private set

    init {
        // 启动时读缓存订阅（离线秒显）
        val cached = DesktopPaths.subscriptionFile()
        if (cached.exists()) {
            runCatching {
                val sites = parseSubscription(cached.readText())
                if (sites.isNotEmpty()) {
                    _sites.value = sites
                    _status.value = "${sites.size} 个站点（缓存）"
                    DesktopLog.log("AppState", "载入缓存订阅 ${sites.size} 站")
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

    /** 解析订阅 JSON：兼容数组、{sites:[]}、{list:[]}、catvod 的 0 个包裹层。 */
    /** 用 entries 遍历取字段，避开 JsonObject.get 操作符的 API 版本差异。 */
    private fun field(obj: JsonObject, key: String): String =
        obj.entries.firstOrNull { it.key == key }?.value?.let { v ->
            runCatching { v.jsonPrimitive.content }.getOrNull()
        } ?: ""

    private fun parseSubscription(text: String): List<Site> {
        val trimmed = text.substringAfter("{").substringBeforeLast("}")
        var element: JsonElement = json.parseToJsonElement(trimmed)
        // 若有 "sites"/"list"/"sources" 包裹，取其中数组
        if (element is JsonObject) {
            for (key in arrayOf("sites", "list", "sources", "site")) {
                val arr = element.entries.firstOrNull { it.key == key }?.value
                if (arr is JsonArray) { element = arr; break }
            }
        }
        val arr = element as? JsonArray ?: throw IllegalStateException("订阅不是数组")
        return arr.mapNotNull { el ->
            runCatching {
                val o = el as? JsonObject ?: return@runCatching null
                fun s(k: String) = field(o, k)
                fun i(k: String) = s(k).toIntOrNull() ?: 0
                Site(
                    key = s("key"), name = s("name"), api = s("api"), ext = s("ext"),
                    type = i("type"), searchable = if (i("searchable") == 0) 0 else 1,
                    jar = s("jar"), spider = s("spider"),
                )
            }.getOrNull()
        }.filter { it.key.isNotBlank() }
    }

    /** 启动 JVM 桥：把站点的 jar 拼成 classpath 交给 SpiderHost --serve。 */
    fun startEngine() {
        if (_engine.value == EngineState.Preparing || _engine.value == EngineState.Ready) return
        scope.launch {
            _engine.value = EngineState.Preparing
            _status.value = "正在准备解析引擎…"
            runCatching {
                val sites = _sites.value
                // 第一版：SpiderHost 以空 jar 列表常驻（只验证桥链路 + 预热 env）。
                // 站点具体 jar 需要走 payload 解包/下载后拼绝对路径，留待下一里程碑。
                val jarList = ""
                val bridge = SpiderHostBridge.create(jarList).getOrThrow()
                bridge.start()
                this@AppState.bridge = bridge
                _engine.value = if (bridge.isAlive()) EngineState.Ready else EngineState.Failed
                _status.value = if (bridge.isAlive()) "解析引擎就绪 · ${sites.size} 站" else "引擎启动失败"
                DesktopLog.log("AppState", "引擎状态 ${_engine.value}")
            }.onFailure { e ->
                _engine.value = EngineState.Failed
                _status.value = "引擎失败: ${e.message?.take(40)}"
                DesktopLog.warn("AppState", "引擎启动失败: ${e.message}")
            }
        }
    }
}
