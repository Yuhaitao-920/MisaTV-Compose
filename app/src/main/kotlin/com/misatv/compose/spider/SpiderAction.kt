package com.misatv.compose.spider

import com.misatv.compose.data.AppJson
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * v127：蜘蛛 action() 返回值解析（逐函数对齐上游 movie_parser.dart 的
 * `parseSpiderAction` / `_parseWeb` / `_bareWeb`）。
 *
 * 蜘蛛可能回 JSON、裸 URL、普通文案或 HTML：一律宽容处理，坏数据按「无结果」
 * 返回，让调用方回落普通详情页，绝不抛异常打断点击。
 */
data class SpiderCookieRule(val url: String, val keys: List<String>)

data class SpiderWeb(
    val url: String,
    val mode: String = "browser",
    val cookies: List<SpiderCookieRule> = emptyList(),
) {
    val isView: Boolean get() = mode == "view"
}

data class SpiderActionResult(
    val web: SpiderWeb? = null,
    val msg: String = "",
) {
    val isEmpty: Boolean get() = web == null && msg.isBlank()
}

object SpiderActionParser {
    fun parse(text: String): SpiderActionResult {
        val raw = text.trim()
        if (raw.isEmpty()) return SpiderActionResult()
        bareWeb(raw)?.let { return SpiderActionResult(web = it) }
        if (!raw.startsWith("{")) return SpiderActionResult()
        val root = runCatching { AppJson.parseToJsonElement(raw).jsonObject }.getOrElse { return SpiderActionResult() }
        val code = runCatching { root["code"]?.jsonPrimitive?.content?.toLongOrNull() }.getOrNull()
        val msg = if (code != null && code != 0L) "" else str(root["msg"]).trim()
        val webObj = root["web"]
        val web = when {
            webObj == null -> bareWeb(str(root["url"]))
            webObj is kotlinx.serialization.json.JsonPrimitive -> bareWeb(webObj.content)
            else -> runCatching { parseWeb(webObj.jsonObject) }.getOrNull()
        }
        return SpiderActionResult(web = web, msg = msg)
    }

    private fun str(e: JsonElement?): String =
        runCatching { e?.jsonPrimitive?.content.orEmpty() }.getOrDefault("")

    private fun bareWeb(raw: String): SpiderWeb? {
        val url = raw.trim()
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return null
        if (url.any { it.isWhitespace() }) return null
        return SpiderWeb(url = url)
    }

    private fun parseWeb(obj: kotlinx.serialization.json.JsonObject): SpiderWeb? {
        val url = str(obj["url"]).trim()
        val base = bareWeb(url) ?: return null
        val mode = if (str(obj["mode"]).trim() == "view") "view" else "browser"
        val rules = buildList<SpiderCookieRule> {
            val arr = runCatching { obj["cookie"]?.jsonArray }.getOrNull() ?: return@buildList
            for (item in arr) {
                val group = runCatching { item.jsonObject }.getOrNull() ?: continue
                val keys = runCatching {
                    group["keys"]?.jsonArray?.mapNotNull { runCatching { it.jsonPrimitive.content.trim() }.getOrNull() }
                        ?.filter { it.isNotEmpty() }.orEmpty()
                }.getOrDefault(emptyList())
                if (keys.isEmpty()) continue
                val scope = str(group["url"]).trim().ifBlank { base.url }
                if (!scope.startsWith("http://", true) && !scope.startsWith("https://", true)) continue
                add(SpiderCookieRule(url = scope, keys = keys))
            }
        }
        return base.copy(mode = mode, cookies = rules)
    }
}
