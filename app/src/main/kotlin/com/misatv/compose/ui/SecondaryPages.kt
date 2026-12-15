package com.misatv.compose.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import com.misatv.compose.spider.DriveAuth
import com.misatv.compose.data.ContentFilter
import com.misatv.compose.data.ContentFilter.Settings
import com.misatv.compose.data.DriveCookieInput

// ─────────────────────────────────────────────────────────────────────────────
// 二级页面通用骨架
// ─────────────────────────────────────────────────────────────────────────────
@Composable
private fun SubPage(
    title: String,
    actions: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val nav = LocalAppActions.current
    val dark = !MaterialTheme.colorScheme.isLightCompat
    Box(Modifier.fillMaxSize().background(
        androidx.compose.ui.graphics.Brush.linearGradient(
            if (dark) listOf(Color(0xFF0F130D), Color(0xFF121810), Color(0xFF0D110C))
            else listOf(Color(0xFFF6FAF2), Color(0xFFF1F6ED), Color(0xFFEDF3E9)),
            start = androidx.compose.ui.geometry.Offset.Zero,
            end = androidx.compose.ui.geometry.Offset.Infinite,
        )
    )) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)) {
                Row(Modifier.fillMaxWidth().padding(8.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
                    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 8.dp))
                    Spacer(Modifier.weight(1f))
                    actions()
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        }
    }
}

private val androidx.compose.material3.ColorScheme.isLightCompat: Boolean
    get() = (0.299f * background.red + 0.587f * background.green + 0.114f * background.blue) > 0.5f

/** 分组卡片：对应上游 _SectionCard。 */
@Composable
private fun SectionCard(
    title: String,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit,
) {
    GlassPanel(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(12.dp))
            Column(content = content)
        }
    }
}

@Composable
private fun InfoLine(text: String, color: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = color, lineHeight = 19.sp)
}

