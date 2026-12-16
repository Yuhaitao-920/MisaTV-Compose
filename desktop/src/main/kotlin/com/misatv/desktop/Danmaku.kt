package com.misatv.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 外部弹幕（对齐上游 services/danmaku 目录 + Android danmaku 目录）：
 * 搜索番剧 → 展开剧集 → 拉 B 站 XML/JSON → 解析弹幕条目 → 生成 ASS 字幕文件，
 * 交给 mpv 的 libass 通过 sub-add 动态加载（scroll 用 \move 滚动 / top / bottom）。
 *
 * 桌面不叠 Compose 弹幕层（mpv 独立窗口），改走 ASS 轨，架构匹配、零新依赖。
 */
object Danmaku {
    data class Endpoint(val name: String = "", val url: String = "", val enabled: Boolean = true)

    /** 内置弹幕源（对齐上游 builtinDanmakuEndpoints，默认只启用炊烟袅袅）。 */
    val BUILTIN = listOf(
        Endpoint("炊烟袅袅", "https://danmu.cynn.top/cynnsq", true),
        Endpoint("LogVar", "https://dm.abai.ccwu.cc/abai", false),
        Endpoint("御坂", "https://dmk.abai.ccwu.cc/api/v1/abaibai", false),
        Endpoint("Lily", "https://danmu.lily.lat/lilyemby", false),
        Endpoint("墨云阁", "https://danmu.wangziyang.top/020116", false),
        Endpoint("麦当劳", "https://logo.saodu.work:8888", false),
        Endpoint("W佬", "https://dm.660505.xyz:8443/a123456", false),
        Endpoint("稳健", "https://dandan.wenjian.de/wenjian", false),
        Endpoint("鸢尾 Iris", "https://justdanmu.irisnb.com/iris-danmu", false),
        Endpoint("夏天", "https://dm.wodenas.xin/xiatianemby", false),
    )

