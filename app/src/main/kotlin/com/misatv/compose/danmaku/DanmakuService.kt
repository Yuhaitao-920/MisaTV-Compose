package com.misatv.compose.danmaku

import com.misatv.compose.RuntimeLog
import com.misatv.compose.data.AppJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** 外部弹幕服务（对齐上游 DanmakuService）：搜索番剧→展开剧集→拉 B 站 XML/JSON。 */
class DanmakuService(private val settingsProvider: () -> DanmakuSettings) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private class Fail(val count: Int, val untilMs: Long)
    private val health = HashMap<String, Fail>()
    private val cache = LinkedHashMap<String, List<DanmakuItem>>()

    private val settings: DanmakuSettings get() = settingsProvider()

    private fun baseOf(url: String) = DanmakuUtil.normalizeEndpointBase(url)

    private fun isCooling(base: String): Boolean {
        val f = health[base] ?: return false
        if (System.currentTimeMillis() >= f.untilMs) { health.remove(base); return false }
        return true
    }

    private fun markFail(base: String) {
        if (base.isEmpty()) return
        val n = (health[base]?.count ?: 0) + 1
        val coolMs = if (n <= 1) 2L * 60_000 else 10L * 60_000
        health[base] = Fail(n, System.currentTimeMillis() + coolMs)
    }

    private fun markOk(base: String) { health.remove(base) }

    private fun asNum(v: kotlinx.serialization.json.JsonElement?): Long? = when (v) {
        is kotlinx.serialization.json.JsonPrimitive -> v.content.trim().toLongOrNull()
            ?: v.content.trim().toDoubleOrNull()?.toLong()
        else -> null
    }

    /** 搜索候选番剧（两级：keyword 搜 anime → 展开前 4 部剧集）。 */
    suspend fun search(keyword: String, ep: String? = null): List<DanmakuCandidate> = withContext(Dispatchers.IO) {
        val base = keyword.trim()
        if (base.isEmpty()) return@withContext emptyList()
        val live = settings.endpoints.filter { it.enabled && it.url.isNotBlank() && !isCooling(baseOf(it.url)) }
        if (live.isEmpty()) return@withContext emptyList()
        for (q in DanmakuUtil.queryCandidates(base)) {
            val animes = searchAnimes(q, live)
            if (animes.isEmpty()) continue
            val picked = DanmakuUtil.pickAnimesForExpand(animes, 4)
            val lists = picked.map { a -> async(Dispatchers.IO) { expand(a) } }.awaitAll()
            val expanded = lists.flatten()
            if (expanded.isEmpty()) continue
            val ranked = if (!ep.isNullOrBlank()) {
                val target = ep.replace(Regex("^0+"), "")
                expanded.sortedBy { if (DanmakuUtil.candidateMatchesEp(it, target)) 0 else 1 }
            } else expanded
            return@withContext DanmakuUtil.sortCandidatesByEp(ranked)
        }
        emptyList()
    }

    private fun searchAnimes(keyword: String, endpoints: List<DanmakuEndpoint>): List<DanmakuAnime> {
        val lists = endpoints.map { e ->
            runCatching {
                val url = DanmakuUtil.joinApi(baseOf(e.url), "/api/v2/search/anime?keyword=${URLEncoder.encode(keyword, "UTF-8")}")
                val items = parseAnimeList(getText(url), baseOf(e.url), e.name)
                markOk(baseOf(e.url)); items
            }.getOrElse { markFail(baseOf(e.url)); emptyList() }
        }
        val merged = lists.flatten()
        val ranked = DanmakuUtil.rankAnimes(merged, keyword, null)
        val perSource = HashMap<String, Int>()
        val limited = mutableListOf<DanmakuAnime>()
        for (a in ranked) {
            val n = perSource[a.source] ?: 0
            if (n >= 15) continue
            perSource[a.source] = n + 1
            limited.add(a)
        }
        return limited.take(60)
    }

    private fun parseAnimeList(text: String, source: String, sourceName: String): List<DanmakuAnime> {
        val root = runCatching { AppJson.parseToJsonElement(text) }.getOrNull() ?: return emptyList()
        val arr: JsonArray = when {
            root is JsonArray -> root
            root is JsonObject && root["animes"] is JsonArray -> root["animes"]!!.jsonArray
            else -> return emptyList()
        }
        return arr.mapNotNull { el ->
            if (el !is JsonObject) return@mapNotNull null
            val animeId = asNum(el["animeId"])?.toInt() ?: return@mapNotNull null
            val title = (el["animeTitle"]?.jsonPrimitive?.content ?: el["title"]?.jsonPrimitive?.content ?: "").trim()
            if (title.isEmpty()) return@mapNotNull null
            val bangumiId = asNum(el["bangumiId"])?.toInt() ?: animeId
            val count = asNum(el["episodeCount"])?.toInt() ?: 0
            DanmakuAnime(animeId, title, bangumiId, "", count, source, sourceName)
        }
    }

    private fun expand(anime: DanmakuAnime): List<DanmakuCandidate> = runCatching {
        val url = DanmakuUtil.joinApi(anime.source, "/api/v2/bangumi/${anime.bangumiId}")
        val text = client.newCall(Request.Builder().url(url).header("User-Agent", UA).build()).execute().use { r ->
            if (!r.isSuccessful) error("HTTP ${r.code}")
            r.body?.string().orEmpty()
        }
        val candidates = parseEpisodes(text, anime.source, anime.sourceName, anime.title)
        health.remove(anime.source)
        candidates
    }.getOrElse {
        markFail(anime.source)
        RuntimeLog.warn("Danmaku", "展开剧集失败 ${anime.title}: ${it.message.orEmpty()}")
        emptyList()
    }

    private fun parseEpisodes(text: String, source: String, sourceName: String, animeTitle: String): List<DanmakuCandidate> {
        val root = runCatching { AppJson.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return emptyList()
        val bangumi = root["bangumi"] as? JsonObject ?: return emptyList()
        val eps = bangumi["episodes"] as? JsonArray ?: return emptyList()
        val title = animeTitle.ifBlank { bangumi["animeTitle"]?.jsonPrimitive?.content?.trim().orEmpty() }
        return eps.mapNotNull { el ->
            if (el !is JsonObject) return@mapNotNull null
            val id = asNum(el["episodeId"])?.toInt() ?: return@mapNotNull null
            val epNum = el["episodeNumber"]?.jsonPrimitive?.content?.trim().orEmpty()
                .let { if (it.matches(Regex("\\d{1,4}"))) it else "" }
            DanmakuCandidate(
                episodeId = id,
                title = title,
                episodeTitle = el["episodeTitle"]?.jsonPrimitive?.content?.trim().orEmpty(),
                episodeNumber = epNum,
                source = source,
                sourceName = sourceName,
            )
        }
    }

    /** 按剧集候选拉弹幕；失败/空返回空列表。 */
    suspend fun fetch(candidate: DanmakuCandidate): List<DanmakuItem> = withContext(Dispatchers.IO) {
        if (candidate.episodeId <= 0 || candidate.source.isBlank()) return@withContext emptyList()
        val key = "${baseOf(candidate.source)}|${candidate.episodeId}"
        cache[key]?.let { return@withContext it }
        runCatching {
            val url = DanmakuUtil.joinApi(candidate.source, "/api/v2/comment/${candidate.episodeId}?format=xml")
            val text = getText(url)
            if (text.isBlank()) return@runCatching emptyList()
            val items = DanmakuParser.parseResponse(text)
            if (items.isNotEmpty()) {
                if (cache.size >= 200) cache.remove(cache.keys.first())
                cache[key] = items
                health.remove(baseOf(candidate.source))
            }
            items
        }.getOrElse {
            markFail(baseOf(candidate.source))
            RuntimeLog.warn("Danmaku", "拉取弹幕失败 ${candidate.title}: ${it.message.orEmpty()}")
            emptyList()
        }
    }

    private fun getText(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", UA).header("Accept", "*/*").build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) error("HTTP ${r.code}")
            val t = r.body?.string()?.trim().orEmpty()
            return t
        }
    }

    fun close() { client.dispatcher.executorService.shutdown() }

    companion object {
        const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Win-Box/0.98"
    }
}
