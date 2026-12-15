package com.misatv.desktop

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.serialization.Serializable

/**
 * 蜘蛛原生配置/扫码对话框在桌面端的映射模型（对齐上游 models/spider_dialog.dart）。
 *
 * SpiderHost 的 serve() 模式在 Dialog show/dismiss 时把视图树序列化成事件经 stdout 推出，
 * 本模型即该事件的反序列化结果；用户操作再经 SpiderHostBridge.sendUiCommand 回传宿主。
 */

/** 视图树节点（覆盖 LinearLayout / TextView / EditText / Button / Switch）。 */
@Serializable
data class DialogNode(
    val id: String = "",
    val type: String = "View",
    val clickable: Boolean = false,
    val text: String = "",
    val hint: String = "",
    val color: Long = 0xFF000000L,
    val size: Double = 14.0,
    val editable: Boolean = false,
    val checked: Boolean = false,
    val singleLine: Boolean = false,
    val maxLines: Int = 1 shl 30,
    val orientation: Int = 1,
    val gravity: Int = 0,
    val children: List<DialogNode> = emptyList(),
) {
    val isText: Boolean get() = type == "TextView" || type == "Button" || type == "EditText"
}

/** 对话框底部按钮（AlertDialog 的 positive / negative / neutral）。 */
@Serializable
data class DialogButton(
    val which: Int = -1,
    val text: String = "",
)

/**
 * 对话框宿主统一接口：常驻桥（SpiderHostBridge）与扫码会话（PlaybackScanSession）都实现，
 * UI 层只认这个接口，无需区分弹窗来自哪条取链路径。
 */
interface DialogCommandTarget {
    val events: SharedFlow<DialogEvent>
    suspend fun sendUiCommand(
        cmd: String,
        node: String = "",
        text: String = "",
        checked: Boolean? = null,
        which: Int? = null,
        dlg: String = "",
    )
}

/** 一次「对话框已显示 / 关闭」事件。 */
@Serializable
data class DialogEvent(
    val ev: String = "",            // dialogShown / dialogDismissed / playResult ...
    val id: String = "",
    val title: String = "",
    val message: String = "",
    val cancelable: Boolean = true,
    val buttons: List<DialogButton> = emptyList(),
    val tree: DialogNode? = null,
    val image: String = "",         // 内嵌二维码 PNG 的 base64（原生对话框含 ImageView 时）
)
