package com.misatv.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.rememberDialogState
import java.io.ByteArrayInputStream
import java.util.Base64
import javax.imageio.ImageIO

/**
 * 蜘蛛原生对话框的桌面渲染：二维码扫码登录 / 配置中心弹窗。
 *
 * 事件来自 [AppState.dialog]（由 SpiderHostBridge.events 转发），用户操作经
 * [AppState] 的 dialog* 方法回传宿主，宿主的 performClick/setText 继续跑蜘蛛逻辑。
 */
@Composable
fun SpiderDialogHost(appState: AppState) {
    val event by appState.dialog.collectAsState()
    val ev = event ?: return
    val state = rememberDialogState(width = 440.dp, height = 520.dp)
    Dialog(
        onCloseRequest = { appState.dialogDismiss(ev.id) },
        state = state,
        title = if (ev.title.isNotBlank()) ev.title else if (ev.image.isNotBlank()) "网盘扫码登录" else "站点登录",
    ) {
        Box(
            modifier = Modifier
                .background(AppColors.BgStart)
                .padding(20.dp)
                .fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // 优先渲染内嵌二维码 PNG（网盘扫码登录）。
                if (ev.image.isNotBlank()) {
                    val qr = remember(ev.image) { decodeQr(ev.image) }
                    if (qr != null) {
                        Image(
                            bitmap = qr,
                            contentDescription = "登录二维码",
                            modifier = Modifier
                                .size(260.dp)
                                .background(Color.White, RoundedCornerShape(8.dp))
                                .padding(8.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                    if (ev.message.isNotBlank()) {
                        Text(
                            ev.message,
                            color = AppColors.Text,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                } else if (ev.tree != null) {
                    DialogNodeView(node = ev.tree!!, appState = appState)
                } else if (ev.message.isNotBlank()) {
                    Text(ev.message, color = AppColors.Text, fontSize = 14.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                }

                // 底部按钮（确定 / 取消）。
                if (ev.buttons.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        ev.buttons.forEach { b ->
                            Button(onClick = { appState.dialogButton(b.which, ev.id) }) {
                                Text(b.text)
                            }
                            Spacer(Modifier.width(8.dp))
                        }
                    }
                }
            }
        }
    }
}

/** 递归渲染视图树节点（对齐上游 spider_dialog_view.dart 的 _buildNode）。 */
@Composable
private fun DialogNodeView(node: DialogNode, appState: AppState) {
    when (node.type) {
        "EditText" -> {
            var value by remember(node.id) { androidx.compose.runtime.mutableStateOf(node.text) }
            OutlinedTextField(
                value = value,
                onValueChange = { value = it; appState.dialogInput(node.id, it) },
                label = if (node.hint.isNotBlank()) ({ Text(node.hint) }) else null,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                singleLine = node.singleLine,
            )
        }
        "Switch", "CompoundButton", "CheckBox" -> {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (node.text.isNotBlank()) {
                    Text(node.text, color = AppColors.Text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                }
                Checkbox(
                    checked = node.checked,
                    onCheckedChange = { appState.dialogCheck(node.id, it) },
                )
            }
        }
        else -> {
            val children = node.children
            if (node.isText) {
                DialogTextNode(node, appState)
            } else if (children.isNotEmpty()) {
                if (node.orientation == 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        children.forEach { DialogNodeView(it, appState) }
                    }
                } else {
                    Column {
                        children.forEach { DialogNodeView(it, appState) }
                    }
                }
            }
        }
    }
}

/** 视图树中的 Text/Button 节点（默认黑色文字在深色底改浅色）。 */
@Composable
private fun DialogTextNode(node: DialogNode, appState: AppState) {
    val txt = node.text.ifBlank { node.hint }
    val color = Color(node.color.toInt())
    val fontSize = if (node.size >= 1.0 && node.size <= 48.0) node.size.toFloat().sp else 14.sp
    Text(
        txt,
        color = if (color == Color.Black) AppColors.Text else color,
        fontSize = fontSize,
        modifier = if (node.clickable) Modifier.clickable { appState.dialogClick(node.id) } else Modifier,
    )
}

/** 应用内夸克扫码登录弹窗（播放鉴权失败 / 功能页入口）。 */
@Composable
fun QrLoginDialog(appState: AppState) {
    val state by appState.qrLogin.collectAsState()
    val s = state ?: return
    Dialog(
        onCloseRequest = { appState.closeQrLogin() },
        state = rememberDialogState(width = 380.dp, height = 480.dp),
        title = "夸克网盘扫码登录",
    ) {
        Box(
            modifier = Modifier.background(AppColors.BgStart).padding(20.dp).fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val qr = remember(s.qrPng) { s.qrPng?.let { decodeBytes(it) } }
                if (qr != null) {
                    Image(
                        bitmap = qr,
                        contentDescription = "夸克登录二维码",
                        modifier = Modifier.size(260.dp).background(Color.White, RoundedCornerShape(8.dp)).padding(8.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                }
                Text(
                    when {
                        s.loggedIn -> "✓ ${s.message}"
                        s.expired -> s.message
                        else -> s.message
                    },
                    color = if (s.expired) AppColors.TextMuted else AppColors.Text,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text("打开夸克 App → 扫一扫 → 确认登录", color = AppColors.TextMuted, fontSize = 11.sp)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.Center) {
                    if (s.expired) {
                        Button(onClick = { appState.refreshQrLogin() }) { Text("刷新二维码") }
                        Spacer(Modifier.width(10.dp))
                    }
                    TextButton(onClick = { appState.closeQrLogin() }) { Text("关闭") }
                }
            }
        }
    }
}

/** ByteArray PNG → Compose ImageBitmap。 */
private fun decodeBytes(raw: ByteArray): ImageBitmap? = runCatching {
    val awt = ImageIO.read(ByteArrayInputStream(raw))
    awt?.toComposeImageBitmap()
}.getOrNull()

/** base64 PNG → Compose ImageBitmap（AWT 解码，避免额外图片库依赖）。 */
private fun decodeQr(base64: String): ImageBitmap? = runCatching {
    val raw = Base64.getDecoder().decode(base64)
    val awt = ImageIO.read(ByteArrayInputStream(raw))
    awt?.toComposeImageBitmap()
}.getOrNull()
