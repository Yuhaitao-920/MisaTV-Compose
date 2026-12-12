package com.misatv.compose.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLEncoder

/**
 * v125：解析接口（parses[]）的纯逻辑与调用链（对齐上游 parse_service.dart）。
 *
 * 顺序对齐旧版 Win-Box：
 *   ① JSON 型接口（type 1/2）GET → POST 表单；
 *   ② 网页型接口（type 0）交给 UI 注入的网页嗅探回调；
 *   ③ 直接嗅探原始地址（无接口时的兜底）。
 *
 * 本地 WebSniffer 是 WebView 异步嗅探，无法在 suspend 链里同步返回，故 sniff 回调
 * 通过 `suspend (url) -> SniffHit?` 注入，由调用方桥接 WebSniffer（或返回 null 跳过）。
 */
object ParseService {
    data class Resolution(
        val url: String = "",
        val headers: Map<String, String> = emptyMap(),
        val via: String = "",
    )

    data class SniffHit(
        val url: String = "",
        val headers: Map<String, String> = emptyMap(),
    )

    private const val MAX_JSON_PARSES = 4
    private const val MAX_PAGE_PARSES = 2
    private const val BUDGET_MS = 45_000L

    /**
     * 解析目标地址。parses 列表来自站点配置；sniff 为网页嗅探回调（可为 null）。
     * v134：上游 parse_play.dart 在解析接口前先处理 hhplayer 原生 bootstrap 页。
     */
    suspend fun resolve(
        parses: List<ParseBean>,
        target: String,
        sniff: (suspend (String) -> SniffHit?)? = null,
        headers: Map<String, String> = emptyMap(),
    ): Resolution? {
        val url = unwrapRelayUrl(target.trim())
        if (url.isEmpty() || !url.matches(Regex("^https?://", RegexOption.IGNORE_CASE))) return null
        if (isMediaUrl(url)) return Resolution(url = url, via = "already-media")

        // v134：巴士动漫 hhplayer 页面自带 bootstrap，按页面自己的 JSON POST 取真实流。
        // 对齐上游 resolveParsedPlay —— 在普通解析接口/网页嗅探之前，且不依赖站点配置 parses。
        if (HhplayerNative.isPage(url)) {
            val direct = HhplayerNative.resolve(url, headers)
            if (!direct.isNullOrBlank()) {
                return Resolution(url = direct, headers = headers, via = "hhplayer-native")
            }
        }

        val deadline = System.currentTimeMillis() + BUDGET_MS
        fun left() = System.currentTimeMillis() < deadline

        val list = parses.filter { p ->
            if (p.name == "超级解析" || p.type == 4) return@filter false
            p.url.trim().matches(Regex("^https?://", RegexOption.IGNORE_CASE))
        }

        for (p in list.filter { it.type == 1 || it.type == 2 }.take(MAX_JSON_PARSES)) {
            if (!left()) break
            val hit = tryJsonParse(p, url)
            if (hit != null) return hit
        }

        if (sniff != null) {
            for (p in list.filter { it.type == 0 }.take(MAX_PAGE_PARSES)) {
                if (!left()) break
                val page = buildParseUrl(p.url, url)
                if (page.isEmpty()) continue
                val hit = sniff(page)
                if (hit != null && !isErrorVideoUrl(hit.url)) {
                    return Resolution(url = hit.url, headers = hit.headers, via = "sniff:${p.name}")
                }
            }
            if (left()) {
                val hit = sniff(url)
                if (hit != null && !isErrorVideoUrl(hit.url)) {
                    return Resolution(url = hit.url, headers = hit.headers, via = "sniff:direct")
                }
            }
        }
        return null
    }

    private suspend fun tryJsonParse(parse: ParseBean, target: String): Resolution? {
        val url = buildParseUrl(parse.url, target)
        if (url.isEmpty()) return null
        try {
            val text = Net.getFast(url)
            val hit = extractParseResult(text)
            if (hit != null) return hit.copy(via = "json:${parse.name}")
        } catch (_: Throwable) {
            // GET 失败继续试 POST
        }
        try {
            val text = Net.postForm(parse.url, mapOf("url" to target))
            val hit = extractParseResult(text)
            if (hit != null) return hit.copy(via = "json:${parse.name}")
        } catch (_: Throwable) {
            // 单接口失败不影响其它接口
        }
        return null
    }

    /** 中继 /play 地址解包成内层 url（对齐上游 unwrapRelayUrl）。 */
    fun unwrapRelayUrl(url: String): String {
        if (!url.matches(Regex("^https?://(127\\.0\\.0\\.1|localhost):\\d+/play", RegexOption.IGNORE_CASE))) return url
        return runCatching {
            val q = url.substringAfter('?', "")
            val inner = q.split('&').firstOrNull { it.startsWith("url=") }?.substringAfter('=')
            if (inner != null && inner.matches(Regex("^https?://", RegexOption.IGNORE_CASE))) decode(inner) else url
        }.getOrDefault(url)
    }

