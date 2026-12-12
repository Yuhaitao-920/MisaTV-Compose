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
 * - HLS(m3u8)/磁力/非 http 直链不支持整文件下载，明确提示（对齐上游的分支判断）。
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
            low.contains(".m3u8") || low.contains("m3u8?") || low.contains("/manifest") -> {
                RuntimeLog.log("Download", "HLS 线路暂不支持整文件下载，请换 MP4 直链: $title")
                return false
            }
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
        scope.launch {
            try {
                val dest = downloadDir()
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
                        return@launch
                    }
                    val body = res.body ?: run {
                        repo.updateDownload(title, "失败：空响应", 0f)
                        return@launch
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
            } catch (t: Throwable) {
                repo.updateDownload(title, "失败：${t.message?.take(40) ?: "未知错误"}", 0f)
                RuntimeLog.warn("Download", "下载异常: $title ${t.message}")
            } finally {
                active.remove(title)
            }
        }
        return true
    }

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
