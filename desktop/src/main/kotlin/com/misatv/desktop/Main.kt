package com.misatv.desktop

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberDialogState
import androidx.compose.ui.window.rememberWindowState

private enum class Tab(val label: String, val icon: ImageVector) {
    Home("首页", Icons.Filled.Home),
    Search("搜索", Icons.Filled.Search),
    Live("直播", Icons.Filled.LiveTv),
    Library("追片", Icons.Filled.Movie),
    Features("功能", Icons.Filled.Extension),
    Settings("设置", Icons.Filled.Settings),
}

fun main() = application {
    val appState = remember { AppState() }
    val windowState = rememberWindowState(width = 1440.dp, height = 900.dp)
    Window(
        onCloseRequest = {
            appState.closeScanSession()
            appState.bridge?.shutdown()
            exitApplication()
        },
        state = windowState,
        title = "MisaTV Desktop",
    ) {
        AppTheme {
            AppShell(appState)
        }
    }
}

@Composable
private fun AppShell(appState: AppState) {
    var selected by remember { mutableStateOf(Tab.Home) }

    Box(modifier = Modifier.fillMaxSize().background(AppColors.appBackground)) {
        Column(modifier = Modifier.fillMaxSize()) {
            when (selected) {
                Tab.Home -> HomePage(appState)
                else -> PlaceholderPage(selected)
            }
            Spacer(modifier = Modifier.weight(1f))
            BottomBar(selected = selected, onSelect = { selected = it })
        }
        // 蜘蛛原生对话框（扫码登录/配置中心）：事件到来自行弹窗。
        SpiderDialogHost(appState)
    }
}

@Composable
private fun HomePage(appState: AppState) {
    val sites by appState.sites.collectAsState()
    val status by appState.status.collectAsState()
    val engine by appState.engine.collectAsState()
    var showImport by remember { mutableStateOf(false) }
    var openSite by remember { mutableStateOf<Site?>(null) }

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 20.dp)) {
        // 品牌行
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.Primary),
                contentAlignment = Alignment.Center,
            ) {
                Text("M", color = AppColors.OnPrimary, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            }
            Spacer(Modifier.width(12.dp))
            Text("MisaTV", color = AppColors.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text("  ·  桌面版", color = AppColors.TextMuted, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            Box(modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable { showImport = true }) {
                SitePill(if (sites.isEmpty()) "＋ 导入订阅" else status)
            }
        }

        Spacer(Modifier.height(18.dp))

        // 引擎状态卡
        EngineCard(engine, status)

        Spacer(Modifier.height(20.dp))

        if (sites.isEmpty()) {
            Text("今日精选", color = AppColors.Text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                "点击右上角「导入订阅」粘贴订阅地址或 JSON，即可加载站点。",
                color = AppColors.TextMuted, fontSize = 13.sp,
            )
        } else {
            Text("已导入站点 · ${sites.size}", color = AppColors.Text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 190.dp),
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(sites) { site -> SiteCard(site, onClick = { openSite = site }) }
            }
        }
    }

    if (showImport) {
        ImportDialog(
            onDismiss = { showImport = false },
            onImport = { text -> appState.importSubscription(text); showImport = false },
        )
    }
    openSite?.let { site ->
        SiteContentWindow(site = site, appState = appState, onClose = { openSite = null })
    }
}

@Composable
private fun EngineCard(engine: EngineState, status: String) {
    val (label, color) = when (engine) {
        EngineState.Idle -> "引擎空闲" to AppColors.TextMuted
        EngineState.Preparing -> "引擎准备中…" to AppColors.Primary
        EngineState.Ready -> "解析引擎就绪" to AppColors.Primary
        EngineState.Failed -> "引擎不可用（将用在线源兜底）" to AppColors.TextMuted
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(AppColors.Glass)
            .border(1.dp, AppColors.GlassBorder, RoundedCornerShape(14.dp))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.size(9.dp).clip(RoundedCornerShape(50))
                    .background(if (engine == EngineState.Ready) AppColors.Primary else AppColors.TextMuted),
            )
            Spacer(Modifier.width(10.dp))
            Text(label, color = color, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.height(6.dp))
        Text(status, color = AppColors.TextMuted, fontSize = 12.sp)
        if (engine == EngineState.Preparing) {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                color = AppColors.Primary, trackColor = AppColors.GlassBorder,
            )
        }
    }
}

@Composable
private fun SiteCard(site: Site, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.Card)
            .border(1.dp, AppColors.GlassBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
    ) {
        Text(site.displayName, color = AppColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        Spacer(Modifier.height(6.dp))
        Text(
            if (site.isJarSpider) "JAR 蜘蛛" else "在线源",
            color = AppColors.TextMuted, fontSize = 11.sp,
        )
    }
}

