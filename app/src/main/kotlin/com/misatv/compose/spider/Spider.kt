package com.misatv.compose.spider

/**
 * Unified spider contract exposed to dynamically loaded jar/dex implementations.
 *
 * A remote artifact must provide a class implementing this interface. The class
 * name is resolved in this order:
 *   1. the `name` token from the spider field (if it looks like a class name)
 *   2. `com.misatv.compose.spider.SpiderImpl`
 *   3. the first loadable class in the dex that implements [Spider]
 *
 * The interface is intentionally small and returns JSON strings so no raw JSON
 * crosses the Pigeon boundary more than once.
 */
interface Spider {
    fun home(params: Map<String, String>): String
    fun category(params: Map<String, String>): String
    fun search(params: Map<String, String>): String
    fun detail(params: Map<String, String>): String
    fun play(params: Map<String, String>): String
    /** v127：上游 Spider.action(String) —— 配置中心 / 网盘扫码登录入口。 */
    fun action(action: String): String = ""
}

/** Typed site configuration passed to a spider call. */
data class SpiderContext(
    val api: String,
    val ext: String,
    val type: Int,
    val searchable: Boolean,
    val quickSearch: Boolean,
    val filterable: Boolean,
    val style: String = "",
) {
    fun toParams(extra: Map<String, String> = emptyMap()): Map<String, String> =
        buildMap {
            put("api", api)
            put("ext", ext)
            put("type", type.toString())
            put("searchable", searchable.toString())
            put("quickSearch", quickSearch.toString())
            put("filterable", filterable.toString())
            put("style", style)
            putAll(extra)
        }
}

/** Thrown when no spider implementation can be resolved from a loaded artifact. */
class SpiderLoadException(message: String, cause: Throwable? = null) : Exception(message, cause)
