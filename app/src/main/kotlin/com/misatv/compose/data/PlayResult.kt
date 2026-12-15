package com.misatv.compose.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Base64

/**
 * 蜘蛛取链结果归一化（逐函数移植上游 `services/play_result_parser.dart`
 * + `core/utils/text_utils.dart` 的 URL/头拆分部分，对齐 TVBox 安卓契约）。
 *
 * 本地 `VodParser.parsePlay` 只提取 url，丢失了三类关键信息，导致"能创建播放器但
 * 永远没画面 / CDN 403"：
 *   · URL 内联头（`地址@Referer=..@User-Agent=..`）没拆给播放器；
 *   · `{"header":{"Referer":..}}` 显式头没读；
 *   · `parse=1` 的网页播放页（腾讯/爱奇艺/优酷…）被当直链塞给播放器。
 *
 * 本模块把 playerContent 的原始返回文本归一成 [PlayResult]：
 *   - [url] 可直接交给播放器的干净直链（空表示不可直播）；
 *   - [headers] 该地址自带的请求头；
 *   - [parse] 非 0 表示需要外部解析/网页嗅探；
 *   - [externalLink] 磁力/电驴链接交给上层 BT 引擎；
 *   - [message] 诊断文案（UI 提示换线路用）。
 */
data class PlayResult(
    val url: String = "",
    val parse: Int = 0,
    val flag: String = "",
    val headers: Map<String, String> = emptyMap(),
    val message: String = "",
    val externalLink: String = "",
) {
    val canPlayDirectly: Boolean get() = url.isNotBlank() && parse == 0 && externalLink.isEmpty()
}

private val playJson = Json { ignoreUnknownKeys = true; isLenient = true }

private fun tryDecode(text: String): JsonElement? {
    val t = text.trim()
    if (!(t.startsWith("{") || t.startsWith("["))) return null
    return runCatching { playJson.parseToJsonElement(t) }.getOrNull()
}

/**
 * thunder:// 迅雷链解码（v159 对齐上游 `source_service.dart::decodeThunder`）。
 *
 * 迅雷链是 `thunder://` + base64(base64 内容为 `AA<真实地址>ZZ`)。上游在
 * `_resolvePlayInner` 里遇到 thunder:// 先解出内层地址再递归 resolvePlay；
 * 本地此前缺这一步，thunder:// 会被 isPlayableMediaUrl 当普通 scheme 直链
 * 塞给播放器 → 永远加载不出画面。这里逐函数移植，解码失败/非 thunder 返回空串。
 * 用 MIME 无关的宽松 UTF-8 解码（等价 Dart `utf8.decode(allowMalformed: true)`）。
 */
fun decodeThunder(raw: String): String {
    val s = raw.trim()
    if (!s.startsWith("thunder://", ignoreCase = true)) return ""
    val b64 = s.substring("thunder://".length).trim()
    if (b64.isEmpty()) return ""
    val inner = try {
        String(Base64.getDecoder().decode(b64), Charsets.UTF_8)
    } catch (_: Throwable) {
        return ""
    }
    // 上游 ^AA([\s\S]*?)ZZ$：去掉首尾 AA/ZZ 包裹取中间真实地址。
    val m = Regex("^AA([\\s\\S]*?)ZZ$").find(inner) ?: return ""
    return m.groupValues[1].trim()
}

private fun jsonStr(el: JsonElement?, key: String): String =
    (el as? JsonObject)?.get(key)?.let { v ->
        when (v) {
            is JsonPrimitive -> v.content
            else -> v.toString()
        }
    }?.trim().orEmpty()

