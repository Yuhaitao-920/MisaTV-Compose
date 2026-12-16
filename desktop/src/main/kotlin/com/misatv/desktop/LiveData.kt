package com.misatv.desktop

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 桌面版直播订阅解析，对齐 Android data/LiveParser.kt（上游 services/live/live_parser.dart）。
 * 桌面无 org.json，用 kotlinx-serialization JsonElement 实现 JSON / M3U / TXT 三种判别解析。
 * 同一频道多线路输出为多条同名 LiveChannel（供同名换线）。
 */
object LiveData {
    private const val DEFAULT_GROUP = "默认"
    private const val DEFAULT_CHANNEL = "直播"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    data class LiveChannel(
        val name: String = "",
        val url: String = "",
        val group: String = DEFAULT_GROUP,
        val logo: String = "",
        val epg: String = "",
        val ua: String = "",
        val referer: String = "",
        val header: Map<String, String> = emptyMap(),
    )

    /** 订阅地址本身就是 HLS 清单（非频道清单）。对齐上游 isDirectPlaylist。 */
    fun isDirectPlaylist(raw: String): Boolean {
        val u = raw.uppercase()
        return u.contains("#EXT-X-TARGETDURATION") ||
            u.contains("#EXT-X-MEDIA-SEQUENCE") ||
            u.contains("#EXT-X-STREAM-INF")
    }

