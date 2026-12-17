package com.misatv.desktop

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import okhttp3.Request
import java.io.File

private fun card(modifier: Modifier = Modifier) = modifier
    .clip(RoundedCornerShape(10.dp)).background(AppColors.Card)
    .border(0.5.dp, AppColors.GlassBorder, RoundedCornerShape(10.dp))

/** 真实下载列表：新增/暂停/继续/取消/删除/播放。 */
@Composable
fun RealDownloadsPage(appState: AppState, back: () -> Unit) {
    val tasks by DownloadService.tasks.collectAsState()
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    SubPageScaffold(title = "下载管理", onBack = back, actions = {
        Button(onClick = { DownloadService.dir() }) { Text("目录") }
    }) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
            OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("视频直链 / m3u8") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("文件名（可选）") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                if (url.isNotBlank()) {
                    DownloadService.enqueue(url.trim(), name.takeIf { it.isNotBlank() })
                    url = ""; name = ""
                }
            }) { Text("开始下载") }
            Spacer(Modifier.height(8.dp))
            Text("保存位置：${DownloadService.dir().absolutePath}", color = AppColors.TextMuted, fontSize = 11.sp)
            Spacer(Modifier.height(12.dp))
            if (tasks.isEmpty()) {
                Text("暂无下载任务", color = AppColors.TextMuted, fontSize = 13.sp)
            } else tasks.forEach { t ->
                Column(modifier = card(Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 10.dp).padding(12.dp))) {
                    Text(t.name, color = AppColors.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${t.state} · ${t.done / 1024 / 1024} / ${t.size / 1024 / 1024} MB ${if (t.size > 0) "${t.percent}%" else ""}",
                        color = AppColors.TextMuted, fontSize = 11.sp)
                    if (t.size > 0) LinearProgressIndicator(progress = { t.percent / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                    if (t.error.isNotBlank()) Text(t.error, color = AppColors.Live, fontSize = 11.sp)
                    Row(modifier = Modifier.padding(top = 6.dp)) {
                        if (t.state == "下载中") Button(onClick = { DownloadService.pause(t.id) }) { Text("暂停") }
                        else Button(onClick = { DownloadService.resume(t.id) }) { Text("继续") }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { DownloadService.cancel(t.id) }) { Text("取消") }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { DownloadService.remove(t.id) }) { Text("删除") }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = {
                            DesktopPlayer.play(DesktopPlayer.PlayRequest(t.file.toURI().toString(), title = t.name))
                        }) { Text("播放") }
                    }
                }
            }
        }
    }
}

