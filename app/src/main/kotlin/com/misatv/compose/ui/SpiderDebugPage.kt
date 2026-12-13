package com.misatv.compose.ui

import com.misatv.compose.data.family
import com.misatv.compose.data.kindLabel
import com.misatv.compose.data.unsupportedReason
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.misatv.compose.data.Repository
import kotlinx.coroutines.launch

/**
 * v125：蜘蛛调试面板（对齐上游 spider_debug_service.dart 的实用面）。
 * 选站点 + 方法（home/search/detail/play）+ 参数，跑一次原始 spider 调用，
 * 展示原始返回、耗时与错误——替代"只能翻运行日志猜源站行为"。
 * 上游的 loopback HTTP 会话 TTL/generation 并发控制是桌面中继专用，Android 端简化为应用内单会话。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SpiderDebugPage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    val scope = rememberCoroutineScope()
    val sites = vm.repo.sites.value

    var siteExpanded by remember { mutableStateOf(false) }
    var siteIndex by remember { mutableIntStateOf(0) }
    var method by remember { mutableStateOf("home") }
    var paramKey by remember { mutableStateOf("") }
    var paramValue by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Repository.DebugCallResult?>(null) }

    val selectedSite = sites.getOrNull(siteIndex)

    fun run() {
        if (selectedSite == null || running) return
        running = true
        result = null
        val params = buildMap {
            when (method) {
                "home" -> { put("class", paramKey.ifBlank { "推荐" }); put("page", paramValue.ifBlank { "1" }) }
                "search" -> { put("keyword", paramKey); put("page", paramValue.ifBlank { "1" }) }
                "detail", "play" -> put("id", paramKey)
            }
        }
        scope.launch {
            result = vm.repo.debugCall(selectedSite, method, params)
            running = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("蜘蛛调试") },
                navigationIcon = { IconButton(onClick = { actions.back() }) { Icon(Icons.Default.ArrowBack, "返回") } },
            )
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("对某个源跑一次原始调用，查看返回原文/耗时/错误。排查看源站行为变化，需导入订阅后使用。", style = MaterialTheme.typography.bodySmall)

            if (sites.isEmpty()) {
                Text("还没有站点，请先导入订阅。", color = MaterialTheme.colorScheme.error)
            } else {
                Box {
                    Button(onClick = { siteExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("站点：${selectedSite?.displayName ?: "未选择"}")
                    }
                    DropdownMenu(expanded = siteExpanded, onDismissRequest = { siteExpanded = false }) {
                        sites.forEachIndexed { i, s ->
                            DropdownMenuItem(
                                text = { Text("${s.displayName}（${s.family.label}）") },
                                onClick = { siteIndex = i; siteExpanded = false; result = null },
                            )
                        }
                    }
                }
                // v136：源家族 / 类型标签（对齐上游 SourceBean.kindLabel + unsupportedReason）
                selectedSite?.let { s ->
                    val reason = s.unsupportedReason
                    Text(
                        text = "源类型：${s.kindLabel} · 家族 ${s.family.label} · api=${s.api.take(60)}" +
                            if (reason.isNotBlank()) "\n⚠ $reason" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (reason.isNotBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("home", "search", "detail", "play").forEach { m ->
                    Button(onClick = { method = m; result = null }, enabled = method != m) { Text(m) }
                }
            }

            OutlinedTextField(
                value = paramKey,
                onValueChange = { paramKey = it },
                label = {
                    Text(when (method) {
                        "search" -> "关键词"
                        "detail", "play" -> "视频 ID"
                        else -> "分类（默认推荐）"
                    })
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            if (method == "home" || method == "search") {
                OutlinedTextField(
                    value = paramValue,
                    onValueChange = { paramValue = it },
                    label = { Text("页码（默认 1）") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            }

            Button(onClick = { run() }, enabled = !running && selectedSite != null, modifier = Modifier.fillMaxWidth()) {
                if (running) CircularProgressIndicator(Modifier.padding(end = 8.dp)) else Text("运行")
            }

            result?.let { r ->
                Text("方法：${r.method}   耗时：${r.elapsedMs} ms", style = MaterialTheme.typography.titleSmall)
                if (r.error.isNotBlank()) {
                    Text("错误：${r.error}", color = MaterialTheme.colorScheme.error)
                }
                Text("原始返回（前 8000 字）：", style = MaterialTheme.typography.labelMedium)
                Text(
                    r.raw.take(8000).ifBlank { "（空）" },
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                )
            }
        }
    }
}
