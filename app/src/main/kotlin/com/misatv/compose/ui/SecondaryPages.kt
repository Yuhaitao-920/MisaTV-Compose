package com.misatv.compose.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
private fun SubPage(title: String, content: @Composable () -> Unit) {
    val actions = LocalAppActions.current
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(8.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { actions.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 8.dp))
        }
        content()
    }
}

@Composable
fun MediaLibraryPage() {
    SubPage("媒体库") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("本地媒体", "扫描本机视频，加入媒体库") }
            item {
                GlassPanel(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Column(Modifier.padding(20.dp)) {
                        Text("本地文件不会上传", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text("媒体库只读取你主动选择的目录，索引和播放记录均保存在本机。", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(14.dp))
                        Button(onClick = {}) { Text("选择目录") }
                    }
                }
            }
            item { SectionHeader("媒体类型") }
            items(listOf("视频", "音频", "图片", "收藏夹")) { label ->
                SettingRow(Icons.Default.Download, label, "0 个项目") {}
            }
        }
    }
}

@Composable
fun DownloadsPage() {
    val vm = LocalAppActions.current.vm
    val downloads by vm.repo.downloads.collectAsState()
    SubPage("下载管理") {
        if (downloads.isEmpty()) {
            EmptyState(Icons.Default.Download, "暂无下载任务", "在详情页点击下载，任务会显示在这里。")
        } else {
            LazyColumn {
                items(downloads) { item ->
                    SettingRow(Icons.Default.Download, item.title, "${item.state} · ${(item.progress * 100).toInt()}%",
                        trailing = {
                            IconButton(onClick = { vm.repo.removeDownload(item.title) }) { Icon(Icons.Default.Delete, "删除") }
                        })
                }
            }
        }
    }
}

@Composable
fun VideoDownloadsPage() {
    val vm = LocalAppActions.current.vm
    val downloads by vm.repo.downloads.collectAsState()
    SubPage("视频下载") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("视频下载", "离线缓存与清晰度选择") }
            if (downloads.isEmpty()) {
                item { EmptyState(Icons.Default.Download, "暂无缓存视频", "播放页可以发起离线缓存。") }
            } else {
                items(downloads) { item ->
                    SettingRow(Icons.Default.Download, item.title, item.state,
                        trailing = { IconButton(onClick = { vm.repo.removeDownload(item.title) }) { Icon(Icons.Default.Delete, "删除") } })
                }
            }
        }
    }
}

@Composable
fun SyncPage() {
    var endpoint by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    SubPage("数据同步") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("同步", "可选：把收藏与历史同步到你自己的服务") }
            item {
                OutlinedTextField(value = endpoint, onValueChange = { endpoint = it }, label = { Text("WebDAV / 自建服务地址") }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), singleLine = true)
            }
            item {
                OutlinedTextField(value = token, onValueChange = { token = it }, label = { Text("令牌") }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), singleLine = true)
            }
            item {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    Button(onClick = { scope.launch { /* 同步操作由用户服务决定 */ } }) { Text("上传") }
                    Spacer(Modifier.padding(8.dp))
                    TextButton(onClick = {}) { Text("下载") }
                }
            }
            item { SettingRow(Icons.Default.Sync, "自动同步", "当前：关闭") {} }
        }
    }
}

@Composable
fun DavBrowsePage() {
    var url by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    SubPage("DAV 浏览") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("WebDAV", "连接你自己的网盘服务") }
            item { OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("服务地址") }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), singleLine = true) }
            item { OutlinedTextField(value = user, onValueChange = { user = it }, label = { Text("用户名") }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), singleLine = true) }
            item { OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("密码") }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), singleLine = true) }
            item {
                Button(onClick = { message = if (url.isBlank()) "请输入服务地址" else "连接需在设备侧完成，请确认地址可访问。" }, modifier = Modifier.padding(20.dp)) { Text("连接") }
            }
            if (message.isNotBlank()) item { Text(message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp)) }
        }
    }
}

