package com.misatv.compose.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.misatv.compose.data.Vod
import kotlinx.coroutines.launch

/**
 * v125：网盘目录浏览（对齐上游 folder_page.dart）。
 * 网盘型加固源搜索结果先给一组云盘目录（vod_tag=1/folder），需逐层点进去才到资源列表。
 * 用 [AppViewModel.folderRoot] 作为入口，下钻栈最后一项是当前展示目录；
 * 每层调 repo.home(site, folder.id, page) 拉内容，folder 条目继续下钻，其它进详情。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderBrowsePage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    val scope = rememberCoroutineScope()
    val root = vm.folderRoot
    var stack by remember(root) { mutableStateOf<List<Vod>>(root?.let { listOf(it) } ?: emptyList()) }
    var items by remember { mutableStateOf<List<Vod>>(emptyList()) }
    var page by remember { mutableIntStateOf(1) }
    var pageCount by remember { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var loadSeq by remember { mutableIntStateOf(0) }

    val current = stack.lastOrNull()

    suspend fun load(p: Int) {
        if (current == null) { error = "目录无效"; loading = false; return }
        val site = vm.repo.sites.value.firstOrNull { it.key == current.siteKey }
        if (site == null) {
            error = "找不到该目录所属的站点，请重新导入订阅"
            loading = false
            return
        }
        val seq = ++loadSeq
        loading = true
        error = ""
        page = p
        val result = runCatching { vm.repo.home(site, current.id, p) }.getOrNull()
        if (seq != loadSeq) return
        if (result == null) {
            error = "目录加载失败"
            loading = false
            return
        }
        items = result.items
        pageCount = result.pageCount.coerceAtLeast(1)
        loading = false
    }

    LaunchedEffect(current?.id) {
        if (current != null) load(1)
    }

    fun enterFolder(vod: Vod) {
        stack = stack + vod
        items = emptyList()
        page = 1
        pageCount = 1
    }

    fun back() {
        if (stack.size <= 1) { actions.back(); return }
        stack = stack.dropLast(1)
        items = emptyList()
        page = 1
        pageCount = 1
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(current?.name?.takeIf { it.isNotBlank() } ?: "目录浏览", maxLines = 1)
                        Text(
                            stack.map { it.name }.filter { it.isNotBlank() }.joinToString(" / "),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { back() }) { Icon(Icons.Default.ArrowBack, contentDescription = "返回") }
                },
                actions = {
                    IconButton(onClick = { if (!loading) scope.launch { load(page) } }) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新")
                    }
                },
            )
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when {
                loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                error.isNotBlank() -> Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    Arrangement.Center,
                    Alignment.CenterHorizontally,
                ) {
                    Text(error, textAlign = TextAlign.Center)
                    TextButton(onClick = { scope.launch { load(page) } }) { Text("重试") }
                }
                items.isEmpty() -> Box(Modifier.fillMaxSize(), Alignment.Center) { Text("这个目录暂时没有内容") }
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(140.dp),
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(items, key = { it.siteKey + "|" + it.id + "|" + it.name }) { vod ->
                        PosterCard(
                            vod = vod,
                            onClick = {
                                if (vod.isFolder) enterFolder(vod) else actions.openDetail(vod)
                            },
                            badge = if (vod.isFolder) "目录" else null,
                        )
                    }
                    if (page < pageCount && !loading) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            TextButton(
                                onClick = { scope.launch { load(page + 1) } },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("加载更多（${page}/${pageCount}）") }
                        }
                    }
                }
            }
        }
    }
}
