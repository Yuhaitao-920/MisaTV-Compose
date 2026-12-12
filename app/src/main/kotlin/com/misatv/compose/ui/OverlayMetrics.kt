package com.misatv.compose.ui

/**
 * 播放器「详情」悬浮指标定义（对齐上游 models/user_data.dart 的
 * kPlayerOverlayMetrics / kDefaultPlayerOverlayMetrics / player_overlay_settings.dart）。
 *
 * corner: tl=左上 tr=右上 bl=左下 br=右下
 */
object OverlayMetrics {
    data class Metric(val id: String, val label: String, val corner: String)

    val all = listOf(
        Metric("title", "剧名", "tl"),
        Metric("episode", "集数", "tl"),
        Metric("resolution", "分辨率", "tl"),
        Metric("fps", "帧率", "tl"),
        Metric("codec", "视频编码", "tl"),
        Metric("format", "容器格式", "tl"),
        Metric("source", "来源站点", "tl"),
        Metric("line", "线路", "tl"),
        Metric("clock", "当前时间", "tr"),
        Metric("progress", "播放进度", "bl"),
        Metric("remaining", "剩余时间", "bl"),
        Metric("net", "实时网速", "br"),
        Metric("buffer", "缓冲时长", "br"),
        Metric("audio", "音频编码", "br"),
        Metric("volume", "音量", "br"),
        Metric("rate", "播放倍速", "br"),
    )

    /** 默认开启集合（对齐上游 kDefaultPlayerOverlayMetrics），但补上本地已有的 source/line/remaining。 */
    val defaultIds = setOf(
        "title", "episode", "resolution", "source", "line",
        "clock", "progress", "remaining", "buffer",
    )

    val corners = listOf("tl" to "左上角", "tr" to "右上角", "bl" to "左下角", "br" to "右下角")

    fun parse(saved: String): Set<String> =
        saved.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            .ifEmpty { defaultIds }
}
