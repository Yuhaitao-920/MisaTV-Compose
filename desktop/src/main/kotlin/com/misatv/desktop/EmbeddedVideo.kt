package com.misatv.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.delay

/**
 * 内建播放器画面（v29：VLC 纹理帧 → Compose Canvas）。
 *
 * 上游桌面用 fvp/libmdk 把视频作为 Flutter texture 嵌入；Compose Desktop 的等价做法是
 * VLCJ 回调把每帧写进 [VlcVideo.frame]，这里用 Canvas 直接绘制。全程在 Skia 层，
 * 没有 heavyweight HWND，所以播放控件可以直接叠在画面之上。
 *
 * onHwnd 参数保留是为了兼容调用点；v29 起传入非零值只表示「画面组件已就绪」，
 * 不再代表真实原生窗口句柄。
 */
@Composable
fun EmbeddedVideoSurface(
    modifier: Modifier = Modifier,
    onHwnd: (Long) -> Unit = {},
) {
    var frame by remember { mutableStateOf<ImageBitmap?>(null) }
    var lastSeq by remember { mutableLongStateOf(-1L) }

    LaunchedEffect(Unit) {
        onHwnd(1L) // 画面组件已就绪，触发播放器页起播。
        while (true) {
            val cur = VlcVideo.frameSeq
            if (cur != lastSeq) {
                lastSeq = cur
                frame = VlcVideo.frame.get()
            }
            delay(33) // ~30fps 采样，避免每帧重组。
        }
    }

    Box(modifier = modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        val bmp = frame
        if (bmp != null) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val fill = VlcVideo.fill
                val scale = if (fill) {
                    maxOf(size.width / bmp.width, size.height / bmp.height)
                } else {
                    minOf(size.width / bmp.width, size.height / bmp.height)
                }
                val w = (bmp.width * scale).toInt()
                val h = (bmp.height * scale).toInt()
                drawImage(
                    image = bmp,
                    dstOffset = IntOffset(((size.width - w) / 2).toInt(), ((size.height - h) / 2).toInt()),
                    dstSize = IntSize(w, h),
                )
            }
        }
    }
}
