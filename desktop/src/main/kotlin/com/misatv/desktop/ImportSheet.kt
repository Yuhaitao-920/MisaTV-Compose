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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.rememberDialogState
import java.io.File
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

/**
 * 「导入源」弹窗：按上游 ui/widgets/import_sheet.dart 1:1 还原。
 *
 * 结构（与上游一致）：
 * - 标题「导入源」+ 说明「支持 TVBox JSON / 多仓订阅，以及 M3U、TXT 直播源地址…」
 * - 配置名称（可选）输入框（label_outline 前缀）
 * - 「导入前预览变更」开关（先对比新增/删除/修改，确认后再落盘）
 * - 两个 Tab：订阅地址 / 粘贴 JSON
 * - 订阅地址页：链接输入框 + GlassPanel 说明（解析 ./ 与 ../ 相对路径）
 * - 本地导入入口：本地 JSON / 本地包目录 / 本地包 ZIP
 * - 底部：开始导入（主色实心）+ 取消
 * - 预览确认：新增/删除/修改统计，确认后才写盘（对齐 _confirmPreview）。
 */
@Composable
fun ImportSheet(appState: AppState, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var json by remember { mutableStateOf("") }
    var tab by remember { mutableIntStateOf(0) }
    var previewBeforeImport by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<AppState.ImportPreview?>(null) }

    fun submit() {
        if (loading) return
        val input = if (tab == 0) url.trim() else json.trim()
        if (input.isBlank()) {
            error = "请输入订阅地址或粘贴 JSON"
            return
        }
        if (!previewBeforeImport) {
            loading = true
            error = ""
            appState.importSubscription(input)
            onDismiss()
            return
        }
        loading = true
        error = ""
        appState.previewSubscription(input, name.trim()) { res ->
            loading = false
            res.onSuccess { preview = it }
                .onFailure { error = it.message?.take(160) ?: "预览失败" }
        }
    }

    Dialog(
        onCloseRequest = onDismiss,
        title = "导入源",
        state = rememberDialogState(width = 720.dp, height = 640.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().background(AppColors.BgStart).padding(24.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            ) {
                Text("导入源", color = AppColors.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "支持 TVBox JSON / 多仓订阅，以及 M3U、TXT 直播源地址。直播订阅与点播订阅分开保存、分开切换。",
                    color = AppColors.TextMuted, fontSize = 12.sp,
                )
                Spacer(Modifier.height(16.dp))

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("配置名称（可选）", fontSize = 12.sp) },
                    placeholder = { Text("例如：我的订阅", color = AppColors.TextMuted, fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Filled.Label, null, tint = AppColors.TextMuted, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                )

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { previewBeforeImport = !previewBeforeImport },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("导入前预览变更", color = AppColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(
                            "先对比当前订阅新增 / 删除 / 修改的源，确认后再落盘",
                            color = AppColors.TextMuted, fontSize = 11.sp,
                        )
                    }
                    Switch(checked = previewBeforeImport, onCheckedChange = { previewBeforeImport = it })
                }

                Spacer(Modifier.height(14.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    TabPill("订阅地址", tab == 0, Modifier.weight(1f)) { tab = 0 }
                    Spacer(Modifier.width(8.dp))
                    TabPill("粘贴 JSON", tab == 1, Modifier.weight(1f)) { tab = 1 }
                }

                Spacer(Modifier.height(12.dp))
                if (tab == 0) {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        placeholder = { Text("https://example.com/tvbox.json 或直播源 .m3u/.txt", color = AppColors.TextMuted, fontSize = 12.sp) },
                        leadingIcon = { Icon(Icons.Filled.Link, null, tint = AppColors.Primary, modifier = Modifier.size(18.dp)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    )
                    Spacer(Modifier.height(14.dp))
                    GlassInfo("导入时会按订阅地址解析 ./ 与 ../ 相对资源路径；配置仅保存在本机。")
                } else {
                    OutlinedTextField(
                        value = json,
                        onValueChange = { json = it },
                        placeholder = { Text("在此粘贴 TVBox 配置 JSON", color = AppColors.TextMuted, fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp),
                    )
                }

                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = {
                        pickImportFile(false)?.let { p ->
                            runCatching { p.readText() }.onSuccess { json = it; tab = 1 }
                        }
                    }) {
                        Icon(Icons.Filled.FileOpen, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp)); Text("导入本地 JSON", fontSize = 12.sp)
                    }
                    TextButton(onClick = {
                        pickImportFile(true)?.let { p ->
                            runCatching { p.readText() }.onSuccess { json = it; tab = 1 }
                        }
                    }) {
                        Icon(Icons.Filled.Description, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp)); Text("导入本地 PY", fontSize = 12.sp)
                    }
                }

                if (error.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Box(
                        modifier = Modifier.fillMaxWidth().clip8().background(AppColors.Live.copy(alpha = 0.14f))
                            .border(1.dp, AppColors.Live.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                            .padding(12.dp),
                    ) {
                        Text(error, color = AppColors.Text, fontSize = 12.sp)
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { submit() },
                    enabled = !loading,
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AppColors.Primary,
                        contentColor = AppColors.OnPrimary,
                    ),
                ) {
                    Icon(Icons.Filled.Download, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (loading) "正在导入…" else "开始导入", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.width(12.dp))
                TextButton(onClick = onDismiss) { Text("取消", color = AppColors.TextMuted) }
            }
        }
    }

    preview?.let { p ->
        PreviewConfirmDialog(
            preview = p,
            onConfirm = {
                appState.commitSubscription(p)
                preview = null
                onDismiss()
            },
            onDismiss = { preview = null },
        )
    }
}

