package com.misatv.compose.spider

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 豆瓣数据层（按上游 discover_service.dart 移植）：详情页「相关推荐 / 影评」。
 *
 * 上游链路：subject_suggest（已被限流返回空）→ HTML 搜索兜底 → rexxar search。
 * 实测 2026-12：subject_suggest 恒返回 []，rexxar search `/search/subjects` 与
 * `/{movie|tv}/{id}/recommendations` 均可用，故以 rexxar 为主链路、subject_suggest 为辅。
 * 所有失败返回空结果，不向 UI 抛错；连续 403/429 熔断 10 分钟，避免拖死页面。
 */
object DoubanApi {
    private const val BASE = "https://m.douban.com/rexxar/api/v2"
    private val PC_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"
    private val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    private val JSON_HEADERS = mapOf(
        "Accept" to "application/json",
        "Referer" to "https://m.douban.com/",
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()

    // 与上游一致的内存缓存，6 小时有效
    private const val TTL = 6 * 60 * 60 * 1000L
    // v154：查不到（miss）的结果用短 TTL 缓存，避免首页同一批片名反复重组时重复发
    // rexxar + suggest 两次网络请求（日志里 7 个 miss 串行各 100~250ms，是首页加载慢的主因之一）。
    // 成功结果仍用 6h TTL；miss 5 分钟后允许重试，避免网络抖动导致长期无图。
    private const val MISS_TTL = 5 * 60 * 1000L
    private val subjectCache = mutableMapOf<String, Pair<Long, Subject?>>()
    private val extraCache = mutableMapOf<String, Pair<Long, DetailExtra?>>()
    private var blockedUntil = 0L
    private var blockStreak = 0
    // v157：HTML 搜索兜底的独立冷却/缓存（对齐上游 htmlSearchSubject）。403/429 只短路自己，
    // 不参与全局熔断，避免把仍然可用的 rexxar 接口一起停掉。
    private var htmlBlockedUntil = 0L
    private val htmlSubjectCache = mutableMapOf<String, Pair<Long, Subject?>>()

    data class Subject(
        val id: String,
        val mediaType: String,
        val title: String,
        val year: String,
        /** v132：rexxar 搜索返回的横版 cover_url（按片名补封面用），空串表示无。 */
        val coverUrl: String = "",
    )
    data class Rec(
        val id: String,
        val title: String,
        val poster: String,
        val year: String,
        val rating: Double?,
        val subtitle: String,
    )
    data class Review(
        val id: String,
        val title: String,
        val abstract: String,
        val rating: Double?,
        val author: String,
    )
    /**
     * 演职员（对齐上游 DoubanCastMember）：name 来自详情/演员表，avatar 为豆瓣图床 URL
     * （已经 ImageRelay.wrap 包装），role 为饰演角色（如「饰 张三」），可为空。
     */
    data class CastMember(val name: String, val avatar: String, val role: String, val category: String)
    data class DetailExtra(
        val recommendations: List<Rec>,
        val reviews: List<Review>,
        val cast: List<CastMember> = emptyList(),
    )

    private data class Resp(val status: Int, val body: String)

    private fun get(url: String, ua: String, headers: Map<String, String> = JSON_HEADERS): Resp = try {
        val b = Request.Builder().url(url).header("User-Agent", ua)
        headers.forEach { (k, v) -> b.header(k, v) }
        client.newCall(b.build()).execute().use { r ->
            Resp(r.code, r.body?.string().orEmpty())
        }
    } catch (e: Exception) {
        com.misatv.compose.RuntimeLog.warn("DoubanApi", "GET failed url=$url err=${e.javaClass.simpleName}: ${e.message}")
        Resp(-1, "")
    }

    private fun noteStatus(code: Int) {
        if (code == 403 || code == 429) {
            blockStreak++
            if (blockStreak >= 3) blockedUntil = System.currentTimeMillis() + 10 * 60 * 1000L
        } else if (code == 200) {
            blockStreak = 0
        }
    }

    private fun breakerOpen() = System.currentTimeMillis() < blockedUntil

    /**
     * 剥离订阅片名常见的画质/版本后缀，便于匹配豆瓣正式标题。
     * 例：逆天邪神3D → 逆天邪神、某某 第2季 → 某某。只剥离结尾，避免误伤片名本身的 3D/4K。
     */
    private fun cleanTitle(name: String): String {
        var s = name.trim()
        val suffix = Regex(
            "(?i)(?:[\\s\\-—_·:：]*" +
                "(?:3d|4k|8k|720p|1080p|2160p|hdr10?|dv|杜比视界|国语|粤语|中字|双语|" +
                "第[一二三四五六七八九十百零\\d]+[季部篇集]|年番[一二三四五六七八九十零\\d]*))+$",
        )
        repeat(4) {
            val n = s.replace(suffix, "").trim()
            if (n == s || n.length < 2) return@repeat
            s = n
        }
        return s
    }

    /** 按片名找豆瓣条目：rexxar search 优先（uri 能准确区分 movie/tv），subject_suggest 兜底。 */
    private fun findSubject(name: String, year: String): Subject? {
        val key = "$name|$year"
        subjectCache[key]?.let { cached ->
            // v154：成功用 6h TTL；查不到（second==null）用 5min 短 TTL，避免重复请求又不会永久无图。
            val ttl = if (cached.second == null) MISS_TTL else TTL
            if (System.currentTimeMillis() - cached.first < ttl) return cached.second
        }
        if (breakerOpen()) return null

        // 订阅片名常带 3D/4K/第X季 等后缀，豆瓣正式标题没有：原名查不到时用清洗名再查一遍。
        val clean = cleanTitle(name)
        val queries = listOf(name, clean).distinct()
        var lastRx = -1
        var lastSug = -1
        for (q in queries) {
            // 1) rexxar search（主链路：uri 里 /tv/ 或 /movie/ 是准确类型）
            val rx = get(
                "$BASE/search/subjects?q=${java.net.URLEncoder.encode(q, "UTF-8")}&for_mobile=1",
                MOBILE_UA,
                mapOf("Accept" to "application/json", "Referer" to "https://m.douban.com/search/"),
            )
            noteStatus(rx.status)
            lastRx = rx.status
            if (rx.status == 200) {
                val root = runCatching { JSONObject(rx.body) }.getOrNull()
                val items = root?.optJSONObject("subjects")?.optJSONArray("items")
                val rows = JSONArray()
                if (items != null) {
                    for (i in 0 until items.length()) {
                        val target = items.optJSONObject(i)?.optJSONObject("target") ?: continue
                        val uri = target.optString("uri", "")
                        val id = target.optString("id", "")
                        if (id.isBlank()) continue
                        val type = when {
                            uri.contains("/tv/") -> "tv"
                            uri.contains("/movie/") -> "movie"
                            else -> continue // 排除 book / subject_collection 等
                        }
                        rows.put(
                            JSONObject()
                                .put("id", id)
                                .put("type", type)
                                .put("title", target.optString("title", ""))
                                .put("year", target.optString("year", ""))
                                .put("cover_url", target.optString("cover_url", "")),
                        )
                    }
                }
                val subject = pickSubject(rows, q, year)
                if (subject != null) {
                    com.misatv.compose.RuntimeLog.log("DoubanApi", "findSubject rexxar: ${subject.id}/${subject.mediaType} ${subject.title} ${subject.year} (q=$q)")
                    subjectCache[key] = System.currentTimeMillis() to subject
                    return subject
                }
            }

            // 2) subject_suggest 兜底（未登录常被限流；类型也不可靠，剧集常被标成 movie）
            val sug = get(
                "https://movie.douban.com/j/subject_suggest?q=${java.net.URLEncoder.encode(q, "UTF-8")}",
                PC_UA,
                mapOf("Accept" to "application/json", "Referer" to "https://movie.douban.com/"),
            )
            noteStatus(sug.status)
            lastSug = sug.status
            if (sug.status == 200) {
                val rows = runCatching { JSONArray(sug.body) }.getOrNull()
                val subject = pickSubject(rows, q, year)
                if (subject != null) {
                    com.misatv.compose.RuntimeLog.log("DoubanApi", "findSubject suggest: ${subject.id}/${subject.mediaType} ${subject.title} ${subject.year} (q=$q)")
                    subjectCache[key] = System.currentTimeMillis() to subject
                    return subject
                }
            }
        }
        // v157：上游 htmlSearchSubject 兜底——rexxar + suggest 都 miss 时，从
        // search.douban.com/movie/subject_search 的 window.__DATA__ 里补条目。该页未登录可用，
        // 比被限流的 suggest 稳定；清洗名更接近豆瓣正式标题（资源站常带 3D/第X季 后缀）。
        val htmlSub = htmlSearchSubject(clean, year)
        if (htmlSub != null) {
            com.misatv.compose.RuntimeLog.log(
                "DoubanApi", "findSubject html: ${htmlSub.id}/${htmlSub.mediaType} ${htmlSub.title} ${htmlSub.year} (q=$clean)",
            )
            subjectCache[key] = System.currentTimeMillis() to htmlSub
            return htmlSub
        }
        com.misatv.compose.RuntimeLog.warn(
            "DoubanApi", "findSubject miss: name=$name clean=$clean year=$year rexxar=$lastRx suggest=$lastSug html=miss",
        )
        // v154：缓存 miss（短 TTL），避免重组/再进首页对同一片名重复发两次网络请求。
        subjectCache[key] = System.currentTimeMillis() to null
        return null
    }

    /**
     * v132：按片名补封面（对齐上游 discover/cover_images.dart 的 doubanCoverUrl + CoverResolver）。
     * 源里缺图/坏图的卡片，用 rexxar search 的 cover_url 兜底；竖版海报参数 + 本机图片中继补 Referer。
     * 失败返回空串（不向 UI 抛错），与 findSubject 共用内存缓存/熔断，避免把豆瓣打成 403。
     */
    fun coverFor(name: String, year: String): String {
        val subject = findSubject(name, year) ?: return ""
        val raw = subject.coverUrl.trim()
        if (raw.isEmpty()) return ""
        // 横版图床参数换竖版海报（对齐上游 _posterCoverUrl），再走本机 /img 中继补 Referer。
        val poster = raw.replaceFirst(
            Regex("imageView2/0/q/\\d+/w/\\d+/h/\\d+/format/jpg"),
            "imageView2/0/q/80/w/420/h/600/format/jpg",
        )
        return ImageRelay.wrap(poster)
    }

    /** 从候选里挑当前片：先精确标题+同年，再精确标题，最后长度接近的包含项。 */
    private fun pickSubject(rows: JSONArray?, name: String, year: String): Subject? {
        if (rows == null) return null
        val want = normalize(name)
        if (want.isEmpty()) return null
        val wantYear = if (year.trim().length == 4) year.trim() else ""
        val usable = mutableListOf<JSONObject>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val type = row.optString("type", "")
            val id = row.optString("id", "")
            if (type != "movie" && type != "tv") continue
            if (!id.matches(Regex("^\\d{5,}$"))) continue
            usable.add(row)
        }
        fun asSubject(row: JSONObject) = Subject(
            id = row.optString("id"),
            mediaType = if (doubanRowIsTv(row)) "tv" else row.optString("type"),
            title = row.optString("title").trim(),
            year = row.optString("year").trim(),
        ).let { it.copy(coverUrl = row.optString("cover_url", "").trim()) }
        fun titleKeys(row: JSONObject): List<String> {
            val raw = row.optString("title")
            // v157：多给一个剥季号的匹配键（对齐上游 doubanMatchTitle），
            // 兼容「庆余年」→「庆余年 第一季」这类资源站/豆瓣写法差异。
            return listOf(normalize(raw), normalize(doubanLeadCjk(raw)), normalize(doubanMatchTitle(raw)))
                .filter { it.isNotEmpty() }.distinct()
        }
        fun sameTitle(row: JSONObject) = titleKeys(row).contains(want)

        if (wantYear.isNotEmpty()) {
            for (row in usable) {
                if (row.optString("year").trim() == wantYear && sameTitle(row)) return asSubject(row)
            }
        }
        val same = usable.filter { sameTitle(it) }
        if (same.isNotEmpty()) {
            if (wantYear.isNotEmpty()) {
                val wy = wantYear.toIntOrNull()
                if (wy != null) {
                    val close = same.filter {
                        val y = it.optString("year").trim().toIntOrNull() ?: return@filter false
                        kotlin.math.abs(y - wy) <= 1
                    }
                    if (close.isNotEmpty()) return asSubject(close.minByOrNull {
                        kotlin.math.abs((it.optString("year").toIntOrNull() ?: 0) - wy)
                    }!!)
                    return null // 同名多季年份差太大，宁可不配错
                }
            }
            return asSubject(same.first())
        }
        // 最后一级：标题互相包含且长度接近（避免"庆余年"→"庆余年第二季"）
        val loose = usable.filter { row ->
            titleKeys(row).any { k -> (k.contains(want) || want.contains(k)) && kotlin.math.min(k.length, want.length).toFloat() / kotlin.math.max(k.length, want.length) >= 0.75f }
        }
        return loose.firstOrNull()?.let { asSubject(it) }
    }

