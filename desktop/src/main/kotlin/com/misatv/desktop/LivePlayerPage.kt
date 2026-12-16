package com.misatv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** 直播播放页：对齐上游 live_player_page.dart。频道切换 + 分组 + 音量 + 频道表。 */
@Composable
fun LivePlayerPage(appState: AppState, route: NavRoute.LivePlayer) {
    var channels by remember { mutableStateOf<List<LiveData.LiveChannel>>(emptyList()) }
    var current by remember { mutableStateOf(route.channel) }
    var groups by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedGroup by remember { mutableStateOf(route.channel.group) }
    var controller by remember { mutableStateOf<MpvController?>(null) }
    var status by remember { mutableStateOf("连接中…") }
    var volume by remember { mutableFloatStateOf(100f) }
    // 内置播放器画布 HWND；就绪后起播，取不到则回退独立窗口。
    var embeddedHwnd by remember { mutableLongStateOf(0L) }
    var playToken by remember { mutableIntStateOf(0) }

    LaunchedEffect(route.source) {
        appState.loadLiveChannels(route.source) { res ->
            res.onSuccess { list ->
                channels = list
                groups = list.map { it.group }.distinct()
                if (list.isNotEmpty() && list.none { it.url == current.url }) current = list.first()
            }.onFailure { status = "频道表加载失败: ${it.message?.take(30)}" }
        }
    }

    fun play(ch: LiveData.LiveChannel, hwnd: Long = embeddedHwnd) {
        current = ch
        status = "播放: ${ch.name}"
        appState.playLiveWithControl(ch, ch.name, hwnd = hwnd, onResult = { res ->
            res.onSuccess { ctrl ->
                if (ctrl != null) {
                    controller = ctrl
                    status = if (hwnd != 0L) "播放中（内置）: ${ch.name}" else "播放中: ${ch.name}"
                } else status = "已交给本机播放器: ${ch.name}"
            }.onFailure { status = "播放失败: ${it.message?.take(30)}" }
        })
    }
    // HWND 就绪或换台/重播时起播。
    LaunchedEffect(embeddedHwnd, playToken) {
        if (embeddedHwnd != 0L || playToken > 0) play(current, embeddedHwnd)
    }

    DisposableEffect(Unit) {
        onDispose { controller?.send("quit"); appState.closeScanSession() }
    }

    val shown = remember(channels, selectedGroup) {
        val f = channels.filter { it.group == selectedGroup }
        if (f.isNotEmpty()) f else channels
    }

    Row(modifier = Modifier.fillMaxSize().background(AppColors.BgStart)) {
        // 左：内置播放器画面 + 控制
        Column(modifier = Modifier.weight(1f).fillMaxSize()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth().background(Color.Black), contentAlignment = Alignment.Center) {
                EmbeddedVideoSurface(
                    modifier = Modifier.fillMaxSize(),
                    onHwnd = { h -> if (h != 0L && embeddedHwnd != h) embeddedHwnd = h },
                )
                if (embeddedHwnd == 0L) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(current.name, color = AppColors.Text, fontSize = 22.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        Text(status, color = AppColors.TextMuted, fontSize = 13.sp)
                    }
                }
                // 控制条浮在画面底部（对齐上游内置播放器控件叠加）。
                Column(
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { controller?.togglePause() ?: run { playToken += 1 } }) {
                            Icon(Icons.Filled.PlayArrow, "播放/暂停", tint = AppColors.Primary, modifier = Modifier.size(40.dp))
                        }
                        Spacer(Modifier.width(16.dp))
                        Text("音量", color = AppColors.Text, fontSize = 12.sp)
                        Slider(value = volume, valueRange = 0f..100f,
                            onValueChange = { volume = it; controller?.setVolume(volume.toInt()) },
                            modifier = Modifier.width(160.dp))
                        Spacer(Modifier.width(16.dp))
                        Text(status, color = AppColors.Text, fontSize = 12.sp)
                    }
                }
            }
        }
        // 右：频道列表
        Column(modifier = Modifier.width(300.dp).fillMaxSize().background(AppColors.Glass)) {
            Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("频道列表", color = AppColors.Text, fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { appState.popRoute() }) { Text("✕", color = AppColors.TextMuted, fontSize = 16.sp) }
            }
            // 分组
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                groups.forEach { g ->
                    val active = g == selectedGroup
                    Box(modifier = Modifier.clip(RoundedCornerShape(14.dp))
                        .background(if (active) AppColors.Primary else AppColors.Card)
                        .clickable { selectedGroup = g }
                        .padding(horizontal = 10.dp, vertical = 5.dp)) {
                        Text(g, color = if (active) AppColors.OnPrimary else AppColors.Text, fontSize = 11.sp)
                    }
                    Spacer(Modifier.width(6.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(shown, key = { it.name + it.url }) { ch ->
                    val active = ch.url == current.url
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { current = ch; playToken += 1 }
                            .background(if (active) AppColors.Primary.copy(alpha = 0.18f) else Color.Transparent)
                            .border(0.5.dp, if (active) AppColors.Primary else AppColors.GlassBorder)
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(modifier = Modifier.size(6.dp, 20.dp).clip(RoundedCornerShape(3.dp))
                            .background(if (active) AppColors.Primary else AppColors.GlassBorder))
                        Spacer(Modifier.width(10.dp))
                        Text(ch.name, color = if (active) AppColors.Primary else AppColors.Text,
                            fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
