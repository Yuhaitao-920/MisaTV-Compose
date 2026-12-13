package com.misatv.compose.spider

import android.content.Context
import com.misatv.compose.RuntimeLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 饭太硬「海绵」(csp_HmysGuard) 播放兜底，对齐上游 services/jar_spider/hyms_native.dart。
 *
 * 旧壳的 playerContent 拿详情页旧 token 直接调 /api/video/collection，接口现在会返回空
 * vod_url。这里补两步：/api/video/result 用旧 token 换每条剧集的新 token/cur_time，
 * 再带新 token 调 collection 取真实 m3u8；需要滑块时弹上游同款验证页并把 session 回填。
 */
object HymsNative {
    private const val BASE = "https://u.gslock.com"
    private const val DEVICE_ID = "a8ebc3ed43119349"
    private const val INIT_SIGN = "DDB6E4D2927F807ED778F887390ABFD7"
    private const val API_SIGN = "72BE38FB5F59D0194FC892F28133A5AA"
    private const val API_KEY = "aZ9\$kU5%qI7=yC2=zH2#gM0@pX7^wF3a"
    private const val INIT_TIME = "1793597323760"
    private const val API_TIME = "1793597325806"
    private const val UA =
        "Mozilla/5.0 (Linux; Android 12; TVBox Build/SKQ1.211113.001; wv) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 " +
            "Chrome/97.0.4692.98 Mobile Safari/537.36"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    @Volatile
    private var cachedToken: String? = null

    @Volatile
    private var verifySession: Map<String, String>? = null

    /** id 形如 collection_id@@@vod_token@@@cur_time@@@vod_id。 */
    suspend fun resolve(context: Context, id: String): String? = withContext(Dispatchers.IO) {
        val parts = id.split("@@@")
        if (parts.size < 4) return@withContext null
        val collectionId = parts[0].trim()
        val vodToken = parts[1].trim()
        val curTime = parts[2].trim()
        val vodId = parts[3].trim()
        if (collectionId.isEmpty() || vodId.isEmpty()) return@withContext null
        try {
            for (attempt in 0 until 2) {
                val token = ensureToken(refresh = attempt > 0) ?: return@withContext null
                val result = post(
                    "/api/video/result",
                    body(collectionId, vodToken, curTime, vodId, null),
                    token,
                )
                val resultJson = decode(result)
                val episodes = resultJson?.optJSONArray("vod_collection")
                if (episodes == null || episodes.length() == 0) {
                    RuntimeLog.warn("Hyms", "result 无剧集 collection=$collectionId")
                    cachedToken = null
                    continue
                }
                var episode: JSONObject? = null
                for (i in 0 until episodes.length()) {
                    val item = episodes.optJSONObject(i) ?: continue
                    if (item.optString("id", "").trim() == collectionId) {
                        episode = item
                        break
                    }
                }
                if (episode == null && episodes.length() > 0) episode = episodes.optJSONObject(0)
                val freshToken = episode?.optString("vod_token", "").orEmpty().trim()
                val freshTime = episode?.optString("cur_time", "").orEmpty().trim()
                if (freshToken.isEmpty() || freshTime.isEmpty()) {
                    RuntimeLog.warn("Hyms", "result 新 token 为空 collection=$collectionId")
                    cachedToken = null
                    continue
                }

                var playResult = collection(collectionId, freshToken, freshTime, vodId, token)
                var url = pickUrl(playResult)
                if (url != null && !isAd(playResult)) return@withContext url

                val checkUrl = playResult?.optString("check_page_url", "").orEmpty().trim()
                if (checkUrl.isEmpty()) {
                    RuntimeLog.warn(
                        "Hyms",
                        "collection 无直链 collection=$collectionId msg=${resultJson?.optString("message", "").orEmpty().take(80)}",
                    )
                    cachedToken = null
                    continue
                }
                RuntimeLog.log("Hyms", "需要滑块验证 collection=$collectionId")
                verifySession = HymsCaptchaDialog.solve(context, checkUrl)
                if (verifySession == null) {
                    RuntimeLog.warn("Hyms", "滑块验证未完成")
                    return@withContext null
                }
                playResult = collection(collectionId, freshToken, freshTime, vodId, token)
                url = pickUrl(playResult)
                if (url != null && !isAd(playResult)) return@withContext url
                verifySession = null
                RuntimeLog.warn("Hyms", "已验证但仍未拿到真实地址 collection=$collectionId")
                return@withContext null
            }
            null
        } catch (e: Throwable) {
            RuntimeLog.warn("Hyms", "原生两段取链失败: ${e.message?.take(180)}")
            null
        }
    }

    private fun ensureToken(refresh: Boolean): String? {
        if (!refresh) cachedToken?.let { return it }
        val res = post(
            "/api/public/init",
            mapOf("invited_by" to "", "ua" to UA, "is_install" to "1"),
            "",
            sign = INIT_SIGN,
            curTime = INIT_TIME,
        )
        val token = decode(res)
            ?.optJSONObject("result")
            ?.optJSONObject("user_info")
            ?.optString("token", "")
            .orEmpty()
            .trim()
        if (token.isEmpty()) {
            RuntimeLog.warn("Hyms", "init 未返回 token")
            return null
        }
        cachedToken = token
        return token
    }