    /** 相关推荐 + 影评（无命中 / 风控中返回 null）。IO 线程调用。 */
    fun loadDetailExtra(name: String, year: String): DetailExtra? {
        val key = "$name|$year"
        extraCache[key]?.let { if (System.currentTimeMillis() - it.first < TTL) return it.second }
        if (breakerOpen()) return null
        val subject = findSubject(name, year) ?: return null
        val mediaTypes = listOf(subject.mediaType, if (subject.mediaType == "movie") "tv" else "movie")

        for (mediaType in mediaTypes) {
            val recResp = get("$BASE/$mediaType/${subject.id}/recommendations?start=0&count=12&for_mobile=1", PC_UA)
            noteStatus(recResp.status)
            if (recResp.status == 400 || recResp.status == 404) continue
            val rvResp = get("$BASE/$mediaType/${subject.id}/reviews?start=0&count=6&order=hot&for_mobile=1", PC_UA)
            noteStatus(rvResp.status)
            val recs = if (recResp.status == 200) parseRecs(recResp.body) else emptyList()
            val reviews = if (rvResp.status == 200) parseReviews(rvResp.body) else emptyList()
            // v111：对齐上游——演职员头像走 {mediaType}/{id}/celebrities，失败回退 credits。
            // 与推荐/影评共用同一 subject，不重复 findSubject；头像经 ImageRelay 包装避免豆瓣图床 418。
            val cast = loadCredits(mediaType, subject.id)
            com.misatv.compose.RuntimeLog.log(
                "DoubanApi", "loadDetailExtra $name: $mediaType rec=${recResp.status}/${recResp.body.length}->${recs.size} " +
                    "review=${rvResp.status}/${rvResp.body.length}->${reviews.size} cast=${cast.size}",
            )
            // 空结果不能提前 return：类型可能标错（movie↔tv），必须继续试另一个类型。
            // cast 仅作附加数据，不改变有效判断，避免媒体类型标错时提前返回丢掉推荐。
            if (recs.isEmpty() && reviews.isEmpty()) continue
            val data = DetailExtra(recs, reviews, cast)
            extraCache[key] = System.currentTimeMillis() to data
            return data
        }
        com.misatv.compose.RuntimeLog.warn("DoubanApi", "loadDetailExtra empty: name=$name id=${subject.id} tried=$mediaTypes")
        return null
    }

