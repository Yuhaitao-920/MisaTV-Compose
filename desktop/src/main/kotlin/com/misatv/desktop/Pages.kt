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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 页面统一标题。 */
@Composable
internal fun PageTitle(title: String, subtitle: String = "") {
    Column {
        Text(title, color = AppColors.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(subtitle, color = AppColors.TextMuted, fontSize = 13.sp)
        }
    }
}

@Composable
internal fun EmptyHint(text: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = AppColors.TextMuted, fontSize = 14.sp)
    }
}

/** ==================== 搜索页：全站并发搜索 + 实时回填 ==================== */
@Composable
fun SearchPage(
    appState: AppState,
    initialQuery: String? = null,
    onQueryConsumed: () -> Unit = {},
) {
    var input by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<AppState.SearchHit>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var sourceFilter by remember { mutableStateOf<String?>(null) }
    val history by appState.searchHistory.collectAsState()
    val searchScroll = rememberScrollState()

    fun doSearch(q: String) {
        if (q.isBlank()) return
        input = q
        hits = emptyList(); searching = true; sourceFilter = null
        appState.searchAll(q, onBatch = { batch -> hits = batch }, onDone = { searching = false })
    }

    LaunchedEffect(initialQuery) {
        if (!initialQuery.isNullOrBlank()) {
            doSearch(initialQuery)
            onQueryConsumed()
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 20.dp)) {
        PageTitle("搜索", "输入片名，并发搜索全部可搜索站点")
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input, onValueChange = { input = it },
                label = { Text("片名 / 关键词") }, singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                keyboardActions = KeyboardActions(onSearch = { doSearch(input) }),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            Button(onClick = { doSearch(input) }, enabled = input.isNotBlank()) { Text("搜索") }
        }

        if (history.isNotEmpty() && input.isBlank()) {
            Spacer(Modifier.height(14.dp))
            Text("搜索历史", color = AppColors.TextMuted, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.horizontalScroll(searchScroll)) {
                history.forEach { kw ->
                    Box(
                        modifier = Modifier.clip(RoundedCornerShape(16.dp))
                            .background(AppColors.Glass)
                            .border(1.dp, AppColors.GlassBorder, RoundedCornerShape(16.dp))
                            .clickable { doSearch(kw) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) { Text(kw, color = AppColors.Text, fontSize = 12.sp) }
                    Spacer(Modifier.width(8.dp))
                }
                OutlinedButton(onClick = { appState.clearSearchHistory() }) { Text("清空", fontSize = 11.sp) }
            }
        }

        Spacer(Modifier.height(16.dp))
        if (searching) Text("搜索中… 已找到 ${hits.size} 条", color = AppColors.Primary, fontSize = 13.sp)
        else if (hits.isNotEmpty()) Text("结果 ${hits.size} 条", color = AppColors.TextMuted, fontSize = 13.sp)

        Spacer(Modifier.height(8.dp))
        val sources = hits.map { it.site.displayName }.distinct()
        if (sources.size > 1) {
            Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                FilterChip("全部", sourceFilter == null) { sourceFilter = null }
                sources.forEach { s -> FilterChip(s, sourceFilter == s) { sourceFilter = s } }
            }
            Spacer(Modifier.height(8.dp))
        }
        val shown = sourceFilter?.let { f -> hits.filter { it.site.displayName == f } } ?: hits
        if (shown.isEmpty()) {
            if (!searching) EmptyHint(if (input.isBlank()) "输入片名开始搜索" else "没有找到相关资源")
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 188.dp),
                modifier = Modifier.fillMaxSize().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(shown) { hit -> SearchHitCard(appState, hit) }
            }
        }
    }
}

@Composable
private fun FilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier.clip(RoundedCornerShape(16.dp))
            .background(if (selected) AppColors.Primary else AppColors.Glass)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(label, color = if (selected) AppColors.OnPrimary else AppColors.Text, fontSize = 12.sp)
    }
    Spacer(Modifier.width(8.dp))
}

@Composable
private fun SearchHitCard(appState: AppState, hit: AppState.SearchHit) {
    // 上游搜索页是海报网格：封面 + 年份/评分 + 来源角标 + 悬浮播放按钮。
    UpstreamPosterCard(
        vod = hit.vod,
        sourceName = hit.site.displayName,
        onClick = { appState.pushRoute(NavRoute.Detail(hit.site, hit.vod)) },
    )
}

