package com.misatv.compose.player

/**
 * 网盘直链持续低速时是否切换取流（对齐上游 services/player/drive_slow_switch.dart）。
 *
 * 背景：夸克/UC/百度直链即使能初始化，也可能长期只有 1~2 MB/s，大 mkv 一直缓冲。
 * 上游切到壳内 serve host 的 /chunk（另一条取流路径）。Android 端加固壳是进程内
 * classloader、无独立 serve host，等价做法是「重新取链」（replayViaServe 的 re-call
 * 语义）——重新调用 playerContent，壳可能返回自己的 /proxy 回放地址。

 * 本类只做判定（纯逻辑，便于推理），真正换路由播放器看门狗完成。
 */
object DriveSlowSwitch {
    /** 起播/首次 seek 的宽限期，期间不采样。 */
    const val WARMUP_MS = 8_000L
    /** 采样间隔。 */
    const val SAMPLE_INTERVAL_MS = 2_000L
    /** 至少累计样本数（宽限期后 8 秒）。 */
    const val MIN_SAMPLES = 4
    /** 其中至少多少个处于 buffering。 */
    const val MIN_STALL_SAMPLES = 3
    /** 其中至少多少个低于低速阈值。 */
    const val MIN_LOW_SPEED_SAMPLES = 3
    /** 低于该速率视为低速（2.5 MB/s）。 */
    const val LOW_SPEED_BYTES_PER_SEC = 2_500_000L

    data class Sample(val samples: Int, val stallSamples: Int, val lowSpeedSamples: Int)

    /**
     * 是否满足换路条件。
     * [isDriveCdn] 目标是网盘 CDN 直链；[isJarSpider] 站点是加固壳（只有它有回放/分片能力）；
     * [alreadyRetried] 本集已换过路（避免循环）。
     */
    fun shouldSwitch(
        s: Sample,
        isDriveCdn: Boolean,
        isJarSpider: Boolean,
        alreadyRetried: Boolean,
    ): Boolean {
        if (!isDriveCdn || !isJarSpider || alreadyRetried) return false
        return s.samples >= MIN_SAMPLES &&
            s.stallSamples >= MIN_STALL_SAMPLES &&
            s.lowSpeedSamples >= MIN_LOW_SPEED_SAMPLES
    }

    /**
     * 网盘 CDN 直链识别（对齐上游 PlayPageUnwrap.isRangeThrottledDriveCdn 的域名口径）。
     * 只认这些域名的 http(s) 直链；127.0.0.1 回放地址不算。
     */
    fun isDriveCdn(url: String): Boolean {
        if (!url.startsWith("http", ignoreCase = true)) return false
        if (url.contains("127.0.0.1") || url.contains("localhost")) return false
        val low = url.lowercase()
        return listOf(
            "quark.cn", "uc.cn", "aliyuncs.com", "aliyun.com",
            "baidu.com", "baidupcs.com", "pan.baidu",
            "115.com", "115cdn.com", "anxia.com",
            "xunlei.com", "lixian", "sandai.net",
        ).any { low.contains(it) }
    }
}
