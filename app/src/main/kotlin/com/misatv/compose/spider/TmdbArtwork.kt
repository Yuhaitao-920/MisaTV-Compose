package com.misatv.compose.spider

import com.misatv.compose.RuntimeLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * TMDB 高清封面/剧照刮削（对齐上游 services/artwork/artwork_service.dart 的可移植核心）。
 *
 * 上游 3141 行里大量是桌面端专用：DNS 污染诊断、系统代理运行时、IMDb/豆瓣多源仲裁、
 * 复杂续作标题打分。Android 端真正可用且可移植的核心是：
 *   · 凭据归一：v3 API Key（query `api_key`）/ v4 Read Access Token（Bearer header）；
 *   · `search/multi` 按片名（+年份）取 movie/tv，标题匹配打分取最佳；
 *   · 取 poster_path / backdrop_path 拼图床地址，官方→公共镜像→备用域名回退；
 *   · 内存缓存 + 同片名并发去重 + 并发闸门（避免成屏卡片把 TMDB 打成 429）。
 *
 * 未配置凭据时所有方法静默返回空，零配置用户行为完全不变。
 */
object TmdbArtwork {
    private const val TAG = "TmdbArtwork"
    private const val API = "https://api.themoviedb.org/3"

    /** TMDB 图床前缀，按顺序回退（对齐上游 kTmdbImagePrefixes）。 */
    private val IMAGE_PREFIXES = listOf(
        "https://image.tmdb.org/t/p/",
        "https://tmdb-image.nocorp.space/t/p/",
        "https://tmdb.org/t/p/",
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    /** 内存缓存：key=片名|年份 → poster 直链（空串也缓存，避免查不到时反复请求）。 */
    private val cache = LinkedHashMap<String, String>()
    /** 并发去重：同 key 只发一个请求。 */
    private val inflight = HashMap<String, kotlinx.coroutines.CompletableDeferred<String>>()
    /** 最多 3 并发，避免成屏卡片打爆 TMDB。 */
    private val gate = Semaphore(3)

    /** 凭据：v3 Key 或 v4 Read Token 任一可用。 */
    private data class Credential(val queryKey: String, val bearer: String) {
        val configured: Boolean get() = queryKey.isNotEmpty() || bearer.isNotEmpty()

        fun apply(params: MutableMap<String, String>) {
            if (queryKey.isNotEmpty()) params["api_key"] = queryKey
        }

        companion object {
            /**
             * v4 Read Token 是 JWT（`eyJ...` 三段），v3 Key 是 32 位十六进制串。
             * 按形态归一；填了但认不出时按 v3 处理（让服务端给出 401，日志可诊断）。
             */
            fun resolve(apiKey: String, readToken: String): Credential {
                val key = apiKey.trim()
                val token = readToken.trim()
                val bearer = when {
                    token.startsWith("eyJ") && token.count { it == '.' } >= 2 -> token
                    token.startsWith("Bearer ", true) -> token.substring(7).trim()
                    else -> ""
                }
                // v4 token 优先（有 bearer 就不塞 api_key）；否则用 v3 key（原样传给服务端校验）。
                return if (bearer.isNotEmpty()) Credential("", bearer) else Credential(key, "")
            }
        }
    }

    private fun configured(apiKey: String, readToken: String): Boolean =
        Credential.resolve(apiKey, readToken).configured

    /** 供设置页显示当前是否已配置。 */
    fun isConfigured(apiKey: String, readToken: String): Boolean = configured(apiKey, readToken)

    /** 拼一张 TMDB 图片地址（path 可能已带 http，或 `/xxx.jpg`）。 */
    fun imageUrl(path: String, size: String = "w780"): String {
        val clean = path.trim()
        if (clean.isEmpty()) return ""
        if (clean.startsWith("http", true)) return clean
        val normalized = if (clean.startsWith("/")) clean else "/$clean"
        return "${IMAGE_PREFIXES.first()}$size$normalized"
    }

    /** 给定 TMDB 图地址，返回全部图床（供 coil 失败时逐个回退）。 */
    fun imageMirrors(raw: String): List<String> {
        val marker = "/t/p/"
        val idx = raw.indexOf(marker)
        if (idx < 0) return listOf(raw)
        val rest = raw.substring(idx + marker.length)
        if (rest.isEmpty()) return listOf(raw)
        return IMAGE_PREFIXES.map { "$it$rest" }.distinct()
    }

    /** 归一化标题用于匹配：小写、去标点/空白、中文数字不展开（够用）。 */
    private fun titleKey(s: String): String =
        s.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "").trim()

