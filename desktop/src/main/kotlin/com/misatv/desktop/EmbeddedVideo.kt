package com.misatv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.graphics.Color
import com.sun.jna.Native
import com.sun.jna.Pointer
import java.awt.Canvas
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent

/**
 * 内置播放器画面画布：把 mpv 画面嵌进应用窗口（对齐上游 fvp/libmdk 的「画面在应用内」体验）。
 *
 * 上游桌面用 fvp + libmdk（FFmpeg）通过 Flutter texture 在窗口内渲染；Kotlin Compose 没有
 * Flutter texture 机制，等价做法是把 AWT Canvas 的真实 HWND 交给 mpv 的 `--wid`，让 mpv 把
 * 视频渲染进这个原生画布，Compose 控制层照常叠在上面。这样进度/音量/倍速/字幕/弹幕全部复用
 * 已验证的 mpv JSON IPC，零新依赖、零 native 库。
 *
 * HWND 只有在 Canvas 真正加入可见窗口（addNotify）后才存在，故用 ComponentAdapter 在
 * componentShown/resized 时通过 ComponentPeer.getHWND() 反射取得；JDK17 用 setAccessible。
 * 取不到时 hwnd 保持 0，调用方自动回退到独立窗口播放，绝不让播放器不可用。
 */
object EmbeddedVideo {
    /** 当前已实现（显示且拿到 HWND）的画布，供播放器启动前读取。 */
    @Volatile
    var currentHwnd: Long = 0L

    /** 通过 JNA 取 AWT 组件的原生窗口句柄（Windows = HWND）；失败返回 0。 */
    fun hwndOf(component: java.awt.Component): Long {
        if (!component.isDisplayable) return 0L
        return runCatching {
            // JNA 官方 API：返回组件已实现的原生窗口指针（Windows 上即 HWND）。
            val p: Pointer? = Native.getComponentPointer(component)
            if (p == null) 0L else Pointer.nativeValue(p)
        }.getOrElse { 0L }
    }
}

/**
 * 内嵌视频区域。factory 只创建一次 Canvas；显示/尺寸变化时把 HWND 写回 [onHwnd]。
 * [onHwnd] 回调可能触发多次（首次显示、窗口缩放），调用方只应在首次拿到非 0 值时起播。
 */
@Composable
fun EmbeddedVideoSurface(
    modifier: Modifier = Modifier,
    onHwnd: (Long) -> Unit,
) {
    var canvasRef by remember { mutableStateOf<Canvas?>(null) }
    Box(modifier = modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        SwingPanel(
            background = Color.Black,
            modifier = Modifier.fillMaxSize(),
            factory = {
                Canvas().apply {
                    background = java.awt.Color.BLACK
                    addComponentListener(object : ComponentAdapter() {
                        override fun componentShown(e: ComponentEvent?) {
                            val h = EmbeddedVideo.hwndOf(this@apply)
                            EmbeddedVideo.currentHwnd = h
                            if (h != 0L) onHwnd(h)
                        }

                        override fun componentResized(e: ComponentEvent?) {
                            val h = EmbeddedVideo.hwndOf(this@apply)
                            if (h != 0L) {
                                EmbeddedVideo.currentHwnd = h
                                onHwnd(h)
                            }
                        }
                    })
                    canvasRef = this
                }
            },
        )
    }
    DisposableEffect(Unit) {
        onDispose {
            // 画布销毁时清掉句柄，避免下一页误用旧 HWND。
            EmbeddedVideo.currentHwnd = 0L
            canvasRef = null
        }
    }
}