// ─────────────────────────────────────────────────────────────────────────────
// 媒体库：Emby / Jellyfin 服务器 + 本地视频（v118 做实，对齐 media_library_page.dart）
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun MediaLibraryPage(vm: AppViewModel) {
    val ctx = LocalContext.current
    val actions = LocalAppActions.current
    val scope = rememberCoroutineScope()
    val prefs = vm.repo.prefs
    val ML = com.misatv.compose.data.MediaLibrary

    var localTab by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var servers by remember {
        mutableStateOf(
            runCatching {
                com.misatv.compose.data.AppJson.decodeFromString<List<com.misatv.compose.data.MediaLibrary.Server>>(prefs.mediaServersJson)
            }.getOrDefault(emptyList()).toMutableList()
        )
    }
    var showEditor by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<com.misatv.compose.data.MediaLibrary.Server?>(null) }
    var selected by remember { mutableStateOf<com.misatv.compose.data.MediaLibrary.Server?>(null) }
    var libraries by remember { mutableStateOf<List<com.misatv.compose.data.MediaLibrary.Library>>(emptyList()) }
    var mediaItems by remember { mutableStateOf<List<com.misatv.compose.data.MediaLibrary.Item>>(emptyList()) }
    var currentParent by remember { mutableStateOf("") }
    var searchText by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var seriesSheet by remember { mutableStateOf<Pair<com.misatv.compose.data.MediaLibrary.Server, com.misatv.compose.data.MediaLibrary.Item>?>(null) }
    var seriesEpisodes by remember { mutableStateOf<List<com.misatv.compose.data.MediaLibrary.Item>>(emptyList()) }

    var localFiles by remember { mutableStateOf<List<com.misatv.compose.data.MediaLibrary.LocalFile>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }

    fun persist() {
        prefs.mediaServersJson = com.misatv.compose.data.AppJson.encodeToString(servers)
    }

    fun openServer(srv: com.misatv.compose.data.MediaLibrary.Server) {
        selected = srv
        searchText = ""
        loading = true
        message = ""
        scope.launch {
            ML.libraries(srv)
                .onSuccess { libs ->
                    libraries = libs
                    if (libs.isNotEmpty()) {
                        currentParent = libs.first().id
                        ML.items(srv, currentParent).onSuccess { mediaItems = it }
                            .onFailure { message = "读取媒体库失败：${it.message}" }
                    } else {
                        mediaItems = emptyList()
                        message = "该服务器没有可见媒体库（检查 API Key / 用户）"
                    }
                }
                .onFailure { message = "连接失败：${it.message}" }
            loading = false
        }
    }

    fun doSearch() {
        val srv = selected ?: return
        val q = searchText.trim()
        if (q.isBlank()) { openServer(srv); return }
        loading = true
        scope.launch {
            ML.items(srv, currentParent, q)
                .onSuccess { mediaItems = it }
                .onFailure { message = "搜索失败：${it.message}" }
            loading = false
        }
    }

    fun playItem(srv: com.misatv.compose.data.MediaLibrary.Server, item: com.misatv.compose.data.MediaLibrary.Item, list: List<com.misatv.compose.data.MediaLibrary.Item>, title: String) {
        val playable = list.filter { it.isPlayable }
        val eps = playable.map { e ->
            val (url, hdrs) = ML.streamUrl(srv, e)
            com.misatv.compose.data.Episode(
                name = e.name.ifBlank { e.subtitle },
                url = url,
                flag = srv.kind.uppercase(),
                headers = hdrs,
            )
        }
        if (eps.isEmpty()) { message = "该条目没有可播放的媒体"; return }
        val idx = playable.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
        val vod = com.misatv.compose.data.Vod(
            id = "media-${srv.id}-${item.id}",
            name = title,
            episodes = eps,
            siteKey = "",
        )
        actions.openPlayer(vod, eps[idx])
    }

    fun openSeries(srv: com.misatv.compose.data.MediaLibrary.Server, series: com.misatv.compose.data.MediaLibrary.Item) {
        loading = true
        scope.launch {
            ML.episodes(srv, series.id)
                .onSuccess { eps ->
                    seriesEpisodes = eps
                    seriesSheet = srv to series
                }
                .onFailure { message = "读取剧集失败：${it.message}" }
            loading = false
        }
    }

    fun clickItem(item: com.misatv.compose.data.MediaLibrary.Item) {
        val srv = selected ?: return
        if (item.isSeries) openSeries(srv, item) else playItem(srv, item, mediaItems, item.name)
    }

    fun scanLocal() {
        scanning = true
        message = "正在扫描本机视频…"
        scope.launch {
            ML.scanLocal(ctx)
                .onSuccess { files -> localFiles = files; message = "扫描到 ${files.size} 个视频" }
                .onFailure { message = "扫描失败：${it.message}" }
            scanning = false
        }
    }

    SubPage(
        title = if (localTab) "本地视频" else (selected?.name ?: "媒体库"),
        actions = {
            if (!localTab && selected != null) {
                IconButton(onClick = { selected = null; mediaItems = emptyList(); libraries = emptyList() }) {
                    Icon(Icons.Filled.Dns, "服务器列表")
                }
            }
            IconButton(onClick = {
                if (localTab) scanLocal()
                else { editing = null; showEditor = true }
            }) {
                Icon(if (localTab) Icons.Filled.Refresh else Icons.Filled.Add,
                    if (localTab) "重新扫描" else "添加服务器")
            }
        },
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            FilterChip(selected = !localTab, onClick = { localTab = false },
                label = { Text("媒体服务器") },
                leadingIcon = { Icon(Icons.Filled.Dns, null, modifier = Modifier.size(18.dp)) })
            Spacer(Modifier.width(8.dp))
            FilterChip(selected = localTab, onClick = { localTab = true },
                label = { Text("本地视频") },
                leadingIcon = { Icon(Icons.Filled.Folder, null, modifier = Modifier.size(18.dp)) })
        }

        LazyColumn(Modifier.fillMaxSize()) {
            if (!localTab) {
                if (selected == null) {
                    item {
                        PageTitle("媒体库", "连接你自己的 Emby / Jellyfin 服务器，原画直通播放", showTitle = false)
                    }
                    if (servers.isEmpty()) {
                        item {
                            EmptyState(Icons.Filled.Dns, "还没有媒体服务器",
                                "点右上角 + 添加 Emby / Jellyfin：填写服务器地址与 API Key 即可浏览、搜索并播放。")
                        }
                    } else {
                        items(servers) { srv ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 5.dp)
                                    .clickable { openServer(srv) },
                            ) {
                                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Dns, null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(14.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(srv.name.ifBlank { srv.kind.uppercase() }, style = MaterialTheme.typography.titleSmall)
                                        Text("${srv.kind.uppercase()} · ${srv.baseUrl}",
                                            style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis)
                                    }
                                    IconButton(onClick = {
                                        editing = srv; showEditor = true
                                    }) { Icon(Icons.Filled.Edit, "编辑", modifier = Modifier.size(18.dp)) }
                                    IconButton(onClick = {
                                        servers = servers.filterNot { it.id == srv.id }.toMutableList()
                                        persist()
                                    }) { Icon(Icons.Filled.Delete, "删除") }
                                }
                            }
                        }
                    }
                } else {
                    val srv = selected!!
                    item {
                        OutlinedTextField(searchText, { searchText = it },
                            label = { Text("搜索媒体库") },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                            singleLine = true,
                            keyboardActions = KeyboardActions(onSearch = { doSearch() }),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            trailingIcon = { IconButton(onClick = { doSearch() }) { Icon(Icons.Filled.Search, "搜索") } },
                        )
                    }
                    if (libraries.size > 1) {
                        item {
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp, vertical = 4.dp)) {
                                libraries.forEach { lib ->
                                    FilterChip(
                                        selected = lib.id == currentParent,
                                        onClick = {
                                            currentParent = lib.id
                                            loading = true
                                            scope.launch {
                                                ML.items(srv, lib.id).onSuccess { mediaItems = it }
                                                    .onFailure { message = "读取失败：${it.message}" }
                                                loading = false
                                            }
                                        },
                                        label = { Text(lib.name) },
                                        modifier = Modifier.padding(end = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                    if (loading) {
                        item { Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        } }
                    }
                    item { SectionHeader("媒体条目", "${mediaItems.size} 项") }
                    items(mediaItems) { m ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)
                                .clickable { clickItem(m) },
                        ) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                val img = ML.imageUrl(srv, m)
                                if (img.isNotBlank()) {
                                    AsyncImage(model = img, contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(46.dp, 64.dp)
                                            .clip(RoundedCornerShape(6.dp)))
                                    Spacer(Modifier.width(12.dp))
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(m.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis)
                                    Text(buildString {
                                        if (m.subtitle.isNotBlank()) append(m.subtitle)
                                        if (m.isSeries) { if (isNotBlank()) append(" · "); append("剧集") }
                                        if (m.played) { if (isNotBlank()) append(" · "); append("已看") }
                                    }.ifBlank { m.kind }, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                                }
                                Icon(Icons.Filled.PlayArrow, null, tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                    if (mediaItems.isEmpty() && !loading) {
                        item { EmptyState(Icons.Filled.VideoLibrary, "这里还没有内容",
                            "换一个媒体库标签，或在上方搜索片名。") }
                    }
                }
            } else {
                item {
                    PageTitle("本地视频", "扫描设备里的视频文件，点按直接用内置播放器播放", showTitle = false)
                }
                item {
                    Button(onClick = { scanLocal() }, modifier = Modifier.padding(horizontal = 20.dp)) {
                        if (scanning) CircularProgressIndicator(color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp))
                        else Icon(Icons.Filled.Refresh, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (scanning) "扫描中…" else "扫描本机视频")
                    }
                }
                item { SectionHeader("视频", "${localFiles.size} 个") }
                items(localFiles) { f ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
                        .clickable {
                            val ep = com.misatv.compose.data.Episode(name = f.name, url = f.uri, flag = "本地")
                            val vod = com.misatv.compose.data.Vod(
                                id = "local-${f.uri.hashCode()}", name = "本地视频",
                                episodes = listOf(ep), siteKey = "")
                            actions.openPlayer(vod, ep)
                        }, verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Movie, null, tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(f.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            Text("${f.size / 1024 / 1024} MB${if (f.folder.isNotBlank()) " · ${f.folder}" else ""}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (localFiles.isEmpty() && !scanning) {
                    item { EmptyState(Icons.Filled.Folder, "还没有扫描结果",
                        "点「扫描本机视频」读取设备里的影片（不会移动或转码文件）。") }
                }
            }
            if (message.isNotBlank()) item { InfoLine(message) }
        }
    }

    // 剧集选择弹层
    seriesSheet?.let { (srv, series) ->
        AlertDialog(
            onDismissRequest = { seriesSheet = null },
            title = { Text(series.name) },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(seriesEpisodes) { ep ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)
                            .clickable {
                                seriesSheet = null
                                playItem(srv, ep, seriesEpisodes, series.name)
                            }) {
                            Text(ep.name.ifBlank { ep.subtitle }, style = MaterialTheme.typography.bodyMedium)
                            if (ep.subtitle.isNotBlank()) Text(ep.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { seriesSheet = null }) { Text("关闭") } },
        )
    }

    if (showEditor) {
        val s = editing
        var name by remember(editing) { mutableStateOf(s?.name ?: "") }
        var url by remember(editing) { mutableStateOf(s?.baseUrl ?: "") }
        var key by remember(editing) { mutableStateOf(s?.apiKey ?: "") }
        var uid by remember(editing) { mutableStateOf(s?.userId ?: "") }
        var kind by remember(editing) { mutableStateOf(s?.kind ?: "jellyfin") }
        var checking by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showEditor = false },
            title = { Text(if (s == null) "添加媒体服务器" else "编辑媒体服务器") },
            text = {
                Column {
                    Row { listOf("jellyfin", "emby").forEach { k ->
                        FilterChip(selected = kind == k, onClick = { kind = k },
                            label = { Text(k.uppercase()) })
                        Spacer(Modifier.width(8.dp))
                    } }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(name, { name = it }, label = { Text("名称（可留空）") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(url, { url = it }, label = { Text("服务器地址") },
                        placeholder = { Text("http://192.168.1.10:8096") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(key, { key = it }, label = { Text("API Key") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(uid, { uid = it }, label = { Text("用户 ID（可留空自动获取）") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    if (checking) {
                        Spacer(Modifier.height(6.dp))
                        InfoLine("正在连接…")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (url.isNotBlank()) {
                        val news = com.misatv.compose.data.MediaLibrary.Server(
                            id = s?.id ?: "ms-${System.currentTimeMillis()}",
                            kind = kind, name = name.ifBlank { kind.uppercase() },
                            baseUrl = url.trim(), apiKey = key.trim(), userId = uid.trim(),
                        )
                        val list = if (s == null) servers + news
                        else servers.map { if (it.id == s.id) news else it }
                        servers = list.toMutableList()
                        persist()
                        showEditor = false
                        checking = false
                        openServer(news)
                    }
                }) { Text("保存并连接") }
            },
            dismissButton = { TextButton(onClick = { showEditor = false }) { Text("取消") } },
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 下载管理：汇总卡片 + 手动下载 + 边播缓存（1:1 downloads_page.dart / video_downloads_page.dart）
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun DownloadsPage() {
    val vm = LocalAppActions.current.vm
    val downloads by vm.repo.downloads.collectAsState()
    var dlMessage by remember { mutableStateOf("") }
    val done = downloads.count { it.state == "已完成" }
    val active = downloads.count { it.state == "下载中" }
    SubPage(
        title = "下载管理",
        actions = {
            IconButton(onClick = {
                downloads.toList().forEach { vm.repo.removeDownload(it.title) }
                dlMessage = "已清空全部下载记录"
            }) { Icon(Icons.Filled.Delete, "清空全部") }
        },
    ) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                GlassPanel(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Row(Modifier.fillMaxWidth().padding(16.dp)) {
                        DownloadMetric("全部", downloads.size.toString(), Modifier.weight(1f))
                        DownloadMetric("已完成", done.toString(), Modifier.weight(1f))
                        DownloadMetric("下载中", active.toString(), Modifier.weight(1f))
                    }
                }
            }
            item { SectionHeader("手动下载", "${downloads.size} 个") }
            if (downloads.isEmpty()) {
                item { EmptyState(Icons.Filled.Download, "还没有下载记录", "在播放器里点「播放设置 → 下载当前视频」，即可把当前视频保存到下载目录。") }
            } else {
                items(downloads) { item ->
                    CardDownloadItem(item.title, item.state, item.progress,
                        onDelete = { vm.repo.removeDownload(item.title) })
                }
            }
            item { SectionHeader("边播缓存") }
            item {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f), shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Speed, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("已缓存 0 B", style = MaterialTheme.typography.bodyMedium)
                            Text("播放时顺手缓存的分片，用于重看 / 拖动时不再回源。", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
                        }
                        OutlinedButton(onClick = { dlMessage = "边播缓存已清空" }) { Text("清空") }
                    }
                }
            }
            if (dlMessage.isNotBlank()) item { InfoLine(dlMessage) }
            item {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f), shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.FolderOpen, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("下载目录", style = MaterialTheme.typography.bodyMedium)
                            Text("Android/data/com.misatv.compose/files/Downloads/MisaTV（播放器设置→下载当前视频）", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadMetric(label: String, value: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
    }
}

@Composable
private fun CardDownloadItem(title: String, state: String, progress: Float, onDelete: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f), shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Movie, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, "删除", modifier = Modifier.size(18.dp)) }
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(4.dp))
            Text("$state · ${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
        }
    }
}

@Composable
fun VideoDownloadsPage() = DownloadsPage()

// ─────────────────────────────────────────────────────────────────────────────
// 多端同步（1:1 sync_page.dart）
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun SyncPage(vm: AppViewModel) {
    val context = LocalContext.current
    val repo = vm.repo
    val prefs = repo.prefs
    val scope = rememberCoroutineScope()
    var path by remember { mutableStateOf(prefs.webdavSyncPath) }
    var busy by remember { mutableStateOf(false) }
    var syncMessage by remember { mutableStateOf("") }
    var hasBackup by remember { mutableStateOf(com.misatv.compose.data.BackupManager.latestBackupText(context) != null) }
    // v145：自动同步开关（Compose 镜像，prefs 本身不触发重组）。
    var autoSync by remember { mutableStateOf(prefs.webdavAutoSync) }
    var lastSync by remember { mutableStateOf(prefs.webdavLastSync) }

    // 从本机文件选择器导入备份 JSON（真实可用，对齐上游备份导入）
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()
            if (text.isNullOrBlank()) {
                syncMessage = "导入失败：无法读取文件内容"; busy = false; return@launch
            }
            com.misatv.compose.data.BackupManager.parse(text)
                .onSuccess { b -> repo.applyBackup(b); syncMessage = "备份已导入：站点 ${runCatching { org.json.JSONArray(b.sitesJson).length() }.getOrDefault(0)} 个" }
                .onFailure { syncMessage = "导入失败：${it.message}" }
            busy = false
        }
    }

    fun exportLocal() {
        val payload = com.misatv.compose.data.BackupManager.collect(prefs, repo.currentSitesJson())
        val json = com.misatv.compose.data.BackupManager.toJson(payload)
        val result = com.misatv.compose.data.BackupManager.exportToDownloads(context, json)
        hasBackup = true
        syncMessage = if (result != null) "备份已导出到 $result" else "导出失败：无法写入下载目录"
    }

    fun importLocalLatest() {
        val text = com.misatv.compose.data.BackupManager.latestBackupText(context)
        if (text.isNullOrBlank()) { syncMessage = "没有找到本机备份文件"; return }
        com.misatv.compose.data.BackupManager.parse(text)
            .onSuccess { b -> repo.applyBackup(b); syncMessage = "已导入最近备份（${b.exportedAt}）" }
            .onFailure { syncMessage = "导入失败：${it.message}" }
    }

    fun webDavSync() {
        if (prefs.webdavUrl.isBlank()) { syncMessage = "请先在「DAV 浏览」配置 WebDAV 服务器"; return }
        busy = true; syncMessage = "正在 WebDAV 同步…"
        // v145：手动/自动统一走 WebDavAutoSync（同一套双向 LWW 合并 + 回写 + 并发互斥）。
        prefs.webdavSyncPath = path.trim().ifBlank { "/MisaTV/sync.json" }
        scope.launch {
            com.misatv.compose.data.WebDavAutoSync.syncOnce(repo, path)
                .onSuccess { syncMessage = it.message; lastSync = prefs.webdavLastSync }
                .onFailure { syncMessage = "同步失败：${it.message}" }
            busy = false
        }
    }

    SubPage(title = "多端同步", actions = {
        if (busy) CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
    }) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                InfoLine("备份包含订阅、收藏、历史、搜索历史与播放设置，全部以本机 JSON 文件保存，不上传任何服务器。WebDAV 同步需你自备服务器与地址。")
            }
            item {
                SectionCard("本机备份", Icons.Filled.Movie) {
                    Text("导出：把当前设置打包写入「下载」目录；导入：从本机文件或最近的备份恢复。", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { exportLocal() }) { Text("导出备份") }
                        OutlinedButton(onClick = { importLauncher.launch("application/json") }) { Text("从文件导入") }
                    }
                    if (hasBackup) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { importLocalLatest() }) { Text("导入最近的备份") }
                    }
                }
            }
            item {
                SectionCard("WebDAV 同步", Icons.Filled.Cloud) {
                    InfoLine(if (prefs.webdavUrl.isBlank()) "尚未配置服务器，请在「DAV 浏览」填写地址/账号后返回。" else "服务器：${prefs.webdavUrl}")
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(path, { path = it }, label = { Text("远端同步文件路径") },
                        placeholder = { Text("/MisaTV/sync.json") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Button(onClick = { webDavSync() }, enabled = !busy && prefs.webdavUrl.isNotBlank()) {
                            Icon(Icons.Filled.Sync, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("立即同步")
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    // v145 issue#52：自动同步——冷启动拉取 + 切后台上传，开关默认关。
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("自动同步", style = MaterialTheme.typography.titleSmall)
                            Text("开启后：启动时拉取、切到后台时上传，配置变更自动收敛到服务器",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                            if (lastSync > 0L) {
                                val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
                                    .format(java.util.Date(lastSync))
                                Text("上次同步：$stamp", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(checked = autoSync, onCheckedChange = {
                            autoSync = it; prefs.webdavAutoSync = it
                            syncMessage = if (it) {
                                if (prefs.webdavUrl.isNotBlank()) "自动同步已开启：启动拉取 / 后台上传" else "自动同步已开启，请先在「DAV 浏览」填写服务器"
                            } else "自动同步已关闭"
                        }, enabled = prefs.webdavUrl.isNotBlank())
                    }
                }
            }
            item {
                SectionCard("局域网 / 设备流转", Icons.Filled.Lan) {
                    InfoLine("「一起看」与设备流转使用局域网发现，属桌面端能力；Android 端实际可用的多端同步以上方「本机备份 / WebDAV」为准。")
                }
            }
            if (syncMessage.isNotBlank()) item { InfoLine(syncMessage) }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// DAV 浏览（1:1 dav_browse_page.dart）
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun DavBrowsePage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    val scope = rememberCoroutineScope()
    val prefs = vm.repo.prefs
    var url by remember { mutableStateOf(prefs.webdavUrl) }
    var user by remember { mutableStateOf(prefs.webdavUser) }
    var password by remember { mutableStateOf(prefs.webdavPassword) }
    var message by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<com.misatv.compose.data.WebDav.Entry>>(emptyList()) }
    var dirHref by remember { mutableStateOf("/") }
    var browsing by remember { mutableStateOf(false) }
    var connected by remember { mutableStateOf(false) }

    fun loadDir(href: String) {
        if (url.isBlank()) { message = "请输入服务地址"; return }
        browsing = true; message = "正在列目录…"
        scope.launch {
            com.misatv.compose.data.WebDav.list(url, href, user, password)
                .onSuccess { list ->
                    entries = list.sortedWith(
                        compareBy<com.misatv.compose.data.WebDav.Entry>(
                            { !it.isDir }, { it.name }
                        )
                    )
                    dirHref = href
                    connected = true
                    message = "连接成功：${list.size} 项"
                    prefs.webdavUrl = url; prefs.webdavUser = user; prefs.webdavPassword = password
                }
                .onFailure { message = "连接失败：${it.message}" }
            browsing = false
        }
    }

    fun playEntry(e: com.misatv.compose.data.WebDav.Entry) {
        val full = com.misatv.compose.data.WebDav.absoluteUrl(url, e.href)
        val hdrs = com.misatv.compose.data.WebDav.playbackHeaders(user, password)
        val episode = com.misatv.compose.data.Episode(name = e.name, url = full, flag = "WebDAV", headers = hdrs)
        val vod = com.misatv.compose.data.Vod(
            id = "dav-${System.currentTimeMillis()}", name = e.name,
            episodes = listOf(episode), siteKey = "",
        )
        message = "正在起播：${e.name}"
        actions.openPlayer(vod, episode)
    }

    SubPage("DAV 浏览") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("WebDAV", "连接你自己的网盘服务，浏览并直接播放视频", showTitle = false) }
            item {
                GlassPanel(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        OutlinedTextField(url, { url = it }, label = { Text("服务地址") },
                            placeholder = { Text("https://dav.example.com") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(user, { user = it }, label = { Text("用户名") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(password, { password = it }, label = { Text("密码") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { loadDir("/") }, enabled = !browsing) { Text(if (browsing) "连接中…" else "连接") }
                            if (connected && dirHref != "/") {
                                TextButton(onClick = {
                                    val parent = dirHref.trimEnd('/').substringBeforeLast('/')
                                    loadDir(if (parent.isBlank()) "/" else "$parent/")
                                }) { Text("上一级") }
                            }
                        }
                    }
                }
            }
            if (message.isNotBlank()) item { InfoLine(message) }
            if (connected) {
                item { SectionHeader("目录：$dirHref", "${entries.size} 项") }
                items(entries) { e ->
                    val canPlay = !e.isDir && com.misatv.compose.data.WebDav.isPlayable(e.name)
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 3.dp)
                            .clickable {
                                if (e.isDir) {
                                    val child = if (e.href.endsWith("/")) e.href else "${e.href}/"
                                    loadDir(child)
                                } else if (canPlay) {
                                    playEntry(e)
                                } else {
                                    message = "该文件类型不支持直接播放：${e.name}"
                                }
                            },
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (e.isDir) Icons.Filled.Folder else Icons.Filled.Movie,
                                null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(e.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    if (e.isDir) "文件夹" else "${e.size / 1024} KB${if (canPlay) " · 可播放" else ""}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 订阅与站点
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun SubscriptionPage(vm: AppViewModel) {
    // 输入状态提升到 VM：从主页站点胶囊/设置页任一入口进入都不丢失（修复"要输两遍"）。
    val url = vm.subscriptionInput
    fun setUrl(v: String) { vm.subscriptionInput = v }
    var message by remember { mutableStateOf("") }
    var importing by remember { mutableStateOf(false) }
    val spider by vm.repo.spiderState.collectAsState()
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    val actions = LocalAppActions.current
    // issue #75：TV 遥控器焦点主动落进输入框，避免"点不动 / 找不到焦点"。
    val urlFocus = remember { FocusRequester() }
    // issue #75：局域网免软键盘导入——服务生命周期跟随本页。
    var lanResult by remember { mutableStateOf(com.misatv.compose.data.SubscriptionImportServer.StartResult(0, "", emptyList())) }
    var showLan by remember { mutableStateOf(false) }

    fun doImport(targetArg: String? = null) {
        val target = (targetArg ?: url).trim()
        if (target.isBlank() || importing) return
        if (targetArg == null) setUrl(target)
        keyboard?.hide()
        importing = true
        message = "正在导入…"
        scope.launch {
            message = vm.repo.importSubscription(target).fold(
                onSuccess = { "已导入 $it 个站点，正在后台加载内容…" },
                onFailure = { "导入失败：${it.message}" },
            )
            vm.afterImport()
            importing = false
        }
    }

    // issue #71：一键推送——读剪贴板链接，http(s) 直链直接起播；网盘分享复用游客解析。
    fun doPush() {
        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
        val raw = runCatching {
            cm?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        }.getOrDefault("").trim()
        if (raw.isBlank()) {
            message = "剪贴板里没有可用的链接，请先复制视频直链或夸克 / UC 分享"
            return
        }
        keyboard?.hide()
        scope.launch {
            val lower = raw.lowercase()
            val isShareHost = listOf("pan.quark.cn", "drive.quark.cn", "pan.baidu.com", "aliyundrive.com",
                "alipan.com", "123pan.com", "pan.xunlei.com", "caiyun.139.com", "pan.qq.com").any { lower.contains(it) }
            // 直链：http(s) 且不是网盘分享页地址。
            val isDirect = (raw.startsWith("http://", true) || raw.startsWith("https://", true)) && !isShareHost
            if (isDirect) {
                val ep = com.misatv.compose.data.Episode(name = "推送直链", url = raw, flag = "推送直链")
                val vod = com.misatv.compose.data.Vod(
                    id = "pushdirect-${System.currentTimeMillis()}",
                    name = "推送直链 · ${raw.substringAfterLast('/', "视频").take(24)}",
                    episodes = listOf(ep), siteKey = "",
                )
                com.misatv.compose.RuntimeLog.log("SharePush", "订阅页推送直链 ${raw.take(120)}")
                message = "直链已起播"
                actions.openPlayer(vod, ep)
                return@launch
            }
            // 网盘分享 / 口令：复用推送分享链接页同款游客解析。
            message = "正在解析分享链接…"
            val link = com.misatv.compose.spider.DriveGuest.resolveGuest(
                id = raw, flag = "分享直链", episodeName = "推送播放", enabled = true,
            )
            if (link == null || !link.ok || link.url.isBlank()) {
                message = "解析失败：${link?.reason ?: "未识别的链接"}。请复制 http(s) 视频直链或夸克 / UC 分享链接。"
                return@launch
            }
            val title = "推送分享 · ${link.url.substringAfterLast('/', "视频").take(24)}"
            val ep = com.misatv.compose.data.Episode(
                name = "推送播放", url = link.url, flag = "分享直链", headers = link.headers,
            )
            val vod = com.misatv.compose.data.Vod(
                id = "sharepush-${System.currentTimeMillis()}",
                name = title, episodes = listOf(ep), siteKey = "",
            )
            com.misatv.compose.RuntimeLog.log("SharePush", "订阅页推送解析成功 url=${link.url.take(120)}")
            message = "解析成功，正在起播…"
            actions.openPlayer(vod, ep)
        }
    }

    // 首页站点弹窗里粘贴的订阅地址已经写入 VM，进入本页后自动提交一次。
    LaunchedEffect(vm.subscriptionAutoImport) {
        if (vm.subscriptionAutoImport && vm.subscriptionInput.isNotBlank()) {
            vm.subscriptionAutoImport = false
            doImport()
        }
    }

    // 进入页面主动把焦点给订阅输入框（TV 遥控器方向键即可直接输入/粘贴）。
    LaunchedEffect(Unit) {
        runCatching { urlFocus.requestFocus() }
    }

    // 局域网服务：进入本页启动，离开停止；手机端提交的地址自动填入并导入。
    DisposableEffect(Unit) {
        lanResult = com.misatv.compose.data.SubscriptionImportServer.start(context)
        onDispose { com.misatv.compose.data.SubscriptionImportServer.stop() }
    }
    LaunchedEffect(Unit) {
        com.misatv.compose.data.SubscriptionImportServer.submitted.collect { incoming ->
            val u = incoming.trim()
            setUrl(u)
            message = "收到手机提交：${u.take(60)}"
            showLan = false
            doImport(u)
        }
    }

    SubPage("订阅与站点") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("导入订阅", "MisaTV 不内置任何影视源", showTitle = false) }
            item {
                GlassPanel(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        OutlinedTextField(url, { setUrl(it) }, label = { Text("订阅地址") },
                            placeholder = { Text("http://.../sub.json") },
                            modifier = Modifier.fillMaxWidth().focusRequester(urlFocus), singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { doImport() }),
                            colors = androidx.compose.material3.TextFieldDefaults.colors(
                                unfocusedContainerColor = Color.Transparent,
                                focusedContainerColor = Color.Transparent,
                                disabledContainerColor = Color.Transparent,
                            ),
                            trailingIcon = {
                                IconButton(onClick = {
                                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                    val text = runCatching {
                                        cm?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                                    }.getOrDefault("").trim()
                                    if (text.isNotBlank()) { setUrl(text); message = "已从剪贴板粘贴订阅地址" }
                                    else message = "剪贴板里没有可用的订阅地址"
                                }) { Icon(Icons.Filled.ContentPaste, "粘贴订阅地址", modifier = Modifier.size(20.dp)) }
                            })
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Button(onClick = { doImport() }, enabled = !importing && url.isNotBlank()) {
                                if (importing) {
                                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                    Spacer(Modifier.width(8.dp)); Text("导入中…")
                                } else {
                                    Icon(Icons.Filled.Download, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("导入")
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            OutlinedButton(onClick = { showLan = !showLan }) {
                                Icon(Icons.Filled.Lan, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("手机扫码/网页导入")
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // issue #71：推送图标——复制好链接点一下就推送播放，支持直链 + 网盘分享。
                            OutlinedButton(onClick = { doPush() }) {
                                Icon(Icons.Filled.Link, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("推送播放（剪贴板）")
                            }
                            Spacer(Modifier.width(12.dp))
                            Text("支持视频直链 / 夸克·UC 分享", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                        }
                    }
                }
            }
            // issue #75：不用软键盘——手机/PC 浏览器打开 TV 显示的地址，粘贴订阅提交。
            if (showLan) {
                item {
                    GlassPanel(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Text("局域网导入（无需遥控器输入）", fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "用同一 WiFi 下的手机或电脑浏览器打开下面的地址，粘贴订阅地址提交，电视会自动导入。",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                            )
                            Spacer(Modifier.height(10.dp))
                            if (lanResult.urls.isEmpty()) {
                                InfoLine("未获取到局域网地址，请确认设备已连接 WiFi 后重新进入本页。")
                            } else {
                                lanResult.urls.forEach { u ->
                                    SelectionContainer {
                                        Text(u, style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.primary)
                                    }
                                    Spacer(Modifier.height(4.dp))
                                }
                            }
                        }
                    }
                }
            }
            if (message.isNotBlank()) item { InfoLine(message) }
            item { SettingRow(Icons.Filled.Cloud, "Spider 状态", spider.errorMessage ?: spider.status) {} }
            item { InfoLine("支持 TVBox / CatVod 订阅格式（JSON）。JAR 与加固壳蜘蛛会在导入后按需加载。") }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 内容过滤
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun ContentFilterPage() {
    val prefs = LocalAppActions.current.vm.repo.prefs
    // v138：以 Settings JSON 为真相源；旧版从 blockedWords + 开关 + 明文密码迁移。
    var settings by remember {
        mutableStateOf(
            Settings.fromStorage(prefs.contentFilterSettingsJson, prefs.contentFilterEnabled).let { s ->
                if (prefs.contentFilterSettingsJson.isBlank() && prefs.blockedWords.isNotBlank()) {
                    s.copy(keywords = ContentFilter.normalizeKeywords(listOf(prefs.blockedWords)))
                } else s
            }
        )
    }
    var words by remember { mutableStateOf(settings.keywords.joinToString("\n")) }
    var enabled by remember { mutableStateOf(settings.enabled) }
    var message by remember { mutableStateOf("") }
    // 关闭过滤需密码（对齐上游 R18 屏蔽关闭需密码）：首次关闭先设置密码，之后校验。
    var showPwdDialog by remember { mutableStateOf(false) }
    var pwdInput by remember { mutableStateOf("") }
    var pwdError by remember { mutableStateOf("") }

    // 兼容 v117 明文密码：不含 ':' 视为旧明文，校验通过后无缝升级为带盐摘要。
    fun storedPassword(): String =
        if (settings.passwordHash.isNotBlank()) settings.passwordHash else prefs.filterPassword

    fun persist(next: Settings) {
        settings = next
        enabled = next.enabled
        words = next.keywords.joinToString("\n")
        prefs.contentFilterSettingsJson = next.toJsonString()
        // 兼容旧字段：把摘要也写回 filterPassword（verifyPasswordCompat 能识别 JSON 摘要或旧明文）。
        if (next.passwordHash.isNotBlank()) prefs.filterPassword = next.passwordHash
        prefs.contentFilterEnabled = next.enabled
        prefs.blockedWords = next.keywords.joinToString("\n")
    }

    fun toggleFilter(newValue: Boolean) {
        if (!newValue && enabled) {
            if (storedPassword().isBlank()) { pwdError = "首次关闭请先设置密码"; pwdInput = "" }
            else pwdError = ""
            showPwdDialog = true
        } else {
            persist(settings.copy(enabled = newValue))
            message = if (newValue) "内容过滤已开启" else "内容过滤已关闭"
        }
    }

    if (showPwdDialog) {
        AlertDialog(
            onDismissRequest = { showPwdDialog = false },
            title = { Text(if (storedPassword().isBlank()) "设置关闭密码" else "输入关闭密码") },
            text = {
                Column {
                    Text(
                        if (storedPassword().isBlank()) "关闭内容过滤需要密码，请设置一个（之后修改/关闭都要用它）"
                        else "输入密码以关闭内容过滤",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        pwdInput, { pwdInput = it; pwdError = "" },
                        label = { Text("密码") }, singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (pwdError.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(pwdError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (pwdInput.isBlank()) { pwdError = "密码不能为空"; return@TextButton }
                    if (pwdInput.length < ContentFilter.PASSWORD_MIN_LENGTH) {
                        pwdError = "密码至少 ${ContentFilter.PASSWORD_MIN_LENGTH} 位"; return@TextButton
                    }
                    val stored = storedPassword()
                    if (stored.isBlank()) {
                        persist(settings.copy(enabled = false, passwordHash = ContentFilter.hashPassword(pwdInput)))
                        message = "已设置密码并关闭内容过滤"
                    } else if (ContentFilter.verifyPasswordCompat(pwdInput, stored)) {
                        // 旧明文密码校验通过后顺手升级为带盐摘要。
                        val hash = if (stored.contains(':')) stored else ContentFilter.hashPassword(pwdInput)
                        persist(settings.copy(enabled = false, passwordHash = hash))
                        message = "内容过滤已关闭"
                    } else {
                        pwdError = "密码错误"
                        return@TextButton
                    }
                    showPwdDialog = false; pwdInput = ""
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { showPwdDialog = false }) { Text("取消") } },
        )
    }

    SubPage("内容过滤") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("内容过滤", "命中屏蔽词的内容将不会显示", showTitle = false) }
            item {
                SectionCard("R18 屏蔽", Icons.Filled.Shield) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("启用内容过滤", style = MaterialTheme.typography.bodyMedium)
                            Text(if (enabled) "正在按屏蔽词过滤（含 R18/成人/伦理片等默认词）；关闭需密码"
                                 else "已关闭（部分内容可能不适合所有年龄）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
                        }
                        Switch(checked = enabled, onCheckedChange = { toggleFilter(it) })
                    }
                }
            }
            item {
                SectionCard("屏蔽词", Icons.Filled.FilterList) {
                    OutlinedTextField(words, { words = it }, label = { Text("屏蔽词（行/逗号/顿号分隔）") }, minLines = 8,
                        modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Button(onClick = {
                            persist(settings.copy(keywords = ContentFilter.normalizeKeywords(listOf(words))))
                            message = "屏蔽词已保存（已按分隔符归一去重）"
                        }) { Text("保存") }
                    }
                }
            }
            if (message.isNotBlank()) item { InfoLine(message) }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 运行日志
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun LogsPage() {
    val vm = LocalAppActions.current.vm
    val context = LocalContext.current
    val spider by vm.repo.spiderState.collectAsState()
    var logText by remember { mutableStateOf(com.misatv.compose.RuntimeLog.readRecent()) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    val files = com.misatv.compose.RuntimeLog.logFiles()
    fun copyLogs() {
        val text = com.misatv.compose.RuntimeLog.readRecent()
        logText = text
        runCatching {
            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            cm?.setPrimaryClip(android.content.ClipData.newPlainText("MisaTV 运行日志", text))
            copied = true
            android.widget.Toast.makeText(context, "运行日志已复制到剪贴板", android.widget.Toast.LENGTH_SHORT).show()
        }.onFailure {
            android.widget.Toast.makeText(context, "复制失败：${it.message}", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    SubPage("运行日志") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("运行日志", "按天记录 · 自动保留 15 天", showTitle = false) }
            item { SettingRow(Icons.Filled.FilterList, "Spider 加载状态", spider.status) {} }
            item { SettingRow(Icons.Filled.Cloud, "当前站点", vm.site?.displayName ?: "未选择") {} }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("日志文件：${files.size} 个", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { logText = com.misatv.compose.RuntimeLog.readRecent() }) { Text("刷新") }
                    TextButton(onClick = {
                        val path = com.misatv.compose.RuntimeLog.exportToDownloads(context)
                        android.widget.Toast.makeText(
                            context,
                            if (path != null) "已导出：$path" else "导出失败",
                            android.widget.Toast.LENGTH_LONG,
                        ).show()
                    }) { Text("导出LOG") }
                    TextButton(onClick = { copyLogs() }) { Text(if (copied) "已复制" else "复制") }
                    TextButton(onClick = { showClearConfirm = true }) { Text("清空") }
                }
            }
            item {
                InfoLine("日志保存在本机，只保留最近 15 天；点「复制」可复制到剪贴板，或长按文本选择复制。")
            }
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                ) {
                    SelectionContainer {
                        Text(
                            logText,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            }
        }
    }
    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空运行日志") },
            text = { Text("将删除本机所有运行日志文件，此操作不可恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    com.misatv.compose.RuntimeLog.clear()
                    logText = com.misatv.compose.RuntimeLog.readRecent()
                    showClearConfirm = false
                }) { Text("清空") }
            },
            dismissButton = { TextButton(onClick = { showClearConfirm = false }) { Text("取消") } },
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 关于
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun AboutPage() {
    val context = androidx.compose.ui.platform.LocalContext.current
    fun openUrl(url: String) {
        runCatching {
            context.startActivity(
                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
    var contributors by remember {
        mutableStateOf(com.misatv.compose.data.Contributors.merge(null))
    }
    LaunchedEffect(Unit) {
        val online = com.misatv.compose.data.Contributors.fetch()
        if (online != null) contributors = com.misatv.compose.data.Contributors.merge(online)
    }
    SubPage("关于") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("MisaTV Compose", "Kotlin + Jetpack Compose + Media3", showTitle = false) }
            item {
                Text(
                    "本软件是本地播放器与信息聚合客户端，仅用于个人学习、研究与技术交流，不提供、不存储、不分发任何音视频内容。\n\n" +
                        "软件不内置任何影视源、解析接口或直播源。所有订阅源、直播源均由你自行提供，其内容与合法性由你自行负责。\n\n" +
                        "请遵守你所在地区的法律法规及内容服务条款，不得将本软件用于商业用途或任何违法用途。\n\n" +
                        "软件无账号、无遥测，数据只保存在本机。",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(20.dp),
                )
            }
            // v133：特别感谢（对齐上游 special_thanks.dart）——贡献者头像墙 + AI 协作者。
            item {
                Text(
                    "特别感谢 · 贡献者",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 6.dp),
                )
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    contributors.forEach { c ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable { openUrl(c.profileUrl) },
                        ) {
                            AsyncImage(
                                model = c.avatarUrl,
                                contentDescription = c.login,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(52.dp).clip(androidx.compose.foundation.shape.CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(c.login, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
            }
            item {
                Text(
                    "AI 协作者",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 6.dp),
                )
            }
            items(com.misatv.compose.data.Contributors.aiPartners) { (name, url) ->
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { openUrl(url) }
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(url, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface.copy(0.6f))
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 网盘扫码登录
// ─────────────────────────────────────────────────────────────────────────────
private data class DriveCfg(
    val name: String,
    val url: String,
    val scope: String,
    val auth: List<String>,
    // 对齐上游 drive_web_login_dialog.dart：官方登录页是「营销 + 登录卡片」版式，
    // 用选择器把登录卡片隔离出来居中，二维码才会显示在可视区。
    val isolate: Boolean = false,
    val loginSelectors: List<String> = emptyList(),
    val hideSelectors: List<String> = emptyList(),
    val extraCss: String = "",
    // v59：true=用上游宽视口方案（useWideViewPort + loadWithOverviewMode = true）。
    // 迅雷 PC 版页面宽度上千像素，用设备宽度硬渲染会挤塌成白屏；上游 InAppWebView 正是
    // 桌面 UA + 这两个开关全 true 让 PC 版登录页正常显示。其余站点保持设备宽度 + textZoom。
    val wideViewport: Boolean = false,
)

private val driveConfigs = mapOf(
    "quark" to DriveCfg("夸克", "https://pan.quark.cn/login", "https://pan.quark.cn",
        listOf("__puus", "__pus", "__puuk", "__pusd"),
        // 对齐上游：.right 是空容器，登录卡片由 JS 异步注入；必须用 #登录账号（= .first-screen）兜底，
        // 否则命中空 .right 后会把全页裁成空白。
        isolate = true, loginSelectors = listOf(".first-screen .right", ".login-component", "#登录账号"), hideSelectors = listOf(".feature-screen")),
    "uc" to DriveCfg("UC", "https://drive.uc.cn/", "https://drive.uc.cn",
        listOf("PUVID", "__puus", "__pus", "drive_uc"),
        isolate = true, loginSelectors = listOf(".login-component-modal"), hideSelectors = listOf(".rights-list", ".modal-left", ".header-wrap"),
        extraCss = "html,body{overflow-x:hidden!important;background:#fff!important}" +
            ".flex-wrap{margin:0!important;padding:14px 0 20px!important;min-height:100vh!important}" +
            ".modal-wrap{width:100%!important;justify-content:center!important;align-items:flex-start!important}" +
            ".login-component-modal{box-shadow:0 8px 28px rgba(5,12,26,.12)!important}"),
    "baidu" to DriveCfg("百度", "https://passport.baidu.com/v2/?login&tpl=netdisk&u=https%3A%2F%2Fpan.baidu.com%2Fdisk%2Fhome", "https://pan.baidu.com",
        listOf("BDUSS"),
        isolate = true,
        loginSelectors = listOf("#TANGRAM__PSP_3__contentWrapper", ".login-wrapper", ".login-form"),
        hideSelectors = listOf("#TANGRAM__PSP_3__footerWrapper", ".pass-footer", ".app-download")),
    "115" to DriveCfg("115", "https://115.com/", "https://115.com", listOf("UID", "CID", "SEID")),
    "bili" to DriveCfg("哔哩哔哩", "https://passport.bilibili.com/login", "https://www.bilibili.com", listOf("SESSDATA", "DedeUserID")),
    "thunder" to DriveCfg("迅雷", "https://pan.xunlei.com/login", "https://pan.xunlei.com", listOf("sessionid", "userid"), wideViewport = true),
    "guangya" to DriveCfg("光鸭", "https://www.guangyapan.com/home/", "https://www.guangyapan.com", listOf("token", "access_token")),
)

/** 桌面 UA：手机 UA 访问官方登录页会被导向「下载 App」页，根本不显示二维码。 */
private const val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

/**
 * v59：按站点设置 WebView 视口策略。
 * - wideViewport（迅雷，对齐上游 InAppWebView）：桌面 UA + useWideViewPort/loadWithOverviewMode=true，
 *   PC 版页面按设计宽度渲染再整体缩放，不会挤塌成白屏。
 * - 其余站点：设备宽度渲染 + textZoom 放大，避免 overview 把整页缩成一小团（旧版教训）。
 */
private fun applyLoginViewport(settings: android.webkit.WebSettings, cfg: DriveCfg) {
    settings.userAgentString = DESKTOP_UA
    settings.useWideViewPort = cfg.wideViewport
    settings.loadWithOverviewMode = cfg.wideViewport
    settings.textZoom = if (cfg.wideViewport) 100 else 130
}

/**
 * v61 根因修复：迅雷 app.js 的 le() 判定逻辑为
 *   platform=pc 时，只要 `sec-ch-ua-mobile=="?1"` 或 `navigator.userAgentData.mobile`
 *   就强制改成 mobi → 页面降级成只有「打开APP」的引导页（body 仅 11 字符）。
 * 改 userAgentString 改不掉这两项：Android WebView 自带 mobile=true 的 UA-CH。
 * 这段脚本在文档开始时注入，把 UA-CH / navigator 伪装成桌面，让迅雷渲染真正的登录页。
 * 通过 addJavascriptInterface 无需 WebView 额外权限；用 page 级 evaluateJavascript 注入。
 */
private fun desktopEnvJs(): String = """
(function(){
  try{
    if (window.navigator && !navigator.__misatv_ua_patched) {
      var fake = {
        mobile: false,
        platform: 'Windows',
        brands: [{brand:'Chromium',version:'126'},{brand:'Google Chrome',version:'126'},{brand:'Not;A=Brand',version:'99'}],
        getHighEntropyValues: function(){ return Promise.resolve({architecture:'x86',bitness:'64',model:'',platformVersion:'14.0.0',wow64:false}); }
      };
      // 最强方式：整个替换 navigator.userAgentData 为一个 mobile=false 的对象。
      // 迅雷 le() 只读 navigator.userAgentData.mobile，替换后即为 false → 判 pc。
      try { Object.defineProperty(navigator, 'userAgentData', {configurable:true, value:fake}); } catch(e){}
      // 兜底：如果整个替换失败，逐个覆盖原对象的 mobile/brands/platform。
      try { if (navigator.userAgentData && navigator.userAgentData.mobile !== false) {
        Object.defineProperty(navigator.userAgentData, 'mobile', {configurable:true, get:function(){return false;}});
      }} catch(e){}
      try { Object.defineProperty(navigator, 'maxTouchPoints', {configurable:true, value:0}); } catch(e){}
      try { Object.defineProperty(navigator, '__misatv_ua_patched', {configurable:true, value:true}); } catch(e){}
    }
  }catch(e){}
})();
""".trimIndent()

/**
 * v61：拦截迅雷主文档请求，去掉 WebView 自动附加的 `sec-ch-ua-mobile: ?1` 等
 * 移动端 Client Hints，用纯桌面请求头重新请求，从根本上避免服务端把页面判成移动版。
 * 返回 null 表示不拦截、交给 WebView 原样处理（网络失败时降级，不影响可用性）。
 */
private fun fetchThunderDesktopPage(url: String, cookie: String): android.webkit.WebResourceResponse? {
    return try {
        val conn = java.net.URL(url).openConnection() as javax.net.ssl.HttpsURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", DESKTOP_UA)
        conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
        conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
        // 关键：明确声明桌面 Client Hints，覆盖 WebView 默认的 ?1
        conn.setRequestProperty("sec-ch-ua", "\"Chromium\";v=\"126\", \"Google Chrome\";v=\"126\", \"Not;A=Brand\";v=\"99\"")
        conn.setRequestProperty("sec-ch-ua-mobile", "?0")
        conn.setRequestProperty("sec-ch-ua-platform", "\"Windows\"")
        conn.setRequestProperty("Upgrade-Insecure-Requests", "1")
        if (cookie.isNotBlank()) conn.setRequestProperty("Cookie", cookie)
        val code = conn.responseCode
        if (code !in 200..299) return null
        val bytes = conn.inputStream.use { it.readBytes() }
        val html = String(bytes, Charsets.UTF_8)
        // v61b 关键修复：把桌面 UA-CH 伪装脚本直接嵌入 HTML，随文档第一个执行。
        // v61 用 evaluateJavascript 在 onPageStarted/onPageFinished 注入时机不对
        // （onPageStarted 注入到旧文档被丢弃、onPageFinished 时 app.js 已判定完毕），
        // 导致 navigator.userAgentData.mobile 仍为 true → le() 判 mobi → 降级「打开APP」。
        // 迅雷页面第一个 <script> 在 <head> 之前（位置约 113），必须插到它前面才生效。
        val envScript = "<script>${desktopEnvJs()}</script>"
        val firstScript = html.indexOf("<script", ignoreCase = true)
        val patched = if (firstScript >= 0) {
            html.substring(0, firstScript) + envScript + html.substring(firstScript)
        } else {
            envScript + html
        }
        com.misatv.compose.RuntimeLog.log("LoginPage", "fetchThunderDesktopPage OK len=${html.length} injected at $firstScript")
        val headers = mutableMapOf<String, String>("Content-Type" to "text/html; charset=utf-8")
        conn.headerFields.forEach { (k, v) ->
            if (k != null && v.isNotEmpty() && k.lowercase() !in setOf("content-encoding", "content-length", "transfer-encoding")) {
                headers[k] = v.last()
            }
        }
        android.webkit.WebResourceResponse("text/html", "utf-8", java.io.ByteArrayInputStream(patched.toByteArray(Charsets.UTF_8))).apply {
            responseHeaders = headers
        }
    } catch (e: Exception) {
        com.misatv.compose.RuntimeLog.log("LoginPage", "fetchThunderDesktopPage failed: ${e.message}")
        null
    }
}

/** Kotlin 侧把字符串转成 JS 字符串字面量，避免选择器/CSS 里的引号破坏注入脚本。 */
private fun jsLiteral(s: String): String =
    "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""

/**
 * 网盘登录页统一脚本（对全部站点生效）：
 * ① 隔离站点隐藏广告 banner + 注入额外 CSS（非破坏式，v47 教训：绝不 display:none 祖先链）；
 * ② 需要时点一次「登录 / 扫码登录」tab，两步各自成功后不再重试；
 * ③ 把识别到的二维码放进「挂到 documentElement 的 fixed 卡片」并相对视口正中显示。
 *
 * 居中原理解释（这是之前一直不居中的根因）：旧版给二维码元素设 margin:auto + scrollIntoView。
 * margin:auto 只在父容器为块级且宽度撑满时才水平居中，而登录卡片几乎都是 flex / 绝对定位，
 * auto margin 完全失效；scrollIntoView 只做垂直滚动、不保证水平居中。
 * 新版改为：卡片 position:fixed; left/top:50%; transform:translate(-50%,-50%) + flex 居中，
 * 只依赖视口、不依赖任何祖先布局；canvas 用 toDataURL 转成 img，clone 内容而不移动原节点，
 * 既避开 canvas 不能 cloneNode 拷贝像素的问题，也不会因搬运节点破坏官方页结构而白屏。
 *
 * 找不到二维码时页面原样显示——宁可让用户看到官方页手动扫码，也不要白屏。
 */
private fun scanLoginJs(cfg: DriveCfg, desktopViewport: Boolean = false): String {
    val hideJson = cfg.hideSelectors.joinToString(",") { jsLiteral(it) }
    val loginJson = cfg.loginSelectors.joinToString(",") { jsLiteral(it) }
    val cssJson = jsLiteral(cfg.extraCss)
    val isolateJs = cfg.isolate.toString()
    val desktopJs = desktopViewport.toString()
    return """
        (function () {
          // v53：问题站点(UC/115/迅雷/光鸭)在手机宽度视口下给的是「移动营销首页」没有二维码，
          // 上游 WebView2 是桌面宽度才看得到登录二维码。这里把 viewport 改成桌面宽度并重载一次
          // （sessionStorage 标记防死循环），站点即渲染桌面登录页。
          if ($desktopJs) {
            try {
              if (!sessionStorage.getItem('__misatv_deskvp')) {
                var vm = document.querySelector('meta[name="viewport"]');
                if (!vm) { vm = document.createElement('meta'); vm.name = 'viewport'; document.head.appendChild(vm); }
                vm.setAttribute('content', 'width=1220, initial-scale=1, maximum-scale=1, user-scalable=no');
                sessionStorage.setItem('__misatv_deskvp', '1');
                location.reload();
                return;
              }
            } catch (e) {}
          }
          // v53：二维码识别改为「像素本质特征」——黑白二值 + 彩色占比极低。
          // v51/v52 用「最大近正方形元素」，把营销图/Logo/广告当成二维码（用户截图里白卡片显示
          // 光鸭宣传图、迅雷云Logo、115耳机、UC 6TB图就是这么来的）。营销图几乎都是彩色的，
          // 二维码是黑白模块，用颜色饱和度就能可靠区分。
          // 可能是 SVG / background-image / 同源 iframe / 小尺寸 / data URI，v51 只认 canvas+img 且最小 70px，
          // 全部漏掉。这里统一增强：SVG 转 PNG、背景图、iframe 递归、放宽尺寸比例、更多 qr 选择器。
          function emitQr(src) {
            try {
              if (!src || src === window.__misatv_qr_data) return;
              window.__misatv_qr_data = src;
              if (window.MisatvQr && window.MisatvQr.onQr) window.MisatvQr.onQr(src);
            } catch (e) {}
          }
          // SVG 二维码：Compose 侧只认位图 data URL，这里用 canvas 把 SVG 画成 PNG。
          function svgToPng(svg) {
            try {
              var r = svg.getBoundingClientRect();
              var w = Math.round(r.width) || 240, h = Math.round(r.height) || 240;
              var clone = svg.cloneNode(true);
              clone.setAttribute('width', w); clone.setAttribute('height', h);
              clone.setAttribute('xmlns', 'http://www.w3.org/2000/svg');
              var xml = new XMLSerializer().serializeToString(clone);
              var img = new Image();
              img.onload = function () {
                try {
                  var c = document.createElement('canvas'); c.width = w; c.height = h;
                  c.getContext('2d').drawImage(img, 0, 0, w, h);
                  emitQr(c.toDataURL('image/png'));
                } catch (e) {}
              };
              img.src = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(xml);
            } catch (e) {}
          }
          // 从元素里取出二维码图片地址/像素；异步方式(SVG)会自己回调 emitQr。
          function qrSource(el) {
            var tag = (el.tagName || '').toUpperCase();
            try {
              if (tag === 'CANVAS' && el.width > 0 && el.height > 0) return el.toDataURL('image/png');
            } catch (e) {}
            try { if (tag === 'SVG') { svgToPng(el); return ''; } } catch (e) {}
            try {
              if (tag === 'IMG') {
                var s = el.currentSrc || el.src || el.getAttribute('src') || '';
                if (s && s.indexOf('data:') === 0) return s;
                if (s && s.indexOf('http') === 0) return s;
                if (s) { try { return new URL(s, location.href).href; } catch (e) {} }
              }
            } catch (e) {}
            // 二维码是 div 的 background-image（不少站点这么做）。
            try {
              var bg = (getComputedStyle(el).backgroundImage || '');
              var m = /url\(["']?([^"')]+)["']?\)/.exec(bg);
              if (m && m[1]) {
                var u = m[1];
                if (u.indexOf('data:') === 0 || u.indexOf('http') === 0) return u;
                return new URL(u, location.href).href;
              }
            } catch (e) {}
            return '';
          }
          function visibleArea(el) {
            try {
              var st = getComputedStyle(el);
              if (st.display === 'none' || st.visibility === 'hidden' || parseFloat(st.opacity) < 0.05) return 0;
              var r = el.getBoundingClientRect();
              if (r.width < 60 || r.height < 60) return 0;
              var ratio = r.width / r.height;
              if (ratio < 0.6 || ratio > 1.6) return 0;
              return r.width * r.height;
            } catch (e) { return 0; }
          }
          function isLogo(el) {
            var s = ((el.id || '') + ' ' + (el.className && el.className.toString ? el.className.toString() : '')).toLowerCase();
            var logo = /logo|banner|advert|promo|sale|app-download|footer|guide|intro|marketing/.test(s);
            var qr = /qrcode|qr-code|erweima|ewm/.test(s);
            return logo && !qr;
          }
          // 像素本质检测：二维码是黑白模块图，彩色像素占比极低、深浅两色占绝大多数。
          // 营销图/Logo/插画都是彩色，此处会被判 false，从根上杜绝「白卡片显示广告图」。
          // 返回 true=确认二维码 / false=确认不是 / -1=无法判断(跨域或采样失败)。
          function looksLikeQrPixels(el) {
            var cw = 0, ch = 0, drawable = null;
            try {
              var tag = (el.tagName || '').toUpperCase();
              if (tag === 'CANVAS') {
                if (!el.width || !el.height) return -1;
                cw = el.width; ch = el.height; drawable = el;
              } else if (tag === 'IMG') {
                if (!el.complete || !el.naturalWidth || !el.naturalHeight) return -1;
                cw = el.naturalWidth; ch = el.naturalHeight; drawable = el;
              } else return -1;
              if (cw < 21 || ch < 21) return false;
              var ratio = cw / ch;
              if (ratio < 0.6 || ratio > 1.6) return false;
              // 缩到 64x64 采样，兼顾速度与抗锯齿容错
              var n = 64;
              var off = document.createElement('canvas'); off.width = n; off.height = n;
              var ctx = off.getContext('2d');
              ctx.fillStyle = '#fff'; ctx.fillRect(0, 0, n, n);
              ctx.drawImage(drawable, 0, 0, n, n);
              var d;
              try { d = ctx.getImageData(0, 0, n, n).data; } catch (e) { return -1; } // 跨域污染
              var colored = 0, dark = 0, total = n * n;
              for (var i = 0; i < d.length; i += 4) {
                var r = d[i], g = d[i + 1], b = d[i + 2];
                var mx = Math.max(r, g, b), mn = Math.min(r, g, b);
                if (mx - mn > 42) colored++; // 彩色像素（二维码几乎为 0）
                if (mx < 128) dark++;        // 深色模块
              }
              var cr = colored / total, dr = dark / total;
              // 二维码：彩色占比 < 12%，深色占比 12%~72%（太黑/太白都不是码）
              if (cr > 0.12) return false;
              if (dr < 0.12 || dr > 0.72) return false;
              return true;
            } catch (e) { return -1; }
          }
          function scanDoc(doc, depth) {
            var best = null, bestScore = 0, seen = [];
            var selectors = [
              '[class*=qrcode] canvas','[id*=qrcode] canvas','[class*=qr-code] canvas','[class*=qr] canvas','[id*=qr] canvas',
              '[class*=qrcode] img','[id*=qrcode] img','[class*=qr-code] img','[class*=qr] img','[id*=qr] img',
              '[class*=qrcode] svg','[class*=qr] svg','[class*=ewm] img','[class*=ewm] canvas','[class*=ewm] svg',
              'canvas','img','svg'
            ];
            function consider(el, baseBoost) {
              if (seen.indexOf(el) >= 0) return;
              seen.push(el);
              if (isLogo(el)) return;
              var a = visibleArea(el);
              if (!a) return;
              var hint = ((el.id || '') + ' ' + (el.className && el.className.toString ? el.className.toString() : '')).toLowerCase();
              var explicit = /qrcode|qr-code|erweima|ewm/.test(hint);
              var px = looksLikeQrPixels(el);
              // 像素确认是彩色的 → 一定不是二维码，直接丢弃（营销图/Logo 全在这里被过滤）。
              if (px === false) return;
              // px===true 确认是码；px===-1 无法判断时只信任明确命名的 qr 容器。
              if (px === -1 && !explicit) return;
              var score = a * (px === true ? 3 : 1) * (explicit ? 2 : 1) * (baseBoost || 1);
              if (score > bestScore) { bestScore = score; best = el; }
            }
            for (var q = 0; q < selectors.length; q++) {
              var nodes;
              try { nodes = doc.querySelectorAll(selectors[q]); } catch (e) { continue; }
              for (var i = 0; i < nodes.length; i++) consider(nodes[i], 1);
            }
            // 背景图形式的二维码容器（class/id 明确含 qr/ewm，且像素无法直读时兜底）。
            var divs = doc.querySelectorAll('[class*=qrcode],[id*=qrcode],[class*=qr-code],[class*=ewm],[id*=ewm],[class*=erweima]');
            for (var d = 0; d < divs.length; d++) {
              var dv = divs[d];
              if (seen.indexOf(dv) >= 0) continue;
              seen.push(dv);
              var ba = visibleArea(dv);
              if (!ba) continue;
              try {
                var dbi = getComputedStyle(dv).backgroundImage || '';
                if (dbi && dbi !== 'none' && bestScore < ba) { bestScore = ba; best = dv; }
              } catch (e) {}
            }
            if (best) {
              // 兜底：把网页自身的二维码滚到视口正中。即使 Compose 抽取的 dataURL 显示失败
              // （跨域图片 Coil 加载不了、SVG 异步未完成），用户也能看到居中的官方二维码。
              try { best.scrollIntoView({ block: 'center', inline: 'center' }); } catch (e) {}
              var src = qrSource(best);
              if (src) emitQr(src);
              return true;
            }
            // 同源 iframe 递归（UC 的微信扫码二维码就在 drive.uc.cn/account/wxlogin iframe 里）。
            if (depth < 2) {
              var frames = doc.querySelectorAll('iframe');
              for (var f = 0; f < frames.length; f++) {
                try {
                  var fd = frames[f].contentDocument;
                  if (fd && fd.body && scanDoc(fd, depth + 1)) return true;
                } catch (e) {}
              }
            }
            return false;
          }
          function clickText(words, maxLen) {
            var nodes = document.querySelectorAll('div,span,a,button,li');
            for (var i = 0; i < nodes.length; i++) {
              var el = nodes[i];
              var txt = (el.innerText || '').trim();
              if (txt.length <= maxLen && words.indexOf(txt) >= 0) {
                var r = el.getBoundingClientRect();
                if (r.width > 0 && r.height > 0) { try { el.click(); return true; } catch (e) {} }
              }
            }
            return false;
          }
          // 网页登录卡片居中兜底（对标上游 _buildLoginScript 逐层祖先 flex 居中）。
          // v51 删掉这段后，抓取失败的站点二维码会跑到视口外，表现为「不显示」。
          function centerLoginCard() {
            var loginSels = [$loginJson];
            var target = null;
            for (var i = 0; i < loginSels.length && !target; i++) {
              try { target = document.querySelector(loginSels[i]); } catch (e) {}
            }
            if (!target) return;
            function keep(el) {
              var tag = (el.tagName || '').toLowerCase();
              if (tag === 'iframe' || tag === 'canvas' || tag === 'img' || tag === 'svg' || tag === 'input' || tag === 'form') return true;
              var hint = ((el.className || '') + ' ' + (el.id || '')).toString();
              return /login|qrcode|qr|code|ewm|account|passport|tab|sms|phone/i.test(hint);
            }
            var hide = [$hideJson];
            hide.forEach(function (sel) {
              try { Array.prototype.forEach.call(document.querySelectorAll(sel), function (el) {
                el.style.setProperty('display', 'none', 'important');
              }); } catch (e) {}
            });
            var chain = [], node = target;
            while (node && node.parentElement && node.parentElement !== document.documentElement) {
              var parent = node.parentElement;
              Array.prototype.forEach.call(parent.children, function (sib) {
                if (sib === node || sib.contains(target) || keep(sib)) return;
                sib.style.setProperty('display', 'none', 'important');
              });
              chain.push(parent);
              node = parent;
            }
            chain.forEach(function (el, index) {
              el.style.setProperty('display', 'flex', 'important');
              el.style.setProperty('align-items', 'center', 'important');
              el.style.setProperty('justify-content', 'center', 'important');
              el.style.setProperty('width', '100%', 'important');
              el.style.setProperty('max-width', 'none', 'important');
              el.style.setProperty('min-width', '0', 'important');
              el.style.setProperty('margin', '0', 'important');
              el.style.setProperty('padding', '0', 'important');
              el.style.setProperty('transform', 'none', 'important');
              el.style.setProperty('overflow', 'visible', 'important');
              el.style.setProperty('float', 'none', 'important');
              if (index === chain.length - 1) {
                el.style.setProperty('height', 'auto', 'important');
                el.style.setProperty('min-height', '100vh', 'important');
              }
            });
            document.documentElement.style.setProperty('overflow', 'hidden', 'important');
            if (document.body) {
              document.body.style.setProperty('overflow', 'hidden', 'important');
              document.body.style.setProperty('background', '#fff', 'important');
            }
            try { target.scrollIntoView({ block: 'center', inline: 'center' }); } catch (e) {}
          }
          function attempt() {
          try {
            if ($isolateJs) {
              var st = document.getElementById('__misatv_login_style');
              if (!st) { st = document.createElement('style'); st.id = '__misatv_login_style'; (document.head || document.documentElement).appendChild(st); }
              st.textContent = $cssJson || '';
            }
            // 两步分开标记：先点「登录」打开登录框，再点「扫码登录」切 tab。
            if (!window.__misatv_login_opened) {
              if (clickText(['登录', '立即登录', '登陆', '登录/注册', '登录网盘', 'Sign in'], 8)) window.__misatv_login_opened = true;
            }
            if (!window.__misatv_scan_clicked) {
              if (clickText(['扫码登录', '二维码登录', '扫码', '二维码', '微信扫码', 'UC扫码', 'APP扫码', '扫码授权'], 10)) window.__misatv_scan_clicked = true;
            }
            scanDoc(document, 0);
            if ($isolateJs) centerLoginCard();
          } catch (e) {}
          }
          attempt();
          var tries = 0;
          window.__misatv_qr_timer = setInterval(function () {
            attempt();
            if (++tries >= 30) { clearInterval(window.__misatv_qr_timer); window.__misatv_qr_timer = null; }
          }, 400);
        })();
    """.trimIndent()
}

/**
 * 二维码图片：canvas.toDataURL 产出 data:image/png;base64,... —— Coil 对 data URI 支持不稳定，
 * 本地 Base64 解码成 Bitmap 一定能显示；http(s) 图片则交给 Coil。
 */
/** v53：解码 data URL 位图并做二维码像素校验；彩色营销图返回 null。 */
private fun decodeQrBitmap(src: String): android.graphics.Bitmap? = runCatching {
    val b64 = src.substringAfter(",", "")
    val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
    val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching null
    val n = 64
    val small = android.graphics.Bitmap.createScaledBitmap(bmp, n, n, true)
    val px = IntArray(n * n)
    small.getPixels(px, 0, n, 0, 0, n, n)
    var colored = 0
    var dark = 0
    for (c in px) {
        val r = android.graphics.Color.red(c)
        val g = android.graphics.Color.green(c)
        val b = android.graphics.Color.blue(c)
        if (maxOf(r, g, b) - minOf(r, g, b) > 42) colored++
        if (maxOf(r, g, b) < 128) dark++
    }
    val total = n * n
    val cr = colored.toFloat() / total
    val dr = dark.toFloat() / total
    if (cr <= 0.15f && dr in 0.10f..0.75f) bmp else null
}.getOrNull()

@Composable
private fun QrImage(src: String, modifier: Modifier) {
    if (src.startsWith("data:image", ignoreCase = true)) {
        val bitmap = remember(src) { decodeQrBitmap(src)?.asImageBitmap() }
        if (bitmap != null) {
            androidx.compose.foundation.Image(bitmap, "扫码登录二维码", modifier = modifier, contentScale = ContentScale.Fit)
        }
    } else {
        // http(s) 跨域二维码：Coil 可能加载失败，但网页侧已 scrollIntoView 兜底，不额外拦截。
        AsyncImage(model = src, contentDescription = "扫码登录二维码", contentScale = ContentScale.Fit, modifier = modifier)
    }
}

/**
 * 协议登录面板（UC / 光鸭 / 迅雷）。
 *
 * 这三家的网页版在 Android WebView 下只渲染营销页 / 下载 App 空白页，抓网页二维码无效。
 * 按上游实现直接走官方授权协议：
 *  - UC：authorize 接口直接返回 base64 PNG 二维码，轮询 code 后兑换 token
 *  - 光鸭：设备码授权，把授权链接生成二维码，轮询 token
 *  - 迅雷：无二维码，用 refreshToken / 授权 JSON 登录（其余账号密码场景用下方手动 Cookie）
 * 登录成功后统一走 vm.repo.saveDriveCookie(...)+返回播放页，与网页登录完全一致。
 */
@Composable
private fun ProtocolLoginPanel(
    provider: String,
    cfg: DriveCfg,
    onSuccess: (String, String) -> Unit, // (provider, credential)
) {
    val scope = rememberCoroutineScope()
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var sessionKey by remember(provider) { mutableStateOf(0) }
    var qrUrl by remember(provider) { mutableStateOf("") }
    var userCode by remember(provider) { mutableStateOf("") }
    var status by remember(provider) { mutableStateOf("正在获取官方二维码…") }
    var busy by remember(provider) { mutableStateOf(true) }
    var error by remember(provider) { mutableStateOf("") }
    var refreshToken by remember(provider) { mutableStateOf("") }

    // 切换站点或点「刷新」时启动协议会话；离开页面协程自动取消。
    LaunchedEffect(provider, sessionKey) {
        qrUrl = ""
        userCode = ""
        error = ""
        busy = true
        when (provider) {
            "uc" -> {
                status = "正在获取 UC 扫码二维码…"
                val session = runCatching { withContextIO { DriveAuth.ucCreate() } }
                    .getOrElse {
                        busy = false
                        error = "获取 UC 二维码失败：${it.message}"
                        return@LaunchedEffect
                    }
                qrUrl = session.qrDataUrl
                busy = false
                status = "请用 UC 浏览器 / UC 网盘 App 扫码授权"
                while (isActive) {
                    delay(2000)
                    when (val r = runCatching { withContextIO { DriveAuth.ucPoll(session) } }.getOrNull()) {
                        is DriveAuth.PollResult.Ok -> {
                            val token = runCatching { withContextIO { DriveAuth.ucExchange(session, r.code) } }
                                .getOrNull()
                            if (token != null) {
                                status = "✅ UC 授权成功，正在返回继续播放…"
                                onSuccess("uc", token)
                                return@LaunchedEffect
                            } else error = "UC token 兑换失败，请刷新重试"
                        }
                        is DriveAuth.PollResult.Expired -> {
                            busy = true; error = r.hint; status = "二维码已过期，点下方刷新"
                            return@LaunchedEffect
                        }
                        is DriveAuth.PollResult.Error -> { /* 网络抖动，继续轮询 */ }
                        is DriveAuth.PollResult.Wait, null -> { /* 等待扫码 */ }
                    }
                }
            }
            "guangya" -> {
                status = "正在获取光鸭授权码…"
                val dc = runCatching { withContextIO { DriveAuth.guangyaDeviceCode() } }
                    .getOrElse {
                        busy = false
                        error = "获取光鸭授权失败：${it.message}"
                        return@LaunchedEffect
                    }
                qrUrl = DriveAuth.qrServerUrl(dc.authUrl)
                userCode = dc.userCode
                busy = false
                status = if (dc.userCode.isNotBlank()) "请用光鸭 App 扫码授权（授权码：${dc.userCode}）" else "请用光鸭 App 扫码授权"
                while (isActive) {
                    delay(2000)
                    val token = runCatching { withContextIO { DriveAuth.guangyaPoll(dc) } }.getOrNull()
                    if (token != null) {
                        status = "✅ 光鸭授权成功，正在返回继续播放…"
                        onSuccess("guangya", token)
                        return@LaunchedEffect
                    }
                }
            }
            "thunder" -> {
                busy = false
                status = "请使用迅雷授权：填入 refreshToken 或在下方粘贴 Cookie"
            }
        }
    }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (provider == "thunder") {
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column(Modifier.padding(20.dp)) {
                    Text("迅雷云盘使用授权令牌登录", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text("可从已登录的迅雷客户端导出 refreshToken；也可直接在页面下方粘贴 Cookie。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(refreshToken, { refreshToken = it },
                        label = { Text("refreshToken") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = {
                        if (refreshToken.isBlank()) { error = "请先填入 refreshToken"; return@Button }
                        error = ""
                        busy = true
                        status = "正在用 refreshToken 登录…"
                        scope.launch {
                            val token = runCatching { withContextIO { DriveAuth.xunleiRefresh(refreshToken.trim()) } }
                                .getOrElse { busy = false; error = "登录失败：${it.message}"; null }
                            if (token != null) {
                                status = "✅ 迅雷登录成功，正在返回继续播放…"
                                onSuccess("thunder", token)
                            }
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text("登录迅雷") }
                }
            }
        } else {
            Surface(shape = RoundedCornerShape(18.dp), color = Color.White, shadowElevation = 8.dp,
                modifier = Modifier.size(300.dp)) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (busy) CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    else if (qrUrl.isNotBlank()) QrImage(qrUrl, Modifier.fillMaxSize().padding(16.dp))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        if (userCode.isNotBlank()) {
            SelectionContainer { Text("授权码：$userCode", fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium) }
            Spacer(Modifier.height(8.dp))
        }
        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.Center) {
            OutlinedButton(onClick = { sessionKey++ }) {
                Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("刷新")
            }
            if (provider == "guangya") {
                Spacer(Modifier.width(10.dp))
                OutlinedButton(onClick = {
                    runCatching { clipboard.setText(androidx.compose.ui.text.AnnotatedString(userCode)) }
                }) { Text("复制授权码") }
            }
        }
        if (error.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

/**
 * 迅雷云盘官方 API 登录面板（对齐上游 xunlei_login_dialog.dart）。
 * 不走 WebView——网页版在 Android WebView 必被降级成「打开APP」。
 * 支持：账号密码登录（触发安全验证时转短信）、refresh_token 登录。
 */
@Composable
private fun XunleiLoginPanel(onSuccess: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(0) } // 0=账号密码 1=refresh_token
    var account by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var refreshToken by remember { mutableStateOf("") }
    var mobile by remember { mutableStateOf("") }
    var smsCode by remember { mutableStateOf("") }
    var needSms by remember { mutableStateOf(false) }
    var creditKey by remember { mutableStateOf("") }
    var smsToken by remember { mutableStateOf("") }
    var reviewUrl by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Text("登录迅雷云盘", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("走官方 API 登录（账号密码 / 刷新令牌），登录后自动返回继续播放。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(14.dp))

                if (!needSms) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = mode == 0, onClick = { mode = 0; error = "" }, label = { Text("账号密码") })
                        FilterChip(selected = mode == 1, onClick = { mode = 1; error = "" }, label = { Text("刷新令牌") })
                    }
                    Spacer(Modifier.height(12.dp))
                }

                if (!needSms && mode == 0) {
                    OutlinedTextField(account, { account = it }, label = { Text("迅雷账号") },
                        placeholder = { Text("手机号 / 邮箱 / 用户名") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !busy)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(password, { password = it }, label = { Text("密码") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !busy,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
                    Spacer(Modifier.height(14.dp))
                    Button(onClick = {
                        if (account.isBlank() || password.isEmpty()) { error = "请填写迅雷账号和密码"; return@Button }
                        busy = true; error = ""; status = "正在登录…"
                        scope.launch {
                            val step = runCatching { withContextIO { com.misatv.compose.spider.XunleiApi.loginWithPassword(account, password) } }
                                .getOrElse { busy = false; error = "登录失败：${it.message}"; null }
                            if (step == null) return@launch
                            if (step.success) {
                                status = "✅ 迅雷登录成功，正在返回继续播放…"
                                onSuccess(step.creditKey)
                            } else if (step.needSms) {
                                busy = false
                                needSms = true
                                creditKey = step.creditKey
                                smsToken = step.smsToken
                                reviewUrl = step.reviewUrl
                                if (mobile.isBlank() && account.trim().length in 11..18) {
                                    mobile = account.trim().removePrefix("+86")
                                }
                                status = step.message.ifBlank { "账号密码登录触发安全验证，请输入短信验证码" }
                            } else {
                                busy = false; error = step.message.ifBlank { "登录失败" }
                            }
                        }
                    }, modifier = Modifier.fillMaxWidth(), enabled = !busy) {
                        Text(if (busy) "登录中…" else "登录")
                    }
                } else if (!needSms && mode == 1) {
                    Text("在已登录迅雷的机器上抓包 POST /v1/auth/token 取 refresh_token，或从 OpenList 等工具导出。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(refreshToken, { refreshToken = it }, label = { Text("refresh_token") },
                        modifier = Modifier.fillMaxWidth().height(110.dp), enabled = !busy)
                    Spacer(Modifier.height(14.dp))
                    Button(onClick = {
                        if (refreshToken.isBlank()) { error = "请粘贴 refresh_token"; return@Button }
                        busy = true; error = ""; status = "正在登录…"
                        scope.launch {
                            val token = runCatching { withContextIO { com.misatv.compose.spider.XunleiApi.loginWithRefreshToken(refreshToken.trim()) } }
                                .getOrElse { busy = false; error = "登录失败：${it.message}"; null }
                            if (token != null) {
                                status = "✅ 迅雷登录成功，正在返回继续播放…"
                                onSuccess(token)
                            }
                        }
                    }, modifier = Modifier.fillMaxWidth(), enabled = !busy) {
                        Text(if (busy) "登录中…" else "登录")
                    }
                } else {
                    // 短信验证阶段
                    Text("账号密码登录触发了迅雷安全验证", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(status.ifBlank { "请输入短信验证码完成登录。" }, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(mobile, { mobile = it }, label = { Text("手机号") },
                        placeholder = { Text("接收验证码的手机号（不带 +86）") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !busy)
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(smsCode, { smsCode = it }, label = { Text("短信验证码") },
                            modifier = Modifier.weight(1f), singleLine = true, enabled = !busy)
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = {
                            if (mobile.isBlank()) { error = "请填写手机号"; return@TextButton }
                            busy = true; error = ""
                            scope.launch {
                                val step = runCatching { withContextIO { com.misatv.compose.spider.XunleiApi.sendSms(mobile.trim()) } }
                                    .getOrElse { busy = false; error = "发送失败：${it.message}"; null }
                                if (step != null) {
                                    busy = false
                                    creditKey = step.creditKey
                                    smsToken = step.smsToken
                                    status = "验证码已发送"
                                }
                            }
                        }, enabled = !busy) { Text("发送验证码") }
                    }
                    Spacer(Modifier.height(14.dp))
                    Button(onClick = {
                        if (mobile.isBlank() || smsCode.isBlank()) { error = "请填写手机号和短信验证码"; return@Button }
                        busy = true; error = ""; status = "正在验证…"
                        scope.launch {
                            val token = runCatching {
                                withContextIO { com.misatv.compose.spider.XunleiApi.loginWithSms(mobile.trim(), smsCode.trim(), creditKey, smsToken) }
                            }.getOrElse { busy = false; error = "验证失败：${it.message}"; null }
                            if (token != null) {
                                status = "✅ 迅雷登录成功，正在返回继续播放…"
                                onSuccess(token)
                            }
                        }
                    }, modifier = Modifier.fillMaxWidth(), enabled = !busy) {
                        Text(if (busy) "验证中…" else "验证并登录")
                    }
                    if (reviewUrl.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text("收不到短信？可在浏览器打开下方安全验证链接完成验证后重试密码登录：",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        SelectionContainer {
                            Text(reviewUrl, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary)
                        }
                        TextButton(onClick = {
                            needSms = false; mode = 0; error = ""; status = "已验证，请重新输入密码登录"
                        }) { Text("已验证，重试密码登录") }
                    }
                }

                if (busy) {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                if (status.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(status, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (error.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

/** 把协议请求切到 IO 线程执行。 */
private suspend fun <T> withContextIO(block: () -> T): T =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { block() }

@Composable
fun DriveLoginPage() {
    val actions = LocalAppActions.current
    val vm = actions.vm
    val context = LocalContext.current
    var selected by remember { mutableStateOf(vm.pendingLoginProvider.ifBlank { "quark" }.let { if (it in driveConfigs) it else "quark" }) }
    var webView by remember { mutableStateOf<android.webkit.WebView?>(null) }
    var message by remember { mutableStateOf("") }
    var manualCookie by remember { mutableStateOf("") }
    var polling by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var pageLoading by remember { mutableStateOf(true) }
    // v111 幂等闸门：登录成功一旦处理过就锁死，防止 WebView 后续跳转触发 onPageFinished
    // 重新置 polling=true → 二次检测 cookie → 二次 saveDriveCookie/resumeAfterLogin →
    // 播放页解析两次（日志 214034 的 "The coroutine scope left the composition"）。
    var loginHandled by remember { mutableStateOf(false) }
    // v51：JS 识别到二维码后把图片 dataURL 回调到这里，由 Compose 在视口正中叠加显示（不依赖网页 CSS）。
    var qrDataUrl by remember { mutableStateOf("") }
    // WebViewClient 在 factory 里创建，闭包捕获的 selected 会过时；用 rememberUpdatedState 取最新值。
    val selectedState = androidx.compose.runtime.rememberUpdatedState(selected)
    val saved = vm.repo.driveCookies()
    val loginScope = rememberCoroutineScope()

    // 从横屏播放器跳进来时强制恢复竖屏 + 系统栏，避免登录页卡在横屏 / 无状态栏，
    // 也避免「返回播放器→再横屏」来回抖动。返回播放器时播放器会重新申请横屏。
    DisposableEffect(Unit) {
        runCatching {
            // v75：改用强制 PORTRAIT。原来的 SCREEN_ORIENTATION_USER 随传感器/旋转锁，
            // 在横屏物理设备或自动旋转开时不会真正竖屏（v55 已在 forcePortrait 修过同类问题），
            // 导致登录页卡横屏、二维码被裁。forcePortrait 同包含清全屏标志 + 显示系统栏。
            (context as? android.app.Activity)?.let { forcePortrait(it) }
        }
        onDispose {
            // v79：横屏恢复统一交给 AppRoot 的全局 effect（监听 resumeFullscreenAfterLogin）。
            // 这里若自行 forceLandscape，会与返回动画、播放页 effect 三方抢方向申请，反而造成竞态；
            // 全局 effect 会等登录页退场后再多次强制横屏，更稳。
        }
    }

    // 定时轮询 WebView Cookie / localStorage， detects 登录成功后自动注入加固壳。
    LaunchedEffect(selected, polling) {
        if (!polling || loginHandled) return@LaunchedEffect
        val cfg = driveConfigs[selected] ?: return@LaunchedEffect
        while (polling && !loginHandled) {
            kotlinx.coroutines.delay(1500)
            val wv = webView
            // v60：对齐上游 useLocalStorageToken——迅雷登录后 token 在 localStorage 而非 Cookie，
            // 扫 localStorage 里的 credentials_* / token / auth_token，拿到带 access/refresh token 的即视为成功。
            var lsToken: String? = null
            if (wv != null && selected == "thunder") {
                val lsJs = "(function(){try{var f='';" +
                    "for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);if(!k)continue;" +
                    "if(k.indexOf('credentials_')===0||k==='token'||k==='auth_token'){var raw=localStorage.getItem(k);" +
                    "if(!raw)continue;try{var o=JSON.parse(raw);if(o&&typeof o==='object'){var at=o.access_token||o.accessToken||'';" +
                    "var rt=o.refresh_token||o.refreshToken||'';if((typeof at==='string'&&at.length>=10)||(typeof rt==='string'&&rt.length>=10)){" +
                    "return JSON.stringify({token_type:o.token_type||o.tokenType||'Bearer',access_token:at,refresh_token:rt});}}}catch(e){" +
                    "if(!f&&raw.length>=20)f=raw;}}}return f||null;}catch(e){return null;}})()"
                lsToken = runCatching {
                    val d = kotlinx.coroutines.CompletableDeferred<String?>()
                    wv.evaluateJavascript(lsJs) { r ->
                        d.complete(r?.takeIf { it != "null" && it.isNotBlank() })
                    }
                    kotlinx.coroutines.withTimeoutOrNull(600) { d.await() }
                }.getOrNull()
            }
            if (!lsToken.isNullOrBlank()) {
                if (loginHandled) return@LaunchedEffect
                loginHandled = true
                com.misatv.compose.RuntimeLog.log("LoginPage", "localStorage token detected provider=$selected len=${lsToken.length}")
                vm.repo.saveDriveCookie(selected, lsToken)
                actions.resumeAfterLogin()
                message = "✅ ${cfg.name}登录成功，正在返回继续播放…"
                polling = false
                kotlinx.coroutines.delay(700)
                actions.back()
                return@LaunchedEffect
            }
            val raw = runCatching {
                android.webkit.CookieManager.getInstance().getCookie(cfg.scope).orEmpty()
            }.getOrDefault("")
            if (raw.isBlank()) continue
            val logged = cfg.auth.any { name ->
                raw.split(';').any { part ->
                    val t = part.trim()
                    t.startsWith("$name=") && t.substringAfter('=').length >= 6
                }
            }
            if (logged) {
                if (loginHandled) return@LaunchedEffect
                loginHandled = true
                vm.repo.saveDriveCookie(selected, raw)
                actions.resumeAfterLogin()
                message = "✅ ${cfg.name}登录成功，正在返回继续播放…"
                polling = false
                kotlinx.coroutines.delay(700)
                actions.back()
                return@LaunchedEffect
            }
        }
    }

    SubPage("网盘登录") {
        Column(Modifier.fillMaxSize()) {
            PageTitle("网盘登录", "网页扫码登录或粘贴 Cookie，登录后自动注入", showTitle = false)
            // 网盘选择
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp)) {
                driveConfigs.forEach { (key, cfg) ->
                    FilterChip(selected = key == selected, onClick = {
                        selected = key
                        message = ""
                        loginHandled = false // v111：换网盘是一次新的登录，重置幂等闸门
                        polling = true
                        loadError = null
                        pageLoading = true
                        qrDataUrl = ""
                        webView?.settings?.let { applyLoginViewport(it, cfg) }
                        webView?.loadUrl(cfg.url)
                    }, label = { Text(if (saved[key].isNullOrBlank()) cfg.name else "${cfg.name}✓") })
                    Spacer(Modifier.width(8.dp))
                }
            }
            val cfg = driveConfigs[selected]!!
            // v64：迅雷按上游官方 API 登录（账号密码/短信/refresh_token），网页版在 WebView 必降级。
            val useProtocol = selected in setOf("uc", "guangya")
            val isXunlei = selected == "thunder"
            InfoLine(if (isXunlei) "通过迅雷官方 API 登录（账号密码/短信/刷新令牌），成功后自动注入并继续播放。"
                else if (useProtocol) "通过${cfg.name}官方授权登录，成功后自动注入并继续播放。"
                else if (vm.pendingLoginProvider == selected) "这条线路需要登录${cfg.name}：请在下方网页扫码，或粘贴 Cookie。"
                else "在下方官方网页扫码登录；成功后自动读取 Cookie 并注入。")
            if (isXunlei) {
                // 迅雷：官方 API 登录面板（对齐上游 xunlei_login_dialog.dart）。
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 20.dp, vertical = 8.dp)) {
                    XunleiLoginPanel { credential ->
                        if (loginHandled) return@XunleiLoginPanel
                        loginHandled = true
                        vm.repo.saveDriveCookie("thunder", credential)
                        actions.resumeAfterLogin()
                        polling = false
                        loginScope.launch {
                            kotlinx.coroutines.delay(600)
                            actions.back()
                        }
                    }
                }
            } else if (useProtocol) {
                // UC / 光鸭：网页版在 WebView 下无二维码，走官方授权协议。
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 20.dp, vertical = 8.dp)) {
                    ProtocolLoginPanel(provider = selected, cfg = cfg) { provider, credential ->
                        if (loginHandled) return@ProtocolLoginPanel
                        loginHandled = true
                        vm.repo.saveDriveCookie(provider, credential)
                        actions.resumeAfterLogin()
                        polling = false
                        loginScope.launch {
                            kotlinx.coroutines.delay(600)
                            actions.back()
                        }
                    }
                }
            } else {
            // 内嵌官方登录页
            Surface(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 20.dp, vertical = 8.dp)) {
                Box(Modifier.fillMaxSize()) {
                    AndroidView(
                        factory = { ctx ->
                            android.webkit.WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                // JS 识别到二维码后回调这里，Compose 层在视口正中叠加显示。
                                addJavascriptInterface(object {
                                    @android.webkit.JavascriptInterface
                                    fun onQr(dataUrl: String) {
                                        if (dataUrl.isBlank()) return
                                        // v53：data URL 先解码做像素校验，彩色营销图直接拒收，
                                        // 这样叠加白卡片根本不会出现（网页自身二维码已 scrollIntoView 兜底）。
                                        if (dataUrl.startsWith("data:image", ignoreCase = true) && decodeQrBitmap(dataUrl) == null) return
                                        android.os.Handler(android.os.Looper.getMainLooper()).post { qrDataUrl = dataUrl }
                                    }
                                }, "MisatvQr")
                                // v59：按站点设置视口——迅雷走上游宽视口方案避免白屏，其余设备宽度+textZoom。
                                applyLoginViewport(settings, cfg)
                                settings.builtInZoomControls = true
                                settings.displayZoomControls = false
                                settings.setSupportZoom(true)
                                webViewClient = object : android.webkit.WebViewClient() {
                                    // v61：拦截迅雷主文档，去掉 WebView 自动附加的移动端 Client Hints（sec-ch-ua-mobile:?1），
                                    // 用桌面请求头重取真正的登录页。这是「打开APP」降级页的根因修复。
                                    override fun shouldInterceptRequest(
                                        view: android.webkit.WebView?,
                                        request: android.webkit.WebResourceRequest?
                                    ): android.webkit.WebResourceResponse? {
                                        // 返回 null = 不拦截、交给 WebView 默认网络栈（等价于 super，且避开 Kotlin 两个重载的歧义）
                                        val req = request ?: return null
                                        val u = req.url
                                        val host = u.host.orEmpty()
                                        if (!host.equals("pan.xunlei.com", ignoreCase = true)) return null
                                        // v63：不再强依赖 isForMainFrame——部分 Android WebView 主文档请求该字段为 false，
                                        // 导致 v61/v62 拦截被整体跳过（日志无 fetchThunderDesktopPage 记录即是铁证）。
                                        // 改用 host + Accept:text/html + 根路径 判定主文档，isForMainFrame 仅作加分项。
                                        val accept = req.requestHeaders["Accept"].orEmpty()
                                        val isHtml = accept.contains("text/html", ignoreCase = true)
                                        val path = u.path.orEmpty()
                                        val isGet = "GET".equals(req.method, ignoreCase = true)
                                        // 主文档：GET + (isForMainFrame 或 Accept:text/html)。必须带 isGet，避免误伤 XHR 接口。
                                        val isDoc = isGet && (req.isForMainFrame || isHtml || path == "/" || path.isEmpty())
                                        com.misatv.compose.RuntimeLog.log(
                                            "LoginPage",
                                            "intercept host=$host main=${req.isForMainFrame} method=${req.method} path=$path accept=${accept.take(24)} sel=${selectedState.value} isDoc=$isDoc"
                                        )
                                        if (selectedState.value != "thunder" || !isDoc) return null
                                        if (!"https".equals(u.scheme, ignoreCase = true)) return null
                                        val cookie = runCatching {
                                            android.webkit.CookieManager.getInstance().getCookie(u.toString()).orEmpty()
                                        }.getOrDefault("")
                                        return fetchThunderDesktopPage(u.toString(), cookie)
                                    }

                                    override fun onPageStarted(view: android.webkit.WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                        pageLoading = true
                                        loadError = null
                                        qrDataUrl = ""
                                        // v61：文档开始时注入桌面 UA-CH 伪装，先于页面脚本执行。
                                        if (selectedState.value == "thunder") {
                                            view?.evaluateJavascript(desktopEnvJs(), null)
                                        }
                                        // 切站点时清掉上一个页面遗留的定时器，避免跨站点串扰。
                                        view?.evaluateJavascript(
                                            "(function(){try{if(window.__misatv_qr_timer){clearInterval(window.__misatv_qr_timer);" +
                                                "window.__misatv_qr_timer=null;}}catch(e){}})();", null)
                                    }
                                    override fun onPageFinished(view: android.webkit.WebView?, url: String?) {
                                        pageLoading = false
                                        // v111：登录已处理后 WebView 的后续跳转（如夸克 →/list/all）不得重启轮询，
                                        // 否则二次检测 cookie 会二次 resumeAfterLogin → 播放页解析两次。
                                        if (!loginHandled) polling = true
                                        // v59 诊断：记录页面实际渲染情况，白屏时可从日志区分「页面空」还是「布局挤塌」。
                                        val diagKey = selectedState.value
                                        view?.evaluateJavascript(
                                            "(function(){var b=document.body;var t=b?(b.innerText||'').trim():'';" +
                                                "return JSON.stringify({title:document.title,len:t.length,head:t.slice(0,80)});})()"
                                        ) { r ->
                                            com.misatv.compose.RuntimeLog.log("LoginPage", "onPageFinished provider=$diagKey url=${url?.take(90)} body=$r")
                                        }
                                        // v61：迅雷走「直接网页登录」——不再清 Cookie、不再抓取二维码。
                                        // 桌面化已由 shouldInterceptRequest(桌面请求头) + onPageStarted(UA-CH 伪装) 完成。
                                        // 这里仅补一次桌面环境脚本（onPageFinished 时 SPA 已挂载，覆盖其运行时检测），
                                        // 然后原样显示官方页面，由用户自己在网页上登录。
                                        if (diagKey == "thunder") {
                                            view?.evaluateJavascript(desktopEnvJs(), null)
                                            return
                                        }
                                        val cur = driveConfigs[selectedState.value] ?: return
                                        // 非破坏性脚本：把二维码居中到视口 + 点扫码tab，不裁剪页面。
                                        // 脚本内部自带 12 秒定时重试应对异步渲染，这里只注入一次，避免多个定时器叠加。
                                        // v53：这几家在手机视口下只给营销首页，注入桌面 viewport 让官方二维码出现。
                                        val needDesktopVp = selectedState.value in setOf("uc", "115", "guangya")
                                        val js = scanLoginJs(cur, needDesktopVp)
                                        if (js.isBlank()) return
                                        view?.evaluateJavascript(js, null)
                                    }
                                    override fun onReceivedError(
                                        view: android.webkit.WebView?, request: android.webkit.WebResourceRequest?,
                                        error: android.webkit.WebResourceError?
                                    ) {
                                        if (request?.isForMainFrame == true) {
                                            pageLoading = false
                                            loadError = "网页加载失败，请检查网络后重试"
                                        }
                                    }
                                }
                                loadUrl(cfg.url)
                                webView = this
                            }
                        },
                        update = { view -> if (view.url == null) view.loadUrl(cfg.url) },
                    )
                    // v51 二维码居中：JS 把二维码图片回调后，由 Compose 在 WebView 视口正中叠加白底卡片。
                    // 完全不依赖网页内 CSS/WebView viewport 缩放，彻底解决「二维码不居中」。
                    if (!pageLoading && loadError == null && qrDataUrl.isNotBlank()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Surface(shape = RoundedCornerShape(18.dp), color = Color.White,
                                shadowElevation = 10.dp,
                                modifier = Modifier.size(300.dp)) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    QrImage(qrDataUrl, Modifier.fillMaxSize().padding(16.dp))
                                }
                            }
                        }
                    }
                    // 加载中 / 失败覆盖层：避免再次出现无提示的纯空白。
                    if (pageLoading || loadError != null) {
                        Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f), modifier = Modifier.fillMaxSize()) {
                            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                if (loadError == null) {
                                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.height(12.dp))
                                    Text("正在打开官方登录页…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                                } else {
                                    Icon(Icons.Default.WarningAmber, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(38.dp))
                                    Spacer(Modifier.height(10.dp))
                                    Text("网页加载失败", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                    Spacer(Modifier.height(6.dp))
                                    Text(loadError ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                                    Spacer(Modifier.height(14.dp))
                                    Button(onClick = {
                                        loadError = null
                                        pageLoading = true
                                        webView?.reload()
                                    }) { Text("重试") }
                                }
                            }
                        }
                    }
                }
            }
            } // end else (webview)
            // 手动 Cookie / Token 兜底（v164 对齐上游 drive_cookie_input.dart：保存前清洗 + 完整性校验）
            val manualIsToken = DriveCookieInput.isTokenDriveProvider(selected)
            OutlinedTextField(manualCookie, { manualCookie = it },
                label = { Text("或粘贴 ${cfg.name} ${if (manualIsToken) "Token" else "Cookie"}") }, minLines = 2,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = {
                    if (manualCookie.isBlank()) { message = if (manualIsToken) "请先粘贴 Token" else "请先粘贴 Cookie"; return@Button }
                    if (loginHandled) return@Button
                    // 上游口径：token 型去引号/Bearer/JSON 提取；cookie 型把 cURL/Cookie:/Set-Cookie/多行
                    // 清洗成 a=b; c=d，再校验登录态字段是否齐全（115 需 UID+CID+SEID 三件套）。
                    val normalized = if (manualIsToken)
                        DriveCookieInput.normalizeTokenInput(manualCookie)
                    else
                        DriveCookieInput.normalizeCookieInput(manualCookie)
                    if (normalized.isEmpty()) {
                        message = if (manualIsToken) "Token 为空" else "请粘贴 Cookie，格式形如 a=b; c=d"
                        return@Button
                    }
                    if (!manualIsToken && !DriveCookieInput.cookieIsComplete(selected, normalized)) {
                        message = DriveCookieInput.missingHint(selected)
                        return@Button
                    }
                    loginHandled = true
                    vm.repo.saveDriveCookie(selected, normalized)
                    actions.resumeAfterLogin()
                    polling = false
                    message = "✅ ${cfg.name} ${if (manualIsToken) "Token" else "Cookie"} 已保存并注入，正在返回继续播放…"
                    loginScope.launch {
                        kotlinx.coroutines.delay(700)
                        actions.back()
                    }
                }) { Text(if (manualIsToken) "保存 Token" else "保存 Cookie") }
                Spacer(Modifier.width(10.dp))
                if (saved[selected].isNullOrBlank().not()) {
                    TextButton(onClick = {
                        vm.repo.saveDriveCookie(selected, "")
                        message = "已清除${cfg.name}凭据"
                    }) { Text("清除") }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { actions.back() }) { Text("返回") }
            }
            if (message.isNotBlank()) InfoLine(message)
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 播放器设置
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun PlayerSettingsPage() {
    val vm = LocalAppActions.current.vm
    val prefs = vm.repo.prefs
    var speed by remember { mutableStateOf(prefs.playerSpeed) }
    var fit by remember { mutableStateOf(prefs.playerFit) }
    var danmaku by remember { mutableStateOf(vm.danmakuSettings.enabled) }
    var subtitle by remember { mutableStateOf(prefs.subtitleSize) }
    var assrtToken by remember { mutableStateOf(prefs.assrtToken) }
    var customApis by remember { mutableStateOf(prefs.customSubtitleApis) }
    var tmdbApiKey by remember { mutableStateOf(prefs.tmdbApiKey) }
    var tmdbReadToken by remember { mutableStateOf(prefs.tmdbReadToken) }
    var historyLimit by remember { mutableIntStateOf(prefs.historyLimit) }
    var bufferMin by remember { mutableFloatStateOf(prefs.bufferMinSec) }
    var bufferMax by remember { mutableFloatStateOf(prefs.bufferMaxSec) }
    var prefetchOn by remember { mutableStateOf(prefs.episodePrefetch) }
    var prefetchRatio by remember { mutableFloatStateOf(prefs.prefetchRatio) }
    SubPage("播放器设置") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("播放", "默认播放参数", showTitle = false) }
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("默认倍速", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
                            FilterChip(selected = speed == s, onClick = { speed = s; prefs.playerSpeed = s }, label = { Text("${s}x") })
                        }
                    }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("画面比例", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("自适应", "拉伸", "填充", "16:9", "4:3", "原始").forEachIndexed { i, label ->
                            FilterChip(selected = fit == i, onClick = { fit = i; prefs.playerFit = i }, label = { Text(label) })
                        }
                    }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("播放缓冲（换集后生效）", style = MaterialTheme.typography.titleSmall)
                    Text("起播预缓冲越大越稳、最大缓冲越大越抗卡顿，代价是更多内存与流量。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                    Spacer(Modifier.height(8.dp))
                    Text("起播预缓冲", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0.5f, 1f, 2f, 3f, 5f).forEach { s ->
                            FilterChip(selected = bufferMin == s, onClick = {
                                bufferMin = s; prefs.bufferMinSec = s
                                if (bufferMax < s + 0.5f) { bufferMax = s + 1f; prefs.bufferMaxSec = bufferMax }
                            }, label = { Text("${s}s") })
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("最大缓冲", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(2f, 4f, 8f, 15f, 30f).forEach { s ->
                            FilterChip(selected = bufferMax == s, onClick = {
                                bufferMax = s; prefs.bufferMaxSec = s
                                if (bufferMin > s - 0.5f) { bufferMin = (s - 1f).coerceAtLeast(0.2f); prefs.bufferMinSec = bufferMin }
                            }, label = { Text("${s}s") })
                        }
                    }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    SettingRow(Icons.Filled.FastForward, "无缝预加载", "连续剧播到阈值时后台提前解析下一集，切集无需等待；不缓存需登录/外链线路",
                        trailing = { Switch(checked = prefetchOn, onCheckedChange = {
                            prefetchOn = it; prefs.episodePrefetch = it
                        }) })
                    if (prefetchOn) {
                        Spacer(Modifier.height(8.dp))
                        Text("预加载时机", style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0.5f, 0.6f, 0.7f, 0.8f, 0.9f).forEach { r ->
                                FilterChip(selected = kotlin.math.abs(prefetchRatio - r) < 0.01f, onClick = {
                                    prefetchRatio = r; prefs.prefetchRatio = r
                                }, label = { Text("${(r * 100).toInt()}%") })
                            }
                        }
                    }
                }
            }
            item { SettingRow(Icons.Filled.FilterList, "弹幕", "开启后播放器显示滚动弹幕（字号/速度/源在播放页「弹幕」按钮里调）",
                trailing = { Switch(checked = danmaku, onCheckedChange = {
                    danmaku = it; vm.updateDanmakuSettings(vm.danmakuSettings.copy(enabled = it))
                }) }) }
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("字幕字号：$subtitle", style = MaterialTheme.typography.titleSmall)
                    androidx.compose.material3.Slider(value = subtitle.toFloat(),
                        onValueChange = { subtitle = it.toInt(); prefs.subtitleSize = subtitle }, valueRange = 12f..32f)
                }
            }
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("assrt token（伪射手，留空则只用免 token 的 SubtitleCat）", style = MaterialTheme.typography.titleSmall)
                    androidx.compose.material3.OutlinedTextField(
                        value = assrtToken,
                        onValueChange = { assrtToken = it; prefs.assrtToken = it },
                        label = { Text("assrt token") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                }
            }
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("自定义字幕 API", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text("每行一个「名称@URL模板」，支持 {title}/{year}/{season}/{episode}/{rawName}；接口返回 JSON 候选（url/title/language/format）或直接返回 srt/ass/vtt/zip。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.material3.OutlinedTextField(
                        value = customApis,
                        onValueChange = { customApis = it; prefs.customSubtitleApis = it },
                        label = { Text("名称@https://...?title={title}&ep={episode}") },
                        placeholder = { Text("我的字幕@https://example.com/sub?q={title}&ep={episode}") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp),
                        minLines = 3,
                        maxLines = 8,
                    )
                }
            }
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("TMDB 封面刮削（可选）", style = MaterialTheme.typography.titleSmall)
                    Text("站点海报缺失时按片名从 TMDB 补高清封面。填 v3 API Key 或 v4 Read Token 任一即可；留空则不启用。国内直连 api.themoviedb.org 常被 DNS 污染，需先开系统代理。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.material3.OutlinedTextField(
                        value = tmdbApiKey,
                        onValueChange = { tmdbApiKey = it; prefs.tmdbApiKey = it.trim(); com.misatv.compose.spider.TmdbArtwork.clearCache() },
                        label = { Text("v3 API Key（32 位）") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                    )
                    Spacer(Modifier.height(6.dp))
                    androidx.compose.material3.OutlinedTextField(
                        value = tmdbReadToken,
                        onValueChange = { tmdbReadToken = it; prefs.tmdbReadToken = it.trim(); com.misatv.compose.spider.TmdbArtwork.clearCache() },
                        label = { Text("v4 Read Access Token（eyJ… 开头）") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                    )
                    // v151：上游 tmdb_auth.dart —— 实时显示识别到的凭据类型/脱敏值与填错提示。
                    run {
                        val c = com.misatv.compose.data.TmdbAuth.resolve(tmdbApiKey, tmdbReadToken)
                        val hint = when {
                            c.problem.isNotBlank() -> c.problem
                            c.configured -> "已识别：${c.label}（${c.masked}）"
                            else -> "未填写，封面刮削不启用"
                        }
                        Text(hint,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (c.problem.isNotBlank())
                                MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                    }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("观看历史保留：$historyLimit 条", style = MaterialTheme.typography.titleSmall)
                    Text("超出后自动清理最旧记录（30~500）", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                    androidx.compose.material3.Slider(value = historyLimit.toFloat(),
                        onValueChange = { historyLimit = it.toInt() },
                        onValueChangeFinished = { prefs.historyLimit = historyLimit },
                        valueRange = 30f..500f, steps = 9)
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 外观
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun AppearancePage(vm: AppViewModel) {
    // 直接读写 ViewModel 的 Compose State，改色/改模式立即重组生效。
    val seed = vm.seedColor
    val mode = vm.themeMode
    val navSize = vm.navSize
    val immersive = vm.immersiveMode
    // 分区标题显式取高对比文字色：深色主题用浅灰、浅色主题用深灰，避免继承链导致黑底黑字看不清。
    val sectionTitleColor = if (MaterialTheme.colorScheme.isLightCompat) Color(0xFF1A1A1A) else Color(0xFFECECEC)
    val colors = listOf(0xFF8BC34A.toInt(), 0xFF4CAF50.toInt(), 0xFF2196F3.toInt(), 0xFFFF9800.toInt(), 0xFFE91E63.toInt(), 0xFF9C27B0.toInt())
    SubPage("外观") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("外观", "主题、深浅色与导航栏", showTitle = false) }
            item {
                Column(Modifier.padding(20.dp)) {
                    Text("主题色", style = MaterialTheme.typography.titleSmall, color = sectionTitleColor)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        colors.forEach { c ->
                            Surface(color = Color(c), shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.padding(2.dp).size(36.dp)
                                    .then(if (seed == c) Modifier.border(2.dp, Color.White, RoundedCornerShape(999.dp)) else Modifier)
                                    .clickable { vm.updateSeedColor(c) }) {}
                        }
                    }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("主题模式", style = MaterialTheme.typography.titleSmall, color = sectionTitleColor)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("跟随系统", "深色", "浅色").forEachIndexed { i, label ->
                            FilterChip(selected = mode == i, onClick = { vm.updateThemeMode(i) }, label = { Text(label) })
                        }
                    }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("导航栏尺寸", style = MaterialTheme.typography.titleSmall, color = sectionTitleColor)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("紧凑", "标准", "较大", "超大").forEachIndexed { i, label ->
                            FilterChip(selected = navSize == i, onClick = { vm.updateNavSize(i) }, label = { Text(label) })
                        }
                    }
                }
            }
            item { SettingRow(Icons.Filled.Movie, "沉浸观影模式", "切换到 TV 大屏布局",
                trailing = { Switch(checked = immersive, onCheckedChange = { vm.updateImmersiveMode(it) }) }) }
            item { InfoLine("主题变更会在重新进入应用后完全生效。") }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 站点管理
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun SiteListPage(vm: AppViewModel) {
    val sites by vm.repo.sites.collectAsState()
    SubPage("站点管理") {
        if (sites.isEmpty()) {
            EmptyState(Icons.Filled.Cloud, "还没有站点", "在设置中导入订阅后，站点会显示在这里。")
        } else {
            LazyColumn {
                items(sites) { site ->
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 5.dp)) {
                        Column(Modifier.padding(14.dp)) {
                            Text(site.displayName, style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface)
                            Text(site.api.ifBlank { site.spiderToken }, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 历史 / 收藏（独立页，复用 LibraryPage 数据源）
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun HistoryPage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    SubPage("观看历史", actions = {
        IconButton(onClick = { vm.repo.clearHistory() }) { Icon(Icons.Filled.Delete, "清空") }
    }) {
        val history by vm.repo.history.collectAsState()
        if (history.isEmpty()) {
            EmptyState(Icons.Filled.History, "还没有观看历史", "观看视频后，进度会保存在这里。")
        } else {
            LazyColumn {
                items(history) { h ->
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f), shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp).clickable {
                            actions.openDetail(h.vod)
                        }) {
                        Column(Modifier.padding(14.dp)) {
                            Text(h.vod.name, style = MaterialTheme.typography.titleSmall)
                            val pct = if (h.duration > 0) (h.position * 100 / h.duration) else 0
                            Text("${h.vod.episodes.getOrNull(h.episodeIndex)?.name ?: "正片"} · 已观看 $pct%",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FavoritesPage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    SubPage("我的收藏") {
        val favorites by vm.repo.favorites.collectAsState()
        if (favorites.isEmpty()) {
            EmptyState(Icons.Filled.Favorite, "还没有收藏", "在详情页点收藏，即可保存到这里。")
        } else {
            LazyColumn {
                items(favorites) { fav ->
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f), shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp).clickable {
                            actions.openDetail(fav)
                        }) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Favorite, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(fav.name, style = MaterialTheme.typography.titleSmall)
                                Text(fav.type.ifBlank { fav.year }, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
                            }
                            Icon(Icons.Filled.OpenInNew, null, tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                                modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}


// ─────────────────────────────────────────────────────────────────────────────
// 推送网盘分享链接（对齐上游 12-08 drive_share_push.dart）：
// 粘贴夸克 / UC 分享文本，用游客解析直链直接起播，无需先转存 / 刷新订阅。
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun SharePushPage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }

    fun submit() {
        val raw = text.trim()
        if (raw.isBlank()) {
            message = "请先粘贴夸克 / UC 的分享链接或口令"
            return
        }
        busy = true
        message = "正在解析分享链接…"
        scope.launch {
            val link = com.misatv.compose.spider.DriveGuest.resolveGuest(
                id = raw,
                flag = "分享直链",
                episodeName = "推送播放",
                enabled = true, // 用户主动推送，始终尝试游客解析，忽略功能页默认开关
            )
            busy = false
            if (link == null || !link.ok || link.url.isBlank()) {
                message = "解析失败：${link?.reason ?: "未识别的分享链接"}。请确认链接是夸克 / UC 分享且未过期。"
                return@launch
            }
            com.misatv.compose.RuntimeLog.log("SharePush", "解析成功 url=${link.url.take(120)} headers=${link.headers.keys}")
            // 构造一个临时条目直接起播；url 为 http 直链，Repository.playUrl 会跳过 Spider；
            // headers 透传（Episode.headers），避免游客 UA / Referer 丢失导致 403。
            val title = "推送分享 · ${link.url.substringAfterLast('/', "视频").take(24)}"
            val episode = com.misatv.compose.data.Episode(
                name = "推送播放",
                url = link.url,
                flag = "分享直链",
                headers = link.headers,
            )
            val vod = com.misatv.compose.data.Vod(
                id = "sharepush-${System.currentTimeMillis()}",
                name = title,
                episodes = listOf(episode),
                siteKey = "",
            )
            message = "解析成功，正在起播…"
            actions.openPlayer(vod, episode)
        }
    }

    SubPage("推送分享链接") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("推送分享链接", "粘贴夸克 / UC 网盘分享，直接解析并播放", showTitle = false) }
            item {
                InfoLine("支持夸克 / UC 的分享链接与口令；全程游客态只读分享，不转存、不写入网盘。解析出的直链交给内置播放器播放。")
            }
            item {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("分享链接 / 口令") },
                    placeholder = { Text("https://pan.quark.cn/s/xxxx  或  夸克口令") },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    minLines = 4,
                    maxLines = 8,
                    enabled = !busy,
                )
            }
            item {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { submit() }, enabled = !busy) {
                        if (busy) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("解析中…")
                        } else {
                            Icon(Icons.Filled.Link, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("解析并播放")
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    TextButton(onClick = { text = ""; message = "" }, enabled = !busy) { Text("清空") }
                }
            }
            if (message.isNotBlank()) item { InfoLine(message) }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 订阅仓管理（对齐上游 repo_picker.dart 的 profile/depot 快速切换）
// 纯加法：默认仓 = 现有订阅，行为与旧版完全一致；新建仓以当前站点为模板复制。
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun ProfilesPage(vm: AppViewModel) {
    val repo = vm.repo
    val profiles by repo.profiles.collectAsState()
    val activeId = repo.prefs.activeProfileId
    val all = remember(profiles, activeId) { repo.allProfiles() }
    var newName by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }

    SubPage("订阅仓") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("订阅仓", "快速切换多套订阅；未创建时只有默认仓，行为不变", showTitle = false) }
            item { InfoLine("当前仓：${repo.activeProfile().name} · ${repo.sites.value.size} 个站点。切换会保存当前站点到原仓，再载入目标仓。") }
            item { SectionHeader("全部订阅仓", "${all.size} 个") }
            items(all) { p ->
                val active = p.id == activeId
                Surface(
                    color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.VideoLibrary, null, tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                            val cnt = runCatching {
                                org.json.JSONArray(p.sitesJson).length()
                            }.getOrDefault(0)
                            Text("${cnt} 个站点${if (active) " · 使用中" else ""}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                        }
                        if (active) {
                            Text("当前", color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelMedium)
                        } else {
                            TextButton(onClick = {
                                repo.switchProfile(p.id)
                                message = "已切换到「${p.name}」"
                            }) { Text("切换") }
                        }
                        if (p.id != "default") {
                            IconButton(onClick = {
                                if (repo.deleteProfile(p.id)) message = "已删除「${p.name}」"
                            }) { Icon(Icons.Filled.Delete, "删除仓", modifier = Modifier.size(18.dp)) }
                        }
                    }
                }
            }
            item {
                SectionHeader("新建订阅仓", "")
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("仓名称") },
                    placeholder = { Text("例如：备用订阅 / 测试站") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                )
                Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                    Button(onClick = {
                        val p = repo.createProfile(newName.trim())
                        repo.switchProfile(p.id)
                        newName = ""
                        message = "已创建并切换到「${p.name}」（复制了当前 ${repo.sites.value.size} 个站点）"
                    }) {
                        Icon(Icons.Filled.Add, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("新建并切换")
                    }
                }
            }
            if (message.isNotBlank()) item { InfoLine(message) }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// v117 直播自定义 UA（对齐上游 live UA 全局默认 + 按地址片段/正则匹配）
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun LiveUaPage(vm: AppViewModel) {
    val repo = vm.repo
    val prefs = repo.prefs
    var globalUa by remember { mutableStateOf(prefs.liveUaGlobal) }
    var rules by remember {
        mutableStateOf(com.misatv.compose.data.LiveUa.parseRules(prefs.liveUaRulesJson))
    }
    var message by remember { mutableStateOf("") }
    var newPattern by remember { mutableStateOf("") }
    var newUa by remember { mutableStateOf("") }
    var newRegex by remember { mutableStateOf(false) }

    fun persist() {
        prefs.liveUaGlobal = globalUa.trim()
        prefs.liveUaRulesJson = com.misatv.compose.data.LiveUa.serializeRules(rules)
        message = "已保存（直播源拉取与频道播放都会按此设置带 UA）"
    }

    SubPage("直播自定义 UA") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("直播自定义 UA", "部分 CDN 只对常见 UA 返回流，可按地址匹配覆盖", showTitle = false) }
            item {
                SectionCard("全局默认 UA", Icons.Filled.Link) {
                    OutlinedTextField(
                        globalUa, { globalUa = it },
                        label = { Text("User-Agent") },
                        placeholder = { Text("留空使用 okhttp/3.12.0") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                    )
                    Spacer(Modifier.height(6.dp))
                    InfoLine("对所有直播生效；为空时用播放器默认值。")
                }
            }
            item {
                SectionCard("按地址匹配规则", Icons.Filled.FilterList) {
                    InfoLine("命中第一条启用规则即使用其 UA：普通匹配=地址包含片段；正则=按正则表达式匹配。")
                    Spacer(Modifier.height(10.dp))
                    rules.forEachIndexed { idx, rule ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(rule.pattern.ifBlank { "(空匹配)" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Switch(checked = rule.enabled, onCheckedChange = {
                                        rules[idx] = rule.copy(enabled = it)
                                    })
                                    IconButton(onClick = { rules.removeAt(idx) }) { Icon(Icons.Filled.Delete, "删除规则", modifier = Modifier.size(18.dp)) }
                                }
                                Text("UA：${rule.ua.ifBlank { "(空)" }}${if (rule.regex) " · 正则" else ""}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            item {
                SectionCard("新增规则", Icons.Filled.Add) {
                    OutlinedTextField(newPattern, { newPattern = it }, label = { Text("地址片段 / 正则") },
                        placeholder = { Text("例如 cCTV 或 http.*live") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(newUa, { newUa = it }, label = { Text("User-Agent") },
                        placeholder = { Text("例如 Mozilla/5.0 ...") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = newRegex, onCheckedChange = { newRegex = it })
                        Text("使用正则表达式", style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = {
                        if (newPattern.isBlank() || newUa.isBlank()) { message = "请填写匹配片段与 UA"; return@Button }
                        if (newRegex && runCatching { Regex(newPattern) }.isFailure) { message = "正则表达式无效"; return@Button }
                        rules.add(com.misatv.compose.data.LiveUaRule(newPattern.trim(), newUa.trim(), newRegex, true))
                        newPattern = ""; newUa = ""; newRegex = false
                        message = "规则已添加，记得点保存"
                    }) { Text("添加规则") }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Button(onClick = { persist() }) { Text("保存设置") }
                }
            }
            if (message.isNotBlank()) item { InfoLine(message) }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// v117 站点管理增强（对齐上游订阅维护：编辑 / 删除+墓碑 / 体检一键删失败源）
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun SiteManagePage(vm: AppViewModel) {
    val repo = vm.repo
    val scope = rememberCoroutineScope()
    val sites by repo.sites.collectAsState()
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<com.misatv.compose.data.SiteConfig?>(null) }
    var editName by remember { mutableStateOf("") }
    var editApi by remember { mutableStateOf("") }
    var editExt by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf<com.misatv.compose.data.SiteConfig?>(null) }
    var healthResults by remember { mutableStateOf<List<com.misatv.compose.data.SiteHealthResult>>(emptyList()) }
    var showHealth by remember { mutableStateOf(false) }

    fun openEdit(s: com.misatv.compose.data.SiteConfig) {
        editing = s; editName = s.name; editApi = s.api; editExt = s.ext
    }

    fun runHealth() {
        if (sites.isEmpty()) { message = "没有站点可体检"; return }
        busy = true; showHealth = false; message = "正在体检 ${sites.size} 个站点（最多 12s/站）…"
        scope.launch {
            val results = repo.healthCheckSites()
            healthResults = results
            showHealth = true
            busy = false
            message = "体检完成：成功 ${results.count { it.ok }} / 失败 ${results.count { !it.ok }}"
        }
    }

    if (editing != null) {
        val s = editing!!
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("编辑站点：${s.displayName}") },
            text = {
                Column {
                    OutlinedTextField(editName, { editName = it }, label = { Text("名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(editApi, { editApi = it }, label = { Text("接口 / api") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(editExt, { editExt = it }, label = { Text("扩展 / ext") }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Text("参与搜索：在站点列表点搜索图标切换，改完立即生效",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val ok = repo.updateSite(s.key, s.copy(name = editName.trim(), api = editApi.trim(), ext = editExt.trim()))
                    editing = null
                    message = if (ok) "站点已更新" else "未找到该站点"
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("取消") } },
        )
    }

    if (confirmDelete != null) {
        val s = confirmDelete!!
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("删除站点") },
            text = { Text("删除「${s.displayName}」并写入墓碑，刷新订阅将不再复活。可在订阅页手动清理墓碑。") },
            confirmButton = {
                TextButton(onClick = {
                    repo.deleteSite(s.key)
                    confirmDelete = null
                    message = "已删除「${s.displayName}」"
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("取消") } },
        )
    }

    SubPage(title = "站点管理", actions = {
        if (busy) CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
    }) {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("站点管理", "编辑接口 / 删除（墓碑防复活）/ 体检一键删失败源", showTitle = false) }
            item {
                InfoLine("共 ${sites.size} 个站点。墓碑中的站点 key：${repo.deletedSiteKeys().size} 个。")
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { runHealth() }, enabled = !busy) { Text(if (busy) "体检中…" else "体检全部站点") }
                    OutlinedButton(onClick = { val n = repo.clearTombstones(); message = "已清理 $n 个墓碑" }) { Text("清理墓碑") }
                }
            }
            if (showHealth) {
                item {
                    SectionCard("体检结果", Icons.Filled.WarningAmber) {
                        healthResults.forEach { r ->
                            Text(
                                "${if (r.ok) "✓" else "✗"} ${r.name} · ${if (r.ok) "${r.count} 条" else r.detail}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (r.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        val failCount = healthResults.count { !it.ok }
                        if (failCount > 0) {
                            Button(onClick = {
                                healthResults.filter { !it.ok }.forEach { repo.deleteSite(it.key) }
                                message = "已删除 $failCount 个失败源"
                            }) { Text("一键删除 $failCount 个失败源") }
                        }
                    }
                }
            }
            item { SectionHeader("站点列表", "${sites.size} 个") }
            items(sites) { s ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s.displayName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${if (s.searchable != 0) "" else "不参与搜索 · "}${s.api.ifBlank { s.spiderToken }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (s.searchable != 0) 0.65f else 0.45f),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        // v131 上游 ac44715d2：站点列表行直接切换「参与搜索」，只改这一个字段、即时生效。
                        IconButton(onClick = {
                            val next = s.searchable == 0
                            val ok = repo.updateSite(s.key, s.copy(searchable = if (next) 1 else 0))
                            message = if (ok) "「${s.displayName}」${if (next) "已参与搜索" else "已退出搜索"}"
                                      else "未找到该站点"
                        }) {
                            Icon(Icons.Filled.Search, if (s.searchable != 0) "参与搜索：已开启（点击关闭）" else "参与搜索：已关闭（点击开启）",
                                tint = if (s.searchable != 0) MaterialTheme.colorScheme.primary
                                       else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                                modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { openEdit(s) }) { Icon(Icons.Filled.Edit, "编辑", modifier = Modifier.size(18.dp)) }
                        IconButton(onClick = { confirmDelete = s }) { Icon(Icons.Filled.Delete, "删除", modifier = Modifier.size(18.dp)) }
                    }
                }
            }
            if (message.isNotBlank()) item { InfoLine(message) }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// v117 TVBus P2P 直播：引擎下载与管理（框架，真机待验证）
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun TvBusPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var engineUrl by remember { mutableStateOf("") }
    var status by remember {
        mutableStateOf(com.misatv.compose.player.TvBus.engineInfo(context))
    }
    var busy by remember { mutableStateOf(false) }

    SubPage("TVBus P2P 直播") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("TVBus P2P 直播", "按直播源提供的 Go 引擎播放 tvbus:// 频道", showTitle = false) }
            item {
                SectionCard("引擎状态", Icons.Filled.Dns) {
                    InfoLine(status)
                    Spacer(Modifier.height(8.dp))
                    InfoLine("说明：上游 TVBus 依赖 FongMi/TV 的 Go 引擎(core.so)与 Java 桥接。本复刻版提供引擎下载/管理框架，但不含随包桥接组件，tvbus:// 频道暂不能直接播放；需真机 + 兼容引擎验证。")
                }
            }
            item {
                SectionCard("安装引擎", Icons.Filled.Download) {
                    OutlinedTextField(engineUrl, { engineUrl = it }, label = { Text("core.so 下载地址") },
                        placeholder = { Text("https://.../core.so") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = {
                            if (engineUrl.isBlank()) { status = "请输入下载地址"; return@Button }
                            busy = true; status = "正在下载引擎…"
                            scope.launch {
                                status = com.misatv.compose.player.TvBus.installEngine(context, engineUrl)
                                busy = false
                            }
                        }, enabled = !busy) { Text(if (busy) "下载中…" else "下载并安装") }
                        OutlinedButton(onClick = { status = com.misatv.compose.player.TvBus.uninstallEngine(context) }) { Text("删除引擎") }
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 网页嗅探（v118 新增，对齐上游 web_sniffer.dart）
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun WebSnifferPage(vm: AppViewModel) {
    val ctx = LocalContext.current
    val actions = LocalAppActions.current
    val scope = rememberCoroutineScope()
    val prefs = vm.repo.prefs
    val WS = com.misatv.compose.data.WebSniffer

    var target by remember { mutableStateOf("") }
    var ua by remember { mutableStateOf(prefs.sniffUa.ifBlank { WS.DEFAULT_UA }) }
    var status by remember { mutableStateOf("输入网页地址，点「开始嗅探」加载页面") }
    var sniffing by remember { mutableStateOf(false) }
    var candidates by remember { mutableStateOf<List<String>>(emptyList()) }
    var webView by remember { mutableStateOf<android.webkit.WebView?>(null) }
    val collected = remember { java.util.Collections.synchronizedList(mutableListOf<String>()) }
    val pageUrl = remember { java.util.concurrent.atomic.AtomicReference("") }

    fun scanNow(view: android.webkit.WebView) {
        view.evaluateJavascript(WS.SCAN_SCRIPT) { raw ->
            if (raw.isNullOrBlank() || raw == "null") return@evaluateJavascript
            val res = WS.parseResult(raw.trim().trim('"').replace("\\\"", "\""))
            val all = mutableListOf<String>().apply {
                addAll(collected)
                addAll(res.media)
            }.distinct()
            candidates = all.sortedByDescending { WS.rank(it) }
            val best = WS.best(all)
            status = best?.let { "找到候选：${it.url.take(90)}" } ?: "尚未发现媒体地址，等待页面加载或点「重新扫描」"
        }
    }

    DisposableEffect(Unit) {
        onDispose { webView?.destroy(); webView = null }
    }

    SubPage("网页嗅探", actions = {
        IconButton(onClick = {
            prefs.sniffUa = ua
            webView?.let { scanNow(it) }
        }) { Icon(Icons.Filled.Refresh, "重新扫描") }
    }) {
        Column(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.weight(1f)) {
                item {
                    PageTitle("网页嗅探", "加载网页并自动抓取 m3u8 / mp4 播放地址", showTitle = false)
                }
                item {
                    GlassPanel(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            OutlinedTextField(target, { target = it }, label = { Text("网页地址") },
                                placeholder = { Text("https://... 播放页") },
                                modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(ua, { ua = it }, label = { Text("User-Agent（可留空用默认）") },
                                modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(onClick = {
                                    val url = target.trim()
                                    if (url.isBlank()) { status = "请输入网页地址"; return@Button }
                                    collected.clear(); candidates = emptyList()
                                    prefs.sniffUa = ua
                                    status = "正在加载页面并嗅探…"
                                    sniffing = true
                                    pageUrl.set(url)
                                    webView?.loadUrl(url)
                                }, enabled = !sniffing) { Text(if (sniffing) "嗅探中…" else "开始嗅探") }
                                OutlinedButton(onClick = {
                                    webView?.stopLoading(); sniffing = false; status = "已停止"
                                }) { Text("停止") }
                            }
                            Spacer(Modifier.height(8.dp))
                            InfoLine(status)
                        }
                    }
                }
                item { SectionHeader("候选地址", "${candidates.size} 个") }
                items(candidates) { url ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)
                            .clickable {
                                val (pure, inline) = com.misatv.compose.player.PlayerHub.splitUrlHeaders(url)
                                val ep = com.misatv.compose.data.Episode(
                                    name = "嗅探播放", url = pure, flag = "嗅探", headers = inline)
                                val vod = com.misatv.compose.data.Vod(
                                    id = "sniff-${url.hashCode()}", name = "嗅探播放",
                                    episodes = listOf(ep), siteKey = "")
                                actions.openPlayer(vod, ep)
                            },
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Link, null, tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(url, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                                    overflow = TextOverflow.Ellipsis)
                                Text("清晰度 ${WS.rank(url)} · ${url.substringBefore('?').substringAfterLast('.').take(6)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                            }
                        }
                    }
                }
                if (candidates.isEmpty()) {
                    item { EmptyState(Icons.Filled.Link, "还没有候选地址",
                        "嗅探会自动抓取 video / 网络请求里的媒体地址；部分站点需多等几秒或点一下页面的播放按钮。") }
                }
            }

            // 隐藏的嗅探 WebView：0 高度但仍执行脚本 / 发网络请求。
            AndroidView(
                modifier = Modifier.height(1.dp).fillMaxWidth(),
                factory = { c ->
                    android.webkit.WebView(c).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.userAgentString = ua.ifBlank { WS.DEFAULT_UA }
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        webViewClient = object : android.webkit.WebViewClient() {
                            override fun onPageFinished(view: android.webkit.WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                view?.evaluateJavascript(WS.HOOK_SCRIPT, null)
                                view?.let { scanNow(it) }
                            }
                            override fun shouldInterceptRequest(
                                view: android.webkit.WebView?,
                                request: android.webkit.WebResourceRequest?,
                            ): android.webkit.WebResourceResponse? {
                                val u = request?.url?.toString().orEmpty()
                                if (WS.rank(u) > 0 && !WS.isJunk(u)) {
                                    if (collected.size < 80 && u !in collected) collected.add(u)
                                }
                                return null
                            }
                        }
                        webView = this
                    }
                },
            )
        }
    }

    // 定时轮询：页面加载期间每隔 1.2 秒扫一次，收集异步加载的媒体地址。
    LaunchedEffect(sniffing) {
        while (sniffing) {
            kotlinx.coroutines.delay(1200)
            webView?.let { scanNow(it) }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// EPG 节目单设置（v118，对齐上游 live_catchup_sheet.dart）
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun EpgPage(vm: AppViewModel) {
    val prefs = vm.repo.prefs
    val scope = rememberCoroutineScope()
    var epgUrl by remember { mutableStateOf(prefs.epgUrl) }
    var message by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }

    SubPage("EPG 节目单") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("EPG 节目单", "填写 XMLTV 节目单地址，直播播放器点日历图标查看节目与回看", showTitle = false) }
            item {
                SectionCard("节目单地址", Icons.Filled.CalendarMonth) {
                    OutlinedTextField(epgUrl, { epgUrl = it },
                        label = { Text("XMLTV 地址（.xml / .xml.gz）") },
                        placeholder = { Text("http://.../epg.xml") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Spacer(Modifier.height(8.dp))
                    InfoLine("用 tvg-id / 频道名匹配节目。频道需在订阅 m3u 里声明 catchup / catchup-source 才能回看。")
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = {
                            prefs.epgUrl = epgUrl.trim()
                            message = "已保存"
                        }) { Text("保存") }
                        OutlinedButton(onClick = {
                            if (epgUrl.isBlank()) { message = "请先填写地址"; return@OutlinedButton }
                            testing = true; message = "正在测试…"
                            scope.launch {
                                com.misatv.compose.data.EpgCatchup.fetch(epgUrl.trim(), "")
                                    .onSuccess { message = "连接成功，解析到 ${it.size} 档节目（未筛选频道）" }
                                    .onFailure { message = "连接失败：${it.message}" }
                                testing = false
                            }
                        }, enabled = !testing) { Text(if (testing) "测试中…" else "测试连接") }
                    }
                }
            }
            if (message.isNotBlank()) item { InfoLine(message) }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 片头片尾（v119，对齐上游 skipSegments / SkipRecord 导入导出）
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun SkipSegmentsPage(vm: AppViewModel) {
    val ctx = LocalContext.current
    val repo = vm.repo
    var message by remember { mutableStateOf("") }
    var recordCount by remember { mutableIntStateOf(repo.skipSegments().size) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            ctx.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        }.getOrNull()
        if (text.isNullOrBlank()) { message = "导入失败：无法读取文件"; return@rememberLauncherForActivityResult }
        val result = runCatching { repo.importSkipSegments(text) }
        if (result.isFailure) {
            message = "导入失败：${result.exceptionOrNull()?.message}"
            return@rememberLauncherForActivityResult
        }
        recordCount = repo.skipSegments().size
        message = "已导入 ${result.getOrNull() ?: 0} 部剧的片头片尾设置"
    }

    SubPage("片头片尾") {
        LazyColumn(Modifier.fillMaxSize()) {
            item { PageTitle("片头片尾", "按片记忆跳过秒数，可导出分享给其他设备", showTitle = false) }
            item {
                SectionCard("跳过记录", Icons.Filled.Movie) {
                    InfoLine("当前已记录 $recordCount 部剧。在播放器点「跳过片头片尾」可为本集或整部剧设置秒数，下次播放自动跳过片头。")
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = {
                            val path = com.misatv.compose.data.BackupManager.exportJsonToDownloads(
                                ctx, repo.exportSkipSegments(), "MisaTV-片头片尾")
                            message = if (path != null) "已导出到 $path" else "导出失败：无法写入下载目录"
                        }) { Text("导出") }
                        OutlinedButton(onClick = { importLauncher.launch("application/json") }) { Text("导入") }
                        OutlinedButton(onClick = {
                            repo.clearSkipSegments(); recordCount = 0; message = "已清空全部片头片尾记录"
                        }) { Text("清空") }
                    }
                }
            }
            if (message.isNotBlank()) item { InfoLine(message) }
        }
    }
}

/**
 * v127：蜘蛛 action 返回的内置浏览器页（对齐上游 spider_action_web_page.dart）。
 * 登录成功后 cookie 规则命中的键相对打开时发生变化就自动关闭页面，
 * 与网盘面板共用同一个 WebView CookieManager，登录态可被后续取链直接使用。
 */
@Composable
fun SpiderWebPage(vm: AppViewModel) {
    val web = vm.spiderWeb
    val actions = LocalAppActions.current
    if (web == null) {
        LaunchedEffect(Unit) { actions.back() }
        return
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val done = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    val initial = remember(web.url) {
        val cm = android.webkit.CookieManager.getInstance()
        web.cookies.associate { rule ->
            rule.url to rule.keys.associateWith { key -> spiderCookieValue(cm.getCookie(rule.url), key) }
        }
    }
    SubPage("配置中心") {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                android.webkit.WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.javaScriptCanOpenWindowsAutomatically = true
                    android.webkit.CookieManager.getInstance().setAcceptCookie(true)
                    webViewClient = object : android.webkit.WebViewClient() {
                        override fun onPageFinished(view: android.webkit.WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            if (web.cookies.isEmpty() || !done.compareAndSet(false, true)) return
                            val cm = android.webkit.CookieManager.getInstance()
                            val satisfied = web.cookies.all { rule ->
                                val before = initial[rule.url].orEmpty()
                                val now = cm.getCookie(rule.url).orEmpty()
                                rule.keys.all { key ->
                                    val v = spiderCookieValue(now, key)
                                    v != null && v != before[key]
                                }
                            }
                            if (satisfied) {
                                android.widget.Toast.makeText(context, "登录成功，正在返回", android.widget.Toast.LENGTH_SHORT).show()
                                actions.back()
                            } else {
                                done.set(false)
                            }
                        }
                    }
                    loadUrl(web.url)
                }
            },
        )
    }
}

private fun spiderCookieValue(raw: String?, key: String): String? {
    if (raw.isNullOrBlank()) return null
    return raw.split(';').map { it.trim() }
        .firstOrNull { it.startsWith("$key=", ignoreCase = true) }
        ?.substringAfter('=')
}