    data class Item(val time: Double, val type: String, val text: String, val size: Int, val color: String)
    data class Candidate(
        val episodeId: Int = 0, val title: String = "", val episodeTitle: String = "",
        val episodeNumber: String = "", val source: String = "", val sourceName: String = "",
    )
    data class Anime(
        val animeId: Int, val title: String, val bangumiId: Int,
        val episodeCount: Int = 0, val source: String = "", val sourceName: String = "",
    )

    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Win-Box/0.98"
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS)
        .followRedirects(true).followSslRedirects(true).build()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }
    private val cache = LinkedHashMap<String, List<Item>>()

    // ── 纯函数（对齐 DanmakuUtil）──
    private val schemeRe = Regex("^[a-z][a-z0-9+.\\-]*://", RegexOption.IGNORE_CASE)
    private val hostCharsRe = Regex("^[A-Za-z0-9.\\-:@\\[\\]%]+$")
    private val nonLetterNumber = Regex("[^\\p{L}\\p{N}]+")

    fun normalizeEndpointBase(url: String): String {
        val s = url.trim(); if (s.isEmpty()) return ""
        val withScheme = if (schemeRe.containsMatchIn(s)) s else "https://$s"
        val hostPart = withScheme.replaceFirst(schemeRe, "").split(Regex("[/?#]")).first()
        if (hostPart.isEmpty() || !hostCharsRe.matches(hostPart)) return ""
        val lower = withScheme.lowercase(Locale.ROOT)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return ""
        return withScheme.trimEnd('/')
    }

    private fun joinApi(base: String, path: String) = normalizeEndpointBase(base) + path

    private fun fullToHalf(s: String): String {
        val sb = StringBuilder()
        s.forEach { c ->
            val code = c.code
            if (code in 0xFF01..0xFF5E) sb.append((code - 0xFEE0).toChar())
            else if (c == '\u3000') sb.append(' ') else sb.append(c)
        }
        return sb.toString()
    }

    private fun cleanTitle(s: String) = fullToHalf(s).lowercase(Locale.ROOT).replace(nonLetterNumber, "")

    private val digitsMap = mapOf('零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2, '兩' to 2,
        '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)

    private fun parseChineseNumber(raw: String): Int? {
        val s = raw.trim(); s.toIntOrNull()?.let { return it }
        var section = 0; var number = 0; var has = false
        for (ch in s) when (ch) {
            '十' -> { section += (if (number == 0) 1 else number) * 10; number = 0; has = true }
            '百' -> { section += (if (number == 0) 1 else number) * 100; number = 0; has = true }
            else -> digitsMap[ch]?.let { number = it; has = true }
        }
        return if (has) (section + number).takeIf { it > 0 } else null
    }

    private fun seasonOf(name: String): Int? {
        val s = fullToHalf(name)
        Regex("(?:S|SEASON)\\s*0*(\\d{1,2})(?=[Ee\\D]|$)", RegexOption.IGNORE_CASE).find(s)?.let {
            return it.groupValues[1].toIntOrNull()?.takeIf { n -> n in 1..99 }
        }
        Regex("第\\s*([0-9零〇一二三四五六七八九十百两兩]+)\\s*[季部]").find(s)?.let {
            return parseChineseNumber(it.groupValues[1])
        }
        return null
    }

    private fun queryCandidates(raw: String): List<String> {
        if (raw.isEmpty()) return emptyList()
        val base = fullToHalf(raw).trim()
        val seen = LinkedHashSet<String>(); val out = mutableListOf<String>()
        fun push(s: String) { val v = s.trim(); if (v.length >= 2 && seen.add(v)) out.add(v) }
        push(base)
        val noEp = base.replace(Regex("\\s*(?:第)?\\d+[集话期章]\\s*$"), "")
            .replace(Regex("\\s*全\\d+[集话]\\s*$"), "")
            .replace(Regex("\\s*更新至\\s*\\d+\\s*$"), "").trim()
        push(noEp)
        push(noEp.replace(nonLetterNumber, ""))
        push(base.replace(nonLetterNumber, ""))
        fun segment(s: String) = s.split(Regex("[-/~·:：|_]")).firstOrNull { it.trim().isNotEmpty() }?.trim() ?: s
        push(segment(noEp)); push(segment(base))
        return out.take(6)
    }

    private fun episodeNumberOf(title: String): Int? {
        val s = fullToHalf(title)
        Regex("(?:^|[^A-Za-z0-9])0*(\\d{1,4})\\s*[xX]\\s*0*(\\d{1,4})(?=$|[^A-Za-z0-9])").find(s)?.let {
            return it.groupValues[2].toIntOrNull()
        }
        Regex("\\b(?:S\\s*\\d{1,2}\\s*)?E(?:P)?\\s*0*(\\d{1,4})", RegexOption.IGNORE_CASE).find(s)?.let {
            return it.groupValues[1].toIntOrNull()
        }
        Regex("第\\s*([0-9零〇一二三四五六七八九十百两兩]+)\\s*(?:[-~+到至连播]\\s*(?:第)?\\s*([0-9零〇一二三四五六七八九十百两兩]+)\\s*)?[集话話期回]").find(s)?.let {
            return parseChineseNumber(it.groupValues[1])
        }
        Regex("(?:更新至|更新到|至)\\s*0*(\\d{1,4})\\s*[集话話期]?").find(s)?.let { return it.groupValues[1].toIntOrNull() }
        Regex("(?:^|[^A-Za-z0-9])0*(\\d{1,4})\\s*(?:集|话|期)?(?=$|[^A-Za-z0-9])").find(s)?.let {
            val n = it.groupValues[1].toIntOrNull() ?: return@let
            if (n in 1900..2099) return null
            return n
        }
        return null
    }

    private fun candidateMatchesEp(c: Candidate, targetEp: String): Boolean {
        val t = targetEp.replace(Regex("^0+"), "").trim(); if (t.isEmpty()) return false
        val n = c.episodeNumber.trim().toIntOrNull() ?: episodeNumberOf(c.episodeTitle)
        return n?.toString() == t
    }

    private fun rankAnimes(list: List<Anime>, keyword: String): List<Anime> {
        data class R(val a: Anime, val rank: Int, val sr: Int, val idx: Int)
        val k = cleanTitle(keyword); val seen = HashSet<String>(); val items = mutableListOf<R>()
        list.forEachIndexed { idx, a ->
            if (!seen.add("${a.source}::${a.title}")) return@forEachIndexed
            val t = cleanTitle(a.title)
            val rank = if (k.isEmpty() || t.isEmpty()) 2 else if (t == k) 0 else if (t.contains(k) || k.contains(t)) 1 else 2
            val season = seasonOf(keyword)
            val at = seasonOf(a.title)
            val sr = if (at == null || season == null) 1 else if (at == season) 0 else 2
            items.add(R(a, rank, sr, idx))
        }
        return items.sortedWith(compareBy<R> { it.rank }.thenBy { it.sr }.thenBy { it.idx }).map { it.a }
    }

    private fun pickForExpand(list: List<Anime>, max: Int): List<Anime> {
        val out = mutableListOf<Anime>(); val used = HashSet<String>()
        fun take(a: Anime) { if (out.size < max && used.add("${a.source}::${a.animeId}")) out.add(a) }
        list.forEach { if (out.size < max && out.none { x -> x.source == it.source }) take(it) }
        list.forEach { if (out.size < max) take(it) }
        return out
    }

    private fun sortByEp(list: List<Candidate>): List<Candidate> {
        val withEp = mutableListOf<Pair<Int, Candidate>>(); val noEp = mutableListOf<Candidate>()
        list.forEach { c ->
            val n = c.episodeNumber.trim().toIntOrNull() ?: episodeNumberOf(c.episodeTitle)
            if (n == null) noEp.add(c) else withEp.add(n to c)
        }
        return withEp.sortedBy { it.first }.map { it.second } + noEp
    }

    // ── 解析（对齐 DanmakuParser）──
    private val selfClosingD = Regex("""<d\s+([^>]*?)\s*/>""")
    private val dElement = Regex("""<d\s+([^>]*)>([\s\S]*?)</d>""")
    private val pAttr = Regex("""(?:^|\s)p\s*=\s*(?:"([^"]*)"|'([^']*)')""")
    private val cdata = Regex("""<!\[CDATA\[([\s\S]*?)]]>""")
    private val leadingFloat = Regex("""^\s*[+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?""")
    private val leadingInt = Regex("""^\s*([+-]?\d+)""")

    private fun toType(mode: Int): String? = when (mode) { 1, 2, 3, 6 -> "scroll"; 4 -> "bottom"; 5 -> "top"; else -> null }
    private fun toHexColor(n: Int): String {
        val hex = (n and 0xFFFFFFFF.toInt()).toUInt().toString(16).padStart(6, '0')
        return "#" + hex.takeLast(6)
    }
    private fun unescapeXml(s: String) = s.replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")

    private fun parseXml(xml: String): List<Item> {
        val out = mutableListOf<Item>()
        for (m in dElement.findAll(xml.replace(selfClosingD, ""))) {
            val pm = pAttr.find(m.groupValues[1]) ?: continue
            val p = (pm.groupValues[1].ifBlank { pm.groupValues[2] }).split(",")
            val time = leadingFloat.find(p.getOrNull(0) ?: "")?.value?.trim()?.toDoubleOrNull() ?: continue
            if (!time.isFinite()) continue
            val type = toType(leadingInt.find(p.getOrNull(1) ?: "")?.groupValues?.get(1)?.toIntOrNull() ?: 0) ?: continue
            val sizeRaw = leadingInt.find(p.getOrNull(2) ?: "")?.groupValues?.get(1)?.toIntOrNull() ?: 25
            val size = (if (sizeRaw == 0) 25 else sizeRaw).coerceIn(12, 40)
            val color = toHexColor(leadingInt.find(p.getOrNull(3) ?: "")?.groupValues?.get(1)?.toIntOrNull() ?: 0)
            var text = cdata.replace(m.groupValues[2]) { it.groupValues[1] }
            text = unescapeXml(text).replace("\r", "")
            if (text.isBlank()) continue
            out.add(Item(time, type, text, size, color))
        }
        return out
    }

    private fun parseJson(s: String): List<Item> {
        val root = runCatching { json.parseToJsonElement(s) }.getOrNull() ?: return emptyList()
        val arr: JsonArray = when {
            root is JsonArray -> root
            root is JsonObject && root["comments"] is JsonArray -> root["comments"] as JsonArray
            else -> return emptyList()
        }
        return arr.mapNotNull { el ->
            if (el !is JsonObject) return@mapNotNull null
            val p = (el["p"] as? JsonPrimitive)?.content?.split(",") ?: return@mapNotNull null
            val time = leadingFloat.find(p.getOrNull(0) ?: "")?.value?.trim()?.toDoubleOrNull() ?: return@mapNotNull null
            if (!time.isFinite()) return@mapNotNull null
            val type = toType(leadingInt.find(p.getOrNull(1) ?: "")?.groupValues?.get(1)?.toIntOrNull() ?: 0) ?: return@mapNotNull null
            val color = toHexColor(leadingInt.find(p.getOrNull(2) ?: "")?.groupValues?.get(1)?.toIntOrNull() ?: 0xFFFFFF)
            val text = (el["m"] as? JsonPrimitive)?.content.orEmpty()
            if (text.isBlank()) null else Item(time, type, text, 25, color)
        }
    }

    private fun parseResponse(text: String): List<Item> {
        val t = text.trim(); if (t.isEmpty()) return emptyList()
        return if (t.startsWith("<")) parseXml(t) else parseJson(t)
    }

    // ── 网络（对齐 DanmakuService）──
    private fun getText(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", UA).header("Accept", "*/*").build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) error("HTTP ${r.code}")
            return r.body?.string()?.trim().orEmpty()
        }
    }

    private fun asNum(v: JsonElement?): Long? = when (v) {
        is JsonPrimitive -> v.content.trim().toLongOrNull() ?: v.content.trim().toDoubleOrNull()?.toLong()
        else -> null
    }

    private fun parseAnimeList(text: String, source: String, sourceName: String): List<Anime> {
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: return emptyList()
        val arr: JsonArray = when {
            root is JsonArray -> root
            root is JsonObject && root["animes"] is JsonArray -> root["animes"] as JsonArray
            else -> return emptyList()
        }
        return arr.mapNotNull { el ->
            if (el !is JsonObject) return@mapNotNull null
            val id = asNum(el["animeId"])?.toInt() ?: return@mapNotNull null
            val title = ((el["animeTitle"] as? JsonPrimitive)?.content ?: (el["title"] as? JsonPrimitive)?.content ?: "").trim()
            if (title.isEmpty()) return@mapNotNull null
            Anime(id, title, asNum(el["bangumiId"])?.toInt() ?: id, asNum(el["episodeCount"])?.toInt() ?: 0, source, sourceName)
        }
    }

    private fun expand(a: Anime): List<Candidate> = runCatching {
        val text = getText(joinApi(a.source, "/api/v2/bangumi/${a.bangumiId}"))
        val root = json.parseToJsonElement(text) as? JsonObject ?: return emptyList()
        val bangumi = root["bangumi"] as? JsonObject ?: return emptyList()
        val eps = bangumi["episodes"] as? JsonArray ?: return emptyList()
        val title = a.title.ifBlank { (bangumi["animeTitle"] as? JsonPrimitive)?.content?.trim().orEmpty() }
        eps.mapNotNull { el ->
            if (el !is JsonObject) return@mapNotNull null
            val id = asNum(el["episodeId"])?.toInt() ?: return@mapNotNull null
            val epNum = (el["episodeNumber"] as? JsonPrimitive)?.content?.trim().orEmpty()
                .let { if (it.matches(Regex("\\d{1,4}"))) it else "" }
            Candidate(id, title, (el["episodeTitle"] as? JsonPrimitive)?.content?.trim().orEmpty(), epNum, a.source, a.sourceName)
        }
    }.getOrElse { emptyList() }

    /** 搜索候选番剧（两级：keyword 搜 anime → 展开前 4 部剧集）。 */
    suspend fun search(keyword: String, ep: String? = null): List<Candidate> = withContext(Dispatchers.IO) {
        val base = keyword.trim(); if (base.isEmpty()) return@withContext emptyList()
        val live = BUILTIN.filter { it.enabled && it.url.isNotBlank() }
        if (live.isEmpty()) return@withContext emptyList()
        for (q in queryCandidates(base)) {
            val lists = live.map { e ->
                runCatching {
                    parseAnimeList(
                        getText(joinApi(e.url, "/api/v2/search/anime?keyword=${URLEncoder.encode(q, "UTF-8")}")),
                        normalizeEndpointBase(e.url), e.name,
                    )
                }.getOrElse { emptyList() }
            }
            val animes = rankAnimes(lists.flatten(), q).take(60)
            if (animes.isEmpty()) continue
            val expanded = pickForExpand(animes, 4).map { async(Dispatchers.IO) { expand(it) } }.awaitAll().flatten()
            if (expanded.isEmpty()) continue
            val ranked = if (!ep.isNullOrBlank()) {
                val target = ep.replace(Regex("^0+"), "")
                expanded.sortedBy { if (candidateMatchesEp(it, target)) 0 else 1 }
            } else expanded
            return@withContext sortByEp(ranked)
        }
        emptyList()
    }

    /** 拉某集的弹幕条目。 */
    suspend fun fetch(c: Candidate): List<Item> = withContext(Dispatchers.IO) {
        if (c.episodeId <= 0 || c.source.isBlank()) return@withContext emptyList()
        val key = "${normalizeEndpointBase(c.source)}|${c.episodeId}"
        cache[key]?.let { return@withContext it }
        val items = runCatching {
            parseResponse(getText(joinApi(c.source, "/api/v2/comment/${c.episodeId}?format=xml")))
        }.getOrElse { emptyList() }
        if (items.isNotEmpty()) {
            if (cache.size >= 100) cache.remove(cache.keys.first())
            cache[key] = items
        }
        items
    }

    /**
     * 生成 ASS 字幕文件（mpv libass 渲染）。滚动弹幕用 \move 从右到左，top/bottom 固定。
     * ASS 颜色是 &HBBGGRR&（与 #RRGGBB 相反）。
     */
    fun toAss(items: List<Item>, fontSize: Int = 25, speedSec: Double = 8.0): String {
        fun assColor(hex: String): String {
            val h = hex.trimStart('#'); if (h.length != 6) return "&HFFFFFF&"
            val r = h.substring(0, 2); val g = h.substring(2, 4); val b = h.substring(4, 6)
            return "&H$b$g$r&"
        }
        fun assTime(t: Double): String {
            val sec = t.coerceAtLeast(0.0)
            val h = (sec / 3600).toInt(); val m = ((sec % 3600) / 60).toInt(); val s = sec % 60
            return "%d:%02d:%02d.%02d".format(h, m, s.toInt(), ((s - s.toInt()) * 100).toInt())
        }
        val sb = StringBuilder()
        sb.appendLine("[Script Info]")
        sb.appendLine("ScriptType: v4.00+")
        sb.appendLine("PlayResX: 1920")
        sb.appendLine("PlayResY: 1080")
        sb.appendLine("WrapStyle: 2")
        sb.appendLine("[V4+ Styles]")
        sb.appendLine("Format: Name, Fontname, Fontsize, PrimaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding")
        sb.appendLine("Style: Dm,Microsoft YaHei,$fontSize,&H00FFFFFF,&H00000000,&H00000000,-1,0,0,0,100,100,0,0,1,1.5,0,2,10,10,10,1")
        sb.appendLine("[Events]")
        sb.appendLine("Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text")
        // 上限保护：避免上万条弹幕撑爆 ASS/解码。
        val capped = items.sortedBy { it.time }.take(3000)
        for (it in capped) {
            val start = it.time; val end = start + speedSec
            val text = it.text.replace("{", "(").replace("}", ")").replace("\\", "")
            val color = assColor(it.color)
            val prefix = when (it.type) {
                "top" -> "{\\a1\\c$color}"
                "bottom" -> "{\\a3\\c$color}"
                else -> "{\\an8\\move(1940,120,-400,120)\\c$color}"
            }
            sb.appendLine("Dialogue: 0,${assTime(start)},${assTime(end)},Dm,,0,0,0,,$prefix$text")
        }
        return sb.toString()
    }

    /** 写 ASS 到 data/subtitles/danmaku-<ts>.ass，返回绝对路径。 */
    fun writeAss(items: List<Item>): String {
        val dir = java.io.File(DesktopPaths.root(), "subtitles").apply { mkdirs() }
        val f = java.io.File(dir, "danmaku-${System.currentTimeMillis()}.ass")
        f.writeText(toAss(items), Charsets.UTF_8)
        DesktopLog.log("Danmaku", "弹幕 ASS 落盘: ${f.absolutePath} (${items.size} 条)")
        return f.absolutePath
    }
}
