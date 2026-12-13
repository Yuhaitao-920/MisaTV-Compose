package com.misatv.compose.player

import android.os.Handler
import android.os.Looper

/**
 * 播放器控制栏自动隐藏策略（对齐上游 ui/pages/player/chrome_auto_hide.dart）。
 *
 * 规则：显示后倒计时自动收起（仅播放中）；鼠标停在控制栏或遥控器焦点落在控制栏里时不收起；
 * 离开后重新开始倒计时。Android TV 主要用到「焦点保持」，Pointer 悬停由 UI 层按需设置。
 */
class PlayerChromeAutoHide(
    private val hideDelayMs: Long = 4_000L,
    private val onHide: () -> Unit,
    private val isPlaying: () -> Boolean,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val hideRunnable = Runnable {
        if (!hovering && !focusHolding && isPlaying()) onHide()
    }

    @Volatile
    var hovering: Boolean = false

    @Volatile
    var focusHolding: Boolean = false

    val isPending: Boolean get() = handler.hasCallbacks(hideRunnable)

    /** 控制栏刚显示 / 有交互时重置倒计时。 */
    fun schedule() {
        handler.removeCallbacks(hideRunnable)
        if (hovering || focusHolding) return
        handler.postDelayed(hideRunnable, hideDelayMs)
    }

    fun applyHovering(value: Boolean) {
        if (hovering == value) return
        hovering = value
        if (value) handler.removeCallbacks(hideRunnable) else schedule()
    }

    fun applyFocusHolding(value: Boolean) {
        if (focusHolding == value) return
        focusHolding = value
        if (value) handler.removeCallbacks(hideRunnable) else schedule()
    }

    fun cancel() = handler.removeCallbacks(hideRunnable)

    fun dispose() = cancel()
}
