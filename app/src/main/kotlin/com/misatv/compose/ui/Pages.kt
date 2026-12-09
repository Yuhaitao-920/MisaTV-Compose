package com.misatv.compose.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.misatv.compose.data.DemoCatalog

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun HomePage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    val sites by vm.repo.sites.collectAsState()
    val spider by vm.repo.spiderState.collectAsState()
    var showFilter by remember { mutableStateOf(false) }
    var selectedFilters by remember { mutableStateOf(emptyMap<String, String>()) }

    LaunchedEffect(vm.site?.key, vm.category, vm.page) { vm.loadHome() }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            PageTitle(
                "发现",
                if (sites.isEmpty()) "演示数据 · 去「设置」导入订阅" else "${sites.size} 个站点 · ${spider.status}",
                actions = {
                    IconButton(onClick = { showFilter = true }) { Icon(Icons.Default.FilterList, "筛选") }
                    IconButton(onClick = { actions.go("subscription") }) { Icon(Icons.Default.Add, "导入订阅") }
                },
            )
        }
        if (sites.isNotEmpty()) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp)) {
                    items(sites) { site ->
                        androidx.compose.material3.FilterChip(
                            selected = vm.site?.key == site.key,
                            onClick = { vm.switchSite(site) },
                            label = { Text(site.displayName) },
                            shape = RoundedCornerShape(999.dp),
                        )
                    }
                }
            }
        }
        item {
            Box(
                Modifier.fillMaxWidth().height(168.dp).padding(horizontal = 20.dp, vertical = 12.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Brush.horizontalGradient(listOf(Color(0xFF25331F), Color(0xFF121A12))))
                    .clickable { vm.home.items.firstOrNull()?.let { actions.openDetail(it) } },
                contentAlignment = Alignment.CenterStart,
            ) {
                Column(Modifier.padding(24.dp)) {
                    Text("今日精选", style = MaterialTheme.typography.headlineSmall, color = Color.White)
                    Spacer(Modifier.height(6.dp))
                    Text("发现值得一看的影剧佳作", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f))
                }
            }
        }
        stickyHeader {
            Surface(color = MaterialTheme.colorScheme.background) {
                Column {
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp)) {
                        items(vm.home.categories) { c ->
                            androidx.compose.material3.FilterChip(
                                selected = vm.category == c.id,
                                onClick = { vm.switchCategory(c.id) },
                                label = { Text(c.name) },
                                shape = RoundedCornerShape(999.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
        }
        if (vm.homeLoading) {
            item { LoadingBox("正在加载「${vm.site?.displayName ?: "演示数据"}」…") }
        } else if (vm.homeError != null) {
            item {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("加载失败：${vm.homeError}", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = { vm.loadHome() }) { Text("重试") }
                }
            }
        } else if (vm.home.items.isEmpty()) {
            item {
                EmptyState(
                    Icons.Default.Movie,
                    "把你的源带进来",
                    "MisaTV 不内置任何影视源。导入你自己的 TVBox 订阅后，即可浏览、搜索与播放。数据只保存在本机。",
                    "导入订阅",
                ) { actions.go("subscription") }
            }
        } else {
            items(vm.home.items.chunked(4)) { row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { vod ->
                        Box(Modifier.weight(1f)) {
                            PosterCard(vod, { actions.openDetail(vod) })
                        }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    IconButton(onClick = { vm.switchPage(vm.page - 1) }, enabled = vm.page > 1) {
                        Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, "上一页")
                    }
                    Text("第 ${vm.page} / ${vm.home.pageCount} 页", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 12.dp))
                    IconButton(onClick = { vm.switchPage(vm.page + 1) }, enabled = vm.page < vm.home.pageCount) {
                        Icon(androidx.compose.material.icons.Icons.Default.PlayArrow, "下一页")
                    }
                }
            }
        }
    }

    if (showFilter) {
        AlertDialog(
            onDismissRequest = { showFilter = false },
            title = { Text("筛选") },
            text = {
                Column {
                    if (vm.home.filters.isEmpty()) {
                        Text("当前分类没有可用的筛选项", style = MaterialTheme.typography.bodySmall)
                    } else {
                        vm.home.filters.forEach { group ->
                            Text(group.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(group.values) { value ->
                                    FilterChip(
                                        selected = selectedFilters[group.name] == value,
                                        onClick = { selectedFilters = selectedFilters + (group.name to value) },
                                        label = { Text(value) },
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showFilter = false; vm.loadHome() }) { Text("应用") }
            },
            dismissButton = {
                TextButton(onClick = { selectedFilters = emptyMap(); showFilter = false }) { Text("清空") }
            },
        )
    }
}

@Composable
fun SearchPage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    var input by remember { mutableStateOf(vm.searchText) }
    val hot = listOf("电影", "电视剧", "动漫", "综艺")

    LaunchedEffect(vm.pendingSearch) {
        vm.pendingSearch?.let { query ->
            input = query
            vm.search(query)
            vm.pendingSearch = null
        }
    }

    Column(Modifier.fillMaxSize()) {
        PageTitle("搜索", "输入片名，跨站点搜索")
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("搜索片名 / 演员") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                keyboardActions = KeyboardActions(onSearch = { vm.search(input) }),
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { vm.search(input) }) { Text("搜索") }
        }
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp)) {
            items(hot) { word ->
                androidx.compose.material3.AssistChip(onClick = { input = word; vm.search(word) }, label = { Text(word) })
            }
        }
        if (vm.searchLoading) LoadingBox("正在搜索…")
        else if (vm.searchResults.isEmpty()) EmptyState(Icons.Default.Search, "还没有搜索结果", "输入片名后点击搜索，或在首页打开详情后点演员/推荐进入全源搜索。")
        else LazyColumn {
            item { SectionHeader("搜索结果 · ${vm.searchResults.size}") }
            items(vm.searchResults.chunked(3)) { row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { vod -> Box(Modifier.weight(1f)) { PosterCard(vod, { actions.openDetail(vod) }) } }
                }
            }
        }
    }
}

