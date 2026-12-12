package com.misatv.compose

import android.content.Context
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * 按天写入的运行日志。
 *
 * - 每天一个文件：filesDir/runtime_logs/log-yyyy-MM-dd.txt
 * - 只保留最近 15 天，启动与每次写入时清理更旧的文件。
 * - 记录 Spider 加载、站点切换、错误链等关键诊断信息，便于定位"加载失败"。
 * - 所有写入串行化，异常一律吞掉，绝不影响主流程。
 */
object RuntimeLog {
    private const val RETENTION_DAYS = 15
    private val lock = Any()
    private val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    @Volatile
    private var dir: File? = null

    fun init(context: Context) {
        synchronized(lock) {
            try {
                val d = File(context.applicationContext.filesDir, "runtime_logs")
                if (!d.exists()) d.mkdirs()
                dir = d
                purge()
                log("RuntimeLog", "===== 应用启动，运行日志目录：${d.absolutePath} =====")
            } catch (_: Throwable) {
            }
        }
    }

    fun log(tag: String, message: String) = write("I", tag, message, null)

    fun warn(tag: String, message: String) = write("W", tag, message, null)

    fun error(tag: String, message: String, throwable: Throwable? = null) = write("E", tag, message, throwable)

    private fun write(level: String, tag: String, message: String, throwable: Throwable?) {
        synchronized(lock) {
            val d = dir ?: return
            try {
                val now = System.currentTimeMillis()
                val day = dayFormat.format(java.util.Date(now))
                val file = File(d, "log-$day.txt")
                val sb = StringBuilder()
                sb.append(timeFormat.format(java.util.Date(now)))
                    .append(" [").append(level).append("/").append(tag).append("] ")
                    // v126③：日志脱敏（对齐上游 log_redact.dart）——URL query 值打码，
                    // 防止网盘 token / API Key / Cookie 随导出的运行日志外泄。
                    .append(LogRedact.redactQueryValues(message)).append('\n')
                if (throwable != null) {
                    sb.append(errorChain(throwable)).append('\n')
                }
                file.appendText(sb.toString())
                // 跨天或周期性清理，保证 15 天保留策略。
                purge(now)
            } catch (_: Throwable) {
            }
        }
    }

    private fun errorChain(t: Throwable): String {
        val parts = mutableListOf<String>()
        var cur: Throwable? = t
        var hops = 0
        while (cur != null && hops++ < 8) {
            // v126③：异常 message 里的完整 URL（如 uri=https://x/?api_key=…）同样打码。
            val msg = cur.message?.let { LogRedact.redactQueryValues(it.replace('\n', ' ').trim()) }
            parts.add(cur.javaClass.name + if (msg.isNullOrEmpty()) "" else ": ${LogRedact.shorten(msg, 300)}")
            val stack = cur.stackTrace.firstOrNull()
            if (stack != null) parts.add("    at $stack")
            cur = cur.cause
        }
        return parts.joinToString("\n")
    }

    private fun purge(now: Long = System.currentTimeMillis()) {
        val d = dir ?: return
        try {
            val cutoff = now - RETENTION_DAYS * 24L * 60L * 60L * 1000L
            d.listFiles()?.forEach { file ->
                if (!file.name.startsWith("log-") || !file.name.endsWith(".txt")) return@forEach
                val datePart = file.name.removePrefix("log-").removeSuffix(".txt")
                val stamp = try { dayFormat.parse(datePart)?.time ?: Long.MAX_VALUE } catch (_: Throwable) { Long.MAX_VALUE }
                // 无法解析文件名的一律保留，避免误删。
                if (stamp != Long.MAX_VALUE && stamp < cutoff) {
                    file.setWritable(true)
                    runCatching { file.delete() }
                }
            }
        } catch (_: Throwable) {
        }
    }