/** `地址@Referer=xxx@User-Agent=yyy` → 纯地址 + 头（对齐上游 splitUrlHeadersClean / splitUrlHeaders）。 */
fun splitPlayUrlHeaders(raw: String): Pair<String, Map<String, String>> {
    val s = raw.trim()
    if (!s.contains('@')) return s to emptyMap()
    val at = Regex("""@([A-Za-z0-9-]+)=""").find(s) ?: return s to emptyMap()
    if (at.range.first == 0) return s to emptyMap()
    val url = s.substring(0, at.range.first)
    if (!Regex("(?i)^https?://").containsMatchIn(url)) return s to emptyMap()
    val rest = s.substring(at.range.first + 1)
    val headers = linkedMapOf<String, String>()
    for (m in Regex("""([A-Za-z0-9-]+)=([^@]*)""").findAll(rest)) {
        val key = m.groupValues[1].lowercase()
        val value = m.groupValues[2].trim()
        if (value.isEmpty()) continue
        when (key) {
            "referer", "referrer" -> headers.putIfAbsent("Referer", value)
            "user-agent", "ua" -> headers.putIfAbsent("User-Agent", value)
            "cookie" -> headers.putIfAbsent("Cookie", value)
        }
    }
    return url to headers
}

private val reMagnet = Regex("(?i)^magnet:")
private val reEd2k = Regex("(?i)^ed2k://")
/**
 * 可播放的媒体地址——对齐上游 `lib__models__vod.dart: isPlayableMediaUrl`。
 *
 * v146 修复：此前本地用「必须含媒体扩展名」的严格判断，把加固壳返回的
 * `http://127.0.0.1:<jvm>/chunk?id=..&thread=..&chunk=..` 与 `/proxy` 本机取流地址
 * 误判为「不是可播放直链」→ parse=1 → 换源全失败（用户播放不了的直接根因）。
 * 上游口径是「带 scheme:// 的绝对地址即视为可播，只排除 error.mp4 占位」，
 * 网页播放页另由 isLikelyVideoPage 按域名拦截，选集参数由下线各源自身处理。
 * 故这里放宽到协议头地址，兼容 /chunk、/proxy 及无扩展名的 CDN 直链。
 */
fun isPlayableMediaUrl(url: String): Boolean {
    val u = url.trim().lowercase()
    if (u.isEmpty()) return false
    if (u.contains("error.mp4")) return false
    if (u.startsWith("magnet:") || u.startsWith("ed2k://")) return false
    // 带协议头的绝对地址：http/https/ftp/file 及加固壳的本地取流地址均放行（同上游）。
    return Regex("^[a-zA-Z][a-zA-Z0-9+.\\-]*://").containsMatchIn(u)
}

/** 含常见媒体扩展名（供网页播放页兜底识别用，不参与可播放性判定）。 */
private fun hasMediaExtension(url: String): Boolean {
    val u = url.trim().lowercase()
    return listOf(
        ".m3u8", ".m3u", ".mpd", ".ism", ".mp4", ".mkv", ".avi", ".mov",
        ".flv", ".ts", ".webm", ".wmv", ".m4a", ".mp3", ".aac", ".ogg",
        ".wav", ".m4v",
    ).any { u.contains(it) } || u.contains("m3u8") || u.contains("/live") || u.contains(".sdp")
}

/** 网页播放页（需要解析）：腾讯/爱奇艺/优酷/芒果/B站等域名，或明显非媒体的 HTML 页。 */
fun isLikelyVideoPage(url: String): Boolean {
    // v161 对齐上游 vod.dart::isLikelyVideoPage：先剥掉 URL 内联头（地址@Referer=..）。
    val u = splitPlayUrlHeaders(url).first.trim().lowercase()
    if (!u.startsWith("http")) return false
    // 上游：带媒体扩展名的（含 query）仍是直链，先豁免，不当网页播放页。
    // 本地原来只在这段之后的 .html 兜底里用 hasMediaExtension，host 判定前没有豁免，
    // 会把 `v.qq.com/x/movie.mp4` 这类带扩展名的 CDN 直链误判成网页 → 走解析接口。
    if (Regex("""\.(m3u8|mp4|flv|ts|mkv|webm|mov|avi|mp3|m4a|m4v|mpd)($|\?)""").containsMatchIn(u)) {
        return false
    }
    // 已知视频站播放页 —— 这些链接必须走解析接口，不能直接给播放器。
    // v161：补齐上游 hosts 里本地缺的 qiyi.com（爱奇艺备用域）/1905.com/wasu.cn/
    // tudou.com/ruyi.tv/migu.cn（咪咕）；保留本地额外域名（letv/快手/头条/微博）。
    val pageHosts = listOf(
        "v.qq.com", "iqiyi.com", "qiyi.com", "youku.com", "mgtv.com", "bilibili.com",
        "sohu.com", "le.com", "letv.com", "pptv.com", "1905.com", "wasu.cn",
        "ixigua.com", "douyin.com", "acfun.cn", "tudou.com", "ruyi.tv", "migu.cn",
        "kuaishou.com", "toutiao.com", "weibo.com",
    )
    if (pageHosts.any { u.contains(it) }) return true
    // 以 .html/.htm 结尾且不是已知媒体扩展 → 视为网页播放页
    if ((u.endsWith(".html") || u.endsWith(".htm") || u.contains(".html?") || u.contains(".htm?")) &&
        !hasMediaExtension(u)
    ) return true
    return false
}

