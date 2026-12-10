package com.misatv.compose.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

/**
 * 追片页：按用户参考图 1:1 重做。
 * 顶部「追片」大标题 + 历史/收藏浅绿胶囊分段控件；
 * 统计行「共 N 条记录 · 进度保存在本机」+「清空」；
 * 搜索框「搜索剧名 / 集名 ...」+「全部来源」筛选按钮；
 * 历史记录卡片：左侧海报 + 标题 + 副标题（剧名/集名）+ 细进度条 +「已看 N% · 时间」+ 右侧 X 删除。
 */
@Composable
fun LibraryPage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    var tab by remember { mutableIntStateOf(0) }
    val history by vm.repo.history.collectAsState()
    val favorites by vm.repo.favorites.collectAsState()
    var query by remember { mutableStateOf("") }
    var source by remember { mutableStateOf("全部来源") }
    var sourceExpanded by remember { mutableStateOf(false) }
    val sources = remember(history) {
        listOf("全部来源") + history.map { it.vod.siteKey }.filter { it.isNotBlank() }.distinct()
    }

    Column(Modifier.fillMaxSize()) {
        // 顶部标题 + 分段控件（浅绿胶囊）
        Row(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 10.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("追片", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.width(16.dp))
            Row(
                Modifier.background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
                    .padding(5.dp),
            ) {
                SegmentTab(Icons.Default.History, "历史", history.size, tab == 0) { tab = 0 }
                SegmentTab(Icons.Default.Favorite, "收藏", favorites.size, tab == 1) { tab = 1 }
            }
        }

        if (tab == 0) {
            val filtered = history.filter { item ->
                (query.isBlank() || item.vod.name.contains(query, true) || item.vod.remarks.contains(query, true)) &&
                    (source == "全部来源" || item.vod.siteKey == source)
            }
            // 统计行 + 清空
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "共 ${filtered.size} 条记录 · 进度保存在本机",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { vm.repo.clearHistory() }) {
                    Icon(Icons.Default.DeleteOutline, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("清空", color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
                }
            }
            // 搜索框 + 全部来源
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    modifier = Modifier.weight(1f).height(52.dp),
                    singleLine = true, shape = RoundedCornerShape(999.dp),
                    placeholder = { Text("搜索剧名 / 集名 ...", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)) },
                    leadingIcon = { Icon(Icons.Default.Search, null, tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), modifier = Modifier.size(19.dp)) },
                )
                Spacer(Modifier.width(10.dp))
                Box {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color.Transparent,
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.height(52.dp).clickable { sourceExpanded = true },
                    ) {
                        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.FilterList, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (source == "全部来源") "全部来源" else source,
                                color = MaterialTheme.colorScheme.primary, fontSize = 13.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 96.dp),
                            )
                        }
                    }
                    DropdownMenu(expanded = sourceExpanded, onDismissRequest = { sourceExpanded = false }) {
                        sources.forEach { s ->
                            DropdownMenuItem(text = { Text(s, fontSize = 13.sp) }, onClick = {
                                source = s; sourceExpanded = false
                            })
                        }
                    }
                }
            }
            if (filtered.isEmpty()) {
                EmptyState(Icons.Default.History, "暂无观看历史", "播放视频后会自动记录进度。")
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(filtered) { item -> HistoryRecordCard(vm, item) }
                }
            }
        } else {
            if (favorites.isEmpty()) {
                EmptyState(Icons.Default.Favorite, "还没有收藏", "在详情页点击收藏，之后可以在这里快速找到。")
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 188.dp),
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp),
                ) {
                    gridItems(favorites) { vod -> PosterCard(vod, { actions.openDetail(vod) }) }
                }
            }
        }
    }
}

/** 单条历史记录卡片：海报 + 标题/副标题 + 细进度条 + 已看百分比 + 右侧 X 删除。 */
@Composable
private fun HistoryRecordCard(vm: AppViewModel, item: com.misatv.compose.data.HistoryItem) {
    val actions = LocalAppActions.current
    val episodeName = item.vod.episodes.getOrNull(item.episodeIndex)?.name
        ?: item.vod.remarks.ifBlank { "第 ${item.episodeIndex + 1} 集" }
    val progress = if (item.duration > 0) (item.position.toFloat() / item.duration).coerceIn(0f, 1f) else 0f
    val pct = (progress * 100).toInt()
    Surface(
        color = Color.White,
        shape = RoundedCornerShape(20.dp),
        shadowElevation = 3.dp,
        modifier = Modifier.fillMaxWidth().clickable {
            actions.openPlayer(item.vod, item.vod.episodes.getOrNull(item.episodeIndex))
        },
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            // 左侧海报
            Surface(shape = RoundedCornerShape(12.dp), modifier = Modifier.size(width = 78.dp, height = 104.dp)) {
                if (item.vod.pic.isNotBlank()) {
                    AsyncImage(item.vod.pic, item.vod.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Movie, null, tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), modifier = Modifier.size(30.dp))
                    }
                }
            }
            Spacer(Modifier.width(14.dp))
            // 标题 + 副标题 + 进度 + 状态
            Column(Modifier.weight(1f)) {
                Text(item.vod.name, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(episodeName, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))) {
                    Box(Modifier.fillMaxWidth(progress.coerceAtLeast(0f)).height(4.dp)
                        .clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.primary))
                }
                Spacer(Modifier.height(8.dp))
                Text("已看 $pct% · ${relativeTime(item.updatedAt)}", fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
            }
            Spacer(Modifier.width(6.dp))
            IconButton(onClick = { vm.repo.removeHistory(item.vod.id) }) {
                Icon(Icons.Default.Close, "删除记录", tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** 相对时间：刚刚 / N 分钟前 / N 小时前 / N 天前。 */
private fun relativeTime(updatedAt: Long): String {
    if (updatedAt <= 0) return "刚刚"
    val diff = System.currentTimeMillis() - updatedAt
    return when {
        diff < 60_000L -> "刚刚"
        diff < 3_600_000L -> "${diff / 60_000}分钟前"
        diff < 86_400_000L -> "${diff / 3_600_000}小时前"
        else -> "${diff / 86_400_000}天前"
    }
}

@Composable
private fun SegmentTab(icon: ImageVector, label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    val color by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.66f), label = "segColor")
    Surface(shape = RoundedCornerShape(11.dp), color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else androidx.compose.ui.graphics.Color.Transparent,
        modifier = Modifier.clickable(onClick = onClick)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = color, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(7.dp))
            Text(label, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, color = color)
            if (count > 0) {
                Spacer(Modifier.width(6.dp))
                Text("$count", fontSize = 11.sp, color = color.copy(alpha = 0.7f))
            }
        }
    }
}

fun formatTime(ms: Long): String {
    val total = ms / 1000
    return "%02d:%02d:%02d".format(total / 3600, (total % 3600) / 60, total % 60)
}
