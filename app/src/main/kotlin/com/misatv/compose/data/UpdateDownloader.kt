package com.misatv.compose.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * 应用内更新下载 + 安装（对齐上游 update_download_io.dart / update_service.dart）。
 *
 * - 下载到 cacheDir/update.apk，支持断点续传（Range），进度回调，取消检测；
 * - 下载完按 Release.digest（sha256:xxx）校验，不一致则删除文件报错；
 * - 安装前检查 REQUEST_INSTALL_PACKAGES 权限（Android O+），未授权跳系统设置页；
 * - 授权后用 FileProvider 分享 apk 拉起系统安装器。
 */
object UpdateDownloader {
    private const val APK_NAME = "update.apk"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    fun apkFile(context: Context): File = File(context.cacheDir, APK_NAME)

    /** 取消标志：由 UI 持有，置 true 后下载循环下一轮检测退出。 */
    class CancelFlag(@Volatile var cancelled: Boolean = false)

    sealed class DownloadResult {
        data class Progress(val received: Long, val total: Long) : DownloadResult()
        data class Done(val file: File) : DownloadResult()
        data class Failed(val message: String) : DownloadResult()
        object Cancelled : DownloadResult()
    }

    /**
     * 下载 apk。断点续传：若 cacheDir/update.apk 存在且目标支持 Range，接着下载。
     * 校验 digest 失败会删除残留文件，下次从头下。
     */
    suspend fun download(
        context: Context,
        url: String,
        digest: String,
        expectedSize: Long,
        cancel: CancelFlag,
        onProgress: (received: Long, total: Long) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            if (url.isBlank()) error("没有 APK 下载地址")
            val file = apkFile(context)
            // 校验已下载部分：若与期望大小不符，从 0 开始
            var already = if (file.exists()) file.length() else 0L
            if (expectedSize > 0 && already > expectedSize) {
                file.delete(); already = 0
            }

            val builder = Request.Builder().url(url).header("User-Agent", "MisaTV-Compose").get()
            if (already > 0) builder.header("Range", "bytes=$already-")
            val req = builder.build()

            var restarted = false
            client.newCall(req).execute().use { res ->
                if (cancel.cancelled) throw DownloadAborted()
                if (res.code == 416 && already > 0) {
                    // 服务端不接受该 Range：删掉残留，稍后从头重下
                    file.delete(); restarted = true
                    return@use
                }
                if (!res.isSuccessful && res.code != 206) error("下载失败：HTTP ${res.code}")
                stream(res, file, already, expectedSize, cancel, onProgress)
            }
            if (cancel.cancelled) throw DownloadAborted()
            if (restarted) {
                val req2 = Request.Builder().url(url).header("User-Agent", "MisaTV-Compose").get().build()
                client.newCall(req2).execute().use { res2 ->
                    if (!res2.isSuccessful) error("下载失败：HTTP ${res2.code}")
                    stream(res2, file, 0, expectedSize, cancel, onProgress)
                }
            }

            // SHA256 校验
            if (digest.startsWith("sha256:", ignoreCase = true)) {
                val want = digest.substringAfter("sha256:").trim().lowercase()
                val got = sha256(file)
                if (want.isNotBlank() && want != got) {
                    file.delete()
                    error("APK 校验失败（SHA256 不匹配），已删除损坏文件")
                }
            }
            com.misatv.compose.RuntimeLog.log("UpdateDownloader", "下载完成 ${file.length()} bytes ${file.absolutePath}")
            Result.success(file)
        } catch (e: Throwable) {
            if (e is DownloadAborted || cancel.cancelled) {
                com.misatv.compose.RuntimeLog.log("UpdateDownloader", "下载已取消")
            }
            Result.failure(e)
        }
    }

    private fun stream(
        res: okhttp3.Response,
        file: File,
        start: Long,
        expectedSize: Long,
        cancel: CancelFlag,
        onProgress: (received: Long, total: Long) -> Unit,
    ) {
        val body = res.body ?: error("下载响应为空")
        val contentLength = if (res.code == 206) start + body.contentLength() else body.contentLength()
        val total = if (contentLength > 0) contentLength else expectedSize
        val append = res.code == 206 && start > 0
        FileOutputStream(file, append).use { out ->
            body.byteStream().use { input ->
                val buf = ByteArray(64 * 1024)
                var read: Int
                var received = start
                var lastReport = 0L
                while (input.read(buf).also { read = it } != -1) {
                    if (cancel.cancelled) throw DownloadAborted()
                    out.write(buf, 0, read)
                    received += read
                    val now = System.currentTimeMillis()
                    if (now - lastReport >= 200) {
                        lastReport = now
                        onProgress(received, total)
                    }
                }
                out.flush()
            }
        }
        onProgress(received = file.length(), total = total)
    }

    private class DownloadAborted : Exception("下载已取消")

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        RandomAccessFile(file, "r").use { raf ->
            val buf = ByteArray(64 * 1024)
            var read: Int
            while (raf.read(buf).also { read = it } != -1) {
                if (read > 0) md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** 是否已授予安装未知应用权限（Android O+）。 */
    fun canInstallUnknownApps(context: Context): Boolean =
        android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    /** 跳系统设置页授权安装未知应用。 */
    fun openInstallPermissionSettings(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (e: Throwable) {
            com.misatv.compose.RuntimeLog.log("UpdateDownloader", "打不开安装权限设置：${e.message}")
            try {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Throwable) { }
        }
    }

    /** 拉起系统安装器。 */
    fun install(context: Context, file: File) {
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    /** 清理残留下载文件。 */
    fun clearPartial(context: Context) { apkFile(context).delete() }
}