@Composable
fun SubscriptionPage(vm: AppViewModel) {
    var url by remember { mutableStateOf(vm.repo.prefs.subscriptionUrl) }
    var message by remember { mutableStateOf("") }
    val spider by vm.repo.spiderState.collectAsState()
    val scope = rememberCoroutineScope()
    SubPage("订阅与站点") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("导入订阅", "MisaTV 不内置任何影视源") }
            item { OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("订阅地址") }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), singleLine = true) }
            item {
                Button(onClick = {
                    scope.launch {
                        message = vm.repo.importSubscription(url).fold(
                            onSuccess = { "已导入 $it 个站点" },
                            onFailure = { "导入失败：${it.message}" },
                        )
                        vm.site = vm.repo.sites.value.firstOrNull()
                        vm.loadHome()
                    }
                }, modifier = Modifier.padding(20.dp)) { Text("导入") }
            }
            if (message.isNotBlank()) item { Text(message, modifier = Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodySmall) }
            item { SettingRow(Icons.Default.Cloud, "Spider 状态", spider.errorMessage ?: spider.status) {} }
            item {
                Text(
                    "支持 TVBox / CatVod 订阅格式（JSON）。JAR 与加固壳蜘蛛会在导入后按需加载；首次转换可能需要几分钟。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                    modifier = Modifier.padding(20.dp),
                )
            }
        }
    }
}

@Composable
fun ContentFilterPage() {
    val prefs = LocalAppActions.current.vm.repo.prefs
    var words by remember { mutableStateOf(prefs.blockedWords) }
    SubPage("内容过滤") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("内容过滤", "命中屏蔽词的内容将不会显示") }
            item {
                OutlinedTextField(value = words, onValueChange = { words = it }, label = { Text("屏蔽词，每行一个") }, minLines = 6, modifier = Modifier.fillMaxWidth().padding(20.dp))
            }
            item {
                Button(onClick = { prefs.blockedWords = words }, modifier = Modifier.padding(horizontal = 20.dp)) { Text("保存") }
            }
        }
    }
}

@Composable
fun LogsPage() {
    SubPage("运行日志") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("运行日志", "本机诊断信息") }
            item { SettingRow(Icons.Default.FilterList, "Spider 加载状态", LocalAppActions.current.vm.repo.spiderState.value.status) {} }
            item { Text("如遇到播放或订阅问题，请记录出错时的操作与站点名称。", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(20.dp)) }
        }
    }
}

@Composable
fun AboutPage() {
    SubPage("关于") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("MisaTV Compose", "Kotlin + Jetpack Compose + Media3") }
            item {
                Text(
                    "本软件是本地播放器与信息聚合客户端，仅用于个人学习、研究与技术交流，不提供、不存储、不分发任何音视频内容。\n\n" +
                        "软件不内置任何影视源、解析接口或直播源。所有订阅源、直播源均由你自行提供，其内容与合法性由你自行负责。\n\n" +
                        "请遵守你所在地区的法律法规及内容服务条款，不得将本软件用于商业用途或任何违法用途。\n\n" +
                        "软件无账号、无遥测，数据只保存在本机。",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(20.dp),
                )
            }
        }
    }
}

