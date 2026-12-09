package com.misatv.compose.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.misatv.compose.data.Episode
import com.misatv.compose.data.LiveChannel
import com.misatv.compose.data.Vod

data class AppActions(
    val nav: NavHostController,
    val vm: AppViewModel,
) {
    // 底部主壳（MainShell）的内层导航器。search/home/library/features 等 tab 页注册在这里，
    // 顶层 NavHost 未注册这些路由；由 MainShell 在创建 inner 后注入，go() 据此跳转，避免导航到不存在路由而闪退。
    var bottomNav: NavHostController? = null
    fun openDetail(vod: Vod) {
        vm.detail = vod
        vm.currentEpisode = null
        if (nav.currentDestination?.route != "detail") nav.navigate("detail")
    }

    fun openPlayer(vod: Vod, episode: Episode? = null) {
        vm.detail = vod
        vm.currentEpisode = episode ?: vod.episodes.firstOrNull()
        nav.navigate("player")
    }

    fun openLivePlayer(channel: LiveChannel) {
        vm.liveChannel = channel
        nav.navigate("livePlayer")
    }

    fun go(route: String) {
        // 底部 tab 页只注册在 MainShell 的内层 NavHost；优先用内层导航器，避免顶层 navigate 未注册路由闪退。
        if (route in setOf("home", "search", "library", "features")) {
            bottomNav?.let { inner ->
                if (inner.currentDestination?.route != route) inner.navigate(route)
                return
            }
        }
        if (nav.currentDestination?.route != route) nav.navigate(route)
    }

    fun back() = nav.popBackStack()
}

val LocalAppActions = compositionLocalOf<AppActions> { error("AppActions not provided") }

@Composable
fun AppRoot() {
    val context = LocalContext.current
    val nav = rememberNavController()
    val vm: AppViewModel = viewModel(factory = viewModelFactory { AppViewModel(context.applicationContext as android.app.Application) })
    val actions = remember(nav, vm) { AppActions(nav, vm) }

    MisaTheme(seedColor = vm.seedColor, themeMode = vm.themeMode) {
        CompositionLocalProvider(LocalAppActions provides actions) {
            NavHost(navController = nav, startDestination = "shell") {
                composable("shell") {
                    if (vm.immersiveMode) ImmersiveShell(vm) else MainShell(vm)
                }
                composable("detail") { DetailPage(vm) }
                composable("player") { PlayerPage(vm) }
                composable("livePlayer") { LivePlayerPage(vm) }
                composable("mediaLibrary") { MediaLibraryPage() }
                composable("downloads") { DownloadsPage() }
                composable("videoDownloads") { VideoDownloadsPage() }
                composable("sync") { SyncPage() }
                composable("dav") { DavBrowsePage() }
                composable("subscription") { SubscriptionPage(vm) }
                composable("contentFilter") { ContentFilterPage() }
                composable("logs") { LogsPage() }
                composable("about") { AboutPage() }
                composable("driveLogin") { DriveLoginPage() }
                composable("playerSettings") { PlayerSettingsPage() }
                composable("appearance") { AppearancePage(vm) }
                composable("siteList") { SiteListPage(vm) }
                composable("history") { HistoryPage(vm) }
                composable("favorites") { FavoritesPage(vm) }
                // 顶层入口：首页「去设置」、设置页「直播线路」等 go() 调用直达，
                // 避免 navigate 到未注册路由导致崩溃。
                composable("settings") { SettingsPage(vm) }
                composable("live") { LivePage(vm) }
                // 兜底：沉浸式模式/异常路径下顶部「搜索」按钮 go("search") 不因路由缺失而闪退。
                composable("search") { SearchPage(vm) }
            }
        }
    }
}

private fun viewModelFactory(block: () -> AppViewModel) = object : androidx.lifecycle.ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T = block() as T
}
