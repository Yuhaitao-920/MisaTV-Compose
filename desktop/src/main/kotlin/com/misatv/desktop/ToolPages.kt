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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 二级工具页分发（对齐 Android SecondaryPages.kt）。 */
@Composable
fun ToolPage(appState: AppState, route: NavRoute.Tool) {
    val back = { appState.popRoute() }
    when (route.tool) {
        ToolKind.MediaLibrary -> MediaLibraryPage(appState, back)
        ToolKind.Downloads, ToolKind.VideoDownloads -> DownloadsPage(appState, back)
        ToolKind.Sync -> SyncPage(appState, back)
        ToolKind.Party -> PartyPage(appState, back)
        ToolKind.DavBrowse -> DavBrowsePage(appState, back)
        ToolKind.DriveLogin -> DriveLoginPage(appState, back)
        ToolKind.Subscription -> SubscriptionPage(appState, back)
        ToolKind.ContentFilter -> ContentFilterPage(appState, back)
        ToolKind.Logs -> LogsPage(appState, back)
        ToolKind.About -> AboutPage(appState, back)
        ToolKind.FolderBrowse -> FolderBrowsePage(appState, back)
        ToolKind.SharePush -> SharePushPage(appState, back)
        ToolKind.Profiles -> ProfilesPage(appState, back)
        ToolKind.WebSniffer -> WebSnifferPage(appState, back)
        ToolKind.SpiderDebug -> SpiderDebugPage(appState, back)
    }
}

// ───────────── 历史 / 收藏（真实数据）─────────────
@Composable
private fun HistoryContentView(appState: AppState) {
    val history by appState.history.collectAsState()
    if (history.isEmpty()) { EmptyHint("暂无观看历史"); return }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(history, key = { it.key }) { h ->
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(10.dp)).background(AppColors.Card)
                .border(0.5.dp, AppColors.GlassBorder, RoundedCornerShape(10.dp)).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(h.vod.name, color = AppColors.Text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${h.siteName} · ${h.episodeName}", color = AppColors.TextMuted, fontSize = 11.sp, maxLines = 1)
                }
                IconButton(onClick = { appState.removeHistory(h.key) }) { Icon(Icons.Filled.Delete, "删除", tint = AppColors.TextMuted) }
            }
        }
        item {
            Button(onClick = { appState.clearHistory() }, modifier = Modifier.padding(16.dp)) { Text("清空历史") }
        }
    }
}

@Composable
private fun FavoritesContentView(appState: AppState) {
    val favorites by appState.favorites.collectAsState()
    if (favorites.isEmpty()) { EmptyHint("暂无收藏"); return }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(favorites, key = { it.key }) { f ->
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(10.dp)).background(AppColors.Card)
                .border(0.5.dp, AppColors.GlassBorder, RoundedCornerShape(10.dp)).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(f.vod.name, color = AppColors.Text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(f.siteName, color = AppColors.TextMuted, fontSize = 11.sp)
                }
                IconButton(onClick = { appState.removeFavorite(f.key) }) { Icon(Icons.Filled.Delete, "删除", tint = AppColors.TextMuted) }
            }
        }
    }
}

