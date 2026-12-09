package com.misatv.compose.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.misatv.compose.data.DemoCatalog
import com.misatv.compose.data.DownloadItem
import com.misatv.compose.data.Vod

/**
 * 详情页：1:1 对应上游 detail_page.dart 常规模式。
 * 背景大图 + 顶部栏 + 详情头（海报/标题/元信息/简介/按钮）+ 选集 + 相关推荐。
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun DetailPage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val vod = vm.detail
    var favorite by remember { mutableStateOf(vod?.let { vm.repo.isFavorite(it.id) } ?: false) }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(vod?.id) {
        val current = vod ?: return@LaunchedEffect
        vm.loadDetail(current)
    }

    if (vod == null) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { Text("内容不存在") }
        return
    }

    val related = remember(vod.name) { DemoCatalog.home("推荐").items.filter { it.id != vod.id }.take(12) }
    val bg = MaterialTheme.colorScheme.background
    // 浅色主题下详情头是浅色背景，白字会看不清 → 跟随主题选文字色。
    val isLight = (0.299f * bg.red + 0.587f * bg.green + 0.114f * bg.blue) > 0.5f
    val heroTitle = if (isLight) MaterialTheme.colorScheme.onSurface else Color.White
    val heroBody = if (isLight) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f) else Color.White.copy(alpha = 0.82f)
    val heroIcon = if (isLight) MaterialTheme.colorScheme.onSurface else Color.White

    Box(Modifier.fillMaxSize().background(bg)) {
        // 可滚动内容
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            // 背景大图区（含顶部栏 + 详情头）
            Box(Modifier.fillMaxWidth()) {
                // 背景
                Box(Modifier.fillMaxWidth().height(440.dp)) {
                    if (vod.pic.isNotBlank()) {
                        AsyncImage(vod.pic, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Box(Modifier.fillMaxSize().background(bg.copy(alpha = 0.45f)))
                    Box(Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(bg.copy(alpha = 0.1f), bg.copy(alpha = 0.6f), bg),
                        )
                    ))
                }
                Column {
                    // 顶部栏
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { actions.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = heroIcon) }
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { favorite = !favorite; vm.repo.toggleFavorite(vod) }) {
                            Icon(if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "收藏", tint = if (favorite) Color(0xFFFF6B6B) else heroIcon)
                        }
                        IconButton(onClick = {
                            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                            cm?.setPrimaryClip(android.content.ClipData.newPlainText("片名", "${vod.name} ${vod.id}"))
                            copied = true
                        }) { Icon(Icons.Default.ContentCopy, "复制", tint = if (copied) MaterialTheme.colorScheme.primary else heroIcon) }
                    }
                    // 详情头
                    Row(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 16.dp)) {
                        // 海报 210dp（2:3）+ 圆角20 + 阴影
                        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f), shadowElevation = 20.dp,
                            modifier = Modifier.width(210.dp).aspectRatio(2f / 3f)) {
                            if (vod.pic.isNotBlank()) {
                                AsyncImage(vod.pic, vod.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                        }
                        Spacer(Modifier.width(20.dp))
                        Column(Modifier.weight(1f)) {
                            Text(vod.name, fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.ExtraBold, color = heroTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(vod.year, vod.area, vod.type, vod.remarks).filter { it.isNotBlank() }.take(5).forEach { MetaPill(it) }
                            }
                            Spacer(Modifier.height(12.dp))
                            if (vod.director.isNotBlank()) Text("导演 ${vod.director}", style = MaterialTheme.typography.bodySmall, color = heroBody)
                            if (vod.actor.isNotBlank()) Text("主演 ${vod.actor}", style = MaterialTheme.typography.bodySmall, color = heroBody, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(12.dp))
                            Text(vod.description.ifBlank { "暂无简介" }, style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp), color = heroBody, maxLines = 5, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    // 操作按钮
                    Row(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { actions.openPlayer(vod, vod.episodes.firstOrNull()) }, modifier = Modifier.weight(1.2f)) {
                            Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("立即播放")
                        }
                        FilledTonalButton(onClick = { vm.requestSearch(vod.name); actions.go("shell") }) {
                            Icon(Icons.Default.Search, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("全源搜索")
                        }
                    }
                }
            }
            // 选集
            if (vod.episodes.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 12.dp)) {
                    Text("选集 · ${vod.episodes.size} 集", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(10.dp))
                    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        vod.episodes.forEachIndexed { i, ep ->
                            Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), modifier = Modifier.clickable { actions.openPlayer(vod, ep) }) {
                                Text(ep.name, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                            }
                        }
                    }
                }
            }
            // 相关推荐
            Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 12.dp)) {
                Text("相关推荐", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(10.dp))
            }
            androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(minSize = 160.dp),
                modifier = Modifier.fillMaxWidth().height((related.size / 3 * 260 + 300).coerceAtLeast(400).dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(horizontal = 32.dp, vertical = 4.dp),
                userScrollEnabled = false,
            ) {
                items(related) { item -> PosterCard(item, { actions.openDetail(item) }) }
            }
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun MetaPill(text: String, highlight: Boolean = false) {
    val bg = MaterialTheme.colorScheme.background
    val isLight = (0.299f * bg.red + 0.587f * bg.green + 0.114f * bg.blue) > 0.5f
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (highlight) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                else if (isLight) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                else Color.White.copy(alpha = 0.15f),
    ) {
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            color = if (highlight) MaterialTheme.colorScheme.primary
                    else if (isLight) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
                    else Color.White.copy(alpha = 0.9f),
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp))
    }
}
