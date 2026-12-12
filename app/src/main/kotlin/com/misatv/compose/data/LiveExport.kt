package com.misatv.compose.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 直播源导出（逐函数移植上游 `services/live/live_export.dart`，纯本地，不发请求）。
 *
 * 把已解析的频道列表按 group 分组输出成：
 *   - TXT（`分组,#genre#` + `名称,url`，能被 TxtSubscribe 再解析回来）；
 *   - M3U（标准 #EXTM3U，保留 tvg-id/tvg-name/tvg-logo/group-title）。
 */
object LiveExport {
    private const val EOL = "\r\n"

    /** 扁平频道列表按 group（形如「线路 · 分组」）分组后的渲染 —— TXT 口径。 */
    fun renderTxt(channels: List<LiveChannel>): String {
        val lines = mutableListOf<String>()
        for ((group, chans) in channels.groupBy { it.group }) {
            val withUrl = chans.filter { it.url.isNotBlank() }
            if (withUrl.isEmpty()) continue
            lines.add("$group,#genre#")
            for (ch in withUrl) {
                // 每条 url 单独一行（上游 group.channels 的 urls 展开）
                lines.add("${ch.name},${ch.url}")
            }
        }
        return if (lines.isEmpty()) "" else lines.joinToString(EOL) + EOL
    }

    /** M3U 口径（保留 tvg 元数据）。 */
    fun renderM3u(channels: List<LiveChannel>): String {
        val lines = mutableListOf("#EXTM3U")
        for ((group, chans) in channels.groupBy { it.group }) {
            val withUrl = chans.filter { it.url.isNotBlank() }
            if (withUrl.isEmpty()) continue
            for (ch in withUrl) {
                val attrs = listOf(
                    "tvg-id=\"${ch.tvgId}\"",
                    "tvg-name=\"${ch.tvgNameForExport()}\"",
                    "tvg-logo=\"${ch.logo}\"",
                    "group-title=\"$group\"",
                ).joinToString(" ")
                lines.add("#EXTINF:-1 $attrs,${ch.name}")
                lines.add(ch.url)
            }
        }
        return if (lines.size <= 1) "" else lines.joinToString(EOL) + EOL
    }

    private fun LiveChannel.tvgNameForExport(): String =
        if (tvgId.isNotBlank()) tvgId else name

    /** 导出文件名：去掉 Windows 不允许的字符，带日期。 */
    fun suggestedName(liveName: String, ext: String): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val cleaned = "${liveName}_$stamp".replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
        return "${if (cleaned.isEmpty()) "live" else cleaned}.$ext"
    }

    /** 把文本写到 Downloads（自定义文件名与 MIME），返回展示用路径，失败返回 null。 */
    fun writeTextToDownloads(context: Context, text: String, fileName: String, mime: String): String? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
                context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) } ?: return null
                "Download/$fileName"
            } else {
                @Suppress("DEPRECATION")
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!dir.exists()) dir.mkdirs()
                val file = File(dir, fileName)
                file.writeText(text, Charsets.UTF_8)
                file.absolutePath
            }
        } catch (_: Throwable) {
            null
        }
    }
}