@Composable
fun DriveLoginPage() {
    val prefs = LocalAppActions.current.vm.repo.prefs
    var cookie by remember { mutableStateOf(prefs.driveCookie) }
    var message by remember { mutableStateOf("") }
    SubPage("网盘扫码登录") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("网盘登录", "扫码或粘贴 Cookie") }
            item {
                GlassPanel(modifier = Modifier.padding(20.dp)) {
                    Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(shape = RoundedCornerShape(12.dp), color = Color.White, modifier = Modifier.padding(8.dp)) {
                            Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                repeat(9) { row ->
                                    Row {
                                        repeat(9) { col ->
                                            val on = ((row * 9 + col) * 7 + row) % 3 == 0
                                            Surface(color = if (on) Color.Black else Color.White, modifier = Modifier.padding(1.dp).then(Modifier)) {
                                                Spacer(Modifier.padding(2.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text("请使用网盘 App 扫描二维码；若无法扫码，可在下方粘贴 Cookie。", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item { OutlinedTextField(value = cookie, onValueChange = { cookie = it }, label = { Text("Cookie") }, minLines = 3, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) }
            item {
                Button(onClick = { prefs.driveCookie = cookie; message = "Cookie 已保存到本机" }, modifier = Modifier.padding(20.dp)) { Text("保存") }
            }
            if (message.isNotBlank()) item { Text(message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp)) }
        }
    }
}

@Composable
fun PlayerSettingsPage() {
    val prefs = LocalAppActions.current.vm.repo.prefs
    var speed by remember { mutableStateOf(prefs.playerSpeed) }
    var fit by remember { mutableStateOf(prefs.playerFit) }
    var danmaku by remember { mutableStateOf(prefs.danmakuEnabled) }
    var subtitle by remember { mutableStateOf(prefs.subtitleSize) }
    SubPage("播放器设置") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("播放", "默认播放参数") }
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("默认倍速", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
                            FilterChip(selected = speed == s, onClick = { speed = s; prefs.playerSpeed = s }, label = { Text("${s}x") })
                        }
                    }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("画面比例", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("自适应", "拉伸", "填充", "裁剪").forEachIndexed { i, label ->
                            FilterChip(selected = fit == i, onClick = { fit = i; prefs.playerFit = i }, label = { Text(label) })
                        }
                    }
                }
            }
            item { SettingRow(Icons.Default.FilterList, "弹幕", "默认开启弹幕层", trailing = { Checkbox(checked = danmaku, onCheckedChange = { danmaku = it; prefs.danmakuEnabled = it }) }) }
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("字幕字号：$subtitle", style = MaterialTheme.typography.titleSmall)
                    androidx.compose.material3.Slider(value = subtitle.toFloat(), onValueChange = { subtitle = it.toInt(); prefs.subtitleSize = subtitle }, valueRange = 12f..32f)
                }
            }
        }
    }
}

@Composable
fun AppearancePage(vm: AppViewModel) {
    val prefs = vm.repo.prefs
    var seed by remember { mutableStateOf(prefs.seedColor) }
    var mode by remember { mutableStateOf(prefs.themeMode) }
    var navSize by remember { mutableStateOf(prefs.navSize) }
    var immersive by remember { mutableStateOf(prefs.immersiveMode) }
    val colors = listOf(0xFF8BC34A.toInt(), 0xFF4CAF50.toInt(), 0xFF2196F3.toInt(), 0xFFFF9800.toInt(), 0xFFE91E63.toInt(), 0xFF9C27B0.toInt())
    SubPage("外观") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("外观", "主题、深浅色与导航栏") }
            item {
                Column(Modifier.padding(20.dp)) {
                    Text("主题色", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        colors.forEach { c ->
                            Surface(
                                color = Color(c),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .padding(2.dp)
                                    .clickable { seed = c; prefs.seedColor = c },
                            ) {
                                Spacer(modifier = Modifier.padding(16.dp))
                            }
                        }
                    }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("主题模式", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("跟随系统", "深色", "浅色").forEachIndexed { i, label ->
                            FilterChip(selected = mode == i, onClick = { mode = i; prefs.themeMode = i }, label = { Text(label) })
                        }
                    }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("导航栏尺寸", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("紧凑", "标准", "较大", "超大").forEachIndexed { i, label ->
                            FilterChip(selected = navSize == i, onClick = { navSize = i; prefs.navSize = i }, label = { Text(label) })
                        }
                    }
                }
            }
            item { SettingRow(Icons.Default.Cloud, "沉浸观影模式", "切换到 TV 大屏布局", trailing = { Checkbox(checked = immersive, onCheckedChange = { immersive = it; prefs.immersiveMode = it }) }) }
            item { Text("主题变更会在重新进入应用后完全生效。", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(20.dp)) }
        }
    }
}

@Composable
fun SiteListPage(vm: AppViewModel) {
    val sites by vm.repo.sites.collectAsState()
    SubPage("站点管理") {
        if (sites.isEmpty()) {
            EmptyState(Icons.Default.Cloud, "还没有站点", "在设置中导入订阅后，站点会显示在这里。")
        } else {
            LazyColumn {
                items(sites) { site ->
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
                        Column(Modifier.padding(14.dp)) {
                            Text(site.displayName, style = MaterialTheme.typography.titleSmall)
                            Text(site.api.ifBlank { site.spiderToken }, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
