package com.misatv.compose.data

import com.misatv.compose.RuntimeLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * 云播页解包 + 图片地址拦截（对齐上游 `services/play_page_unwrap.dart`）。
 *
 * 两类问题：
 *  1. 云播线路（hnyun / mtyun / dbyun …）返回的通常是 HTML 播放/分享页
 *     （`/play/<id>`、`/share/<hash>`），播放器拿到网页只会报 invalid media。
 *     这里抓页面源码提取内嵌的 m3u8/mp4 直链，再交给播放器。
 *  2. 少数源把海报地址当播放地址返回（`~tplv-xxx-image.image`），交给原生
 *     内核会黑屏、个别机器在图像解码路径直接闪退 —— 打开播放器前拦下。
 *
 * 网盘 CDN 直链必须放行：它们的路径是「长 hex 段 + 文件名哈希」，无扩展名，
 * 不能按「无扩展名 = 播放页」去抓，否则整集文件会被拉下来并超时。
 */
object PlayPageUnwrap {
    private val cache = HashMap<String, String>()
    private val failed = HashSet<String>()

    private const val MAX_CACHE = 200
    private const val PROBE_TIMEOUT_MS = 10_000
    private const val MAX_BYTES = 512 * 1024

    /** 播放地址是否明显是图片而不是视频。 */
    fun looksLikeImageMediaUrl(raw: String): Boolean {
        val path = runCatching { URI(raw.trim()).path?.lowercase() }.getOrNull() ?: return false
        if (path.isEmpty()) return false
        val suffixes = listOf(
            ".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp", ".avif", ".svg", ".ico", ".image",
        )
        return suffixes.any { path.endsWith(it) }
    }

    /** 只有疑似播放页/分享页才需要抓取；带媒体扩展名的直链直接放行。 */
    fun needsUnwrap(raw: String): Boolean {
        val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return false
        val scheme = (uri.scheme ?: "").lowercase()
        if (scheme != "http" && scheme != "https") return false
        val host = (uri.host ?: "").lowercase()
        if (host.isEmpty() || host == "127.0.0.1" || host == "localhost" || host == "::1") return false
        if (isDriveCdnHost(host)) return false
        val path = (uri.path ?: "").lowercase()
        val media = listOf(
            ".m3u8", ".mp4", ".flv", ".mkv", ".ts", ".mpd", ".mov", ".avi", ".webm", ".m4a", ".mp3",
        )
        if (media.any { path.endsWith(it) }) return false
        if (path.contains("/play/") || path.contains("/share/") ||
            path.contains("/player/") || path.contains("/vodplay/")
        ) return true
        // 无扩展名（不含 .php 这类接口）也当作可能的播放页。
        return !path.contains(".")
    }

    /** 网盘 CDN 直链判定（裸域与子域都命中）。 */
    fun isDriveCdnUrl(url: String): Boolean {
        val host = runCatching { URI(url.trim()).host?.lowercase() }.getOrNull().orEmpty()
        if (host.isEmpty()) return false
        return isDriveCdnHost(host)
    }

    private fun isDriveCdnHost(host: String): Boolean = DRIVE_CDN_SUFFIXES.any { s ->
        host == s || host.endsWith(".$s")
    }

    private val DRIVE_CDN_SUFFIXES = listOf(
        "drive.quark.cn", "drive.uc.cn", "pcs.baidu.com", "baidupcs.com", "bcebos.com",
        "aliyundrive.com", "alipan.com", "123pan.com", "189.cn", "115.com", "xunlei.com", "ctyunxs.cn",
    )

    /** 从页面源码提取 m3u8/mp4 直链，优先 main/vid/url/videoUrl 变量。 */
    fun extractMediaUrl(html: String, pageUrl: String): String? {
        val text = html.replace("\\/", "/")
        val assigned = Regex(
            "(?:var|let|const)\\s+(?:main|vid|url|videoUrl)\\s*=\\s*[\"']([^\"']+)[\"']",
            RegexOption.IGNORE_CASE,
        ).find(text)
        if (assigned != null) {
            val abs = absolute(assigned.groupValues[1], pageUrl)
            if (abs != null) return abs
        }
        val absolute = Regex(
            "https?://[^\"'<>\\s\\\\]+?\\.(?:m3u8|mp4)(?:\\?[^\"'<>\\s\\\\]*)?",
            RegexOption.IGNORE_CASE,
        ).find(text)
        if (absolute != null) return absolute.value
        val relative = Regex(
            "[\"'](/[^\"'<>\\s\\\\]*?\\.(?:m3u8|mp4)(?:\\?[^\"'<>\\s\\\\]*)?)[\"']",
            RegexOption.IGNORE_CASE,
        ).find(text)
        if (relative != null) return absolute(relative.groupValues[1], pageUrl)
        return null
    }

