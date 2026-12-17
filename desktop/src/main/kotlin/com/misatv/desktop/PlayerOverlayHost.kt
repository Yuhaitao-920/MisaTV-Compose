package com.misatv.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 播放器悬浮控制层宿主。
 *
 * 桌面端 mpv 通过 --wid 把画面渲染进 AWT Canvas 的原生 HWND，该 heavyweight 子窗口永远
 * 绘制在 Compose Skia 层之上，所以「在同一个 Compose 窗口里把控件叠到视频上」是不可能的
 * （v24 全屏叠层「啥也没有、关不掉」的根因）。对齐上游 player_page.dart 全屏控制层的唯一
 * 办法是：主窗口只画视频，控制层交给一个独立的透明置顶窗口渲染，浮在视频之上。
 *
 * 主窗口的 PlayerPage 进入时把控制层 composable 写入 [content] 并置 [active]，悬浮窗口读取
 * 并调用它；用 remember 状态对象捕获，状态变化自动触发悬浮窗口重组，无需把几十个状态提升。
 */
object PlayerOverlayHost {
    val active = mutableStateOf(false)
    var content by mutableStateOf<(@Composable () -> Unit)?>(null)

    fun show(content: @Composable () -> Unit) {
        this.content = content
        active.value = true
    }

    fun hide() {
        active.value = false
        content = null
    }
}
