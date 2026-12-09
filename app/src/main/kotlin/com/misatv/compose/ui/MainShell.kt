package com.misatv.compose.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.delay

private data class Tab(val route: String, val label: String, val icon: @Composable () -> androidx.compose.ui.graphics.vector.ImageVector)

private val tabs = listOf(
    Tab("home", "首页", { Icons.Outlined.Home }),
    Tab("search", "搜索", { Icons.Outlined.Search }),
    Tab("live", "直播", { Icons.Outlined.VideoLibrary }),
    Tab("library", "追片", { Icons.Outlined.VideoLibrary }),
    Tab("features", "功能", { Icons.Outlined.Widgets }),
    Tab("settings", "设置", { Icons.Outlined.Settings }),
)

@Composable
fun MainShell(vm: AppViewModel) {
    val inner = rememberNavController()
    val prefs = remember { vm.repo.prefs }
    var eula by remember { mutableStateOf(!prefs.eulaAccepted) }
    var navVisible by remember { mutableStateOf(true) }
    var navHideToken by remember { mutableIntStateOf(0) }

    LaunchedEffect(prefs.navAutoHide, navHideToken) {
        if (prefs.navAutoHide) {
            delay(2600)
            navVisible = false
        } else navVisible = true
    }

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
                AnimatedVisibility(
                    visible = navVisible,
                    enter = slideInVertically { it },
                    exit = slideOutVertically { it },
                ) {
                    GlassNavBar(inner, prefs.navSize)
                }
            },
        ) { padding ->
            NavHost(inner, startDestination = "home", modifier = Modifier.padding(padding)) {
                composable("home") { HomePage(vm) }
                composable("search") { SearchPage(vm) }
                composable("live") { LivePage(vm) }
                composable("library") { LibraryPage(vm) }
                composable("features") { FeaturesPage() }
                composable("settings") { SettingsPage(vm) }
            }
        }
        if (eula) {
            AlertDialog(
                onDismissRequest = {},
                title = { Text("用户协议与免责声明") },
                text = {
                    Column {
                        val terms = listOf(
                            "本软件是本地播放器与信息聚合客户端，仅用于个人学习、研究与技术交流，不提供、不存储、不分发任何音视频内容。",
                            "软件不内置任何影视源、解析接口或直播源。所有订阅源、直播源均由你自行提供，其内容与合法性由你自行负责。",
                            "请遵守你所在地区的法律法规及内容服务条款，不得将本软件用于商业用途或任何违法用途。",
                            "使用本软件产生的一切后果由你自行承担；开发者不对第三方内容的可用性、合法性或安全性负责。",
                            "软件无账号、无遥测，数据只保存在本机。",
                        )
                        terms.forEachIndexed { i, t ->
                            Text("${i + 1}. $t", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp))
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

@Composable
private fun GlassNavBar(nav: NavHostController, size: Int) {
    val currentRoute by nav.currentBackStackEntryAsState()
    val route = currentRoute?.destination?.route
    val height = when (size) { 0 -> 50.dp; 2 -> 66.dp; 3 -> 78.dp; else -> 58.dp }
    val iconSize = when (size) { 0 -> 19.dp; 2 -> 23.dp; 3 -> 26.dp; else -> 21.dp }
    val labelSize = when (size) { 0 -> 11; 2 -> 13; 3 -> 14; else -> 12 }

    GlassPanel(
        modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 14.dp).fillMaxWidth(),
        radius = 22,
    ) {
        NavigationBar(
            modifier = Modifier.height(height),
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            tonalElevation = 0.dp,
        ) {
            tabs.forEach { tab ->
                val selected = route == tab.route
                NavigationBarItem(
                    selected = selected,
                    onClick = { if (route != tab.route) nav.navigate(tab.route) },
                    icon = {
                        Icon(
                            tab.icon(),
                            contentDescription = tab.label,
                            modifier = Modifier.size(iconSize),
                        )
                    },
                    label = {
                        Text(
                            tab.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = labelSize.sp),
                            textAlign = TextAlign.Center,
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.17f),
                        unselectedIconColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.68f),
                        unselectedTextColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.68f),
                    ),
                )
            }
        }
    }
}