    /**
     * 演职员头像（对齐上游 _loadCredits）：详情接口只给演员名字，头像/饰演角色在
     * {mediaType}/{id}/celebrities，个别类型无此接口时回退 credits。同步 OkHttp，IO 线程调用。
     */
    private fun loadCredits(mediaType: String, id: String): List<CastMember> {
        var resp = get("$BASE/$mediaType/$id/celebrities?for_mobile=1", PC_UA)
        noteStatus(resp.status)
        if (resp.status == 200) return parseCredits(resp.body)
        if (resp.status != 400 && resp.status != 404) return emptyList()
        resp = get("$BASE/$mediaType/$id/credits?for_mobile=1", PC_UA)
        noteStatus(resp.status)
        if (resp.status != 200) return emptyList()
        return parseCredits(resp.body)
    }

    /** celebrities.actors / credits.items → 演员表；头像经 ImageRelay 包装避免豆瓣图床 418。 */
    private fun parseCredits(body: String): List<CastMember> {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val rows = root.optJSONArray("actors") ?: root.optJSONArray("items") ?: return emptyList()
        val out = mutableListOf<CastMember>()
        val seen = HashSet<String>()
        for (i in 0 until rows.length()) {
            val raw = rows.optJSONObject(i) ?: continue
            val name = raw.optString("name", "").trim()
            if (name.isEmpty() || !seen.add(name)) continue
            val avatarObj = raw.optJSONObject("avatar")
            val avatarRaw = avatarObj?.let { it.optString("large", "").ifBlank { it.optString("normal", "") } }
                ?.takeIf { it.isNotBlank() }
                ?: raw.optString("avatar", "").trim()
            val avatar = if (avatarRaw.isNotBlank()) ImageRelay.wrap(avatarRaw) else ""
            var role = raw.optString("simple_character", "").ifBlank { raw.optString("character", "").trim() }.trim()
            if (role.isNotEmpty() && !role.startsWith("饰")) {
                Regex("饰\\s*([^)）]+)").find(role)?.let { role = "饰 ${it.groupValues[1].trim()}" }
            }
            val roles = raw.optJSONArray("roles")
            val category = raw.optString("category", "").ifBlank {
                if ((0 until (roles?.length() ?: 0)).any { roles?.optString(it) == "演员" }) "演员" else ""
            }.trim()
            out.add(CastMember(name, avatar, role, category))
        }
        return out
    }

