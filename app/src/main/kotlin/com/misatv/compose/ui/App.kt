package com.misatv.compose.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.collect
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.misatv.compose.data.Episode
import com.misatv.compose.data.LiveChannel
import com.misatv.compose.data.Vod
import android.widget.Toast
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AppActions(
    val nav: NavHostController,
    val vm: AppViewModel,
    val context: android.content.Context,
) {
    // 底部主壳（MainShell）的内层导航器。search/home/library/features 等 tab 页注册在这里，
    // 顶层 NavHost 未注册这些路由；由 MainShell 在创建 inner 后注入，go() 据此跳转，避免导航到不存在路由而闪退。
    var bottomNav: NavHostController? = null
    fun openDetail(vod: Vod) {
        // v83 对齐上游：打开详情立即作废本轮全源搜索，停止在途源请求与回填，
        // 避免搜索占用 JAR host 导致详情页取链排队卡死。
        vm.repo.cancelActiveSearch()
        // v127：蜘蛛 action（配置中心 / 网盘扫码登录）——对齐上游 tryHandleSpiderAction。
        // 名字像配置项时才检查，避免把普通视频的网址 id 误判成配置入口。
        val looksConfig = Regex("配置|网页|登录|网盘|云盘|扫码|管理|排序|线路").containsMatchIn(vod.name)
        if (looksConfig && !vod.isFolder) {
            val direct = when {
                isHttpUrl(vod.id) -> vod.id.trim()
                isHttpUrl(vod.remarks) -> vod.remarks.trim()
                else -> null
            }
            if (direct != null) {
                vm.spiderWeb = com.misatv.compose.spider.SpiderWeb(direct)
                nav.navigate("spiderWeb")
                return
            }
            val id = vod.id.trim()
            val actionName = vod.action.trim().ifBlank {
                if (id.length <= 24 && !id.contains('/') && !id.all { it.isDigit() }) id else ""
            }
            if (actionName.isNotBlank()) {
                vm.viewModelScope.launch {
                    val result = vm.repo.spiderAction(vod, actionName)
                    withContext(kotlinx.coroutines.Dispatchers.Main) {
                        when {
                            result.web != null -> {
                                vm.spiderWeb = result.web
                                nav.navigate("spiderWeb")
                            }
                            result.msg.isNotBlank() -> Toast.makeText(context, result.msg, Toast.LENGTH_SHORT).show()
                            else -> {
                                // 原生对话框由蜘蛛自己弹；无 web/msg 时按上游口径回落普通详情。
                                vm.detail = vod
                                vm.currentEpisode = null
                                if (nav.currentDestination?.route != "detail") nav.navigate("detail")
                            }
                        }
                    }
                }
                return
            }
        }
        // v125：网盘目录条目（vod_tag=1/folder）转目录浏览，而不是当普通详情打开失败。
        if (vod.isFolder) {
            vm.folderRoot = vod
            if (nav.currentDestination?.route != "folderBrowse") nav.navigate("folderBrowse")
            return
        }
        vm.detail = vod
        vm.currentEpisode = null
        if (nav.currentDestination?.route != "detail") nav.navigate("detail")
    }

    private fun isHttpUrl(s: String): Boolean {
        val t = s.trim()
        return (t.startsWith("http://", true) || t.startsWith("https://", true)) && !t.any { it.isWhitespace() }
    }

    fun openPlayer(vod: Vod, episode: Episode? = null) {
        vm.repo.cancelActiveSearch()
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

    /**
     * v79：网盘登录成功后的统一恢复。放在 AppActions（全局可访问），不再只依赖播放页 effect：
     * ① 清掉自动跳转去重标记，保证下次换线路仍能自动跳登录；
     * ② 触发播放器重新解析（Cookie 已注入）；
     * ③ 记录"需要恢复横屏"意图，由 AppRoot 的全局 effect 真正执行强制横屏。
     * 这样无论用户从详情页、播放页还是功能/设置页进登录，登录成功后都能恢复横屏播放。
     */
    fun resumeAfterLogin() {
        // v111 幂等闸门：登录成功后 WebView 继续跳转会再次触发 onPageFinished→polling=true，
        // 轮询重启后第二次检测到 cookie 会再次调用本方法 → playRetryTick++ 两次 →
        // 播放页 effect 跑两次，第一次被 composition 取消（日志 214034 的
        // "The coroutine scope left the composition"）。恢复流程尚在飞行中时直接忽略重复调用。
        if (vm.resumeFullscreenAfterLogin) return
        // 是否为了播放而登录：进入登录页时由播放/详情页设置的 pendingLoginProvider 判断。
        // 必须在清空前读取——功能/设置页纯账号登录时它为空，登录后不应强制跳播放页。
        val forPlay = vm.pendingLoginProvider.isNotBlank()
        vm.pendingLoginProvider = ""
        // 关键：不清空 autoLoginJumpKey。它记录「本集已自动跳过登录」，
        // 若这里清空，登录返回后播放页重新解析若仍 needLogin（cookie 未即时生效）
        // 会再次自动 go("driveLogin")，造成播放器↔登录页循环、返回键又进登录页。
        // 换线路需要重新登录时，由选集/换源入口单独清空。
        vm.loginForPlay = forPlay
        vm.playRetryTick++
        vm.resumeFullscreenAfterLogin = true
    }
}

val LocalAppActions = compositionLocalOf<AppActions> { error("AppActions not provided") }

@Composable
fun AppRoot() {
    val context = LocalContext.current
    val nav = rememberNavController()
    val vm: AppViewModel = viewModel(factory = viewModelFactory { AppViewModel(context.applicationContext as android.app.Application) })
    val actions = remember(nav, vm, context) { AppActions(nav, vm, context.applicationContext) }

    // v149：对齐上游 player_page.dart initState——导航到播放器/直播页的瞬间就锁定横屏，
    // 让目标页面首帧即横屏，不再出现"先竖屏进入、解析完地址再旋转"。
    // 恢复竖屏仍由各播放器页的 onDispose 负责，这里只处理"进入"。
    DisposableEffect(nav) {
        val listener = object : androidx.navigation.NavController.OnDestinationChangedListener {
            override fun onDestinationChanged(
                controller: androidx.navigation.NavController,
                destination: androidx.navigation.NavDestination,
                arguments: android.os.Bundle?,
            ) {
                if (destination.route == "player" || destination.route == "livePlayer") {
                    (context as? android.app.Activity)?.let { forceLandscape(it) }
                }
            }
        }
        nav.addOnDestinationChangedListener(listener)
        onDispose { nav.removeOnDestinationChangedListener(listener) }
    }

    // v120 设备流转：冷启动若开关已开则拉起 LAN 接收服务；收到 /flow 载荷弹确认框。
    var flowIncoming by remember { mutableStateOf<com.misatv.compose.data.FlowReceiver.FlowPayload?>(null) }
    DisposableEffect(vm.flowReceiveOn) {
        if (vm.flowReceiveOn) com.misatv.compose.data.FlowReceiver.start(context)
        // key 变化时 Compose 先 dispose 旧 effect 再执行新 effect，故这里无条件 stop，
        // 新的 start 随后执行；关闭开关时（新 effect 不 start）服务保持停止。
        onDispose { com.misatv.compose.data.FlowReceiver.stop() }
    }
    LaunchedEffect(Unit) {
        com.misatv.compose.data.FlowReceiver.incoming.collect { payload ->
            if (payload != null) flowIncoming = payload
        }
    }
    // 收到流转：确认后在合成临时源上起播（ephemeral 不写历史），播放页据此直接取直链。
    flowIncoming?.let { payload ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { com.misatv.compose.data.FlowReceiver.consume(); flowIncoming = null },
            title = { androidx.compose.material3.Text("收到设备流转") },
            text = {
                androidx.compose.material3.Text(
                    "来自「${payload.fromDevice}」的流转：\n《${payload.vodName}》" +
                        (if (payload.episodeName.isNotBlank()) " · ${payload.episodeName}" else "") +
                        "\n\n是否在本机播放？本机不会记录该片观看历史。",
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    vm.playIncomingFlow(payload)
                    vm.repo.cancelActiveSearch()
                    com.misatv.compose.data.FlowReceiver.consume()
                    flowIncoming = null
                    if (nav.currentDestination?.route != "player") nav.navigate("player")
                }) { androidx.compose.material3.Text("开始播放") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = {
                    com.misatv.compose.data.FlowReceiver.consume(); flowIncoming = null
                }) { androidx.compose.material3.Text("拒绝") }
            },
        )
    }

    // v120 老板键：实时同步当前路由，供 Activity 层判断「根页面首次返回只提示、双击才隐藏」。
    DisposableEffect(nav) {
        val listener = androidx.navigation.NavController.OnDestinationChangedListener { _, destination, _ ->
            com.misatv.compose.BossKey.currentRoute = destination.route ?: "shell"
        }
        nav.addOnDestinationChangedListener(listener)
        onDispose { nav.removeOnDestinationChangedListener(listener) }
    }

    // 回主屏/切后台立即停音：按 Home 键只触发 Activity ON_STOP，播放器页面不会 dispose，
    // 全局单例 PlayerHub 会继续出声。这里在生命周期层统一暂停（画中画模式 Activity 不 STOP，天然例外）。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                com.misatv.compose.RuntimeLog.log("Playback", "App ON_STOP -> pauseAll (回主屏停音)")
                com.misatv.compose.player.PlayerHub.pauseAll()
                // v145 issue#52：切后台自动上传本机状态到 WebDAV（开关默认关）。
                vm.autoSyncOnBackground()
            }
        }
        val lifecycle = lifecycleOwner.lifecycle
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    // v79：全局横屏恢复兜底——只依赖标志，不依赖任何具体页面是否在前台。
    // 登录成功后 resumeAfterLogin() 置位；这里负责：①回到播放页；②多次强制横屏，
    // 对抗 nav 返回动画/系统栏恢复对首次方向申请的覆盖。播放页自身的 effect 保留作双保险。
    LaunchedEffect(vm.resumeFullscreenAfterLogin) {
        if (vm.resumeFullscreenAfterLogin) {
            val forPlay = vm.loginForPlay
            com.misatv.compose.RuntimeLog.log(
                "LoginResume",
                "flag set forPlay=$forPlay route=${nav.currentDestination?.route}"
            )
            // 登录页自身会 delay 600~700ms 再 back()；等它退场、播放页回到前台再申请方向，
            // 否则方向申请会被登录页退场动画 / 系统栏恢复覆盖。
            kotlinx.coroutines.delay(900)
            if (!vm.resumeFullscreenAfterLogin) return@LaunchedEffect
            // 把网盘登录页从返回栈彻底移除：否则登录成功返回横屏后，
            // 用户点「返回」会先回到 driveLogin（而不是详情页），甚至再次进入登录页。
            while (nav.currentDestination?.route == "driveLogin") {
                nav.popBackStack()
            }
            if (forPlay) {
                // 从详情页进登录的场景：登录后主动回到播放页；playRetryTick 会触发重新解析+播放。
                if (nav.currentDestination?.route != "player" && vm.detail != null) {
                    nav.navigate("player")
                }
                val activity = context as? android.app.Activity
                // v154：原 repeat(4) 每次 340ms 调用 forceLandscape，而它内部还有 260ms 补一次，
                // 叠加成十几次「forceLandscape applied」刷屏（日志 09:24:23~24 铁证）。
                // forceLandscape 自身已含「立即 + 260ms 补一次」的双重保险，这里只调一次即可。
                if (activity != null && !activity.isFinishing && !activity.isDestroyed) {
                    forceLandscape(activity)
                }
                com.misatv.compose.RuntimeLog.log("Orientation", "login resume landscape applied")
            }
            vm.resumeFullscreenAfterLogin = false
            vm.loginForPlay = false
        }
    }

    MisaTheme(seedColor = vm.seedColor, themeMode = vm.themeMode) {
        CompositionLocalProvider(LocalAppActions provides actions) {
            NavHost(navController = nav, startDestination = "shell") {
                composable("shell") {
                    if (vm.immersiveMode) ImmersiveShell(vm) else MainShell(vm)
                }
                composable("detail") { DetailPage(vm) }
                composable("folderBrowse") { FolderBrowsePage(vm) }
                composable("spiderDebug") { SpiderDebugPage(vm) }
                composable("spiderWeb") { SpiderWebPage(vm) }
                composable("player") { PlayerPage(vm) }
                composable("livePlayer") { LivePlayerPage(vm) }
                composable("mediaLibrary") { MediaLibraryPage(vm) }
                composable("downloads") { DownloadsPage() }
                composable("videoDownloads") { VideoDownloadsPage() }
                composable("sync") { SyncPage(vm) }
                composable("dav") { DavBrowsePage(vm) }
                composable("subscription") { SubscriptionPage(vm) }
                composable("contentFilter") { ContentFilterPage() }
                composable("liveUa") { LiveUaPage(vm) }
                composable("siteManage") { SiteManagePage(vm) }
                composable("tvbus") { TvBusPage() }
                composable("sniffer") { WebSnifferPage(vm) }
                composable("epg") { EpgPage(vm) }
                composable("skipSegments") { SkipSegmentsPage(vm) }
                composable("profiles") { ProfilesPage(vm) }
                composable("sharePush") { SharePushPage(vm) }
                composable("party") { PartyPage() }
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
        // v120：启动自动检查更新（对齐上游 update_gate.dart，延迟 3s、每 tag 只提示一次）。
        UpdateGate()
    }
}

private fun viewModelFactory(block: () -> AppViewModel) = object : androidx.lifecycle.ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T = block() as T
}
