package com.misatv.compose.player

import android.view.KeyEvent

/** 遥控器 / 键盘按键意图（对齐上游 ui/immersive/tv_keys.dart）。 */
enum class TvIntent {
    UP, DOWN, LEFT, RIGHT, OK, BACK, MENU,
    PLAY_PAUSE, STOP, NEXT, PREVIOUS, FAST_FORWARD, REWIND,
    VOLUME_UP, VOLUME_DOWN, MUTE, DIGIT, NONE,
}

/** 直播播放器按键分派层级（对齐上游 live_player_key_map.dart）。 */
enum class LiveKeyLayer { PANEL, CHROME, ROOT }

/** 直播播放器最终动作（对齐上游 LiveKeyAction）。 */
enum class LiveKeyAction {
    NONE, CLOSE_PANEL, DIGIT, OPEN_CHANNELS, OPEN_MENU,
    CHANNEL_UP, CHANNEL_DOWN, VOLUME_UP, VOLUME_DOWN, TOGGLE_MUTE,
    TOGGLE_FULLSCREEN, BACK, SHOW_HELP, TOGGLE_PLAY, STOP,
}

/** 物理按键 → 意图 → 直播动作，全部用 Android keyCode，绕开 Compose Key 常量差异。 */
object TvKeys {
    fun digitOf(keyCode: Int): Int? = when (keyCode) {
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> keyCode - KeyEvent.KEYCODE_0
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> keyCode - KeyEvent.KEYCODE_NUMPAD_0
        else -> null
    }

    fun intentOf(keyCode: Int, tvSemantics: Boolean): TvIntent {
        if (digitOf(keyCode) != null) return TvIntent.DIGIT
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> TvIntent.UP
            KeyEvent.KEYCODE_DPAD_DOWN -> TvIntent.DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> TvIntent.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> TvIntent.RIGHT
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BUTTON_A -> TvIntent.OK
            KeyEvent.KEYCODE_SPACE -> if (tvSemantics) TvIntent.NONE else TvIntent.OK
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE,
            KeyEvent.KEYCODE_BROWSER_BACK, KeyEvent.KEYCODE_BUTTON_B -> TvIntent.BACK
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_C -> TvIntent.MENU
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE -> TvIntent.PLAY_PAUSE
            KeyEvent.KEYCODE_MEDIA_STOP -> TvIntent.STOP
            KeyEvent.KEYCODE_MEDIA_NEXT -> TvIntent.NEXT
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> TvIntent.PREVIOUS
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> TvIntent.FAST_FORWARD
            KeyEvent.KEYCODE_MEDIA_REWIND -> TvIntent.REWIND
            KeyEvent.KEYCODE_VOLUME_UP -> TvIntent.VOLUME_UP
            KeyEvent.KEYCODE_VOLUME_DOWN -> TvIntent.VOLUME_DOWN
            KeyEvent.KEYCODE_VOLUME_MUTE -> TvIntent.MUTE
            else -> TvIntent.NONE
        }
    }

    fun isMediaKey(keyCode: Int): Boolean = when (intentOf(keyCode, tvSemantics = true)) {
        TvIntent.PLAY_PAUSE, TvIntent.STOP, TvIntent.NEXT,
        TvIntent.PREVIOUS, TvIntent.FAST_FORWARD, TvIntent.REWIND -> true
        else -> false
    }

    fun isVolumeKey(keyCode: Int): Boolean = when (intentOf(keyCode, tvSemantics = true)) {
        TvIntent.VOLUME_UP, TvIntent.VOLUME_DOWN, TvIntent.MUTE -> true
        else -> false
    }

    fun actionOf(keyCode: Int, tvSemantics: Boolean, layer: LiveKeyLayer): LiveKeyAction {
        val intent = intentOf(keyCode, tvSemantics)
        // 面板层：返回键关掉最上层面板，其余交给面板自己的焦点与激活。
        if (layer == LiveKeyLayer.PANEL) {
            return if (intent == TvIntent.BACK) LiveKeyAction.CLOSE_PANEL else LiveKeyAction.NONE
        }
        // 控制栏层：方向键必须交回焦点遍历，否则遥控器进得去却出不来。
        if (layer == LiveKeyLayer.CHROME) {
            when (intent) {
                TvIntent.UP, TvIntent.DOWN, TvIntent.LEFT, TvIntent.RIGHT -> return LiveKeyAction.NONE
                else -> Unit
            }
        }
        // 数字键换台在两种语义下都保留。
        if (digitOf(keyCode) != null) return LiveKeyAction.DIGIT

        when (intent) {
            TvIntent.PLAY_PAUSE -> return LiveKeyAction.TOGGLE_PLAY
            TvIntent.STOP -> return LiveKeyAction.STOP
            TvIntent.NEXT -> return LiveKeyAction.CHANNEL_DOWN
            TvIntent.PREVIOUS -> return LiveKeyAction.CHANNEL_UP
            TvIntent.VOLUME_UP -> return LiveKeyAction.VOLUME_UP
            TvIntent.VOLUME_DOWN -> return LiveKeyAction.VOLUME_DOWN
            TvIntent.MUTE -> return LiveKeyAction.TOGGLE_MUTE
            else -> Unit
        }

        return when (intent) {
            TvIntent.UP -> if (tvSemantics) LiveKeyAction.CHANNEL_UP else LiveKeyAction.VOLUME_UP
            TvIntent.DOWN -> if (tvSemantics) LiveKeyAction.CHANNEL_DOWN else LiveKeyAction.VOLUME_DOWN
            TvIntent.LEFT -> if (tvSemantics) LiveKeyAction.VOLUME_DOWN else LiveKeyAction.NONE
            TvIntent.RIGHT -> if (tvSemantics) LiveKeyAction.VOLUME_UP else LiveKeyAction.NONE
            TvIntent.OK -> if (tvSemantics) {
                LiveKeyAction.OPEN_CHANNELS
            } else if (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                LiveKeyAction.TOGGLE_FULLSCREEN
            } else {
                LiveKeyAction.NONE
            }
            TvIntent.MENU -> if (tvSemantics) LiveKeyAction.OPEN_MENU else LiveKeyAction.NONE
            TvIntent.BACK -> if (tvSemantics || keyCode == KeyEvent.KEYCODE_ESCAPE) {
                LiveKeyAction.BACK
            } else {
                LiveKeyAction.NONE
            }
            else -> when (keyCode) {
                KeyEvent.KEYCODE_M -> LiveKeyAction.TOGGLE_MUTE
                KeyEvent.KEYCODE_H, KeyEvent.KEYCODE_F1 -> LiveKeyAction.SHOW_HELP
                else -> LiveKeyAction.NONE
            }
        }
    }
}
