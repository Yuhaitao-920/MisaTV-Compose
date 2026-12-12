package com.misatv.compose.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.misatv.compose.party.PartyInvite
import com.misatv.compose.party.PartyState

/**
 * 一起看页面（对齐上游 features_page 的一起看 / watch_party 房间面板）。
 * 支持：填邀请码自动解析服务器+房间、创建/加入房间、成员列表、复制邀请码、聊天。
 * 进度同步在播放器页通过 PartyState 桥接。
 */
@Composable
fun PartyPage() {
    val actions = LocalAppActions.current
    var server by remember { mutableStateOf(PartyState.endpoint) }
    var room by remember { mutableStateOf(PartyState.room.ifBlank { "misatv" }) }
    var nickname by remember { mutableStateOf(PartyState.username.ifBlank { "观众" }) }
    var inviteCode by remember { mutableStateOf("") }
    var status by remember { mutableStateOf(if (PartyState.active) "已组队" else "未组队") }
    var chatText by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    // v129：房间解散/限频倒计时是 PartyState 普通字段，用 1s tick 驱动 Compose 刷新。
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) { delay(1000L); tick++ }
    }
    // 读取 tick 以确保每秒重组，从而刷新下面两个 PartyState 普通字段。
    @Suppress("UNUSED_VARIABLE") val clock = tick
    val closedReason = PartyState.roomClosedReason
    val syncWait = PartyState.syncCooldownLeft

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF10141C), Color(0xFF0A0D13))))) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 40.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { actions.nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
                    }
                    Text("一起看", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                }
                Text("接入 Syncplay 公共服务器，跨网同步播放进度", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(0.6f))
                Spacer(Modifier.height(16.dp))
            }

            item {
                GlassPanel(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("邀请码（可选）", fontWeight = FontWeight.Bold, color = Color.White)
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = inviteCode,
                            onValueChange = { v ->
                                inviteCode = v
                                PartyInvite.parse(v)?.let {
                                    server = it.endPoint
                                    room = it.room
                                }
                            },
                            placeholder = { Text("粘贴 MISAPARTY1.… 自动填好服务器和房间", color = Color.White.copy(0.4f)) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = server,
                            onValueChange = { server = it },
                            label = { Text("服务器 host:port") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = room,
                            onValueChange = { room = it },
                            label = { Text("房间名") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = nickname,
                            onValueChange = { nickname = it },
                            label = { Text("昵称") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        Spacer(Modifier.height(14.dp))
                        Row {
                            Button(onClick = {
                                PartyState.connect(server, room, nickname) { ok, msg -> status = msg }
                            }) { Text("加入房间") }
                            Spacer(Modifier.size(10.dp))
                            Button(onClick = {
                                val code = PartyInvite.create(server, room)
                                if (code.isNotBlank()) { clipboard.setText(AnnotatedString(code)); status = "邀请码已复制" }
                                else status = "请先填好服务器和房间"
                            }) { Icon(Icons.Default.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp)); Text("复制邀请码") }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(status, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            item {
                Spacer(Modifier.height(16.dp))
                GlassPanel(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("房间成员（${PartyState.roster.size}）", fontWeight = FontWeight.Bold, color = Color.White)
                        Spacer(Modifier.height(6.dp))
                        if (PartyState.roster.isEmpty()) {
                            Text("加入房间后显示成员", color = Color.White.copy(0.5f), style = MaterialTheme.typography.bodySmall)
                        } else {
                            PartyState.roster.forEach { Text("• $it", color = Color.White.copy(0.85f), style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                }
            }

            // v129 上游 348cf7a5：手动同步进度 / 房主解散提示 / 退出房间。
            item {
                Spacer(Modifier.height(16.dp))
                GlassPanel(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("房间操作", fontWeight = FontWeight.Bold, color = Color.White)
                        Spacer(Modifier.height(6.dp))
                        if (closedReason.isNotBlank()) {
                            Text(closedReason, color = Color(0xFFFFB4A2), style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(8.dp))
                        }
                        Row {
                            Button(
                                enabled = PartyState.active && syncWait == 0,
                                onClick = {
                                    val pos = PartyState.currentPositionMs?.invoke() ?: 0L
                                    val ok = PartyState.requestSync(pos)
                                    status = if (ok) "已发起同步，房间成员正在对齐…" else "同步太频繁，请稍后再试"
                                },
                            ) { Text(if (syncWait > 0) "同步进度(${syncWait}s)" else "同步进度") }
                            Spacer(Modifier.size(10.dp))
                            Button(onClick = {
                                PartyState.disconnect()
                                status = "已退出房间"
                            }) { Text("退出房间") }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("进度漂移时点「同步进度」把全房间拉齐；进播放页后以当前播放位置为准。", color = Color.White.copy(0.5f), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            item {
                Spacer(Modifier.height(16.dp))
                GlassPanel(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("聊天", fontWeight = FontWeight.Bold, color = Color.White)
                        Spacer(Modifier.height(6.dp))
                        if (PartyState.messages.isEmpty()) {
                            Text("暂无消息", color = Color.White.copy(0.5f), style = MaterialTheme.typography.bodySmall)
                        } else {
                            PartyState.messages.takeLast(30).forEach { (u, m) ->
                                Text("$u：$m", color = Color.White.copy(0.85f), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = chatText,
                                onValueChange = { chatText = it },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                placeholder = { Text("发消息…", color = Color.White.copy(0.4f)) },
                            )
                            Spacer(Modifier.size(8.dp))
                            Button(onClick = {
                                if (chatText.isNotBlank()) {
                                    PartyState.sendChat(chatText)
                                    chatText = ""
                                }
                            }) { Text("发送") }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("房主播放后，成员会同步进度；进入播放页即可一起看。", color = Color.White.copy(0.5f), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
