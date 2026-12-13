package com.misatv.compose.player

/**
 * v136：播放下行速率计量（对齐上游 services/relay/play_speed_meter.dart）。
 *
 * 用「实际转发给播放器的字节数」算实时速率，而不是容器里写的标称码率
 * （Remux/WEB 源 bitRate 常为 0，或拖动/缓冲时不变化，看起来像卡住）。
 * 本地没有中继，改在 DataSource 读字节处累加；语义与上游一致。
 */
class PlaySpeedMeter {
    private var totalBytesValue: Long = 0L
    private var sampleTotal: Long = 0L
    private var watchStartMs: Long = System.currentTimeMillis()
    private var bytesPerSecondValue: Double = 0.0

    companion object {
        private const val MIN_WINDOW_MS = 300L
        private const val STALE_MS = 3000L

        val instance = PlaySpeedMeter()
    }

    /** 累计字节（只增）。 */
    val totalBytes: Long get() = totalBytesValue

    /** 转发一个分片时调用。 */
    @Synchronized
    fun add(bytes: Long) {
        if (bytes <= 0) return
        totalBytesValue += bytes
    }

    /** 播放器换了地址（切集/换线路）：累计值归零。 */
    @Synchronized
    fun reset() {
        totalBytesValue = 0L
        sampleTotal = 0L
        bytesPerSecondValue = 0.0
        watchStartMs = System.currentTimeMillis()
    }

    /** 当前速率（字节/秒）；没有流量或已停止返回 0。 */
    @get:Synchronized
    val bytesPerSecond: Double
        get() {
            val elapsed = System.currentTimeMillis() - watchStartMs
            if (elapsed < MIN_WINDOW_MS) return bytesPerSecondValue
            val delta = totalBytesValue - sampleTotal
            if (delta <= 0) {
                if (elapsed >= STALE_MS) bytesPerSecondValue = 0.0
                return bytesPerSecondValue
            }
            bytesPerSecondValue = delta.toDouble() * 1000.0 / elapsed.toDouble()
            sampleTotal = totalBytesValue
            watchStartMs = System.currentTimeMillis()
            return bytesPerSecondValue
        }

    /** 是否还在流动。 */
    val flowing: Boolean get() = bytesPerSecond > 0.0

    /** 上屏文案。 */
    val text: String
        get() {
            val v = bytesPerSecond
            if (v <= 0) return ""
            return when {
                v >= 1024 * 1024 -> "%.1f MB/s".format(v / (1024 * 1024))
                v >= 1024 -> "${(v / 1024).toLong()} KB/s"
                else -> "${v.toLong()} B/s"
            }
        }
}

/** 便捷访问全局单例。 */
val playSpeedMeter: PlaySpeedMeter get() = PlaySpeedMeter.instance
