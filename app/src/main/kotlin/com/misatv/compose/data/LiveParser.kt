package com.misatv.compose.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * v133：直播订阅解析增强（对齐上游 services/live/live_parser.dart）。
 *
 * 旧 parseLiveList 只认 `#EXTINF` + 单行 `name,url`，本解析器补齐：
 *  - TVBox JSON 订阅：`[{group, channels:[{name, urls, logo, ua, referer, header, catchup...}]}]`
 *  - M3U：顶层 meta / 设置行 / `url|K=V&K2=V2` 内联头 / tvg-* / catchup-\u0001 三段
 *  - TXT：`分组,#genre#` 分组、`name,url1#url2` 多线路、内联头
 *  - 直链播放列表识别（订阅地址本身就是 HLS 媒体清单时按单条流处理）
 *  - 逐频道 ua / referer / header / tvg-name / tvg-chno / catchup-replace
 *
 * 纯函数，输入原文输出扁平 List<LiveChannel>（本地是单层模型，group 落在字段上；
 * 同一频道的多个线路输出为多条同名 LiveChannel，供播放器同名换线）。
 */
object LiveParser {
    private const val DEFAULT_GROUP = "默认"
    private const val DEFAULT_CHANNEL = "直播"

    /** 订阅地址本身就是 HLS 播放列表（而非频道清单）。对齐上游 isDirectPlaylist。 */
    fun isDirectPlaylist(raw: String): Boolean {
        val u = raw.uppercase()
        return u.contains("#EXT-X-TARGETDURATION") ||
            u.contains("#EXT-X-MEDIA-SEQUENCE") ||
            u.contains("#EXT-X-STREAM-INF")
    }

    /** 把订阅地址（本身就是直链播放列表）包成单个频道。对齐上游 directStream。 */
    fun directStream(name: String, url: String, sourceLabel: String = ""): List<LiveChannel> {
        val n = name.ifBlank { DEFAULT_CHANNEL }
        val g = if (sourceLabel.isNotBlank()) "$sourceLabel · $DEFAULT_GROUP" else DEFAULT_GROUP
        return listOf(
            LiveChannel(name = n, url = url, group = g).applyDefaults(sourceLabel, "", "")
        )
    }

    /**
     * 统一入口：JSON → M3U → TXT 自动判别。
     * @param sourceLabel 订阅源名，作为 group 前缀（对齐旧 parseLiveList）。
     * @param defaultUa 订阅级默认 UA（对齐上游 applyDefaults）。
     * @param defaultReferer 订阅级默认 Referer。
     */
    fun parse(
        raw: String,
        sourceLabel: String = "",
        defaultUa: String = "",
        defaultReferer: String = "",
    ): List<LiveChannel> {
        val s = raw.trim().trimStart('\uFEFF')
        if (s.isEmpty()) return emptyList()
        val parsed = when {
            s.startsWith("[") && s.contains("\"channels\"") -> parseJson(s, sourceLabel)
            s.startsWith("#EXTM3U", true) || s.contains("#EXTINF") -> parseM3u(s, sourceLabel)
            else -> parseTxt(s, sourceLabel)
        }
        return parsed.map { it.applyDefaults(sourceLabel, defaultUa, defaultReferer) }
    }

    /** 补订阅级 UA/Referer 与 group 前缀；频道自身已带的优先。 */
    private fun LiveChannel.applyDefaults(sourceLabel: String, ua: String, referer: String): LiveChannel {
        var ch = this
        if (ua.isNotBlank() && ch.ua.isBlank()) ch = ch.copy(ua = ua)
        if (referer.isNotBlank() && ch.referer.isBlank()) ch = ch.copy(referer = referer)
        if (sourceLabel.isNotBlank() && !ch.group.startsWith(sourceLabel)) {
            ch = ch.copy(group = "$sourceLabel · ${ch.group}")
        }
        return ch
    }

    // ── JSON 订阅 ─────────────────────────────────────────────────────
    private fun parseJson(raw: String, sourceLabel: String): List<LiveChannel> = runCatching {
        val arr = JSONArray(raw)
        val out = mutableListOf<LiveChannel>()
        for (i in 0 until arr.length()) {
            val ge = arr.optJSONObject(i) ?: continue
            val group = normGroup(ge.optString("group").ifBlank { ge.optString("name") }).ifBlank { DEFAULT_GROUP }
            val chans = ge.optJSONArray("channels") ?: ge.optJSONArray("channel") ?: continue
            for (j in 0 until chans.length()) {
                val co = chans.optJSONObject(j) ?: continue
                val name = co.optString("name").ifBlank { DEFAULT_CHANNEL }
                val urls = mutableListOf<String>()
                co.optJSONArray("urls")?.let { ua ->
                    for (k in 0 until ua.length()) ua.optString(k).takeIf { isLiveUrl(it) }?.let { urls += it }
                }
                co.optString("url").takeIf { isLiveUrl(it) }?.let { urls += it }
                if (urls.isEmpty()) continue
                val headerMap = mutableMapOf<String, String>()
                co.optJSONObject("header")?.let { ho ->
                    ho.keys().forEach { k -> headerMap[k] = ho.optString(k) }
                }
                val ua = co.optString("ua")
                val referer = co.optString("referer")
                val logo = co.optString("logo")
                val epg = co.optString("epg")
                var ct = ""
                var cs = co.optString("catchup-source")
                var cr = co.optString("catchup-replace")
                co.optJSONObject("catchup")?.let { cj ->
                    ct = cj.optString("type")
                    if (cs.isBlank()) cs = cj.optString("source")
                    if (cr.isBlank()) cr = cj.optString("replace")
                }
                for (u in urls) {
                    out += LiveChannel(
                        name = name, url = u, group = group, logo = logo, epg = epg,
                        tvgId = co.optString("tvg-id"), tvgName = co.optString("tvg-name"),
                        tvgChno = co.optString("tvg-chno"), ua = ua, referer = referer,
                        header = headerMap.toMap(), catchupType = ct, catchupSource = cs,
                        catchupReplace = cr,
                    )
                }
            }
        }
        out
    }.getOrDefault(emptyList())