/** ==================== 追片页：历史 / 收藏 分段 ==================== */
@Composable
fun LibraryPage(appState: AppState) {
    var tab by remember { mutableStateOf(0) } // 0=历史 1=收藏
    val history by appState.history.collectAsState()
    val favorites by appState.favorites.collectAsState()

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PageTitle("追片", "看过的历史与想看的收藏，本地保存")
            Spacer(Modifier.weight(1f))
            SegTab("历史 ${history.size}", tab == 0) { tab = 0 }
            Spacer(Modifier.width(8.dp))
            SegTab("收藏 ${favorites.size}", tab == 1) { tab = 1 }
        }
        Spacer(Modifier.height(16.dp))
        val sites by appState.sites.collectAsState()
        if (tab == 0) {
            if (history.isEmpty()) EmptyHint("还没有观看历史")
            else {
                Row {
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(onClick = { appState.clearHistory() }) { Text("清空历史") }
                }
                Spacer(Modifier.height(8.dp))
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 188.dp),
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    items(history, key = { it.key }) { h ->
                        LibraryPoster(
                            vod = h.vod,
                            source = h.siteName,
                            subtitle = h.episodeName.ifBlank { h.vod.remarks },
                            onOpen = {
                                sites.firstOrNull { it.key == h.siteKey }?.let { site ->
                                    appState.pushRoute(NavRoute.Detail(site, h.vod))
                                }
                            },
                            onDelete = { appState.removeHistory(h.key) },
                        )
                    }
                }
            }
        } else {
            if (favorites.isEmpty()) EmptyHint("还没有收藏，搜索结果里点星标可收藏")
            else {
                Row {
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(onClick = { appState.clearFavorites() }) { Text("清空收藏") }
                }
                Spacer(Modifier.height(8.dp))
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 188.dp),
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    items(favorites, key = { it.key }) { f ->
                        LibraryPoster(
                            vod = f.vod,
                            source = f.siteName,
                            subtitle = f.vod.remarks,
                            onOpen = {
                                sites.firstOrNull { it.key == f.siteKey }?.let { site ->
                                    appState.pushRoute(NavRoute.Detail(site, f.vod))
                                }
                            },
                            onDelete = { appState.removeFavorite(f.key) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SegTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier.clip(RoundedCornerShape(18.dp))
            .background(if (selected) AppColors.Primary else AppColors.Glass)
            .border(1.dp, AppColors.GlassBorder, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) { Text(label, color = if (selected) AppColors.OnPrimary else AppColors.Text, fontSize = 13.sp) }
}

@Composable
private fun LibraryPoster(
    vod: VodBrief,
    source: String,
    subtitle: String,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    Box {
        UpstreamPosterCard(
            vod = vod.copy(remarks = subtitle.ifBlank { vod.remarks }),
            sourceName = source,
            onClick = onOpen,
        )
        Icon(
            Icons.Filled.Delete,
            contentDescription = "删除",
            tint = AppColors.Text,
            modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)
                .clip(RoundedCornerShape(8.dp)).background(Color(0x99000000)).padding(6.dp)
                .clickable(onClick = onDelete),
        )
    }
}

@Composable
private fun LibraryRow(site: String, title: String, sub: String, onPlay: () -> Unit, onDelete: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(AppColors.Card).border(1.dp, AppColors.GlassBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onPlay).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = AppColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            Spacer(Modifier.height(4.dp))
            Text("$site · $sub", color = AppColors.TextMuted, fontSize = 11.sp, maxLines = 1)
        }
        Icon(Icons.Filled.Delete, contentDescription = "删除", tint = AppColors.TextMuted,
            modifier = Modifier.size(20.dp).clickable(onClick = onDelete))
    }
}

/** ==================== 功能页：实验开关 + 工具 ==================== */
@Composable
fun FeaturesPage(appState: AppState) {
    val settings by appState.settings.collectAsState()
    val status by appState.status.collectAsState()
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 20.dp)) {
        PageTitle("功能", "实验特性与快捷工具")
        Spacer(Modifier.height(16.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
            item {
                SettingSwitch("无痕模式", "开启后播放不写入观看历史", settings.incognito) {
                    appState.updateSettings { it.copy(incognito = it.incognito.not()) }
                }
            }
            item {
                SettingSwitch("JS 蜘蛛并行（实验）", "并行执行多个 JS 蜘蛛请求，可能提速也可能触发风控",
                    settings.jsParallel) {
                    appState.updateSettings { it.copy(jsParallel = it.jsParallel.not()) }
                }
            }
            item {
                SettingSwitch("常驻 JVM 保温（实验）", "保持解析引擎常驻，减少首次解包等待",
                    settings.keepWarm) {
                    appState.updateSettings { it.copy(keepWarm = it.keepWarm.not()) }
                }
            }
            item {
                FeatureCard(title = "清理蜘蛛缓存", subtitle = "删除 JAR 解包与 dex2jar 中间产物（下次播放会重新解包）") {
                    val dir = DesktopPaths.spiderCacheDir()
                    val n = dir.walkTopDown().count() - 1
                    dir.deleteRecursively()
                    DesktopLog.log("Features", "清理缓存，删除 $n 个文件")
                }
            }
            item {
                FeatureCard(title = "引擎状态", subtitle = status) {}
            }
        }
    }
}

