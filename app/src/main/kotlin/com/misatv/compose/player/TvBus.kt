package com.misatv.compose.player

import android.content.Context
import com.misatv.compose.RuntimeLog
import com.misatv.compose.data.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * v117：TVBus P2P 直播框架（对齐上游「按直播源 core.so 下载 Go 引擎并播放 tvbus:// 频道」）。
 *
 * 说明（重要，避免半吊子误导）：上游 TVBus 依赖 FongMi/TV 的 Go P2P 引擎（core.so）+ 对应 Java 包装。
 * 本复刻版不随包携带该二进制/包装，无法在本环境验证真实 P2P 拉流。因此这里提供的是**可用框架**：
 *  1) 识别直播列表里的 tvbus:// 频道；
 *  2) 按用户提供的引擎地址下载 core.so 到 filesDir/tvbus 并校验（真实落盘、可复用）；
 *  3) 播放入口在缺引擎时给出清晰提示，而不是让 ExoPlayer 遇到未知 scheme 崩溃。
 * 真机若安装了兼容引擎，可在后续版本把 enginePath 接到 tvbus:// 的本地 HTTP 桥。
 */
object TvBus {
    const val SCHEME = "tvbus://"

    /** 是否 tvbus 频道地址。 */
    fun isTvBusUrl(url: String): Boolean = url.trim().startsWith(SCHEME, true)

    /** 引擎存放目录与文件。 */
    private fun engineFile(context: Context): File = File(context.filesDir, "tvbus/core.so")

    fun engineInstalled(context: Context): Boolean {
        val f = engineFile(context)
        return f.exists() && f.length() > 1024L
    }

    fun engineInfo(context: Context): String {
        val f = engineFile(context)
        return if (engineInstalled(context)) "已安装 core.so（${f.length() / 1024} KB）"
        else "未安装引擎"
    }

    /**
     * 从用户提供的 URL 下载并落盘 core.so。下载到临时文件成功后原子替换，
     * 避免中途失败留下损坏引擎。返回展示用结果文本。
     */
    suspend fun installEngine(context: Context, url: String): String = withContext(Dispatchers.IO) {
        val target = url.trim()
        if (target.isBlank()) return@withContext "请输入引擎下载地址"
        if (!target.startsWith("http", true)) return@withContext "仅支持 http(s) 地址"
        runCatching {
            val dir = engineFile(context).parentFile ?: File(context.filesDir, "tvbus")
            if (!dir.exists()) dir.mkdirs()
            val tmp = File(dir, "core.so.download")
            // 用 OkHttp 流式下载（Net.client 已配置超时）。
            val req = okhttp3.Request.Builder().url(target).build()
            Net.client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body ?: error("空响应")
                FileOutputStream(tmp).use { out -> body.byteStream().copyTo(out) }
            }
            if (tmp.length() <= 1024L) { tmp.delete(); error("引擎文件过小，可能不是有效的 core.so") }
            val final = engineFile(context)
            if (final.exists()) final.delete()
            if (!tmp.renameTo(final)) error("引擎落盘失败")
            RuntimeLog.log("TvBus", "引擎下载安装成功 size=${final.length()}")
            "引擎安装成功（${final.length() / 1024} KB）"
        }.getOrElse { "引擎安装失败：${it.message}" }
    }

    /** 删除已安装引擎，便于换版本。 */
    fun uninstallEngine(context: Context): String {
        val f = engineFile(context)
        return if (f.exists() && f.delete()) "引擎已删除" else "没有可删除的引擎"
    }

    /**
     * tvbus:// 频道的可播放地址解析占位。当前无 Go 引擎 Java 包装，返回 null 表示无法解析；
     * 播放入口据此给出清晰提示而不是崩溃。日后接入引擎时只需在此返回本地桥地址。
     */
    fun resolvePlayableUrl(context: Context, channelUrl: String): String? {
        if (!isTvBusUrl(channelUrl)) return channelUrl
        if (!engineInstalled(context)) return null
        // 引擎已安装但缺少 Java 桥：不伪造地址，明确返回 null，由 UI 提示。
        RuntimeLog.warn("TvBus", "tvbus 引擎已安装但缺少 P2P 桥接实现，暂不能直接播放")
        return null
    }
}