    // ── M3U ───────────────────────────────────────────────────────────
    private fun parseM3u(raw: String, sourceLabel: String): List<LiveChannel> {
        val text = raw.replace("\r\n", "\n").replace('\r', '\n')
        val out = mutableListOf<LiveChannel>()
        var currentGroup = DEFAULT_GROUP
        var pendingName = ""; var pendingLogo = ""; var pendingTvgId = ""; var pendingTvgName = ""; var pendingTvgChno = ""
        var pendingCt = ""; var pendingCs = ""; var pendingCr = ""; var pendingUa = ""; var pendingRef = ""
        var pendingHeader = emptyMap<String, String>()
        for (rawLine in text.split('\n')) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTM3U", true)) continue
            if (line.startsWith("#EXTINF", true) || line.contains("#EXTINF")) {
                val comma = line.indexOf(',')
                pendingName = if (comma >= 0) line.substring(comma + 1).trim() else ""
                currentGroup = normGroup(attr(line, "group-title")).ifBlank { currentGroup }
                pendingLogo = attr(line, "tvg-logo")
                pendingTvgId = attr(line, "tvg-id")
                pendingTvgName = attr(line, "tvg-name")
                pendingTvgChno = attr(line, "tvg-chno")
                val cu = attr(line, "catchup").ifBlank { attr(line, "catchup-type") }
                pendingCs = attr(line, "catchup-source")
                var ct = cu
                if (cu.contains('\u0001')) {
                    val p = cu.split('\u0001', limit = 3); ct = p[0]
                    if (p.size > 1 && pendingCs.isBlank()) pendingCs = p[1]
                    if (p.size > 2) pendingCr = p[2]
                }
                pendingCt = ct
                pendingUa = attr(line, "ua")
                pendingRef = attr(line, "referer")
                pendingHeader = parseKv(attr(line, "header")).ifEmpty { pendingHeader }
                continue
            }
            if (line.startsWith("#")) {
                if (line.contains("=")) pendingHeader = pendingHeader + parseKv(line.removePrefix("#").trim())
                continue
            }
            val parts = line.split('|', limit = 2)
            val url = parts[0].trim()
            if (!isLiveUrl(url)) continue
            val hdr = pendingHeader + (if (parts.size > 1) parseKv(parts[1]) else emptyMap())
            out += LiveChannel(
                name = pendingName.ifBlank { DEFAULT_CHANNEL }, url = url,
                group = currentGroup.ifBlank { DEFAULT_GROUP }, logo = pendingLogo,
                epg = pendingTvgName, tvgId = pendingTvgId, tvgName = pendingTvgName,
                tvgChno = pendingTvgChno, ua = pendingUa, referer = pendingRef,
                header = hdr, catchupType = pendingCt, catchupSource = pendingCs,
                catchupReplace = pendingCr,
            )
            pendingName = ""; pendingLogo = ""; pendingTvgId = ""; pendingTvgName = ""; pendingTvgChno = ""
            pendingCt = ""; pendingCs = ""; pendingCr = ""; pendingUa = ""; pendingRef = ""; pendingHeader = emptyMap()
        }
        return out
    }

    // ── TXT ───────────────────────────────────────────────────────────
    private fun parseTxt(raw: String, sourceLabel: String): List<LiveChannel> {
        val text = raw.replace("\r\n", "\n").replace('\r', '\n')
        val out = mutableListOf<LiveChannel>()
        var group = DEFAULT_GROUP
        var pendingHeader = emptyMap<String, String>()
        for (rawLine in text.split('\n')) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#")) {
                if (line.contains("=")) pendingHeader = pendingHeader + parseKv(line.removePrefix("#").trim())
                continue
            }
            if (line.contains("#genre#")) {
                group = normGroup(line.split(',', limit = 2)[0].trim()).ifBlank { DEFAULT_GROUP }
                pendingHeader = emptyMap()
                continue
            }
            if (!line.contains(",")) continue
            val split = line.split(',', limit = 2)
            val name = split[0].trim()
            for (piece in split[1].split('#')) {
                val parts = piece.trim().split('|', limit = 2)
                val u = parts[0].trim()
                if (!isLiveUrl(u)) continue
                val hdr = pendingHeader + (if (parts.size > 1) parseKv(parts[1]) else emptyMap())
                out += LiveChannel(
                    name = name.ifBlank { DEFAULT_CHANNEL }, url = u, group = group,
                    header = hdr,
                )
            }
            pendingHeader = emptyMap()
        }
        return out
    }

    private fun normGroup(s: String): String = s.trim().trim('"')

    private fun attr(line: String, key: String): String =
        Regex("$key\\s*=\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE)
            .find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty()

    /** `K=V&K2=V2`（值可带引号），用于内联请求头 / 设置行。 */
    private fun parseKv(text: String): Map<String, String> {
        val out = mutableMapOf<String, String>()
        for (param in text.split('&')) {
            val idx = param.indexOf('=')
            if (idx <= 0) continue
            val k = param.substring(0, idx).trim().trim('"')
            val v = param.substring(idx + 1).trim().trim('"')
            if (k.isNotBlank()) out[k] = v
        }
        return out
    }

    private fun isLiveUrl(url: String): Boolean {
        val u = url.trim()
        return listOf("http://", "https://", "rtmp://", "rtmps://", "rtsp://", "udp://", "tvbus://")
            .any { u.startsWith(it, true) }
    }
}
