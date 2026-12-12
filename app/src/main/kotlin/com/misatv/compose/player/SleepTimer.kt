package com.misatv.compose.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 睡眠定时器：对齐上游 services/player/sleep_timer.dart + sleep_timer_sheet.dart。
 *
 * 两种模式：
 * - [Mode.DURATION] 固定时长，到点（elapsedRealtime 截止）自动暂停；
 * - [Mode.END_OF_VIDEO] 播完当前视频后暂停（不连播）。
 *
 * 全局单例（进程级），播放器页重建 / 横竖屏切换不丢；用 StateFlow 便于 Compose 直接 collect。
 */
object SleepTimer {
    enum class Mode { OFF, DURATION, END_OF_VIDEO }

    data class State(
        val mode: Mode = Mode.OFF,
        /** DURATION 模式的截止时刻（SystemClock.elapsedRealtime），其它模式为 0。 */
        val deadline: Long = 0L,
        /** DURATION 模式原始分钟数，供 UI 显示。 */
        val minutes: Int = 0,
    ) {
        val active: Boolean get() = mode != Mode.OFF
    }

    /** 预设时长（分钟），对齐上游 kSleepTimerPresets。 */
    val presets = listOf(15, 30, 45, 60, 90, 120)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun startDuration(minutes: Int) {
        _state.value = State(
            mode = Mode.DURATION,
            deadline = android.os.SystemClock.elapsedRealtime() + minutes * 60_000L,
            minutes = minutes,
        )
    }

    fun startEndOfVideo() {
        _state.value = State(mode = Mode.END_OF_VIDEO)
    }

    fun cancel() {
        _state.value = State()
    }

    /** 剩余毫秒；仅 DURATION 模式有效，其余返回 null。 */
    fun remainingMs(now: Long = android.os.SystemClock.elapsedRealtime()): Long? {
        val s = _state.value
        if (s.mode != Mode.DURATION) return null
        return (s.deadline - now).coerceAtLeast(0L)
    }

    /** 到点检测：DURATION 且已过截止时刻。播放器轮询调用一次即 [cancel]。 */
    fun isDue(now: Long = android.os.SystemClock.elapsedRealtime()): Boolean {
        val s = _state.value
        return s.mode == Mode.DURATION && now >= s.deadline
    }

    /** 顶栏徽标：剩余 29:30 / 本集播完；未启用为空串。对齐上游 sleepTimerBadge。 */
    fun badge(now: Long = android.os.SystemClock.elapsedRealtime()): String {
        val s = _state.value
        return when (s.mode) {
            Mode.OFF -> ""
            Mode.END_OF_VIDEO -> "本集播完"
            Mode.DURATION -> "剩余 ${formatDuration(remainingMs(now) ?: 0L)}"
        }
    }

    fun formatDuration(ms: Long): String {
        val totalSec = (ms + 999) / 1000
        val m = totalSec / 60
        val sec = totalSec % 60
        return "%02d:%02d".format(m, sec)
    }

    fun presetLabel(minutes: Int): String = if (minutes < 60) {
        "$minutes 分钟"
    } else {
        val h = minutes / 60
        val rest = minutes % 60
        if (rest == 0) "$h 小时" else "$h 小时 $rest 分"
    }
}