@Composable
fun LivePage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    val channels = remember { DemoCatalog.channels() }
    val groups = listOf("全部") + channels.map { it.group }.distinct()
    val shown = if (vm.liveGroup == "全部") channels else channels.filter { it.group == vm.liveGroup }

    Column(Modifier.fillMaxSize()) {
        PageTitle("直播", "本地播放，不内置任何直播源")
        ChipRow(groups, vm.liveGroup, onSelect = { vm.liveGroup = it })
        LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp)) {
            items(shown) { channel ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 5.dp)
                        .clickable { actions.openLivePlayer(channel) },
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f), modifier = Modifier.size(42.dp)) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Default.LiveTv, null, tint = MaterialTheme.colorScheme.primary) }
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(channel.name, style = MaterialTheme.typography.titleSmall)
                            Text(channel.group, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                        }
                        Text("播放", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
fun LibraryPage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    var tab by remember { mutableStateOf(0) }
    val history by vm.repo.history.collectAsState()
    val favorites by vm.repo.favorites.collectAsState()

    Column(Modifier.fillMaxSize()) {
        PageTitle("追片", "看过的和想看的，都在这里")
        TabRow(selectedTabIndex = tab) {
            listOf("历史", "收藏", "下载").forEachIndexed { i, label ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label) })
            }
        }
        when (tab) {
            0 -> if (history.isEmpty()) EmptyState(Icons.Default.History, "暂无观看历史", "播放视频后会自动记录进度。")
            else LazyColumn {
                items(history) { item ->
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 5.dp).clickable { actions.openPlayer(item.vod, item.vod.episodes.getOrNull(item.episodeIndex)) }) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(item.vod.name, style = MaterialTheme.typography.titleSmall)
                                Text("第 ${item.episodeIndex + 1} 集 · ${formatTime(item.position)}", style = MaterialTheme.typography.bodySmall)
                            }
                            IconButton(onClick = { vm.repo.clearHistory() }) { Icon(Icons.Default.Block, "清空") }
                        }
                    }
                }
            }
            1 -> if (favorites.isEmpty()) EmptyState(Icons.Default.Star, "还没有收藏", "在详情页点击收藏，之后可以在这里快速找到。")
            else LazyColumn {
                items(favorites.chunked(3)) { row ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { vod -> Box(Modifier.weight(1f)) { PosterCard(vod, { actions.openDetail(vod) }) } }
                    }
                }
            }
            else -> Column(Modifier.fillMaxSize()) {
                EmptyState(Icons.Default.Download, "下载管理", "查看本地下载与缓存任务。")
                Button(onClick = { actions.go("downloads") }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("打开下载管理") }
            }
        }
    }
}

fun formatTime(ms: Long): String {
    val total = ms / 1000
    return "%02d:%02d:%02d".format(total / 3600, (total % 3600) / 60, total % 60)
}

