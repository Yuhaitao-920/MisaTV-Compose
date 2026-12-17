package com.misatv.desktop

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.material3.OutlinedTextField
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
import kotlinx.coroutines.flow.collect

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
            PlayerOverlayHost.hide()
            exitApplication()
        },
        state = windowState,
        title = "MisaTV Desktop",
    ) {
        AppTheme {
            AppShell(appState)
        }
    }

    // 播放器悬浮控制层：独立透明置顶窗口，浮在 mpv 原生 HWND 之上（对齐上游全屏控制层）。
    // 主窗口只画视频；控制 UI 由 PlayerPage 写进 PlayerOverlayHost.content 由这里渲染。
    if (PlayerOverlayHost.active.value) {
        // 关键：悬浮窗口必须「创建时」就带上主窗口的 size/position。
        // 无参 rememberWindowState() 会让窗口按内容自适应成约 640×480 并停在左上角，
        // 于是顶栏/圆钮/底栏全挤在半屏——这正是 v26 截图里控制层缩角落的根因。
        // 创建后再改 state.size 在 undecorated + resizable=false 窗口上不可靠，故必须初始化即对齐。
        val overlayState = rememberWindowState(
            position = windowState.position,
            size = windowState.size,
        )
        LaunchedEffect(Unit) {
            // 首帧再强制对齐一次，覆盖主窗口已最大化/已移动后再进播放器的情况。
            overlayState.position = windowState.position
            overlayState.size = windowState.size
            androidx.compose.runtime.snapshotFlow {
                Pair(windowState.position, windowState.size)
            }.collect { (pos, size) ->
                overlayState.position = pos
                overlayState.size = size
            }
        }
        Window(
            onCloseRequest = { PlayerOverlayHost.hide(); appState.popRoute() },
            state = overlayState,
            title = "MisaTV Player Controls",
            transparent = true,
            undecorated = true,
            resizable = false,
            alwaysOnTop = true,
        ) {
            androidx.compose.foundation.layout.Box(
                modifier = androidx.compose.ui.Modifier.fillMaxSize()
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown &&
                            ev.key == androidx.compose.ui.input.key.Key.Escape
                        ) {
                            PlayerOverlayHost.hide()
                            appState.popRoute()
                            true
                        } else false
                    },
            ) {
                PlayerOverlayHost.content?.invoke()
            }
        }
    }
}

@Composable
private fun AppShell(appState: AppState) {
    var selected by remember { mutableStateOf(Tab.Home) }
    var showImport by remember { mutableStateOf(false) }
    val globalSearchRequest by appState.searchRequest.collectAsState()
    val navStack by appState.nav.collectAsState()
    val bossHidden by appState.bossHidden.collectAsState()
    val settings by appState.settings.collectAsState()
    val bossCode = settings.bossKey.firstOrNull()?.uppercaseChar()?.code?.toLong() ?: 'B'.code.toLong()

    // 详情页「全源搜索 / 演职员点击」：跳搜索 Tab 并带关键词（对齐上游 detail_page）。
    LaunchedEffect(globalSearchRequest) {
        if (!globalSearchRequest.isNullOrBlank()) {
            appState.popToRoot()
            selected = Tab.Search
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(AppColors.appBackground)
        .onPreviewKeyEvent { event ->
            if (settings.bossKeyEnabled &&
                event.type == KeyEventType.KeyDown &&
                event.isCtrlPressed && event.isAltPressed &&
                event.key.keyCode == bossCode
            ) {
                appState.toggleBossHidden()
                true
            } else false
        }) {
        if (bossHidden) {
            Box(modifier = Modifier.fillMaxSize().background(AppColors.BgStart))
        } else Column(modifier = Modifier.fillMaxSize()) {
            // 页面内容必须放在 weight(1f) 容器里：各 Tab 页内部用 fillMaxSize()，
            // 若直接平铺会把整列高度吃满，导致底部导航栏被挤出屏幕。
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (selected) {
                    Tab.Home -> HomePage(
                        appState = appState,
                        onImportRequest = { showImport = true },
                        onSearchRequest = { q -> appState.requestGlobalSearch(q); selected = Tab.Search },
                    )
                    Tab.Search -> SearchPage(
                        appState = appState,
                        initialQuery = globalSearchRequest,
                        onQueryConsumed = { appState.consumeSearchRequest() },
                    )
                    Tab.Live -> LivePage(appState)
                    Tab.Library -> LibraryPage(appState)
                    Tab.Features -> FeaturesPage(appState)
                    Tab.Settings -> SettingsPage(appState, onImportRequest = { showImport = true })
                }
            }
            BottomBar(selected = selected, onSelect = { selected = it })
        }
        // 订阅导入弹窗（首页与设置页共用）：对齐上游 ui/widgets/import_sheet.dart。
        if (showImport) {
            ImportSheet(appState, onDismiss = { showImport = false })
        }
        // 二/三/四级页面：压栈覆盖在主 Tab 之上，栈顶即当前显示。
        navStack.lastOrNull()?.let { route -> RoutePage(appState, route) }
        // 蜘蛛原生对话框（扫码登录/配置中心）：事件到来自行弹窗。
        SpiderDialogHost(appState)
        // 应用内夸克扫码登录（播放鉴权失败时自动弹出 / 功能页入口）。
        QrLoginDialog(appState)
    }
}

