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
 * 弹幕搜索对话框（对齐上游播放器「弹幕 → 弹幕源/搜索」体验）：
 * 搜索番剧 → 展开剧集 → 拉取 B 站弹幕 → 生成 ASS → 交 mpv sub-add 加载。
 */
@Composable
fun DanmakuDialog(
    defaultTitle: String,
    onDismiss: () -> Unit,
    onLoaded: (String, Int) -> Unit,
) {
    var keyword by remember { mutableStateOf(defaultTitle) }
    var candidates by remember { mutableStateOf<List<Danmaku.Candidate>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val state = rememberDialogState(width = 700.dp, height = 520.dp)

    fun doSearch() {
        if (keyword.isBlank()) return
        loading = true; message = "正在搜索弹幕源…"; candidates = emptyList()
        scope.launch {
            try {
                val list = Danmaku.search(keyword)
                candidates = list
                message = if (list.isEmpty()) "未找到弹幕（可换个片名关键词）" else "找到 ${list.size} 集，点选加载弹幕"
            } catch (e: Exception) {
                message = "搜索失败：${e.message?.take(60)}"
            } finally {
                loading = false
            }
        }
    }

    Dialog(onCloseRequest = onDismiss, state = state, title = "弹幕搜索（在线弹幕）") {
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
                                loading = true; message = "正在拉取弹幕…"
                                scope.launch {
                                    try {
                                        val items = Danmaku.fetch(c)
                                        if (items.isNotEmpty()) {
                                            val path = Danmaku.writeAss(items)
                                            DesktopLog.log("Danmaku", "加载候选 ${c.title} ${c.episodeNumber} → ${items.size} 条")
                                            onLoaded(path, items.size)
                                        } else {
                                            loading = false; message = "该集暂无弹幕"
                                        }
                                    } catch (e: Exception) {
                                        loading = false; message = "拉取失败：${e.message?.take(60)}"
                                    }
                                }
                            }
                            .padding(12.dp),
                    ) {
                        Text(
                            "${c.title}${if (c.episodeNumber.isNotBlank()) " · 第${c.episodeNumber}集" else ""}",
                            color = AppColors.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text("${c.sourceName} · ${c.episodeTitle}",
                            color = AppColors.TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
        }
    }
}
