package com.misatv.compose.data

import com.misatv.compose.LogRedact
import com.misatv.compose.RuntimeLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * v134：巴士动漫（Dm84）hhplayer 解析页原生解析，逐函数对齐上游
 * services/parse/hhplayer_native.dart。
 *
 * 旧 Dm84 jar 的 `/api/parse` 已失效，播放页仍在 `window.__HHJX_BOOTSTRAP__`
 * 里给出 url/t/key。按页面自己的 JSON POST（client_fallback=true，必须）取真实 m3u8。
 */
object HhplayerNative {
    private const val TAG = "Hhplayer"
    private const val API = "https://hhjx.hhplayer.com/api/parse"
    private const val ORIGIN = "https://hhjx.hhplayer.com"
    private const val DEFAULT_UA =
        "Mozilla/5.0 (X11; Linux aarch64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val PAGE_HOST = Regex(
        "^https?://hhjx\\.hhplayer\\.com(?::\\d+)?(?:/|\\?|$)",
        RegexOption.IGNORE_CASE,
    )

    fun isPage(url: String): Boolean = PAGE_HOST.containsMatchIn(url.trim())

    suspend fun resolve(
        pageUrl: String,
        headers: Map<String, String> = emptyMap(),
    ): String? = withContext(Dispatchers.IO) {
        val page = pageUrl.trim()
        if (page.isEmpty() || !isPage(page)) return@withContext null
        try {
            val ua = headerValue(headers, "user-agent") ?: DEFAULT_UA
            val pageReq = Request.Builder().url(page).apply {
                headers.forEach { (k, v) -> if (v.isNotBlank()) header(k, v) }
                header("User-Agent", ua)
                header("Accept", "text/html,application/xhtml+xml,*/*")
            }.build()
            var html = ""
            var cookie = ""
            client.newCall(pageReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    RuntimeLog.warn(TAG, "hhplayer 页面 HTTP ${resp.code}")
                    return@withContext null
                }
                html = resp.body?.string().orEmpty()
                cookie = resp.headers("Set-Cookie")
                    .map { it.substringBefore(';').trim() }
                    .filter { it.isNotBlank() }
                    .joinToString("; ")
            }

            val boot = extractBootstrap(html)
            if (boot == null) {
                RuntimeLog.warn(TAG, "hhplayer 页面没有 __HHJX_BOOTSTRAP__")
                return@withContext null
            }
            val opaque = boot.optString("url").trim()
            val key = boot.optString("key").trim()
            val t = boot.opt("t")
            if (opaque.isEmpty() || key.isEmpty() || t == null || t == JSONObject.NULL) {
                RuntimeLog.warn(TAG, "hhplayer bootstrap 缺少 url/key/t")
                return@withContext null
            }

            val payload = JSONObject()
                .put("url", opaque)
                .put("t", t)
                .put("key", key)
                .put("client_fallback", true)
                .toString()
                .toRequestBody("application/json; charset=utf-8".toMediaType())
            val apiReq = Request.Builder().url(API).post(payload).apply {
                header("Accept", "application/json, text/plain, */*")
                header("Origin", ORIGIN)
                header("Referer", page)
                header("User-Agent", ua)
                if (cookie.isNotBlank()) header("Cookie", cookie)
            }.build()
            val apiText = client.newCall(apiReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    RuntimeLog.warn(TAG, "hhplayer API HTTP ${resp.code}")
                    return@withContext null
                }
                resp.body?.string().orEmpty()
            }

            val data = runCatching { JSONObject(apiText) }.getOrNull()
            if (data != null && data.optInt("code") == 200) {
                val url = data.optString("url").trim()
                if (ParseService.isMediaUrl(url)) {
                    RuntimeLog.log(TAG, "hhplayer 原生解析成功 ${LogRedact.redactUrl(url)}")
                    return@withContext url
                }
                val hit = ParseService.extractParseResult(apiText)
                if (hit != null && ParseService.isMediaUrl(hit.url)) {
                    RuntimeLog.log(TAG, "hhplayer 原生解析成功 ${LogRedact.redactUrl(hit.url)}")
                    return@withContext hit.url
                }
                RuntimeLog.warn(TAG, "hhplayer 返回非直链")
                return@withContext null
            }
            RuntimeLog.warn(TAG, "hhplayer 解析返回异常 code=${data?.opt("code") ?: "?"}")
            null
        } catch (e: Throwable) {
            RuntimeLog.warn(TAG, "hhplayer 解析失败: ${e.message?.take(160)}")
            null
        }
    }

    /** 从 HTML 里截出 `window.__HHJX_BOOTSTRAP__ = {...};`，花括号配对跳过字符串与转义。 */
    fun extractBootstrap(html: String): JSONObject? {
        val marker = Regex("window\\.__HHJX_BOOTSTRAP__\\s*=\\s*")
            .find(html)?.range?.last
            ?: html.indexOf("__HHJX_BOOTSTRAP__").takeIf { it >= 0 }
            ?: return null
        val start = html.indexOf('{', marker)
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until html.length) {
            val ch = html[i]
            if (inString) {
                if (escaped) escaped = false
                else if (ch == '\\') escaped = true
                else if (ch == '"') inString = false
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        return runCatching { JSONObject(html.substring(start, i + 1)) }.getOrNull()
                    }
                }
            }
        }
        return null
    }

    private fun headerValue(headers: Map<String, String>, name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, true) }
            ?.value?.trim()?.takeIf { it.isNotBlank() }
}