@Composable
private fun SettingSwitch(title: String, subtitle: String, checked: Boolean, onChanged: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(AppColors.Glass).border(1.dp, AppColors.GlassBorder, RoundedCornerShape(14.dp))
            .clickable { onChanged(!checked) }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = AppColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            Text(subtitle, color = AppColors.TextMuted, fontSize = 11.sp)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChanged)
    }
}

@Composable
private fun FeatureCard(title: String, subtitle: String, action: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(AppColors.Glass).border(1.dp, AppColors.GlassBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = AppColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            Text(subtitle, color = AppColors.TextMuted, fontSize = 11.sp)
        }
        Spacer(Modifier.width(12.dp))
        Button(
            onClick = action,
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = AppColors.Primary,
                contentColor = AppColors.OnPrimary,
            ),
            modifier = Modifier.height(36.dp),
        ) {
            Text("执行", fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** ==================== 设置页：过滤 / 直播 UA / 播放器 / 订阅 ==================== */
@Composable
fun SettingsPage(appState: AppState, onImportRequest: () -> Unit) {
    val settings by appState.settings.collectAsState()
    val sites by appState.sites.collectAsState()
    val liveSources by appState.liveSources.collectAsState()
    var blocked by remember(settings.blockedWords) { mutableStateOf(settings.blockedWords) }
    var liveUa by remember(settings.liveUaGlobal) { mutableStateOf(settings.liveUaGlobal) }
    var playerPath by remember(settings.playerPath) { mutableStateOf(settings.playerPath) }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 20.dp)) {
        PageTitle("设置", "内容过滤、直播 UA、播放器与订阅管理")
        Spacer(Modifier.height(16.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.weight(1f)) {
            item {
                SettingSwitch("内容过滤", "按关键词屏蔽片名", settings.filterEnabled) {
                    appState.updateSettings { s -> s.copy(filterEnabled = it) }
                }
            }
            item {
                Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(AppColors.Glass).border(1.dp, AppColors.GlassBorder, RoundedCornerShape(14.dp))
                    .padding(16.dp)) {
                    Text("屏蔽关键词（逗号分隔）", color = AppColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = blocked, onValueChange = { blocked = it },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        placeholder = { Text("广告,预告,花絮", color = AppColors.TextMuted) })
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { appState.updateSettings { it.copy(blockedWords = blocked) } }) { Text("保存") }
                }
            }
            item {
                Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(AppColors.Glass).border(1.dp, AppColors.GlassBorder, RoundedCornerShape(14.dp))
                    .padding(16.dp)) {
                    Text("直播全局 UA", color = AppColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(4.dp))
                    Text("留空自动；特殊直播源按此 UA 请求", color = AppColors.TextMuted, fontSize = 11.sp)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = liveUa, onValueChange = { liveUa = it },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { appState.updateSettings { it.copy(liveUaGlobal = liveUa) } }) { Text("保存") }
                }
            }
            item {
                Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(AppColors.Glass).border(1.dp, AppColors.GlassBorder, RoundedCornerShape(14.dp))
                    .padding(16.dp)) {
                    Text("自定义播放器路径", color = AppColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(4.dp))
                    Text("留空则用内置 mpv；可填 mpv.exe / vlc.exe 完整路径", color = AppColors.TextMuted, fontSize = 11.sp)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = playerPath, onValueChange = { playerPath = it },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { appState.updateSettings { it.copy(playerPath = playerPath) } }) { Text("保存") }
                }
            }
            item {
                FeatureCard(title = "导入订阅", subtitle = "当前 ${sites.size} 个站点 · ${liveSources.size} 条直播线路") {
                    onImportRequest()
                }
            }
            item {
                FeatureCard(title = "查看运行日志", subtitle = "data/logs/ 目录下按天记录") {
                    appState.pushRoute(NavRoute.Tool(ToolKind.Logs))
                }
            }

            // —— 二级/三级页面入口（对齐上游 SettingsPage 的分组入口）——
            item { SectionTitle("追片与内容") }
            item {
                FeatureCard(title = "观看历史", subtitle = "查看并管理播放记录") {
                    appState.pushRoute(NavRoute.SettingsSub(SettingsSubKind.History))
                }
            }
            item {
                FeatureCard(title = "我的收藏", subtitle = "已收藏的影片") {
                    appState.pushRoute(NavRoute.SettingsSub(SettingsSubKind.Favorites))
                }
            }
            item {
                FeatureCard(title = "站点管理", subtitle = "查看已导入站点与解析引擎") {
                    appState.pushRoute(NavRoute.SettingsSub(SettingsSubKind.SiteManage))
                }
            }
            item {
                FeatureCard(title = "内容过滤", subtitle = "按关键词屏蔽片名") {
                    appState.pushRoute(NavRoute.Tool(ToolKind.ContentFilter))
                }
            }
            item {
                FeatureCard(title = "订阅管理", subtitle = "查看订阅站点列表") {
                    appState.pushRoute(NavRoute.Tool(ToolKind.Subscription))
                }
            }

            item { SectionTitle("播放与直播") }
            item {
                FeatureCard(title = "播放设置", subtitle = "播放器路径、直播 UA") {
                    appState.pushRoute(NavRoute.SettingsSub(SettingsSubKind.PlayerSettings))
                }
            }
            item {
                FeatureCard(title = "直播 UA 规则", subtitle = "为直播源统一设置 UA") {
                    appState.pushRoute(NavRoute.SettingsSub(SettingsSubKind.LiveUa))
                }
            }
            item {
                FeatureCard(title = "EPG 节目单", subtitle = "直播频道节目信息") {
                    appState.pushRoute(NavRoute.SettingsSub(SettingsSubKind.Epg))
                }
            }
            item {
                FeatureCard(title = "跳过片头片尾", subtitle = "播放偏好设置") {
                    appState.pushRoute(NavRoute.SettingsSub(SettingsSubKind.SkipSegments))
                }
            }

            item { SectionTitle("工具与高级") }
            item {
                FeatureCard(title = "本地媒体库", subtitle = "扫描并播放本机视频") {
                    appState.pushRoute(NavRoute.Tool(ToolKind.MediaLibrary))
                }
            }
            item {
                FeatureCard(title = "下载任务", subtitle = "本地视频文件") {
                    appState.pushRoute(NavRoute.Tool(ToolKind.Downloads))
                }
            }
            item {
                FeatureCard(title = "WebDAV 浏览", subtitle = "连接网盘/WebDAV 服务") {
                    appState.pushRoute(NavRoute.Tool(ToolKind.DavBrowse))
                }
            }
            item {
                FeatureCard(title = "网盘登录", subtitle = "夸克/UC/百度扫码授权") {
                    appState.pushRoute(NavRoute.Tool(ToolKind.DriveLogin))
                }
            }
            item {
                FeatureCard(title = "同步 / 备份", subtitle = "配置导入导出与 WebDAV") {
                    appState.pushRoute(NavRoute.Tool(ToolKind.Sync))
                }
            }
            item {
                FeatureCard(title = "一起看房间", subtitle = "局域网同步播放") {
                    appState.pushRoute(NavRoute.Tool(ToolKind.Party))
                }
            }
            item {
                FeatureCard(title = "文件夹浏览", subtitle = "本机目录导航与播放") {
                    appState.pushRoute(NavRoute.Tool(ToolKind.FolderBrowse))
                }
            }
            item {
                FeatureCard(title = "网页嗅探", subtitle = "抓取页面中的视频直链") {
                    appState.pushRoute(NavRoute.Tool(ToolKind.WebSniffer))
                }
            }
            item {
                FeatureCard(title = "视频下载", subtitle = "真实下载到 data/downloads") {
                    appState.pushRoute(NavRoute.Tool(ToolKind.VideoDownloads))
                }
            }
            item {
                FeatureCard(title = "分享推送", subtitle = "磁力/直链推送播放") {
                    appState.pushRoute(NavRoute.Tool(ToolKind.SharePush))
                }
            }
            item {
                FeatureCard(title = "蜘蛛调试", subtitle = "引擎状态与 JAR 缓存") {
                    appState.pushRoute(NavRoute.Tool(ToolKind.SpiderDebug))
                }
            }
            item {
                FeatureCard(title = "配置管理", subtitle = "数据目录与文件路径") {
                    appState.pushRoute(NavRoute.Tool(ToolKind.Profiles))
                }
            }
            item {
                FeatureCard(title = "关于", subtitle = "版本与免责声明") {
                    appState.pushRoute(NavRoute.Tool(ToolKind.About))
                }
            }
        }
    }
}

private fun openLogsFolder() {
    runCatching {
        val dir = DesktopPaths.logsDir()
        java.awt.Desktop.getDesktop().open(dir)
    }.onFailure { e -> DesktopLog.warn("Settings", "打开日志目录失败: ${e.message}") }
}