    suspend fun loadRecommendations(name: String, year: String): List<Rec> = withContext(Dispatchers.IO) {
        loadDetailExtra(name, year)?.recommendations.orEmpty()
    }

    private fun parseRecs(body: String): List<Rec> {
        val rows = runCatching { JSONArray(body) }.getOrElse {
            val obj = runCatching { JSONObject(body) }.getOrNull()
            obj?.optJSONArray("recommendations") ?: return emptyList()
        }
        val out = mutableListOf<Rec>()
        val seen = HashSet<String>()
        for (i in 0 until rows.length()) {
            val raw = rows.optJSONObject(i) ?: continue
            val id = raw.optString("id", "").trim()
            val title = raw.optString("title", "").trim()
            if (!id.matches(Regex("^\\d{5,}$")) || title.isEmpty() || !seen.add(id)) continue
            val pic = raw.optJSONObject("pic")
            val posterRaw = pic?.let { it.optString("large", "").ifBlank { it.optString("normal", "") } }.orEmpty().trim()
            // 豆瓣图床无 Referer 返回 418：改写到本机 /img 中继（与首页封面同口径）。
            val poster = ImageRelay.wrap(posterRaw)
            val ratingObj = raw.optJSONObject("rating")
            val rating = ratingObj?.opt("value")?.let { asDouble(it) }
            val subtitle = raw.optString("card_subtitle", "")
            out.add(Rec(id, title, poster, yearOf(subtitle), rating, oneLine(subtitle, 80)))
        }
        return out
    }

