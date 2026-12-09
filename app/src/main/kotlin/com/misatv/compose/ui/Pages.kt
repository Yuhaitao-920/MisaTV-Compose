package com.misatv.compose.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 追片页：1:1 对应上游 library_page.dart（标题 + 历史/收藏分段Tab + 列表）。 */
@Composable
fun LibraryPage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    var tab by remember { mutableIntStateOf(0) }
    val history by vm.repo.history.collectAsState()
    val favorites by vm.repo.favorites.collectAsState()
    var query by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("追片", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.width(14.dp))
            Row(Modifier.background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(14.dp)).padding(4.dp)) {
                SegmentTab(Icons.Default.History, "历史", history.size, tab == 0) { tab = 0 }
                SegmentTab(Icons.Default.Favorite, "收藏", favorites.size, tab == 1) { tab = 1 }
            }
        }
        if (tab == 0) {
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 4.dp),
                singleLine = true, shape = RoundedCornerShape(999.dp),
                placeholder = { Text("搜索观看历史", fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Default.Search, null, modifier = Modifier.size(18.dp)) },
            )
            val shown = if (query.isBlank()) history else history.filter { it.vod.name.contains(query, true) }
            if (shown.isEmpty()) {
                EmptyState(Icons.Default.History, "暂无观看历史", "播放视频后会自动记录进度。")
            } else {
                LazyColumn(contentPadding = PaddingValues(horizontal = 28.dp, vertical = 8.dp)) {
                    items(shown) { item ->
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).clickable { actions.openPlayer(item.vod, item.vod.episodes.getOrNull(item.episodeIndex)) }) {
                            Column(Modifier.padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(item.vod.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                        Spacer(Modifier.height(3.dp))
                                        Text("第 ${item.episodeIndex + 1} 集 · ${formatTime(item.position)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                                    }
                                    IconButton(onClick = { vm.repo.clearHistory() }) { Icon(Icons.Default.Block, "清空") }
                                }
                                val progress = if (item.duration > 0) (item.position.toFloat() / item.duration).coerceIn(0f, 1f) else 0f
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(3.dp), color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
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
                    contentPadding = PaddingValues(horizontal = 28.dp, vertical = 8.dp),
                ) {
                    gridItems(favorites) { vod -> PosterCard(vod, { actions.openDetail(vod) }) }
                }
            }
        }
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
