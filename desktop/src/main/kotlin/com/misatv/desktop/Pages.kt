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
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 追片页列表行：把历史/收藏归一成同一结构，避免嵌套 Pair 解构出错。 */
private data class LibraryRow(
    val key: String,
    val siteKey: String,
    val siteName: String,
    val vod: VodBrief,
    val subtitle: String,
)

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

    val siteCount = appState.sites.collectAsState().value.size
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("搜索", color = AppColors.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("同时搜索 $siteCount 个站点", color = AppColors.TextMuted, fontSize = 12.sp)
        }
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input, onValueChange = { input = it },
                placeholder = { Text("搜索电影、剧集、动漫..，@ 指定站点，year:/type:/area: 过滤，-词 排除", color = AppColors.TextMuted, fontSize = 12.sp) },
                singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = AppColors.TextMuted) },
                keyboardActions = KeyboardActions(onSearch = { doSearch(input) }),
                modifier = Modifier.weight(1f).height(52.dp),
            )
        }

        if (history.isNotEmpty() && input.isBlank()) {
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("最近搜索", color = AppColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Text("清空", color = AppColors.TextMuted, fontSize = 12.sp, modifier = Modifier.clickable { appState.clearSearchHistory() })
            }
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.horizontalScroll(searchScroll)) {
                history.forEach { kw ->
                    Box(
                        modifier = Modifier.clip(RoundedCornerShape(16.dp))
                            .background(AppColors.Glass)
                            .border(1.dp, AppColors.GlassBorder, RoundedCornerShape(16.dp))
                            .clickable { doSearch(kw) }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    ) { Text(kw, color = AppColors.Text, fontSize = 12.sp) }
                    Spacer(Modifier.width(8.dp))
                }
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
            if (!searching) {
                if (input.isBlank()) {
                    Column(modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        Box(modifier = Modifier.size(56.dp).clip(RoundedCornerShape(16.dp))
                            .background(AppColors.Primary.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Search, null, tint = AppColors.Primary, modifier = Modifier.size(30.dp))
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("一次搜索所有站点", color = AppColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text("输入关键词，结果会随着各站点返回实时出现", color = AppColors.TextMuted, fontSize = 13.sp)
                    }
                } else {
                    EmptyHint("没有找到相关资源")
                }
            }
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
    val sites by appState.sites.collectAsState()
    var keyword by remember { mutableStateOf("") }
    var sourceFilter by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("追片", color = AppColors.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(20.dp))
            Box(modifier = Modifier.clip(RoundedCornerShape(16.dp))
                .background(if (tab == 0) AppColors.Primary else AppColors.Glass)
                .clickable { tab = 0 }.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("◷ 历史 ${history.size}", color = if (tab == 0) AppColors.OnPrimary else AppColors.TextMuted, fontSize = 13.sp)
            }
            Spacer(Modifier.width(8.dp))
            Box(modifier = Modifier.clip(RoundedCornerShape(16.dp))
                .background(if (tab == 1) AppColors.Primary else AppColors.Glass)
                .clickable { tab = 1 }.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("♡ 收藏 ${favorites.size}", color = if (tab == 1) AppColors.OnPrimary else AppColors.TextMuted, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val count = if (tab == 0) history.size else favorites.size
            Text("共 $count 条记录 · 进度保存在本机", color = AppColors.TextMuted, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text("清空", color = AppColors.TextMuted, fontSize = 12.sp, modifier = Modifier.clickable {
                if (tab == 0) appState.clearHistory() else appState.clearFavorites()
            })
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = keyword, onValueChange = { keyword = it },
                placeholder = { Text("搜索剧名 / 集名 / 备注 / 来源", color = AppColors.TextMuted) },
                singleLine = true, leadingIcon = { Icon(Icons.Filled.Search, null, tint = AppColors.TextMuted) },
                modifier = Modifier.weight(1f).height(48.dp),
            )
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = { sourceFilter = null }) { Text("全部来源") }
        }
        Spacer(Modifier.height(12.dp))

        val base: List<LibraryRow> = if (tab == 0)
            history.map { h -> LibraryRow(h.key, h.siteKey, h.siteName, h.vod, h.episodeName) }
        else
            favorites.map { f -> LibraryRow(f.key, f.siteKey, f.siteName, f.vod, "") }
        val kw = keyword.trim()
        val filtered = base.filter { row ->
            (kw.isBlank() || listOf(row.vod.name, row.subtitle, row.vod.remarks, row.siteName).any { it.contains(kw, true) }) &&
            (sourceFilter == null || sourceFilter == row.siteName)
        }
        val sourceNames = base.map { it.siteName }.distinct()
        if (sourceNames.size > 1) {
            Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                sourceNames.forEach { sn ->
                    Box(modifier = Modifier.clip(RoundedCornerShape(14.dp))
                        .background(if (sourceFilter == sn) AppColors.Primary else AppColors.Glass)
                        .clickable { sourceFilter = if (sourceFilter == sn) null else sn }
                        .padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Text(sn, color = if (sourceFilter == sn) AppColors.OnPrimary else AppColors.TextMuted, fontSize = 11.sp)
                    }
                    Spacer(Modifier.width(6.dp))
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        if (filtered.isEmpty()) {
            EmptyHint(if (kw.isBlank()) (if (tab == 0) "还没有观看历史" else "还没有收藏，搜索结果里点星标可收藏") else "没有匹配的记录")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                items(filtered, key = { it.key }) { row ->
                    val vod = row.vod
                    val sub = row.subtitle
                    val siteName = row.siteName
                    val siteKey = row.siteKey
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(AppColors.Card).border(1.dp, AppColors.GlassBorder, RoundedCornerShape(14.dp))
                            .clickable {
                                sites.firstOrNull { it.key == siteKey }?.let { appState.pushRoute(NavRoute.Detail(it, vod)) }
                            }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        NetImage(vod.pic, modifier = Modifier.size(64.dp, 84.dp).clip(RoundedCornerShape(8.dp)), placeholder = vod.name)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(vod.name, color = AppColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(4.dp))
                            val desc = sub.ifBlank { vod.remarks }
                            Text(desc, color = AppColors.TextMuted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = 0.35f,
                                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                                color = AppColors.Primary, trackColor = AppColors.GlassBorder,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text("$siteName  ·  本机进度", color = AppColors.TextMuted, fontSize = 10.sp)
                        }
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.Filled.Delete, contentDescription = "删除", tint = AppColors.TextMuted,
                            modifier = Modifier.size(20.dp).clickable {
                                if (tab == 0) appState.removeHistory(row.key) else appState.removeFavorite(row.key)
                            })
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

/** ==================== 功能页：对齐上游 Syncplay 一起看 + 接收设备流转 + 实验开关 ==================== */
@Composable
fun FeaturesPage(appState: AppState) {
    val settings by appState.settings.collectAsState()
    val status by appState.status.collectAsState()
    var partyMsg by remember { mutableStateOf("") }
    val partyConnected = PartyService.isConnected
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 18.dp)) {
        PageTitle("功能", "这里的功能一次设置、长期生效，状态一眼可见")
        Spacer(Modifier.height(16.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.weight(1f)) {
            // ── 一起看（Syncplay）：对齐上游功能页首卡 ──
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(AppColors.Card).border(1.dp, AppColors.GlassBorder, RoundedCornerShape(16.dp))
                        .padding(18.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("♟", color = AppColors.Primary, fontSize = 22.sp)
                        Spacer(Modifier.width(10.dp))
                        Text("一起看", color = AppColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Text(
                            if (partyConnected) "已组队" else "未组队",
                            color = if (partyConnected) AppColors.Primary else AppColors.TextMuted,
                            fontSize = 12.sp,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "通过 Syncplay 服务器跨网同步播放进度，同一房间的人一起播放 / 暂停 / 拖动。不需要内网穿透，也不需要安装其他软件；桌面版用局域网房间（端口 9912），同一网络内一人开房间、其他人加入即可。",
                        color = AppColors.TextMuted, fontSize = 12.sp, lineHeight = 18.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .background(AppColors.Primary.copy(alpha = 0.08f)).padding(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text("ⓘ", color = AppColors.Primary, fontSize = 15.sp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "房主播放后，这集的播放地址会随房间发给加入者，没有订阅也能直接看。网盘地址通常几十分钟后失效，打不开时让房主重新播放一次即可。地址过长时同步会失败，需要房主手动发送。",
                            color = AppColors.TextMuted, fontSize = 11.sp, lineHeight = 16.sp,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .background(AppColors.Glass).clickable {
                                partyMsg = runCatching { PartyService.host() }.getOrElse { "创建失败：${it.message}" }
                            }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("＋", color = AppColors.Primary, fontSize = 20.sp)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("创建房间", color = AppColors.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("生成房间名，发给朋友一起加入", color = AppColors.TextMuted, fontSize = 11.sp)
                        }
                        Text("›", color = AppColors.TextMuted, fontSize = 22.sp)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .background(AppColors.Glass).clickable {
                                appState.pushRoute(NavRoute.Tool(ToolKind.Party))
                            }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("⇥", color = AppColors.Primary, fontSize = 20.sp)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("加入房间", color = AppColors.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("输入房主给你的房间名", color = AppColors.TextMuted, fontSize = 11.sp)
                        }
                        Text("›", color = AppColors.TextMuted, fontSize = 22.sp)
                    }
                    if (partyMsg.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(partyMsg, color = AppColors.Primary, fontSize = 11.sp)
                    }
                }
            }
            // ── 接收设备流转：对齐上游第二卡 ──
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(AppColors.Card).border(1.dp, AppColors.GlassBorder, RoundedCornerShape(16.dp))
                        .clickable { appState.pushRoute(NavRoute.SettingsSub(SettingsSubKind.TvBus)) }
                        .padding(18.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("▣", color = AppColors.Primary, fontSize = 22.sp)
                        Spacer(Modifier.width(10.dp))
                        Text("接收设备流转", color = AppColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Text("已关闭", color = AppColors.TextMuted, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "允许其他设备推送到本机播放。开启后同一网段的手机 / 平板可把视频链接投送到这台电脑，由内置播放器直接打开。",
                        color = AppColors.TextMuted, fontSize = 12.sp, lineHeight = 18.sp,
                    )
                }
            }
            item { SectionTitle("实验与工具") }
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
                FeatureCard(title = "网盘免登录直链", subtitle = "免登录解析夸克 / UC 分享：只读分享、不转存、不写入网盘") {
                    appState.pushRoute(NavRoute.Tool(ToolKind.DriveLogin))
                }
            }
            item {
                FeatureCard(title = "推送网盘分享链接", subtitle = "把视频链接推送到其他设备播放（对齐上游 share push）") {
                    appState.pushRoute(NavRoute.Tool(ToolKind.SharePush))
                }
            }
            item {
                FeatureCard(title = "内容过滤", subtitle = "按关键词屏蔽搜索/首页结果，一次设置长期生效") {
                    appState.pushRoute(NavRoute.Tool(ToolKind.ContentFilter))
                }
            }
            item {
                FeatureCard(title = "老板键", subtitle = "Ctrl+Alt+字母 快速隐藏主界面（在播放与外观中设置）") {
                    appState.pushRoute(NavRoute.SettingsSub(SettingsSubKind.PlayerSettings))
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
    val subs by appState.driveAccounts.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    val tabs = listOf("内容订阅", "播放与外观", "网盘与数据", "安全与关于")
    var blocked by remember(settings.blockedWords) { mutableStateOf(settings.blockedWords) }
    var liveUa by remember(settings.liveUaGlobal) { mutableStateOf(settings.liveUaGlobal) }
    var playerPath by remember(settings.playerPath) { mutableStateOf(settings.playerPath) }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("设置", color = AppColors.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text("所有数据都只保存在这台设备上", color = AppColors.TextMuted, fontSize = 13.sp)
            }
            Button(onClick = onImportRequest) { Text("＋ 导入源") }
        }
        Spacer(Modifier.height(16.dp))
        // 4 Tab（对齐上游）：内容订阅 / 播放与外观 / 网盘与数据 / 安全与关于
        Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(AppColors.Glass).padding(4.dp)) {
            tabs.forEachIndexed { idx, label ->
                Box(
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                        .background(if (tab == idx) AppColors.Primary else Color.Transparent)
                        .clickable { tab = idx }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, color = if (tab == idx) AppColors.OnPrimary else AppColors.TextMuted,
                        fontSize = 13.sp, fontWeight = if (tab == idx) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
            when (tab) {
                0 -> {
                    // 内容订阅：订阅配置 / 站点 / Kazumi 规则 / 直播源（折叠卡片）
                    item {
                        SettingsExpandCard(
                            title = "订阅配置", badge = "${sites.size} 个",
                            summary = if (sites.isNotEmpty()) "当前 ${sites.first().displayName} · ${sites.size} 个站点 · 点击展开管理" else "尚未导入订阅 · 点击展开管理",
                        ) {
                            sites.take(40).forEach { site ->
                                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                    Text(site.displayName, color = AppColors.Text, fontSize = 12.sp, modifier = Modifier.weight(1f),
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(if (site.isJarSpider) "JAR" else "在线", color = AppColors.TextMuted, fontSize = 11.sp)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Button(onClick = onImportRequest) { Text("导入订阅") }
                        }
                    }
                    item {
                        SettingsExpandCard(
                            title = "站点", badge = "${sites.size} / ${sites.size} 可用",
                            summary = if (sites.isNotEmpty()) "当前 ${sites.first().displayName} · ${if (sites.first().isJarSpider) "JAR" else "在线"} · 点击展开切换" else "点击展开切换站点",
                        ) {
                            sites.take(40).forEach { site ->
                                Text("· ${site.displayName}", color = AppColors.Text, fontSize = 12.sp, modifier = Modifier.padding(vertical = 2.dp))
                            }
                            Button(onClick = { appState.pushRoute(NavRoute.SettingsSub(SettingsSubKind.SiteManage)) }) { Text("站点管理") }
                        }
                    }
                    item { SettingsExpandCard(title = "Kazumi 规则", badge = "0 条", summary = "兼容 Kazumi 自定义规则（当前未配置）") { Text("暂无规则", color = AppColors.TextMuted, fontSize = 12.sp) } }
                    item {
                        SettingsExpandCard(title = "直播源", badge = "${liveSources.size} 条", summary = "当前 ${liveSources.size} 条直播线路 · 点击展开管理") {
                            liveSources.forEach { Text("· ${it.displayName}", color = AppColors.Text, fontSize = 12.sp, modifier = Modifier.padding(vertical = 2.dp)) }
                        }
                    }
                    item { SectionTitle("追片与内容") }
                    item { SettingsNavCard("观看历史", "查看并管理播放记录") { appState.pushRoute(NavRoute.SettingsSub(SettingsSubKind.History)) } }
                    item { SettingsNavCard("我的收藏", "已收藏的影片") { appState.pushRoute(NavRoute.SettingsSub(SettingsSubKind.Favorites)) } }
                    item { SettingsNavCard("内容过滤", "按关键词屏蔽片名") { appState.pushRoute(NavRoute.Tool(ToolKind.ContentFilter)) } }
                    item { SettingsNavCard("订阅管理", "查看订阅站点列表") { appState.pushRoute(NavRoute.Tool(ToolKind.Subscription)) } }
                }
                1 -> {
                    item {
                        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(AppColors.Glass).border(1.dp, AppColors.GlassBorder, RoundedCornerShape(14.dp)).padding(16.dp)) {
                            Text("屏蔽关键词（逗号分隔）", color = AppColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(value = blocked, onValueChange = { blocked = it },
                                modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("广告,预告,花絮", color = AppColors.TextMuted) })
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = { appState.updateSettings { it.copy(blockedWords = blocked) } }) { Text("保存") }
                        }
                    }
                    item {
                        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(AppColors.Glass).border(1.dp, AppColors.GlassBorder, RoundedCornerShape(14.dp)).padding(16.dp)) {
                            Text("直播全局 UA", color = AppColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(4.dp))
                            Text("留空自动；特殊直播源按此 UA 请求", color = AppColors.TextMuted, fontSize = 11.sp)
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(value = liveUa, onValueChange = { liveUa = it }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = { appState.updateSettings { it.copy(liveUaGlobal = liveUa) } }) { Text("保存") }
                        }
                    }
                    item {
                        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(AppColors.Glass).border(1.dp, AppColors.GlassBorder, RoundedCornerShape(14.dp)).padding(16.dp)) {
                            Text("自定义播放器路径", color = AppColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(4.dp))
                            Text("留空则用内置播放器（VLCJ 画面内嵌）", color = AppColors.TextMuted, fontSize = 11.sp)
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(value = playerPath, onValueChange = { playerPath = it }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = { appState.updateSettings { it.copy(playerPath = playerPath) } }) { Text("保存") }
                        }
                    }
                    item { SettingsNavCard("播放设置", "播放器路径、直播 UA、字幕 token") { appState.pushRoute(NavRoute.SettingsSub(SettingsSubKind.PlayerSettings)) } }
                    item { SettingsNavCard("外观设置", "主题与布局") { appState.pushRoute(NavRoute.SettingsSub(SettingsSubKind.Appearance)) } }
                    item { SettingsNavCard("跳过片头片尾", "播放偏好设置") { appState.pushRoute(NavRoute.SettingsSub(SettingsSubKind.SkipSegments)) } }
                    item { SettingsNavCard("EPG 节目单", "直播频道节目信息") { appState.pushRoute(NavRoute.SettingsSub(SettingsSubKind.Epg)) } }
                    item { SettingsNavCard("直播 UA 规则", "为直播源统一设置 UA") { appState.pushRoute(NavRoute.SettingsSub(SettingsSubKind.LiveUa)) } }
                }
                2 -> {
                    item { SettingsNavCard("网盘登录", "夸克 / UC / 百度扫码授权（${subs.size} 个已配置）") { appState.pushRoute(NavRoute.Tool(ToolKind.DriveLogin)) } }
                    item { SettingsNavCard("同步 / 备份", "配置导入导出与 WebDAV") { appState.pushRoute(NavRoute.Tool(ToolKind.Sync)) } }
                    item { SettingsNavCard("本地媒体库", "扫描并播放本机视频") { appState.pushRoute(NavRoute.Tool(ToolKind.MediaLibrary)) } }
                    item { SettingsNavCard("下载任务", "本地视频文件") { appState.pushRoute(NavRoute.Tool(ToolKind.Downloads)) } }
                    item { SettingsNavCard("WebDAV 浏览", "连接网盘 / WebDAV 服务") { appState.pushRoute(NavRoute.Tool(ToolKind.DavBrowse)) } }
                    item { SettingsNavCard("文件夹浏览", "本机目录导航与播放") { appState.pushRoute(NavRoute.Tool(ToolKind.FolderBrowse)) } }
                    item { SettingsNavCard("配置管理", "数据目录与文件路径") { appState.pushRoute(NavRoute.Tool(ToolKind.Profiles)) } }
                }
                else -> {
                    item { SettingsNavCard("关于", "版本与免责声明 · 检查更新") { appState.pushRoute(NavRoute.Tool(ToolKind.About)) } }
                    item { SettingsNavCard("运行日志", "按天记录的诊断日志") { appState.pushRoute(NavRoute.Tool(ToolKind.Logs)) } }
                    item { SettingsNavCard("老板键", "Ctrl+Alt 快速隐藏") { appState.pushRoute(NavRoute.SettingsSub(SettingsSubKind.BossKey)) } }
                    item { SettingsNavCard("TVBus 跨端", "UDP 发现与推送") { appState.pushRoute(NavRoute.SettingsSub(SettingsSubKind.TvBus)) } }
                    item { SettingsNavCard("蜘蛛调试", "引擎状态与 JAR 缓存") { appState.pushRoute(NavRoute.Tool(ToolKind.SpiderDebug)) } }
                    item { SettingsNavCard("网页嗅探", "抓取页面视频直链") { appState.pushRoute(NavRoute.Tool(ToolKind.WebSniffer)) } }
                    item { SettingsNavCard("分享推送", "磁力 / 直链推送播放") { appState.pushRoute(NavRoute.Tool(ToolKind.SharePush)) } }
                    item { SettingSwitch("无痕模式", "开启后播放不写入观看历史", settings.incognito) { appState.updateSettings { it.copy(incognito = it.incognito.not()) } } }
                }
            }
        }
    }
}

/** 设置页折叠卡片：标题 + 右侧徽标 + 摘要，点击展开显示子内容。 */
@Composable
private fun SettingsExpandCard(
    title: String, badge: String, summary: String,
    content: @Composable () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
        .background(AppColors.Card).border(1.dp, AppColors.GlassBorder, RoundedCornerShape(14.dp))
        .clickable { expanded = !expanded }.padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = AppColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text(badge, color = AppColors.TextMuted, fontSize = 12.sp)
            Spacer(Modifier.width(8.dp))
            Text(if (expanded) "⌃" else "⌄", color = AppColors.Primary, fontSize = 14.sp)
        }
        Spacer(Modifier.height(4.dp))
        Text(summary, color = AppColors.TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (expanded) {
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

/** 设置页导航卡片：点击进入二级/三级页面。 */
@Composable
private fun SettingsNavCard(title: String, summary: String, onClick: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
        .background(AppColors.Card).border(1.dp, AppColors.GlassBorder, RoundedCornerShape(14.dp))
        .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = AppColors.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(3.dp))
            Text(summary, color = AppColors.TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("›", color = AppColors.TextMuted, fontSize = 22.sp)
    }
}

private fun openLogsFolder() {
    runCatching {
        val dir = DesktopPaths.logsDir()
        java.awt.Desktop.getDesktop().open(dir)
    }.onFailure { e -> DesktopLog.warn("Settings", "打开日志目录失败: ${e.message}") }
}