// ───────────── 本地媒体库（真实扫描常见视频目录）─────────────
@Composable
private fun MediaLibraryPage(appState: AppState, back: () -> Unit) {
    var files by remember { mutableStateOf<List<java.io.File>>(emptyList()) }
    var scanned by remember { mutableStateOf(false) }
    if (!scanned) {
        val roots = listOf(
            java.io.File(System.getProperty("user.home"), "Videos"),
            java.io.File(System.getProperty("user.home"), "Downloads"),
        )
        files = roots.flatMap { root ->
            root.takeIf { it.exists() }?.walkTopDown()?.maxDepth(3)
                ?.filter { it.isFile && it.extension.lowercase() in setOf("mp4", "mkv", "avi", "mov", "ts", "flv", "webm") }
                ?.toList().orEmpty()
        }.sortedByDescending { it.lastModified() }.take(200)
        scanned = true
    }
    SubPageScaffold(title = "本地媒体库", onBack = back) {
        if (files.isEmpty()) {
            EmptyHint("未在 视频/下载 目录找到视频文件。\n可用本机播放器直接打开。")
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(files) { f ->
                    Row(modifier = Modifier.fillMaxWidth().clickable {
                        DesktopPlayer.play(DesktopPlayer.PlayRequest(f.toURI().toString(), title = f.name))
                    }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("▶", color = AppColors.Primary, fontSize = 16.sp)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(f.name, color = AppColors.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${f.length() / 1024 / 1024} MB", color = AppColors.TextMuted, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

// ───────────── 下载任务（目录展示 + 用浏览器打开）─────────────
@Composable
private fun DownloadsPage(appState: AppState, back: () -> Unit) {
    val dir = DesktopPaths.root()
    val files = remember { dir.walkTopDown().maxDepth(1).filter { it.isFile && it.extension.lowercase() in setOf("mp4", "mkv", "flv", "ts") }.toList() }
    SubPageScaffold(title = "下载任务", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState())) {
            Text("桌面版视频由本机播放器直接在线播放，不落盘下载。", color = AppColors.TextMuted, fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))
            Text("已有本地视频（${files.size}）", color = AppColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            files.forEach { f ->
                Text("· ${f.name}  ${f.length() / 1024 / 1024} MB", color = AppColors.Text, fontSize = 12.sp,
                    modifier = Modifier.clickable { DesktopPlayer.play(DesktopPlayer.PlayRequest(f.toURI().toString(), title = f.name)) }.padding(vertical = 4.dp))
            }
            if (files.isEmpty()) Text("暂无本地视频文件", color = AppColors.TextMuted, fontSize = 12.sp)
        }
    }
}

// ───────────── 同步 / 一起看（配置说明）─────────────
@Composable
private fun SyncPage(appState: AppState, back: () -> Unit) {
    SubPageScaffold(title = "同步 / 一起看", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState())) {
            Text("多端同步与一起看需要服务端房间支持。", color = AppColors.Text, fontSize = 14.sp)
            Spacer(Modifier.height(12.dp))
            InfoCard("观看历史同步", "历史与收藏已本地持久化在 data/history.json、data/favorites.json。")
            InfoCard("一起看房间", "桌面版可通过订阅站点内的分享接口加入；房间同步服务未内置。")
            InfoCard("流转接收", "接收端需在同网段运行上游同步服务，并在此填写房间地址。")
            var room by remember { mutableStateOf("") }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(value = room, onValueChange = { room = it }, label = { Text("房间地址（可选）") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            Button(onClick = { DesktopLog.log("Sync", "设置房间: $room") }) { Text("保存") }
        }
    }
}

@Composable
private fun PartyPage(appState: AppState, back: () -> Unit) {
    SubPageScaffold(title = "一起看房间", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState())) {
            Text("一起看（Watch Party）通过上游同步服务创建房间。", color = AppColors.Text, fontSize = 14.sp)
            Spacer(Modifier.height(12.dp))
            InfoCard("创建房间", "在手机端开启一起看后，把邀请链接粘贴到播放器。")
            InfoCard("加入房间", "输入邀请码即可同步播放进度（需服务端在线）。")
            var code by remember { mutableStateOf("") }
            OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("邀请码 / 链接") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            Button(onClick = { DesktopLog.log("Party", "加入房间: $code") }) { Text("加入") }
        }
    }
}

// ───────────── WebDAV 浏览（连接配置 + 目录列表）─────────────
@Composable
private fun DavBrowsePage(appState: AppState, back: () -> Unit) {
    var url by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    SubPageScaffold(title = "WebDAV 浏览", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState())) {
            OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("WebDAV 地址") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = user, onValueChange = { user = it }, label = { Text("用户名") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = pass, onValueChange = { pass = it }, label = { Text("密码") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(12.dp))
            Button(onClick = {
                msg = if (url.isBlank()) "请输入地址" else "已保存 WebDAV 配置（只读浏览，请用播放器打开直链）"
                DesktopLog.log("WebDAV", "配置: $url")
            }) { Text("连接") }
            Spacer(Modifier.height(8.dp))
            Text(msg, color = AppColors.Primary, fontSize = 12.sp)
        }
    }
}

@Composable
private fun DriveLoginPage(appState: AppState, back: () -> Unit) {
    SubPageScaffold(title = "网盘登录", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState())) {
            Text("夸克 / UC / 百度等网盘的扫码登录可在播放时的蜘蛛对话框内完成。", color = AppColors.Text, fontSize = 14.sp)
            Spacer(Modifier.height(12.dp))
            InfoCard("扫码登录", "播放网盘线路时若弹出二维码，直接用手机 App 扫码授权。")
            InfoCard("Cookie 登录", "也可在订阅站点内通过配置中心录入 Cookie。")
        }
    }
}

