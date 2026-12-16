package com.misatv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.rememberDialogState
import kotlinx.coroutines.launch

/**
 * 网络字幕检索对话框（对齐上游播放器「字幕 → 在线搜索」体验）：
 * assrt（token 可选）+ SubtitleCat（免 token）聚合检索，点候选下载并交给 mpv sub-add。
 */
@Composable
fun SubtitleSearchDialog(
    defaultTitle: String,
    onDismiss: () -> Unit,
    onPicked: (String) -> Unit,
) {
    var keyword by remember { mutableStateOf(defaultTitle) }
    var candidates by remember { mutableStateOf<List<NetworkSubtitles.Candidate>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val token = remember { DesktopStore.loadSettings().assrtToken }
    val state = rememberDialogState(width = 700.dp, height = 520.dp)

    fun doSearch() {
        if (keyword.isBlank()) return
        loading = true; message = "正在检索字幕源…"; candidates = emptyList()
        scope.launch {
            try {
                val list = NetworkSubtitles.search(keyword, token)
                candidates = list
                message = if (list.isEmpty()) "未找到字幕（可检查片名或配置 assrt token）" else "找到 ${list.size} 条字幕"
            } catch (e: Exception) {
                message = "检索失败：${e.message?.take(60)}"
            } finally {
                loading = false
            }
        }
    }

    Dialog(onCloseRequest = onDismiss, state = state, title = "网络字幕搜索") {
        Column(modifier = Modifier.background(AppColors.BgStart).fillMaxSize().padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextField(
                    value = keyword, onValueChange = { keyword = it },
                    label = { Text("片名 / 关键词") }, singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = { doSearch() }, enabled = !loading) { Text("搜索") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = onDismiss) { Text("关闭") }
            }
            if (token.isBlank()) {
                Spacer(Modifier.height(6.dp))
                Text("提示：在「设置 → 播放设置」填写 assrt token 可搜伪射手源；SubtitleCat 免 token。",
                    color = AppColors.TextMuted, fontSize = 11.sp)
            }
            Spacer(Modifier.height(10.dp))
            if (loading) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.height(20.dp).width(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(message, color = AppColors.TextMuted, fontSize = 12.sp)
                }
            } else {
                Text(message, color = AppColors.TextMuted, fontSize = 12.sp)
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
                items(candidates) { c ->
                    Column(
                        modifier = Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(AppColors.Card)
                            .clickable {
                                loading = true; message = "正在下载字幕…"
                                scope.launch {
                                    try {
                                        val paths = NetworkSubtitles.download(c, token)
                                        if (paths.isNotEmpty()) {
                                            DesktopLog.log("Subtitle", "候选 ${c.title} → ${paths.size} 条字幕")
                                            onPicked(paths.first())
                                        } else {
                                            loading = false; message = "下载完成但未找到可识别字幕"
                                        }
                                    } catch (e: Exception) {
                                        loading = false; message = "下载失败：${e.message?.take(60)}"
                                    }
                                }
                            }
                            .padding(12.dp),
                    ) {
                        Text(c.title, color = AppColors.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(2.dp))
                        Text("${c.providerName} · ${c.language.ifBlank { c.format }} · ${c.episodeHint}",
                            color = AppColors.TextMuted, fontSize = 11.sp)
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
        }
    }
}
