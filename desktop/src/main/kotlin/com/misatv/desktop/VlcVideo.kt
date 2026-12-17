package com.misatv.desktop

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.TrackDescription
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallbackAdapter
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.RenderCallbackAdapter
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * VLC 纹理播放器内核（对齐上游桌面 fvp/libmdk：视频帧直接进应用画布，控件可叠加）。
 *
 * 上游 MisaTV 桌面用 video_player + fvp（FFmpeg/libmdk）把视频作为 Flutter texture 嵌入，
 * 控制层直接叠在画面上。Compose Desktop 没有 texture 机制，VLCJ 的 CallbackVideoSurface
 * 是等价手段：每帧解码成 RV32(BGRA) 像素数组，我们写入 BufferedImage 再转 Compose
 * ImageBitmap 画到 Canvas —— 全程在 Skia 层，没有 heavyweight HWND，所以顶栏/圆钮/底栏
 * 可以直接叠加，不再需要独立悬浮窗口 + 命名管道 IPC（v22~v28 的老架构）。
 */
object VlcVideo {
    /** 帧缓存：播放器回调写这里，Compose Canvas 读这里。 */
    val frame = AtomicReference<ImageBitmap?>(null)

    /** 当前画面尺寸（变化时节流重建 ImageBitmap）。 */
    @Volatile var width: Int = 0
    @Volatile var height: Int = 0

    /** 帧序号，Compose 侧据此判断是否有新帧。 */
    @Volatile var frameSeq: Long = 0

    /** 「填充」画面比例；false 为等比 contain（对齐上游 fit=contain）。 */
    @Volatile var fill: Boolean = false

    /** 是否已成功起播。 */
    @Volatile var playing: Boolean = false

    /** 最近一次错误，UI 可显示。 */
    @Volatile var lastError: String = ""

    @Volatile private var factory: MediaPlayerFactory? = null

    /**
     * 指定 libVLC 搜索路径。必须在创建 factory 前调用。
     * 便携包把 libvlc.dll/libvlccore.dll/plugins 放在 exe 同级 vlc/ 下。
     */
    fun configureNativePath(dir: String? = null) {
        val candidates = mutableListOf<String>()
        if (!dir.isNullOrBlank()) candidates += dir
        val base = File(System.getProperty("user.dir") ?: ".")
        candidates += File(base, "vlc").absolutePath
        candidates += File(File(base, "app"), "vlc").absolutePath
        candidates += base.absolutePath
        val libName = if (System.getProperty("os.name").lowercase().contains("windows")) {
            "libvlc.dll"
        } else {
            "libvlc.so"
        }
        val found = candidates.firstOrNull { File(it, libName).isFile }
        if (found != null) {
            System.setProperty("jna.library.path", found)
            // 内置 libVLC 优先，避免系统里别的 VLC 版本导致 ABI 不匹配。
            System.setProperty("jna.nosys", "true")
            DesktopLog.log("VlcVideo", "libVLC 路径: $found")
        } else {
            DesktopLog.warn("VlcVideo", "未找到内置 $libName，将尝试系统 VLC")
        }
    }

    /** 单例 factory（复用，避免反复创建/销毁导致 native 崩溃）。 */
    @Synchronized
    fun factory(): MediaPlayerFactory {
        factory?.let { return it }
        val args = arrayOf(
            "--no-video-title-show",
            "--no-qt-privacy-ask",
            "--no-media-library",
            "--no-plugins-cache",
            "--verbose=0",
        )
        val f = try {
            MediaPlayerFactory(*args)
        } catch (e: Throwable) {
            lastError = "libVLC 初始化失败: ${e.message}"
            DesktopLog.warn("VlcVideo", lastError)
            throw e
        }
        factory = f
        DesktopLog.log("VlcVideo", "libVLC 已加载: ${f.nativeLibraryPath() ?: "系统发现"}")
        return f
    }

