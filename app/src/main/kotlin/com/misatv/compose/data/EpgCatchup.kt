package com.misatv.compose.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * v118：直播节目单 + 回看（对齐上游 services/live/epg.dart + catchup.dart）。
 * - EPG：拉取 XMLTV 文件，按 tvg-id / 频道名取当天节目；断网或没有源时返回空。
 * - 回看：按 m3u catchup-source 模板（{start}/{end}/{date}/{Y}{m}{d}/{H}{M} 等占位符）
 *   生成具体节目的回看地址。频道未声明 catchup 时给出「默认回看」的通用拼接兜底。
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
                // XMLTV 常见 "20241210120000 +0800"，也可能没有空格/时区。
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

    /**
     * 为某个节目生成回看地址。优先用频道自带的 catchup-source 模板；
     * 没有模板时按 catchupType=shift 用直播地址 + ?start={ts} 兜底（部分运营商可用）。
     */
    fun buildCatchupUrl(channel: LiveChannel, program: Program): String? {
        val startSec = program.startMs / 1000
        val endSec = program.endMs / 1000
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = program.startMs }
        val Y = String.format(Locale.getDefault(), "%04d", cal.get(java.util.Calendar.YEAR))
        val m = String.format(Locale.getDefault(), "%02d", cal.get(java.util.Calendar.MONTH) + 1)
        val d = String.format(Locale.getDefault(), "%02d", cal.get(java.util.Calendar.DAY_OF_MONTH))
        val H = String.format(Locale.getDefault(), "%02d", cal.get(java.util.Calendar.HOUR_OF_DAY))
        val M = String.format(Locale.getDefault(), "%02d", cal.get(java.util.Calendar.MINUTE))
        val S = String.format(Locale.getDefault(), "%02d", cal.get(java.util.Calendar.SECOND))
        val date = "$Y-$m-$d"
        val template = channel.catchupSource.trim()
        if (template.isNotBlank()) {
            return template
                .replace("{start}", startSec.toString())
                .replace("{end}", endSec.toString())
                .replace("{startsec}", startSec.toString())
                .replace("{endsec}", endSec.toString())
                .replace("{date}", date)
                .replace("{Y}", Y).replace("{m}", m).replace("{d}", d)
                .replace("{H}", H).replace("{M}", M).replace("{S}", S)
                .replace("{year}", Y).replace("{month}", m).replace("{day}", d)
                .replace("{hour}", H).replace("{minute}", M)
        }
        // 兜底：m3u catchup="shift" 且直播地址是 http，尝试追加 start 参数。
        val liveUrl = channel.url.substringBefore('@')
        if (channel.catchupType.equals("shift", true) && liveUrl.startsWith("http", true)) {
            val sep = if (liveUrl.contains("?")) "&" else "?"
            return "$liveUrl${sep}start=$startSec"
        }
        return null
    }
}