    fun directStream(name: String, url: String, sourceLabel: String = ""): List<LiveChannel> {
        val g = if (sourceLabel.isNotBlank()) "$sourceLabel · $DEFAULT_GROUP" else DEFAULT_GROUP
        return listOf(LiveChannel(name.ifBlank { DEFAULT_CHANNEL }, url, g))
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
            s.startsWith("{") -> parseJson(s)
            s.startsWith("#EXTM3U", true) || s.contains("#EXTINF") -> parseM3u(s)
            else -> parseTxt(s)
        }
        return parsed.map { ch ->
            var out = ch
            if (defaultUa.isNotBlank() && out.ua.isBlank()) out = out.copy(ua = defaultUa)
            if (defaultReferer.isNotBlank() && out.referer.isBlank()) out = out.copy(referer = defaultReferer)
            if (sourceLabel.isNotBlank() && !out.group.startsWith(sourceLabel)) {
                out = out.copy(group = "$sourceLabel · ${out.group}")
            }
            out
        }
    }

    private fun str(e: JsonElement?, default: String = ""): String =
        (e as? JsonPrimitive)?.contentOrNull?.trim()?.ifEmpty { default } ?: default

    private fun obj(e: JsonElement?): JsonObject? = e as? JsonObject
    private fun arr(e: JsonElement?): List<JsonElement> = (e as? JsonArray)?.toList().orEmpty()

    private fun headerMap(e: JsonElement?): Map<String, String> = when (e) {
        is JsonObject -> e.entries.associate { it.key to str(it.value) }.filterValues { it.isNotEmpty() }
        is JsonPrimitive -> runCatching {
            val o = json.parseToJsonElement(e.content) as? JsonObject ?: return@runCatching emptyMap()
            o.entries.associate { it.key to str(it.value) }.filterValues { it.isNotEmpty() }
        }.getOrDefault(emptyMap())
        else -> emptyMap()
    }

    private fun channelFromObj(o: JsonObject, groupFallback: String): LiveChannel? {
        val name = str(o["name"]).ifBlank { str(o["title"]) }
        val url = str(o["url"]).ifBlank { str(o["playbackUrl"]) }
        if (url.isBlank()) return null
        return LiveChannel(
            name = name.ifBlank { DEFAULT_CHANNEL },
            url = url,
            group = str(o["group"], groupFallback),
            logo = str(o["logo"]).ifBlank { str(o["tvg-logo"]) },
            epg = str(o["epg"]).ifBlank { str(o["tvg-id"]) },
            ua = str(o["ua"]),
            referer = str(o["referer"]),
            header = headerMap(o["header"]),
        )
    }

    /** TVBox JSON：{"group":"...","channels":[...]} 或裸数组。 */
    private fun parseJson(raw: String): List<LiveChannel> = runCatching {
        val el = json.parseToJsonElement(raw)
        val out = mutableListOf<LiveChannel>()
        when (el) {
            is JsonArray -> el.forEach { item ->
                val o = obj(item) ?: return@forEach
                // 顶层分组对象：{"name":"央视","channels":[...]}
                val nested = arr(o["channels"])
                if (nested.isNotEmpty()) {
                    val g = str(o["name"], str(o["group"], DEFAULT_GROUP))
                    nested.forEach { c -> obj(c)?.let { channelFromObj(it, g)?.let(out::add) } }
                } else {
                    channelFromObj(o, DEFAULT_GROUP)?.let(out::add)
                }
            }
            is JsonObject -> {
                val g = str(el["group"], str(el["name"], DEFAULT_GROUP))
                val channels = arr(el["channels"]).ifEmpty { arr(el["list"]) }
                channels.forEach { c -> obj(c)?.let { channelFromObj(it, g)?.let(out::add) } }
                if (channels.isEmpty()) channelFromObj(el, g)?.let(out::add)
            }
            else -> emptyList<LiveChannel>()
        }
        out
    }.getOrDefault(emptyList())

    /** M3U：#EXTINF 行解析 group-title/tvg-logo/tvg-id，下一行取 URL；裸设置行 ua=/referer=。 */
    private fun parseM3u(raw: String): List<LiveChannel> {
        val lines = raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val out = mutableListOf<LiveChannel>()
        var pendingName = ""
        var pendingGroup = DEFAULT_GROUP
        var pendingLogo = ""
        var pendingEpg = ""
        var globalUa = ""
        var globalReferer = ""
        for (line in lines) {
            when {
                line.startsWith("#EXTINF", true) -> {
                    pendingGroup = attrOf(line, "group-title").ifEmpty {
                        line.substringAfterLast(',', "").trim().let { namePart ->
                            if (namePart.contains('|')) namePart.substringBefore('|').trim() else ""
                        }
                    }.ifEmpty { DEFAULT_GROUP }
                    pendingLogo = attrOf(line, "tvg-logo")
                    pendingEpg = attrOf(line, "tvg-id")
                    pendingName = line.substringAfterLast(',', "").trim()
                        .let { if (it.contains('|')) it.substringBefore('|').trim() else it }
                }
                line.startsWith("#EXTVLCOPT:", true) || line.startsWith("#KODIPROP:", true) -> {
                    val kv = line.substringAfter(':', "").trim()
                    if (kv.startsWith("http-header-fields", true)) {
                        val header = kv.substringAfter('=', "").trim()
                        if (header.contains("referer", true)) globalReferer = headerAfterColon(header)
                        if (header.contains("user-agent", true)) globalUa = headerAfterColon(header)
                    }
                }
                line.startsWith("ua=", true) -> globalUa = line.substringAfter('=', "")
                line.startsWith("referer=", true) -> globalReferer = line.substringAfter('=', "")
                line.startsWith("#") -> Unit
                else -> {
                    if (pendingName.isBlank()) pendingName = DEFAULT_CHANNEL
                    out += LiveChannel(
                        name = pendingName, url = line, group = pendingGroup,
                        logo = pendingLogo, epg = pendingEpg,
                        ua = globalUa, referer = globalReferer,
                    )
                    pendingName = ""; pendingGroup = DEFAULT_GROUP; pendingLogo = ""; pendingEpg = ""
                }
            }
        }
        return out
    }

    private fun attrOf(line: String, key: String): String =
        Regex("$key=\"([^\"]*)\"", RegexOption.IGNORE_CASE).find(line)?.groupValues?.get(1).orEmpty()

    private fun headerAfterColon(header: String): String = header.substringAfter(':', "").trim()

    /** TXT：分组行 `组名,#genre#`，频道行 `名称,url1#url2`（多线路）。 */
    private fun parseTxt(raw: String): List<LiveChannel> {
        var group = DEFAULT_GROUP
        val out = mutableListOf<LiveChannel>()
        raw.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            if (line.contains(",#genre#", true)) {
                group = line.substringBefore(",", "").trim().ifEmpty { DEFAULT_GROUP }
                return@forEach
            }
            val comma = line.indexOf(',')
            if (comma <= 0) return@forEach
            val name = line.substring(0, comma).trim()
            val urls = line.substring(comma + 1).split('#').map { it.trim() }.filter { it.isNotEmpty() }
            urls.forEach { url -> out += LiveChannel(name.ifEmpty { DEFAULT_CHANNEL }, url, group) }
        }
        return out
    }
}
