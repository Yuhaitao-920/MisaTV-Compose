package com.misatv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * 播放器页：对齐上游 player_page.dart 的内置播放器 + 控制层。
 * 画面经 mpv --wid 内嵌进应用窗口（EmbeddedVideoSurface），控制层叠在画面上方
 * （进度/暂停/跳转/音量/倍速/字幕/弹幕/选集/线路），全部通过 mpv JSON IPC。
 * HWND 取不到时回退独立 mpv 窗口，画面区显示海报占位，控制仍可用。
 */
@Composable
fun PlayerPage(appState: AppState, route: NavRoute.Player) {
    val vod = route.vod
    val flags = remember(vod) { vod.flags().ifEmpty { listOf(route.flag) } }
    var selectedFlag by remember { mutableStateOf(route.flag.ifBlank { flags.firstOrNull() ?: "播放" }) }
    var epIndex by remember { mutableIntStateOf(route.episodeIndex) }
    val episodes = remember(vod, selectedFlag) {
        val f = vod.episodes.filter { it.flag == selectedFlag }
        if (f.isNotEmpty()) f else vod.episodes
    }
    var controller by remember { mutableStateOf<MpvController?>(null) }
    var status by remember { mutableStateOf("正在取链…") }
    var isPaused by remember { mutableStateOf(false) }
    var position by remember { mutableFloatStateOf(0f) }
    var duration by remember { mutableFloatStateOf(0f) }
    var speed by remember { mutableFloatStateOf(1f) }
    var volume by remember { mutableFloatStateOf(100f) }
    var subtitleName by remember { mutableStateOf("") }
    var showSubtitleSearch by remember { mutableStateOf(false) }
    var showDanmaku by remember { mutableStateOf(false) }
    // 内置播放器：画布 HWND 就绪（非 0）才起播；取不到则 hwnd=0 回退独立窗口。
    var embeddedHwnd by remember { mutableLongStateOf(0L) }
    var playToken by remember { mutableIntStateOf(0) }

    // ===== 对齐上游 player_page.dart 播放器菜单的 9 项能力 =====
    // 菜单面板：选集/线路/画面比例/音轨/字幕/弹幕/倍速/跳过/设置（上游 PlayerMenuEntry）。
    var menu by remember { mutableStateOf<String?>(null) } // 当前打开的二级菜单
    var aspect by remember { mutableStateOf("auto") }       // 画面比例
    var audioTracks by remember { mutableStateOf<List<Pair<Int, String>>>(emptyList()) }
    var audioTrackId by remember { mutableIntStateOf(0) }
    var danmakuEnabled by remember { mutableStateOf(true) }
    var sleepMinutes by remember { mutableIntStateOf(0) }   // 睡眠定时（分钟，0=关）
    var fullscreen by remember { mutableStateOf(false) }      // 窗口最大化（对齐上游 _fullscreen）
    val settings by appState.settings.collectAsState()

    // 画面比例可用项（对齐上游 PlayerFit）
    val aspectOptions = listOf("auto" to "自动", "16:9" to "16:9", "4:3" to "4:3", "16:10" to "16:10", "fill" to "填充")

    // 当前集的地址：优先剧集 url，否则用 route.playId
    fun currentPlayId(): String = episodes.getOrNull(epIndex)?.url?.ifBlank { null } ?: route.playId

    fun switchEpisode(delta: Int) {
        val next = (epIndex + delta).coerceIn(0, episodes.size - 1)
        if (next != epIndex) { epIndex = next; playToken += 1 }
    }

    fun startPlay(hwnd: Long = embeddedHwnd) {
        status = "正在取链…"
        appState.playWithControl(
            route.site, selectedFlag, currentPlayId(),
            "${vod.name} · ${episodes.getOrNull(epIndex)?.name.orEmpty()}",
            hwnd = hwnd,
            onResult = { res ->
                res.onSuccess { ctrl ->
                    if (ctrl != null) {
                        controller = ctrl
                        status = if (hwnd != 0L) "播放中（内置播放器）" else "播放中（本机 mpv）"
                    } else status = "已交给本机播放器"
                }.onFailure { e -> status = "取链失败: ${e.message?.take(40)}" }
            },
        )
    }

    // 画布首次拿到 HWND 后起播；换集/重播由 playToken 显式触发（此时用已缓存的 HWND）。
    LaunchedEffect(embeddedHwnd, playToken) {
        if (embeddedHwnd != 0L || playToken > 0) startPlay(embeddedHwnd)
    }

    // 睡眠定时（对齐上游）：到点暂停播放。
    LaunchedEffect(sleepMinutes, controller) {
        if (sleepMinutes <= 0) return@LaunchedEffect
        val c = controller ?: return@LaunchedEffect
        delay(sleepMinutes * 60_000L)
        c.pauseForSleep()
        status = "睡眠定时到，已暂停播放"
    }

    // 进度轮询
    LaunchedEffect(controller) {
        val c = controller ?: return@LaunchedEffect
        val settings = appState.settings.value
        val intro = settings.skipIntroSec.toDouble()
        val outro = settings.skipOutroSec.toDouble()
        var introApplied = false
        var outroApplied = false
        // IPC 连接在后台线程进行；状态跟随真实连接结果，不再无条件显示"播放中"。
        val connectDeadline = System.currentTimeMillis() + 18_000
        while (true) {
            status = when {
                c.isConnected() -> if (embeddedHwnd != 0L) "播放中（内置播放器）" else "播放中（本机 mpv）"
                System.currentTimeMillis() > connectDeadline -> "控制未连接（播放器仍在播放）"
                else -> "播放器控制连接中…"
            }
            val d = c.duration(); val p = c.timePos()
            if (d > 0) { duration = d.toFloat(); position = p.toFloat().coerceIn(0f, d.toFloat()) }
            isPaused = c.paused()
            // 跳过片头片尾（设置页配置，真实作用于 mpv IPC）。
            if (intro > 0 && !introApplied && d > 1 && p < intro) {
                c.seek(intro.coerceAtMost(d - 1))
                introApplied = true
                DesktopLog.log("Player", "已跳过片头 $intro 秒")
            }
            if (outro > 0 && !outroApplied && d > 1 && p > 0 && d - p <= outro) {
                c.seek((d - 0.5).coerceAtLeast(0.0))
                outroApplied = true
                DesktopLog.log("Player", "已跳过片尾 $outro 秒")
            }
            delay(500)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            controller?.send("quit")
            appState.closeScanSession()
        }
    }

    // ===== 主窗口：只画 mpv 视频画面（铺满），不叠任何 Compose 控件 =====
    // mpv 通过 --wid 把画面渲染进 AWT Canvas 的原生 HWND（heavyweight），它会盖住同窗口内
    // 所有 Compose 绘制层。控制层交由独立透明置顶窗口（PlayerOverlayHost）渲染，才能真正
    // 悬浮在画面之上——对齐上游 player_page.dart 的全屏控制层。
    Box(modifier = Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
        EmbeddedVideoSurface(
            modifier = Modifier.fillMaxSize(),
            onHwnd = { h -> if (h != 0L && embeddedHwnd != h) embeddedHwnd = h },
        )
        if (embeddedHwnd == 0L) {
            NetImage(vod.pic, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(modifier = Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f)))
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            ) {
                IconButton(onClick = { playToken += 1 }) {
                    Icon(Icons.Filled.PlayArrow, "播放", tint = AppColors.Primary, modifier = Modifier.size(48.dp))
                }
                Text(status, color = androidx.compose.ui.graphics.Color.White, fontSize = 12.sp)
                Text("内嵌画面初始化中 · 稍后自动播放",
                    color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
            }
        }
    }

    // ===== 悬浮控制层：交给独立透明置顶窗口渲染，浮在视频之上（上游全屏效果）=====
    // 该 lambda 捕获 PlayerPage 的稳定 remember 状态对象，状态变化会自动触发悬浮窗口重组。
    LaunchedEffect(Unit) { PlayerOverlayHost.active.value = true }
    DisposableEffect(Unit) {
        onDispose { PlayerOverlayHost.hide() }
    }
    PlayerOverlayHost.content = {
        Box(
            modifier = Modifier.fillMaxSize()
                .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null) {
                    // 点击画面切换播放/暂停（对齐上游 tap 行为）。
                    if (controller?.isConnected() == true) controller?.togglePause() else playToken += 1
                },
        ) {
            // 顶栏：返回 + 标题/副标题 + 置顶/小窗/列表/最小化/退出
            Column(
                modifier = Modifier.fillMaxWidth().align(Alignment.TopStart)
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.82f),
                            androidx.compose.ui.graphics.Color.Transparent)))
                    .padding(horizontal = 8.dp, vertical = 10.dp)
                    .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null) { },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { PlayerOverlayHost.hide(); appState.popRoute() }) {
                        Icon(Icons.Filled.ArrowBack, "返回", tint = androidx.compose.ui.graphics.Color.White)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(vod.name, color = androidx.compose.ui.graphics.Color.White,
                            fontSize = 16.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${episodes.getOrNull(epIndex)?.name.orEmpty()} · ${route.site.displayName} · $selectedFlag" +
                                if (aspect != "auto") " · $aspect" else "",
                            color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.72f),
                            fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = {
                        val on = PlayerWindowActions.toggleAlwaysOnTop()
                        status = if (on) "窗口已置顶（仅本次播放）" else "已取消窗口置顶"
                    }) { Icon(Icons.Filled.PushPin, "置顶", tint = androidx.compose.ui.graphics.Color.White) }
                    IconButton(onClick = { PlayerWindowActions.togglePip() }) {
                        Icon(Icons.Filled.PictureInPictureAlt, "小窗", tint = androidx.compose.ui.graphics.Color.White)
                    }
                    IconButton(onClick = { menu = "选集" }) {
                        Icon(Icons.Filled.FormatListBulleted, "播放列表", tint = androidx.compose.ui.graphics.Color.White)
                    }
                    IconButton(onClick = { PlayerWindowActions.minimize() }) {
                        Icon(Icons.Filled.Remove, "最小化", tint = androidx.compose.ui.graphics.Color.White)
                    }
                    IconButton(onClick = { PlayerOverlayHost.hide(); appState.popRoute() }) {
                        Icon(Icons.Filled.PowerSettingsNew, "退出播放", tint = androidx.compose.ui.graphics.Color.White)
                    }
                }
            }

            // 中央三键：快退 10 秒 / 播放暂停 / 快进 10 秒（半透明圆形，对齐上游 _roundButton）
            Row(modifier = Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
                RoundControl(52.dp, Icons.Filled.Replay10, "快退10秒") { controller?.seekBy(-10.0) }
                Spacer(Modifier.width(22.dp))
                RoundControl(72.dp, if (isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause, "播放/暂停") {
                    if (controller?.isConnected() == true) controller?.togglePause() else playToken += 1
                }
                Spacer(Modifier.width(22.dp))
                RoundControl(52.dp, Icons.Filled.Forward10, "快进10秒") { controller?.seekBy(10.0) }
            }

            // 底栏：进度条 + 图标控制条（对齐上游 _bottomBar）
            Column(
                modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(androidx.compose.ui.graphics.Color.Transparent,
                            androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.88f))))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null) { },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(fmt(position), color = androidx.compose.ui.graphics.Color.White, fontSize = 11.sp)
                    Spacer(Modifier.width(8.dp))
                    Slider(value = position, valueRange = 0f..(duration.coerceAtLeast(1f)),
                        onValueChange = { position = it },
                        onValueChangeFinished = { controller?.seek(position.toDouble()) },
                        modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Text(fmt(duration), color = androidx.compose.ui.graphics.Color.White, fontSize = 11.sp)
                }
                Spacer(Modifier.height(2.dp))
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { switchEpisode(-1) }) {
                        Icon(Icons.Filled.SkipPrevious, "上一集", tint = androidx.compose.ui.graphics.Color.White)
                    }
                    IconButton(onClick = {
                        if (controller?.isConnected() == true) controller?.togglePause() else playToken += 1
                    }) {
                        Icon(if (isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause, "播放/暂停",
                            tint = androidx.compose.ui.graphics.Color.White)
                    }
                    IconButton(onClick = { switchEpisode(1) }) {
                        Icon(Icons.Filled.SkipNext, "下一集", tint = androidx.compose.ui.graphics.Color.White)
                    }
                    IconButton(onClick = { playToken += 1 }) {
                        Icon(Icons.Filled.Refresh, "刷新取流", tint = androidx.compose.ui.graphics.Color.White)
                    }
                    Icon(Icons.Filled.VolumeUp, null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(16.dp))
                    Slider(value = volume, valueRange = 0f..100f,
                        onValueChange = { volume = it; controller?.setVolume(volume.toInt()) },
                        modifier = Modifier.width(80.dp))
                    Spacer(Modifier.width(8.dp))
                    BarIconButton(Icons.Filled.ChatBubbleOutline, "弹幕") { menu = "弹幕" }
                    BarIconButton(Icons.Filled.Subtitles, "字幕") { menu = "字幕" }
                    BarIconButton(Icons.Filled.ContentCut, "跳过") { menu = "跳过" }
                    BarIconButton(Icons.Filled.AspectRatio, "画面比例") { menu = "画面比例" }
                    BarIconButton(Icons.Filled.GraphicEq, "音轨") { menu = "音轨" }
                    BarIconButton(Icons.Filled.Tune, "倍速") { menu = "倍速" }
                    BarIconButton(Icons.Filled.Settings, "设置") { menu = "设置" }
                    BarIconButton(
                        if (fullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                        "全屏",
                    ) {
                        fullscreen = PlayerWindowActions.toggleFullscreen()
                    }
                }
            }

            if (status.isNotBlank() && !status.startsWith("播放中")) {
                Text(status, color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.75f),
                    fontSize = 11.sp, modifier = Modifier.align(Alignment.TopCenter).padding(top = 54.dp))
            }

            if (menu != null) {
                PlayerMenuPanel(
                    menu = menu!!,
                    controller = controller,
                    speed = speed, onSpeed = { speed = it }, speedOptions = PlayerSpeedOptions,
                    aspect = aspect, aspectOptions = aspectOptions, onAspect = { a ->
                        aspect = a; controller?.setAspect(a)
                    },
                    audioTracks = audioTracks, audioTrackId = audioTrackId,
                    onAudioTrack = { id -> audioTrackId = id; controller?.selectAudioTrack(id) },
                    onRefreshAudio = { val c = controller; if (c != null) { audioTracks = c.audioTracks(); audioTrackId = c.audioTrackId() } },
                    danmakuEnabled = danmakuEnabled, onDanmakuToggle = { danmakuEnabled = it },
                    settings = settings, appState = appState,
                    sleepMinutes = sleepMinutes, onSleepMinutes = { sleepMinutes = it },
                    onPickSubtitle = {
                        val c = controller
                        if (c != null && c.isConnected()) {
                            pickSubtitle()?.let { path ->
                                if (c.subAdd(path)) subtitleName = java.io.File(path).name
                                else status = "字幕加载失败：文件不可读或 IPC 异常"
                            }
                        } else status = "控制未连接，无法加载字幕（请等 mpv 连接或重播）"
                    },
                    onSubtitleOff = { controller?.subDisable(); subtitleName = "" },
                    onSubtitleSearch = { showSubtitleSearch = true },
                    onDanmakuSearch = { showDanmaku = true },
                    onClose = { menu = null },
                )
            }        }
    }

    // ===== 对话框：字幕搜索 / 弹幕搜索 / 二级菜单面板（独立 Dialog/Box，不受 HWND 影响）=====
    if (showSubtitleSearch) {
        SubtitleSearchDialog(
            defaultTitle = vod.name,
            onDismiss = { showSubtitleSearch = false },
            onPicked = { path ->
                val c = controller
                if (c != null && c.isConnected()) {
                    if (c.subAdd(path)) {
                        subtitleName = java.io.File(path).name
                        status = "已加载网络字幕：${java.io.File(path).name}"
                    } else status = "字幕加载失败：文件不可读或 IPC 异常"
                } else status = "控制未连接，无法加载字幕（请等 mpv 连接或重播）"
                showSubtitleSearch = false
            },
        )
    }

    if (showDanmaku) {
        DanmakuDialog(
            defaultTitle = vod.name,
            onDismiss = { showDanmaku = false },
            onLoaded = { path, count ->
                val c = controller
                if (c != null && c.isConnected()) {
                    if (c.subAdd(path)) {
                        status = "已加载弹幕：$count 条（mpv 叠层）"
                        DesktopLog.log("Player", "弹幕已挂载: $path")
                    } else status = "弹幕加载失败：IPC 异常"
                } else status = "控制未连接，无法加载弹幕（请等 mpv 连接或重播）"
                showDanmaku = false
            },
        )
    }


}

