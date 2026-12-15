package com.misatv.compose.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.misatv.compose.data.DemoCatalog
import com.misatv.compose.data.FocusMemory
import com.misatv.compose.data.Vod

private data class ImmersiveTab(val label: String, val filled: ImageVector, val outline: ImageVector)

private val immersiveTabs = listOf(
    ImmersiveTab("首页", Icons.Filled.Home, Icons.Outlined.Home),
    ImmersiveTab("搜索", Icons.Filled.Search, Icons.Outlined.Search),
    ImmersiveTab("直播", Icons.Filled.LiveTv, Icons.Outlined.LiveTv),
    ImmersiveTab("追片", Icons.Filled.VideoLibrary, Icons.Outlined.VideoLibrary),
    ImmersiveTab("功能", Icons.Filled.Widgets, Icons.Outlined.Widgets),
    ImmersiveTab("设置", Icons.Filled.Settings, Icons.Outlined.Settings),
)

// 沉浸模式尺寸（对应 ImmersiveMetrics）
private val gutter = 56.dp
private val heroCardWidth = 168.dp
private val wideCardWidth = 296.dp

/** 沉浸观影 TV 壳：可展开/收起的左侧 Rail + 内容区 + 遥控器方向键。 */
@Composable
fun ImmersiveShell(vm: AppViewModel) {
    var tab by remember { mutableIntStateOf(0) }
    var expanded by remember { mutableStateOf(false) }
    var timeText by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    // v137：对齐上游 focus_memory.dart——从详情页返回/列表变化后恢复到上次聚焦的 Tab。
    val focusMemory = remember { FocusMemory() }
    val tabFocus = remember { HashMap<String, FocusRequester>() }
    LaunchedEffect(Unit) {
        focusMemory.syncKeys(immersiveTabs.indices.map { "tab$it" }, fallback = "tab0")
        focusMemory.restoreTarget("tab0")?.let { key -> tabFocus[key]?.requestFocus() }
        focus.requestFocus()
        while (true) {
            timeText = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
            kotlinx.coroutines.delay(30_000)
        }
    }
    val railWidth = if (expanded) 232.dp else 76.dp

    Box(Modifier.fillMaxSize().background(Color(0xFF0B0F0A))) {
        Row(Modifier.fillMaxSize()) {
            // 左侧 Rail
            Column(
                Modifier
                    .fillMaxHeight()
                    .width(railWidth)
                    .background(Brush.verticalGradient(listOf(Color(0xF2292F26), Color(0xF21B2218))))
                    .focusRequester(focus)
                    .focusable()
                    .onKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                        when (event.key) {
                            Key.DirectionLeft -> { tab = (tab - 1).coerceAtLeast(0); true }
                            Key.DirectionRight -> { tab = (tab + 1).coerceAtMost(immersiveTabs.lastIndex); true }
                            Key.DirectionUp -> { tab = (tab - 1).coerceAtLeast(0); true }
                            Key.DirectionDown -> { tab = (tab + 1).coerceAtMost(immersiveTabs.lastIndex); true }
                            else -> false
                        }
                    },
            ) {
                Spacer(Modifier.height(28.dp))
                if (expanded) {
                    Text("MisaTV", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp).clickable { expanded = !expanded })
                } else {
                    Text("M", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 26.dp, vertical = 12.dp).clickable { expanded = !expanded })
                }
                Spacer(Modifier.height(12.dp))
                immersiveTabs.forEachIndexed { index, item ->
                    val selected = tab == index
                    val focusKey = "tab$index"
                    val itemFocus = tabFocus.getOrPut(focusKey) { FocusRequester() }
                    val interaction = remember { MutableInteractionSource() }
                    val focused by interaction.collectIsFocusedAsState()
                    LaunchedEffect(focused) { if (focused) focusMemory.remember(focusKey) }
                    Surface(
                        color = when {
                            selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
                            focused -> Color.White.copy(alpha = 0.10f)
                            else -> Color.Transparent
                        },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
                            .focusRequester(itemFocus)
                            .focusable(interactionSource = interaction)
                            .clickable { tab = index; expanded = selected.not() },
                    ) {
                        Row(Modifier.padding(horizontal = if (expanded) 20.dp else 22.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (selected) item.filled else item.outline, item.label,
                                tint = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.62f),
                                modifier = Modifier.size(26.dp))
                            if (expanded) {
                                Spacer(Modifier.width(12.dp))
                                Text(item.label, fontSize = 14.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.72f))
                            }
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                if (expanded) {
                    Text(timeText, fontSize = 14.sp, color = Color.White.copy(alpha = 0.5f),
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
                }
            }
            // 内容区
            Box(Modifier.fillMaxSize().weight(1f)) {
                when (tab) {
                    0 -> ImmersiveHomePage(vm)
                    1 -> ImmersiveSearchPage(vm)
                    2 -> ImmersiveLivePage(vm)
                    3 -> ImmersiveLibraryPage(vm)
                    4 -> ImmersiveFeaturesPage()
                    else -> ImmersiveSettingsPage(vm)
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 沉浸首页：Hero 大图 + 继续观看宽卡 + 分类 chips + 多排海报货架
// 1:1 对齐 immersive_home_page.dart
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun ImmersiveHomePage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    val sites by vm.repo.sites.collectAsState()
    val continueHistory by vm.repo.history.collectAsState()
    // 上游 _load()：items.take(6) 作为 Hero 轮播，items.take(24) 作为「当前源 · 热门」货架。
    val heroItems = remember(vm.home.items) { vm.home.items.take(6) }
    var showSitePicker by remember { mutableStateOf(false) }

    // 上游 _loadCategoryShelves()：首屏加载前 2 个分类的独立货架。
    LaunchedEffect(vm.site?.key, vm.home.items) {
        if (vm.home.items.isNotEmpty()) vm.loadCategoryShelves(2)
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF0B0F0A))) {
        val heroHeight = (maxHeight * 0.68f).coerceIn(340.dp, 720.dp)
        LazyColumn(Modifier.fillMaxSize()) {
            // Hero 轮播：对齐上游 ImmersiveHero(items: 前6条)。
            item {
                if (heroItems.isNotEmpty()) {
                    ImmersiveHeroCarousel(
                        vods = heroItems,
                        height = heroHeight,
                        siteName = vm.site?.displayName ?: "",
                        onOpen = { actions.openDetail(it) },
                        onSearch = { vm.requestSearch(it); actions.go("search") },
                    )
                } else {
                    Box(Modifier.fillMaxWidth().height(heroHeight).padding(gutter),
                        contentAlignment = Alignment.CenterStart) {
                        Text(if (sites.isEmpty()) "先在设置里导入订阅" else "当前源没有内容，可切换其它源或到搜索页检索",
                            color = Color.White.copy(alpha = 0.7f), fontSize = 20.sp)
                    }
                }
            }
            // 继续观看（宽卡货架）——上游插在 Hero 正下方。
            if (continueHistory.isNotEmpty()) {
                item {
                    ImmersiveShelf(title = "继续观看", trailing = "断点续播") {
                        continueHistory.take(8).forEach { h ->
                            WideCard(title = h.vod.name, subtitle = h.vod.episodes.getOrNull(h.episodeIndex)?.name ?: "正片",
                                poster = h.vod.pic, badge = "继续观看",
                                progress = if (h.duration > 0) h.position.toFloat() / h.duration else 0f,
                                onClick = { actions.openPlayer(h.vod, h.vod.episodes.getOrNull(h.episodeIndex)) })
                        }
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
            // 精选片库行：对齐上游「精选片库 + 仓库 + 当前源 + 共N部 + 刷新」。
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = gutter, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("精选片库", color = Color.White.copy(alpha = 0.44f), fontSize = 12.sp, letterSpacing = 1.4.sp)
                    Spacer(Modifier.width(10.dp))
                    Text("仓库", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { actions.go("subscription") })
                    Spacer(Modifier.width(6.dp))
                    Text(vm.site?.displayName ?: "选择源", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).clickable { showSitePicker = true })
                    if (vm.home.items.isNotEmpty()) Text("共 ${vm.home.items.size} 部", color = Color.White.copy(alpha = 0.42f), fontSize = 11.sp)
                    IconButton(onClick = { vm.loadHome(force = true) }) { Icon(Icons.Filled.Refresh, "刷新", tint = Color.White.copy(alpha = 0.52f)) }
                }
            }
            // 分类浏览
            item {
                Column(Modifier.padding(horizontal = gutter)) {
                    Text("分类浏览", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.W900)
                    Spacer(Modifier.height(4.dp))
                    Text("按分类探索", color = Color.White.copy(alpha = 0.42f), fontSize = 11.sp)
                }
            }
            item {
                LazyRow(Modifier.fillMaxWidth().height(54.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = gutter)) {
                    items(vm.home.categories) { cat ->
                        val selected = cat.name == vm.category
                        Surface(
                            color = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.height(44.dp).clickable { vm.switchCategory(cat.name) },
                        ) {
                            Box(Modifier.padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
                                Text(cat.name, color = if (selected) Color.Black else Color.White.copy(alpha = 0.8f),
                                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
            // 当前源 · 热门（对齐上游 items.take(24)）
            item {
                ImmersiveShelf(title = "当前源 · 热门") {
                    vm.home.items.take(24).forEach { vod ->
                        PosterShelfCard(vod = vod, onClick = { actions.openDetail(vod) })
                    }
                }
            }
            // 分类货架（上游 _loadCategoryShelves）
            items(vm.categoryShelves) { shelf ->
                ImmersiveShelf(title = shelf.title) {
                    shelf.items.forEach { vod -> PosterShelfCard(vod = vod, onClick = { actions.openDetail(vod) }) }
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }

    if (showSitePicker) {
        AlertDialog(
            onDismissRequest = { showSitePicker = false },
            title = { Text("切换源（${sites.size} 个）") },
            text = {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    items(sites) { s ->
                        Text(s.displayName, color = Color.White, fontSize = 14.sp,
                            modifier = Modifier.fillMaxWidth().clickable {
                                vm.switchSite(s); showSitePicker = false
                            }.padding(14.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSitePicker = false }) { Text("关闭") } },
        )
    }
}

/**
 * Hero 主推轮播：对齐上游 ImmersiveHero(items:)——前 6 条自动轮播，
 * 背景大图 + 底部渐变 + 标题/副标题 + 主按钮（查看详情）+ 次按钮（全源搜索）+ 页码圆点。
 */
@Composable
private fun ImmersiveHeroCarousel(
    vods: List<Vod>,
    height: androidx.compose.ui.unit.Dp,
    siteName: String,
    onOpen: (Vod) -> Unit,
    onSearch: (String) -> Unit,
) {
    val pagerState = rememberPagerState(pageCount = { vods.size })
    // 上游：大屏保留缓慢轮播，焦点/鼠标进入主按钮时暂停（这里用用户交互即停）。
    LaunchedEffect(pagerState.currentPage) {
        kotlinx.coroutines.delay(8000)
        if (!pagerState.isScrollInProgress) {
            pagerState.animateScrollToPage((pagerState.currentPage + 1) % vods.size)
        }
    }
    Box(Modifier.fillMaxWidth().height(height).padding(horizontal = gutter, vertical = 16.dp)) {
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
            val vod = vods[page]
            val gradientColors = listOf(Color(0xFF2E5038), Color(0xFF171420))
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp)).clickable { onOpen(vod) },
                contentAlignment = Alignment.BottomStart,
            ) {
                if (vod.pic.isNotBlank()) {
                    val ctx = LocalContext.current
                    val model = remember(vod.pic) {
                        val url = com.misatv.compose.spider.ImageRelay.wrap(vod.pic)
                        if (url != vod.pic) coil.request.ImageRequest.Builder(ctx).data(url)
                            .addHeader("Referer", "https://www.douban.com/").build() else vod.pic
                    }
                    AsyncImage(model, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(gradientColors)))
                }
                Box(Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000), Color(0xEE000000))),
                ))
                Column(Modifier.padding(32.dp)) {
                    Surface(color = MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(8.dp)) {
                        Text("主推", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(vod.name, color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.ExtraBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(8.dp))
                    val subtitle = listOf(vod.type, siteName).filter { it.isNotBlank() }.distinct().joinToString(" · ")
                    Text(subtitle, color = Color.White.copy(alpha = 0.72f), fontSize = 14.sp, maxLines = 1)
                    if (vod.description.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(vod.description, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Surface(color = MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.clickable { onOpen(vod) }) {
                            Row(Modifier.padding(horizontal = 24.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("查看详情", color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Surface(color = Color.White.copy(alpha = 0.16f), shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.clickable { onSearch(vod.name) }) {
                            Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Search, null, tint = Color.White, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("全源搜索", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
        // 页码圆点
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            repeat(vods.size) { idx ->
                Surface(
                    color = if (idx == pagerState.currentPage) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.35f),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.size(if (idx == pagerState.currentPage) 18.dp else 6.dp, 6.dp),
                ) {}
            }
        }
    }
}

/** 横向货架：标题 + 可横向滚动的卡片行。 */
@Composable
private fun ImmersiveShelf(title: String, trailing: String? = null, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = gutter), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (trailing != null) Text(trailing, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.82f),
                fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(10.dp))
        LazyRow(Modifier.fillMaxWidth().height(230.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = gutter)) {
            item { content() }
        }
    }
}

/** 竖版海报卡（聚焦放大 + 边框高亮）。 */
@Composable
private fun PosterShelfCard(vod: Vod, onClick: () -> Unit, historyPoster: Boolean = false) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val active = focused || hovered
    val scale by animateFloatAsState(if (active) 1.06f else 1f, label = "cardScale")
    val gradients = listOf(Color(0xFF2E5038) to Color(0xFF131C19), Color(0xFF4A3B62) to Color(0xFF171420),
        Color(0xFF5A4030) to Color(0xFF1C1713), Color(0xFF2B4A5C) to Color(0xFF111A1F))
    val (start, end) = gradients[kotlin.math.abs(vod.name.hashCode()) % gradients.size]
    Column(
        Modifier
            .width(heroCardWidth)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .focusable(interactionSource = interaction)
            .hoverable(interactionSource = interaction)
            .clickable { onClick() },
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.68f)
                .clip(RoundedCornerShape(12.dp))
                .border(if (active) 2.dp else 0.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)),
        ) {
            if (historyPoster) {
                // 历史条目按片名补图（对齐上游 immersive_history_page.dart 的 historyPoster: true）
                HistoryPosterImage(vod.name, vod.pic, Modifier.fillMaxSize(), placeholder = {
                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(start, end))), contentAlignment = Alignment.Center) {
                        Text(vod.name.take(1), color = Color.White.copy(alpha = 0.75f), fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    }
                })
            } else if (vod.pic.isNotBlank()) {
                AsyncImage(vod.pic, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(start, end))), contentAlignment = Alignment.Center) {
                    Text(vod.name.take(1), color = Color.White.copy(alpha = 0.75f), fontSize = 34.sp, fontWeight = FontWeight.Bold)
                }
            }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000)))))
            if (vod.remarks.isNotBlank()) {
                Text(vod.remarks, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).padding(8.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(vod.name, color = Color.White.copy(alpha = 0.9f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 横版宽卡（继续观看）。 */
@Composable
private fun WideCard(title: String, subtitle: String, badge: String, progress: Float, onClick: () -> Unit, poster: String = "") {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val active = focused || hovered
    val scale by animateFloatAsState(if (active) 1.04f else 1f, label = "wideScale")
    Column(
        Modifier.width(wideCardWidth)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .focusable(interactionSource = interaction)
            .hoverable(interactionSource = interaction)
            .clickable { onClick() },
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp))
            .border(if (active) 2.dp else 0.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp))) {
            // 继续观看宽卡按片名补图（对齐上游 historyPoster: entry.resume）
            HistoryPosterImage(title, poster, Modifier.fillMaxSize(), placeholder = {
                Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF2E5038), Color(0xFF131C19)))),
                    contentAlignment = Alignment.Center) {
                    Text(title.take(1), color = Color.White.copy(alpha = 0.7f), fontSize = 40.sp, fontWeight = FontWeight.Bold)
                }
            })
            Surface(color = MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(6.dp),
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
                Text(badge, color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
            }
            Box(Modifier.fillMaxWidth().height(4.dp).align(Alignment.BottomCenter).background(Color.White.copy(alpha = 0.3f))) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 沉浸搜索页：大标题 + 大搜索框 + 历史 chips + 结果网格
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun ImmersiveSearchPage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    var query by remember { mutableStateOf(vm.searchText) }
    Column(Modifier.fillMaxSize().background(Color(0xFF0B0F0A)).padding(horizontal = gutter, vertical = 24.dp)) {
        Text("搜索", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("输入片名、演员或分类", color = Color.White.copy(alpha = 0.4f)) },
                singleLine = true,
                modifier = Modifier.weight(1f).height(60.dp),
                textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 18.sp),
            )
            Spacer(Modifier.width(12.dp))
            Surface(color = MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(14.dp),
                modifier = Modifier.height(60.dp).width(120.dp).clickable { vm.search(query) }) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("搜索", color = Color.Black, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
            }
        }
        Spacer(Modifier.height(24.dp))
        if (vm.searchHistory.isNotEmpty()) {
            Text("最近搜索", color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(vm.searchHistory) { key ->
                    Surface(color = Color.White.copy(alpha = 0.08f), shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.clickable { query = key; vm.search(key) }) {
                        Text(key, color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Text(if (vm.searchResults.isEmpty()) "输入关键词开始搜索" else "搜索结果 · ${vm.searchResults.size}",
            color = Color.White.copy(alpha = 0.7f), fontSize = 16.sp)
        Spacer(Modifier.height(12.dp))
        LazyColumn(Modifier.fillMaxSize()) {
            items(vm.searchResults.chunked(6)) { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    row.forEach { vod -> Box(Modifier.weight(1f)) { PosterShelfCard(vod, { actions.openDetail(vod) }) } }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 沉浸直播页：分组 chips + 频道网格（大卡片）
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun ImmersiveLivePage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    val channels = remember { DemoCatalog.channels() }
    val groups = listOf("全部") + channels.map { it.group }.distinct()
    Column(Modifier.fillMaxSize().background(Color(0xFF0B0F0A)).padding(horizontal = gutter, vertical = 24.dp)) {
        Text("直播", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(16.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(groups) { g ->
                val selected = g == vm.liveGroup
                Surface(color = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(999.dp), modifier = Modifier.clickable { vm.liveGroup = g }) {
                    Text(g, color = if (selected) Color.Black else Color.White.copy(alpha = 0.8f), fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        val shown = if (vm.liveGroup == "全部") channels else channels.filter { it.group == vm.liveGroup }
        LazyColumn(Modifier.fillMaxSize()) {
            items(shown.chunked(5)) { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    row.forEach { ch ->
                        Surface(color = Color.White.copy(alpha = 0.06f), shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(90.dp).clickable { actions.openLivePlayer(ch) }) {
                            Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.Center) {
                                Text(ch.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(4.dp))
                                Text(ch.group, color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 沉浸追片页：历史/收藏分段 + 大卡片
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun ImmersiveLibraryPage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    var tab by remember { mutableIntStateOf(0) }
    val history by vm.repo.history.collectAsState()
    val favorites by vm.repo.favorites.collectAsState()
    Column(Modifier.fillMaxSize().background(Color(0xFF0B0F0A)).padding(horizontal = gutter, vertical = 24.dp)) {
        Text("追片", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf("观看历史", "我的收藏").forEachIndexed { i, label ->
                val selected = tab == i
                Surface(color = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(999.dp), modifier = Modifier.clickable { tab = i }) {
                    Text(label, color = if (selected) Color.Black else Color.White.copy(alpha = 0.8f), fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp))
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        LazyColumn(Modifier.fillMaxSize()) {
            if (tab == 0) {
                if (history.isEmpty()) {
                    item { Text("还没有观看历史", color = Color.White.copy(alpha = 0.6f), fontSize = 16.sp) }
                } else {
                    items(history.chunked(5)) { row ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            row.forEach { h -> Box(Modifier.weight(1f)) { PosterShelfCard(h.vod, { actions.openDetail(h.vod) }, historyPoster = true) } }
                        }
                    }
                }
            } else {
                if (favorites.isEmpty()) {
                    item { Text("还没有收藏", color = Color.White.copy(alpha = 0.6f), fontSize = 16.sp) }
                } else {
                    items(favorites.chunked(5)) { row ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            row.forEach { vod -> Box(Modifier.weight(1f)) { PosterShelfCard(vod, { actions.openDetail(vod) }) } }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ImmersiveFeaturesPage() = FeaturesPage()

@Composable
fun ImmersiveSettingsPage(vm: AppViewModel) = SettingsPage(vm)

@Composable
fun ImmersiveCategoryPage(vm: AppViewModel) = HomePage(vm)

@Composable
fun ImmersiveFavoritesPage(vm: AppViewModel) = LibraryPage(vm)

@Composable
fun ImmersiveHistoryPage(vm: AppViewModel) = LibraryPage(vm)
