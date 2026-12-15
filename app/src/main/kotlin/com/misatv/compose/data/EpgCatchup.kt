package com.misatv.compose.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.Charset
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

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
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    // v134：对齐上游 epg_service.dart —— 6 小时内复用缓存，回源失败退回旧缓存。
    private const val TTL_MS = 6L * 60 * 60 * 1000
    private const val EPG_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"
    private data class CachedXml(val text: String, val at: Long)
    private val xmlCache = mutableMapOf<String, CachedXml>()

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

    private val reTzFull = Regex("^([+-])(\\d{2}):?(\\d{2})$")
    private val reTzHour = Regex("^([+-])(\\d{2})$")

    /**
     * 对齐上游 epg.dart::parseTzOffset：
     * `Z`/`z`→0，`±HH:mm`/`±HHmm`→分钟，`±HH`→小时*60，其它→null。
     */
    private fun parseTzOffset(offset: String): Int? {
        val s = offset.trim()
        if (s.equals("Z", ignoreCase = true)) return 0
        reTzFull.matchEntire(s)?.let { m ->
            val sign = if (m.groupValues[1] == "-") -1 else 1
            return sign * (m.groupValues[2].toInt() * 60 + m.groupValues[3].toInt())
        }
        reTzHour.matchEntire(s)?.let { m ->
            val sign = if (m.groupValues[1] == "-") -1 else 1
            return sign * m.groupValues[2].toInt() * 60
        }
        return null
    }

    /**
     * 对齐上游 epg.dart::parseXmltvEpoch：
     * 前 14 位 `yyyyMMddHHmmss` 严格校验；其余为时区偏移（parseTzOffset），
     * 带偏移按 UTC 基准减偏移；无偏移按本机时区解释（上游 DateTime(...) 语义）。
     * 解析失败返回 0（上层按 start > 0 过滤）。
     */
    private fun parseXmltvEpoch(source: String): Long {
        val s = source.trim()
        if (s.length < 14) return 0L
        val digits = s.substring(0, 14)
        if (!digits.all { it in '0'..'9' }) return 0L
        val y = digits.substring(0, 4).toIntOrNull() ?: return 0L
        val mo = digits.substring(4, 6).toIntOrNull() ?: return 0L
        val d = digits.substring(6, 8).toIntOrNull() ?: return 0L
        val h = digits.substring(8, 10).toIntOrNull() ?: return 0L
        val mi = digits.substring(10, 12).toIntOrNull() ?: return 0L
        val sec = digits.substring(12, 14).toIntOrNull() ?: return 0L
        if (mo !in 1..12 || d !in 1..31 || h > 23 || mi > 59 || sec > 59) return 0L
        val rest = s.substring(14).trim()
        return if (rest.isNotEmpty()) {
            val offset = parseTzOffset(rest) ?: return 0L
            val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.getDefault())
            cal.clear()
            cal.set(y, mo - 1, d, h, mi, sec)
            cal.timeInMillis - offset * 60_000L
        } else {
            val cal = Calendar.getInstance(Locale.getDefault())
            cal.clear()
            cal.set(y, mo - 1, d, h, mi, sec)
            cal.timeInMillis
        }
    }

    /** 兼容旧调用：单个 XMLTV 地址 + 单个频道键。 */
    suspend fun fetch(url: String, channelKey: String): Result<List<Program>> =
        fetch(listOf(url), listOf(channelKey))

    /**
     * v134：对齐上游 epg_service.dart —— 多地址、多频道键，6h 内存/磁盘缓存，
     * gzip/GBK 解码，回源失败退回旧缓存（不阻断直播播放）。
     * v165：对齐上游 buildEpgMap —— 增加 <channel id><display-name> 别名反查匹配 +
     * 多文档 start|stop|title 去重，修复「programme 用 tvg-id、用户键是中文频道名」匹配失败/重复。
     */
    suspend fun fetch(
        urls: Collection<String>,
        channelKeys: Collection<String>,
        refresh: Boolean = false,
    ): Result<List<Program>> = withContext(Dispatchers.IO) {
        runCatching {
            val keys = channelKeys.map(::normChannelKey).filter { it.isNotBlank() }.toSet()
            val all = mutableListOf<Program>()
            // 对齐上游 XmltvChannel：<channel id> -> <display-name> 列表，channel 属性匹配不上时反查。
            val aliasById = mutableMapOf<String, List<String>>()
            for (u in urls.map { it.trim() }.filter { it.isNotBlank() }.distinct()) {
                val xml = loadXml(u, refresh) ?: continue
                all += parseXmltv(xml, "")
                // 上游 putIfAbsent：多个文档同一 channel id 保留首个 display-name 列表。
                for ((cid, names) in parseChannelAliases(xml)) aliasById.putIfAbsent(cid, names)
            }
            fun matches(ch: String): Boolean {
                val norm = normChannelKey(ch)
                if (norm.isEmpty()) return false
                if (keys.any { it == norm }) return true
                // 上游 buildEpgMap：programme.channel 命中不了时，用 <channel id=channel> 的 display-name 反查。
                return aliasById[ch.trim()]?.any { name -> keys.any { it == normChannelKey(name) } } == true
            }
            val picked = if (keys.isEmpty()) all else all.filter { matches(it.channelId) }
            // 对齐上游 buildEpgMap 的 dedupe '$start|$stop|$title'：多份 EPG 重叠只保留一条。
            val seen = HashSet<String>()
            picked.filter { p -> seen.add("${p.startMs}|${p.endMs}|${p.title}") }
                .sortedBy { it.startMs }
        }
    }

    /** 频道键/节目 channel 归一化：去空格 + 小写，用于忽略大小写与空格差异的匹配。 */
    private fun normChannelKey(s: String): String = s.trim().replace(" ", "").lowercase()

    /**
     * 对齐上游 epg.dart::parseXmltv 的 XmltvChannel 部分：
     * 解析 <channel id="x"><display-name>名1</display-name>...</channel>，
     * 返回 channel-id -> display-name 列表，供 programme.channel 匹配不上时反查（兼容 tvg-id 订阅）。
     */
    private fun parseChannelAliases(xml: String): Map<String, List<String>> {
        if (xml.isBlank()) return emptyMap()
        val out = mutableMapOf<String, MutableList<String>>()
        try {
            val parser = org.xmlpull.v1.XmlPullParserFactory.newInstance().newPullParser()
            parser.setInput(java.io.StringReader(xml))
            var evt = parser.eventType
            var id = ""
            val names = mutableListOf<String>()
            while (evt != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if (evt == org.xmlpull.v1.XmlPullParser.START_TAG && parser.name == "channel") {
                    id = parser.getAttributeValue(null, "id").orEmpty().trim()
                    names.clear()
                } else if (evt == org.xmlpull.v1.XmlPullParser.START_TAG && parser.name == "display-name") {
                    val n = parser.nextText().orEmpty().trim()
                    if (n.isNotEmpty() && !names.contains(n)) names += n
                } else if (evt == org.xmlpull.v1.XmlPullParser.END_TAG && parser.name == "channel") {
                    if (id.isNotEmpty() && names.isNotEmpty()) out.getOrPut(id) { mutableListOf() }.addAll(names)
                    id = ""; names.clear()
                }
                evt = parser.next()
            }
        } catch (_: Throwable) { /* 解析失败返回已收集的部分 */ }
        return out
    }

    /** 对齐上游 collectEpgUrls：线路级地址为先，频道级 epg 兜底；跳过模板/非 http/非 xml|gz。 */
    fun collectEpgUrls(liveEpg: String, channelEpgs: Collection<String>): List<String> {
        val out = mutableListOf<String>()
        fun push(raw: String) {
            val t = raw.trim()
            if (t.isEmpty() || t.contains('{')) return
            if (!t.startsWith("http://", true) && !t.startsWith("https://", true)) return
            val low = t.lowercase()
            if (!low.contains("xml") && !low.contains("gz")) return
            if (!out.contains(t)) out += t
        }
        liveEpg.split(',').forEach(::push)
        channelEpgs.forEach(::push)
        return out
    }

    private fun loadXml(url: String, refresh: Boolean): String? {
        val now = System.currentTimeMillis()
        val mem = xmlCache[url]
        if (!refresh && mem != null && now - mem.at < TTL_MS) return mem.text
        val file = cacheFile(url)
        if (!refresh && file.exists() && now - file.lastModified() < TTL_MS) {
            val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
            if (!text.isNullOrBlank()) {
                xmlCache[url] = CachedXml(text, file.lastModified())
                return text
            }
        }
        val fresh = runCatching { fetchText(url) }.getOrNull()
        if (!fresh.isNullOrBlank()) {
            xmlCache[url] = CachedXml(fresh, now)
            runCatching {
                file.parentFile?.mkdirs()
                file.writeText(fresh, Charsets.UTF_8)
            }
            return fresh
        }
        // 回源失败：宁可用旧缓存，也不要让节目单整页空白。
        if (file.exists()) {
            val stale = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
            if (!stale.isNullOrBlank()) {
                xmlCache[url] = CachedXml(stale, file.lastModified())
                return stale
            }
        }
        return mem?.text
    }

    private fun fetchText(url: String): String {
        val req = Request.Builder().url(url).get()
            .header("User-Agent", EPG_UA).header("Accept", "*/*").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("EPG HTTP ${resp.code}")
            var bytes = resp.body?.bytes() ?: ByteArray(0)
            if (bytes.size > 1 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
                bytes = GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
            }
            return decodeXml(bytes)
        }
    }

    private fun decodeXml(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val head = String(bytes.copyOfRange(0, minOf(256, bytes.size)), Charset.forName("ISO-8859-1"))
        val enc = Regex("""encoding\s*=\s*["']([\w-]+)["']""", RegexOption.IGNORE_CASE)
            .find(head)?.groupValues?.getOrNull(1)?.lowercase() ?: "utf-8"
        val charset = when (enc) {
            "gbk", "gb2312", "gb18030" -> Charset.forName("GBK")
            else -> Charsets.UTF_8
        }
        return String(bytes, charset).replace("\uFEFF", "")
    }

    private fun cacheFile(url: String): File =
        File(File(Repository.appContext().filesDir, "epg_cache"), md5(url) + ".xml")

    private fun md5(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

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
                parseXmltvEpoch(s)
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