    fun isMediaUrl(url: String): Boolean {
        val value = url.trim()
        if (value.isEmpty() || isErrorVideoUrl(value)) return false
        return Regex("\\.(m3u8|mp4|flv|mkv|mov|m4v|mp2t|ts|m4s)([?#]|$)", RegexOption.IGNORE_CASE).containsMatchIn(value)
    }

    fun isErrorVideoUrl(url: String): Boolean {
        val v = url.lowercase()
        return v.contains("error.mp4") || v.contains("/mizhicdn/video/error")
    }

    fun buildParseUrl(parseUrl: String, target: String): String {
        val base = parseUrl.trim()
        val value = target.trim()
        if (base.isEmpty() || value.isEmpty()) return ""
        if (base.contains("{url}")) return base.replace("{url}", encode(value))
        if (Regex("[=?&/]$").containsMatchIn(base)) return "$base$value"
        return "$base${if (base.contains('?')) '&' else '?'}url=${encode(value)}"
    }

    /** 从解析接口响应里抽取 url + headers（对齐上游 extractParseResult）。 */
    fun extractParseResult(text: String): Resolution? {
        val s = text.trim()
        if (s.isEmpty()) return null
        if (s.matches(Regex("^https?://", RegexOption.IGNORE_CASE)) &&
            !Regex("[\\s<>]").containsMatchIn(s) && !isErrorVideoUrl(s)
        ) return Resolution(url = s)

        val root = runCatching { AppJson.parseToJsonElement(s) }.getOrNull()
            ?: runCatching {
                val m = Regex("\\(([\\s\\S]*)\\)\\s*;?\\s*$").find(s)
                if (m != null) AppJson.parseToJsonElement(m.groupValues[1]) else null
            }.getOrNull()
            ?: return null

        val urls = collectUrls(root)
        if (urls.isEmpty()) return null
        return Resolution(url = urls.first(), headers = extractHeaders(root))
    }

    private val URL_KEYS = setOf(
        "url", "playurl", "play_url", "videourl", "video_url", "video", "src",
        "source", "m3u8", "link", "path", "result", "data",
    )

    private data class Hit(val url: String, val score: Int)

    private fun collectUrls(root: JsonElement): List<String> {
        val hits = mutableListOf<Hit>()
        fun visit(value: JsonElement?, key: String, depth: Int) {
            if (value == null || depth > 6) return
            when (value) {
                is JsonPrimitive -> {
                    var t = value.content.trim()
                    if (t.startsWith("//")) t = "https:$t"
                    if (!t.matches(Regex("^https?://", RegexOption.IGNORE_CASE))) return
                    if (Regex("[\\s<>']").containsMatchIn(t) || isErrorVideoUrl(t)) return
                    var score = 0
                    if (isMediaUrl(t)) score += 4
                    if (URL_KEYS.contains(key.lowercase())) score += 2
                    if (Regex("\\.(html?|php|jsp|aspx?)([?#]|$)", RegexOption.IGNORE_CASE).containsMatchIn(t)) score -= 3
                    hits.add(Hit(t, score))
                }
                is JsonArray -> value.forEach { visit(it, key, depth + 1) }
                is JsonObject -> value.entries.forEach { (k, v) -> visit(v, k, depth + 1) }
                else -> {}
            }
        }
        visit(root, "", 0)
        return hits.sortedByDescending { it.score }.filter { it.score >= 0 }.map { it.url }
    }

    private fun extractHeaders(root: JsonElement): Map<String, String> {
        val all = mutableMapOf<String, String>()
        fun visit(value: JsonElement?, depth: Int) {
            if (value == null || depth > 6) return
            if (value is JsonObject) {
                for ((k, v) in value.entries) {
                    if ((k == "header" || k == "headers") && v is JsonObject) {
                        for ((hk, hv) in v.entries) {
                            val s = (hv as? JsonPrimitive)?.content?.trim().orEmpty()
                            if (s.isNotEmpty()) all[hk] = s
                        }
                    } else {
                        visit(v, depth + 1)
                    }
                }
            }
        }
        visit(root, 0)
        val keep = mutableMapOf<String, String>()
        for ((k, v) in all) {
            if (k.matches(Regex("^(cookie|ua|user-agent|referer)$", RegexOption.IGNORE_CASE))) keep[k] = v
        }
        return keep
    }

    private fun encode(s: String): String = URLEncoder.encode(s, "UTF-8")
    private fun decode(s: String): String = runCatching {
        java.net.URLDecoder.decode(s, "UTF-8")
    }.getOrDefault(s)
}
