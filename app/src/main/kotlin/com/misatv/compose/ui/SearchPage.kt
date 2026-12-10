package com.misatv.compose.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 搜索页：1:1 对应上游 search_page.dart。
 * 标题(26sp) + 全源搜索框(@指定站点提示) + 最近搜索 Chips + 结果网格(188px/showSource)。
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SearchPage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    var input by remember { mutableStateOf(vm.searchText) }
    val hasResult = vm.searchResults.isNotEmpty() || vm.searchLoading

    LaunchedEffect(vm.pendingSearch) {
        vm.pendingSearch?.let { query ->
            input = query
            vm.search(query)
            vm.pendingSearch = null
        }
    }

    val submit: (String) -> Unit = { q ->
        input = q
        if (q.isNotBlank()) vm.search(q)
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 8.dp, bottom = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (hasResult) {
                        IconButton(onClick = { vm.searchResults = emptyList(); input = "" }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回搜索首页")
                        }
                        Spacer(Modifier.width(2.dp))
                    }
                    Text("搜索", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                    Text("同时搜索 ${vm.repo.sites.value.size} 个站点", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
                }
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    placeholder = { Text("搜索电影、剧集、动漫…；@ 指定站点，year:/type:/area: 过滤，-词 排除", fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    // v81：绑定键盘搜索键 + 输入框内搜索按钮。此前输入框只更新文本、
                    // 既不响应软键盘「搜索/回车」也没有提交按钮，导致「搜索页搜不了」。
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submit(input) }),
                    trailingIcon = {
                        Row {
                            IconButton(onClick = { submit(input) }) {
                                Icon(Icons.Default.Search, "搜索", tint = MaterialTheme.colorScheme.primary)
                            }
                            if (input.isNotEmpty()) {
                                IconButton(onClick = { input = "" }) { Icon(Icons.Default.Close, "清空") }
                            }
                        }
                    },
                )
                if (vm.searchHistory.isNotEmpty() && !hasResult) {
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("最近搜索", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
                        Spacer(Modifier.weight(1f))
                        androidx.compose.material3.TextButton(onClick = { vm.clearSearchHistory() }) {
                            Text("清空", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.foundation.layout.FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        vm.searchHistory.take(12).forEach { keyword ->
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                                modifier = Modifier.clickable { submit(keyword) },
                            ) {
                                Text(keyword, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                            }
                        }
                    }
                }
                if (!hasResult) {
                    Spacer(Modifier.height(60.dp))
                    Box(Modifier.fillMaxWidth(), Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), modifier = Modifier.size(72.dp)) {
                                Box(Modifier.fillMaxSize(), Alignment.Center) { Icon(Icons.Default.Search, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp)) }
                            }
                            Spacer(Modifier.height(16.dp))
                            Text("一次搜索所有站点", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(6.dp))
                            Text("输入关键词，结果会随着各站点返回实时出现", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.66f))
                        }
                    }
                }
            }
        }
        if (vm.searchLoading && vm.searchResults.isEmpty()) {
            item {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 188.dp),
                    modifier = Modifier.fillMaxWidth().height(1200.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(horizontal = 28.dp, vertical = 6.dp),
                    userScrollEnabled = false,
                ) {
                    items(8) {
                        Column {
                            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), modifier = Modifier.fillMaxWidth().aspectRatio(0.68f)) {}
                            Spacer(Modifier.height(10.dp))
                            Surface(shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), modifier = Modifier.height(12.dp).width(100.dp)) {}
                        }
                    }
                }
            }
        } else if (vm.searchResults.isNotEmpty()) {
            item { Text("搜索结果 · ${vm.searchResults.size}", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 28.dp, end = 28.dp, top = 6.dp, bottom = 14.dp)) }
            item {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 188.dp),
                    modifier = Modifier.fillMaxWidth().height((vm.searchResults.size / 3 * 292 + 400).coerceAtLeast(600).dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(horizontal = 28.dp, vertical = 4.dp),
                    userScrollEnabled = false,
                ) {
                    items(vm.searchResults) { vod ->
                        PosterCard(vod = vod, modifier = Modifier.fillMaxWidth(), showSource = true, badge = if (vod.type == "分类") "分类" else null, onClick = { actions.openDetail(vod) })
                    }
                }
            }
        }
    }
}