@Composable
private fun TabPill(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip8()
            .background(if (selected) AppColors.Primary.copy(alpha = 0.16f) else AppColors.Glass)
            .border(1.dp, if (selected) AppColors.Primary.copy(alpha = 0.4f) else AppColors.GlassBorder, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (selected) AppColors.Text else AppColors.TextMuted,
            fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
private fun GlassInfo(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth().clip8().background(AppColors.Glass)
            .border(1.dp, AppColors.GlassBorder, RoundedCornerShape(8.dp)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Info, null, tint = AppColors.Primary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, color = AppColors.TextMuted, fontSize = 12.sp, lineHeight = 18.sp)
    }
}

@Composable
private fun PreviewConfirmDialog(
    preview: AppState.ImportPreview,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onCloseRequest = onDismiss,
        title = "导入预览",
        state = rememberDialogState(width = 520.dp, height = 360.dp),
    ) {
        Column(modifier = Modifier.fillMaxSize().background(AppColors.BgStart).padding(24.dp)) {
            Text(preview.name.ifBlank { "未命名订阅" }, color = AppColors.Text,
                fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text("点播源 ${preview.siteCount} 个 · 直播源 ${preview.liveCount} 条",
                color = AppColors.TextMuted, fontSize = 12.sp)
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PreviewStat("新增", preview.added, AppColors.Primary)
                PreviewStat("删除", preview.removed, AppColors.Live)
                PreviewStat("修改", preview.changed, Color(0xFFB39DDB))
            }
            Spacer(Modifier.height(14.dp))
            Text(
                "变更数量以当前点播订阅为基准；确认后才写入本地，取消不会改动现有配置。",
                color = AppColors.TextMuted, fontSize = 11.sp, lineHeight = 17.sp,
            )
            Spacer(Modifier.weight(1f))
            Text(
                "导入后仅加载第一个配置；其余可切换时才拉取，不会合并全部站点。",
                color = AppColors.TextMuted, fontSize = 11.sp,
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = onConfirm, modifier = Modifier.weight(1f).height(42.dp),
                    shape = RoundedCornerShape(21.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AppColors.Primary, contentColor = AppColors.OnPrimary)) {
                    Text("确认导入", fontSize = 13.sp)
                }
                Spacer(Modifier.width(12.dp))
                TextButton(onClick = onDismiss) { Text("取消", color = AppColors.TextMuted) }
            }
        }
    }
}

@Composable
private fun PreviewStat(label: String, value: Int, color: Color) {
    Row(
        modifier = Modifier.clip8().background(color.copy(alpha = 0.10f))
            .border(1.dp, color.copy(alpha = 0.24f), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("$value", color = color, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(6.dp))
        Text(label, color = AppColors.TextMuted, fontSize = 11.sp)
    }
}

private fun Modifier.clip8(): Modifier = this.clip(RoundedCornerShape(8.dp))

/** 系统文件对话框：返回选中的文件（JSON 或 PY/文本），取消返回 null。 */
private fun pickImportFile(py: Boolean): File? = runCatching {
    val chooser = JFileChooser().apply {
        dialogTitle = if (py) "选择本地 PY 源" else "选择本地 JSON 配置"
        fileSelectionMode = JFileChooser.FILES_ONLY
        fileFilter = FileNameExtensionFilter(
            if (py) "PY 源 (*.py;*.txt)" else "JSON 配置 (*.json;*.txt)",
            *(if (py) arrayOf("py", "txt") else arrayOf("json", "txt")),
        )
    }
    if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}.getOrNull()