/** 上游播放器二级菜单：选集/线路/画面比例/音轨/字幕/弹幕/倍速/跳过/设置。 */
@Composable
private fun PlayerMenuPanel(
    menu: String,
    controller: MpvController?,
    speed: Float, onSpeed: (Float) -> Unit, speedOptions: List<Double>,
    aspect: String, aspectOptions: List<Pair<String, String>>, onAspect: (String) -> Unit,
    audioTracks: List<Pair<Int, String>>, audioTrackId: Int,
    onAudioTrack: (Int) -> Unit, onRefreshAudio: () -> Unit,
    danmakuEnabled: Boolean, onDanmakuToggle: (Boolean) -> Unit,
    settings: DesktopSettings, appState: AppState,
    sleepMinutes: Int, onSleepMinutes: (Int) -> Unit,
    onPickSubtitle: () -> Unit, onSubtitleOff: () -> Unit,
    onSubtitleSearch: () -> Unit, onDanmakuSearch: () -> Unit,
    onClose: () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.6f))
        .clickable { onClose() }, contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
        Column(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                .background(AppColors.Card).clickable(enabled = false) { }
                .padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(menu, color = AppColors.Text, fontSize = 18.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Filled.ArrowBack, "关闭", tint = AppColors.TextMuted) }
            }
            Spacer(Modifier.height(14.dp))
            LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                when (menu) {
                    "倍速" -> items(speedOptions) { r ->
                        Row(modifier = Modifier.fillMaxWidth().clickable {
                            onSpeed(r.toFloat()); controller?.setSpeed(r)
                        }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = speed == r.toFloat(), onClick = {
                                onSpeed(r.toFloat()); controller?.setSpeed(r)
                            })
                            Text("${r}x", color = AppColors.Text, fontSize = 14.sp)
                        }
                    }
                    "画面比例" -> items(aspectOptions) { (key, label) ->
                        Row(modifier = Modifier.fillMaxWidth().clickable { onAspect(key) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = aspect == key, onClick = { onAspect(key) })
                            Text(label, color = AppColors.Text, fontSize = 14.sp)
                        }
                    }
                    "音轨" -> {
                        item {
                            Button(onClick = onRefreshAudio) { Text("刷新音轨列表") }
                            Spacer(Modifier.height(8.dp))
                        }
                        if (audioTracks.isEmpty()) {
                            item { Text("当前视频只有一条音轨或未就绪，点上方刷新", color = AppColors.TextMuted, fontSize = 12.sp) }
                        } else items(audioTracks) { (id, name) ->
                            Row(modifier = Modifier.fillMaxWidth().clickable { onAudioTrack(id) }.padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = audioTrackId == id, onClick = { onAudioTrack(id) })
                                Text(name, color = AppColors.Text, fontSize = 14.sp)
                            }
                        }
                    }
                    "字幕" -> {
                        item { Button(onClick = onPickSubtitle) { Text("加载本地字幕") } }
                        item { Spacer(Modifier.height(8.dp)); Button(onClick = onSubtitleSearch) { Text("在线搜索字幕") } }
                        item { Spacer(Modifier.height(8.dp)); Button(onClick = onSubtitleOff) { Text("关闭字幕") } }
                    }
                    "弹幕" -> {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("弹幕开关", color = AppColors.Text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                Checkbox(checked = danmakuEnabled, onCheckedChange = onDanmakuToggle)
                            }
                        }
                        item { Spacer(Modifier.height(8.dp)); Button(onClick = onDanmakuSearch) { Text("加载在线弹幕") } }
                        item { Text("弹幕由 mpv libass 渲染；开关仅控制是否显示。", color = AppColors.TextMuted, fontSize = 11.sp) }
                    }
                    "跳过" -> {
                        item {
                            Text("片头跳过（秒）当前 ${settings.skipIntroSec} · 片尾跳过（秒）当前 ${settings.skipOutroSec}",
                                color = AppColors.Text, fontSize = 13.sp)
                            Spacer(Modifier.height(8.dp))
                            Text("在「设置 → 播放设置」中精确设置片头/片尾秒数，播放时自动生效。",
                                color = AppColors.TextMuted, fontSize = 12.sp)
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = { appState.pushRoute(NavRoute.SettingsSub(SettingsSubKind.PlayerSettings)) }) {
                                Text("去播放设置")
                            }
                        }
                    }
                    else -> { // 设置：睡眠定时 + 截图 + 快捷键说明
                        item {
                            Text("睡眠定时（分钟）", color = AppColors.Text, fontSize = 14.sp)
                            Spacer(Modifier.height(6.dp))
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                listOf(0, 15, 30, 45, 60, 90).forEach { m ->
                                    Button(onClick = { onSleepMinutes(m) }) { Text(if (m == 0) "关" else "$m 分") }
                                    Spacer(Modifier.width(6.dp))
                                }
                            }
                            if (sleepMinutes > 0) Text("已设置：$sleepMinutes 分钟后暂停（退出播放页失效）",
                                color = AppColors.Primary, fontSize = 11.sp)
                        }
                        item { Spacer(Modifier.height(10.dp)); Button(onClick = { controller?.screenshot() }) { Text("画面截图") } }
                        item { Spacer(Modifier.height(8.dp)); Text("快捷键：空格 播放/暂停 · ←/→ 快退快进 · F 全屏 · Esc 返回",
                            color = AppColors.TextMuted, fontSize = 11.sp) }
                    }
                }
            }
        }
    }
}

