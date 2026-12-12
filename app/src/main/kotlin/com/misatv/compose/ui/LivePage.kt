package com.misatv.compose.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.misatv.compose.data.LiveChannel

/**
 * 直播页：1:1 对应上游 live_page.dart 桌面布局。
 * 标题(26sp) + 统计副标题 + 线路 Chips + 左侧分组 + 右侧频道网格。
 */
@Composable
fun LivePage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { vm.loadLiveChannels() }
    val channels = vm.liveChannels
    // group 形如 "线路名 · 分组名"：拆出线路名做第一行「直播线路」，分组名做第二行。
    fun channelSource(g: String): String = g.substringBefore(" · ").trim().ifBlank { "默认线路" }
    fun channelGroup(g: String): String = if (g.contains(" · ")) g.substringAfter(" · ").trim() else g
    val sources = listOf("全部") + channels.map { channelSource(it.group) }.distinct()
    var selectedSource by remember { mutableStateOf("全部") }
    val afterSource = if (selectedSource == "全部") channels else channels.filter { channelSource(it.group) == selectedSource }
    val groupNames = listOf("全部") + afterSource.map { channelGroup(it.group) }.distinct()
    val liveGroupEffective = if (groupNames.contains(vm.liveGroup)) vm.liveGroup else "全部"
    val shown = if (liveGroupEffective == "全部") afterSource else afterSource.filter { channelGroup(it.group) == liveGroupEffective }

    // v123：导出当前筛选的直播频道（对齐上游 LiveExport），TXT / M3U 两种口径。
    fun exportLive(ext: String) {
        if (shown.isEmpty()) {
            Toast.makeText(context, "没有可导出的频道", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val text = if (ext == "m3u")
                com.misatv.compose.data.LiveExport.renderM3u(shown)
            else
                com.misatv.compose.data.LiveExport.renderTxt(shown)
            val fileName = com.misatv.compose.data.LiveExport.suggestedName("MisaTV直播", ext)
            val mime = if (ext == "m3u") "application/vnd.apple.mpegurl" else "text/plain"
            val path = runCatching {
                com.misatv.compose.data.LiveExport.writeTextToDownloads(context, text, fileName, mime)
            }.getOrNull()
            launch(kotlinx.coroutines.Dispatchers.Main) {
                Toast.makeText(context, if (path != null) "已导出 ${shown.size} 个频道到 $path" else "导出失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        // 标题区
        Row(Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("直播", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.height(3.dp))
                Text("${vm.repo.liveSources.value.size} 条线路 · ${channels.groupBy { channelGroup(it.group) }.size} 个分组", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
            }
            androidx.compose.material3.TextButton(onClick = { exportLive("txt") }) { Text("TXT", fontSize = 12.sp) }
            androidx.compose.material3.TextButton(onClick = { exportLive("m3u") }) { Text("M3U", fontSize = 12.sp) }
            IconButton(onClick = { vm.liveGroup = "全部"; selectedSource = "全部"; vm.loadLiveChannels(force = true) }) { Icon(Icons.Default.Refresh, "刷新") }
            IconButton(onClick = { actions.go("settings") }) { Icon(Icons.Default.Download, "直播源管理") }
        }
        // 第一行：直播线路（按来源筛选）
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("直播线路", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), modifier = Modifier.width(64.dp))
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                sources.forEach { s ->
                    FilterChip(selected = selectedSource == s, onClick = { selectedSource = s }, label = { Text(s, fontSize = 13.sp) }, shape = RoundedCornerShape(999.dp))
                }
            }
        }
        // 第二行：分组（按当前线路的分组筛选）
        Row(Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, bottom = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            groupNames.forEach { g ->
                val count = afterSource.count { channelGroup(it.group) == g }
                FilterChip(selected = liveGroupEffective == g, onClick = { vm.liveGroup = g }, label = { Text(if (g == "全部") g else "$g $count", fontSize = 13.sp) }, shape = RoundedCornerShape(999.dp))
            }
        }
        // 主体：分组 + 网格
        if (channels.isEmpty()) {
            Box(Modifier.fillMaxSize().weight(1f)) {
                if (vm.liveLoading) {
                    LoadingBox("正在读取订阅里的直播源…")
                } else {
                    EmptyState(
                        icon = Icons.Default.LiveTv,
                        title = "暂无直播频道",
                        subtitle = vm.liveError.ifBlank { "请先导入包含 lives/live 的 TVBox 订阅，再点右上角刷新" },
                        action = "刷新直播源",
                        onAction = { vm.loadLiveChannels(force = true) },
                    )
                }
            }
            return@Column
        }
        // 按目标截图：无左侧分组栏，频道卡片两列网格占满宽度；分组筛选已在顶部第二行。
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize().weight(1f).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            items(shown) { channel -> LiveChannelCard(channel) { actions.openLivePlayer(channel) } }
        }
    }
}

@Composable
private fun LiveChannelCard(channel: LiveChannel, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f), modifier = Modifier.size(44.dp)) {
                Box(Modifier.fillMaxSize(), Alignment.Center) { Icon(Icons.Default.LiveTv, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp)) }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(channel.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Text(channel.group, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(4.dp))
            // 按目标截图：频道名右侧播放箭头
            Icon(Icons.Default.PlayArrow, "播放", tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
        }
    }
}
