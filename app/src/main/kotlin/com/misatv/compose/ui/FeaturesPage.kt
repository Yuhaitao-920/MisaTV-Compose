package com.misatv.compose.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Divider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 功能页：1:1 对应上游 features_page.dart。
 * 标题(26sp) + 副标题 + 一系列玻璃卡片（图标 + 标题 + 状态 + 内容）。
 */
@Composable
fun FeaturesPage() {
    val actions = LocalAppActions.current
    val vm = actions.vm
    val prefs = vm.repo.prefs
    // 对齐上游：这些开关持久化到 prefs，重启后保持（此前均为只存内存的空壳开关）。
    var incognito by remember { mutableStateOf(prefs.incognito) }
    var flowReceive by remember { mutableStateOf(prefs.flowReceive) }
    var jsWorker by remember { mutableStateOf(prefs.jsParallel) }
    var keepHosts by remember { mutableStateOf(prefs.keepHosts) }
    var bossKey by remember { mutableStateOf(prefs.bossKey) }
    var showBossKeyDialog by remember { mutableStateOf(false) }
    var driveGuest by remember { mutableStateOf(prefs.driveGuestLinks) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 8.dp, bottom = 120.dp),
    ) {
        item {
            Text("功能", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(3.dp))
            Text("这里的功能一次设置、长期生效，状态一眼可见", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f))
            Spacer(Modifier.height(18.dp))
        }
        item {
            FeatureCard(title = "一起看", icon = Icons.Default.Groups, trailing = if (com.misatv.compose.party.PartyState.active) "已组队" else "未组队") {
                FeatureClickRow("一起看房间", "加入 Syncplay 房间，与朋友跨网同步播放进度；支持加密邀请码一键加入") { actions.go("party") }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
        item {
            FeatureCard(title = "接收设备流转", icon = Icons.Default.CastConnected, trailing = if (flowReceive) "已开启" else "已关闭") {
                FeatureToggleRow("接收流转", "接收其他设备推送过来的播放任务并直接播放", flowReceive) {
                    flowReceive = it
                    vm.setFlowReceive(it)
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
        item {
            FeatureCard(title = "内容过滤", icon = Icons.Default.Shield, trailing = "已开启") {
                Text("按关键词、年份、地区屏蔽不感兴趣的内容", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f))
                Spacer(Modifier.height(8.dp))
                Text("管理过滤规则 →", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { actions.go("contentFilter") })
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
        item {
            FeatureCard(title = "无痕模式", icon = Icons.Default.VisibilityOff, trailing = if (incognito) "已开启" else "已关闭") {
                FeatureSwitchRow("无痕模式", "所有播放都不写入观看历史、不保存断点进度，也不记录搜索历史", incognito) {
                    incognito = it; prefs.incognito = it
                }
                if (incognito) {
                    Spacer(Modifier.height(4.dp))
                    Text("已开启：本次观看不会留下历史与断点", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
        item {
            FeatureCard(title = "老板键", icon = Icons.Default.Block, trailing = bossKey) {
                FeatureClickRow("老板键", "$bossKey · 点此选择（Android 端：双击返回键快速隐藏应用）") { showBossKeyDialog = true }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
        item {
            FeatureCard(title = "性能", icon = Icons.Default.Speed, trailing = if (jsWorker || keepHosts) "已开启" else "默认") {
                FeatureSwitchRow("JS 蜘蛛并行", "允许多个蜘蛛任务并发，加快多源搜索速度", jsWorker) {
                    jsWorker = it; prefs.jsParallel = it
                }
                Spacer(Modifier.height(10.dp))
                FeatureSwitchRow("常驻 JVM 保温", "加固壳解包后保持宿主进程，减少重复加载", keepHosts) {
                    keepHosts = it; prefs.keepHosts = it
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
        item {
            FeatureCard(title = "网盘免登录直链", icon = Icons.Default.CloudOff, trailing = if (driveGuest) "已开启" else "已关闭") {
                Text("没绑定夸克 / UC 账号时，改用游客身份直接解析分享并播放；只读分享，不转存、不写入网盘", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
                Spacer(Modifier.height(6.dp))
                FeatureSwitchRow("免登录解析夸克 / UC 分享", "默认关闭；已绑账号时仍优先走账号与蜘蛛多线程取流，游客只做兜底", driveGuest) {
                    driveGuest = it
                    prefs.driveGuestLinks = it
                }
                Spacer(Modifier.height(6.dp))
                Text("游客直链按连接限速更狠（单连接可能仅 100KB/s 级），大文件易缓冲；接口无保障、随时可能失效", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
        item {
            FeatureCard(title = "网盘与同步", icon = Icons.Default.Cloud, trailing = "") {
                FeatureClickRow("推送分享链接", "粘贴夸克 / UC 分享，游客解析直链直接播放，无需转存") { actions.go("sharePush") }
                Spacer(Modifier.height(10.dp))
                FeatureClickRow("网盘扫码登录", "支持主流网盘的扫码 / Cookie 登录") { actions.go("driveLogin") }
                Spacer(Modifier.height(10.dp))
                FeatureClickRow("数据同步", "在多台设备间同步订阅、收藏与历史") { actions.go("sync") }
                Spacer(Modifier.height(10.dp))
                FeatureClickRow("本地媒体库", "扫描并播放设备里的本地视频，连接 Emby / Jellyfin") { actions.go("mediaLibrary") }
                Spacer(Modifier.height(10.dp))
                FeatureClickRow("网页嗅探", "加载网页自动抓取 m3u8 / mp4 播放地址") { actions.go("sniffer") }
                Spacer(Modifier.height(10.dp))
                FeatureClickRow("视频下载", "查看与管理下载任务") { actions.go("videoDownloads") }
                Spacer(Modifier.height(10.dp))
                FeatureClickRow("蜘蛛调试", "对源跑一次 home/search/detail/play，查看原始返回、耗时与错误") { actions.go("spiderDebug") }
            }
        }
    }

    if (showBossKeyDialog) {
        AlertDialog(
            onDismissRequest = { showBossKeyDialog = false },
            title = { Text("设置老板键") },
            text = {
                Column {
                    Text("选择后生效。Android 端统一映射为「双击返回键」快速隐藏应用并暂停播放：", style = MaterialTheme.typography.bodySmall)
                    listOf("Alt + Q", "Ctrl + H", "双击返回键", "未设置").forEach { key ->
                        Row(Modifier.clickable { bossKey = key }, verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.RadioButton(selected = bossKey == key, onClick = { bossKey = key })
                            Text(key, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    prefs.bossKey = bossKey
                    showBossKeyDialog = false
                }) { Text("确定") }
            },
        )
    }
}

@Composable
private fun FeatureCard(title: String, icon: ImageVector, trailing: String, content: @Composable () -> Unit) {
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        padding = PaddingValues(start = 18.dp, top = 4.dp, end = 18.dp, bottom = 14.dp),
        radius = 24,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f))
                if (trailing.isNotBlank()) {
                    Text(trailing, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
            }
            Divider(Modifier.height(12.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            content()
        }
    }
}

@Composable
private fun FeatureToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun FeatureSwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun FeatureClickRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
        }
        Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f))
    }
}
