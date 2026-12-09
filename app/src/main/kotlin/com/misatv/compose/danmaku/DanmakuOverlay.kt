package com.misatv.compose.danmaku

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.isActive
import kotlin.math.abs

/**
 * 弹幕层：Canvas 预排版绘制 + 独立平滑时钟（不依赖播放器低频 position 回调）。
 * 对齐上游 danmaku_overlay.dart：按时间轴排轨、无空轨丢弃、倍速前进、稳定密度抽稀。
 *
 * @param items 已解析的弹幕条目
 * @param positionMs 播放器当前进度（毫秒），作为时钟基准；变化时重置基准
 * @param playing 是否播放（暂停时时钟停止）
 * @param rate 播放倍速
 * @param settings 显示设置
 */
@Composable
fun DanmakuOverlay(
    items: List<DanmakuItem>,
    positionMs: Long,
    playing: Boolean,
    rate: Float,
    settings: DanmakuSettings,
    modifier: Modifier = Modifier,
) {
    if (!settings.enabled || items.isEmpty()) return

    val measurer = rememberTextMeasurer()
    // 平滑时钟（秒）：以播放器 position 为基准，用系统时间推进，避免 position 低频导致跳动。
    var clockSec by remember { mutableFloatStateOf(positionMs / 1000f) }
    LaunchedEffect(positionMs, playing, rate) {
        var base = positionMs / 1000f
        var baseWall = System.currentTimeMillis()
        val r = rate.coerceIn(0.25f, 4f)
        while (isActive) {
            if (playing) {
                val elapsed = (System.currentTimeMillis() - baseWall) / 1000f
                clockSec = base + elapsed * r
            } else {
                base = positionMs / 1000f
                baseWall = System.currentTimeMillis()
                clockSec = base
            }
            kotlinx.coroutines.delay(16L)
        }
    }

    Canvas(modifier = modifier) {
        drawDanmakuFrame(
            items = items,
            settings = settings,
            measurer = measurer,
            density = this,
            clockSec = clockSec,
            rate = rate,
        )
    }
}

private fun colorOf(raw: String): Color {
    val hex = raw.trim().trimStart('#')
    if (hex.length != 6) return Color.White
    val value = runCatching { hex.toLong(16) }.getOrNull() ?: return Color.White
    return Color(0xFF000000L or (value and 0xFFFFFFL))
}

private fun DrawScope.drawDanmakuFrame(
    items: List<DanmakuItem>,
    settings: DanmakuSettings,
    measurer: TextMeasurer,
    density: Density,
    clockSec: Float,
    rate: Float,
) {
    val width = size.width
    val regionHeight = size.height * settings.regionRatio.coerceIn(0.1f, 1f)
    val fontSizePx = with(density) { settings.fontSize.sp.toPx() }
    val laneHeight = fontSizePx + with(density) { 8.dp.toPx() }
    val laneCount = danmakuLaneCount(size.height, fontSizePx, settings.regionRatio)

    // 抽稀 + 屏蔽词过滤
    val kept = items.filter { keepForDensity(it, settings.density) && !DanmakuUtil.isBlocked(it.text, settings.blockWords) }
    if (kept.isEmpty()) return

    // 预排版：每条弹幕带自身颜色测一次，绘制时直接用 TextLayoutResult（避免逐帧重测）。
    val layouts: List<TextLayoutResult> = kept.map { item ->
        val itemStyle = TextStyle(
            color = colorOf(item.color).copy(alpha = settings.opacity),
            fontSize = settings.fontSize.sp,
            fontWeight = FontWeight.Bold,
            shadow = Shadow(color = Color.Black, blurRadius = 3f, offset = Offset(0f, 1f)),
        )
        measurer.measure(item.text, itemStyle)
    }
    val widths = layouts.map { it.size.width.toFloat() }

    val slots = scheduleDanmaku(
        items = kept,
        widths = widths,
        width = width,
        laneCount = laneCount,
        speed = settings.speed * rate,
    )
    val current = clockSec
    for (slot in slots) {
        val elapsed = current - slot.start
        if (elapsed < 0f || elapsed > slot.life) continue
        val item = kept[slot.index]
        val tw = widths[slot.index]
        val x: Float
        val y: Float
        when (slot.type) {
            "top" -> {
                x = (width - tw) / 2f
                y = slot.lane * laneHeight
            }
            "bottom" -> {
                x = (width - tw) / 2f
                y = regionHeight - laneHeight - slot.lane * laneHeight
            }
            else -> {
                x = width - elapsed * slot.speed
                y = slot.lane * laneHeight
                if (x > width || x + tw < 0f) continue
            }
        }
        drawText(layouts[slot.index], topLeft = Offset(x, y + settings.offset))
    }
}
