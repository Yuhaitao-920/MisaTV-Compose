package com.misatv.compose.data

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * v117：轻量 WebDAV 客户端（对齐上游 webdav 只读直连）。
 * - PROPFIND Depth:1 列目录，解析 multistatus 里的 href / getcontentlength / resourcetype。
 * - GET 取文件（同步 JSON）、PUT 上传（同步 JSON）。
 * - Basic 认证（OpenList / AList / Nextcloud / 群晖 / 坚果云通用）。
 * 所有操作在 IO 线程，失败以 Result 返回，不抛到 UI。
 */
object WebDav {
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    data class Entry(
        val href: String,
        val name: String,
        val isDir: Boolean,
        val size: Long = 0L,
    )

    private fun basicAuth(user: String, pass: String): String {
        if (user.isBlank() && pass.isBlank()) return ""
        val token = Base64.encodeToString("$user:$pass".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        return "Basic $token"
    }

    /** 供播放器透传的 Basic 认证请求头（有凭据才带）。 */
    fun playbackHeaders(user: String, pass: String): Map<String, String> {
        val auth = basicAuth(user, pass)
        return if (auth.isBlank()) emptyMap() else mapOf("Authorization" to auth)
    }

    private fun normalizeBase(base: String): String = base.trim().trimEnd('/')

    /** 把 href 拼到 base 上，得到可直接请求的绝对地址。 */
    fun absoluteUrl(base: String, href: String): String {
        val b = normalizeBase(base)
        return when {
            href.startsWith("http://", true) || href.startsWith("https://", true) -> href
            href.startsWith("/") -> b.substringBefore("://") + "://" + b.substringAfter("://").substringBefore("/") + href
            else -> "$b/$href"
        }
    }

    /** 目录显示名：取 href 末段，URL 解码。 */
    private fun displayName(href: String): String {
        val trimmed = href.trimEnd('/')
        val seg = trimmed.substringAfterLast('/')
        return runCatching { java.net.URLDecoder.decode(seg, "UTF-8") }.getOrDefault(seg)
            .ifBlank { trimmed }
    }

    /** PROPFIND Depth:1 列目录。dirHref 通常是 "/dav/..." 或以 / 结尾的路径。 */
    suspend fun list(
        base: String,
        dirHref: String,
        user: String,
        pass: String,
    ): Result<List<Entry>> = withContext(Dispatchers.IO) {
        runCatching {
            val url = absoluteUrl(base, dirHref)
            val body = PROPFIND_BODY.toRequestBody("application/xml; charset=utf-8".toMediaType())
            val req = Request.Builder()
                .url(url)
                .header("Depth", "1")
                .header("Authorization", basicAuth(user, pass))
                .method("PROPFIND", body)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val xml = resp.body?.string().orEmpty()
                parseMultiStatus(xml)
            }
        }
    }

    /** GET 文本（同步 JSON 文件）。 */
    suspend fun getText(url: String, user: String, pass: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(url).header("Authorization", basicAuth(user, pass)).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }
        }
    }

    /** PUT 上传文本（同步 JSON 文件）。 */
    suspend fun putText(url: String, user: String, pass: String, text: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val body = text.toByteArray(Charsets.UTF_8).toRequestBody("application/json; charset=utf-8".toMediaType())
            val req = Request.Builder().url(url).header("Authorization", basicAuth(user, pass)).put(body).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                Unit
            }
        }
    }

    /** 探测连接是否可用（PROPFIND Depth:0 根路径）。 */
    suspend fun check(base: String, user: String, pass: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val url = normalizeBase(base) + "/"
            val body = PROPFIND_BODY.toRequestBody("application/xml; charset=utf-8".toMediaType())
            val req = Request.Builder()
                .url(url)
                .header("Depth", "0")
                .header("Authorization", basicAuth(user, pass))
                .method("PROPFIND", body)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                Unit
            }
        }
    }

    /**
     * 解析 WebDAV multistatus。用 Android 内置 XmlPullParser 逐个 <response> 读取
     * href / resourcetype/collection / getcontentlength，避免引入额外依赖。
     */
    private fun parseMultiStatus(xml: String): List<Entry> {
        val out = mutableListOf<Entry>()
        runCatching {
            val parser = android.util.Xml.newPullParser()
            parser.setInput(xml.byteInputStream(), null)
            var event = parser.eventType
            var inResponse = false
            var href = ""
            var isDir = false
            var size = 0L
            var tag = ""
            while (event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                when (event) {
                    org.xmlpull.v1.XmlPullParser.START_TAG -> {
                        tag = parser.name
                        when {
                            tag.equals("response", true) -> { inResponse = true; href = ""; isDir = false; size = 0L }
                            inResponse && tag.equals("href", true) -> href = parser.nextText().trim()
                            inResponse && tag.equals("collection", true) -> isDir = true
                            inResponse && tag.equals("getcontentlength", true) ->
                                size = parser.nextText().trim().toLongOrNull() ?: 0L
                        }
                    }
                    org.xmlpull.v1.XmlPullParser.END_TAG -> {
                        if (parser.name.equals("response", true) && inResponse) {
                            if (href.isNotBlank()) {
                                out += Entry(href = href, name = displayName(href), isDir = isDir, size = size)
                            }
                            inResponse = false
                        }
                    }
                }
                event = parser.next()
            }
        }
        // 过滤掉根目录自身（通常以 / 结尾且名字为空），只保留子项
        return out.filter { it.name.isNotBlank() }
    }

    private const val PROPFIND_BODY = """
        <?xml version="1.0" encoding="utf-8"?>
        <d:propfind xmlns:d="DAV:">
          <d:prop>
            <d:displayname/>
            <d:getcontentlength/>
            <d:resourcetype/>
          </d:prop>
        </d:propfind>
    """.trimIndent()

    /** 视频/字幕等可播放扩展名（DAV 目录里点击直接起播）。 */
    fun isPlayable(name: String): Boolean {
        val lower = name.lowercase(Locale.getDefault())
        return listOf(
            ".mp4", ".mkv", ".avi", ".mov", ".ts", ".m3u8", ".webm", ".flv", ".wmv", ".rmvb", ".mpg", ".mpeg"
        ).any { lower.endsWith(it) }
    }
}