    /** 应用退出时释放 native 资源。 */
    @Synchronized
    fun dispose() {
        runCatching { factory?.release() }
        factory = null
    }
}

/**
 * 单个 VLC 播放会话。一集/一个频道一个实例；换集时旧的 close()，新的 play()。
 */
class VlcPlayer {
    private val mp: EmbeddedMediaPlayer
    private val attached = AtomicBoolean(false)

    // RV32 是 24-bit BGR + 8-bit padding（小端 int 为 0xAARRGGBB），用 TYPE_INT_ARGB 承接后补 alpha。
    private var image: BufferedImage? = null
    private var imgW = 0
    private var imgH = 0

    private val callback = object : RenderCallbackAdapter() {
        override fun onDisplay(mediaPlayer: MediaPlayer?, buffer: IntArray?) {
            if (buffer == null) return
            val w = VlcVideo.width
            val h = VlcVideo.height
            if (w <= 0 || h <= 0) return
            try {
                ensureImage(w, h)
                val target = image ?: return
                val dst = (target.raster.dataBuffer as DataBufferInt).data
                val n = minOf(buffer.size, dst.size)
                for (i in 0 until n) {
                    // RV32 的第 4 字节是 padding，可能不是 0xFF；强制不透明否则 Skia 会画成全透明。
                    dst[i] = buffer[i] or (0xFF shl 24)
                }
                VlcVideo.frame.set(target.toComposeImageBitmap())
                VlcVideo.frameSeq += 1
            } catch (e: Throwable) {
                // 回调在 native 线程，绝不能让异常抛回 VLC。
                if (VlcVideo.frameSeq % 120 == 0L) {
                    DesktopLog.warn("VlcVideo", "帧拷贝异常: ${e.message}")
                }
            }
        }
    }

    private val bufferFormat = object : BufferFormatCallbackAdapter() {
        override fun getBufferFormat(sourceWidth: Int, sourceHeight: Int): BufferFormat {
            var w = sourceWidth.coerceAtLeast(2)
            var h = sourceHeight.coerceAtLeast(2)
            // 偶数对齐，避免某些解码器对奇数宽高报错。
            if (w % 2 != 0) w -= 1
            if (h % 2 != 0) h -= 1
            VlcVideo.width = w
            VlcVideo.height = h
            callback.setBuffer(IntArray(w * h))
            return RV32BufferFormat(w, h)
        }
    }

    init {
        val f = VlcVideo.factory()
        mp = f.mediaPlayers().newEmbeddedMediaPlayer()
        val surface = f.videoSurfaces().newVideoSurface(bufferFormat, callback, true)
        mp.videoSurface().set(surface)
        DesktopLog.log("VlcVideo", "播放器实例就绪")
    }

    private fun ensureImage(w: Int, h: Int) {
        if (image == null || imgW != w || imgH != h) {
            image = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
            imgW = w; imgH = h
            DesktopLog.log("VlcVideo", "视频缓冲 ${w}x${h}")
        }
    }

