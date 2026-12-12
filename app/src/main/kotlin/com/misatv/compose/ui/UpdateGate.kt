package com.misatv.compose.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.misatv.compose.RuntimeLog
import com.misatv.compose.data.UpdateChecker
import com.misatv.compose.data.UpdateDownloader
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.max

private const val PREF_UPDATE_GATE = "misatv_update_gate"
private const val KEY_LAST_TAG = "last_notified_tag"

/**
 * 启动自动检查更新 + 应用内下载安装（对齐上游 update_gate.dart / update_download_io.dart）。
 *
 * 启动后延迟 3 秒查一次更新，有新版本弹窗；「每个 tag 只提示一次」记在 SharedPreferences。
 * 点「下载 APK」走应用内断点续传下载（进度条 + 取消 + SHA256 校验），完成后请求安装权限
 * 并拉起系统安装器；失败或没有 apkUrl 回退到浏览器打开发布页。
 */
@Composable
fun UpdateGate() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var release by remember { mutableStateOf<UpdateChecker.Release?>(null) }
    val checked = remember { mutableStateOf(false) }

    // 下载状态
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) } // 0..1，-1 表示未知进度
    var progressText by remember { mutableStateOf("") }
    val cancelFlag = remember { UpdateDownloader.CancelFlag() }
    var pendingInstall by remember { mutableStateOf<File?>(null) }

    // 从「安装未知应用」设置页返回后，若有待安装文件则继续安装
    val installPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        pendingInstall?.let { f ->
            if (f.exists() && UpdateDownloader.canInstallUnknownApps(context)) {
                runCatching { UpdateDownloader.install(context, f) }
                    .onFailure { e -> Toast.makeText(context, "拉起安装失败：${e.message}", Toast.LENGTH_SHORT).show() }
                pendingInstall = null
            }
        }
    }

    fun markNotified(tag: String) {
        context.getSharedPreferences(PREF_UPDATE_GATE, Context.MODE_PRIVATE)
            .edit().putString(KEY_LAST_TAG, tag).apply()
    }

    fun doInstall(file: File) {
        if (!UpdateDownloader.canInstallUnknownApps(context)) {
            RuntimeLog.log("UpdateGate", "请求安装未知应用权限")
            pendingInstall = file
            // 用带返回回调的 launcher 跳设置页，返回后自动继续安装
            try {
                installPermissionLauncher.launch(
                    Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}"))
                )
            } catch (e: Throwable) {
                RuntimeLog.log("UpdateGate", "打不开安装权限设置：${e.message}")
                pendingInstall = null
                Toast.makeText(context, "请在设置中允许本应用安装未知应用后重试", Toast.LENGTH_LONG).show()
            }
            return
        }
        runCatching { UpdateDownloader.install(context, file) }
            .onFailure { e -> Toast.makeText(context, "拉起安装失败：${e.message}", Toast.LENGTH_SHORT).show() }
    }

    fun openBrowser(rel: UpdateChecker.Release) {
        val target = rel.apkUrl.ifBlank { rel.pageUrl }
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Throwable) {
            Toast.makeText(context, "打不开浏览器：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        if (checked.value) return@LaunchedEffect
        checked.value = true
        // 让首屏加载与字幕/封面请求先跑，别抢带宽，也别盖住启动动画（对齐上游 3 秒延迟）。
        delay(3000)
        val sp = context.getSharedPreferences(PREF_UPDATE_GATE, Context.MODE_PRIVATE)
        val lastTag = sp.getString(KEY_LAST_TAG, "").orEmpty()
        UpdateChecker.latest().onSuccess { rel ->
            if (rel.version.isNotBlank() && rel.version != lastTag) {
                RuntimeLog.log("UpdateGate", "发现新版本 ${rel.version}，上次已提示 $lastTag")
                release = rel
            }
        }.onFailure {
            // 启动期的更新检查失败属于常态（无网/限流），静默，不打扰用户。
            RuntimeLog.log("UpdateGate", "检查更新失败（静默）：${it.message}")
        }
    }

    release?.let { rel ->
        AlertDialog(
            onDismissRequest = { if (!downloading) release = null },
            title = { Text("发现新版本 ${rel.version}") },
            text = {
                Column {
                    Text(
                        "当前版本 1.0-compose · 最新 ${rel.version}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("更新说明：", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        rel.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                    )
                    if (downloading) {
                        Spacer(Modifier.height(12.dp))
                        Text(progressText, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { if (progress >= 0f) progress.coerceIn(0f, 1f) else 0f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                if (downloading) {
                    TextButton(onClick = { cancelFlag.cancelled = true }) { Text("取消下载") }
                } else {
                    Button(onClick = {
                        markNotified(rel.version)
                        if (rel.apkUrl.isBlank()) {
                            openBrowser(rel); release = null; return@Button
                        }
                        downloading = true
                        progress = 0f
                        progressText = "准备下载…"
                        cancelFlag.cancelled = false
                        scope.launch {
                            val result = UpdateDownloader.download(
                                context = context,
                                url = rel.apkUrl,
                                digest = rel.digest,
                                expectedSize = rel.apkSize,
                                cancel = cancelFlag,
                                onProgress = { received, total ->
                                    progress = if (total > 0) received.toFloat() / total.toFloat() else -1f
                                    progressText = if (total > 0) {
                                        "已下载 ${received / 1024 / 1024} / ${max(total, 1) / 1024 / 1024} MB"
                                    } else "已下载 ${received / 1024 / 1024} MB"
                                },
                            )
                            downloading = false
                            result.onSuccess { file ->
                                Toast.makeText(context, "下载完成，准备安装", Toast.LENGTH_SHORT).show()
                                release = null
                                doInstall(file)
                            }.onFailure { e ->
                                val msg = e.message.orEmpty()
                                if (msg.contains("取消", ignoreCase = true)) {
                                    Toast.makeText(context, "已取消下载", Toast.LENGTH_SHORT).show()
                                } else {
                                    RuntimeLog.log("UpdateGate", "下载失败，回退浏览器：${e.message}")
                                    Toast.makeText(context, "应用内下载失败（${e.message}），已打开浏览器", Toast.LENGTH_LONG).show()
                                    openBrowser(rel)
                                }
                                release = null
                            }
                        }
                    }) { Text(if (rel.apkUrl.isNotBlank()) "下载并安装" else "前往发布页") }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    markNotified(rel.version)
                    if (downloading) cancelFlag.cancelled = true
                    release = null
                }) { Text(if (downloading) "后台继续" else "忽略此版本") }
            },
        )
    }
}