/** 中央圆形控制按钮（对齐上游 _roundButton：半透明白底 + 白色图标）。 */
@Composable
private fun RoundControl(
    size: androidx.compose.ui.unit.Dp,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier.size(size)
            .clip(RoundedCornerShape(size / 2))
            .background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.14f))
            .border(1.dp, androidx.compose.ui.graphics.Color.White.copy(alpha = 0.28f), RoundedCornerShape(size / 2))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(size * 0.46f))
    }
}

/** 底栏图标按钮（对齐上游 IconButton：白色图标）。 */
@Composable
private fun BarIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick) {
        Icon(icon, desc, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(20.dp))
    }
}

/**
 * 窗口操作（对齐上游 player_page.dart 顶栏的置顶 / 小窗 / 最小化 / 全屏）。
 * 通过 AWT Frame 直接操作顶层窗口，零新依赖；找不到窗口时安全返回 false。
 */
private object PlayerWindowActions {
    private fun frame(): java.awt.Frame? = java.awt.Frame.getFrames().firstOrNull { it.isVisible }

    fun toggleAlwaysOnTop(): Boolean {
        val f = frame() ?: return false
        val next = !f.isAlwaysOnTop
        f.isAlwaysOnTop = next
        return next
    }

    fun togglePip() {
        val f = frame() ?: return
        if (f.width > 800) f.setSize(560, 360) else f.setSize(1440, 900)
    }

