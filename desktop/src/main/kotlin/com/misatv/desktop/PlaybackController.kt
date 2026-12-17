package com.misatv.desktop

import java.util.concurrent.atomic.AtomicBoolean

/**
 * 播放器控制门面（v29：内核为 VLCJ，对齐上游桌面 fvp/libmdk）。
 *
 * 历史：v22~v28 这里曾是 mpv 命名管道 JSON IPC；mpv 的 heavyweight HWND 遮挡 Compose
 * 控件，必须拆独立悬浮窗口，且同步 IPC 查询曾阻塞主线程导致「卡死关不掉」。
 * v29 起彻底移除 mpv：VLCJ CallbackVideoSurface 把视频帧画进 Compose Canvas，
 * 控制层直接叠加，没有外部进程、命名管道、HWND 或悬浮窗口。
 */
class PlaybackController private constructor(private val vlc: VlcPlayer) {

    companion object {
        @Volatile
        var current: PlaybackController? = null
            private set

        /** 兼容旧调用点：仅用作会话标识，不再是管道名。 */
        fun newSessionId(): String = "vlc-" + System.nanoTime().toString(36)

        /** 用一个新 VLC 会话创建门面。 */
        fun attach(sessionId: String): PlaybackController =
            PlaybackController(VlcPlayer()).also { current = it }
    }

    private val connectedFlag = AtomicBoolean(false)

    fun isConnected(): Boolean = connectedFlag.get()

    /** VLC 没有管道连接阶段，创建即就绪。 */
    fun connect(timeoutMs: Long = 15_000) { connectedFlag.set(true) }

    /** 兼容旧调用点：帧回调由 VLCJ 内部线程管理。 */
    fun startReader() { connectedFlag.set(true) }

    fun play(url: String, headers: Map<String, String> = emptyMap()): Boolean {
        val ok = vlc.play(url, headers)
        connectedFlag.set(ok)
        return ok
    }

    /** 兼容旧调用点：VLCJ 直接方法调用，无需 IPC 命令。 */
    fun send(vararg args: Any?) { /* no-op */ }

    fun togglePause() = vlc.setPause(!vlc.paused())

    fun subAdd(path: String): Boolean = vlc.subAdd(path)
    fun subDisable() = vlc.subDisable()

    fun seek(seconds: Double, absolute: Boolean = true) = vlc.seek(seconds, absolute)
    fun seekBy(seconds: Double) = vlc.seekBy(seconds)

    fun setVolume(volume: Int) = vlc.setVolume(volume)
    fun volume(): Int = vlc.volume()

    fun timePos(): Double = vlc.timePos()
    fun duration(): Double = vlc.duration()
    fun paused(): Boolean = vlc.paused()

    fun setSpeed(rate: Double) = vlc.setSpeed(rate)
    fun speed(): Double = vlc.speed()

    fun setAspect(aspect: String) = vlc.setAspect(aspect)

    fun audioTracks(): List<Pair<Int, String>> = vlc.audioTracks()
    fun selectAudioTrack(id: Int) = vlc.selectAudioTrack(id)
    fun audioTrackId(): Int = vlc.audioTrackId()

    fun pauseForSleep() = vlc.pauseForSleep()
    fun screenshot() = vlc.screenshot()

    fun close() {
        vlc.close()
        connectedFlag.set(false)
        if (current === this) current = null
    }
}