/** WebDAV：真实 PROPFIND / 下载。 */
@Composable
fun RealDavBrowsePage(appState: AppState, back: () -> Unit) {
    var url by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<DavService.Entry>>(emptyList()) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun browse(target: String) {
        scope.launch {
            runCatching { DavService.list(target, user, pass) }
                .onSuccess { entries = it; message = "共 ${it.size} 项"; url = target }
                .onFailure { message = "失败：${it.message?.take(120)}" }
        }
    }
    SubPageScaffold(title = "WebDAV 浏览", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
            OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("WebDAV 地址") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(6.dp))
            Row {
                OutlinedTextField(value = user, onValueChange = { user = it }, label = { Text("用户名") },
                    modifier = Modifier.weight(1f), singleLine = true)
                Spacer(Modifier.width(8.dp))
                OutlinedTextField(value = pass, onValueChange = { pass = it }, label = { Text("密码") },
                    modifier = Modifier.weight(1f), singleLine = true)
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = { browse(url) }) { Text("列出目录") }
            Spacer(Modifier.height(6.dp))
            Text(message, color = AppColors.Primary, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            entries.forEach { e ->
                Row(modifier = card(Modifier.fillMaxWidth().padding(10.dp).clickable {
                    val base = url.trimEnd('/')
                    val child = if (e.href.startsWith("http")) e.href else base + "/" + e.href.trimStart('/')
                    if (e.isDir) browse(child) else {
                        message = "已开始下载 ${e.name}"
                        scope.launch {
                            runCatching {
                                val target = File(DownloadService.dir(), e.name)
                                DavService.download(child, user, pass, target)
                                message = "已保存：${target.absolutePath}"
                            }.onFailure { message = "下载失败：${it.message}" }
                        }
                    }
                }), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (e.isDir) "📁" else "▶", fontSize = 16.sp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.name, color = AppColors.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (!e.isDir) Text("${e.size / 1024 / 1024} MB", color = AppColors.TextMuted, fontSize = 11.sp)
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

/** 同步：配置包导出/导入 + WebDAV 备份。 */
@Composable
fun RealSyncPage(appState: AppState, back: () -> Unit) {
    var target by remember { mutableStateOf(File(DesktopPaths.root(), "backup/misatv-backup.json").absolutePath) }
    var dav by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    SubPageScaffold(title = "同步 / 备份", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
            Text("把历史、收藏、设置、网盘登录态打包成一个 JSON 文件。", color = AppColors.TextMuted, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = target, onValueChange = { target = it }, label = { Text("备份文件路径") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            Row {
                Button(onClick = {
                    runCatching { DesktopStore.exportBundle(File(target)) }
                        .onSuccess { message = "已导出：$target" }
                        .onFailure { message = "导出失败：${it.message}" }
                }) { Text("导出") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    runCatching { DesktopStore.importBundle(File(target)); message = "已导入，重启后生效" }
                        .onFailure { message = "导入失败：${it.message}" }
                }) { Text("导入") }
            }
            Spacer(Modifier.height(16.dp))
            Text("WebDAV 远程备份", color = AppColors.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
           _outlined("WebDAV 目录 URL", dav) { dav = it }
            Spacer(Modifier.height(8.dp))
            Text(message, color = AppColors.Primary, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            InfoText("导出包含：history.json / favorites.json / settings.json / search_history.json / drive_accounts.json")
            InfoText("导入会覆盖同名文件；网盘凭据导入后需要重启引擎才会重新写入蜘蛛目录。")
        }
    }
}

@Composable
private fun _outlined(label: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = change, label = { Text(label) },
        modifier = Modifier.fillMaxWidth(), singleLine = true)
}

@Composable
private fun InfoText(text: String) {
    Text("· $text", color = AppColors.TextMuted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 3.dp))
}

/** 一起看：局域网房间。 */
@Composable
fun RealPartyPage(appState: AppState, back: () -> Unit) {
    val messages by PartyService.messages.collectAsState()
    var address by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    val myIp = runCatching { java.net.InetAddress.getLocalHost().hostAddress }.getOrDefault("127.0.0.1")
    SubPageScaffold(title = "一起看房间", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
            InfoText("本机地址：$myIp:9912。同一局域网内一人开房间，其他人填地址加入。")
            Spacer(Modifier.height(8.dp))
            Row {
                Button(onClick = { message = PartyService.host() }) { Text("开房间") }
                Spacer(Modifier.width(8.dp))
                OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("对方地址") },
                    modifier = Modifier.weight(1f), singleLine = true)
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    message = runCatching { PartyService.join(address.trim().ifBlank { myIp }) }
                        .getOrElse { "加入失败：${it.message}" }
                }) { Text("加入") }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("要同步的播放链接") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            Row {
                Button(onClick = { PartyService.send("play", url.trim(), PlaybackController.current?.timePos() ?: 0.0) }) { Text("同步播放") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { PartyService.send("pause", url.trim(), PlaybackController.current?.timePos() ?: 0.0) }) { Text("同步暂停") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { PartyService.stop(); message = "已离开房间" }) { Text("离开") }
            }
            Spacer(Modifier.height(8.dp))
            Text(message, color = AppColors.Primary, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            messages.take(30).forEach { Text(it, color = AppColors.TextMuted, fontSize = 11.sp) }
        }
    }
}

/** 文件夹浏览：真实本地目录导航 + 播放。 */
@Composable
fun RealFolderBrowsePage(appState: AppState, back: () -> Unit) {
    var dir by remember { mutableStateOf(File(System.getProperty("user.home"))) }
    val files = remember(dir) {
        runCatching { dir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })).orEmpty() }
            .getOrDefault(emptyList())
    }
    val media = setOf("mp4", "mkv", "avi", "mov", "ts", "flv", "webm", "m3u8")
    SubPageScaffold(title = "文件夹浏览", onBack = back, actions = {
        Button(onClick = { dir = dir.parentFile ?: dir }) { Text("上级") }
    }) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Text(dir.absolutePath, color = AppColors.TextMuted, fontSize = 11.sp)
            Spacer(Modifier.height(8.dp))
            LazyColumn {
                items(files, key = { it.absolutePath }) { f ->
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
                        .clip(RoundedCornerShape(8.dp)).background(AppColors.Card).padding(10.dp)
                        .clickable {
                            if (f.isDirectory) dir = f
                            else if (f.extension.lowercase() in media) {
                                DesktopPlayer.play(DesktopPlayer.PlayRequest(f.toURI().toString(), title = f.name))
                            }
                        }, verticalAlignment = Alignment.CenterVertically) {
                        Text(if (f.isDirectory) "📁" else "▶", fontSize = 15.sp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(f.name, color = AppColors.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (!f.isDirectory) Text("${f.length() / 1024 / 1024} MB", color = AppColors.TextMuted, fontSize = 10.sp)
                        }
                    }
                }
            }
        }
    }
}

