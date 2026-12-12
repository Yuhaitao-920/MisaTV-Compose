package com.misatv.compose.player

import android.content.Context
import android.os.Environment
import com.misatv.compose.RuntimeLog
import com.misatv.compose.data.DownloadItem
import com.misatv.compose.data.Repository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * 播放器「下载当前视频」执行器（对齐上游 player/download_part.dart）。
 *
 * 上游把当前播放地址包一层本地中继注入 Referer/UA/Cookie，再交给下载任务；
 * 这里等价：直接用解析后的直链 + 请求头（resolvedPlayHeaders）流式下载到
 * 公共 Downloads/MisaTV 目录，并把进度/状态回填到 Repository.downloads，
 * 下载管理页即可实时看到进度。
 *
 * 设计要点：
 * - 全局单例 + 自有 SupervisorJob 作用域，Activity/Composable 重建不中断下载。
 * - 每集一个任务，按 title 去重，重复点击不重复下载。
 * - 磁力/非 http 直链不支持整文件下载，明确提示；
 * - v123：HLS(m3u8) 走分片下载 + AES-128 解密 + 合并（对齐上游 video_download_io.dart）。
 */
object MediaDownloader {
    private val scope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + Dispatchers.IO
    )
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
    private val active = java.util.Collections.newSetFromMap(
        java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    )

    private fun safeName(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\r\\n\\t]"), "_").take(120).ifBlank { "video" }

    /** 入口：返回是否成功创建下载任务（false=不支持或已在下载）。 */
    fun start(title: String, url: String, headers: Map<String, String>): Boolean {
        if (url.isBlank()) return false
        val low = url.lowercase()
        when {
            low.startsWith("magnet:") -> {
                RuntimeLog.log("Download", "磁力链接不支持App内整文件下载: $title")
                return false
            }
            // v123：HLS 现在走分片合并下载（下方 scope.launch 内分流），不再拒绝。
            !low.startsWith("http://") && !low.startsWith("https://") -> {
                RuntimeLog.log("Download", "非 http 直链不支持下载: $title")
                return false
            }
        }
        if (!active.add(title)) {
            RuntimeLog.log("Download", "已在下载队列，跳过重复任务: $title")
            return false
        }
        val repo = try {
            com.misatv.compose.data.Repository.get(com.misatv.compose.data.Repository.appContext())
        } catch (t: Throwable) {
            RuntimeLog.warn("Download", "Repository 未初始化: ${t.message}")
            return false
        }
        val item = DownloadItem(title = title, url = url, progress = 0f, state = "下载中")
        repo.addDownload(item)
        val isHls = low.contains(".m3u8") || low.contains("m3u8?") || low.contains("/manifest")
        scope.launch {
            try {
                val dest = downloadDir()
                if (isHls) {
                    downloadHls(title, url, headers, dest, repo)
                } else {
                    downloadDirect(title, url, headers, dest, repo)
                }
            } catch (t: Throwable) {
                repo.updateDownload(title, "失败：${t.message?.take(40) ?: "未知错误"}", 0f)
                RuntimeLog.warn("Download", "下载异常: $title ${t.message}")
            } finally {
                active.remove(title)
            }
        }
        return true
    }

    /** 直链流式下载（原有逻辑）。 */
    private fun downloadDirect(
        title: String, url: String, headers: Map<String, String>,
        dest: File, repo: Repository,
    ) {
        val file = File(dest, "${safeName(title)}.mp4")
        val reqBuilder = Request.Builder().url(url).get()
        headers.forEach { (k, v) ->
            if (k.equals("Cookie", true) || k.equals("Authorization", true) ||
                k.equals("User-Agent", true) || k.equals("Referer", true) ||
                k.equals("Origin", true)
            ) reqBuilder.header(k, v)
        }
        client.newCall(reqBuilder.build()).execute().use { res ->
            if (!res.isSuccessful) {
                val code = res.code
                repo.updateDownload(title, "失败 HTTP $code", 0f)
                RuntimeLog.warn("Download", "下载失败 HTTP $code: $title")
                return
            }
            val body = res.body ?: run {
                repo.updateDownload(title, "失败：空响应", 0f)
                return
            }
            val total = body.contentLength()
            var read = 0L
            var lastPct = -1
            body.byteStream().use { input: InputStream ->
                FileOutputStream(file).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        read += n
                        if (total > 0) {
                            val pct = (read * 100 / total).toInt()
                            if (pct != lastPct && pct % 2 == 0) {
                                lastPct = pct
                                repo.updateDownload(title, "下载中", pct / 100f)
                            }
                        }
                    }
                }
            }
            repo.updateDownload(title, "已完成", 1f)
            RuntimeLog.log("Download", "完成: ${file.name} (${read / 1024 / 1024}MB) -> ${file.absolutePath}")
        }
    }

    /** 带自定义请求头拉取字节（清单/分片/密钥通用）。 */
    private fun fetchBytes(url: String, headers: Map<String, String>, range: String? = null): ByteArray {
        val req = Request.Builder().url(url)
        headers.forEach { (k, v) -> if (v.isNotBlank()) req.header(k, v) }
        if (!range.isNullOrBlank()) req.header("Range", range)
        client.newCall(req.build()).execute().use { res ->
            if (res.code != 200 && res.code != 206) {
                throw IllegalStateException("HTTP ${res.code}")
            }
            return res.body?.bytes() ?: ByteArray(0)
        }
    }

    /** AES-128 CBC 解密（NoPadding + 手动去 PKCS7，对齐 HLS 规范）。 */
    private fun decryptAes128(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        if (key.size != 16) throw IllegalStateException("HLS 密钥长度不是 16 字节")
        if (data.isEmpty()) return data
        if (data.size % 16 != 0) throw IllegalStateException("HLS 分片长度不是 16 的倍数")
        val cipher = javax.crypto.Cipher.getInstance("AES/CBC/NoPadding")
        cipher.init(
            javax.crypto.Cipher.DECRYPT_MODE,
            javax.crypto.spec.SecretKeySpec(key, "AES"),
            javax.crypto.spec.IvParameterSpec(iv),
        )
        val out = cipher.doFinal(data)
        val pad = out.last().toInt() and 0xff
        if (pad in 1..16 && out.size >= pad) {
            var valid = true
            for (i in out.size - pad until out.size) {
                if ((out[i].toInt() and 0xff) != pad) { valid = false; break }
            }
            if (valid) return out.copyOf(out.size - pad)
        }
        return out
    }

    /** IV：显式 hex（0x 前缀 / 32 字符）优先，否则用 media sequence 大端填充。 */
    private fun ivFor(hex: String?, sequence: Int): ByteArray {
        if (!hex.isNullOrBlank()) {
            val clean = hex.replace(Regex("(?i)^0x"), "")
            if (clean.length == 32) {
                val bytes = ByteArray(16)
                var ok = true
                for (i in 0 until 16) {
                    val v = clean.substring(i * 2, i * 2 + 2).toIntOrNull(16)
                    if (v == null) { ok = false; break }
                    bytes[i] = v.toByte()
                }
                if (ok) return bytes
            }
        }
        val iv = ByteArray(16)
        var value = sequence
        for (i in 15 downTo 0) {
            if (value <= 0) break
            iv[i] = (value and 0xff).toByte()
            value = value shr 8
        }
        return iv
    }

    /** HLS 清单 → 主码率选择 → 分片下载 + AES 解密 → 合并（对齐上游 _runHls）。 */
    private fun downloadHls(
        title: String, url: String, headers: Map<String, String>,
        dest: File, repo: Repository,
    ) {
        var mediaUrl = url
        var text = fetchBytes(mediaUrl, headers).toString(Charsets.UTF_8)
        if (isHlsMasterPlaylist(text)) {
            val variant = pickHlsVariant(text, mediaUrl)
                ?: throw IllegalStateException("HLS 主清单里没有可用码率")
            mediaUrl = variant
            text = fetchBytes(mediaUrl, headers).toString(Charsets.UTF_8)
        }
        val playlist = parseHlsMediaPlaylist(text, mediaUrl)
        if (playlist.segments.isEmpty()) throw IllegalStateException("HLS 清单里没有分片")
        val ext = if (playlist.initUri == null) "ts" else "mp4"
        val target = File(dest, "${safeName(title)}.$ext")
        val tmp = File(dest, "${safeName(title)}.$ext.part")
        if (tmp.exists()) tmp.delete()
        val keys = mutableMapOf<String, ByteArray>()
        val total = playlist.segments.size
        var received = 0L
        FileOutputStream(tmp).use { out ->
            playlist.initUri?.let { init ->
                val data = fetchBytes(init, headers)
                out.write(data); received += data.size
            }
            var done = 0
            for (seg in playlist.segments) {
                var data = fetchBytes(seg.url, headers, seg.range?.value)
                val keyUri = seg.keyUri
                if (!keyUri.isNullOrEmpty()) {
                    val key = keys[keyUri] ?: fetchBytes(keyUri, headers).also { keys[keyUri] = it }
                    data = decryptAes128(data, key, ivFor(seg.ivHex, seg.sequence))
                }
                out.write(data)
                received += data.size
                done++
                repo.updateDownload(title, "下载分片 $done/$total", done.toFloat() / total)
            }
        }
        if (target.exists()) target.delete()
        tmp.renameTo(target)
        repo.updateDownload(title, "已完成", 1f)
        RuntimeLog.log("Download", "HLS 合并完成: ${doneCount(playlist)} 分片 (${received / 1024 / 1024}MB) -> ${target.absolutePath}")
    }

    private fun doneCount(p: HlsPlaylist): Int = p.segments.size


    private fun downloadDir(): File {
        // Android 10+ Scoped Storage：写公共 Downloads 需 MediaStore 且 targetSdk 35 下兼容性差。
        // 用 app 外部私有目录的 Downloads/MisaTV：无需任何权限、稳定可写，用户可在文件管理器
        // 「Android/data/com.misatv.compose/files/Downloads/MisaTV」找到（对齐上游边播缓存下载目录语义）。
        val ctx = try { com.misatv.compose.data.Repository.appContext() } catch (t: Throwable) { null }
        val base = ctx?.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: ctx?.filesDir
            ?: File(System.getProperty("java.io.tmpdir") ?: "/tmp")
        val dir = File(base, "MisaTV")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }
}
