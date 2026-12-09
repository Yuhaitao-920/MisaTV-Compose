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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAddCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * 设置页：1:1 对应上游 settings_page.dart 的三分页结构。
 * 标题(26sp) + 副标题 + 分页 Tab + 各 Section 玻璃卡片。
 */
@Composable
fun SettingsPage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    val prefs = vm.repo.prefs
    val spider by vm.repo.spiderState.collectAsState()
    var url by remember { mutableStateOf(prefs.subscriptionUrl) }
    var page by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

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
                    Text("所有数据都只保存在这台设备上", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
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
        }
        // 分页 Tab（顶部下划线指示器，安卓风格）
        item {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                pages.forEach { (icon, label, idx) ->
                    val selected = page == idx
                    Column(
                        Modifier.clickable { page = idx }.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(icon, null, size = 18.dp, tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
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
        when (page) {
            0 -> contentPage(vm, url, { url = it }, spider.status, scope, actions, this)
            1 -> playPage(vm, prefs, actions, this)
            2 -> accountPage(vm, actions, this)
        }
    }
}

@Composable
private fun contentPage(
    vm: AppViewModel, url: String, onUrl: (String) -> Unit, spiderStatus: String,
    scope: kotlinx.coroutines.CoroutineScope, actions: com.misatv.compose.ui.AppActions,
    list: androidx.compose.foundation.lazy.LazyListScope,
) {
    list.item {
        SettingsCard {
            SectionHead(Icons.Default.PlaylistAddCheck, "订阅配置", "${vm.repo.sites.value.size} 个")
            Text("导入 TVBox JSON 订阅开始使用", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(value = url, onValueChange = onUrl, modifier = Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("https://example.com/subscription.json", fontSize = 13.sp) }, shape = RoundedCornerShape(18.dp))
            Spacer(Modifier.height(12.dp))
            Row {
                FilledTonalButton(onClick = {
                    scope.launch {
                        vm.repo.importSubscription(url)
                        vm.site = vm.repo.sites.value.firstOrNull()
                        vm.loadHome()
                    }
                }) { Text("导入订阅") }
                Spacer(Modifier.width(10.dp))
                TextButton(onClick = { actions.go("siteList") }) { Text("站点管理") }
            }
        }
    }
    list.item { Spacer(Modifier.height(14.dp)) }
    list.item {
        SettingsCard {
            SectionHead(Icons.Default.Dns, "站点", "${vm.repo.sites.value.size} 个")
            SettingItem(Icons.Default.Dns, "管理站点", "查看与切换所有可用站点") { actions.go("siteList") }
            SettingItem(Icons.Default.Refresh, "Spider 状态", spiderStatus) {
                scope.launch { vm.repo.sites.value.firstOrNull()?.spiderToken?.takeIf { it.isNotBlank() }?.let { vm.repo.prepareSpider(it) } }
            }
        }
    }
    list.item { Spacer(Modifier.height(14.dp)) }
    list.item {
        SettingsCard {
            SectionHead(Icons.Default.LiveTv, "直播源")
            SettingItem(Icons.Default.LiveTv, "直播线路", "管理与切换直播订阅") { actions.go("live") }
        }
    }
    list.item { Spacer(Modifier.height(14.dp)) }
    list.item {
        SettingsCard {
            SectionHead(Icons.Default.Refresh, "导入诊断")
            Text("查看订阅导入过程中的错误与诊断信息", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { actions.go("logs") }) { Text("查看运行日志") }
        }
    }
}

@Composable
private fun playPage(
    vm: AppViewModel, prefs: com.misatv.compose.data.Prefs, actions: com.misatv.compose.ui.AppActions,
    list: androidx.compose.foundation.lazy.LazyListScope,
) {
    list.item {
        SettingsCard {
            SectionHead(Icons.Default.Palette, "外观")
            SettingItem(Icons.Default.Palette, "主题色与深浅色", "自定义种子色、明暗主题") { actions.go("appearance") }
        }
    }
    list.item { Spacer(Modifier.height(14.dp)) }
    list.item {
        SettingsCard {
            SectionHead(Icons.Default.PlayArrow, "播放行为")
            SettingItem(Icons.Default.Tune, "播放器设置", "倍速、画面比例、字幕、手势") { actions.go("playerSettings") }
            var immersive by remember { mutableStateOf(prefs.immersiveMode) }
            SwitchItem("沉浸观影模式", "切换到 TV 大屏布局", immersive) { immersive = it; prefs.immersiveMode = it }
            var danmaku by remember { mutableStateOf(prefs.danmakuEnabled) }
            SwitchItem("弹幕", "播放页显示弹幕层", danmaku) { danmaku = it; prefs.danmakuEnabled = it }
        }
    }
    list.item { Spacer(Modifier.height(14.dp)) }
    list.item {
        SettingsCard {
            SectionHead(Icons.Default.Download, "下载与网盘")
            SettingItem(Icons.Default.Download, "下载管理", "查看本地下载与缓存任务") { actions.go("downloads") }
            SettingItem(Icons.Default.Cloud, "网盘扫码登录", "支持主流网盘的扫码 / Cookie 登录") { actions.go("driveLogin") }
        }
    }
    list.item { Spacer(Modifier.height(14.dp)) }
    list.item {
        SettingsCard {
            SectionHead(Icons.Default.Shield, "字幕与弹幕")
            Text("字幕字号、弹幕样式与接口设置", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
        }
    }
}

@Composable
private fun accountPage(
    vm: AppViewModel, actions: com.misatv.compose.ui.AppActions,
    list: androidx.compose.foundation.lazy.LazyListScope,
) {
    list.item {
        SettingsCard {
            SectionHead(Icons.Default.Sync, "数据")
            SettingItem(Icons.Default.Sync, "数据同步", "在多台设备间同步订阅、收藏与历史") { actions.go("sync") }
            SettingItem(Icons.Default.Download, "导出设置备份", "订阅、收藏、历史与播放设置") { actions.go("subscription") }
        }
    }
    list.item { Spacer(Modifier.height(14.dp)) }
    list.item {
        SettingsCard {
            SectionHead(Icons.Default.Info, "关于")
            SettingItem(Icons.Default.Info, "关于与免责声明", "版本信息与免责条款") { actions.go("about") }
            SettingItem(Icons.Default.Settings, "运行日志", "查看应用运行日志") { actions.go("logs") }
        }
    }
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    GlassPanel(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(start = 18.dp, top = 4.dp, end = 18.dp, bottom = 4.dp), radius = 24) {
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), content = content)
    }
}

@Composable
private fun ColumnScope.SectionHead(icon: ImageVector, title: String, trailing: String? = null) {
    Row(Modifier.padding(top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f))
        if (!trailing.isNullOrBlank()) Text(trailing, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
    }
}

@Composable
private fun SettingItem(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
        }
    }
}

@Composable
private fun SwitchItem(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    var value by remember { mutableStateOf(checked) }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
        }
        Switch(checked = value, onCheckedChange = { value = it; onChange(it) })
    }
}