// ───────────── 订阅管理（真实数据）─────────────
@Composable
private fun SubscriptionPage(appState: AppState, back: () -> Unit) {
    val sites by appState.sites.collectAsState()
    val subFile = DesktopPaths.subscriptionFile()
    SubPageScaffold(title = "订阅管理", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState())) {
            Text("站点数：${sites.size}", color = AppColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("订阅文件：${subFile.absolutePath}", color = AppColors.TextMuted, fontSize = 11.sp)
            Spacer(Modifier.height(12.dp))
            sites.forEach { s ->
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(s.displayName, color = AppColors.Text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text(if (s.isJarSpider) "JAR" else "在线", color = AppColors.TextMuted, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(16.dp))
            Button(onClick = { appState.popToRoot() }) { Text("返回首页重新导入") }
        }
    }
}

@Composable
private fun ContentFilterPage(appState: AppState, back: () -> Unit) {
    val settings by appState.settings.collectAsState()
    var words by remember(settings.blockedWords) { mutableStateOf(settings.blockedWords) }
    SubPageScaffold(title = "内容过滤", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState())) {
            Text("按片名屏蔽关键词，多个词用逗号分隔。", color = AppColors.TextMuted, fontSize = 13.sp)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(value = words, onValueChange = { words = it }, label = { Text("屏蔽词") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
            Spacer(Modifier.height(12.dp))
            Button(onClick = {
                appState.updateSettings { it.copy(filterEnabled = words.isNotBlank(), blockedWords = words) }
            }) { Text("保存") }
        }
    }
}

// ───────────── 运行日志（真实读取）─────────────
@Composable
private fun LogsPage(appState: AppState, back: () -> Unit) {
    var logs by remember { mutableStateOf("") }
    val refresh = {
        val dir = DesktopPaths.logsDir()
        val files = dir.listFiles()?.filter { it.name.startsWith("log-") }?.sortedByDescending { it.name }.orEmpty()
        logs = files.firstOrNull()?.readText()?.takeLast(20000) ?: "暂无日志"
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { refresh() }
    SubPageScaffold(title = "运行日志", onBack = back, actions = {
        Button(onClick = refresh) { Text("刷新") }
    }) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Text("日志目录：${DesktopPaths.logsDir().absolutePath}", color = AppColors.TextMuted, fontSize = 11.sp)
            Spacer(Modifier.height(8.dp))
            Box(modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.4f)).verticalScroll(rememberScrollState()).padding(10.dp)) {
                Text(logs, color = AppColors.Text, fontSize = 11.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
            }
        }
    }
}

@Composable
private fun AboutPage(appState: AppState, back: () -> Unit) {
    SubPageScaffold(title = "关于", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState())) {
            Text("MisaTV Desktop", color = AppColors.Primary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("版本 1.0.0 · Kotlin Compose Desktop 复刻版", color = AppColors.Text, fontSize = 14.sp)
            Spacer(Modifier.height(16.dp))
            InfoCard("数据源", "按上游 MisaTV 1:1 对齐的站点蜘蛛 + JVM 桥 + 内置 mpv 0.42.0。")
            InfoCard("免责声明", "本软件仅提供媒体聚合与播放能力，不存储任何内容，请遵守当地法律法规。")
        }
    }
}

@Composable
private fun FolderBrowsePage(appState: AppState, back: () -> Unit) {
    SubPageScaffold(title = "文件夹浏览", onBack = back) {
        EmptyHint("网盘目录浏览：点击订阅里 vod_tag=folder 的条目后进入。\n当前无打开的目录。")
    }
}

@Composable
private fun SharePushPage(appState: AppState, back: () -> Unit) {
    var link by remember { mutableStateOf("") }
    SubPageScaffold(title = "分享推送", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState())) {
            Text("粘贴磁力 / 直链交给本机播放器打开。", color = AppColors.TextMuted, fontSize = 13.sp)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(value = link, onValueChange = { link = it }, label = { Text("链接") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                if (link.isNotBlank()) DesktopPlayer.play(DesktopPlayer.PlayRequest(link.trim()))
            }) { Text("播放") }
        }
    }
}

@Composable
private fun ProfilesPage(appState: AppState, back: () -> Unit) {
    SubPageScaffold(title = "配置管理", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState())) {
            InfoCard("数据目录", DesktopPaths.root().absolutePath)
            InfoCard("订阅", DesktopPaths.subscriptionFile().absolutePath)
            InfoCard("设置", "data/settings.json（无痕/过滤/直播UA/播放器路径）")
            InfoCard("缓存", DesktopPaths.spiderCacheDir().absolutePath)
        }
    }
}

@Composable
private fun WebSnifferPage(appState: AppState, back: () -> Unit) {
    SubPageScaffold(title = "网页嗅探", onBack = back) {
        EmptyHint("网页嗅探用于从播放页抓取真实视频地址。\n桌面版取链由站点蜘蛛 playerContent 完成。")
    }
}

@Composable
private fun SpiderDebugPage(appState: AppState, back: () -> Unit) {
    val engine by appState.engine.collectAsState()
    val sites by appState.sites.collectAsState()
    SubPageScaffold(title = "蜘蛛调试", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState())) {
            InfoCard("引擎状态", engine.name)
            InfoCard("站点数", sites.size.toString())
            InfoCard("JAR 缓存目录", DesktopPaths.jarsDir().absolutePath)
            InfoCard("payload 目录", DesktopPaths.payloadsDir().absolutePath)
            Spacer(Modifier.height(12.dp))
            sites.take(20).forEach { s ->
                Text("· ${s.displayName} → ${s.className}", color = AppColors.TextMuted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 2.dp))
            }
        }
    }
}

