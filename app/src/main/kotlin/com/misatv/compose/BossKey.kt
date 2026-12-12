package com.misatv.compose

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import com.misatv.compose.player.PlayerHub

/**
 * 老板键（对齐上游 boss_key_service.dart / boss_key_dialog.dart）。
 *
 * 上游是桌面端全局热键（Alt+Q / Ctrl+H 等）一键隐藏播放界面。Android 无全局热键，
 * 采用等价交互：**双击返回键**快速隐藏应用（切后台 + 立即停音），避免播放画面被看到。
 * 用户在功能页选的任何组合键都映射到这个行为（选「未设置」则关闭老板键）。
 *
 * 实现要点：
 *  - 用 Activity.onKeyDown 拦截，早于 NavHost 的返回处理，不破坏单次返回导航；
 *  - 双击窗口 900ms；第一击在子页面照常返回，在根页面则只提示不退出；
 *  - 第二击消费事件、停音、moveTaskToBack。
 */
object BossKey {
    private const val PREF = "misatv_compose"
    private const val KEY = "boss_key"
    private const val DOUBLE_TAP_MS = 900L

    /** 由 AppRoot 的导航监听实时更新，用于区分根页面与子页面。 */
    @Volatile
    var currentRoute: String = "shell"

    private var lastBackAt = 0L

    private val rootRoutes = setOf("shell", "home", "search", "library", "features")

    private fun isEnabled(context: Context): Boolean {
        val key = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(KEY, "未设置").orEmpty()
        return key.isNotBlank() && key != "未设置"
    }

    /**
     * 在 Activity.onKeyDown(KEYCODE_BACK) 中调用。
     * @return true 表示已消费（不要交给系统/NavHost 处理返回）。
     */
    fun handleBack(activity: Activity): Boolean {
        if (!isEnabled(activity)) return false
        val now = SystemClock.elapsedRealtime()
        val gap = now - lastBackAt
        if (gap in 0 until DOUBLE_TAP_MS) {
            // 第二击：老板键隐藏。
            lastBackAt = 0L
            RuntimeLog.log("BossKey", "双击返回键 -> 隐藏应用 + 停音")
            try {
                PlayerHub.pauseAll()
            } catch (_: Throwable) {
            }
            Toast.makeText(activity, "老板键：已隐藏，播放已暂停", Toast.LENGTH_SHORT).show()
            activity.moveTaskToBack(true)
            return true
        }
        // 第一击：在根页面只提示并消费（避免误退出），在子页面交给 NavHost 正常返回。
        lastBackAt = now
        return if (currentRoute in rootRoutes) {
            Toast.makeText(activity, "再按一次返回键隐藏应用（老板键）", Toast.LENGTH_SHORT).show()
            true
        } else {
            false
        }
    }
}
