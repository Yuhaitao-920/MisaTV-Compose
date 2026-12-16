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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 直播页：线路选择 → 拉取清单解析频道 → 分组筛选 → 频道网格 → 直连播放。 */
@Composable
fun LivePage(appState: AppState) {
    val sources by appState.liveSources.collectAsState()
    var selectedIndex by remember { mutableStateOf(0) }
    var channels by remember { mutableStateOf<List<LiveData.LiveChannel>>(emptyList()) }
    var groups by remember { mutableStateOf<List<String>>(emptyList()) }
    var groupIndex by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    fun load(index: Int) {
        if (index !in sources.indices) return
        selectedIndex = index
        loading = true; error = ""; channels = emptyList(); groupIndex = 0
        appState.loadLiveChannels(sources[index]) { res ->
            res.onSuccess { list ->
                channels = list
                groups = list.map { it.group }.distinct()
                loading = false
            }.onFailure { e ->
                error = e.message?.take(120) ?: "加载失败"; loading = false
            }
        }
    }

    androidx.compose.runtime.LaunchedEffect(sources.size) {
        if (sources.isNotEmpty() && channels.isEmpty() && !loading && error.isEmpty()) load(0)
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("直播", color = AppColors.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text("${sources.size} 条线路 · ${groups.size} 个分组", color = AppColors.TextMuted, fontSize = 13.sp)
            }
            IconButton(onClick = {
                val src = sources.getOrNull(selectedIndex)
                if (src != null) {
                    runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(src.url)) }
                        .onFailure { DesktopLog.warn("Live", "打开线路失败: ${it.message}") }
                }
            }) { Text("⇩", color = AppColors.TextMuted, fontSize = 20.sp) }
            IconButton(onClick = { load(selectedIndex) }) { Text("⟳", color = AppColors.TextMuted, fontSize = 20.sp) }
        }
        Spacer(Modifier.height(16.dp))

        if (sources.isEmpty()) {
            EmptyHint("订阅里没有直播线路（lives 字段）。导入含直播的订阅后这里会显示频道。")
            return@Column
        }

        // 线路选择行：标签 + chip
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("直播线路", color = AppColors.TextMuted, fontSize = 12.sp)
            Spacer(Modifier.width(10.dp))
            Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                sources.forEachIndexed { i, src ->
                    val selected = i == selectedIndex
                    Box(modifier = Modifier.clip(RoundedCornerShape(16.dp))
                        .background(if (selected) AppColors.Primary else AppColors.Glass)
                        .clickable { load(i) }.padding(horizontal = 14.dp, vertical = 7.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (selected) { Text("✓ ", color = AppColors.OnPrimary, fontSize = 12.sp) }
                            Text(src.displayName, color = if (selected) AppColors.OnPrimary else AppColors.Text, fontSize = 12.sp)
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        if (error.isNotBlank()) {
            Text("错误: $error", color = AppColors.Live, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
        }

        // 左侧分组列表 + 右侧频道网格
        Row(modifier = Modifier.fillMaxSize().weight(1f)) {
            // 左：分组竖列表
            androidx.compose.foundation.lazy.LazyColumn(
                modifier = Modifier.width(160.dp).fillMaxSize()
                    .clip(RoundedCornerShape(12.dp)).background(AppColors.Glass),
            ) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().background(AppColors.Primary.copy(alpha = 0.12f))
                        .padding(horizontal = 14.dp, vertical = 12.dp)) {
                        Text("全部分组", color = AppColors.Primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                items(groups) { g ->
                    val idx = groups.indexOf(g)
                    val selected = idx == groupIndex
                    val cnt = channels.count { it.group == g }
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .background(if (selected) AppColors.Primary.copy(alpha = 0.18f) else Color.Transparent)
                            .clickable { groupIndex = idx }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(g, color = if (selected) AppColors.Primary else AppColors.Text,
                            fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text("$cnt", color = AppColors.TextMuted, fontSize = 11.sp)
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            // 右：频道网格
            val shown = groups.getOrNull(groupIndex)?.let { g -> channels.filter { it.group == g } } ?: channels
            if (shown.isEmpty() && !loading) {
                EmptyHint(if (error.isBlank()) "没有解析到频道" else "加载失败：$error")
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 180.dp),
                    modifier = Modifier.fillMaxSize().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(shown) { ch ->
                        Row(
                            modifier = Modifier.clip(RoundedCornerShape(10.dp))
                                .background(AppColors.Card)
                                .border(1.dp, AppColors.GlassBorder, RoundedCornerShape(10.dp))
                                .clickable {
                                    val src = sources.getOrNull(selectedIndex)
                                    if (src != null) appState.pushRoute(NavRoute.LivePlayer(src, ch))
                                    else appState.playLiveChannel(ch)
                                }.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(modifier = Modifier.size(36.dp).clip(RoundedCornerShape(8.dp))
                                .background(AppColors.Primary.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                                Text("C", color = AppColors.Primary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ch.name.ifBlank { "未命名频道" }, color = AppColors.Text,
                                    fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("1 条线路", color = AppColors.TextMuted, fontSize = 10.sp)
                            }
                            Text("▶", color = AppColors.TextMuted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}
