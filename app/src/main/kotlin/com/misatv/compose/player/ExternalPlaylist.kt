package com.misatv.compose.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import com.misatv.compose.RuntimeLog
import com.misatv.compose.data.Episode
import java.io.File

/**
 * 外部播放器选集列表（对齐上游 cast_part.dart 的 _externalPlaylistPath / _showExternalPlayers）。
 *
 * 上游把多集生成带 #EXTINF 标题的 m3u 交给外部播放器，一次把整部剧交给 VLC/mpv/MX。
 * 复刻版：把「当前集已解析直链 + 其余 http 直链集」写成 m3u 到 cacheDir，经 FileProvider
 * 分享给系统播放器；请求头无法经 m3u 传递（外部播放器协议所限），带鉴权直链可能仍需用户
 * 在播放器里另行配置。单集或无直链时回退为单地址分享。
 */
object ExternalPlaylist {
    private fun cacheFile(context: Context): File = File(context.cacheDir, "share/external_playlist.m3u8")

    /** 生成 m3u；返回 null 表示没有可写条目。 */
    private fun build(
        context: Context,
        title: String,
        episodes: List<Episode>,
        currentUrl: String = "",
    ): File? {
        val usable = episodes.mapIndexed { i, ep ->
            val url = if (ep.url == currentUrl && currentUrl.startsWith("http")) currentUrl else ep.url
            i to url
        }.filter { (_, url) -> url.startsWith("http") }
        if (usable.isEmpty()) return null
        val sb = StringBuilder("#EXTM3U\n#PLAYLIST:${escape(title)}\n")
        usable.forEach { (i, url) ->
            val ep = episodes[i]
            val name = ep.name.ifBlank { "第 ${i + 1} 集" }
            sb.append("#EXTINF:-1,${escape(name)}\n").append(url).append('\n')
        }
        val f = cacheFile(context)
        f.parentFile?.mkdirs()
        f.writeText(sb.toString(), Charsets.UTF_8)
        RuntimeLog.log("ExternalPlaylist", "生成选集 m3u：${usable.size} 条 -> ${f.path}")
        return f
    }

    private fun escape(s: String) = s.replace("\r", " ").replace("\n", " ")

    /**
     * 用外部播放器打开。多集优先生成 m3u，单集/失败回退单地址。
     * @param headers 当前集直链请求头（单地址时透传；m3u 模式无法逐条透传）。
     */
    fun open(
        context: Context,
        title: String,
        episodes: List<Episode>,
        currentUrl: String,
        headers: Map<String, String>,
    ) {
        if (currentUrl.isBlank() && episodes.none { it.url.startsWith("http") }) {
            Toast.makeText(context, "暂无已解析的播放地址", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val m3u = if (episodes.size > 1) build(context, title, episodes, currentUrl) else null
            val (uri, type) = if (m3u != null) {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", m3u) to "application/vnd.apple.mpegurl"
            } else {
                val url = currentUrl.ifBlank { episodes.first { it.url.startsWith("http") }.url }
                Uri.parse(url) to "video/*"
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, type)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (m3u == null && headers.isNotEmpty()) putExtra("headers", java.util.HashMap(headers))
            }
            context.startActivity(Intent.createChooser(intent, "选择外部播放器"))
        } catch (e: Throwable) {
            RuntimeLog.warn("ExternalPlaylist", "打开外部播放器失败：${e.message}")
            Toast.makeText(context, "没有可用的外部播放器：${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}