    fun minimize() {
        frame()?.extendedState = java.awt.Frame.ICONIFIED
    }

    fun toggleFullscreen(): Boolean {
        val f = frame() ?: return false
        val next = f.extendedState != java.awt.Frame.MAXIMIZED_BOTH
        f.extendedState = if (next) java.awt.Frame.MAXIMIZED_BOTH else java.awt.Frame.NORMAL
        return next
    }
}

private val PlayerSpeedOptions = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 2.0, 3.0)

private fun String.orElseBlank(): String = if (this.isBlank()) "" else "· $this"
private fun fmt(seconds: Float): String {
    val s = seconds.toInt(); return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

/** 弹出系统文件对话框选外挂字幕文件；取消返回 null。JFileChooser 为 JDK 自带，零新依赖。 */
private fun pickSubtitle(): String? {
    return try {
        val chooser = javax.swing.JFileChooser().apply {
            dialogTitle = "选择外挂字幕"
            fileSelectionMode = javax.swing.JFileChooser.FILES_ONLY
            fileFilter = javax.swing.filechooser.FileNameExtensionFilter(
                "字幕文件 (srt/ass/ssa/vtt/sub)", "srt", "ass", "ssa", "vtt", "sub",
            )
        }
        val result = chooser.showOpenDialog(null)
        if (result == javax.swing.JFileChooser.APPROVE_OPTION) chooser.selectedFile?.absolutePath else null
    } catch (e: Exception) {
        DesktopLog.warn("Player", "字幕选择对话框失败: ${e.message}")
        null
    }
}
