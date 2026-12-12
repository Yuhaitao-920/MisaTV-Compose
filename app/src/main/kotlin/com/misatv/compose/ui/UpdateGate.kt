package com.misatv.compose.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.misatv.compose.RuntimeLog
import com.misatv.compose.data.UpdateChecker
import kotlinx.coroutines.delay

private const val PREF_UPDATE_GATE = "misatv_update_gate"
private const val KEY_LAST_TAG = "last_notified_tag"

/**
 * 启动自动检查更新（对齐上游 update_gate.dart）。
 *
 * 上游行为：启动后延迟 3 秒查一次更新，有新版本弹窗；点「稍后提醒」下次启动再弹。
 * 复刻版版本号（1.0-compose）与 GitHub tag（v1xx）体系独立，无法做数字大小比较，
 * 因此采用「每个 tag 只提示一次」：记在 SharedPreferences，只有 tag 变化才弹，
 * 点「下载」/「忽略此版本」后记住 tag，不再重复打扰。不自动下载替换 APK。
 */
@Composable
fun UpdateGate() {
    val context = LocalContext.current
    var release by remember { mutableStateOf<UpdateChecker.Release?>(null) }
    val checked = remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (checked.value) return@LaunchedEffect
        checked.value = true
        // 让首屏加载与字幕/封面请求先跑，别抢带宽，也别盖住启动动画（对齐上游 3 秒延迟）。
        delay(3000)
        val sp = context.getSharedPreferences(PREF_UPDATE_GATE, android.content.Context.MODE_PRIVATE)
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
            onDismissRequest = { release = null },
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
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "注：本复刻版不会自动下载替换 APK，请自行到发布页下载安装。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    context.getSharedPreferences(PREF_UPDATE_GATE, android.content.Context.MODE_PRIVATE)
                        .edit().putString(KEY_LAST_TAG, rel.version).apply()
                    val target = rel.apkUrl.ifBlank { rel.pageUrl }
                    try {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(target))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    } catch (e: Throwable) {
                        Toast.makeText(context, "打不开浏览器：${e.message}", Toast.LENGTH_SHORT).show()
                    }
                    release = null
                }) { Text(if (rel.apkUrl.isNotBlank()) "下载 APK" else "前往发布页") }
            },
            dismissButton = {
                TextButton(onClick = {
                    context.getSharedPreferences(PREF_UPDATE_GATE, android.content.Context.MODE_PRIVATE)
                        .edit().putString(KEY_LAST_TAG, rel.version).apply()
                    release = null
                }) { Text("忽略此版本") }
            },
        )
    }
}
