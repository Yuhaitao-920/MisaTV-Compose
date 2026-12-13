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
 *  - 第二击消费事件、停音；老板键启用时 moveTaskToBack（隐藏），
 *    未启用时 finish() 真正退出（对齐上游 exit_app，解决 issue #77「TV 返回键无法退出软件」）。
 *
 * v141（issue #77）：原实现只在老板键启用时才处理根页面返回键；老板键默认「未设置」时直接返回
 * false，BACK 交给 Compose NavHost，而根页面无可回退目标→既不退出也无提示，TV遥控器上表现为
 * 「按返回键没反应、退不出软件」。现在把根页面的双击退出/隐藏从老板键开关里解耦：
 *  - 子页面：一律不消费，交给 NavHost 正常逐级返回；
 *  - 根页面：第一击提示、第二击在 900ms 内生效——老板键启用则隐藏应用，否则 finish() 退出。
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
        val now = SystemClock.elapsedRealtime()
        val gap = now - lastBackAt
        val enabled = isEnabled(activity)
        val atRoot = currentRoute in rootRoutes
        // 子页面：一律不消费，交给 NavHost 逐级正常返回；同时清掉可能残留的计时，避免返回根页后误触发。
        if (!atRoot) {
            lastBackAt = 0L
            return false
        }
        // 根页面第二击（900ms 内）：老板键启用则隐藏应用，否则真正退出（issue #77）。
        if (gap in 0 until DOUBLE_TAP_MS) {
            lastBackAt = 0L
            RuntimeLog.log("BossKey", "双击返回键 -> 停音 + ${if (enabled) "隐藏应用" else "退出应用"}")
            try {
                PlayerHub.pauseAll()
            } catch (_: Throwable) {
            }
            return if (enabled) {
                Toast.makeText(activity, "老板键：已隐藏，播放已暂停", Toast.LENGTH_SHORT).show()
                activity.moveTaskToBack(true)
                true
            } else {
                Toast.makeText(activity, "已退出 MisaTV", Toast.LENGTH_SHORT).show()
                activity.finish()
                true
            }
        }
        // 根页面第一击：只提示并消费（避免误退出/误隐藏），等待第二击。
        lastBackAt = now
        Toast.makeText(
            activity,
            if (enabled) "再按一次返回键隐藏应用（老板键）" else "再按一次返回键退出应用",
            Toast.LENGTH_SHORT,
        ).show()
        return true
    }
}
