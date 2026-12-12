package com.misatv.compose.player

/**
 * 播放器实时网速平滑器（对齐上游 services/player/network_speed_smoother.dart）。
 *
 * 背景：ExoPlayer 的 onBandwidthEstimate 是短窗口带宽估计，关键帧突发时会瞬间冲高，
 * 直接展示就是「网速乱跳 + 4000M/s」。这里用最近几次采样的中位数过滤单次尖峰，
 * 再做指数平滑（上升慢、下降稍快）。
 *
 * 单位：bits/s（与上游一致），展示层自行换算成 MB/s。
 */
class NetworkSpeedSmoother {
    private val window = 7
    private val minSamples = 3
    private val maxBits = 1000L * 1000 * 1000
    private val outlierRatio = 4
    private val outlierDelta = 50L * 1000 * 1000

    private val samples = ArrayDeque<Long>()
    @Volatile
    var value: Long = 0L
        private set

    fun reset() {
        samples.clear()
        value = 0L
    }

    fun add(bits: Long) {
        if (bits <= 0) {
            reset()
            return
        }
        val sample = bits.coerceIn(0, maxBits)
        samples.addLast(sample)
        while (samples.size > window) samples.removeFirst()
        if (samples.size < minSamples) {
            value = 0L
            return
        }
        val sorted = samples.sorted()
        val median = sorted[sorted.size / 2]
        var target = sample
        if (sample > median * outlierRatio && sample - median > outlierDelta) {
            target = median
        }
        if (value <= 0) {
            value = sorted.first()
            return
        }
        val alpha = if (target > value) 0.22 else 0.45
        value = (value + (target - value) * alpha).toLong()
    }
}