/** 根据路由渲染对应页面（二/三/四级）。 */
@Composable
private fun RoutePage(appState: AppState, route: NavRoute) {
    when (route) {
        is NavRoute.Detail -> DetailPage(appState, route)
        is NavRoute.Category -> CategoryPage(appState, route)
        is NavRoute.Player -> PlayerPage(appState, route)
        is NavRoute.LivePlayer -> LivePlayerPage(appState, route)
        is NavRoute.Tool -> ToolPage(appState, route)
        is NavRoute.SettingsSub -> SettingsSubPage(appState, route)
    }
}

@Composable
private fun HomePage(
    appState: AppState,
    onImportRequest: () -> Unit,
    onSearchRequest: (String) -> Unit,
) {
    val sites by appState.sites.collectAsState()
    val active by appState.activeSite.collectAsState()
    val status by appState.status.collectAsState()
    val engine by appState.engine.collectAsState()

    var data by remember { mutableStateOf(HomeResult(emptyList(), emptyList())) }
    var selectedCat by remember { mutableStateOf<CategoryItem?>(null) }
    var page by remember { mutableIntStateOf(1) }
    var filters by remember { mutableStateOf(emptyMap<String, String>()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var quoteIndex by remember { mutableIntStateOf(0) }
    var showSourcePicker by remember { mutableStateOf(false) }
    var showFilter by remember { mutableStateOf(false) }
    var siteKeyword by remember { mutableStateOf("") }

    fun filtersAsJson(map: Map<String, String>): String = map.entries.joinToString(prefix = "{", postfix = "}") { (k, v) ->
        "\"${k.replace("\"", "\\\"")}\":\"${v.replace("\"", "\\\"")}\""
    }

    fun load(cat: CategoryItem?, pg: Int, flt: Map<String, String>) {
        val site = active ?: return
        loading = true; error = ""
        val onResult: (Result<HomeResult>) -> Unit = { res ->
            res.onSuccess { data = it; loading = false }
                .onFailure { error = it.message?.take(160) ?: "加载失败"; loading = false }
        }
        if (cat == null) {
            appState.loadHome(site, onResult = onResult)
        } else {
            appState.loadCategory(site, cat.id, pg.toString(), filtersAsJson(flt), onResult = onResult)
        }
    }

    // 引擎是后台异步启动的（下载/转换 JAR 可能几十秒），必须等它 Ready 再加载，
    // 否则 callSpider 会直接回「解析引擎未就绪」，而 effect 只依赖 active key 时
    // 引擎变 Ready 也不会重跑，首页就永远卡在「加载失败」。
    LaunchedEffect(active?.key, engine) {
        selectedCat = null; page = 1; filters = emptyMap(); error = ""
        when (engine) {
            EngineState.Ready -> if (active != null) load(null, 1, emptyMap())
            EngineState.Failed -> error = "解析引擎启动失败，请查看 data/logs 日志"
            else -> data = HomeResult(emptyList(), emptyList()) // Idle/Preparing：等引擎就绪
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(9000)
            quoteIndex = (quoteIndex + 1) % 5
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 8.dp)) {
        Spacer(Modifier.height(8.dp))
        UpstreamHomeHeader(
            quoteIndex = quoteIndex,
            onQuoteClick = onSearchRequest,
            onImport = onImportRequest,
        )
        Spacer(Modifier.height(14.dp))
        UpstreamSiteBar(
            siteName = active?.displayName ?: "未选择站点",
            siteCount = sites.size,
            status = status,
            keyword = siteKeyword,
            onKeywordChange = { siteKeyword = it },
            onPickSource = { showSourcePicker = true },
            onImport = onImportRequest,
            onSearch = {
                val site = active ?: return@UpstreamSiteBar
                if (siteKeyword.isBlank()) return@UpstreamSiteBar
                loading = true; error = ""
                appState.callSpider(site, "searchContent", siteKeyword, "1", onResult = { res ->
                    res.onSuccess { raw ->
                        data = parseDesktopHome("{\"list\":$raw}")
                        selectedCat = null
                        loading = false
                    }.onFailure { error = it.message?.take(160) ?: "搜索失败"; loading = false }
                })
            },
        )
        Spacer(Modifier.height(12.dp))
        UpstreamCategoryBar(
            items = data.categoryItems,
            selectedId = selectedCat?.id,
            hasFilters = selectedCat?.filters?.isNotEmpty() ?: data.filterGroups.isNotEmpty(),
            onSelect = { cat ->
                selectedCat = cat; page = 1; filters = emptyMap()
                load(cat, 1, emptyMap())
            },
            onFilter = { showFilter = true },
        )
        Spacer(Modifier.height(12.dp))

        if (active == null) {
            UpstreamEmptyState(
                title = "还没有配置站点",
                message = "导入订阅地址或本地 JSON 后，首页会直接按上游方式浏览片库。",
            ) {
                Button(onClick = onImportRequest) { Text("导入配置") }
            }
        } else if (engine == EngineState.Preparing || engine == EngineState.Idle) {
            // 引擎后台准备中（下载/转换 JAR、解包加固壳），给明确提示而不是假“加载失败”。
            UpstreamLoadingBanner(active!!.displayName, status.ifBlank { "正在准备解析引擎…" }, onPickSource = { showSourcePicker = true })
            Spacer(Modifier.height(8.dp))
            UpstreamSkeletonGrid()
        } else if (loading && data.vods.isEmpty()) {
            UpstreamLoadingBanner(active!!.displayName, status, onPickSource = { showSourcePicker = true })
            Spacer(Modifier.height(8.dp))
            UpstreamSkeletonGrid()
        } else if (error.isNotBlank()) {
            UpstreamEmptyState(title = "加载失败", message = error) {
                Button(onClick = {
                    if (engine == EngineState.Failed) appState.startEngine()
                    else load(selectedCat, page, filters)
                }) { Text("重试") }
            }
        } else if (data.vods.isEmpty()) {
            UpstreamEmptyState(
                title = "这个站点暂时没有内容",
                message = "换一个站点或分类看看",
            ) {
                OutlinedButton(onClick = { showSourcePicker = true }) { Text("切换站点") }
            }
        } else {
            if (loading) {
                UpstreamLoadingBanner(active!!.displayName, status, onPickSource = { showSourcePicker = true })
                Spacer(Modifier.height(6.dp))
            }
            Box(modifier = Modifier.weight(1f)) {
                UpstreamPosterGrid(
                    vods = data.vods,
                    onOpen = { vod ->
                        if (vod.isFolder) appState.pushRoute(NavRoute.Category(active!!, vod.name, vod.id))
                        else appState.pushRoute(NavRoute.Detail(active!!, vod))
                    },
                )
            }
            if (selectedCat != null) {
                UpstreamPageBar(
                    page = page,
                    pageCount = data.pageCount,
                    loading = loading,
                    onPrev = { if (page > 1) { page -= 1; load(selectedCat, page, filters) } },
                    onNext = { page += 1; load(selectedCat, page, filters) },
                    onJump = { input ->
                        val target = input.toIntOrNull()?.coerceAtLeast(1) ?: 1
                        page = target; load(selectedCat, page, filters)
                    },
                )
            }
        }
    }

    if (showFilter) {
        UpstreamFilterDialog(
            selected = selectedCat,
            initial = filters,
            onDismiss = { showFilter = false },
            onApply = { applied ->
                filters = applied; showFilter = false
                selectedCat?.let { load(it, 1, applied) }
            },
        )
    }
    if (showSourcePicker) {
        UpstreamSourcePickerDialog(
            sites = sites,
            activeKey = active?.key,
            onSelect = { site ->
                appState.selectSite(site); showSourcePicker = false
            },
            onDismiss = { showSourcePicker = false },
            onImport = onImportRequest,
        )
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
private fun BottomBar(selected: Tab, onSelect: (Tab) -> Unit) {
    // 上游常规外壳：居中的玻璃胶囊导航，宽屏最大 640dp，带滑动选中块。
    Box(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp), contentAlignment = Alignment.BottomCenter) {
        BoxWithConstraints(
            modifier = Modifier.widthIn(max = 640.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(AppColors.Glass)
                .border(1.dp, AppColors.GlassBorder, RoundedCornerShape(22.dp))
                .padding(5.dp),
        ) {
            val slot = maxWidth / Tab.entries.size
            Box(modifier = Modifier.fillMaxWidth().height(58.dp)) {
                Box(
                    modifier = Modifier.offset(x = slot * selected.ordinal + 2.dp)
                        .width(slot - 4.dp).height(54.dp)
                        .clip(RoundedCornerShape(17.dp))
                        .background(AppColors.Primary.copy(alpha = 0.17f)),
                )
                Row(modifier = Modifier.fillMaxWidth()) {
                    Tab.entries.forEach { tab ->
                        val isSelected = tab == selected
                        val tint by animateColorAsState(
                            targetValue = if (isSelected) AppColors.Primary else AppColors.TextMuted,
                            animationSpec = spring(stiffness = Spring.StiffnessMedium),
                        )
                        Column(
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(17.dp))
                                .clickable { onSelect(tab) }
                                .padding(horizontal = 4.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(tab.icon, contentDescription = tab.label, tint = tint, modifier = Modifier.size(21.dp))
                            Spacer(Modifier.height(3.dp))
                            Text(tab.label, color = tint, fontSize = 12.sp, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}
