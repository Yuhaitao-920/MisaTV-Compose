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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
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
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    val vod = vm.detail
    var favorite by remember { mutableStateOf(vod?.let { vm.repo.isFavorite(it.id) } ?: false) }
    // 详情头简介展开/收起（对齐参考样式：长简介先折叠，点「展开」看全文）
    var descExpanded by remember(vod?.id) { mutableStateOf(false) }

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
                            val desc = vod.description.ifBlank { "暂无简介" }
                            Text(
                                desc,
                                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                                color = heroBody,
                                maxLines = if (descExpanded) Int.MAX_VALUE else 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (desc.length > 48) {
                                Text(
                                    if (descExpanded) "收起" else "展开",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.clickable { descExpanded = !descExpanded }.padding(vertical = 2.dp),
                                )
                            }
                        }
                    }
                    // 操作按钮（对齐上游：播放按钮宽一些，含网盘登录入口）
                    Row(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        // 用显式胶囊 Surface：保证始终是带文字的宽按钮，不会被压成一个纯绿圆块。
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1.2f).height(48.dp).clickable {
                                // 详情可能仍在异步加载，剧集为空时先补详情再进播放，避免"无可播剧集"卡死。
                                if (vod.episodes.isEmpty()) {
                                    kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.Main) {
                                        val fresh = withContext(kotlinx.coroutines.Dispatchers.IO) { vm.repo.detail(vod) }
                                        if (fresh.episodes.isNotEmpty()) vm.detail = fresh
                                        actions.openPlayer(if (fresh.episodes.isNotEmpty()) fresh else vod, fresh.episodes.firstOrNull())
                                    }
                                } else actions.openPlayer(vod, vod.episodes.firstOrNull())
                            },
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("播放", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        // 次要入口：网盘登录 / 搜索（小方按钮，不抢主播放按钮视觉）
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.size(48.dp).clickable {
                                val flag = vod.episodes.firstOrNull()?.flag ?: ""
                                vm.pendingLoginProvider = vm.repo.detectDriveProvider(flag).ifBlank { "quark" }
                                actions.go("driveLogin")
                            },
                        ) { Box(Modifier.fillMaxSize(), Alignment.Center) { Icon(Icons.Default.Cloud, "网盘登录", tint = MaterialTheme.colorScheme.onSurface) } }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.size(48.dp).clickable { vm.requestSearch(vod.name); actions.go("shell") },
                        ) { Box(Modifier.fillMaxSize(), Alignment.Center) { Icon(Icons.Default.Search, "搜索", tint = MaterialTheme.colorScheme.onSurface) } }
                    }
                }
            }
            // 选集：对齐上游按线路（vod_play_from）分组，Tab 切换后显示该线路集数。
            if (vod.episodes.isNotEmpty()) {
                val flags = remember(vod.episodes) { vod.episodes.map { it.flag.ifBlank { "默认" } }.distinct() }
                var selectedFlag by remember(vod.id) { mutableStateOf(flags.firstOrNull() ?: "默认") }
                val loggedCookies = vm.repo.driveCookies()
                Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("选集", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                        Spacer(Modifier.width(8.dp))
                        Text("共 ${vod.episodes.size} 话", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                    }
                    Spacer(Modifier.height(6.dp))
                    // 线路 Tab（横向滚动）
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                            flags.forEach { flag ->
                                val selected = flag == selectedFlag
                                val provider = vm.repo.detectDriveProvider(flag)
                                val needLogin = provider.isNotBlank() && loggedCookies[provider].isNullOrBlank()
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.clickable { selectedFlag = flag },
                                ) {
                                    Row(Modifier.padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (selected) Icon(Icons.Default.Check, null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onPrimary)
                                        Text(flag, fontSize = 13.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                                        if (needLogin) {
                                            Spacer(Modifier.width(5.dp))
                                            Text("需登录", fontSize = 10.sp, color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                    }
                    Spacer(Modifier.height(6.dp))
                    // 当前线路的网盘登录提示
                    val currentProvider = vm.repo.detectDriveProvider(selectedFlag)
                    if (currentProvider.isNotBlank() && loggedCookies[currentProvider].isNullOrBlank()) {
                        androidx.compose.material3.Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth().clickable {
                                vm.pendingLoginProvider = currentProvider
                                actions.go("driveLogin")
                            },
                        ) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Cloud, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                                Spacer(Modifier.width(8.dp))
                                Text("「$selectedFlag」需登录网盘，点此登录", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    // 该线路集数：单列垂直列表，每个集数独占一整行（对齐参考样式）。
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        vod.episodes.filter { (it.flag.ifBlank { "默认" }) == selectedFlag }.forEach { ep ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .clickable { actions.openPlayer(vod, ep) },
                            ) {
                                Text(
                                    ep.name,
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                )
                            }
                        }
                    }
                }
            }
            // 演职员：导演 + 主演，横向圆形头像卡片（对齐参考样式）。
            val staff = remember(vod.id) {
                val directors = vod.director.split("，", ",", "/", "、").map { it.trim() }.filter { it.isNotBlank() }
                val actors = vod.actor.split("，", ",", "/", "、").map { it.trim() }.filter { it.isNotBlank() }
                (directors.map { "导演" to it } + actors.map { "演员" to it }).take(12)
            }
            if (staff.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 12.dp)) {
                    Text("演职员", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        staff.forEach { (role, name) ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(72.dp)) {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                    modifier = Modifier.size(64.dp),
                                ) {
                                    Box(Modifier.fillMaxSize(), Alignment.Center) {
                                        Text(name.take(1), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(name, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
                                Text(role, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                            }
                        }
                    }
                }
            }
            // 相关推荐：Tab（视频 / 相关推荐），对齐参考样式。
            var recommendTab by remember(vod.id) { mutableStateOf("相关推荐") }
            Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    listOf("视频", "相关推荐").forEach { tab ->
                        val active = tab == recommendTab
                        Column(horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable { recommendTab = tab }) {
                            Text(tab, fontSize = if (active) 17.sp else 15.sp,
                                fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium,
                                color = if (active) MaterialTheme.colorScheme.onSurface
                                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
                            if (active) {
                                Spacer(Modifier.height(4.dp))
                                Box(Modifier.size(width = 24.dp, height = 3.dp).clip(RoundedCornerShape(2.dp))
                                    .background(MaterialTheme.colorScheme.primary))
                            }
                        }
                    }
                }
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