/** 归一化 playerContent 返回值（JSON 文本 / 裸地址 / 列表）。 */
fun normalizeSpiderPlay(text: String, flag: String = ""): PlayResult {
    val t = text.trim()
    if (t.isEmpty()) return PlayResult(flag = flag, message = "蜘蛛没有返回播放地址")
    // v159 对齐上游 source_service.dart::_resolvePlayInner：thunder:// 先解出内层真实地址再递归解析。
    // 不放行的话 thunder:// 会被 isPlayableMediaUrl 当 scheme 直链塞给播放器，永远加载不出画面。
    if (t.startsWith("thunder://", ignoreCase = true)) {
        val inner = decodeThunder(t)
        if (inner.isEmpty()) return PlayResult(flag = flag, message = "thunder 链接解码失败")
        return normalizeSpiderPlay(inner, flag)
    }
    val decoded = tryDecode(t)
    if (decoded == null) {
        if (isLikelyVideoPage(t)) {
            val (clean, _) = splitPlayUrlHeaders(t)
            return PlayResult(
                url = clean, parse = 1, flag = flag,
                message = "该线路是网页播放页，正在尝试解析",
            )
        }
        if (isPlayableMediaUrl(t)) return directPlay(t, flag)
        return PlayResult(flag = flag, message = "蜘蛛返回了无法识别的播放信息")
    }
    if (decoded is JsonObject && (decoded["__error"] as? JsonPrimitive)?.content?.isNotBlank() == true) {
        return PlayResult(flag = flag, message = "蜘蛛返回错误：${jsonStr(decoded, "__error")}")
    }
    if (decoded is JsonArray) {
        for (element in decoded) {
            val candidate = (element as? JsonPrimitive)?.content?.trim().orEmpty()
            if (candidate.isEmpty()) continue
            if (isLikelyVideoPage(candidate)) {
                val (clean, _) = splitPlayUrlHeaders(candidate)
                return PlayResult(
                    url = clean, parse = 1, flag = flag,
                    message = "该线路是网页播放页，正在尝试解析",
                )
            }
            if (isPlayableMediaUrl(candidate)) return directPlay(candidate, flag)
        }
        return PlayResult(flag = flag, message = "蜘蛛没有返回可播放地址")
    }
    if (decoded is JsonPrimitive) {
        val v = decoded.content.trim()
        if (isLikelyVideoPage(v)) {
            val (clean, _) = splitPlayUrlHeaders(v)
            return PlayResult(url = clean, parse = 1, flag = flag, message = "该线路是网页播放页，正在尝试解析")
        }
        if (isPlayableMediaUrl(v)) return directPlay(v, flag)
        return PlayResult(flag = flag, message = "蜘蛛返回了无法识别的播放信息")
    }
    val obj = decoded as? JsonObject ?: return PlayResult(flag = flag, message = "蜘蛛返回了无法识别的播放信息")

    val declaredParse = jsonStr(obj, "parse")
    val parse = declaredParse.toIntOrNull() ?: 0
    val msg = jsonStr(obj, "msg")

    // url 可能是数组
    val urlEl = obj["url"]
    if (urlEl is JsonArray) {
        for (element in urlEl) {
            val candidate = (element as? JsonPrimitive)?.content?.trim().orEmpty()
            if (isPlayableMediaUrl(candidate)) return directPlay(candidate, flag, extraMessage = msg)
        }
        return PlayResult(flag = flag, message = msg.ifBlank { "蜘蛛没有返回可播放地址" })
    }

    var url = jsonStr(obj, "url")
    if (url.isEmpty()) url = jsonStr(obj, "playurl")
    if (url.isEmpty()) url = jsonStr(obj, "link")
    if (url.isEmpty()) {
        return PlayResult(flag = flag, message = msg.ifBlank { "蜘蛛没有返回播放地址" })
    }

    val (plain, inlineHeaders) = splitPlayUrlHeaders(url)
    // 显式头（header / headers）：对象或 JSON 字符串
    val headers = LinkedHashMap<String, String>(inlineHeaders)
    val explicit = obj["header"] ?: obj["headers"]
    when (explicit) {
        is JsonObject -> explicit.forEach { (k, v) ->
            val value = (v as? JsonPrimitive)?.content?.trim().orEmpty()
            if (value.isNotEmpty()) headers[k] = value
        }
        is JsonPrimitive -> {
            val parsed = tryDecode(explicit.content)
            if (parsed is JsonObject) parsed.forEach { (k, v) ->
                val value = (v as? JsonPrimitive)?.content?.trim().orEmpty()
                if (value.isNotEmpty()) headers[k] = value
            }
        }
        else -> {} // null / JsonArray：无显式头
    }

    if (plain.startsWith("thunder://", ignoreCase = true)) {
        // v159：JSON 内 url 也可能是 thunder://，解出内层地址后递归归一化（透传 parse 前的 msg 由内层自决）。
        val inner = decodeThunder(plain)
        if (inner.isEmpty()) return PlayResult(flag = flag, message = "thunder 链接解码失败")
        return normalizeSpiderPlay(inner, flag)
    }
    if (reMagnet.containsMatchIn(plain) || reEd2k.containsMatchIn(plain)) {
        // 磁力/电驴不是普通直链，交给上层内置 BT 引擎。
        return PlayResult(
            flag = flag, externalLink = plain,
            message = msg.ifBlank { "磁力/电驴链接由内置 BT 引擎播放" },
        )
    }
    if (plain.startsWith("video://", ignoreCase = true)) {
        return PlayResult(
            flag = flag, parse = 1, headers = headers,
            message = msg.ifBlank { "该地址需要网页嗅探，内置播放器暂不支持" },
        )
    }
    if (plain.startsWith("proxy://", ignoreCase = true)) {
        return PlayResult(
            flag = flag, headers = headers,
            message = msg.ifBlank { "该源需要蜘蛛本地代理路由" },
        )
    }
    if (parse != 0) {
        return PlayResult(
            url = plain, parse = parse, flag = flag, headers = headers,
            message = msg.ifBlank { "该资源需要 VIP/第三方解析（$parse）" },
        )
    }
    if (isLikelyVideoPage(plain)) {
        return PlayResult(
            url = plain, parse = 1, flag = flag, headers = headers,
            message = if (msg.isNotBlank()) msg else "该线路是网页播放页，正在尝试解析",
        )
    }
    if (!isPlayableMediaUrl(plain)) {
        return PlayResult(
            flag = flag, parse = 1, headers = headers,
            message = if (msg.isNotBlank()) msg else "蜘蛛返回的地址不是可播放直链（可能是选集参数或占位视频）",
        )
    }
    return PlayResult(url = plain, flag = flag, headers = headers, message = msg)
}

private fun directPlay(raw: String, flag: String, extraMessage: String = ""): PlayResult {
    // v159：兜底拦截 thunder://（JSON 数组/原始串分支也会走到这里），解码后递归归一化。
    if (raw.startsWith("thunder://", ignoreCase = true)) {
        val inner = decodeThunder(raw)
        if (inner.isEmpty()) return PlayResult(flag = flag, message = "thunder 链接解码失败")
        return normalizeSpiderPlay(inner, flag)
    }
    val (clean, headers) = splitPlayUrlHeaders(raw)
    return PlayResult(
        url = clean, flag = flag, headers = headers,
        message = extraMessage,
    )
}