    /** 开始播放。headers 作为 VLC media options 传入。 */
    fun play(url: String, headers: Map<String, String> = emptyMap()): Boolean {
        val options = mutableListOf<String>()
        headers.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) options.add(":http-header=${k}: ${v}")
        }
        headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.let {
            if (it.value.isNotBlank()) options.add(":user-agent=${it.value}")
        }
        headers.entries.firstOrNull { it.key.equals("Referer", true) }?.let {
            if (it.value.isNotBlank()) options.add(":http-referrer=${it.value}")
        }
        VlcVideo.lastError = ""
        VlcVideo.fill = false
        VlcVideo.frame.set(null)
        VlcVideo.frameSeq += 1
        val ok = try {
            mp.media().play(url, *options.toTypedArray())
        } catch (e: Throwable) {
            VlcVideo.lastError = "起播异常: ${e.message}"
            DesktopLog.warn("VlcVideo", VlcVideo.lastError)
            false
        }
        VlcVideo.playing = ok
        attached.set(ok)
        DesktopLog.log("VlcVideo", "play($url) -> $ok")
        return ok
    }

    fun isConnected(): Boolean = attached.get()
    fun timePos(): Double = runCatching { mp.status().time() / 1000.0 }.getOrDefault(0.0)
    fun duration(): Double = runCatching { mp.status().length() / 1000.0 }.getOrDefault(0.0)
    fun paused(): Boolean = runCatching { !mp.status().isPlaying }.getOrDefault(true)
    fun volume(): Int = runCatching { mp.audio().volume().coerceIn(0, 100) }.getOrDefault(100)

    fun setPause(v: Boolean) = runCatching { mp.controls().setPause(v) }
    fun togglePause() = runCatching { mp.controls().pause() }

    fun seek(seconds: Double, absolute: Boolean = true) {
        runCatching {
            if (absolute) mp.controls().setTime((seconds * 1000).toLong())
            else mp.controls().skipTime((seconds * 1000).toLong())
        }
    }
    fun seekBy(seconds: Double) = seek(seconds, false)

    fun setVolume(v: Int) = runCatching { mp.audio().setVolume(v.coerceIn(0, 200)) }
    fun setSpeed(rate: Double) = runCatching { mp.controls().setRate(rate.toFloat()) }
    fun speed(): Double = runCatching { mp.status().rate().toDouble() }.getOrDefault(1.0)
        .let { if (it <= 0.0) 1.0 else it }
    fun pauseForSleep() = setPause(true)

    /** 音轨列表：使用 VLCJ 返回的真实 track id（不保证从 0 连续）。 */
    @Suppress("UNCHECKED_CAST")
    fun audioTracks(): List<Pair<Int, String>> = runCatching {
        val raw = mp.audio().trackDescriptions() as? List<TrackDescription> ?: emptyList()
        raw.map { it.id() to it.description() }
    }.getOrDefault(emptyList())

    fun audioTrackId(): Int = runCatching { mp.audio().track() }.getOrDefault(0)
    fun selectAudioTrack(id: Int) = runCatching { mp.audio().setTrack(id) }

    /** 外挂字幕：VLC 的 setSubTitleFile 内部就是 addSlave(SUBTITLE) + 自动选中。 */
    fun subAdd(path: String): Boolean = runCatching {
        mp.subpictures().setSubTitleFile(path)
    }.getOrDefault(false)

    fun subDisable() = runCatching { mp.subpictures().setTrack(-1) }

    fun screenshot() {
        runCatching {
            val dir = File(DesktopPaths.root(), "screenshots")
            if (!dir.exists()) dir.mkdirs()
            mp.snapshots().setSnapshotDirectory(dir.absolutePath)
            if (mp.snapshots().save()) {
                DesktopLog.log("VlcVideo", "截图已保存到 ${dir.absolutePath}")
            } else {
                DesktopLog.warn("VlcVideo", "截图失败：当前流不支持快照")
            }
        }.onFailure { DesktopLog.warn("VlcVideo", "截图异常: ${it.message}") }
    }

    @Suppress("NULLABILITY_MISMATCH_BASED_ON_JAVA_ANNOTATIONS")
    fun setAspect(aspect: String) {
        // auto/fill 都恢复源比例；fill 由 Compose Canvas 用 cover 模式实现。
        VlcVideo.fill = aspect == "fill"
        runCatching {
            mp.video().setAspectRatio(if (aspect == "auto" || aspect == "fill") null else aspect)
        }
    }

    /** 兼容旧调用点：VLCJ 直接方法调用，无需 IPC 命令。 */
    fun send(vararg args: Any?) { /* no-op */ }

    fun close() {
        attached.set(false)
        runCatching { mp.controls().stop() }
        runCatching { mp.release() }
        VlcVideo.playing = false
        VlcVideo.frame.set(null)
        VlcVideo.frameSeq += 1
        DesktopLog.log("VlcVideo", "播放器已关闭")
    }
}