    private fun collection(
        collectionId: String,
        vodToken: String,
        curTime: String,
        vodId: String,
        token: String,
    ): JSONObject? = decode(
        post(
            "/api/video/collection",
            body(collectionId, vodToken, curTime, vodId, verifySession),
            token,
            cookie = verifySession?.get("cookie").orEmpty(),
        ),
    )

    private fun body(
        collectionId: String,
        vodToken: String,
        curTime: String,
        vodId: String,
        session: Map<String, String>?,
    ): Map<String, String> = linkedMapOf(
        "sig" to (session?.get("sig") ?: ""),
        "collection_id" to collectionId,
        "nc_token" to (session?.get("nc_token") ?: ""),
        "code" to "",
        "phone" to "",
        "vod_id" to vodId,
        "session_id" to (session?.get("session_id") ?: ""),
        "cur_time" to curTime,
        "vod_token" to vodToken,
    )

    private fun post(
        path: String,
        body: Map<String, String>,
        token: String,
        cookie: String = "",
        sign: String = API_SIGN,
        curTime: String = API_TIME,
    ): String {
        val form = FormBody.Builder()
        body.forEach { (k, v) -> form.add(k, v) }
        val headers = Headers.Builder()
            .add("sys_platform", "2")
            .add("device_id", DEVICE_ID)
            .add("sysrelease", "10")
            .add("User-Agent", "okhttp/4.9.0")
            .add("sign", sign)
            .add("cur_time", curTime)
            .add("channel_code", "xk_sp01")
            .add("mobmodel", "TVBox")
            .add("version", "50100")
            .add("token", token)
            .add("log-header", "I am the log request header.")
            .add("mob_mfr", "Android")
            .add("package_name", "com.lineone.connecter")
            .add("app_id", "xingkongshipin")
        if (cookie.isNotBlank()) headers.add("Cookie", cookie)
        val request = Request.Builder()
            .url("$BASE$path")
            .headers(headers.build())
            .post(form.build())
            .build()
        return client.newCall(request).execute().use { it.body?.string().orEmpty() }
    }

    /** 响应是 base64(AES-256-CBC)，且首块前少一个 `{`；补齐后再解析。 */
    private fun decode(body: String): JSONObject? {
        try {
            val bytes = Base64.getDecoder().decode(body.trim())
            if (bytes.size < 32 || bytes.size % 16 != 0) return null
            val cipher = Cipher.getInstance("AES/CBC/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(API_KEY.toByteArray(Charsets.UTF_8), "AES"),
                IvParameterSpec(bytes.copyOfRange(0, 16)),
            )
            val text = String(cipher.doFinal(bytes.copyOfRange(16, bytes.size)), Charsets.UTF_8)
            val end = text.lastIndexOf('}')
            if (end < 0) return null
            val start = text.indexOf('{')
            val json = if (start in 0..end) {
                text.substring(start, end + 1)
            } else {
                val quote = text.indexOf('"')
                if (quote < 0 || quote > end) return null
                "{" + text.substring(quote, end + 1)
            }
            return JSONObject(json)
        } catch (_: Throwable) {
            return null
        }
    }

    /** 免费态返回 19 秒下载 App 广告；真实剧集时长通常几十分钟。 */
    private fun isAd(result: JSONObject?): Boolean {
        val duration = result?.optString("duration", "").orEmpty().trim()
        val parts = duration.split(":")
        if (parts.size == 3) {
            val seconds = (parts[0].toIntOrNull() ?: 0) * 3600 +
                (parts[1].toIntOrNull() ?: 0) * 60 +
                (parts[2].toIntOrNull() ?: 0)
            if (seconds > 0 && seconds < 90) return true
        }
        return result?.optString("check_page_url", "").orEmpty().trim().isNotEmpty() && duration.isEmpty()
    }

    private fun pickUrl(result: JSONObject?): String? {
        if (result == null) return null
        for (key in arrayOf("vod_url", "tc_vod_url", "down_url")) {
            val value = result.optString(key, "").trim()
            if (value.startsWith("http://") || value.startsWith("https://")) return value
        }
        val raw = result.opt("m3u8_json") ?: return null
        val array = when (raw) {
            is org.json.JSONArray -> raw
            is String -> runCatching { org.json.JSONArray(raw) }.getOrNull()
            else -> null
        } ?: return null
        for (i in 0 until array.length()) {
            val item = array.opt(i)
            if (item is JSONObject) {
                val value = item.optString("url", "").trim()
                if (value.startsWith("http://") || value.startsWith("https://")) return value
            } else if (item is String && item.startsWith("http")) {
                return item
            }
        }
        return null
    }
}
