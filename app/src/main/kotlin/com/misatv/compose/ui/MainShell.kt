package com.misatv.compose.ui

import android.app.Activity
import androidx.compose.animation.core.EaseOutBack
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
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
import androidx.compose.material3.Button
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay

private data class Tab(
    val route: String,
    val label: String,
    val filled: ImageVector,
    val outline: ImageVector,
)

private val tabs = listOf(
    Tab("home", "首页", Icons.Filled.Home, Icons.Outlined.Home),
    Tab("search", "搜索", Icons.Filled.Search, Icons.Outlined.Search),
    Tab("live", "直播", Icons.Filled.LiveTv, Icons.Outlined.LiveTv),
    Tab("library", "追片", Icons.Filled.VideoLibrary, Icons.Outlined.VideoLibrary),
    Tab("features", "功能", Icons.Filled.Widgets, Icons.Outlined.Widgets),
    Tab("settings", "设置", Icons.Filled.Settings, Icons.Outlined.Settings),
)

@Composable
fun MainShell(vm: AppViewModel) {
    val inner = rememberNavController()
    // 把内层导航器注入到顶层 AppActions：首页顶部「搜索」等按钮调用 go("search")，
    // 该路由只注册在这个 inner NavHost，必须走它，否则顶层 navigate 会崩溃。
    val shellActions = LocalAppActions.current
    androidx.compose.runtime.DisposableEffect(inner) {
        shellActions.bottomNav = inner
        onDispose {
            if (shellActions.bottomNav === inner) shellActions.bottomNav = null
        }
    }
    val prefs = remember { vm.repo.prefs }
    var eula by remember { mutableStateOf(!prefs.eulaAccepted) }
    var navVisible by remember { mutableStateOf(true) }
    var navHideToken by remember { mutableIntStateOf(0) }

    LaunchedEffect(prefs.navAutoHide, navHideToken) {
        if (prefs.navAutoHide) {
            delay(1600)
            navVisible = false
        } else navVisible = true
    }

    // 加固壳 JAR 初始化时，壳自己会弹一个覆盖状态栏的"正在初始化本地代理"提示条。
    // 该提示来自第三方 JAR、无法通过 Compose 布局移动；这里在它出现期间隐藏状态栏，
    // 避免时间/电量被半透明提示条盖住，初始化结束后立即恢复。
    val view = LocalView.current
    LaunchedEffect(vm.spiderBusy) {
        val activity = view.context as? Activity ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(activity.window, view)
        if (vm.spiderBusy) {
            controller.hide(WindowInsetsCompat.Type.statusBars())
        } else {
            controller.show(WindowInsetsCompat.Type.statusBars())
        }
    }

    val dark = !MaterialTheme.colorScheme.isLightCompat
    Box(Modifier.fillMaxSize()) {
        AppBackdrop(dark)
        Box(Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                navVisible = true
                navHideToken++
            }
        }) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    if (navVisible) GlassNavBar(inner, vm.navSize)
                },
            ) { padding ->
                // 注意：Scaffold 的 padding 顶部已包含 statusBars，不要再叠加 statusBarsPadding，
                // 否则主页顶部出现大片空白（用户截图反馈）。
                NavHost(inner, startDestination = "home", modifier = Modifier.padding(padding)) {
                    composable("home") { HomePage(vm) }
                    composable("search") { SearchPage(vm) }
                    composable("live") { LivePage(vm) }
                    composable("library") { LibraryPage(vm) }
                    composable("features") { FeaturesPage() }
                    composable("settings") { SettingsPage(vm) }
                }
            }
        }
        if (eula) {
            AlertDialog(
                onDismissRequest = {},
                icon = { Icon(Icons.Filled.Widgets, null, tint = MaterialTheme.colorScheme.primary) },
                title = { Text("用户协议与免责声明") },
                text = {
                    Column {
                        Text("欢迎使用 MisaTV。开始使用前，请阅读并同意以下条款：", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(12.dp))
                        val terms = listOf(
                            "本软件是本地播放器与信息聚合客户端，仅用于个人学习、研究与技术交流，不提供、不存储、不分发任何音视频内容。",
                            "软件不内置任何影视源、解析接口或直播源。所有订阅源、直播源均由你自行提供，其内容与合法性由你自行负责。",
                            "请遵守你所在地区的法律法规及内容服务条款，不得将本软件用于商业用途或任何违法用途。",
                            "使用本软件产生的一切后果由你自行承担；开发者不对第三方内容的可用性、合法性或安全性负责。",
                            "软件无账号、无遥测，数据只保存在本机。",
                        )
                        terms.forEachIndexed { i, t ->
                            Row(Modifier.padding(bottom = 8.dp)) {
                                Text("${i + 1}.", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary))
                                Spacer(Modifier.width(6.dp))
                                Text(t, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = { prefs.eulaAccepted = true; eula = false }) { Text("同意并继续") }
                },
            )
        }
    }
}

