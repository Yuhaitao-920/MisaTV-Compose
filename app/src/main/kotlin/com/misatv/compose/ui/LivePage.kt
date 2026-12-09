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
import androidx.compose.material.icons.filled.LiveTv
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
import androidx.compose.runtime.remember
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
    LaunchedEffect(Unit) { vm.loadLiveChannels() }
    val channels = vm.liveChannels
    val groupScroll = rememberScrollState()
    val groupNames = listOf("全部") + channels.map { it.group }.distinct()
    val shown = if (vm.liveGroup == "全部") channels else channels.filter { it.group == vm.liveGroup }

    Column(Modifier.fillMaxSize()) {
        // 标题区
        Row(Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("直播", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.height(3.dp))
                Text("${vm.repo.liveSources.value.size} 条线路 · ${channels.groupBy { it.group }.size} 个分组", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
            }
            IconButton(onClick = { vm.liveGroup = "全部"; vm.loadLiveChannels(force = true) }) { Icon(Icons.Default.Refresh, "刷新") }
        }
        // 线路 Chips
        Row(Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, bottom = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            groupNames.forEach { g ->
                FilterChip(selected = vm.liveGroup == g, onClick = { vm.liveGroup = g }, label = { Text(g, fontSize = 13.sp) }, shape = RoundedCornerShape(999.dp))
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
        Row(Modifier.fillMaxSize().padding(horizontal = 28.dp)) {
            Column(
                Modifier
                    .width(140.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                    .padding(8.dp)
                    .verticalScroll(groupScroll)
            ) {
                groupNames.forEachIndexed { i, g ->
                    val selected = vm.liveGroup == g
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else androidx.compose.ui.graphics.Color.Transparent,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).clickable { vm.liveGroup = g },
                    ) {
                        Text(g, fontSize = 13.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.width(16.dp))
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 168.dp),
                modifier = Modifier.fillMaxSize().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                items(shown) { channel -> LiveChannelCard(channel) { actions.openLivePlayer(channel) } }
            }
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
        }
    }
}