/** 网页嗅探：抓取页面里的 m3u8/mp4。 */
@Composable
fun RealWebSnifferPage(appState: AppState, back: () -> Unit) {
    var url by remember { mutableStateOf("") }
    var html by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<String>>(emptyList()) }
    var msg by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    SubPageScaffold(title = "网页嗅探", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
            OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("播放页地址") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            Row {
                Button(onClick = {
                    scope.launch {
                        msg = "抓取中…"
                        runCatching {
                            val req = Request.Builder().url(url.trim())
                                .header("User-Agent", "Mozilla/5.0").build()
                            AppState.sharedHttp.newCall(req).execute().use { it.body?.string().orEmpty() }
                        }.onSuccess { text ->
                            html = text
                            found = Regex("""https?://[^\s"'<>]+?\.(?:m3u8|mp4|mkv|flv)(?:\?[^\s"'<>]*)?""", RegexOption.IGNORE_CASE)
                                .findAll(text).map { it.value }.distinct().take(100).toList()
                            msg = "找到 ${found.size} 条地址"
                        }.onFailure { msg = "失败：${it.message?.take(120)}" }
                    }
                }) { Text("抓取页面") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    found = Regex("""https?://[^\s"'<>]+?\.(?:m3u8|mp4|mkv|flv)(?:\?[^\s"'<>]*)?""", RegexOption.IGNORE_CASE)
                        .findAll(html).map { it.value }.distinct().take(100).toList()
                    msg = "从粘贴内容找到 ${found.size} 条"
                }) { Text("从文本解析") }
            }
            Spacer(Modifier.height(6.dp))
            Text(msg, color = AppColors.Primary, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = html, onValueChange = { html = it }, label = { Text("页面 HTML（可粘贴）") },
                modifier = Modifier.fillMaxWidth().height(140.dp), maxLines = 6)
            Spacer(Modifier.height(10.dp))
            found.forEach { u ->
                Text(u, color = AppColors.Text, fontSize = 11.sp,
                    modifier = Modifier.clickable { DesktopPlayer.play(DesktopPlayer.PlayRequest(u)) }.padding(vertical = 4.dp))
            }
        }
    }
}

