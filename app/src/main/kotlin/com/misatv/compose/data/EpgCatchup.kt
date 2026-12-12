package com.misatv.compose.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 直播节目单 + 回看（对齐上游 services/live/epg.dart + catchup.dart）。
 * - EPG：拉取 XMLTV 文件，按 tvg-id / 频道名取当天节目；断网或没有源时返回空。
 * - 回看：支持 M3U 常见 catchup 约定 append / shift(utc,lutc) / xc(xtream) / flussonic / default，
 *   v133 另支持 catchup-replace 整体替换与更丰富的模板变量。
 */
object EpgCatchup {
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    data class Program(
        val title: String,
        val startMs: Long,
        val endMs: Long,
        val channelId: String = "",
    ) {
        val isPast: Boolean get() = endMs <= System.currentTimeMillis()
        val isLive: Boolean get() {
            val now = System.currentTimeMillis()
            return startMs <= now && now < endMs
        }
        val isFuture: Boolean get() = startMs > System.currentTimeMillis()
        fun rangeFmt(): String {
            val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
            return "${fmt.format(java.util.Date(startMs))}-${fmt.format(java.util.Date(endMs))}"
        }
    }

    private val XMLTV_DATE = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.getDefault())

    /** 拉取并解析 XMLTV 节目单。channelKey 用 tvg-id 或频道名匹配。 */
    suspend fun fetch(url: String, channelKey: String): Result<List<Program>> = withContext(Dispatchers.IO) {
        runCatching {
            if (url.isBlank()) return@runCatching emptyList()
            val req = Request.Builder().url(url).get().build()
            val xml = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("EPG HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }
            parseXmltv(xml, channelKey)
        }
    }

    /** 解析 XMLTV <programme start= stop= channel=> <title>…</title>。 */
    fun parseXmltv(xml: String, channelKey: String): List<Program> {
        if (xml.isBlank()) return emptyList()
        val out = mutableListOf<Program>()
        try {
            val parser = org.xmlpull.v1.XmlPullParserFactory.newInstance().newPullParser()
            parser.setInput(java.io.StringReader(xml))
            var evt = parser.eventType
            var start = 0L; var end = 0L; var ch = ""; var title = ""
            fun parseTime(s: String): Long = try {
                val normalized = if (s.length >= 15 && s[14] == ' ') s else
                    if (s.length == 14) "${s} +0000" else s
                XMLTV_DATE.parse(normalized)?.time ?: 0L
            } catch (_: Throwable) { 0L }

            while (evt != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if (evt == org.xmlpull.v1.XmlPullParser.START_TAG && parser.name == "programme") {
                    start = parseTime(parser.getAttributeValue(null, "start").orEmpty())
                    end = parseTime(parser.getAttributeValue(null, "stop").orEmpty())
                    ch = parser.getAttributeValue(null, "channel").orEmpty()
                    title = ""
                } else if (evt == org.xmlpull.v1.XmlPullParser.START_TAG && parser.name == "title") {
                    title = parser.nextText().orEmpty()
                } else if (evt == org.xmlpull.v1.XmlPullParser.END_TAG && parser.name == "programme") {
                    if (start > 0 && end > start) {
                        val match = channelKey.isBlank()
                            || ch.equals(channelKey, true)
                            || ch.equals(channelKey.replace(" ", ""), true)
                        if (match) out += Program(title.ifBlank { "未命名节目" }, start, end, ch)
                    }
                    start = 0; end = 0; ch = ""; title = ""
                }
                evt = parser.next()
            }
        } catch (_: Throwable) { /* 解析失败返回已收集的部分 */ }
        return out.sortedBy { it.startMs }
    }

    /** 为某个节目生成回看地址（对齐上游 catchup.dart buildCatchupUrl）。 */
    fun buildCatchupUrl(channel: LiveChannel, program: Program): String? {
        val live = channel.url.substringBefore('@').trim()
        val source = channel.catchupSource.trim()
        val type = channel.catchupType.trim().lowercase()
        if (live.isBlank() || program.endMs <= program.startMs) return null
        if (source.isBlank() && type.isBlank() && channel.catchupReplace.isBlank()) return null

        val startSec = program.startMs / 1000
        val endSec = program.endMs / 1000
        val nowSec = System.currentTimeMillis() / 1000
        val durationSec = (endSec - startSec).coerceIn(1L, 24L * 3600L).toInt()
        val cal = Calendar.getInstance().apply { timeInMillis = program.startMs }
        fun two(v: Int) = v.toString().padStart(2, '0')
        val Y = cal.get(Calendar.YEAR).toString()
        val mo = two(cal.get(Calendar.MONTH) + 1)
        val d = two(cal.get(Calendar.DAY_OF_MONTH))
        val h = two(cal.get(Calendar.HOUR_OF_DAY))
        val mi = two(cal.get(Calendar.MINUTE))
        val s = two(cal.get(Calendar.SECOND))

        val values = mapOf(
            "utc" to "$startSec", "lutc" to "$nowSec",
            "start" to "$startSec", "end" to "$endSec",
            "startsec" to "$startSec", "endsec" to "$endSec",
            "duration" to "$durationSec", "offset" to "${nowSec - startSec}",
            "Y" to Y, "m" to mo, "d" to d, "H" to h, "M" to mi, "S" to s,
            "Ymd" to "$Y$mo$d", "YmdHis" to "$Y$mo$d$h$mi$s",
            "Y-m-d" to "$Y-$mo-$d", "H-M" to "$h-$mi", "Y-m-d:H-M" to "$Y-$mo-$d:$h-$mi",
            "date" to "$Y-$mo-$d",
            "year" to Y, "month" to mo, "day" to d, "hour" to h, "minute" to mi, "second" to s,
        )
        fun expand(tpl: String) = Regex("\\$\\{([A-Za-z0-9_:-]+)\\}|\\{([A-Za-z0-9_:-]+)\\}")
            .replace(tpl) { mr -> values[mr.groupValues[1].ifBlank { mr.groupValues[2] }] ?: mr.value }
        fun isHttp(v: String) = v.startsWith("http://", true) || v.startsWith("https://", true)
        fun appendSuffix(base: String, suffix: String): String {
            val raw = suffix.trim()
            if (raw.isEmpty()) return base
            if (raw.startsWith("&")) return "$base$raw"
            if (raw.startsWith("?")) return if (base.contains("?")) "$base&${raw.substring(1)}" else "$base$raw"
            return "$base${if (base.contains("?")) "&" else "?"}$raw"
        }
        fun withQuery(base: String, extra: Map<String, String>): String? = runCatching {
            val uri = URI(base)
            val params = linkedMapOf<String, String>()
            if (!uri.query.isNullOrBlank()) {
                uri.query.split('&').forEach { p ->
                    val i = p.indexOf('=')
                    if (i > 0) params[URLDecoder.decode(p.substring(0, i), "UTF-8")] =
                        URLDecoder.decode(p.substring(i + 1), "UTF-8")
                }
            }
            extra.forEach { (k, v) -> params[k] = v }
            val q = params.entries.joinToString("&") { (k, v) ->
                "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
            }
            URI(uri.scheme, uri.authority, uri.path, q, uri.fragment).toString()
        }.getOrNull()

        // catchup-replace：把直播地址按模板整体替换（含变量），优先于其它方式。
        if (channel.catchupReplace.isNotBlank()) {
            val replaced = expand(channel.catchupReplace).trim()
            if (replaced.isNotBlank()) return if (isHttp(replaced)) replaced else appendSuffix(live, replaced)
        }
        // shift / timeshift：追加 utc / lutc。
        if (type == "shift" || type == "timeshift") {
            return withQuery(live, mapOf("utc" to "$startSec", "lutc" to "$nowSec"))
                ?: appendSuffix(live, "start=$startSec")
        }
        // xc / xtream。
        if (type == "xc" || type == "xtream") return buildXtream(live, cal, durationSec)
        // flussonic。
        if (type == "flussonic") {
            if (source.isNotBlank()) {
                val expanded = expand(source).trim()
                if (isHttp(expanded)) return expanded
                return appendSuffix(live, expanded)
            }
            return flussonicAbsolute(live, startSec)
        }
        // default / append：按 catchup-source 模板拼接。
        if (source.isBlank()) return null
        val expanded = expand(source).trim()
        if (isHttp(expanded)) return expanded
        return appendSuffix(live, expanded)
    }

    /** Xtream Codes：/live/<user>/<pass>/<stream> → /timeshift/<user>/<pass>/<minutes>/<stamp>/<stream>。 */
    private fun buildXtream(live: String, cal: Calendar, durationSec: Int): String? = runCatching {
        val uri = URI(live)
        val seg = uri.path?.split('/')?.filter { it.isNotEmpty() } ?: return null
        val idx = seg.indexOfFirst { it.equals("live", true) }
        if (idx < 0 || idx + 3 >= seg.size) return null
        val user = URLDecoder.decode(seg[idx + 1], "UTF-8")
        val pass = URLDecoder.decode(seg[idx + 2], "UTF-8")
        val rawStream = seg[idx + 3]
        val stream = if (rawStream.contains('.')) rawStream else "$rawStream.ts"
        if (user.isBlank() || pass.isBlank()) return null
        val minutes = ((durationSec + 59) / 60).coerceIn(1, 24 * 60)
        fun two(v: Int) = v.toString().padStart(2, '0')
        val stamp = "${cal.get(Calendar.YEAR)}-${two(cal.get(Calendar.MONTH) + 1)}-" +
            "${two(cal.get(Calendar.DAY_OF_MONTH))}:${two(cal.get(Calendar.HOUR_OF_DAY))}-${two(cal.get(Calendar.MINUTE))}"
        val base = "${uri.scheme}://${uri.authority}"
        "$base/timeshift/${URLEncoder.encode(user, "UTF-8")}/${URLEncoder.encode(pass, "UTF-8")}/" +
            "$minutes/$stamp/${URLEncoder.encode(stream, "UTF-8")}"
    }.getOrNull()

    /** Flussonic：/stream/index.m3u8 → /stream/timeshift_abs-<秒>.m3u8。 */
    private fun flussonicAbsolute(live: String, startSec: Long): String? = runCatching {
        val uri = URI(live)
        val seg = uri.path?.split('/')?.filter { it.isNotEmpty() }?.toMutableList() ?: return null
        if (seg.isEmpty()) return null
        val last = seg.last()
        if (!last.endsWith(".m3u8", true)) return null
        val stream = when (last.lowercase()) {
            "index.m3u8", "mono.m3u8", "playlist.m3u8" -> null
            else -> last.removeSuffix(".m3u8")
        }
        if (stream == null) {
            if (seg.size < 2) return null
            val dir = seg[seg.size - 2]
            seg.removeAt(seg.lastIndex); seg.removeAt(seg.lastIndex); seg.add(dir)
        } else {
            seg.removeAt(seg.lastIndex); seg.add(stream)
        }
        seg.add("timeshift_abs-$startSec.m3u8")
        URI(uri.scheme, uri.authority, "/" + seg.joinToString("/"), null, null).toString()
    }.getOrNull()
}
