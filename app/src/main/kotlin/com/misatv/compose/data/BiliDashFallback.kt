package com.misatv.compose.data

import com.misatv.compose.RuntimeLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * B 站「壳只下发 DASH」的回退取流（对齐上游 services/jar_spider/bili_dash_fallback.dart）。
 *
 * wex 的 BiliGuard 源 playerContent 返回 `127.0.0.1:<jvm>/proxy?do=bili&aid=..&cid=..&qn=..&type=mpd`
 * 且 format 为 application/dash+xml；Media3 不认 MPD，一点开就失败。
 * B 站官方 playurl 的 fnval=1 分支返回 durl（单文件 mp4，音轨在内），可直接播放。
 * 只做 fnval=1，不碰需要 wbi 签名的 fnval=16。
 */
object BiliDashFallback {
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    private const val REFERER = "https://www.bilibili.com/"
    /** 依次尝试的画质：先 720P，再 480P / 360P（不靠 Cookie 猜，逐个退更可靠）。 */
    private val QUALITY_LADDER = listOf(64, 32, 16)

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    /** 壳的 DASH 代理地址特征：/proxy + type=mpd（含 URL 编码形式）。 */
    fun looksLikeShellDash(url: String): Boolean {
        val lower = url.trim().lowercase()
        if (lower.isEmpty() || !lower.contains("/proxy")) return false
        return lower.contains("type=mpd") || lower.contains("type%3dmpd")
    }

    /** 从壳的地址里解出 aid/cid（兼容 avid/av 别名）。 */
    private fun parseIds(url: String): Pair<Long, Long>? = runCatching {
        val u = java.net.URL(url)
        val q = u.query.orEmpty().split("&").associate { part ->
            val kv = part.split("=", limit = 2)
            val k = java.net.URLDecoder.decode(kv[0], "UTF-8").lowercase()
            val v = if (kv.size > 1) java.net.URLDecoder.decode(kv[1], "UTF-8") else ""
            k to v
        }
        val aid = (q["aid"] ?: q["avid"] ?: q["av"] ?: "").toLongOrNull()
        val cid = q["cid"]?.toLongOrNull()
        if (aid != null && cid != null && aid > 0 && cid > 0) aid to cid else null
    }.getOrNull()

    /**
     * 取带音轨的单文件 mp4；拿不到返回 null（调用方保留原有失败路径）。
     * cookie 可空：不登录也能拿 360P/480P 的 durl。
     */
    suspend fun resolve(shellUrl: String, cookie: String = "", flag: String = ""): PlayResult? = withContext(Dispatchers.IO) {
        val ids = parseIds(shellUrl)
        if (ids == null) {
            RuntimeLog.warn("Bili", "DASH 回退无法解出 aid/cid: ${redact(shellUrl)}")
            return@withContext null
        }
        for (qn in QUALITY_LADDER) {
            val play = fetch(ids.first, ids.second, qn, cookie, flag)
            if (play != null) return@withContext play
        }
        RuntimeLog.warn("Bili", "DASH 回退未取到 durl aid=${ids.first} cid=${ids.second} tried=${QUALITY_LADDER.joinToString("/")}")
        null
    }

    private fun fetch(aid: Long, cid: Long, qn: Int, cookie: String, flag: String): PlayResult? {
        val url = "https://api.bilibili.com/x/player/playurl?avid=$aid&cid=$cid&qn=$qn&fnval=1&fnver=0&fourk=0&platform=html5"
        val req = Request.Builder().url(url)
            .header("Referer", REFERER)
            .header("User-Agent", UA)
            .apply { if (cookie.isNotBlank()) header("Cookie", cookie.trim()) }
            .get().build()
        try {
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful || body.isBlank()) return null
                val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
                if (root.optInt("code", -1) != 0) return null
                val data = root.optJSONObject("data") ?: return null
                val durl = data.optJSONArray("durl") ?: return null
                if (durl.length() == 0) return null
                val first = durl.optJSONObject(0) ?: return null
                val direct = first.optString("url", "").trim()
                if (direct.isEmpty()) return null
                if (durl.length() > 1) {
                    RuntimeLog.warn("Bili", "durl 为多段（${durl.length()}），按第一段播放 qn=$qn")
                }
                RuntimeLog.log("Bili", "DASH 回退成功 qn=$qn format=${data.optString("format")} size=${first.optLong("size")} url=${redact(direct)}")
                return PlayResult(
                    url = direct,
                    flag = flag,
                    headers = mapOf("Referer" to REFERER, "User-Agent" to UA),
                )
            }
        } catch (e: Throwable) {
            RuntimeLog.warn("Bili", "DASH 回退请求失败 qn=$qn: ${e.message.orEmpty()}")
            return null
        }
    }

    private fun redact(url: String): String = runCatching {
        val u = java.net.URL(url)
        "${u.protocol}://${u.host}${u.path}"
    }.getOrDefault(url.take(80))
}