private val ColorScheme.isLightCompat: Boolean
    get() = (0.299f * background.red + 0.587f * background.green + 0.114f * background.blue) > 0.5f

/** 1:1 对应上游 app_shell：玻璃横条 + 单一滑动指示条 + 双图标 + 缩放动画。 */
@Composable
private fun GlassNavBar(nav: NavHostController, size: Int) {
    val currentRoute by nav.currentBackStackEntryAsState()
    val route = currentRoute?.destination?.route
    val selectedIndex = tabs.indexOfFirst { it.route == route }.coerceAtLeast(0)

    val barHeight = when (size) { 0 -> 56; 2 -> 72; 3 -> 84; else -> 64 }
    val iconSize = when (size) { 0 -> 22; 2 -> 27; 3 -> 30; else -> 24 }
    val labelSize = when (size) { 0 -> 12; 2 -> 14; 3 -> 15; else -> 13 }
    val barMaxWidth = when (size) { 0 -> 560; 2 -> 720; 3 -> 820; else -> 640 }
    val navRadius = if (size >= 3) 26 else 22
    val itemRadius = if (size >= 3) 20 else 17
    val light = MaterialTheme.colorScheme.isLightCompat

    val indicator by animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = tween(240),
        label = "navIndicator",
    )

    Box(
        Modifier.fillMaxWidth().navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
        Alignment.Center,
    ) {
        Box(
            Modifier
                .widthIn(max = barMaxWidth.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(navRadius.dp))
                .background(brush = androidx.compose.ui.graphics.Brush.linearGradient(
                    if (light) listOf(Color(0xFFFFFFFF), Color(0xFFF2F6EE))
                    else listOf(Color(0xFF2C3529), Color(0xFF1A2118)),
                    start = androidx.compose.ui.geometry.Offset.Zero,
                    end = androidx.compose.ui.geometry.Offset.Infinite,
                ))
                .border(1.5.dp, if (light) Color(0x33000000) else Color(0x66FFFFFF), RoundedCornerShape(navRadius.dp))
                .padding(6.dp)
        ) {
            // 指示条必须与实际 tab 等宽：测量真实栏宽（px）后按 density 转成 dp。
            // 之前直接用 px 当 dp，导致指示条放大约 3 倍、覆盖 3 个 tab。
            val density = androidx.compose.ui.platform.LocalDensity.current
            var barWidthPx by remember { mutableIntStateOf(0) }
            val slotDp = with(density) { (barWidthPx / tabs.size.toFloat()).toDp() }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(barHeight.dp)
                    .onSizeChanged { barWidthPx = it.width }
            ) {
                Box(
                    Modifier
                        .offset(x = slotDp * indicator + 2.dp, y = 2.dp)
                        .width((slotDp - 4.dp).coerceAtLeast(0.dp))
                        .height((barHeight - 4).dp)
                        .clip(RoundedCornerShape(itemRadius.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
                )
                Row(Modifier.fillMaxWidth()) {
                    tabs.forEachIndexed { i, tab ->
                        val selected = selectedIndex == i
                        NavButton(
                            item = tab,
                            selected = selected,
                            iconSize = iconSize,
                            labelSize = labelSize,
                            radius = itemRadius,
                            height = barHeight,
                            light = light,
                            modifier = Modifier.weight(1f),
                        ) { if (!selected) nav.navigate(tab.route) { launchSingleTop = true } }
                    }
                }
            }
        }
    }
}

@Composable
private fun NavButton(
    item: Tab,
    selected: Boolean,
    iconSize: Int,
    labelSize: Int,
    radius: Int,
    height: Int,
    light: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val color = if (selected) MaterialTheme.colorScheme.primary
                else if (light) Color(0xFF5A6355)
                else Color.White.copy(alpha = 0.92f)
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.08f else 1f,
        animationSpec = tween(220, easing = EaseOutBack),
        label = "navScale",
    )
    Column(
        modifier = modifier
            .height(height.dp)
            .clip(RoundedCornerShape(radius.dp))
            .clickable(onClick = onClick),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = if (selected) item.filled else item.outline,
            contentDescription = item.label,
            tint = color,
            modifier = Modifier.size((iconSize * scale).dp),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            item.label,
            color = color,
            fontSize = labelSize.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}
