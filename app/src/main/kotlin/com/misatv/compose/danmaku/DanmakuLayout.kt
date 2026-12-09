package com.misatv.compose.danmaku

import kotlin.math.max
import kotlin.math.min

/** 排轨结果（对齐上游 DanmakuSlot / DanmakuEntry）。 */
internal data class DanmakuSlot(
    val index: Int,
    val lane: Int,
    val start: Float,       // 秒
    val life: Float,        // 屏幕存活秒数
    val speed: Float,       // px/s，固定弹幕为 0
    val type: String,
)

/** 可用轨道数：区域高度按 regionRatio 缩放，每轨 = fontSize + 8。 */
fun danmakuLaneCount(height: Float, fontSize: Float, regionRatio: Float): Int {
    val laneHeight = fontSize + 8f
    if (laneHeight <= 0) return 1
    val ratio = regionRatio.coerceIn(0.1f, 1f)
    return max(1, min(240, (height * ratio / laneHeight).toInt()))
}

/**
 * 按时间轴给弹幕排轨：无空轨丢弃（不重叠）。滚动弹幕占轨时间 = 文字宽/速度 + 间距；
 * 顶部/底部固定 4 秒。对齐上游 scheduleDanmaku。
 */
fun scheduleDanmaku(
    items: List<DanmakuItem>,
    widths: List<Float>,
    width: Float,
    laneCount: Int,
    speed: Float,
    gap: Float = 24f,
    fixedLife: Float = 4f,
    fixedLanes: Int = 3,
): List<DanmakuSlot> {
    val lanes = max(1, min(240, laneCount))
    val pxPerSecond = speed.coerceIn(20f, 400f)
    val scrollFree = FloatArray(lanes) { Float.NEGATIVE_INFINITY }
    val topFree = FloatArray(lanes) { Float.NEGATIVE_INFINITY }
    val bottomFree = FloatArray(lanes) { Float.NEGATIVE_INFINITY }
    val order = items.indices.filter { it < widths.size }.sortedBy { items[it].time }
    val out = mutableListOf<DanmakuSlot>()
    val maxFixed = max(1, min(lanes, fixedLanes))

    for (index in order) {
        val item = items[index]
        if (item.text.isBlank()) continue
        val textWidth = widths[index]
        if (textWidth <= 0) continue
        if (item.type == "top" || item.type == "bottom") {
            val free = if (item.type == "top") topFree else bottomFree
            var lane = -1
            var best = Float.NEGATIVE_INFINITY
            for (i in 0 until maxFixed) {
                if (free[i] <= item.time && (lane < 0 || free[i] > best)) { best = free[i]; lane = i }
            }
            if (lane < 0) continue
            free[lane] = item.time + fixedLife
            out.add(DanmakuSlot(index, lane, item.time.toFloat(), fixedLife, 0f, item.type))
            continue
        }
        var lane = -1
        var best = Float.NEGATIVE_INFINITY
        for (i in 0 until lanes) {
            if (scrollFree[i] <= item.time && (lane < 0 || scrollFree[i] > best)) { best = scrollFree[i]; lane = i }
        }
        if (lane < 0) continue
        val life = (width + textWidth) / pxPerSecond
        scrollFree[lane] = item.time + (textWidth + gap) / pxPerSecond
        out.add(DanmakuSlot(index, lane, item.time.toFloat(), life, pxPerSecond, "scroll"))
    }
    return out
}

/** 稳定密度抽稀：按「时间+文本」哈希保留比例，拖动进度条后抽到的是同一批。 */
fun keepForDensity(item: DanmakuItem, density: Float): Boolean {
    if (density >= 0.999f) return true
    val bucket = kotlin.math.abs((item.time.toBits() xor item.text.hashCode().toLong()).toInt()) % 1000
    return bucket < (density * 1000).toInt()
}