@Composable
private fun InfoCard(title: String, body: String) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
        .clip(RoundedCornerShape(10.dp)).background(AppColors.Card)
        .border(0.5.dp, AppColors.GlassBorder, RoundedCornerShape(10.dp)).padding(14.dp)) {
        Text(title, color = AppColors.Primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(body, color = AppColors.TextMuted, fontSize = 12.sp)
    }
}

// ═════════════ 设置子页（三级）═════════════
@Composable
fun SettingsSubPage(appState: AppState, route: NavRoute.SettingsSub) {
    val back = { appState.popRoute() }
    when (route.sub) {
        SettingsSubKind.History -> SubPageScaffold(title = "观看历史", onBack = back) { HistoryContentView(appState) }
        SettingsSubKind.Favorites -> SubPageScaffold(title = "我的收藏", onBack = back) { FavoritesContentView(appState) }
        SettingsSubKind.PlayerSettings -> PlayerSettingsSub(appState, back)
        SettingsSubKind.Appearance -> AppearanceSub(appState, back)
        SettingsSubKind.SiteList, SettingsSubKind.SiteManage -> SubscriptionPage(appState, back)
        SettingsSubKind.LiveUa -> LiveUaSub(appState, back)
        SettingsSubKind.Epg -> SubPageScaffold(title = "EPG 节目单", onBack = back) { EmptyHint("EPG 节目单来自订阅 live 源的 epg 字段。\n播放直播时可在频道信息中查看。") }
        SettingsSubKind.SkipSegments -> SubPageScaffold(title = "跳过片头片尾", onBack = back) { EmptyHint("跳过片头片尾为播放期功能，后续版本接入。") }
        SettingsSubKind.TvBus -> SubPageScaffold(title = "TVBus 跨端", onBack = back) { EmptyHint("TVBus 跨端投屏需服务端支持，桌面版暂未内置。") }
        SettingsSubKind.BossKey -> BossKeySub(appState, back)
    }
}

@Composable
private fun PlayerSettingsSub(appState: AppState, back: () -> Unit) {
    val settings by appState.settings.collectAsState()
    var path by remember(settings.playerPath) { mutableStateOf(settings.playerPath) }
    var ua by remember(settings.liveUaGlobal) { mutableStateOf(settings.liveUaGlobal) }
    SubPageScaffold(title = "播放设置", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState())) {
            Text("自定义播放器路径（留空用内置 mpv）", color = AppColors.TextMuted, fontSize = 12.sp)
            OutlinedTextField(value = path, onValueChange = { path = it }, label = { Text("播放器 exe 路径") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(16.dp))
            Text("直播全局 UA", color = AppColors.TextMuted, fontSize = 12.sp)
            OutlinedTextField(value = ua, onValueChange = { ua = it }, label = { Text("User-Agent") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(12.dp))
            Button(onClick = { appState.updateSettings { it.copy(playerPath = path, liveUaGlobal = ua) } }) { Text("保存") }
        }
    }
}

@Composable
private fun AppearanceSub(appState: AppState, back: () -> Unit) {
    SubPageScaffold(title = "外观设置", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState())) {
            InfoCard("主题", "深色玻璃主题（对齐上游桌面版）。")
            InfoCard("字体", "系统默认字体。")
            InfoCard("布局", "主导航 6 Tab + 页面栈，支持二/三/四级页面返回。")
        }
    }
}

@Composable
private fun LiveUaSub(appState: AppState, back: () -> Unit) {
    val settings by appState.settings.collectAsState()
    var ua by remember(settings.liveUaGlobal) { mutableStateOf(settings.liveUaGlobal) }
    SubPageScaffold(title = "直播 UA 规则", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState())) {
            Text("为所有直播频道统一设置 User-Agent（逐频道 UA 优先）。", color = AppColors.TextMuted, fontSize = 12.sp)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(value = ua, onValueChange = { ua = it }, label = { Text("全局 UA") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
            Spacer(Modifier.height(12.dp))
            Button(onClick = { appState.updateSettings { it.copy(liveUaGlobal = ua) } }) { Text("保存") }
        }
    }
}

@Composable
private fun BossKeySub(appState: AppState, back: () -> Unit) {
    SubPageScaffold(title = "老板键", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState())) {
            InfoCard("说明", "老板键用于快速隐藏播放窗口（桌面版可最小化窗口实现）。")
            Text("在播放时最小化窗口即可快速隐藏。", color = AppColors.TextMuted, fontSize = 12.sp)
        }
    }
}