/** 蜘蛛调试：直接发 RPC。 */
@Composable
fun RealSpiderDebugPage(appState: AppState, back: () -> Unit) {
    val sites by appState.sites.collectAsState()
    val engine by appState.engine.collectAsState()
    var className by remember { mutableStateOf(sites.firstOrNull()?.className.orEmpty()) }
    var method by remember { mutableStateOf("homeContent") }
    var args by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    SubPageScaffold(title = "蜘蛛调试", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
            InfoText("引擎状态：$engine · 站点 ${sites.size}")
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = className, onValueChange = { className = it }, label = { Text("类名") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(value = method, onValueChange = { method = it }, label = { Text("方法") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(value = args, onValueChange = { args = it },
                label = { Text("参数（每行一个；ext 由站点自动注入时留空）") },
                modifier = Modifier.fillMaxWidth(), minLines = 3)
            Spacer(Modifier.height(8.dp))
            Row {
                Button(onClick = {
                    val ext = sites.firstOrNull { it.className == className }?.ext.orEmpty()
                    val real = args.lines().filter { it.isNotBlank() }
                    val all = buildList { if (ext.isNotBlank()) add(ext); addAll(real) }
                    result = "调用中…"
                    appState.debugCall(className, method, all) { res ->
                        result = res.fold({ it.take(20000) }, { "错误：${it.message?.take(300)}" })
                    }
                }) { Text("调用") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    className = sites.firstOrNull()?.className.orEmpty()
                    method = "homeContent"; args = ""; result = ""
                }) { Text("重置为首页") }
            }
            Spacer(Modifier.height(8.dp))
            Text(result, color = AppColors.TextMuted, fontSize = 11.sp,
                modifier = card(Modifier.fillMaxWidth().padding(12.dp)))
        }
    }
}

/** EPG 节目单。 */
@Composable
fun RealEpgPage(appState: AppState, back: () -> Unit) {
    val sources by appState.liveSources.collectAsState()
    var url by remember { mutableStateOf(sources.firstOrNull { it.epg.isNotBlank() }?.epg.orEmpty()) }
    var programs by remember { mutableStateOf<List<EpgService.Program>>(emptyList()) }
    var msg by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    SubPageScaffold(title = "EPG 节目单", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("EPG XMLTV 地址") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                scope.launch {
                    msg = "加载中…"
                    runCatching { EpgService.fetch(url.trim()) }
                        .onSuccess { programs = it; msg = "共 ${it.size} 条节目" }
                        .onFailure { msg = "失败：${it.message?.take(120)}" }
                }
            }) { Text("加载") }
            Spacer(Modifier.height(6.dp))
            Text(msg, color = AppColors.Primary, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            LazyColumn {
                items(programs, key = { it.channel + it.start + it.title }) { p ->
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)
                        .let { card(it.padding(10.dp)) }) {
                        Text("${p.channel} · ${p.title}", color = AppColors.Text, fontSize = 13.sp)
                        Text("${p.start} → ${p.end}", color = AppColors.TextMuted, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

/** 跳过片头片尾设置（真实生效于播放器页）。 */
@Composable
fun RealSkipSegmentsPage(appState: AppState, back: () -> Unit) {
    val settings by appState.settings.collectAsState()
    var intro by remember(settings.skipIntroSec) { mutableStateOf(settings.skipIntroSec.toString()) }
    var outro by remember(settings.skipOutroSec) { mutableStateOf(settings.skipOutroSec.toString()) }
    SubPageScaffold(title = "跳过片头片尾", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
            InfoText("正数秒数：播放开始自动跳到该时间；片尾剩多少秒时自动跳到结尾。0 表示关闭。")
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = intro, onValueChange = { intro = it }, label = { Text("片头秒数") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = outro, onValueChange = { outro = it }, label = { Text("片尾秒数") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(10.dp))
            Button(onClick = {
                appState.updateSettings {
                    it.copy(skipIntroSec = intro.toIntOrNull()?.coerceIn(0, 3600) ?: 0,
                        skipOutroSec = outro.toIntOrNull()?.coerceIn(0, 3600) ?: 0)
                }
            }) { Text("保存") }
            Spacer(Modifier.height(10.dp))
            Button(onClick = { PlaybackController.current?.seek(intro.toIntOrNull()?.toDouble() ?: 0.0) }) {
                Text("立即跳到片头结束")
            }
        }
    }
}

/** TVBus：局域网发现 + 推送。 */
@Composable
fun RealTvBusPage(appState: AppState, back: () -> Unit) {
    val devices by TvBusService.devices.collectAsState()
    var address by remember { mutableStateOf("") }
    var payload by remember { mutableStateOf("") }
    SubPageScaffold(title = "TVBus 跨端", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
            InfoText("UDP 9911 广播发现同网段设备；可把播放链接或消息推给设备。")
            Spacer(Modifier.height(8.dp))
            Row {
                Button(onClick = { TvBusService.start() }) { Text("开始发现") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { TvBusService.stop() }) { Text("停止") }
            }
            Spacer(Modifier.height(10.dp))
            devices.forEach { d ->
                Text(d, color = AppColors.Text, fontSize = 12.sp,
                    modifier = Modifier.clickable { address = d.substringAfter('(').substringBefore(')') }.padding(vertical = 4.dp))
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("目标 IP") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = payload, onValueChange = { payload = it }, label = { Text("播放链接 / 消息") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            Row {
                Button(onClick = { TvBusService.broadcast(payload) }) { Text("广播") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { TvBusService.sendTo(address.trim(), payload) }) { Text("发送") }
            }
        }
    }
}

/** 老板键。 */
@Composable
fun RealBossKeyPage(appState: AppState, back: () -> Unit) {
    val settings by appState.settings.collectAsState()
    var enabled by remember(settings.bossKeyEnabled) { mutableStateOf(settings.bossKeyEnabled) }
    var key by remember(settings.bossKey) { mutableStateOf(settings.bossKey) }
    SubPageScaffold(title = "老板键", onBack = back) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = enabled, onCheckedChange = { enabled = it })
                Text("启用 Ctrl + Alt + 快捷键隐藏界面", color = AppColors.Text, fontSize = 13.sp)
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = key, onValueChange = { key = it.uppercase().take(1) },
                label = { Text("单字母快捷键，如 B") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(10.dp))
            Button(onClick = {
                appState.updateSettings { it.copy(bossKeyEnabled = enabled, bossKey = key.ifBlank { "B" }) }
            }) { Text("保存") }
            Spacer(Modifier.height(8.dp))
            Button(onClick = { appState.toggleBossHidden() }) { Text("立即隐藏 / 恢复") }
            InfoText("隐藏后按同样的组合键即可恢复。")
        }
    }
}

/** 外观设置：主题模式选择（写入设置文件，启动时生效）。 */
@Composable
fun RealAppearancePage(appState: AppState, back: () -> Unit) {
    val settings by appState.settings.collectAsState()
    Column(modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
        InfoText("当前主题：${settings.themeMode}。深色玻璃为桌面复刻基准外观。")
        Spacer(Modifier.height(8.dp))
        Button(onClick = { appState.updateSettings { it.copy(themeMode = "dark") } }) { Text("深色玻璃") }
        Spacer(Modifier.height(8.dp))
        Button(onClick = { appState.updateSettings { it.copy(themeMode = "system") } }) { Text("跟随系统") }
    }
}
