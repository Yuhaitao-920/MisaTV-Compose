package com.misatv.compose.subtitle

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 字幕层：在播放器底部渲染当前时间轴字幕 cue。
 * 自绘方案覆盖 SRT/ASS/VTT（都由 SubtitleParser 转成统一 cue），
 * 比 Media3 外挂字幕更可控（ASS 也能显示、字号随设置变化）。
 */
@Composable
fun SubtitleOverlay(
    cues: List<SubtitleCue>,
    positionMs: Long,
    fontSizeSp: Int,
    modifier: Modifier = Modifier,
) {
    if (cues.isEmpty()) return
    val currentSec = positionMs / 1000f
    val cue = cues.firstOrNull { currentSec >= it.start && currentSec <= it.end } ?: return
    val text = cue.text.replace("\\N", "\n").replace("\\n", "\n")
    if (text.isBlank()) return

    Box(modifier.fillMaxSize().padding(bottom = 72.dp, start = 32.dp, end = 32.dp)) {
        Text(
            text = text,
            modifier = Modifier.align(Alignment.BottomCenter),
            textAlign = TextAlign.Center,
            fontSize = fontSizeSp.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = (fontSizeSp + 6).sp,
            style = TextStyle(
                drawStyle = Stroke(width = 3f),
                color = Color.Black,
                textAlign = TextAlign.Center,
            ),
        )
        // 填充层（白色描边黑字 → 黑边白字）
        Text(
            text = text,
            modifier = Modifier.align(Alignment.BottomCenter),
            textAlign = TextAlign.Center,
            color = Color.White,
            fontSize = fontSizeSp.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = (fontSizeSp + 6).sp,
        )
    }
}
