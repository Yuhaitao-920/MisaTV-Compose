package com.misatv.compose.data

import java.net.URI
import java.net.URLDecoder

/**
 * URL 归一化工具（逐函数对齐上游 core/net/url_utils.dart）。
 *
 * 订阅里常见中文域名（`影视仓.com`），Dart/Java 的 URL 解析器不接受非 ASCII
 * 主机名，必须先转 punycode（IDNA）。同时提供站根 Referer、GitHub 镜像候选、
 * 协议互换，供订阅导入、蜘蛛取链、Referer 注入复用。
 */
object UrlUtils {

    private val SCHEME_AUTHORITY = Regex("^([A-Za-z][A-Za-z0-9+.\\-]*://)([^/?#]*)(.*)$")

    /** 把 URL 里的中文 / Unicode 域名转 punycode（对齐 normalizeHostUrl）。 */
    fun normalizeHostUrl(url: String): String {
        val text = url.trim()
        if (text.isEmpty()) return text
        val m = SCHEME_AUTHORITY.matchEntire(text) ?: return text
        val scheme = m.groupValues[1]
        var authority = m.groupValues[2]
        val rest = m.groupValues[3]
        var userInfo = ""
        val at = authority.lastIndexOf('@')
        if (at >= 0) {
            userInfo = authority.substring(0, at + 1)
            authority = authority.substring(at + 1)
        }
        if (authority.isEmpty() || authority.startsWith("[")) return text

        var host = authority
        var port = ""
        val colon = authority.lastIndexOf(':')
        if (colon >= 0 && authority.substring(colon + 1).toIntOrNull() != null) {
            host = authority.substring(0, colon)
            port = authority.substring(colon)
        }
        if (host.contains('%')) {
            host = runCatching { URLDecoder.decode(host, "UTF-8") }.getOrDefault(host)
        }
        if (host.all { it.code < 0x80 }) return text

        val labels = host.split('.').joinToString(".") { label ->
            if (label.all { it.code < 0x80 }) label else "xn--${punycode(label)}"
        }
        return "$scheme$userInfo$labels$port$rest"
    }

    /** Referer 用的站根：`https://a.b/c/d.json?x=1` → `https://a.b/`（对齐 siteRootOf）。 */
    fun siteRootOf(url: String): String = try {
        val uri = URI.create(normalizeHostUrl(url))
        if (uri.scheme != "http" && uri.scheme != "https") ""
        else {
            val port = if (uri.port >= 0) ":${uri.port}" else ""
            "${uri.scheme}://${uri.host}$port/"
        }
    } catch (_: Exception) { "" }

    /** GitHub raw / blob 地址 → jsDelivr 镜像候选（对齐 githubMirrorUrls）。 */
    fun githubMirrorUrls(url: String): List<String> {
        val uri = runCatching { URI.create(url.trim()) }.getOrNull() ?: return emptyList()
        val host = (uri.host ?: "").lowercase()
        val segs = uri.path?.trim('/')?.split('/')?.filter { it.isNotEmpty() } ?: emptyList()
        val owner: String
        val repo: String
        val ref: String
        val rest: List<String>
        when (host) {
            "raw.githubusercontent.com" -> {
                if (segs.size < 4) return emptyList()
                owner = segs[0]; repo = segs[1]
                if (segs.size >= 6 && segs[2] == "refs" && (segs[3] == "heads" || segs[3] == "tags")) {
                    ref = segs[4]; rest = segs.drop(5)
                } else { ref = segs[2]; rest = segs.drop(3) }
            }
            "github.com", "www.github.com" -> {
                if (segs.size < 5) return emptyList()
                val kind = segs[2]
                if (kind != "raw" && kind != "blob") return emptyList()
                owner = segs[0]; repo = segs[1]
                if (segs.size >= 7 && segs[3] == "refs" && (segs[4] == "heads" || segs[4] == "tags")) {
                    ref = segs[5]; rest = segs.drop(6)
                } else { ref = segs[3]; rest = segs.drop(4) }
            }
            else -> return emptyList()
        }
        if (owner.isEmpty() || repo.isEmpty() || ref.isEmpty() || rest.isEmpty()) return emptyList()
        val encodedRef = java.net.URLEncoder.encode(ref, "UTF-8").replace("+", "%20")
        val path = rest.joinToString("/")
        return listOf(
            "https://cdn.jsdelivr.net/gh/$owner/$repo@$encodedRef/$path",
            "https://fastly.jsdelivr.net/gh/$owner/$repo@$encodedRef/$path",
        )
    }

    /** 同路径换协议（http ↔ https），部分镜像只通一边（对齐 protocolAltUrl）。 */
    fun protocolAltUrl(url: String): String = try {
        val uri = URI.create(normalizeHostUrl(url))
        when (uri.scheme) {
            "http" -> uri.toString().replaceFirst("http://", "https://")
            "https" -> uri.toString().replaceFirst("https://", "http://")
            else -> ""
        }
    } catch (_: Exception) { "" }

    // ── RFC 3492 punycode ────────────────────────────────────────────────────
    private const val BASE = 36
    private const val T_MIN = 1
    private const val T_MAX = 26
    private const val INITIAL_BIAS = 72
    private const val INITIAL_N = 128

    private fun digit(d: Int): Int = if (d < 26) 0x61 + d else 0x30 + d - 26

    private fun adapt(deltaIn: Int, numPoints: Int, firstTime: Boolean): Int {
        var delta = if (firstTime) deltaIn / 700 else deltaIn / 2
        delta += delta / numPoints
        var k = 0
        while (delta > ((BASE - T_MIN) * T_MAX) / 2) {
            delta /= BASE - T_MIN
            k += BASE
        }
        return k + (((BASE - T_MIN + 1) * delta) / (delta + 38))
    }

    /** RFC 3492 punycode（单段 label），与浏览器 / okhttp 的 IDNA 结果一致。 */
    private fun punycode(label: String): String {
        val input = label.codePoints().toArray()
        val out = StringBuilder()
        val basic = input.filter { it < 0x80 }
        basic.forEach { out.appendCodePoint(it) }
        var h = basic.size
        val b = h
        if (b > 0) out.append('-')
        var n = INITIAL_N
        var delta = 0
        var bias = INITIAL_BIAS
        while (h < input.size) {
            var m = Int.MAX_VALUE
            for (c in input) if (c >= n && c < m) m = c
            delta += (m - n) * (h + 1)
            n = m
            for (c in input) {
                if (c < n) {
                    delta++
                } else if (c == n) {
                    var q = delta
                    var k = BASE
                    while (true) {
                        val t = when {
                            k <= bias -> T_MIN
                            k >= bias + T_MAX -> T_MAX
                            else -> k - bias
                        }
                        if (q < t) break
                        out.appendCodePoint(digit(t + (q - t) % (BASE - t)))
                        q = (q - t) / (BASE - t)
                        k += BASE
                    }
                    out.appendCodePoint(digit(q))
                    bias = adapt(delta, h + 1, h == b)
                    delta = 0
                    h++
                }
            }
            delta++
            n++
        }
        return out.toString()
    }
}