    private fun parseReviews(body: String): List<Review> {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val rows = root.optJSONArray("reviews") ?: return emptyList()
        val out = mutableListOf<Review>()
        val seen = HashSet<String>()
        for (i in 0 until rows.length()) {
            val raw = rows.optJSONObject(i) ?: continue
            val id = raw.optString("id", "")
            val title = raw.optString("title", "").trim()
            if (id.isEmpty() || title.isEmpty() || !seen.add(id)) continue
            val ratingObj = raw.optJSONObject("rating")
            val rating = ratingObj?.opt("value")?.let { asDouble(it) }
            val author = (raw.optJSONObject("user")?.optString("name", "") ?: "").trim()
            out.add(Review(id, title, oneLine(raw.optString("abstract", ""), 220), rating, author))
        }
        return out
    }

    private fun normalize(v: String): String =
        v.lowercase().replace(Regex("[\\s\\u3000·:：,，。.!！?？\\-—_()（）\\[\\]【】'\"]"), "").trim()

    /** 标题里「中文名 外文原名」取开头中文段作匹配键。 */
    private fun doubanLeadCjk(raw: String): String {
        val m = Regex("^[\\u4e00-\\u9fff]{2,}").find(raw) ?: return ""
        return m.value
    }

    private fun yearOf(subtitle: String): String =
        Regex("(19|20)\\d{2}").find(subtitle)?.value.orEmpty()

