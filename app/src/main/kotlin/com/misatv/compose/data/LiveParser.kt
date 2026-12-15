package com.misatv.compose.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * v134：直播订阅解析增强（对齐上游 services/live/live_parser.dart + core/utils/text_utils.dart）。
 *
 * 旧 parseLiveList 只认 `#EXTINF` + 单行 `name,url`，本解析器补齐：
 *  - TVBox JSON 订阅：group/channels，逐频道 ua/referer/header/click/format/origin/parse/catchup/tvg-*
 *  - M3U：顶层 meta / 裸设置行（ua=、parse=、click=、format=、origin=、referer=、header=、
 *    #EXTHTTP: / #EXTVLCOPT: / #KODIPROP:）/ `url|K=V&K2=V2` 内联头 / catchup-\u0001 三段
 *  - TXT：`分组,#genre#` 分组、`name,url1#url2` 多线路、设置行与内联头
 *  - 直链播放列表识别（订阅地址本身就是 HLS 媒体清单时按单条流处理）
 *
 * 本地是扁平模型，同一频道的多个线路输出为多条同名 LiveChannel（供播放器同名换线）。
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

    /** 统一入口：JSON → M3U → TXT 自动判别。 */
    fun parse(
        raw: String,
        sourceLabel: String = "",
        defaultUa: String = "",
        defaultReferer: String = "",
    ): List<LiveChannel> {
        val s = raw.trim().trimStart('\uFEFF')
        if (s.isEmpty()) return emptyList()
        val parsed = when {
            s.startsWith("[") && s.contains("\"channels\"") -> parseJson(s)
            s.startsWith("#EXTM3U", true) || s.contains("#EXTINF") -> parseM3u(s)
            else -> parseTxt(s)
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

    /** 上游 _Channel 的本地等价：把散落的 meta 收齐后一次性构造 LiveChannel。 */
    private class Meta {
        var logo = ""
        var epg = ""
        var ua = ""
        var click = ""
        var format = ""
        var origin = ""
        var referer = ""
        var tvgId = ""
        var tvgName = ""
        var tvgChno = ""
        /** v160：#EXTINF 行末段的真实频道名（对齐上游 _Channel.name = extractM3uName）。 */
        var name = ""
        var parse: Int? = null
        var catchupType = ""
        var catchupSource = ""
        var catchupReplace = ""
        val header = linkedMapOf<String, String>()

        fun copyFrom(other: Meta) {
            if (logo.isBlank()) logo = other.logo
            if (epg.isBlank()) epg = other.epg
            if (ua.isBlank()) ua = other.ua
            if (click.isBlank()) click = other.click
            if (format.isBlank()) format = other.format
            if (origin.isBlank()) origin = other.origin
            if (referer.isBlank()) referer = other.referer
            if (tvgId.isBlank()) tvgId = other.tvgId
            if (tvgName.isBlank()) tvgName = other.tvgName
            if (tvgChno.isBlank()) tvgChno = other.tvgChno
            if (parse == null) parse = other.parse
            if (catchupType.isBlank()) catchupType = other.catchupType
            if (catchupSource.isBlank()) catchupSource = other.catchupSource
            if (catchupReplace.isBlank()) catchupReplace = other.catchupReplace
            for ((k, v) in other.header) header.putIfAbsent(k, v)
        }

        /** 对齐上游 _mergeMetaToChannel：已知键落字段，header 落请求头。 */
        fun merge(src: Map<String, String>) {
            for ((rawKey, value) in src) {
                when (rawKey.lowercase()) {
                    "logo" -> if (logo.isBlank()) logo = value
                    "epg" -> if (epg.isBlank()) epg = value
                    "ua" -> if (ua.isBlank()) ua = value
                    "click" -> if (click.isBlank()) click = value
                    "format" -> if (format.isBlank()) format = value
                    "origin" -> if (origin.isBlank()) origin = value
                    "referer", "referrer" -> if (referer.isBlank()) referer = value
                    "tvg-id" -> if (tvgId.isBlank()) tvgId = value
                    "tvg-name" -> if (tvgName.isBlank()) tvgName = value
                    "tvg-chno" -> if (tvgChno.isBlank()) tvgChno = value
                    "parse" -> if (parse == null) parse = value.toIntOrNull()
                    "catchup" -> applyCatchup(value)
                    "header" -> mergeHeader(value)
                    else -> Unit
                }
            }
        }

        private fun applyCatchup(value: String) {
            if (value.contains('\u0001')) {
                val p = value.split('\u0001', limit = 3)
                if (p.isNotEmpty()) catchupType = p[0]
                if (p.size > 1 && catchupSource.isBlank()) catchupSource = p[1]
                if (p.size > 2) catchupReplace = p[2]
            } else {
                catchupType = value
            }
        }

        private fun mergeHeader(value: String) {
            val v = value.trim()
            if (v.startsWith("{")) {
                runCatching {
                    val jo = JSONObject(v)
                    jo.keys().forEach { k -> header.putIfAbsent(k, jo.optString(k)) }
                }
                return
            }
            parseKv(v).forEach { (k, v2) -> header.putIfAbsent(k, v2) }
        }

        fun channel(name: String, url: String, group: String): LiveChannel = LiveChannel(
            name = name.ifBlank { DEFAULT_CHANNEL },
            url = url,
            group = group.ifBlank { DEFAULT_GROUP },
            logo = logo,
            epg = epg.ifBlank { tvgName },
            tvgId = tvgId,
            tvgName = tvgName,
            tvgChno = tvgChno,
            ua = ua,
            referer = referer,
            header = header.toMap(),
            catchupType = catchupType,
            catchupSource = catchupSource,
            catchupReplace = catchupReplace,
            click = click,
            format = format,
            origin = origin,
            parse = parse,
        )
    }

    // ── JSON 订阅 ─────────────────────────────────────────────────────
    private fun parseJson(raw: String): List<LiveChannel> = runCatching {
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

                val meta = Meta()
                co.optJSONObject("header")?.let { ho ->
                    ho.keys().forEach { k -> meta.header[k] = ho.optString(k) }
                }
                val rawMeta = linkedMapOf<String, String>()
                listOf("logo", "epg", "ua", "click", "format", "origin", "referer",
                    "tvg-id", "tvg-name", "tvg-chno").forEach { k ->
                    co.optString(k).takeIf { it.isNotBlank() }?.let { rawMeta[k] = it }
                }
                co.optString("parse").takeIf { it.isNotBlank() }?.let { rawMeta["parse"] = it }
                co.optString("catchup-source").takeIf { it.isNotBlank() }?.let { rawMeta["catchup-source"] = it }
                co.optString("catchup-replace").takeIf { it.isNotBlank() }?.let { rawMeta["catchup-replace"] = it }
                co.optJSONObject("catchup")?.let { cj ->
                    listOf("type", "source", "replace").forEach { k ->
                        cj.optString(k).takeIf { it.isNotBlank() }?.let { rawMeta["catchup-$k"] = it }
                    }
                }
                meta.merge(rawMeta)
                // meta.merge 只认 catchup / header；这里补 JSON 专属的 catchup-* 键。
                meta.catchupType = co.optJSONObject("catchup")?.optString("type")?.ifBlank { meta.catchupType } ?: meta.catchupType
                meta.catchupSource = co.optString("catchup-source").ifBlank {
                    co.optJSONObject("catchup")?.optString("source")?.ifBlank { meta.catchupSource } ?: meta.catchupSource
                }
                meta.catchupReplace = co.optString("catchup-replace").ifBlank {
                    co.optJSONObject("catchup")?.optString("replace")?.ifBlank { meta.catchupReplace } ?: meta.catchupReplace
                }
                for (u in urls) out += meta.channel(name, u, group)
            }
        }
        out
    }.getOrDefault(emptyList())

    // ── M3U ───────────────────────────────────────────────────────────
    private fun parseM3u(raw: String): List<LiveChannel> {
        val text = raw.replace("\r\n", "\n").replace('\r', '\n')
        val out = mutableListOf<LiveChannel>()
        var currentGroup = DEFAULT_GROUP
        var pending = Meta()
        for (rawLine in text.split('\n')) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTM3U", true)) {
                pending = Meta(); pending.merge(m3uMeta(line)); continue
            }
            if (isSettingLine(line) || isSettingLine(line.removePrefix("#"))) {
                pending.merge(m3uSettings(line)); continue
            }
            if (line.startsWith("#EXTINF", true) || line.contains("#EXTINF")) {
                currentGroup = normGroup(attr(line, "group-title")).ifBlank { currentGroup }
                val ch = Meta()
                // v160：对齐上游 live_parser.dart::extractM3uName —— 频道名取 #EXTINF
                // 最后一个逗号后的显示名（兼容属性引号内逗号），此前本地传空名一律兜底「直播」。
                ch.name = extractM3uName(line)
                ch.merge(m3uMeta(line))
                ch.copyFrom(pending)
                // 上游 _Channel.name 已由 EXTINF 末段确定；m3uMeta 的 tvg-name 只作为 epg 兜底，
                // copyFrom 不会覆盖已赋值的 name（Meta 的 name 不参与 copyFrom），故这里保持 extract 结果。
                pending = ch
                continue
            }
            if (line.startsWith("#")) continue
            val parts = line.split('|', limit = 2)
            val url = parts[0].trim()
            if (!isLiveUrl(url)) continue
            if (parts.size > 1) {
                // 上游 _parseHeaderString：url|K=V 全部作为请求头，不当作 ua/origin 字段。
                parseKv(parts[1]).forEach { (k, v) -> pending.header.putIfAbsent(k, v) }
            }
            out += pending.channel(pending.name, url, currentGroup)
            pending = Meta()
        }
        return out
    }

    // ── TXT ───────────────────────────────────────────────────────────
    private fun parseTxt(raw: String): List<LiveChannel> {
        val text = raw.replace("\r\n", "\n").replace('\r', '\n')
        val out = mutableListOf<LiveChannel>()
        var group = DEFAULT_GROUP
        var pending = Meta()
        for (rawLine in text.split('\n')) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (isSettingLine(line) || isSettingLine(line.removePrefix("#"))) {
                pending.merge(m3uSettings(line)); continue
            }
            if (line.startsWith("#")) continue
            if (line.contains("#genre#")) {
                group = normGroup(line.split(',', limit = 2)[0].trim()).ifBlank { DEFAULT_GROUP }
                pending = Meta()
                continue
            }
            if (!line.contains(",")) continue
            val split = line.split(',', limit = 2)
            val name = split[0].trim()
            for (piece in split[1].split('#')) {
                val parts = piece.trim().split('|', limit = 2)
                val u = parts[0].trim()
                if (!isLiveUrl(u)) continue
                val ch = Meta(); ch.copyFrom(pending)
                if (parts.size > 1) parseKv(parts[1]).forEach { (k, v) -> ch.header.putIfAbsent(k, v) }
                out += ch.channel(name, u, group)
            }
            pending = Meta()
        }
        return out
    }

    /**
     * 对齐上游 text_utils.dart::normalizeGroupName：trim + 去引号，
     * legacy 默认组名 "Ungrouped"（忽略大小写）归一为本地默认组名。
     * 空值由各调用点的 ifBlank 兜底为 DEFAULT_GROUP。
     */
    private fun normGroup(s: String): String {
        val t = s.trim().trim('"')
        return if (t.equals("Ungrouped", ignoreCase = true)) DEFAULT_GROUP else t
    }

    /** 频道名正则：最后一个逗号后的显示名（对齐上游 _epName = r'\s*,\s*(.+?)\s*$'）。 */
    private val reEpName = Regex("""\s*,\s*(.+?)\s*${'$'}""")

    /**
     * v160：取 #EXTINF 行末段的频道名，兼容属性引号内逗号。
     * 对齐上游 core/utils/text_utils.dart::extractM3uName：
     *  - 引号成对闭合时，用正则取最后一个逗号后的显示名（正则引擎从左到右匹配，
     *    `.+?` 配合 `$` 锚点自然落到最后一个逗号）。
     *  - 引号未闭合（属性里带了奇数个引号）时，按最后一个 `",` 之后截取，避免把
     *    `tvg-name="央视,综合"` 这类引号内逗号误当分隔符。
     */
    private fun extractM3uName(line: String): String {
        var inQuote = false
        for (c in line) if (c == '"') inQuote = !inQuote
        if (!inQuote) {
            return reEpName.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        }
        val idx = line.lastIndexOf("\",")
        if (idx >= 0) return line.substring(idx + 2).trim()
        return reEpName.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    /** 对齐上游 m3uMeta：EXTINF 里的 tvg-* / ua / catchup 三段。 */
    private fun m3uMeta(line: String): Map<String, String> {
        val out = linkedMapOf<String, String>()
        fun put(k: String, v: String) { if (v.isNotBlank()) out[k] = v }
        put("logo", attr(line, "tvg-logo"))
        put("epg", attr(line, "tvg-url"))
        put("tvg-id", attr(line, "tvg-id"))
        put("tvg-name", attr(line, "tvg-name"))
        put("tvg-chno", attr(line, "tvg-chno"))
        put("ua", attr(line, "ua"))
        val catchup = attr(line, "catchup")
        val source = attr(line, "catchup-source")
        val replace = attr(line, "catchup-replace")
        if (catchup.isNotBlank() || source.isNotBlank() || replace.isNotBlank()) {
            out["catchup"] = "$catchup\u0001$source\u0001$replace"
        }
        return out
    }

    /** 对齐上游 isSettingLine：裸 ua=/parse=/click=/... 与 VLC/Kodi 特殊行。 */
    private fun isSettingLine(line: String): Boolean {
        val l = line.trim()
        return listOf("ua", "parse", "click", "player", "header", "format", "origin", "referer")
            .any { l.startsWith(it, true) } ||
            l.startsWith("#EXTHTTP:", true) ||
            l.startsWith("#EXTVLCOPT:", true) ||
            l.startsWith("#KODIPROP:", true)
    }

    /** 对齐上游 m3uSettings。 */
    private fun m3uSettings(raw: String): Map<String, String> {
        val line = raw.trim()
        val out = linkedMapOf<String, String>()
        fun value(key: String): String {
            val idx = line.indexOf("$key=", ignoreCase = true)
            if (idx < 0) return ""
            return line.substring(idx + key.length + 1).trim().trim('"')
        }
        fun put(k: String, v: String) { if (v.isNotBlank()) out[k] = v }
        put("ua", value("ua"))
        put("parse", value("parse"))
        put("click", value("click"))
        put("header", value("header"))
        put("format", value("format"))
        put("origin", value("origin"))
        put("referer", value("referer"))
        if (line.startsWith("#EXTHTTP:", true)) put("header", line.substringAfter(":").trim())
        if (line.startsWith("#EXTVLCOPT:", true)) {
            if (line.contains("http-user-agent", true)) put("ua", value("http-user-agent"))
            if (line.contains("http-origin", true)) put("origin", value("http-origin"))
            if (line.contains("http-referrer", true)) put("referer", value("http-referrer"))
        }
        if (line.startsWith("#KODIPROP:", true) && line.contains("manifest_type=", true)) {
            put("format", value("manifest_type"))
        }
        return out
    }

    private fun attr(line: String, key: String): String =
        Regex("$key\\s*=\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE)
            .find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty()

    /** `K=V&K2=V2`（值可带引号）：上游 url| 内联头与 header= 设置行。 */
    private fun parseKv(text: String): Map<String, String> {
        val out = linkedMapOf<String, String>()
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