    /** 标题匹配打分：完全相等 120，包含 100，otherwise 词面重合率。 */
    private fun score(query: String, title: String, original: String, year: String, itemYear: String): Double {
        val q = titleKey(query)
        if (q.isEmpty()) return 0.0
        val candidates = listOf(titleKey(title), titleKey(original))
        var best = 0.0
        for (c in candidates) {
            if (c.isEmpty()) continue
            best = maxOf(
                best,
                when {
                    c == q -> 120.0
                    c.contains(q) || q.contains(c) -> 100.0
                    else -> {
                        val setA = q.toSet(); val setB = c.toSet()
                        val inter = setA.count { it in setB }
                        if (inter == 0) 0.0 else 60.0 * inter / maxOf(setA.size, setB.size)
                    }
                },
            )
        }
        if (year.isNotBlank() && itemYear.isNotBlank() && year.take(4) != itemYear.take(4)) best -= 40.0
        return best
    }

    /**
     * 按片名（+年份）查一张海报直链；未配置凭据 / 查不到返回 ""。
     * 结果（含空串）进内存缓存，同片名并发去重。
     */
    suspend fun poster(
        name: String,
        year: String = "",
        apiKey: String,
        readToken: String,
        preferTv: Boolean = false,
    ): String = withContext(Dispatchers.IO) {
        val cred = Credential.resolve(apiKey, readToken)
        if (!cred.configured || name.isBlank()) return@withContext ""
        val key = "$name|$year|$preferTv"
        cache[key]?.let { return@withContext it }
        inflight[key]?.let { return@withContext it.await() }

        val deferred = kotlinx.coroutines.CompletableDeferred<String>()
        inflight[key] = deferred
        val result = try {
            gate.withPermit { searchPoster(name, year, cred, preferTv) }
        } catch (t: Throwable) {
            RuntimeLog.warn(TAG, "TMDB 查询失败 name=$name ${t.message}")
            ""
        } finally {
            inflight.remove(key)
        }
        if (cache.size >= 600) cache.remove(cache.keys.first())
        cache[key] = result
        deferred.complete(result)
        result
    }

    private fun searchPoster(name: String, year: String, cred: Credential, preferTv: Boolean): String {
        val params = mutableMapOf<String, String>()
        cred.apply(params) // v3 key 入 query；v4 bearer 在下面 request 里设
        val languages = listOf("zh-CN", "en-US")
        var bestScore = 0.0
        var bestPath = ""
        for (lang in languages) {
            val q = params.toMutableMap().apply {
                put("language", lang)
                put("query", name)
                put("include_adult", "false")
                if (year.isNotBlank()) put("year", year.take(4))
            }
            val queryString = q.entries.joinToString("&") { (k, v) ->
                "$k=${URLEncoder.encode(v, "UTF-8")}"
            }
            val builder = Request.Builder()
                .url("$API/search/multi?$queryString")
                .header("Accept", "application/json")
            if (cred.bearer.isNotEmpty()) builder.header("Authorization", "Bearer ${cred.bearer}")
            val body = client.newCall(builder.build()).execute().use { r ->
                if (!r.isSuccessful) return@use null
                r.body?.string()
            } ?: continue
            val results = runCatching { JSONObject(body).optJSONArray("results") }.getOrNull() ?: continue
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val media = item.optString("media_type", "")
                if (media != "movie" && media != "tv") continue
                if (preferTv && media != "tv") continue
                val title = item.optString("title").ifBlank { item.optString("name") }
                val original = item.optString("original_title").ifBlank { item.optString("original_name") }
                val itemYear = item.optString("release_date").ifBlank { item.optString("first_air_date") }
                val sc = score(name, title, original, year, itemYear)
                if (sc > bestScore) {
                    val path = item.optString("poster_path").ifBlank { item.optString("backdrop_path") }
                    if (path.isNotBlank()) { bestScore = sc; bestPath = path }
                }
            }
            if (bestScore >= 120.0) break // 完全命中不再查第二种语言
        }
        return if (bestPath.isBlank()) "" else imageUrl(bestPath)
    }

    /** 清空内存缓存（切换凭据后调用）。 */
    fun clearCache() { cache.clear() }
}