    private fun oneLine(text: String, max: Int): String {
        val s = text.replace(Regex("\\s+"), " ").trim()
        return if (s.length > max) s.substring(0, max) + "…" else s
    }

    private fun asDouble(v: Any?): Double? = when (v) {
        is Number -> v.toDouble()
        is String -> v.toDoubleOrNull()
        else -> null
    }

    // ── v157：HTML 搜索兜底（对齐上游 discover_service.dart）──────────────────

    /**
     * search.douban.com/movie/subject_search 的 HTML 搜索兜底：解析页面里的
     * `window.__DATA__ = {…}`，取 items[] 的 id/类型/年份/封面，转成 Subject。
     * 403/429 是固定风控，只短路自己 10 分钟、不参与全局熔断；失败返回 null。
     */
    private fun htmlSearchSubject(name: String, year: String): Subject? {
        val n = name.trim()
        if (n.isEmpty() || breakerOpen()) return null
        if (System.currentTimeMillis() < htmlBlockedUntil) return null
        val hkey = "$n|$year|html"
        htmlSubjectCache[hkey]?.let { (at, cached) ->
            if (System.currentTimeMillis() - at < TTL) return cached
        }
        val resp = get(
            "https://search.douban.com/movie/subject_search?search_text=" +
                java.net.URLEncoder.encode(n, "UTF-8") + "&cat=1002",
            PC_UA,
            mapOf(
                "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                "Referer" to "https://search.douban.com/movie/",
            ),
        )
        if (resp.status == 403 || resp.status == 429) {
            htmlBlockedUntil = System.currentTimeMillis() + 10 * 60 * 1000L
            htmlSubjectCache[hkey] = System.currentTimeMillis() to null
            return null
        }
        if (resp.status != 200) return null
        val rows = parseDoubanSearchHtml(resp.body)
        val subject = pickSubject(rows, n, year)
        htmlSubjectCache[hkey] = System.currentTimeMillis() to subject
        return subject
    }

    /** 解析 `window.__DATA__` 里的 JSON（跳过字符串内花括号），取 items 转成与 pickSubject 同口径的 JSONArray。 */
    private fun parseDoubanSearchHtml(html: String): JSONArray {
        val out = JSONArray()
        val marker = html.indexOf("window.__DATA__")
        if (marker < 0) return out
        val start = html.indexOf('{', marker)
        if (start < 0) return out
        val end = jsonObjectEnd(html, start)
        if (end < 0) return out
        val decoded = runCatching { JSONObject(html.substring(start, end)) }.getOrNull() ?: return out
        val items = decoded.optJSONArray("items") ?: return out
        for (i in 0 until items.length()) {
            val raw = items.optJSONObject(i) ?: continue
            val url = raw.optString("url")
            var id = raw.optString("id").trim()
            if (!id.matches(Regex("^\\d{5,}$"))) {
                id = Regex("/subject/(\\d+)").find(url)?.groupValues?.get(1).orEmpty()
            }
            if (!id.matches(Regex("^\\d{5,}$"))) continue
            val rawTitle = raw.optString("title")
            val title = cleanDoubanSearchTitle(rawTitle)
            if (title.isEmpty()) continue
            val more = raw.optString("more_url")
            var isTv = more.contains("is_tv:'1'") || more.contains("is_tv: \"1\"")
            if (!isTv) {
                val labels = raw.optJSONArray("labels")
                if (labels != null) {
                    for (j in 0 until labels.length()) {
                        val label = labels.optJSONObject(j) ?: continue
                        val text = label.optString("text")
                        if (text.contains("剧集") || text.contains("综艺")) { isTv = true; break }
                    }
                }
            }
            val yearMatch = Regex("((?:19|20)\\d{2})\\s*\\)\\s*$").find(rawTitle)?.groupValues?.get(1).orEmpty()
            out.put(
                JSONObject()
                    .put("id", id)
                    .put("type", if (isTv) "tv" else "movie")
                    .put("title", title)
                    .put("year", yearMatch)
                    .put("cover_url", largeDoubanPoster(raw.optString("cover_url"))),
            )
        }
        return out
    }