    /** 返回按天倒序拼接的最近日志文本，供 UI 展示。 */
    fun readRecent(maxBytes: Int = 24000): String {
        val d = dir ?: return "（运行日志未初始化）"
        return synchronized(lock) {
            try {
                val files = d.listFiles()
                    ?.filter { it.name.startsWith("log-") && it.name.endsWith(".txt") }
                    ?.sortedByDescending { it.name }
                    ?: emptyList()
                val sb = StringBuilder()
                for (file in files) {
                    val remain = maxBytes - sb.length
                    if (remain <= 0) break
                    val header = "──────── ${file.name} ────────\n"
                    val body = try { file.readText(Charsets.UTF_8) } catch (_: Throwable) { "" }
                    if (header.length + body.length + 1 > remain) {
                        // v90 修复：单文件超过 maxBytes 时旧代码直接 break，sb 仍为空 →
                        // 页面显示"暂无运行日志"（但文件数=1），正是用户截图现象。
                        // 改为截断展示开头，保证只要有日志就一定显示内容。
                        val take = (remain - header.length - 8).coerceAtLeast(0)
                        sb.append(header).append(body.take(take))
                        sb.append("\n…（日志过长已截断，点「复制」获取完整内容）")
                        break
                    }
                    sb.append(header).append(body).append('\n')
                }
                if (sb.isEmpty()) "（暂无运行日志）" else sb.toString()
            } catch (e: Throwable) {
                "（读取运行日志失败：${e.message}）"
            }
        }
    }

    fun logFiles(): List<String> {
        val d = dir ?: return emptyList()
        return synchronized(lock) {
            runCatching {
                d.listFiles()?.filter { it.name.startsWith("log-") && it.name.endsWith(".txt") }
                    ?.sortedByDescending { it.name }?.map { it.name } ?: emptyList()
            }.getOrDefault(emptyList())
        }
    }

    /**
     * 把全部运行日志导出为公共 Downloads 目录下的 .log 文件。
     * Android 10+ 走 MediaStore（无需存储权限），低版本落公共 Download 目录。
     * 返回生成文件的显示路径，失败返回 null。导出全文，不受 UI 24KB 截断限制。
     */
    fun exportToDownloads(context: Context): String? = synchronized(lock) {
        try {
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(java.util.Date())
            val fileName = "MisaTV-运行日志-$stamp.log"
            val fullText = readAllTextLocked()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return@synchronized null
                context.contentResolver.openOutputStream(uri)?.use { it.write(fullText.toByteArray(Charsets.UTF_8)) }
                    ?: return@synchronized null
                "Download/$fileName"
            } else {
                @Suppress("DEPRECATION")
                val outDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!outDir.exists()) outDir.mkdirs()
                val file = File(outDir, fileName)
                file.writeText(fullText, Charsets.UTF_8)
                file.absolutePath
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * 供系统分享的最新日志文件：优先当前在写的（今天），否则按修改时间取最新。
     * 先 flush 一次确保落盘，再复制到 cacheDir/share/ 后返回——日志实际落点在不同
     * 设备可能是 filesDir 或外部 files，走 cache 复制不暴露真实路径给接收方。
     * 对齐上游 app_log_io._latestLogFile + 设置页「发送最新日志」。失败返回 null。
     */
    fun shareLatestLog(context: Context): File? = synchronized(lock) {
        try {
            val d = dir ?: return@synchronized null
            // flush：确保当前日志缓冲区落盘（appendText 已即时写，这里再补一行标记）。
            log("RuntimeLog", "===== 分享最新日志 =====")
            val today = File(d, "log-${dayFormat.format(java.util.Date())}.txt")
            val latest = if (today.exists() && today.length() > 0) {
                today
            } else {
                d.listFiles()
                    ?.filter { it.name.startsWith("log-") && it.name.endsWith(".txt") }
                    ?.maxByOrNull { it.lastModified() }
            } ?: return@synchronized null
            val outDir = File(context.applicationContext.cacheDir, "share")
            if (!outDir.exists()) outDir.mkdirs()
            val out = File(outDir, "MisaTV-${latest.name}")
            latest.copyTo(out, overwrite = true)
            out
        } catch (_: Throwable) {
            null
        }
    }

    /** 不加 maxBytes 截断的完整日志文本（供导出/复制），调用方需持 lock。 */
    private fun readAllTextLocked(): String {
        val d = dir ?: return ""
        val files = d.listFiles()
            ?.filter { it.name.startsWith("log-") && it.name.endsWith(".txt") }
            ?.sortedByDescending { it.name }
            ?: return ""
        val sb = StringBuilder()
        for (file in files) {
            sb.append("──────── ${file.name} ────────\n")
                .append(runCatching { file.readText(Charsets.UTF_8) }.getOrDefault(""))
                .append('\n')
        }
        return sb.toString()
    }

    fun clear() {
        val d = dir ?: return
        synchronized(lock) {
            runCatching {
                d.listFiles()?.forEach { file ->
                    if (file.name.startsWith("log-") && file.name.endsWith(".txt")) {
                        file.setWritable(true)
                        file.delete()
                    }
                }
            }
        }
    }
}