/** 站点内容窗口：加载 homeContent，显示视频网格，点击播放。 */
@Composable
private fun SiteContentWindow(site: Site, appState: AppState, onClose: () -> Unit) {
    var loading by remember { mutableStateOf(true) }
    var vods by remember { mutableStateOf<List<VodBrief>>(emptyList()) }
    var error by remember { mutableStateOf("") }
    var searchText by remember { mutableStateOf("") }

    fun refresh() {
        loading = true; error = ""
        appState.loadHome(site) { res ->
            res.onSuccess { vods = it.vods; loading = false }
                .onFailure { error = it.message?.take(120) ?: "加载失败"; loading = false }
        }
    }
    LaunchedEffect(Unit) { refresh() }

    Dialog(
        onCloseRequest = onClose,
        title = site.displayName,
        state = rememberDialogState(width = 1100.dp, height = 760.dp),
    ) {
        Column(modifier = Modifier.fillMaxSize().background(AppColors.appBackground).padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${site.displayName} · 首页", color = AppColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Button(onClick = { refresh() }) { Text("刷新") }
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = searchText, onValueChange = { searchText = it },
                    label = { Text("搜索站内影片") }, singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    if (searchText.isBlank()) return@Button
                    loading = true
                    appState.callSpider(site, "searchContent", searchText, "1") { res ->
                        res.onSuccess { vods = parseDesktopHome("{\"list\":$it}").vods; loading = false }
                            .onFailure { error = it.message?.take(120) ?: "搜索失败"; loading = false }
                    }
                }) { Text("搜索") }
            }
            Spacer(Modifier.height(12.dp))
            when {
                loading -> Text("加载中…", color = AppColors.TextMuted, fontSize = 13.sp)
                error.isNotBlank() -> Text("错误: $error", color = AppColors.TextMuted, fontSize = 13.sp)
                vods.isEmpty() -> Text("没有内容", color = AppColors.TextMuted, fontSize = 13.sp)
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 150.dp),
                    modifier = Modifier.fillMaxSize().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(vods) { vod ->
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(AppColors.Card)
                                .border(1.dp, AppColors.GlassBorder, RoundedCornerShape(10.dp))
                                .clickable {
                                    val (flag, playId) = vod.firstPlay()
                                    if (flag.isNotBlank() && playId.isNotBlank()) {
                                        appState.play(site, flag, playId, vod.name)
                                    }
                                }
                                .padding(10.dp),
                        ) {
                            Text(vod.name.ifBlank { "未命名" }, color = AppColors.Text, fontSize = 13.sp, maxLines = 2)
                            Spacer(Modifier.height(6.dp))
                            Text(vod.remarks.ifBlank { "·" }, color = AppColors.TextMuted, fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportDialog(onDismiss: () -> Unit, onImport: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    androidx.compose.ui.window.Dialog(
        onCloseRequest = onDismiss,
        title = "导入订阅",
        state = rememberDialogState(width = 560.dp, height = 320.dp),
    ) {
        Column(modifier = Modifier.fillMaxSize().background(AppColors.appBackground).padding(20.dp)) {
            Text("粘贴订阅地址或 JSON", color = AppColors.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = text, onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth().weight(1f),
                placeholder = { Text("https://... 或 {\"sites\":[...]}", color = AppColors.TextMuted) },
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onDismiss) { Text("取消") }
                Button(onClick = { if (text.isNotBlank()) onImport(text) }, enabled = text.isNotBlank()) {
                    Text("导入")
                }
            }
        }
    }
}

@Composable
private fun PosterCard(label: String) {
    val ratio = remember(label) { 0.72f + (label.length % 3) * 0.09f }
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.Card)
            .border(1.dp, AppColors.GlassBorder, RoundedCornerShape(12.dp))
            .padding(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height((150 * ratio).dp)
                .clip(RoundedCornerShape(9.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            AppColors.Primary.copy(alpha = 0.18f),
                            Color(0xFF2A3550),
                        ),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, color = AppColors.TextMuted, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.height(8.dp))
        Text("示例条目 · $label", color = AppColors.Text, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun SitePill(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(AppColors.Glass)
            .border(1.dp, AppColors.GlassBorder, RoundedCornerShape(20.dp))
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(text, color = AppColors.TextMuted, fontSize = 12.sp)
    }
}

@Composable
private fun PlaceholderPage(tab: Tab) {
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
    ) {
        Text(tab.label, color = AppColors.Text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "${tab.label}页面骨架 · 待移植",
            color = AppColors.TextMuted,
            fontSize = 14.sp,
        )
        Spacer(Modifier.height(24.dp))
        repeat(4) { index ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(88.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(AppColors.Glass)
                    .border(1.dp, AppColors.GlassBorder, RoundedCornerShape(14.dp))
                    .padding(18.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Column {
                    Text("内容卡片 ${index + 1}", color = AppColors.Text, fontSize = 15.sp)
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { 0.35f + index * 0.15f },
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                        color = AppColors.Primary,
                        trackColor = AppColors.GlassBorder,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun BottomBar(selected: Tab, onSelect: (Tab) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 12.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(AppColors.Glass)
            .border(1.dp, AppColors.GlassBorder, RoundedCornerShape(20.dp))
            .padding(vertical = 8.dp, horizontal = 12.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tab.entries.forEach { tab ->
            val isSelected = tab == selected
            val tint by animateColorAsState(
                targetValue = if (isSelected) AppColors.Primary else AppColors.TextMuted,
                animationSpec = spring(stiffness = Spring.StiffnessMedium),
            )
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelect(tab) }
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(tab.icon, contentDescription = tab.label, tint = tint, modifier = Modifier.size(22.dp))
                Spacer(Modifier.height(3.dp))
                Text(tab.label, color = tint, fontSize = 11.sp, textAlign = TextAlign.Center)
            }
        }
    }
}