    private fun absolute(value: String, pageUrl: String): String? {
        val v = value.trim()
        if (v.startsWith("http://") || v.startsWith("https://")) return v
        if (!v.startsWith("/")) return null
        return runCatching {
            val u = URI(pageUrl)
            URI(u.scheme, u.authority, v, null, null).toString()
        }.getOrNull()
    }

    /** 抓页面源码（对齐 probeText：限大小、跳过二进制媒体、返回 Content-Type + body）。 */
    private data class Probe(val contentType: String, val body: String)

    private fun probeText(url: String, headers: Map<String, String>): Probe? = runCatching {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.apply {
            requestMethod = "GET"
            connectTimeout = PROBE_TIMEOUT_MS
            readTimeout = PROBE_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        conn.connect()
        val type = conn.contentType.orEmpty()
        val stream = conn.inputStream
        val buf = ByteArray(8192)
        val sb = StringBuilder()
        var total = 0
        while (true) {
            val n = stream.read(buf)
            if (n < 0) break
            total += n
            if (total > MAX_BYTES) break
            sb.append(String(buf, 0, n, Charsets.UTF_8))
        }
        runCatching { stream.close() }
        runCatching { conn.disconnect() }
        Probe(type, sb.toString())
    }.getOrNull()

    /** 页面解包：命中返回新 url，否则原样返回 play。 */
    suspend fun unwrap(play: PlayResult): PlayResult = withContext(Dispatchers.IO) {
        if (play.parse != 0 || !play.canPlayDirectly) return@withContext play
        val url = play.url.trim()
        // 图片地址当播放地址：拦下，给明确诊断，不走播放器。
        if (looksLikeImageMediaUrl(url)) {
            RuntimeLog.warn("Play", "拦截伪装的图片播放地址: ${url.take(160)}")
            return@withContext play.copy(message = "该线路返回的是图片地址，请换线路")
        }
        if (!needsUnwrap(url)) return@withContext play
        val cached = synchronized(cache) { cache[url] }
        if (cached != null) return@withContext play.copy(url = cached)
        val isFailed = synchronized(failed) { failed.contains(url) }
        if (isFailed) return@withContext play
        val res = probeText(url, play.headers)
        if (res != null) {
            val type = res.contentType.lowercase()
            // 本身已是清单/媒体流：原地址可直接播。
            if (type.contains("mpegurl") || type.startsWith("video/") ||
                type.startsWith("audio/") || type.contains("octet-stream") ||
                res.body.isEmpty() || res.body.trimStart().startsWith("#EXTM3U")
            ) {
                return@withContext play
            }
            val extracted = extractMediaUrl(res.body, url)
            if (extracted != null && extracted != url) {
                remember(url, extracted)
                RuntimeLog.log("Play", "云播页面解出直链: ${extracted.take(160)}")
                return@withContext play.copy(url = extracted)
            }
        }
        // `/play/<id>` 有时补 `/index.m3u8` 就是清单。
        val fallback = indexUrl(url)
        if (fallback != null) {
            val fb = probeText(fallback, play.headers)
            if (fb != null) {
                val type = fb.contentType.lowercase()
                if (type.contains("mpegurl") || fb.body.trimStart().startsWith("#EXTM3U")) {
                    remember(url, fallback)
                    RuntimeLog.log("Play", "云播页面补 /index.m3u8 成功: ${fallback.take(160)}")
                    return@withContext play.copy(url = fallback)
                }
            }
        }
        rememberFailed(url)
        play
    }

    private fun indexUrl(url: String): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val path = uri.path ?: return null
        if (path.isEmpty()) return null
        val newPath = if (path.endsWith("/")) "${path}index.m3u8" else "$path/index.m3u8"
        return runCatching {
            URI(uri.scheme, uri.authority, newPath, uri.query, uri.fragment).toString()
        }.getOrNull()
    }

    private fun remember(page: String, media: String) = synchronized(cache) {
        if (cache.size >= MAX_CACHE) cache.clear()
        cache[page] = media
    }

    private fun rememberFailed(page: String) = synchronized(failed) {
        if (failed.size >= MAX_CACHE) failed.clear()
        failed.add(page)
    }
}
