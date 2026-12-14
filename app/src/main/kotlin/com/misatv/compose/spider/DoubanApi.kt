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
        com.misatv.compose.RuntimeLog.warn(
            "DoubanApi", "findSubject miss: name=$name clean=$clean year=$year rexxar=$lastRx suggest=$lastSug",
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
            mediaType = row.optString("type"),
            title = row.optString("title").trim(),
            year = row.optString("year").trim(),
        ).let { it.copy(coverUrl = row.optString("cover_url", "").trim()) }
        fun titleKeys(row: JSONObject): List<String> {
            val raw = row.optString("title")
            return listOf(normalize(raw), normalize(doubanLeadCjk(raw))).filter { it.isNotEmpty() }.distinct()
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
}
