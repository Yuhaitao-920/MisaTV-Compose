package com.misatv.compose.ui

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.misatv.compose.data.DemoCatalog
import com.misatv.compose.data.DownloadItem
import com.misatv.compose.data.Episode
import com.misatv.compose.player.PlayerHub
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

@Composable
fun DetailPage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    val scope = rememberCoroutineScope()
    val vod = vm.detail
    var loading by remember { mutableStateOf(false) }
    var favorite by remember { mutableStateOf(vod?.let { vm.repo.isFavorite(it.id) } ?: false) }

    LaunchedEffect(vod?.id) {
        val current = vod ?: return@LaunchedEffect
        loading = true
        vm.loadDetail(current)
        loading = false
    }

    if (vod == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("内容不存在") }
        return
    }

    val related = remember(vod.name) { DemoCatalog.home("推荐").items.filter { it.id != vod.id }.take(12) }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Box(Modifier.fillMaxWidth().height(300.dp)) {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), MaterialTheme.colorScheme.background),
                        )
                    )
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, MaterialTheme.colorScheme.background),
                            startY = 100f,
                        )
                    )
                )
                IconButton(onClick = { actions.back() }, modifier = Modifier.padding(12.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Color.White)
                }
                Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
                    Text(vod.name, style = MaterialTheme.typography.displaySmall, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        listOf(vod.year, vod.area, vod.type, vod.score).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.8f),
                    )
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { actions.openPlayer(vod, vod.episodes.firstOrNull()) }, modifier = Modifier.weight(1.2f)) {
                    Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("立即播放")
                }
                androidx.compose.material3.OutlinedButton(onClick = {
                    favorite = !favorite
                    vm.repo.toggleFavorite(vod)
                }, modifier = Modifier.weight(1f)) {
                    Icon(if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp)); Text(if (favorite) "已收藏" else "收藏")
                }
                IconButton(onClick = { vm.requestSearch(vod.name); actions.go("shell") }) { Icon(Icons.Default.Search, "搜索") }
                IconButton(onClick = { vm.repo.addDownload(DownloadItem(vod.name, vod.episodes.firstOrNull()?.url.orEmpty())) }) {
                    Icon(Icons.Default.Download, "下载")
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                if (vod.actor.isNotBlank()) Text("主演：${vod.actor}", style = MaterialTheme.typography.bodySmall)
                if (vod.director.isNotBlank()) Text("导演：${vod.director}", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                Text(vod.description.ifBlank { "暂无简介" }, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (loading) item { LoadingBox("正在解析详情…") }
        if (vod.episodes.isNotEmpty()) {
            item { SectionHeader("选集 · ${vod.episodes.size} 集") }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp)) {
                    items(vod.episodes) { ep ->
                        androidx.compose.material3.FilterChip(
                            selected = false,
                            onClick = { actions.openPlayer(vod, ep) },
                            label = { Text(ep.name) },
                            shape = RoundedCornerShape(8.dp),
                        )
                    }
                }
            }
        }
        item { SectionHeader("相关推荐", "更多") { vm.requestSearch(vod.type) } }
        items(related.chunked(3)) { row ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { item -> Box(Modifier.weight(1f)) { PosterCard(item, { actions.openDetail(item) }) } }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
fun PlayerPage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val player = remember { PlayerHub.get(context) }
    val vod = vm.detail
    var episode by remember { mutableStateOf(vm.currentEpisode) }
    var controls by remember { mutableStateOf(true) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var volume by remember { mutableFloatStateOf(player.volume) }
    var speed by remember { mutableFloatStateOf(vm.repo.prefs.playerSpeed) }
    var fit by remember { mutableStateOf(vm.repo.prefs.playerFit) }
    var showEpisodes by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val pip = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}

    LaunchedEffect(episode, vod?.id) {
        val current = vod ?: return@LaunchedEffect
        val ep = episode ?: return@LaunchedEffect
        val url = withContext(kotlinx.coroutines.Dispatchers.IO) { vm.repo.playUrl(current, ep) }
        if (url.isBlank()) {
            error = "演示条目没有真实播放地址，导入订阅后即可播放。"
        } else {
            error = null
            PlayerHub.play(context, url, current.name, ep.name)
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            playing = player.isPlaying
            position = player.currentPosition.coerceAtLeast(0)
            duration = if (player.duration == C.TIME_UNSET) 0L else player.duration
            delay(250)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            val index = vod?.episodes?.indexOfFirst { it.url == episode?.url }?.coerceAtLeast(0) ?: 0
            if (vod != null) vm.saveProgress(vod, index, player.currentPosition, player.duration.takeIf { it != C.TIME_UNSET } ?: 0)
        }
    }

    if (vod == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("播放内容不存在") }
        return
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                }
            },
            update = { view ->
                view.resizeMode = when (fit) {
                    1 -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    2 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    3 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
            modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                var lastTap = 0L
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val up = waitForUpOrCancellation()
                    if (up == null) return@awaitEachGesture
                    val dx = up.position.x - down.position.x
                    val dy = up.position.y - down.position.y
                    when {
                        abs(dx) > 24f && abs(dx) > abs(dy) -> {
                            player.seekTo((player.currentPosition + dx.toLong() * 40).coerceAtLeast(0))
                        }
                        abs(dy) > 24f -> {
                            val next = (volume - dy / 400f).coerceIn(0f, 1f)
                            volume = next
                            player.volume = next
                        }
                        else -> {
                            val now = android.os.SystemClock.elapsedRealtime()
                            if (now - lastTap < 300L) {
                                val seek = if (up.position.x < size.width / 2) -10_000L else 10_000L
                                player.seekTo((player.currentPosition + seek).coerceAtLeast(0))
                                lastTap = 0L
                            } else {
                                lastTap = now
                                controls = !controls
                            }
                        }
                    }
                }
            },
        )

        AnimatedVisibility(visible = controls, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x99000000), Color.Transparent, Color(0xCC000000))))) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { actions.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Color.White) }
                    Column(Modifier.weight(1f)) {
                        Text(vod.name, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(episode?.name.orEmpty(), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { showEpisodes = true }) { Icon(Icons.Default.Tune, "选集", tint = Color.White) }
                    IconButton(onClick = { showSettings = true }) { Icon(Icons.Default.Settings, "设置", tint = Color.White) }
                    IconButton(onClick = {
                        val params = android.app.PictureInPictureParams.Builder().build()
                        (context as? Activity)?.enterPictureInPictureMode(params)
                    }) { Text("画中画", color = Color.White, style = MaterialTheme.typography.labelSmall) }
                }

                Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(40.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = {
                        val idx = vod.episodes.indexOfFirst { it.url == episode?.url }
                        if (idx > 0) episode = vod.episodes[idx - 1]
                    }) { Icon(Icons.Default.SkipPrevious, "上一集", tint = Color.White, modifier = Modifier.size(36.dp)) }
                    IconButton(onClick = { if (player.isPlaying) player.pause() else player.play() }) {
                        Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "暂停" else "播放", tint = Color.White, modifier = Modifier.size(44.dp))
                    }
                    IconButton(onClick = {
                        val idx = vod.episodes.indexOfFirst { it.url == episode?.url }
                        if (idx >= 0 && idx < vod.episodes.size - 1) episode = vod.episodes[idx + 1]
                    }) { Icon(Icons.Default.SkipNext, "下一集", tint = Color.White, modifier = Modifier.size(36.dp)) }
                }

                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp)) {
                    Slider(
                        value = if (duration > 0) position.coerceAtMost(duration).toFloat() else 0f,
                        onValueChange = { player.seekTo(it.toLong()) },
                        valueRange = 0f..(duration.takeIf { it > 0 } ?: 1).toFloat(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(formatTime(position), color = Color.White, style = MaterialTheme.typography.labelSmall)
                        Text(formatTime(duration), color = Color.White, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        if (error != null) {
            Surface(color = Color(0xCC000000), shape = RoundedCornerShape(12.dp), modifier = Modifier.align(Alignment.Center).padding(32.dp)) {
                Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(error!!, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = { actions.go("subscription") }) { Text("去导入订阅") }
                }
            }
        }

        if (showEpisodes) {
            AlertDialog(
                onDismissRequest = { showEpisodes = false },
                title = { Text("选集") },
                text = {
                    LazyColumn {
                        items(vod.episodes) { ep ->
                            Text(ep.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().padding(10.dp).clickable {
                                episode = ep; showEpisodes = false
                            })
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showEpisodes = false }) { Text("关闭") } },
            )
        }

        if (showSettings) {
            AlertDialog(
                onDismissRequest = { showSettings = false },
                title = { Text("播放设置") },
                text = {
                    Column {
                        Text("倍速", style = MaterialTheme.typography.titleSmall)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)) { s ->
                                androidx.compose.material3.FilterChip(selected = speed == s, onClick = {
                                    speed = s; player.setPlaybackSpeed(s); vm.repo.prefs.playerSpeed = s
                                }, label = { Text("${s}x") })
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("画面比例", style = MaterialTheme.typography.titleSmall)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("自适应", "拉伸", "填充", "裁剪").forEachIndexed { i, label ->
                                item {
                                    androidx.compose.material3.FilterChip(selected = fit == i, onClick = {
                                        fit = i; vm.repo.prefs.playerFit = i
                                    }, label = { Text(label) })
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("音量 ${(volume * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                        Slider(value = volume, onValueChange = { volume = it; player.volume = it })
                    }
                },
                confirmButton = { TextButton(onClick = { showSettings = false }) { Text("完成") } },
            )
        }
    }
}

@Composable
fun LivePlayerPage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    val context = LocalContext.current
    val player = remember { PlayerHub.get(context) }
    val channel = vm.liveChannel
    var controls by remember { mutableStateOf(true) }

    LaunchedEffect(channel) {
        if (channel != null && !channel.url.startsWith("demo://")) PlayerHub.play(context, channel.url, channel.name, "直播")
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx -> PlayerView(ctx).apply { this.player = player; useController = false } },
            modifier = Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { controls = !controls } },
        )
        AnimatedVisibility(visible = controls, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x99000000), Color.Transparent, Color(0x99000000))))) {
                Row(Modifier.padding(12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { actions.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Color.White) }
                    Text(channel?.name ?: "直播", color = Color.White, style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    if (channel?.url?.startsWith("demo://") == true) "演示频道：导入你的直播源后即可播放" else "直播中",
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.align(Alignment.BottomStart).padding(20.dp),
                )
            }
        }
    }
}