@Composable
fun FeaturesPage() {
    val actions = LocalAppActions.current
    val vm = LocalAppActions.current.vm
    val prefs = vm.repo.prefs
    var remote by remember { mutableStateOf(prefs.remoteSpider) }
    var danmaku by remember { mutableStateOf(prefs.danmakuEnabled) }

    LazyColumn(Modifier.fillMaxSize()) {
        item { PageTitle("功能", "一次设置、长期生效的开关") }
        item {
            val features = listOf(
                Triple(Icons.Default.FilterList, "内容过滤") { actions.go("contentFilter") },
                Triple(Icons.Default.Cloud, "网盘登录") { actions.go("driveLogin") },
                Triple(Icons.Default.VideoLibrary, "本地媒体库") { actions.go("mediaLibrary") },
                Triple(Icons.Default.Sync, "数据同步") { actions.go("sync") },
                Triple(Icons.Default.Download, "视频下载") { actions.go("videoDownloads") },
                Triple(Icons.Default.LiveTv, "直播 EPG") { actions.go("live") },
                Triple(Icons.Default.Subscriptions, "订阅与站点") { actions.go("subscription") },
                Triple(Icons.Default.Settings, "运行日志") { actions.go("logs") },
            )
            items@ for (i in features.indices step 2) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(2) { j ->
                        val index = i + j
                        if (index < features.size) {
                            val (icon, label, click) = features[index]
                            Box(Modifier.weight(1f)) {
                                GlassPanel(modifier = Modifier.clickable { click() }) {
                                    Column(Modifier.padding(16.dp).height(76.dp), verticalArrangement = Arrangement.SpaceBetween) {
                                        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                                        Text(label, style = MaterialTheme.typography.titleSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        item {
            SettingRow(Icons.Default.Tune, "远程 Spider", "允许加载订阅中的 JAR / 加固壳蜘蛛", trailing = {
                Checkbox(checked = remote, onCheckedChange = { remote = it; prefs.remoteSpider = it })
            })
        }
        item {
            SettingRow(Icons.Default.PlayArrow, "弹幕", "播放页显示弹幕层", trailing = {
                Checkbox(checked = danmaku, onCheckedChange = { danmaku = it; prefs.danmakuEnabled = it })
            })
        }
    }
}

@Composable
fun SettingsPage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    val prefs = vm.repo.prefs
    val spider by vm.repo.spiderState.collectAsState()
    var url by remember { mutableStateOf(prefs.subscriptionUrl) }
    var immersive by remember { mutableStateOf(prefs.immersiveMode) }
    val scope = rememberCoroutineScope()

    LazyColumn(Modifier.fillMaxSize()) {
        item { PageTitle("设置", "本地优先 · 无账号 · 无遥测") }
        item { SectionHeader("订阅与站点") }
        item {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                singleLine = true,
                placeholder = { Text("https://example.com/subscription.json") },
                label = { Text("订阅地址") },
            )
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                Button(onClick = {
                    scope.launch {
                        vm.repo.importSubscription(url)
                        vm.site = vm.repo.sites.value.firstOrNull()
                        vm.loadHome()
                    }
                }) { Text("导入订阅") }
                Spacer(Modifier.width(10.dp))
                TextButton(onClick = { actions.go("siteList") }) { Text("站点管理") }
            }
        }
        item {
            SettingRow(Icons.Default.Refresh, "Spider 状态", spider.errorMessage ?: "状态：${spider.status}", onClick = {
                scope.launch {
                    vm.repo.sites.value.firstOrNull()?.spiderToken?.takeIf { it.isNotBlank() }?.let { vm.repo.prepareSpider(it) }
                }
            })
        }
        item { SectionHeader("播放与外观") }
        item {
            SettingRow(Icons.Default.PlayArrow, "播放器设置", "倍速、画面比例、字幕、手势", onClick = { actions.go("playerSettings") })
        }
        item {
            SettingRow(Icons.Default.Palette, "外观", "主题色、深浅色、导航栏", onClick = { actions.go("appearance") })
        }
        item {
            SettingRow(Icons.Default.Tune, "沉浸观影模式", "切换到 TV 大屏布局", trailing = {
                Checkbox(checked = immersive, onCheckedChange = { immersive = it; prefs.immersiveMode = it })
            })
        }
        item { SectionHeader("更多播放设置") }
        item {
            var autoNext by remember { mutableStateOf(true) }
            var autoLandscape by remember { mutableStateOf(true) }
            var autoSwitch by remember { mutableStateOf(true) }
            var rememberProgress by remember { mutableStateOf(true) }
            var cacheWhilePlaying by remember { mutableStateOf(false) }
            var adFree by remember { mutableStateOf(true) }
            listOf(
                "自动连播下一集" to autoNext,
                "播放时自动横屏" to autoLandscape,
                "自动换线路" to autoSwitch,
                "记住播放进度" to rememberProgress,
                "边播边缓存" to cacheWhilePlaying,
                "m3u8 去广告" to adFree,
            ).forEach { (label, checked) ->
                SettingRow(Icons.Default.PlayArrow, label, trailing = {
                    Checkbox(checked = checked, onCheckedChange = {
                        when (label) {
                            "自动连播下一集" -> autoNext = it
                            "播放时自动横屏" -> autoLandscape = it
                            "自动换线路" -> autoSwitch = it
                            "记住播放进度" -> rememberProgress = it
                            "边播边缓存" -> cacheWhilePlaying = it
                            "m3u8 去广告" -> adFree = it
                        }
                    })
                })
            }
        }
        item { SectionHeader("其他") }
        item { SettingRow(Icons.Default.Cloud, "网盘与扫码登录", onClick = { actions.go("driveLogin") }) }
        item { SettingRow(Icons.Default.Download, "下载管理", onClick = { actions.go("downloads") }) }
        item { SettingRow(Icons.Default.Settings, "运行日志", onClick = { actions.go("logs") }) }
        item { SettingRow(Icons.Default.Block, "关于与免责声明", onClick = { actions.go("about") }) }
        item { Spacer(Modifier.height(32.dp)) }
    }
}