    /** 从 `{` 起找配对的右花括号（跳过字符串与转义），失败返回 -1。 */
    private fun jsonObjectEnd(text: String, start: Int): Int {
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until text.length) {
            val c = text[i]
            if (inString) {
                if (escaped) { escaped = false; continue }
                if (c == '\\') { escaped = true; continue }
                if (c == '"') inString = false
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> { depth--; if (depth == 0) return i + 1 }
            }
        }
        return -1
    }

    /** HTML 搜索标题带方向标记与年份后缀：`漫长的季节‎ (2023)` → `漫长的季节`。 */
    private fun cleanDoubanSearchTitle(raw: String): String {
        var text = raw.replace(Regex("[\\u200e\\u200f\\u200b]"), "").trim()
        text = text.replace(Regex("\\s*\\(\\s*(?:19|20)\\d{2}\\s*\\)\\s*$"), "")
        return text.trim()
    }

    /** 豆瓣海报缩略图换大图：`/view/photo/s_ratio_poster/public/p1.jpg` → `/view/photo/l/public/p1.jpg`。 */
    private fun largeDoubanPoster(raw: String): String {
        val url = raw.trim()
        if (url.isEmpty()) return url
        val m = Regex("/view/photo/[^/]+/public/(p\\d+\\.jpg)").find(url) ?: return url
        return "https://img3.doubanio.com/view/photo/l/public/${m.groupValues[1]}"
    }

    /**
     * 匹配用片名：去方向标记/年份，再剥「第一季 / season 2 / S2」后缀。
     * 资源站常写「庆余年」，豆瓣写「庆余年 第一季」，不剥季号会直接匹配失败。
     */
    private fun doubanMatchTitle(raw: String): String {
        var text = cleanDoubanSearchTitle(raw)
        text = text.replace(Regex("\\s*第\\s*[0-9一二三四五六七八九十两]+\\s*[季部]\\s*$"), "")
        text = text.replace(Regex("(?i)\\s*(?:season|series)\\s*\\d{1,2}\\s*$"), "")
        text = text.replace(Regex("(?i)\\s*S\\d{1,2}\\s*$"), "")
        return text.trim()
    }

    /** 条目真实类型：suggest 恒把剧集写成 movie，真类型藏在 episode/uri 里。 */
    private fun doubanRowIsTv(row: JSONObject): Boolean {
        if (row.optString("type") == "tv") return true
        val episode = row.optString("episode").trim()
        if (episode.isNotEmpty() && episode != "0") return true
        val uri = row.optString("uri", row.optString("url", ""))
        return uri.contains("/tv/")
    }

    // ===== v166：对齐上游 discover_models.dart 的源演员字段清洗（detail_page 兜底在用） =====

    /** 保守过滤：明显是职务 / 角色说明 / 纯数字 / 超长文本的片段不当作演员名。 */
    fun looksLikeCastName(raw: String): Boolean {
        val name = raw.trim()
        if (name.isEmpty() || name.length > 20) return false
        if (Regex("^\\d+$").matches(name)) return false
        if (Regex("导演|编剧|监制|出品|制片|主演|演员|饰|配音|原著|改编|摄影|美术|剪辑|特效|统筹|策划|嘉宾|主持|友情|特别|联合|执行|总导演")
                .containsMatchIn(name)) return false
        return true
    }

    /**
     * 从源演员字段的单个片段里提取人名。
     * `孟子义(饰暮晚摇)` → `孟子义`；`导演 张三` / `饰 王响` → null。
     */
    fun castNameFromToken(raw: String): String? {
        var name = raw.trim()
        if (name.isEmpty()) return null
        val roleIndex = name.indexOf('饰')
        if (roleIndex >= 0) {
            if (roleIndex == 0) return null
            name = name.substring(0, roleIndex).replace(Regex("[（(：:\\s]+$"), "").trim()
        }
        name = name.replaceFirst(Regex("^主演\\s*[:：]?\\s*"), "").trim()
        if (name.isEmpty() || !looksLikeCastName(name)) return null
        return name
    }
}
