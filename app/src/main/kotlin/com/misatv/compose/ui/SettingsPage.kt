package com.misatv.compose.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAddCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** 设置页：1:1 对应上游 settings_page.dart 三分页结构。 */
@Composable
fun SettingsPage(vm: AppViewModel) {
    val context = LocalContext.current
    val actions = LocalAppActions.current
    val prefs = vm.repo.prefs
    val spider by vm.repo.spiderState.collectAsState()
    // 输入状态提升到 VM：从主页站点胶囊/设置页任一入口进入都不丢失（修复"要输两遍"）；
    // 且不在 onValueChange 里 trim，避免输入法逐字输入时被改写。
    val url = vm.subscriptionInput
    fun setUrl(v: String) { vm.subscriptionInput = v }
    var page by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf(false) }
    var importMessage by remember { mutableStateOf("") }
    // v126④：订阅备注名（对齐上游 profile_name_sync，链接→名字 LWW 跨端同步）。
    var subName by remember { mutableStateOf(vm.repo.subscriptionName(url)) }
    val keyboard = LocalSoftwareKeyboardController.current
    // issue #75：TV 焦点可达 + 剪贴板粘贴，免遥控器逐字输入长订阅地址。
    val urlFocus = remember { FocusRequester() }
    var showJarDialog by remember { mutableStateOf(false) }
    var jarInput by remember { mutableStateOf(prefs.spiderArtifact) }
    // 检查更新（对齐上游 update_dialog.dart）：复刻版仅提示，不自动替换 APK。
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateRelease by remember { mutableStateOf<com.misatv.compose.data.UpdateChecker.Release?>(null) }
    var updateError by remember { mutableStateOf("") }

    // issue #75：进入「内容」页时把焦点给订阅输入框，TV 遥控器方向键可直接到达。
    LaunchedEffect(page) {
        if (page == 0) runCatching { urlFocus.requestFocus() }
    }

    fun doImport() {
        val target = url.trim()
        if (target.isBlank() || importing) return
        keyboard?.hide()
        importing = true
        importMessage = "正在导入…"
        scope.launch {
            val result = vm.repo.importSubscription(target)
            importMessage = result.fold(
                onSuccess = { "已导入 $it 个站点" },
                onFailure = { "导入失败：${it.message}" },
            )
            // 复用 afterImport：秒显缓存 + 后台解包 + force 刷新，与订阅页导入流程一致。
            vm.afterImport()
            importing = false
        }
    }

    val pages = listOf(
        Triple(Icons.Default.PlaylistAddCheck, "内容", 0),
        Triple(Icons.Default.PlayArrow, "播放", 1),
        Triple(Icons.Default.Cloud, "账号", 2),
    )

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 8.dp, bottom = 120.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("设置", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.height(3.dp))
                    Text("所有数据都只保存在这台设备上", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f))
                }
                if (page == 0) {
                    FilledTonalButton(onClick = { actions.go("subscription") }) {
                        Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("导入源")
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                pages.forEach { (icon, label, idx) ->
                    val selected = page == idx
                    Column(
                        Modifier.clickable { page = idx }.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(icon, null, modifier = Modifier.size(18.dp), tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(6.dp))
                            Text(label, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.height(8.dp))
                        Box(Modifier.height(2.dp).fillMaxWidth().background(if (selected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        if (page == 0) {
            item {
                SettingsCard {
                    SectionHead(Icons.Default.PlaylistAddCheck, "订阅配置", "${vm.repo.sites.value.size} 个")
                    Text("导入 TVBox JSON 订阅开始使用", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(value = url, onValueChange = { setUrl(it) },
                        modifier = Modifier.fillMaxWidth().focusRequester(urlFocus), singleLine = true,
                        placeholder = { Text("https://example.com/subscription.json", fontSize = 13.sp) }, shape = RoundedCornerShape(18.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { doImport() }),
                        trailingIcon = {
                            androidx.compose.material3.IconButton(onClick = {
                                val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                val text = runCatching {
                                    cm?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                                }.getOrDefault("").trim()
                                if (text.isNotBlank()) { setUrl(text); importMessage = "已从剪贴板粘贴订阅地址" }
                                else importMessage = "剪贴板里没有可用的订阅地址"
                            }) { Icon(Icons.Filled.ContentPaste, "粘贴订阅地址", modifier = Modifier.size(18.dp)) }
                        },
                        colors = androidx.compose.material3.TextFieldDefaults.colors(
                            unfocusedContainerColor = Color.Transparent,
                            focusedContainerColor = Color.Transparent,
                        ))
                    Spacer(Modifier.height(8.dp))
                    // v126④：订阅备注名——随备份 LWW 跨端同步（只同步名字，不同步订阅内容）。
                    OutlinedTextField(value = subName, onValueChange = { subName = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("订阅备注名（跨设备同步）", fontSize = 12.sp) },
                        placeholder = { Text("给这条订阅起个名字", fontSize = 13.sp) }, shape = RoundedCornerShape(18.dp),
                        colors = androidx.compose.material3.TextFieldDefaults.colors(
                            unfocusedContainerColor = Color.Transparent,
                            focusedContainerColor = Color.Transparent,
                        ))
                    TextButton(onClick = {
                        if (url.isNotBlank()) {
                            vm.repo.setSubscriptionName(url, subName)
                            importMessage = "订阅备注名已保存，导出备份即可同步到其它设备"
                        } else importMessage = "请先填写订阅地址"
                    }) { Text("保存备注名") }
                    if (importMessage.isNotBlank()) {
                        Text(importMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(6.dp))
                    }
                    Row {
                        FilledTonalButton(onClick = { doImport() }, enabled = !importing && url.isNotBlank()) {
                            if (importing) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp)); Text("导入中…")
                            } else Text("导入订阅")
                        }
                        Spacer(Modifier.width(10.dp))
                        TextButton(onClick = { actions.go("siteList") }) { Text("站点管理") }
                        Spacer(Modifier.width(10.dp))
                        TextButton(onClick = { actions.go("profiles") }) { Text("订阅仓") }
                    }
                }
            }
            item { Spacer(Modifier.height(14.dp)) }
            item {
                SettingsCard {
                    SectionHead(Icons.Default.Dns, "站点", "${vm.repo.sites.value.size} 个")
                    SettingItem(Icons.Default.Dns, "管理站点", "查看与切换所有可用站点") { actions.go("siteList") }
                    SettingItem(Icons.Default.Refresh, "Spider 状态 / 点按加载 JAR",
                        "状态：${spider.status}${if (spider.errorMessage.isNullOrBlank()) "" else " · ${spider.errorMessage}"}") {
                        jarInput = prefs.spiderArtifact.takeIf { it.isNotBlank() }
                            ?: vm.repo.sites.value.firstOrNull()?.spiderToken.orEmpty()
                        showJarDialog = true
                    }
                }
            }
            item { Spacer(Modifier.height(14.dp)) }
            item {
                SettingsCard {
                    SectionHead(Icons.Default.LiveTv, "直播源")
                    SettingItem(Icons.Default.LiveTv, "直播线路", "管理与切换直播订阅") { actions.go("live") }
                    SettingItem(Icons.Default.Tune, "直播自定义 UA", "全局默认 UA + 按地址片段/正则匹配") { actions.go("liveUa") }
                    SettingItem(Icons.Default.LiveTv, "EPG 节目单 / 回看", "填 XMLTV 地址，播放器日历图标看节目与回看") { actions.go("epg") }
                    SettingItem(Icons.Default.LiveTv, "TVBus P2P 直播", "下载 Go 引擎播放 tvbus:// 频道（需真机验证）") { actions.go("tvbus") }
                }
            }
            item { Spacer(Modifier.height(14.dp)) }
            item {
                SettingsCard {
                    SectionHead(Icons.Default.Refresh, "导入诊断")
                    Text("查看订阅导入过程中的错误与诊断信息", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { actions.go("logs") }) { Text("查看运行日志") }
                }
            }
        }

        if (page == 1) {
            item {
                SettingsCard {
                    SectionHead(Icons.Default.Palette, "外观")
                    SettingItem(Icons.Default.Palette, "主题色与深浅色", "自定义种子色、明暗主题") { actions.go("appearance") }
                }
            }
            item { Spacer(Modifier.height(14.dp)) }
            item {
                SettingsCard {
                    SectionHead(Icons.Default.PlayArrow, "播放行为")
                    SettingItem(Icons.Default.Tune, "播放器设置", "倍速、画面比例、字幕、自定义字幕 API、历史保留") { actions.go("playerSettings") }
                    SettingItem(Icons.Default.PlaylistAddCheck, "片头片尾", "按片记忆跳过秒数，导入/导出分享") { actions.go("skipSegments") }
                    SwitchItem("沉浸观影模式", "切换到 TV 大屏布局", vm.immersiveMode) { vm.updateImmersiveMode(it) }
                    SwitchItem("弹幕", "播放页显示弹幕层（详细样式在播放器 → 弹幕）", vm.danmakuSettings.enabled) {
                        vm.updateDanmakuSettings(vm.danmakuSettings.copy(enabled = it))
                    }
                }
            }
            item { Spacer(Modifier.height(14.dp)) }
            item {
                SettingsCard {
                    SectionHead(Icons.Default.Download, "下载与网盘")
                    SettingItem(Icons.Default.Download, "下载管理", "查看本地下载与缓存任务") { actions.go("downloads") }
                    SettingItem(Icons.Default.Cloud, "网盘扫码登录", "支持主流网盘的扫码 / Cookie 登录") { actions.go("driveLogin") }
                }
            }
            item { Spacer(Modifier.height(14.dp)) }
            item {
                SettingsCard {
                    SectionHead(Icons.Default.Shield, "字幕与弹幕")
                    Text("字幕字号、弹幕样式与接口设置", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
                }
            }
        }

        if (page == 2) {
            item {
                SettingsCard {
                    SectionHead(Icons.Default.Sync, "数据")
                    SettingItem(Icons.Default.Sync, "数据同步与备份", "本机备份导出/导入、WebDAV 多端同步") { actions.go("sync") }
                    SettingItem(Icons.Default.Dns, "站点管理", "编辑接口 / 删除(墓碑) / 体检一键删失败源") { actions.go("siteManage") }
                    SettingItem(Icons.Default.Cloud, "DAV 浏览", "连接 WebDAV 服务，浏览并直接播放视频") { actions.go("dav") }
                    SettingItem(Icons.Default.Download, "导出设置备份", "订阅、收藏、历史与播放设置") { actions.go("sync") }
                }
            }
            item { Spacer(Modifier.height(14.dp)) }
            item {
                SettingsCard {
                    SectionHead(Icons.Default.Info, "关于")
                    SettingItem(Icons.Default.Info, "关于与免责声明", "版本信息与免责条款") { actions.go("about") }
                    SettingItem(Icons.Default.Refresh, "检查更新",
                        if (checkingUpdate) "正在检查 GitHub Releases…" else "查看是否有新版本（当前 1.0-compose）") {
                        if (checkingUpdate) return@SettingItem
                        checkingUpdate = true
                        updateError = ""
                        scope.launch {
                            val r = com.misatv.compose.data.UpdateChecker.latest()
                            checkingUpdate = false
                            r.onSuccess { updateRelease = it }
                              .onFailure { updateError = it.message ?: "检查失败" }
                        }
                    }
                    SettingItem(Icons.Default.Settings, "运行日志", "查看应用运行日志") { actions.go("logs") }
                    SettingItem(Icons.Default.Share, "发送最新日志", "拉起系统分享，把当天日志发给任意应用") {
                        val ok = com.misatv.compose.MainActivity.shareLogFile(context)
                        android.widget.Toast.makeText(
                            context,
                            if (ok) "已拉起分享面板" else "没有可分享的日志",
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
        }
    }

    // 检查更新结果弹窗（对齐上游 update_dialog.dart，复刻版仅提示不自动替换）。
    if (updateError.isNotBlank()) {
        AlertDialog(
            onDismissRequest = { updateError = "" },
            title = { Text("检查更新失败") },
            text = { Text(updateError) },
            confirmButton = { TextButton(onClick = { updateError = "" }) { Text("知道了") } },
        )
    }
    updateRelease?.let { rel ->
        AlertDialog(
            onDismissRequest = { updateRelease = null },
            title = { Text("发现新版本 ${rel.version}") },
            text = {
                Column {
                    Text("当前版本 1.0-compose · 最新 ${rel.version}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f))
                    Spacer(Modifier.height(8.dp))
                    Text("更新说明：", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(rel.notes, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f))
                    Spacer(Modifier.height(10.dp))
                    Text("注：本复刻版不会自动下载替换 APK，请自行到发布页下载安装。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                }
            },
            confirmButton = {
                Button(onClick = {
                    val target = rel.apkUrl.ifBlank { rel.pageUrl }
                    try {
                        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse(target)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (e: Throwable) {
                        android.widget.Toast.makeText(context, "打不开浏览器：${e.message}", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    updateRelease = null
                }) { Text(if (rel.apkUrl.isNotBlank()) "下载 APK" else "前往发布页") }
            },
            dismissButton = { TextButton(onClick = { updateRelease = null }) { Text("稍后") } },
        )
    }

    if (showJarDialog) {
        AlertDialog(
            onDismissRequest = { showJarDialog = false },
            title = { Text("加载加固壳 JAR") },
            text = {
                Column {
                    Text("加固壳站点需要 JAR才能解析。可从你的订阅配置里复制 spider/jar 地址粘贴到下方（支持 url;名称;md5 格式）。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = jarInput,
                        onValueChange = { jarInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("https://example.com/spider.jar") },
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("当前状态：${spider.status}${if (spider.errorMessage.isNullOrBlank()) "" else "\n${spider.errorMessage}"}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f))
                }
            },
            confirmButton = {
                Button(onClick = {
                    val token = jarInput.trim()
                    if (token.isNotBlank()) {
                        prefs.spiderArtifact = token
                        vm.loadSpider(token)
                    }
                    showJarDialog = false
                }) { Text("加载并刷新") }
            },
            dismissButton = {
                TextButton(onClick = { showJarDialog = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    GlassPanel(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(start = 18.dp, top = 4.dp, end = 18.dp, bottom = 4.dp), radius = 24) {
        // 局部把 surface 设为透明，避免 Material3 组件默认填充出不透明白色长方形（透出底层玻璃渐变）。
        MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(surface = Color.Transparent)) {
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), content = content)
        }
    }
}

@Composable
private fun ColumnScope.SectionHead(icon: ImageVector, title: String, trailing: String? = null) {
    Row(Modifier.padding(top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f))
        if (!trailing.isNullOrBlank()) Text(trailing, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
    }
}

@Composable
private fun SettingItem(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
        }
    }
}

@Composable
private fun SwitchItem(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    var value by remember { mutableStateOf(checked) }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
        }
        Switch(checked = value, onCheckedChange = { value = it; onChange(it) })
    }
}
