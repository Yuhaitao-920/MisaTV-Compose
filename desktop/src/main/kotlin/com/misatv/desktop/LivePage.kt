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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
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
import androidx.compose.ui.text.font.FontWeight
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

    // 首次有线路时自动加载第一条
    androidx.compose.runtime.LaunchedEffect(sources.size) {
        if (sources.isNotEmpty() && channels.isEmpty() && !loading && error.isEmpty()) load(0)
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 20.dp)) {
        PageTitle("直播", "从订阅的直播线路加载频道，点击即播")
        Spacer(Modifier.height(16.dp))

        if (sources.isEmpty()) {
            EmptyHint("订阅里没有直播线路（lives 字段）。导入含直播的订阅后这里会显示频道。")
            return@Column
        }

        // 线路选择行
        Text("直播线路", color = AppColors.TextMuted, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
            sources.forEachIndexed { i, s ->
                val selected = i == selectedIndex
                Box(
                    modifier = Modifier.clip(RoundedCornerShape(16.dp))
                        .background(if (selected) AppColors.Primary else AppColors.Glass)
                        .border(1.dp, AppColors.GlassBorder, RoundedCornerShape(16.dp))
                        .clickable { load(i) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(s.displayName, color = if (selected) AppColors.OnPrimary else AppColors.Text, fontSize = 12.sp)
                }
                Spacer(Modifier.width(8.dp))
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { load(selectedIndex) }, enabled = !loading) { Text("重新加载") }
            Spacer(Modifier.width(10.dp))
            if (loading) Text("加载中…", color = AppColors.Primary, fontSize = 12.sp)
            else if (channels.isNotEmpty()) Text("${channels.size} 个频道 · ${groups.size} 个分组", color = AppColors.TextMuted, fontSize = 12.sp)
            else if (error.isNotBlank()) {
                Text("错误: $error", color = AppColors.Live, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Button(onClick = { load(selectedIndex) }) { Text("重试") }
            }
        }

        Spacer(Modifier.height(10.dp))
        if (groups.size > 1) {
            Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                groups.forEachIndexed { i, g ->
                    val selected = i == groupIndex
                    Box(
                        modifier = Modifier.clip(RoundedCornerShape(14.dp))
                            .background(if (selected) AppColors.Primary else AppColors.Glass)
                            .clickable { groupIndex = i }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(g, color = if (selected) AppColors.OnPrimary else AppColors.TextMuted, fontSize = 11.sp)
                    }
                    Spacer(Modifier.width(8.dp))
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        val shown = groups.getOrNull(groupIndex)?.let { g -> channels.filter { it.group == g } } ?: channels
        if (shown.isEmpty() && !loading) {
            EmptyHint(if (error.isBlank()) "没有解析到频道" else "加载失败：$error")
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 150.dp),
                modifier = Modifier.fillMaxSize().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(shown) { ch ->
                    Column(
                        modifier = Modifier.clip(RoundedCornerShape(10.dp))
                            .background(AppColors.Card)
                            .border(1.dp, AppColors.GlassBorder, RoundedCornerShape(10.dp))
                            .clickable {
                                val src = sources.getOrNull(selectedIndex)
                                if (src != null) appState.pushRoute(NavRoute.LivePlayer(src, ch))
                                else appState.playLiveChannel(ch)
                            }
                            .padding(12.dp),
                    ) {
                        Text(ch.name.ifBlank { "未命名频道" }, color = AppColors.Text,
                            fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                        Spacer(Modifier.height(6.dp))
                        Text(ch.group, color = AppColors.TextMuted, fontSize = 11.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}
