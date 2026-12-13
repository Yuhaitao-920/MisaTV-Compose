package com.misatv.compose.ui

import android.app.Activity
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Help
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Brightness4
import androidx.compose.material.icons.filled.Brightness7
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeMute
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.misatv.compose.data.Episode
import com.misatv.compose.data.LiveChannel
import com.misatv.compose.data.Vod
import com.misatv.compose.danmaku.DanmakuCandidate
import com.misatv.compose.danmaku.DanmakuOverlay
import com.misatv.compose.danmaku.DanmakuSettings
import com.misatv.compose.danmaku.DanmakuUtil
import com.misatv.compose.subtitle.SubtitleQuery
import com.misatv.compose.subtitle.SubtitleOverlay
import com.misatv.compose.player.PlayerHub
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

// ─────────────────────────────────────────────────────────────────────────────
// 播放器页面 — 1:1 对齐上游 lib__ui__pages__player_page.dart
// 顶栏渐变 / 中部圆形控制 / 底部控制栏 / 音量 HUD / 详情浮层 / 弹幕层
// ─────────────────────────────────────────────────────────────────────────────

private fun fmtTime(ms: Long): String {
    if (ms <= 0) return "00:00"
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%02d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

/**
 * issue #81：倍速改为「点一次升一档、到顶循环」的常驻按钮，不再只藏在设置面板里。
 * 档位 0.5 → 0.75 → 1 → 1.25 → 1.5 → 2 → 2.5 → 3 → 回到 0.5。
 */
private val PLAYER_SPEED_STEPS = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 2.5f, 3f)

/** 返回比当前大一档的倍速；已到顶（或不在档位上）则回到最小档。 */
private fun nextPlayerSpeed(current: Float): Float {
    for (s in PLAYER_SPEED_STEPS) if (s > current + 0.001f) return s
    return PLAYER_SPEED_STEPS.first()
}

/** 倍速文案：整数档显示「2x」，小数档显示「1.25x」。 */
private fun formatSpeed(speed: Float): String =
    if (kotlin.math.abs(speed - speed.toInt()) < 0.001f) "${speed.toInt()}x" else "${speed}x"

private val playerTopGradient = Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent))
private val playerBottomGradient = Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))

/** 统一「强制横屏全屏」：播放器与网盘登录返回共用，避免各写一套时序不一致导致登录返回不横屏。 */
internal fun forceLandscape(activity: Activity) {
    fun apply() {
        runCatching {
            // v75：与 forcePortrait 对称，必须用「强制」LANDSCAPE 而非 SENSOR_LANDSCAPE。
            // SENSOR_LANDSCAPE 跟随传感器/受用户旋转锁影响，在部分 ROM 与横屏物理设备上
            // 设置了也不会真正转横屏——这正是「网盘登录返回不横屏 / 竖屏全屏按钮没反应」的根因。
            activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            val w = activity.window
            val p = w.attributes
            @Suppress("DEPRECATION")
            p.flags = p.flags or WindowManager.LayoutParams.FLAG_FULLSCREEN
            w.attributes = p
            WindowCompat.getInsetsController(w, w.decorView)?.let { c ->
                c.hide(WindowInsetsCompat.Type.systemBars())
                c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
            com.misatv.compose.RuntimeLog.log(
                "Orientation",
                "forceLandscape applied requested=${activity.requestedOrientation} finishing=${activity.isFinishing}",
            )
        }.onFailure { com.misatv.compose.RuntimeLog.warn("Player", "强制横屏失败: ${it.message}") }
    }
    apply()
    // 网盘登录成功返回时，登录页退场动画/系统栏恢复可能覆盖首次方向申请；
    // 延迟补一次，确保最终停在横屏。Activity 已销毁则跳过。
    activity.window.decorView.postDelayed({
        if (!activity.isFinishing && !activity.isDestroyed) apply()
    }, 260L)
}

/** 统一恢复竖屏 + 系统栏（离开播放器/直播页时调用）。 */
internal fun forcePortrait(activity: Activity) {
    runCatching {
        // 用 PORTRAIT 强制竖屏，不能用 USER：USER 跟随传感器/用户偏好，
        // 横屏物理方向或自动旋转开时从 SENSOR_LANDSCAPE 切过去不会真正竖屏，
        // 表现为「点竖屏/全屏按钮没效果」。
        activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        val p = activity.window.attributes
        @Suppress("DEPRECATION")
        p.flags = p.flags and WindowManager.LayoutParams.FLAG_FULLSCREEN.inv()
        p.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        activity.window.attributes = p
        WindowCompat.getInsetsController(activity.window, activity.window.decorView)?.show(WindowInsetsCompat.Type.systemBars())
    }
}

/** 圆形播放按钮：黑底 42% + CircleShape，icon 尺寸为按钮的 0.5。 */
@Composable
private fun RoundButton(
    icon: ImageVector,
    size: Int = 52,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    Surface(
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.42f),
        modifier = Modifier.size(size.dp),
    ) {
        Box(
            Modifier.fillMaxSize().clickable(enabled = enabled) { onClick?.invoke() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (enabled) Color.White else Color.White.copy(alpha = 0.24f),
                modifier = Modifier.size((size * 0.5f).dp),
            )
        }
    }
}

/** 底栏「图标 + 文字」动作，active 时高亮为主题色。 */
@Composable
private fun BarAction(
    icon: ImageVector,
    label: String,
    active: Boolean = false,
    compact: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val tint = if (active) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.78f)
    Column(
        Modifier
            .width(if (compact) 36.dp else 64.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(interactionSource = interaction, indication = null) { onClick() }
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(if (compact) 17.dp else 20.dp))
        Spacer(Modifier.height(if (compact) 2.dp else 3.dp))
        Text(
            label,
            color = tint,
            fontSize = if (compact) 9.sp else 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 单行控制栏里的紧凑图标按钮（图标 + 短标签，竖屏用，避开 IconButton 的 48dp 最小触控尺寸）。 */
@Composable
private fun BarIcon(
    icon: ImageVector,
    label: String,
    compact: Boolean = true,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        Modifier
            .width(if (compact) 36.dp else 56.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(interactionSource = interaction, indication = null) { onClick() }
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = label, tint = Color.White.copy(alpha = 0.78f),
            modifier = Modifier.size(if (compact) 17.dp else 20.dp))
        Spacer(Modifier.height(if (compact) 2.dp else 3.dp))
        Text(label, color = Color.White.copy(alpha = 0.78f),
            fontSize = if (compact) 9.sp else 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 「更多」二级面板里的一行：图标 + 文字 + 点击。 */
@Composable
private fun ListItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.onSurface.copy(0.8f),
            modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** 系统媒体音量的当前比例 0..1（用户要求滑动音量完全跟随系统）。 */
private fun systemVolumeRatio(context: android.content.Context): Float {
    val am = context.getSystemService(android.content.Context.AUDIO_SERVICE) as? android.media.AudioManager
        ?: return 1f
    val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    return (am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC).toFloat() / max).coerceIn(0f, 1f)
}

/** 设置系统媒体音量比例 0..1；flags=0 表示不弹系统音量条，用我们自己的 HUD 即可。 */
private fun setSystemVolumeRatio(context: android.content.Context, ratio: Float) {
    val am = context.getSystemService(android.content.Context.AUDIO_SERVICE) as? android.media.AudioManager
        ?: return
    val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    val idx = (ratio.coerceIn(0f, 1f) * max).toInt().coerceIn(0, max)
    am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, idx, 0)
}

/** 当前 Activity 窗口亮度 0..1；screenBrightness<0 表示跟随系统，此时取系统亮度值。 */
private fun windowBrightness(context: android.content.Context): Float {
    val act = context as? android.app.Activity ?: return 0.5f
    val lp = act.window.attributes
    if (lp.screenBrightness >= 0f) return lp.screenBrightness.coerceIn(0f, 1f)
    return runCatching {
        android.provider.Settings.System.getInt(
            context.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS
        ).toFloat() / 255f
    }.getOrDefault(0.5f).coerceIn(0.05f, 1f)
}

/** 设置当前窗口亮度（仅本应用窗口，关掉页面后随 window 销毁恢复系统亮度，不写系统设置）。 */
private fun setWindowBrightness(context: android.content.Context, ratio: Float) {
    val act = context as? android.app.Activity ?: return
    val w = act.window
    val p = w.attributes
    p.screenBrightness = ratio.coerceIn(0.05f, 1f) // 下限 5%，避免全黑看不到画面还以为坏了
    w.attributes = p
}

/** 左半屏上下滑调亮度时的短暂提示。 */
@Composable
private fun BrightnessHud(brightness: Float, visible: Boolean) {
    val alpha by animateFloatAsState(if (visible) 1f else 0f, label = "briHud")
    val icon = if (brightness < 0.5f) Icons.Default.Brightness4 else Icons.Default.Brightness7
    Surface(color = Color.Black.copy(alpha = 0.62f), shape = RoundedCornerShape(18.dp), modifier = Modifier.alpha(alpha)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Box(Modifier.width(132.dp).height(4.dp).clip(RoundedCornerShape(3.dp))) {
                LinearProgressIndicator(
                    progress = { brightness.coerceIn(0f, 1f) },
                    color = Color.White,
                    trackColor = Color.White.copy(alpha = 0.24f),
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.width(10.dp))
            Text("${(brightness * 100).toInt()}%", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.W600)
        }
    }
}

/** 快捷键 / 滚轮调音量时短暂出现的音量提示（1:1 volume_hud.dart）。 */
@Composable
private fun VolumeHud(volume: Float, visible: Boolean) {
    val alpha by animateFloatAsState(if (visible) 1f else 0f, label = "volHud")
    val icon = if (volume <= 0.001f) Icons.Default.VolumeMute
               else if (volume < 0.5f) Icons.Default.VolumeDown
               else Icons.Default.VolumeUp
    Surface(
        color = Color.Black.copy(alpha = 0.62f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.alpha(alpha),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Box(Modifier.width(132.dp).height(4.dp).clip(RoundedCornerShape(3.dp))) {
                LinearProgressIndicator(
                    progress = { volume.coerceIn(0f, 1f) },
                    color = Color.White,
                    trackColor = Color.White.copy(alpha = 0.24f),
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.width(10.dp))
            Text("${(volume * 100).toInt()}%", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.W600)
        }
    }
}

/** 拖动进度时的 HUD：一片式大字时间提示。 */
@Composable
private fun SeekHud(visible: Boolean, timeMs: Long, deltaMs: Long) {
    val alpha by animateFloatAsState(if (visible) 1f else 0f, label = "seekHud")
    Surface(color = Color.Black.copy(alpha = 0.72f), shape = RoundedCornerShape(16.dp), modifier = Modifier.alpha(alpha)) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(fmtTime(timeMs), color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text(
                (if (deltaMs >= 0) "+" else "-") + fmtTime(abs(deltaMs)),
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 12.sp,
            )
        }
    }
}

@OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)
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
    var controlsFocusHolding by remember { mutableStateOf(false) }
    // v137：对齐上游 chrome_auto_hide.dart——遥控器焦点落在控制栏里时不自动收起。
    val chromeAutoHide = remember {
        com.misatv.compose.player.PlayerChromeAutoHide(onHide = { controls = false }, isPlaying = { playing })
    }
    DisposableEffect(Unit) { onDispose { chromeAutoHide.dispose() } }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var buffered by remember { mutableLongStateOf(0L) }
    // 音量完全跟随系统媒体音量：初值取系统音量，播放器自身音量保持 1.0。
    var volume by remember { mutableFloatStateOf(systemVolumeRatio(context)) }
    var brightness by remember { mutableFloatStateOf(windowBrightness(context)) }
    var speed by remember { mutableFloatStateOf(vm.repo.prefs.playerSpeed) }
    var fit by remember { mutableIntStateOf(vm.repo.prefs.playerFit) }
    var showEpisodes by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showLines by remember { mutableStateOf(false) }
    // issue #81：低频功能收进「更多」二级面板，底栏只留高频按钮。
    var showMore by remember { mutableStateOf(false) }
    // issue #76：选集侧栏 / 更多面板打开时，底层控制栏与播放画面让出焦点，避免遥控器光标在两者间乱跳。
    val sheetOpen = showEpisodes || showMore
    val sheetFocus = remember { FocusRequester() }
    LaunchedEffect(sheetOpen) {
        if (sheetOpen) runCatching { sheetFocus.requestFocus() }
    }
    // v122 自动换线：已尝试的「线路|集签名」集合，防循环；切集/重进时清空。
    var autoTriedKeys by remember { mutableStateOf(setOf<String>()) }
    // issue #73 无缝预加载：本集是否已触发下一集预取（每集只触发一次，换集/回看重置）。
    var prefetchFiredFor by remember { mutableStateOf("") }
    var showDetailsSettings by remember { mutableStateOf(false) }
    var showDanmakuSettings by remember { mutableStateOf(false) }
    var showSubtitlePanel by remember { mutableStateOf(false) }
    var showSkipDialog by remember { mutableStateOf(false) }
    var showKeyHelp by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    // 睡眠定时：全局单例状态，collect 到本页用于顶栏徽标与到点暂停。对齐上游 sleep_timer。
    val sleepState by com.misatv.compose.player.SleepTimer.state.collectAsState()
    var sleepBadge by remember { mutableStateOf(com.misatv.compose.player.SleepTimer.badge()) }
    var skipIntro by remember { mutableIntStateOf(vm.repo.prefs.skipIntroSec) }
    var skipOutro by remember { mutableIntStateOf(vm.repo.prefs.skipOutroSec) }
    var skipScopeAll by remember { mutableStateOf(false) }
    var detailsVisible by remember { mutableStateOf(vm.repo.prefs.playerFit >= 0 && vm.repo.prefs.danmakuEnabled) }
    var error by remember { mutableStateOf<String?>(null) }
    var fullscreen by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(false) }
    var volumeHudVisible by remember { mutableStateOf(false) }
    var brightnessHudVisible by remember { mutableStateOf(false) }
    var seekHudVisible by remember { mutableStateOf(false) }
    // HUD 自动隐藏改用「最后交互时间戳 + 轮询收口」：手势每帧都会 setVisible(true)，
    // 若用 LaunchedEffect(visible)+delay，按住期间 delay 被反复重启导致抬手后迟迟不消失。
    // 时间戳方案不受 setState 影响，只要超过阈值没再交互就隐藏。
    var volumeHudAt by remember { mutableLongStateOf(0L) }
    var brightnessHudAt by remember { mutableLongStateOf(0L) }
    var seekHudAt by remember { mutableLongStateOf(0L) }
    var seekPreview by remember { mutableLongStateOf(0L) }
    var clock by remember { mutableStateOf("") }
    var holdFastForward by remember { mutableStateOf(false) }
    var rateBeforeHold by remember { mutableFloatStateOf(1f) }
    // 对齐上游 a980120：顶栏详情浮层显示当前视频分辨率。优先 VideoPlayerValue.size，
    // 这里等价用 Media3 的 player.videoSize；未给出有效尺寸时保持空串不显示。
    // 只在尺寸变化时更新，避免逐帧 setState。
    var resolutionLabel by remember { mutableStateOf("") }
    // 悬浮指标：从 Media3 视频/音频格式提取的帧率/编码/容器/音轨（对齐上游 _MediaStats）。
    var statFps by remember { mutableStateOf("") }
    var statCodec by remember { mutableStateOf("") }
    var statFormat by remember { mutableStateOf("") }
    var statAudio by remember { mutableStateOf("") }
    // 实时网速（对齐上游 network_speed_smoother + play_speed_meter）：
    // Media3 onBandwidthEstimate 采样 → 中位数平滑，轮询读出展示。切集/停播归零。
    var statNet by remember { mutableStateOf("") }
    val netSmoother = remember { com.misatv.compose.player.NetworkSpeedSmoother() }
    // v121 网盘慢速自动换路：每集只换一次；记录已换路的剧集 url，避免循环。
    var retriedDriveUrl by remember { mutableStateOf("") }
    // 悬浮指标配置（对齐上游 playerSettings.overlayMetrics / overlayFontSize）。
    var overlayMetricIds by remember { mutableStateOf(OverlayMetrics.parse(vm.repo.prefs.overlayMetrics)) }
    var overlayFontSize by remember { mutableFloatStateOf(vm.repo.prefs.overlayFontSize) }
    var showOverlaySettings by remember { mutableStateOf(false) }
    // 弹窗草稿：打开时从已保存值复制，取消不改真正配置。
    var overlayMetricIdsDraft by remember { mutableStateOf(overlayMetricIds) }
    var overlayFontSizeDraft by remember { mutableFloatStateOf(overlayFontSize) }
    // 对齐上游外部播放器：保存解析后的直链与请求头，供「用外部播放器打开」使用。
    var resolvedPlayUrl by remember { mutableStateOf("") }
    var resolvedPlayHeaders by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    // 对齐上游多音轨：Media3 暴露的音频轨列表（group id + 轨道名），可在播放设置里切换。
    data class AudioTrackOption(val groupId: String, val trackIndex: Int, val label: String)
    var audioTracks by remember { mutableStateOf<List<AudioTrackOption>>(emptyList()) }
    var selectedAudioTrack by remember { mutableIntStateOf(-1) }

    val pip = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}

    // v121 实时网速采样：Media3 onBandwidthEstimate → 中位数平滑器。切集/停播归零。
    androidx.compose.runtime.DisposableEffect(player) {
        val bandwidthListener = object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onBandwidthEstimate(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                totalLoadTimeMs: Int,
                totalBytesLoaded: Long,
                bitrateEstimate: Long,
            ) {
                netSmoother.add(bitrateEstimate)
            }
        }
        player.addAnalyticsListener(bandwidthListener)
        // v147：VOD 播放器补错误/状态日志（此前只有直播页有 onPlayerError，
        // 点播 Media3 取流失败被静默吞掉，运行日志出现「拿到地址后 27 秒无任何记录」的黑盒）。
        val vodListener = object : androidx.media3.common.Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                val code = runCatching { error.errorCode }.getOrDefault(-1)
                val name = runCatching { error.errorCodeName }.getOrDefault("?")
                val cause = error.cause?.message.orEmpty()
                com.misatv.compose.RuntimeLog.warn(
                    "Player",
                    "VOD 播放失败 code=$code name=$name msg=${error.message.orEmpty()} cause=$cause url=${resolvedPlayUrl.take(160)}",
                )
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                val label = when (playbackState) {
                    androidx.media3.common.Player.STATE_IDLE -> "IDLE"
                    androidx.media3.common.Player.STATE_BUFFERING -> "BUFFERING"
                    androidx.media3.common.Player.STATE_READY -> "READY"
                    androidx.media3.common.Player.STATE_ENDED -> "ENDED"
                    else -> "?"
                }
                com.misatv.compose.RuntimeLog.log("Player", "VOD 状态=$label url=${resolvedPlayUrl.take(120)}")
            }
        }
        player.addListener(vodListener)
        onDispose {
            player.removeAnalyticsListener(bandwidthListener)
            player.removeListener(vodListener)
        }
    }
    // 切集时清空平滑器，避免把上一集样本算进新集。
    LaunchedEffect(episode?.url) { netSmoother.reset(); statNet = "" }

    // v121 网盘慢速自动换路（对齐上游 drive_slow_switch + player_page._switchDriveToServe）。
    // Android 加固壳是进程内 classloader、无独立 serve host，等价做法是「重新取链」：
    // 重新调用 playerContent（对齐 upstream replayViaServe 的 re-call），壳可能返回自己的
    // /proxy 回放地址；从原进度续播。每集只换一次，避免循环。
    LaunchedEffect(resolvedPlayUrl, episode?.url) {
        val url = resolvedPlayUrl
        val epNow = episode ?: return@LaunchedEffect
        val vodNow = vod ?: return@LaunchedEffect
        if (url.isBlank() || !com.misatv.compose.player.DriveSlowSwitch.isDriveCdn(url)) return@LaunchedEffect
        if (retriedDriveUrl == epNow.url) return@LaunchedEffect
        val site = vm.repo.sites.value.firstOrNull { it.key == vodNow.siteKey }
        if (site == null || site.spiderToken.isBlank()) return@LaunchedEffect // 只有加固壳源有回放能力
        kotlinx.coroutines.delay(com.misatv.compose.player.DriveSlowSwitch.WARMUP_MS)
        var samples = 0
        var stalls = 0
        var lowSpeed = 0
        var switched = false
        while (!switched) {
            kotlinx.coroutines.delay(com.misatv.compose.player.DriveSlowSwitch.SAMPLE_INTERVAL_MS)
            // 当前剧集/地址已变（用户换集），退出监测。
            if (episode?.url != epNow.url || resolvedPlayUrl != url) break
            if (!player.isPlaying && !buffering) continue // 暂停时不采样
            samples++
            if (buffering) stalls++
            // netSmoother.value 单位 bits/s，换算 bytes/s 与阈值比较。
            val bytesPerSec = netSmoother.value / 8.0
            if (bytesPerSec > 0.0 && bytesPerSec < com.misatv.compose.player.DriveSlowSwitch.LOW_SPEED_BYTES_PER_SEC.toDouble()) lowSpeed++
            val sample = com.misatv.compose.player.DriveSlowSwitch.Sample(samples, stalls, lowSpeed)
            // v136：顺序读看门狗——mkv 只顺读、从不 seek 到尾部时，即使没判低速也要提前换链，
            // 避免一直顺扫到 25 秒超时（对齐上游 play_seek_probe.dart）。
            val sequentialStuck = com.misatv.compose.player.ObservingDataSource.looksSequentialOnly()
            if (sequentialStuck || com.misatv.compose.player.DriveSlowSwitch.shouldSwitch(
                    s = sample, isDriveCdn = true, isJarSpider = true, alreadyRetried = false,
                )) {
                switched = true
                val resume = player.currentPosition
                com.misatv.compose.RuntimeLog.warn(
                    "DriveSlow", "${if (sequentialStuck) "顺序读未 seek 尾部" else "网盘直链持续低速"}，重新取链 index=${epNow.name} url=${url.take(120)} resume=${resume}ms probe=${com.misatv.compose.player.playSeekProbe}"
                )
                android.widget.Toast.makeText(context, "网盘直链速度过慢，正在重新取链…", android.widget.Toast.LENGTH_SHORT).show()
                val again = withContext(kotlinx.coroutines.Dispatchers.IO) { vm.repo.playUrl(vodNow, epNow) }
                if (again.url.isNotBlank() && again.url != url && episode?.url == epNow.url) {
                    retriedDriveUrl = epNow.url
                    resolvedPlayUrl = again.url
                    resolvedPlayHeaders = again.headers
                    PlayerHub.play(context, again.url, vodNow.name, epNow.name, headers = again.headers)
                    player.seekTo(resume.coerceAtLeast(0))
                    com.misatv.compose.RuntimeLog.log("DriveSlow", "换路成功: ${again.url.take(120)}")
                } else {
                    com.misatv.compose.RuntimeLog.warn("DriveSlow", "重新取链未得到新地址，保持原播放")
                }
            }
        }
    }

    // 弹幕：切换剧集/影片时按片名搜索并加载（对齐上游 player 的弹幕编排）。
    // 只在设置启用时加载；未找到源时保持空列表，不影响播放。
    LaunchedEffect(vod?.id, episode?.url, vm.danmakuSettings.enabled) {
        if (vm.danmakuSettings.enabled && !vod?.name.isNullOrBlank()) {
            vm.loadDanmaku(vod.name, episode?.name.orEmpty())
        } else {
            vm.clearDanmaku()
        }
    }

    // v130 上游「记住上次选择的字幕」：切集时若本集有记忆且包缓存命中，零网络自动挂载。
    LaunchedEffect(vod?.name, episode?.name) {
        val resName = vod?.name.orEmpty()
        val epName = episode?.name.orEmpty()
        if (resName.isBlank()) return@LaunchedEffect
        val recalled = vm.recallSubtitleFor(resName, epName)
        if (recalled != null) {
            vm.applySubtitleForRecall(recalled.name, recalled.text)
        }
    }

    // v119 按片片头片尾：切集时读取本集记录（本集 → 资源默认），回填到跳过对话框状态。
    LaunchedEffect(vod?.id, episode?.name) {
        val res = vm.repo.resolveSkip(vod?.id.orEmpty(), episode?.name.orEmpty())
        if (res != null) {
            skipIntro = res.intro
            skipOutro = res.outro
            skipScopeAll = !res.fromEpisode
        } else {
            skipIntro = vm.repo.prefs.skipIntroSec
            skipOutro = vm.repo.prefs.skipOutroSec
            skipScopeAll = false
        }
    }

    // v119 起播自动跳片头：仅当本集有明确记录（含资源默认）且 intro>0 时执行一次。
    var autoSkipDoneFor by remember { mutableStateOf("") }
    LaunchedEffect(episode?.url, duration) {
        val key = episode?.url.orEmpty()
        if (key.isBlank() || key == autoSkipDoneFor || duration <= 0) return@LaunchedEffect
        val res = vm.repo.resolveSkip(vod?.id.orEmpty(), episode?.name.orEmpty())
        if (res != null && res.intro > 0) {
            val target = (res.intro * 1000L).coerceAtMost(duration - 1000L).coerceAtLeast(0)
            if (target > 0) {
                player.seekTo(target)
                android.widget.Toast.makeText(context, "已自动跳过片头（${res.intro} 秒）", android.widget.Toast.LENGTH_SHORT).show()
            }
            autoSkipDoneFor = key
        }
    }

    // 延迟横屏：只有解析出真实播放地址、确认要真正播放时才横屏。
    // 之前「进入播放器立即横屏」会导致需要网盘登录的线路先横屏、再跳登录页，
    // 用户看到横竖屏来回跳。改为竖屏解析，needLogin 时保持竖屏直接进登录页显示二维码。
    // configChanges 已声明 orientation|screenSize，旋转不会重建 Activity；离开时由 onDispose 恢复竖屏。
    fun enterFullscreen(force: Boolean = false) {
        // 网盘登录返回后，登录页曾把 Activity 强制竖屏并恢复系统栏，此时 fullscreen 标志可能仍为 true
        // 但屏幕实际是竖屏——必须 force 跳过早退，重新申请横屏并隐藏三键栏。
        if (fullscreen && !force) return
        (context as? Activity)?.let { forceLandscape(it) }
        fullscreen = true
    }

    // 加载播放地址。key 加入剧集数：用户点播放过早时详情仍在异步加载（episodes=0），
    // 详情返回后剧集数变化会重新触发本 effect，避免错误状态卡死。
    // v106：key 不再依赖可变的 episode 对象——原实现里下方兜底 `if (episode == null) episode = ep`
    // 会回写本 effect 依赖的 episode，触发 effect 自我重启 → 同一集解析两次 playerContent/play
    // （日志 181731：18:16:01.721/.860 两次 call play，第一次被 composition 取消报
    //  "The coroutine scope left the composition"）。改由 vm.playRetryTick 作唯一"主动重播"信号：
    // 用户切集/重试/点选时显式 ++，兜底回写不再触发；登录恢复也走 playRetryTick（App.kt）。
    LaunchedEffect(vm.playRetryTick, vod?.id, vod?.episodes?.size) {
        var current = vod ?: return@LaunchedEffect
        // 关键修复：剧集为空时，主动等待详情加载完成（日志证实 episodes=0 早于 detail 结果返回）。
        if (current.episodes.isEmpty() && current.siteKey.isNotBlank()) {
            com.misatv.compose.RuntimeLog.log("Play", "剧集为空，等待详情加载: name=${current.name} siteKey=${current.siteKey}")
            val fresh = withContext(kotlinx.coroutines.Dispatchers.IO) { vm.repo.detail(current) }
            if (fresh.episodes.isNotEmpty()) {
                com.misatv.compose.RuntimeLog.log("Play", "详情补齐剧集: ${fresh.episodes.size} 集")
                vm.detail = fresh
                current = fresh
            }
        }
        // 兜底：某些入口（历史/追片/收藏）传入的 episode 可能为空，自动取第一集，避免静默黑屏。
        val ep: Episode = episode ?: current.episodes.firstOrNull() ?: run {
            com.misatv.compose.RuntimeLog.warn("Play", "播放页无可播剧集: name=${current.name} episodes=${current.episodes.size} siteKey=${current.siteKey}")
            error = "该条目没有可播放的剧集，请换一个站点或重新导入订阅。"
            return@LaunchedEffect
        }
        if (episode == null) episode = ep
        com.misatv.compose.RuntimeLog.log("Play", "播放页开始加载: name=${ep.name} urlHead=${ep.url.take(60)} siteKey=${current.siteKey}")
        // issue #73 无缝预加载：若上一集播放时已提前解析本集地址，直接命中缓存起播，
        // 省去最耗时的蜘蛛 playerContent 等待。缓存只存成功直链，命中即等价于正常 outcome。
        val prefetched = if (vm.repo.prefs.episodePrefetch) {
            com.misatv.compose.player.EpisodePrefetch.get(current.id, ep.url)
        } else null
        val outcome = prefetched ?: withContext(kotlinx.coroutines.Dispatchers.IO) { vm.repo.playUrl(current, ep) }
        if (prefetched != null) {
            com.misatv.compose.RuntimeLog.log("Play", "命中无缝预加载缓存，跳过解析: name=${ep.name}")
        }
        if (outcome.url.isNotBlank()) {
            error = null
            // 确认有真实播放地址才横屏播放（needLogin/失败时保持竖屏）。
            // v79：这里仍立即横屏（正常点播体验），但不再消费 resume 标志——
            // 横屏恢复的消费权统一交给 AppRoot 的全局 effect，避免多处抢消费导致登录返回偶发不横屏。
            enterFullscreen(force = true)
            // v112：游客免登录直链带专属请求头（UA / Referer），普通播放 headers 为空会恢复默认。
            resolvedPlayUrl = outcome.url
            resolvedPlayHeaders = outcome.headers
            PlayerHub.play(context, outcome.url, current.name, ep.name, headers = outcome.headers)
        } else if (outcome.needLogin.isNotBlank()) {
            val providerName = when (outcome.needLogin) {
                "quark" -> "夸克"; "uc" -> "UC"; "baidu" -> "百度"; "115" -> "115";
                "bili" -> "哔哩哔哩"; "thunder" -> "迅雷"; "guangya" -> "光鸭"; else -> outcome.needLogin
            }
            vm.pendingLoginProvider = outcome.needLogin
            error = "线路「${ep.flag.ifBlank { "默认" }}」需要先登录${providerName}。可点下方「去登录网盘」，登录成功后自动继续播放。"
            // 自动跳转仅限本集首次：从登录页返回后不再自动跳，避免播放器↔登录页反复横竖屏死循环。
            val jumpKey = "${current.id}|${ep.url}"
            if (vm.autoLoginJumpKey != jumpKey) {
                vm.autoLoginJumpKey = jumpKey
                actions.go("driveLogin")
            }
        } else if (outcome.externalLink.isNotBlank()) {
            // v126②：磁力/电驴链接——解析出的 infoHash 已在 outcome.message，
            // 保存为外链供「外部播放器」按钮接力，并给出明确提示。
            error = outcome.message.ifBlank { "该线路是磁力链接，请用外部 BT 播放器打开" }
            com.misatv.compose.RuntimeLog.log("Play", "外链线路: ${outcome.externalLink.take(120)}")
            android.widget.Toast.makeText(context, error, android.widget.Toast.LENGTH_LONG).show()
        } else {
            // v122 自动换线（对齐上游 auto_line_switch）：解析失败且非「需登录」时，
            // 按集名归一定位同一集，依次尝试其它线路；已尝试的「线路|集签名」不重复，
            // 避免循环。全部失败才报错。needLogin 分支优先让用户登录，不在这里换线。
            val tried = autoTriedKeys.toMutableSet()
            tried.add("${current.id}|${ep.flag}|${com.misatv.compose.player.episodeSignature(ep.name)}")
            val allFlags = current.episodes.map { it.flag.ifBlank { "默认" } }.distinct()
            val currentFlag = ep.flag.ifBlank { "默认" }
            val fallbackIdx = current.episodes.indexOf(ep)
            var switched = false
            for (nextFlag in com.misatv.compose.player.nextLineCandidates(allFlags, currentFlag)) {
                val listForFlag = current.episodes.filter { it.flag.ifBlank { "默认" } == nextFlag }
                val idx = com.misatv.compose.player.matchEpisodeIndex(listForFlag, ep.name, fallbackIdx)
                if (idx < 0) continue
                val nextEp = listForFlag[idx]
                val key = "${current.id}|${nextEp.flag}|${com.misatv.compose.player.episodeSignature(nextEp.name)}"
                if (!tried.add(key)) continue
                val nextOutcome = withContext(kotlinx.coroutines.Dispatchers.IO) { vm.repo.playUrl(current, nextEp) }
                if (nextOutcome.url.isNotBlank()) {
                    episode = nextEp
                    resolvedPlayUrl = nextOutcome.url
                    resolvedPlayHeaders = nextOutcome.headers
                    enterFullscreen(force = true)
                    PlayerHub.play(context, nextOutcome.url, current.name, nextEp.name, headers = nextOutcome.headers)
                    error = null
                    switched = true
                    com.misatv.compose.RuntimeLog.log("AutoLine", "自动换线成功：$currentFlag → $nextFlag ${nextEp.name}")
                    android.widget.Toast.makeText(context, "线路「$currentFlag」不可用，已自动切换到「$nextFlag」", android.widget.Toast.LENGTH_SHORT).show()
                    break
                }
            }
            autoTriedKeys = tried
            if (!switched) {
                val isDemo = current.siteKey.isBlank() || current.id.startsWith("demo")
                // v138 对齐上游 spider_failure.dart：把原始解析原因归因成用户能懂的结论+下一步提示。
                val failure = com.misatv.compose.spider.SpiderFailures.classify(outcome.message)
                error = if (isDemo) "演示条目没有真实播放地址，导入订阅后即可播放。"
                        else "${failure.message}（线路：${ep.flag.ifBlank { "默认" }}）${if (tried.size > 1) "，已自动尝试 ${tried.size} 条线路均失败" else ""}。${failure.detail.takeIf { it.isNotBlank() }?.let { " 原始原因：$it。" } ?: ""}"
                com.misatv.compose.RuntimeLog.warn("SpiderFailure", "${failure.kind} - ${failure.detail}")
            }
        }
        buffering = false
    }
    // 切集/重进时清空自动换线记录，允许新一轮换线；同时重置预加载触发标记，允许预取新一集的下一集。
    LaunchedEffect(episode?.url) {
        autoTriedKeys = emptySet()
        prefetchFiredFor = ""
    }
    // 换剧时只保留当前剧的预加载缓存，避免跨剧命中错误地址。
    LaunchedEffect(vod?.id) {
        if (vod != null) com.misatv.compose.player.EpisodePrefetch.retainVod(vod.id)
    }

    // v79：网盘登录返回的横屏恢复已统一收敛到 AppRoot 的全局 effect（监听 resumeFullscreenAfterLogin）。
    // 这里不再单独消费标志，避免与全局 effect 抢时序造成偶发不横屏。

    // 一起看（Syncplay）桥接：播放器 ←→ PartyState 进度同步（对齐上游 watch_party + player_page）。
    DisposableEffect(Unit) {
        com.misatv.compose.party.PartyState.onRemoteSeek = { ms, pausedRemote, doSeek ->
            // 收到房主/成员进度：拉齐播放位置与暂停态；自己刚拖动时由 selfSeeking 短暂忽略。
            if (player.isPlaying == pausedRemote) {
                if (pausedRemote) player.pause() else player.play()
            }
            if (doSeek || kotlin.math.abs(player.currentPosition - ms) > 2000L) {
                player.seekTo(ms)
            }
        }
        com.misatv.compose.party.PartyState.currentPositionMs = { player.currentPosition }
        com.misatv.compose.party.PartyState.currentPaused = { !player.isPlaying }
        // v129 上游 348cf7a5：房间内任何人点「同步进度」强制对齐到发起人位置。
        com.misatv.compose.party.PartyState.onForceSync = { ms ->
            if (com.misatv.compose.party.PartyState.active && kotlin.math.abs(player.currentPosition - ms) > 600L) {
                player.seekTo(ms)
            }
        }
        // v128 上游 party_media：房主提供当前可播直链（headers 去登录态后分发），
        // 没有订阅的观众收到后直接起播并对齐片名/进度。
        com.misatv.compose.party.PartyState.currentMedia = {
            val raw = resolvedPlayUrl
            if (raw.isNullOrBlank()) null else com.misatv.compose.party.PartyMedia(
                url = raw,
                headers = com.misatv.compose.party.PartyMedia.sanitizeHeaders(resolvedPlayHeaders),
                title = vod?.name.orEmpty(),
                episodeName = episode?.name.orEmpty(),
                flag = episode?.flag.orEmpty(),
                positionMs = player.currentPosition.coerceAtLeast(0),
            )
        }
        com.misatv.compose.party.PartyState.onRemoteMedia = { media ->
            if (media.url.isNotBlank()) {
                PlayerHub.play(context, media.url, media.title.ifBlank { "一起看" }, media.episodeName, headers = media.headers)
                if (media.positionMs > 0) player.seekTo(media.positionMs)
                android.widget.Toast.makeText(context, "已同步房主片源，正在起播", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        onDispose {
            com.misatv.compose.party.PartyState.onRemoteSeek = null
            com.misatv.compose.party.PartyState.currentPositionMs = null
            com.misatv.compose.party.PartyState.currentPaused = null
            com.misatv.compose.party.PartyState.onForceSync = null
            com.misatv.compose.party.PartyState.currentMedia = null
            com.misatv.compose.party.PartyState.onRemoteMedia = null
        }
    }

    // 播放状态轮询
    LaunchedEffect(Unit) {
        var lastPartyPublish = 0L
        while (true) {
            playing = player.isPlaying
            position = player.currentPosition.coerceAtLeast(0)
            duration = if (player.duration == C.TIME_UNSET) 0L else player.duration
            buffered = player.bufferedPosition.coerceAtLeast(0)
            buffering = player.playbackState == Player.STATE_BUFFERING
            // 睡眠定时（对齐上游 sleep_timer）：固定时长到点自动暂停；播完本集在 ENDED 暂停并关闭定时。
            val st = com.misatv.compose.player.SleepTimer.state.value
            if (st.mode == com.misatv.compose.player.SleepTimer.Mode.DURATION &&
                com.misatv.compose.player.SleepTimer.isDue()
            ) {
                player.pause()
                com.misatv.compose.player.SleepTimer.cancel()
                android.widget.Toast.makeText(context, "睡眠定时到点，已暂停播放", android.widget.Toast.LENGTH_SHORT).show()
            } else if (st.mode == com.misatv.compose.player.SleepTimer.Mode.END_OF_VIDEO &&
                player.playbackState == Player.STATE_ENDED
            ) {
                player.pause()
                com.misatv.compose.player.SleepTimer.cancel()
            }
            val nb = com.misatv.compose.player.SleepTimer.badge()
            if (nb != sleepBadge) sleepBadge = nb
            // 跟随系统音量：硬件音量键改动也同步到 HUD。
            volume = systemVolumeRatio(context)
            player.volume = 1f
            // HUD 统一收口：距最后一次交互超过阈值就隐藏，抬手后必定消失。
            val nowRt = android.os.SystemClock.elapsedRealtime()
            if (volumeHudVisible && nowRt - volumeHudAt > 1200) volumeHudVisible = false
            if (brightnessHudVisible && nowRt - brightnessHudAt > 1200) brightnessHudVisible = false
            if (seekHudVisible && nowRt - seekHudAt > 900) seekHudVisible = false
            // 对齐上游 _syncResolutionLabel：VideoPlayerValue.size → "WxH"，仅尺寸变化时更新。
            val vs = player.videoSize
            if (vs.width > 0 && vs.height > 0) {
                val next = "${vs.width}×${vs.height}"
                if (next != resolutionLabel) resolutionLabel = next
            }
            // 悬浮指标：帧率 / 视频编码 / 容器格式 / 音频编码（对齐上游 _MediaStats）。
            val vf = player.videoFormat
            if (vf != null) {
                val fps = if (vf.frameRate > 0) "${"%.0f".format(vf.frameRate)}fps" else ""
                val codec = vf.codecs?.substringBefore(".")?.uppercase().orEmpty()
                val mime = vf.sampleMimeType.orEmpty()
                val fmt = when {
                    mime.contains("mp4", true) -> "MP4"
                    mime.contains("webm", true) -> "WebM"
                    mime.contains("mpeg2ts", true) || mime.contains("ts", true) -> "TS"
                    else -> ""
                }
                if (fps != statFps) statFps = fps
                if (codec != statCodec) statCodec = codec
                if (fmt != statFormat) statFormat = fmt
            }
            val af = player.audioFormat
            val audioLabel = af?.codecs?.substringBefore(".")?.uppercase().orEmpty()
            if (audioLabel != statAudio) statAudio = audioLabel
            // 实时网速：仅在正在播放时展示，暂停/缓冲归零（对齐上游平滑+停止语义）。
            val netBits = if (player.isPlaying) netSmoother.value else 0L
            val netLabel = if (netBits > 0) {
                val mbps = netBits / 1_000_000.0
                if (mbps >= 1.0) "%.1f MB/s".format(mbps / 8.0) else "%.0f KB/s".format(netBits / 8.0 / 1000.0)
            } else ""
            if (netLabel != statNet) statNet = netLabel
            // 一起看：每秒向房间上报本机的进度/暂停态（含保活），房主首次声明片名。
            if (com.misatv.compose.party.PartyState.active && nowRt - lastPartyPublish >= 1000L) {
                lastPartyPublish = nowRt
                com.misatv.compose.party.PartyState.publish(position, !playing)
                if (!com.misatv.compose.party.PartyState.fileAnnounced) {
                    val name = vod?.name?.ifBlank { episode?.name } ?: episode?.name ?: ""
                    if (name.isNotBlank()) com.misatv.compose.party.PartyState.announceFile(name, duration / 1000.0)
                }
            }
            // 多音轨：从 Media3 的 currentTracks 汇总音频轨（对齐上游多音轨选择）。
            // 用 group.mediaTrackGroup.id 作稳定标识，切换时构造 TrackSelectionOverride。
            val tracks = mutableListOf<AudioTrackOption>()
            for (g in player.currentTracks.groups) {
                if (g.type != androidx.media3.common.C.TRACK_TYPE_AUDIO) continue
                for (i in 0 until g.length) {
                    val f = g.getTrackFormat(i)
                    val lang = f.language?.takeIf { it.isNotBlank() && it != "und" } ?: "音轨"
                    val ch = when (f.channelCount) { 2 -> "立体声"; 6 -> "5.1"; 8 -> "7.1"; else -> "" }
                    val bits = if (f.bitrate > 0) "${f.bitrate / 1000}kbps" else ""
                    val trackLabel: String? = f.label
                    val parts: List<String> = buildList {
                        add(lang)
                        if (!trackLabel.isNullOrBlank()) add(trackLabel)
                        if (ch.isNotBlank()) add(ch)
                        if (bits.isNotBlank()) add(bits)
                    }
                    val label = parts.joinToString(" · ")
                    tracks += AudioTrackOption(g.mediaTrackGroup.id, i, label)
                }
            }
            val signature: (AudioTrackOption) -> String = { "${it.groupId}:${it.trackIndex}:${it.label}" }
            if (tracks.map(signature) != audioTracks.map(signature)) {
                audioTracks = tracks
                @Suppress("UNCHECKED_CAST")
                val overrides = player.trackSelectionParameters.overrides as Map<Int, androidx.media3.common.TrackSelectionOverride>
                val ov = overrides[androidx.media3.common.C.TRACK_TYPE_AUDIO]
                val selGid = ov?.mediaTrackGroup?.id
                val selIdx = ov?.trackIndices?.firstOrNull() ?: 0
                selectedAudioTrack = tracks.indexOfFirst { it.groupId == selGid && it.trackIndex == selIdx }
            }
            // issue #73 无缝预加载：播到阈值（默认 80%）时，后台提前解析下一集地址并缓存。
            // 只针对点播连续剧（有 next 集）、只触发一次、开关可控；失败静默不影响当前播放。
            val curVod = vod
            val curEp = episode
            if (vm.repo.prefs.episodePrefetch && curVod != null && curEp != null &&
                playing && duration > 0 && position >= (duration * vm.repo.prefs.prefetchRatio).toLong() &&
                prefetchFiredFor != curEp.url
            ) {
                val idx = curVod.episodes.indexOfFirst { it.url == curEp.url }
                val nextEp = if (idx >= 0 && idx + 1 < curVod.episodes.size) curVod.episodes[idx + 1] else null
                if (nextEp != null) {
                    prefetchFiredFor = curEp.url
                    com.misatv.compose.RuntimeLog.log("Play", "触发无缝预加载：${curEp.name} → ${nextEp.name} @${vm.repo.prefs.prefetchRatio}")
                    scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        com.misatv.compose.player.EpisodePrefetch.prefetch(vm.repo, curVod, nextEp)
                    }
                }
            }
            delay(200)
        }
    }

    // HUD 自动隐藏统一在下方播放轮询 effect 里按时间戳收口（此处不再用 LaunchedEffect）。
    // 控制栏自动隐藏：播放时 4s；焦点停在控制栏内不收起（上游 chrome_auto_hide.dart）。
    LaunchedEffect(controls, playing, controlsFocusHolding) {
        chromeAutoHide.applyFocusHolding(controlsFocusHolding)
        chromeAutoHide.cancel()
        if (controls && playing) chromeAutoHide.schedule()
    }
    // 详情浮层时钟
    LaunchedEffect(detailsVisible) {
        while (detailsVisible) {
            clock = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
            delay(1000)
        }
    }

    DisposableEffect(Unit) {
        // 点播播放期间保持屏幕常亮，避免自动熄屏（对齐常规播放器体验）。
        (context as? Activity)?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            // 退出播放器恢复系统默认熄屏策略。
            (context as? Activity)?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            // saveProgress 必须包 runCatching：早期版本它抛异常会让后面的 stop/clear 全部跳过，
            // 导致返回主页后全局单例 player 仍在播放（用户反馈的「返回还有声音」）。
            runCatching {
                val index = vod?.episodes?.indexOfFirst { it.url == episode?.url }?.coerceAtLeast(0) ?: 0
                if (vod != null) vm.saveProgress(vod, index, player.currentPosition, player.duration.takeIf { it != C.TIME_UNSET } ?: 0, ep = episode)
            }
            // 同直播页：PlayerHub 是全局单例，离开播放器（非画中画）必须 stop + 清空媒体项，
            // 否则返回主页后声音继续。画中画模式下页面不会 dispose，不受影响。
            if ((context as? Activity)?.isInPictureInPictureMode != true) {
                runCatching {
                    player.pause()
                    player.stop()
                    player.clearMediaItems()
                }
            }
            // 离开播放器时恢复竖屏与状态栏，避免其它页面卡在横屏/无状态栏。
            runCatching {
                (context as? Activity)?.let { act ->
                    act.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER
                    val p = act.window.attributes
                    p.flags = p.flags and WindowManager.LayoutParams.FLAG_FULLSCREEN.inv()
                    p.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE // 亮度恢复跟随系统
                    act.window.attributes = p
                    WindowCompat.getInsetsController(act.window, act.window.decorView)?.show(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
    }

    if (vod == null) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Text("播放内容不存在", color = Color.White)
        }
        return
    }

    val isLive = false
    val episodeName = episode?.name.orEmpty()
    val siteName = vm.site?.displayName.orEmpty()
    val flag = episode?.flag.orEmpty()
    fun changeVolume(next: Float) {
        val v = next.coerceIn(0f, 1f)
        // 用户要求：滑动音量完全跟随系统媒体音量（音量键与手势统一）。
        setSystemVolumeRatio(context, v)
        volume = systemVolumeRatio(context)
        player.volume = 1f
        volumeHudVisible = true
        volumeHudAt = android.os.SystemClock.elapsedRealtime()
    }
    fun changeBrightness(next: Float) {
        brightness = next.coerceIn(0.05f, 1f)
        setWindowBrightness(context, brightness)
        brightnessHudVisible = true
        brightnessHudAt = android.os.SystemClock.elapsedRealtime()
    }
    fun switchEpisode(delta: Int) {
        val idx = vod.episodes.indexOfFirst { it.url == episode?.url }
        val target = idx + delta
        if (target in vod.episodes.indices) {
            episode = vod.episodes[target]
            vm.autoLoginJumpKey = "" // 换集后新线路可能需要重新登录，允许再次自动跳转
            vm.playRetryTick++ // v106：主动切集 → 重播（effect 已不依赖 episode 引用）
        }
    }
    fun seekBy(ms: Long) {
        player.seekTo((player.currentPosition + ms).coerceAtLeast(0))
    }
    fun toggleFullscreen() {
        val activity = context as? Activity ?: return
        fullscreen = !fullscreen
        try {
            // 关键：真正请求横屏/竖屏，而不是只隐藏状态栏。configChanges 已声明
            // orientation|screenSize，旋转不会重建 Activity。
            activity.requestedOrientation = if (fullscreen)
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            val win = activity.window
            val p = win.attributes
            if (fullscreen) p.flags = p.flags or WindowManager.LayoutParams.FLAG_FULLSCREEN
            else p.flags = p.flags and WindowManager.LayoutParams.FLAG_FULLSCREEN.inv()
            win.attributes = p
            WindowCompat.getInsetsController(win, win.decorView)?.let { c ->
                if (fullscreen) {
                    c.hide(WindowInsetsCompat.Type.systemBars())
                    c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                } else c.show(WindowInsetsCompat.Type.systemBars())
            }
        } catch (e: Throwable) {
            com.misatv.compose.RuntimeLog.warn("Player", "切换横屏失败: ${e.message}")
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // ── 视频视图 + 手势 ──
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                }
            },
            update = { view ->
                view.resizeMode = when (fit) {
                    0 -> AspectRatioFrameLayout.RESIZE_MODE_FIT      // contain 自适应
                    1 -> AspectRatioFrameLayout.RESIZE_MODE_FILL      // fill 拉伸
                    2 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM      // cover 裁剪填充
                    3 -> AspectRatioFrameLayout.RESIZE_MODE_FIT       // 16:9
                    4 -> AspectRatioFrameLayout.RESIZE_MODE_FIT       // 4:3
                    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT    // original
                }
            },
            modifier = Modifier.fillMaxSize()
                .onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown &&
                        (e.key == Key.H || e.key == Key.F1)) {
                        showKeyHelp = true; true
                    } else false
                }
                .pointerInput(Unit) {
                var lastTap = 0L
                var singleTapJob: kotlinx.coroutines.Job? = null
                val halfWidthPx = context.resources.displayMetrics.widthPixels / 2f
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var totalDx = 0f
                    var totalDy = 0f
                    var mode = 0 // 0=未定 1=横向seek 2=纵向(左半屏亮度/右半屏音量)
                    var lastX = down.position.x
                    var lastY = down.position.y
                    // 对齐上游 _startHoldRate：长按画面 400ms 临时提速到 max(1.5x, 当前倍速)，抬手恢复。
                    // 用协程计时器，任何移动（mode!=0）或抬手都会取消；触发后本次抬手不再当单击处理。
                    var holdFired = false
                    val holdJob = scope.launch {
                        kotlinx.coroutines.delay(400L)
                        holdFired = true
                        holdFastForward = true
                        rateBeforeHold = speed
                        val boost = kotlin.math.max(speed, 1.5f)
                        speed = boost
                        player.setPlaybackSpeed(boost)
                    }
                    fun endHold(): Boolean {
                        holdJob.cancel()
                        if (!holdFired) return false
                        holdFastForward = false
                        speed = rateBeforeHold
                        player.setPlaybackSpeed(rateBeforeHold)
                        return true
                    }
                    // 实时跟踪手指：拖动过程中即时调音量/快进，并显示 HUD。
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            // 抬手：先收尾长按倍速；长按触发过则吞掉本次点击，避免又显隐控制栏。
                            val wasHold = endHold()
                            // issue #81：单击延迟 220ms 显隐控制栏，双击命中则取消延迟改为播放/暂停。
                            // 这样双击不会先闪一下控制栏再切全屏，而是干净地暂停/继续。
                            if (mode == 0 && !wasHold) {
                                val now = android.os.SystemClock.elapsedRealtime()
                                if (now - lastTap < 300L) {
                                    singleTapJob?.cancel()
                                    singleTapJob = null
                                    lastTap = 0L
                                    if (player.isPlaying) player.pause() else player.play()
                                } else {
                                    lastTap = now
                                    singleTapJob?.cancel()
                                    singleTapJob = scope.launch {
                                        kotlinx.coroutines.delay(220L)
                                        controls = !controls
                                    }
                                }
                            }
                            break
                        }
                        val dx = change.position.x - lastX
                        val dy = change.position.y - lastY
                        totalDx = change.position.x - down.position.x
                        totalDy = change.position.y - down.position.y
                        if (mode == 0) {
                            if (kotlin.math.abs(totalDx) > 20f && kotlin.math.abs(totalDx) > kotlin.math.abs(totalDy)) mode = 1
                            else if (kotlin.math.abs(totalDy) > 20f) mode = 2
                            // 确认为拖动：取消长按倍速（长按要求手指基本静止）。
                            if (mode != 0) endHold()
                        }
                        when (mode) {
                            1 -> {
                                seekBy(dx.toLong() * 40L)
                                seekPreview = totalDx.toLong() * 40L
                                seekHudVisible = true
                                seekHudAt = android.os.SystemClock.elapsedRealtime()
                            }
                            2 -> {
                                if (down.position.x < halfWidthPx) changeBrightness(brightness - dy / 320f)
                                else changeVolume(volume - dy / 320f)
                            }
                        }
                        lastX = change.position.x
                        lastY = change.position.y
                        change.consume()
                    }
                }
            },
        )

        // ── 弹幕层（对齐上游：时间轴排轨 + 平滑滚动 + 倍速 + 密度/区域） ──
        if (vm.danmakuSettings.enabled) {
            DanmakuOverlay(
                items = vm.danmakuItems,
                positionMs = player.currentPosition,
                playing = playing,
                rate = speed,
                settings = vm.danmakuSettings,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // ── 字幕层（外挂字幕，SRT/ASS/VTT 统一 cue，跟随字号设置） ──
        SubtitleOverlay(
            cues = vm.subtitleCues,
            positionMs = player.currentPosition,
            fontSizeSp = vm.repo.prefs.subtitleSize,
            modifier = Modifier.fillMaxSize(),
        )

        // ── 缓冲指示 ──
        if (buffering && error == null) {
            CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center).size(42.dp))
        }

        // ── 错误框 ──
        if (error != null) {
            Surface(color = Color(0x72000000), shape = RoundedCornerShape(20.dp),
                modifier = Modifier.align(Alignment.Center).padding(28.dp)) {
                Column(Modifier.padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Info, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(36.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(error!!, color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp, textAlign = TextAlign.Center, lineHeight = 21.sp)
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { episode = episode?.copy() ?: vm.currentEpisode; vm.playRetryTick++ }) { Text("重试") }
                        Button(onClick = { showLines = true }) { Text("换源") }
                    }
                    if (vm.pendingLoginProvider.isNotBlank()) {
                        Button(onClick = { actions.go("driveLogin") }) { Text("去登录网盘") }
                    }
                    TextButton(onClick = { actions.go("subscription") }) { Text("去导入订阅", color = Color.White) }
                }
            }
        }

        // ── 控制栏（顶栏 + 中部 + 底栏） ──
        // issue #76：面板打开时隐藏控制栏并禁用其焦点，避免遥控器方向键在面板与底层之间乱跳。
        AnimatedVisibility(visible = controls && !sheetOpen, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize().onFocusChanged { controlsFocusHolding = it.hasFocus }
                .focusProperties { canFocus = !sheetOpen }) {
                // 顶部渐变
                Box(Modifier.fillMaxWidth().height(140.dp).align(Alignment.TopCenter).background(playerTopGradient))
                // 底部渐变
                Box(Modifier.fillMaxWidth().height(280.dp).align(Alignment.BottomCenter).background(playerBottomGradient))

                // 顶栏：竖屏（未全屏）时叠加 statusBarsPadding，避免和系统状态栏重叠。
                Row(
                    Modifier.fillMaxWidth().align(Alignment.TopStart)
                        .then(if (!fullscreen) Modifier.statusBarsPadding() else Modifier)
                        .padding(start = 8.dp, top = 8.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { actions.back() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Color.White)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(vod.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "$episodeName · $siteName${if (flag.isNotBlank()) " · $flag" else ""}",
                            color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // 睡眠定时徽标（对齐上游 sleepTimerBadge）：点它打开定时面板。
                    if (sleepBadge.isNotBlank()) {
                        androidx.compose.material3.AssistChip(
                            onClick = { showSleepDialog = true },
                            label = { Text(sleepBadge, fontSize = 11.sp) },
                            colors = androidx.compose.material3.AssistChipDefaults.assistChipColors(
                                containerColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.16f),
                                labelColor = androidx.compose.ui.graphics.Color.White,
                            ),
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    IconButton(onClick = { showEpisodes = true }) {
                        Icon(Icons.AutoMirrored.Filled.List, "播放列表", tint = Color.White)
                    }
                    // 顶部栏「播放设置(Tune)」已移除（用户截图红圈圈中的重复按钮）：
                    // 底部功能栏仍保留播放设置(Tune)入口，面板内含倍速/画面比例/音量，功能不丢失。
                    IconButton(onClick = {
                        val params = android.app.PictureInPictureParams.Builder().build()
                        (context as? Activity)?.enterPictureInPictureMode(params)
                    }) {
                        Text("画中画", color = Color.White, fontSize = 11.sp)
                    }
                }

                // 中部圆形控制
                if (error == null) {
                    Row(
                        Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(22.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RoundButton(icon = Icons.Default.SkipPrevious, size = 52, enabled = vod.episodes.isNotEmpty()) {
                            switchEpisode(-1)
                        }
                        RoundButton(icon = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, size = 72) {
                            if (player.isPlaying) player.pause() else player.play()
                        }
                        RoundButton(icon = Icons.Default.SkipNext, size = 52, enabled = vod.episodes.isNotEmpty()) {
                            switchEpisode(1)
                        }
                    }
                }

                // 底栏：navigationBarsPadding 让竖屏时避开系统三键栏，不再重叠。
                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 14.dp, end = 14.dp, bottom = 12.dp)) {
                    // 进度条 + 时间
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(fmtTime(position), color = Color.White.copy(alpha = 0.78f), fontSize = 12.sp)
                        Spacer(Modifier.width(10.dp))
                        // 细线进度条（对齐用户参考图）：轨道 2dp、圆点 thumb 9dp，整条 24dp 高便于按住拖动。
                        BoxWithConstraints(
                            Modifier.weight(1f).height(24.dp)
                                .pointerInput(duration) {
                                    fun seekAt(x: Float) {
                                        val w = size.width
                                        if (duration <= 0 || w <= 0) return
                                        val pos = (x / w).coerceIn(0f, 1f) * duration
                                        player.seekTo(pos.toLong())
                                    }
                                    awaitEachGesture {
                                        val down = awaitFirstDown()
                                        seekAt(down.position.x)
                                        down.consume()
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                            if (!change.pressed) break
                                            seekAt(change.position.x)
                                            change.consume()
                                        }
                                    }
                                },
                        ) {
                            val frac = if (duration > 0) (position.coerceIn(0, duration).toFloat() / duration) else 0f
                            // v139①：已缓冲区间（对齐上游 e4ee47a9 _BufferedBarPainter）。
                            // 取 Media3 bufferedPosition；画在轨道上、已播放部分之下，白色半透明。
                            val bufFrac = if (duration > 0) (buffered.coerceIn(0, duration).toFloat() / duration) else 0f
                            val thumb = 9.dp
                            val thumbPx = with(LocalDensity.current) { thumb.toPx() }
                            val xPx = (constraints.maxWidth * frac - thumbPx / 2f).coerceAtLeast(0f)
                            val xDp = with(LocalDensity.current) { xPx.toDp() }
                            // 轨道（2dp 细线，垂直居中）
                            Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(2.dp)
                                .clip(RoundedCornerShape(1.dp)).background(Color.White.copy(alpha = 0.32f)))
                            // 已缓冲部分（2dp 细线，白色 55% 透明，垫在已播放之下）
                            if (bufFrac > frac) {
                                Box(Modifier.align(Alignment.CenterStart).fillMaxWidth(bufFrac.coerceAtMost(1f)).height(2.dp)
                                    .clip(RoundedCornerShape(1.dp)).background(Color.White.copy(alpha = 0.55f)))
                            }
                            // 已播放部分（2dp 细线）
                            Box(Modifier.align(Alignment.CenterStart).fillMaxWidth(frac.coerceAtLeast(0f)).height(2.dp)
                                .clip(RoundedCornerShape(1.dp)).background(Color.White))
                            // 圆点 thumb：按 frac 定位并垂直居中（容器 24dp、thumb 9dp → top 7.5dp）
                            Box(Modifier.align(Alignment.TopStart).offset(x = xDp, y = 7.5.dp)
                                .size(thumb).clip(CircleShape).background(Color.White))
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(fmtTime(duration), color = Color.White.copy(alpha = 0.78f), fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(2.dp))
                    // 控制栏改为单行：选集 / 上一集 / 播放 / 下一集 / 倍速 / 全屏 / 弹幕 / 字幕 / 音量 / 更多
                    // 全部排在进度条下方同一行（用户要求「控制栏改成一行」）。低频入口仍收在「更多」面板。
                    // 横屏用标准尺寸、竖屏用紧凑尺寸；纯图标按钮在竖屏改用 BarIcon 绕开 IconButton 的
                    // 48dp 最小触控尺寸，避免 10 个按钮挤出屏幕。
                    val barCompact = !fullscreen
                    val btnSize = if (barCompact) 34.dp else 48.dp
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly) {
                        BarAction(icon = Icons.AutoMirrored.Filled.List, label = "选集", compact = barCompact,
                            onClick = { showEpisodes = true })
                        if (barCompact) {
                            BarIcon(icon = Icons.Default.SkipPrevious, label = "上一集", compact = true,
                                onClick = { switchEpisode(-1) })
                            BarIcon(icon = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                label = if (playing) "暂停" else "播放", compact = true,
                                onClick = { if (player.isPlaying) player.pause() else player.play() })
                            BarIcon(icon = Icons.Default.SkipNext, label = "下一集", compact = true,
                                onClick = { switchEpisode(1) })
                        } else {
                            IconButton(onClick = { switchEpisode(-1) }, modifier = Modifier.size(btnSize)) {
                                Icon(Icons.Default.SkipPrevious, "上一集", tint = Color.White)
                            }
                            IconButton(onClick = { if (player.isPlaying) player.pause() else player.play() },
                                modifier = Modifier.size(btnSize)) {
                                Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    if (playing) "暂停" else "播放", tint = Color.White)
                            }
                            IconButton(onClick = { switchEpisode(1) }, modifier = Modifier.size(btnSize)) {
                                Icon(Icons.Default.SkipNext, "下一集", tint = Color.White)
                            }
                        }
                        // issue #81：倍速常驻按钮，点一次升一档、到 3x 循环回 0.5x，无需再进设置面板。
                        BarAction(icon = Icons.Filled.Speed, label = formatSpeed(speed), compact = barCompact,
                            active = speed != 1f,
                            onClick = {
                                val next = nextPlayerSpeed(speed)
                                speed = next
                                player.setPlaybackSpeed(next)
                                vm.repo.prefs.playerSpeed = next
                            })
                        if (barCompact) {
                            BarIcon(icon = if (fullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                label = if (fullscreen) "退出全屏" else "全屏", compact = true,
                                onClick = { toggleFullscreen() })
                        } else {
                            IconButton(onClick = { toggleFullscreen() }, modifier = Modifier.size(btnSize)) {
                                Icon(if (fullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                    if (fullscreen) "退出全屏" else "全屏", tint = Color.White)
                            }
                        }
                        BarAction(icon = Icons.Default.ChatBubbleOutline, label = "弹幕", compact = barCompact,
                            active = vm.danmakuSettings.enabled,
                            onClick = { showDanmakuSettings = true })
                        BarAction(icon = Icons.Default.Subtitles, label = "字幕", compact = barCompact, onClick = {
                            showSubtitlePanel = true
                            if (vm.subtitleCandidates.isEmpty()) {
                                val se = episode?.name?.let { runCatching {
                                    com.misatv.compose.subtitle.SubtitleNormalizer.extractEp(it).toIntOrNull()
                                }.getOrNull() }
                                vm.searchSubtitles(SubtitleQuery(
                                    title = vod?.name.orEmpty(), episode = se,
                                    rawName = vod?.name.orEmpty() + " " + episode?.name.orEmpty(),
                                ))
                            }
                        })
                        if (barCompact) {
                            BarIcon(icon = if (volume <= 0.001f) Icons.Default.VolumeMute else Icons.Default.VolumeUp,
                                label = "音量", compact = true, onClick = { changeVolume(volume - 0.1f) })
                        } else {
                            IconButton(onClick = { changeVolume(volume - 0.1f) }, modifier = Modifier.size(btnSize)) {
                                Icon(if (volume <= 0.001f) Icons.Default.VolumeMute else Icons.Default.VolumeUp, "音量", tint = Color.White)
                            }
                        }
                        BarAction(icon = Icons.Default.Tune, label = "更多", compact = barCompact,
                            onClick = { showMore = true })
                    }
                }
            }
        }

        // v80：已移除右下角常驻圆形全屏按钮；全屏按钮统一放在底部功能栏末尾（与倍速同排）。

        // ── HUD ──（左半屏亮度、右半屏音量，位置与手势分区一致）
        Box(Modifier.align(Alignment.BottomStart).padding(start = 24.dp, bottom = 120.dp)) {
            BrightnessHud(brightness, brightnessHudVisible)
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = 120.dp)) {
            VolumeHud(volume, volumeHudVisible)
        }
        Box(Modifier.align(Alignment.Center)) {
            SeekHud(visible = seekHudVisible, timeMs = (position + seekPreview).coerceAtLeast(0), deltaMs = seekPreview)
        }

        // ── 详情浮层 ──
        if (detailsVisible) {
            DetailsOverlay(
                title = vod.name,
                episode = if (episodeName.isBlank()) "正片" else episodeName,
                source = siteName,
                line = flag,
                resolution = resolutionLabel,
                clock = clock,
                position = position,
                duration = duration,
                buffered = buffered,
                enabled = overlayMetricIds,
                fontSize = overlayFontSize,
                fps = statFps,
                codec = statCodec,
                format = statFormat,
                audio = statAudio,
                net = statNet,
                volume = "${(volume * 100).toInt()}%",
                rate = "${speed}x",
            )
        }

        // ── 选集（issue #81：从右侧滑入的侧栏，不再弹满屏大框） ──
        if (showEpisodes) {
            // 半透明遮罩：点空白处关闭
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        showEpisodes = false
                    }
                    .focusProperties { canFocus = false },
            )
            // 侧栏本体：从右缘滑入，宽 300dp，点击空白处不穿透到遮罩
            AnimatedVisibility(
                visible = showEpisodes,
                enter = slideInHorizontally { fullWidth -> fullWidth },
                exit = slideOutHorizontally { fullWidth -> fullWidth },
                modifier = Modifier.align(Alignment.CenterEnd),
            ) {
                Column(
                    Modifier.fillMaxHeight().width(300.dp)
                        .background(MaterialTheme.colorScheme.surface)
                        .focusRequester(sheetFocus)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("选集", style = MaterialTheme.typography.titleMedium)
                            Text(vod.name, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(0.7f), maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { showEpisodes = false }) {
                            Icon(Icons.Default.Close, "关闭选集", tint = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                        items(vod.episodes) { ep ->
                            val selected = ep.url == episode?.url
                            Surface(
                                color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else Color.Transparent,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp).clickable {
                                    episode = ep; showEpisodes = false; vm.autoLoginJumpKey = ""; vm.playRetryTick++
                                },
                            ) {
                                Text(
                                    (if (selected) "▸ " else "") + ep.name,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // ── 更多（issue #81：低频功能收进二级面板，从底部滑入，不再弹大框） ──
        if (showMore) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        showMore = false
                    }
                    .focusProperties { canFocus = false },
            )
            AnimatedVisibility(
                visible = showMore,
                enter = slideInVertically { fullHeight -> fullHeight },
                exit = slideOutVertically { fullHeight -> fullHeight },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Column(
                    Modifier.fillMaxWidth().wrapContentHeight()
                        .background(MaterialTheme.colorScheme.surface)
                        .focusRequester(sheetFocus)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("更多", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        IconButton(onClick = { showMore = false }) {
                            Icon(Icons.Default.Close, "关闭", tint = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    val moreItems = listOf(
                        "详情" to Icons.Default.Info,
                        "跳过片头片尾" to Icons.Default.SkipNext,
                        "换源 / 线路" to Icons.Default.Settings,
                        "按键帮助" to Icons.Filled.Help,
                        "播放设置" to Icons.Default.Tune,
                    )
                    moreItems.forEach { (label, icon) ->
                        ListItem(icon = icon, label = label) {
                            showMore = false
                            when (label) {
                                "详情" -> detailsVisible = !detailsVisible
                                "跳过片头片尾" -> showSkipDialog = true
                                "换源 / 线路" -> showLines = true
                                "按键帮助" -> showKeyHelp = true
                                "播放设置" -> showSettings = true
                            }
                        }
                    }
                }
            }
        }

        // ── 换源（线路） ──
        if (showLines) {
            // v122：把空壳对话框做实——列出该片所有线路，选一条后按集名归一定位同一集切换。
            val lineFlags = remember(vod.episodes) {
                vod.episodes.map { it.flag.ifBlank { "默认线路" } }.distinct()
            }
            AlertDialog(
                onDismissRequest = { showLines = false },
                title = { Text("线路") },
                text = {
                    Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                        Text(
                            "当前：${flag.ifBlank { "默认线路" }} · ${episode?.name.orEmpty()}",
                            style = androidx.compose.material3.MaterialTheme.typography.titleSmall,
                        )
                        Spacer(Modifier.height(8.dp))
                        if (lineFlags.isEmpty()) {
                            Text("该片暂无可选线路，导入订阅后重试。", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                        }
                        lineFlags.forEach { lineFlag ->
                            val isCurrent = lineFlag == flag.ifBlank { "默认线路" }
                            val lineEps = vod.episodes.filter { it.flag.ifBlank { "默认线路" } == lineFlag }
                            TextButton(
                                onClick = {
                                    val idx = com.misatv.compose.player.matchEpisodeIndex(
                                        lineEps, episode?.name.orEmpty(),
                                        vod.episodes.indexOf(episode),
                                    )
                                    if (idx >= 0) {
                                        val target = lineEps[idx]
                                        episode = target
                                        autoTriedKeys = emptySet()
                                        vm.autoLoginJumpKey = ""
                                        vm.playRetryTick++
                                        android.widget.Toast.makeText(
                                            context, "已切换到线路「$lineFlag」· ${target.name}",
                                            android.widget.Toast.LENGTH_SHORT,
                                        ).show()
                                    } else {
                                        android.widget.Toast.makeText(
                                            context, "线路「$lineFlag」没有第 ${episode?.name.orEmpty()} 集",
                                            android.widget.Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                    showLines = false
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    (if (isCurrent) "● " else "○ ") + lineFlag + "（${lineEps.size} 集）",
                                    color = if (isCurrent)
                                        androidx.compose.material3.MaterialTheme.colorScheme.primary
                                    else androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showLines = false }) { Text("关闭") } },
            )
        }

        // ── 播放设置（画面比例 / 倍速 / 音量） ──
        if (showSettings) {
            AlertDialog(
                onDismissRequest = { showSettings = false },
                title = { Text("播放设置") },
                text = {
                    Column {
                        Text("画面比例", style = MaterialTheme.typography.titleSmall)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(listOf("自适应", "拉伸", "填充", "16:9", "4:3", "原始")) { label ->
                                val idx = listOf("自适应", "拉伸", "填充", "16:9", "4:3", "原始").indexOf(label)
                                FilterChip(selected = fit == idx, onClick = {
                                    fit = idx; vm.repo.prefs.playerFit = idx
                                }, label = { Text(label) })
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("倍速", style = MaterialTheme.typography.titleSmall)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)) { s ->
                                FilterChip(selected = speed == s, onClick = {
                                    speed = s; player.setPlaybackSpeed(s); vm.repo.prefs.playerSpeed = s
                                }, label = { Text("${s}x") })
                            }
                        }
                        // 对齐上游多音轨：多于一条音频轨时显示选择（Media3 TrackSelectionOverride）。
                        if (audioTracks.size > 1) {
                            Spacer(Modifier.height(12.dp))
                            Text("音轨", style = MaterialTheme.typography.titleSmall)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(audioTracks.size) { idx ->
                                    val opt = audioTracks[idx]
                                    FilterChip(selected = selectedAudioTrack == idx, onClick = {
                                        val grp = player.currentTracks.groups.firstOrNull { it.mediaTrackGroup.id == opt.groupId }
                                        if (grp != null) {
                                            val ov = androidx.media3.common.TrackSelectionOverride(grp.mediaTrackGroup, opt.trackIndex)
                                            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                                .setOverrideForType(ov).build()
                                            selectedAudioTrack = idx
                                        }
                                    }, label = { Text(opt.label) })
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("音量 ${(volume * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                        Slider(value = volume, onValueChange = { changeVolume(it) })
                        // 睡眠定时（对齐上游 sleep_timer_sheet）：固定时长到点暂停，或播完本集暂停。
                        Spacer(Modifier.height(12.dp))
                        Text("睡眠定时", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (sleepState.active) "当前：${com.misatv.compose.player.SleepTimer.badge()}" else "到点自动暂停播放，适合躺着看片时使用。",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(0.7f),
                        )
                        Spacer(Modifier.height(6.dp))
                        androidx.compose.material3.Button(onClick = { showSettings = false; showSleepDialog = true }) {
                            Text(if (sleepState.active) "修改 / 关闭定时" else "设置定时")
                        }
                        // 对齐上游外部播放器：把解析后的直链交给系统里已安装的播放器（VLC/mpv/MX 等）。
                        Spacer(Modifier.height(12.dp))
                        Text("外部播放器", style = MaterialTheme.typography.titleSmall)
                        Text("把当前直链交给系统里已安装的播放器（VLC / mpv / MX Player 等）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(0.7f))
                        Spacer(Modifier.height(6.dp))
                        androidx.compose.material3.Button(onClick = {
                            // v120：多集生成 m3u8 选集列表，整部剧交给外部播放器（对齐上游 cast_part.dart）。
                            com.misatv.compose.player.ExternalPlaylist.open(
                                context = context,
                                title = vod?.name.orEmpty(),
                                episodes = vod?.episodes.orEmpty(),
                                currentUrl = resolvedPlayUrl.ifBlank { episode?.url.orEmpty() },
                                headers = resolvedPlayHeaders,
                            )
                        }) { Text("用外部播放器打开（多集生成选集列表）") }

                        // 下载当前视频（对齐上游 playback_part.dart「下载视频」条目 / download_part.dart）。
                        // 用已解析直链 + 请求头下载到 Downloads/MisaTV，进度回填下载管理页。
                        Spacer(Modifier.height(12.dp))
                        Text("下载视频", style = MaterialTheme.typography.titleSmall)
                        Text("把当前集保存到应用下载目录（HLS/磁力线路不支持整文件下载）",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(0.7f))
                        Spacer(Modifier.height(6.dp))
                        androidx.compose.material3.Button(onClick = {
                            val url = resolvedPlayUrl
                            if (url.isBlank()) {
                                android.widget.Toast.makeText(context, "暂无已解析的播放地址", android.widget.Toast.LENGTH_SHORT).show()
                            } else {
                                val title = listOf(vod?.name.orEmpty(), episode?.name.orEmpty())
                                    .filter { it.isNotBlank() }.joinToString(" ")
                                    .ifBlank { "MisaTV 下载" }
                                val ok = com.misatv.compose.player.MediaDownloader.start(title, url, resolvedPlayHeaders)
                                android.widget.Toast.makeText(
                                    context,
                                    if (ok) "开始下载：$title（进度见 设置→下载管理）"
                                    else "当前线路不支持整文件下载或已在队列中",
                                    android.widget.Toast.LENGTH_SHORT,
                                ).show()
                                showSettings = false
                            }
                        }) { Text("下载当前视频") }

                        // 悬浮指标设置（对齐上游 player_overlay_settings.dart）。
                        Spacer(Modifier.height(12.dp))
                        Text("悬浮指标", style = MaterialTheme.typography.titleSmall)
                        Text("勾选播放画面四角显示的指标（点「详情」开关整层）",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(0.7f))
                        Spacer(Modifier.height(6.dp))
                        androidx.compose.material3.OutlinedButton(onClick = {
                            overlayMetricIdsDraft = overlayMetricIds
                            overlayFontSizeDraft = overlayFontSize
                            showSettings = false
                            showOverlaySettings = true
                        }) { Text("设置显示的指标") }
                    }
                },
                confirmButton = { TextButton(onClick = { showSettings = false }) { Text("完成") } },
            )
        }

        // ── 睡眠定时面板（对齐上游 sleep_timer_sheet.dart） ──
        if (showSleepDialog) {
            AlertDialog(
                onDismissRequest = { showSleepDialog = false },
                title = { Text("睡眠定时") },
                text = {
                    Column {
                        Text(
                            if (sleepState.active) "当前：${com.misatv.compose.player.SleepTimer.badge()}，到点自动暂停。"
                            else "到点自动暂停播放，适合躺着看片时使用。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(0.76f),
                        )
                        if (sleepState.active) {
                            TextButton(onClick = {
                                com.misatv.compose.player.SleepTimer.cancel()
                                showSleepDialog = false
                            }) { Text("关闭定时") }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("定时时长", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            com.misatv.compose.player.SleepTimer.presets.forEach { m ->
                                FilterChip(
                                    selected = sleepState.mode == com.misatv.compose.player.SleepTimer.Mode.DURATION && sleepState.minutes == m,
                                    onClick = {
                                        com.misatv.compose.player.SleepTimer.startDuration(m)
                                        showSleepDialog = false
                                    },
                                    label = { Text(com.misatv.compose.player.SleepTimer.presetLabel(m)) },
                                )
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        Text("或者", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(8.dp))
                        androidx.compose.material3.OutlinedButton(
                            onClick = {
                                com.misatv.compose.player.SleepTimer.startEndOfVideo()
                                showSleepDialog = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Default.Movie, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("播完当前视频后暂停（不连播）")
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("会跳过自动连播，等你自己决定看下一集。", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(0.55f))
                    }
                },
                confirmButton = { TextButton(onClick = { showSleepDialog = false }) { Text("完成") } },
            )
        }

        // ── 悬浮指标设置（对齐上游 player_overlay_settings.dart） ──
        if (showOverlaySettings) {
            AlertDialog(
                onDismissRequest = { showOverlaySettings = false },
                title = { Text("悬浮指标设置") },
                text = {
                    Column {
                        Text("勾选要在播放画面四角显示的指标；点底栏「详情」可随时开关整层。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(0.76f))
                        Spacer(Modifier.height(10.dp))
                        for ((corner, cornerLabel) in OverlayMetrics.corners) {
                            Text(cornerLabel, style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(4.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (m in OverlayMetrics.all.filter { it.corner == corner }) {
                                    FilterChip(
                                        selected = m.id in overlayMetricIdsDraft,
                                        onClick = {
                                            overlayMetricIdsDraft = if (m.id in overlayMetricIdsDraft)
                                                overlayMetricIdsDraft - m.id else overlayMetricIdsDraft + m.id
                                        },
                                        label = { Text(m.label) },
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("字号", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(12.dp))
                            androidx.compose.material3.Slider(
                                value = overlayFontSizeDraft,
                                onValueChange = { overlayFontSizeDraft = it },
                                valueRange = 10f..28f,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("${overlayFontSizeDraft.toInt()}px", style = MaterialTheme.typography.labelMedium)
                        }
                        TextButton(onClick = {
                            overlayMetricIdsDraft = OverlayMetrics.defaultIds
                            overlayFontSizeDraft = 13f
                        }) { Text("恢复默认") }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        overlayMetricIds = overlayMetricIdsDraft
                        overlayFontSize = overlayFontSizeDraft
                        vm.repo.prefs.overlayMetrics = overlayMetricIds.joinToString(",")
                        vm.repo.prefs.overlayFontSize = overlayFontSize
                        showOverlaySettings = false
                    }) { Text("完成") }
                },
                dismissButton = { TextButton(onClick = { showOverlaySettings = false }) { Text("取消") } },
            )
        }

        // ── 跳过片头片尾 ──
        if (showSkipDialog) {
            AlertDialog(
                onDismissRequest = { showSkipDialog = false },
                title = { Text("跳过片头片尾") },
                text = {
                    Column {
                        Text("片头时长（秒）：从头跳到该位置", style = MaterialTheme.typography.bodySmall)
                        Slider(value = skipIntro.toFloat(), valueRange = 0f..600f,
                            onValueChange = { skipIntro = it.toInt() },
                            onValueChangeFinished = { vm.repo.prefs.skipIntroSec = skipIntro })
                        Text("${skipIntro} 秒", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(12.dp))
                        Text("片尾时长（秒）：跳到「总时长 - 该值」", style = MaterialTheme.typography.bodySmall)
                        Slider(value = skipOutro.toFloat(), valueRange = 0f..600f,
                            onValueChange = { skipOutro = it.toInt() },
                            onValueChangeFinished = { })
                        Text("${skipOutro} 秒", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.Checkbox(checked = skipScopeAll, onCheckedChange = { skipScopeAll = it })
                            Text("应用到整部剧（否则只记本集）", style = MaterialTheme.typography.bodySmall)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("设置会记住，下次播放本集自动跳过片头。可在设置 → 片头片尾导入/导出分享给其他设备。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        vm.repo.saveSkip(vod?.id.orEmpty(), episode?.name.orEmpty(), skipIntro, skipOutro,
                            vod?.name.orEmpty(), skipScopeAll)
                        autoSkipDoneFor = ""
                        if (duration > 0) player.seekTo((skipIntro * 1000L).coerceAtMost(duration))
                        showSkipDialog = false
                    }) { Text("保存并跳片头") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        vm.repo.saveSkip(vod?.id.orEmpty(), episode?.name.orEmpty(), skipIntro, skipOutro,
                            vod?.name.orEmpty(), skipScopeAll)
                        autoSkipDoneFor = ""
                        if (duration > 0) player.seekTo((duration - skipOutro * 1000L).coerceAtLeast(0))
                        showSkipDialog = false
                    }) { Text("保存并跳片尾") }
                },
            )
        }

        if (showKeyHelp) {
            PlayerKeyHelpDialog(live = false, onDismiss = { showKeyHelp = false })
        }

        if (showDanmakuSettings) {
            DanmakuSettingsDialog(
                settings = vm.danmakuSettings,
                candidates = vm.danmakuCandidates,
                status = vm.danmakuStatus,
                loading = vm.danmakuLoading,
                onSettingsChange = { vm.updateDanmakuSettings(it) },
                onPickCandidate = { vm.selectDanmakuCandidate(it) },
                onDismiss = { showDanmakuSettings = false },
            )
        }

        if (showSubtitlePanel) {
            val subEp = episode?.name?.let { runCatching {
                com.misatv.compose.subtitle.SubtitleNormalizer.extractEp(it).toIntOrNull()
            }.getOrNull() }
            val subQuery = SubtitleQuery(
                title = vod?.name.orEmpty(),
                episode = subEp,
                rawName = vod?.name.orEmpty() + " " + (episode?.name.orEmpty()),
            )
            SubtitlePanelDialog(
                query = subQuery,
                candidates = vm.subtitleCandidates,
                choices = vm.subtitlePackageChoices,
                currentName = vm.subtitleName,
                status = buildString {
                    append(vm.subtitleStatus)
                    if (vm.subtitleHealthBadge.isNotBlank()) {
                        if (isNotBlank()) append("\n")
                        append("⚠ ").append(vm.subtitleHealthBadge).append("（内容为剧情梗概，非逐句对白）")
                    }
                },
                loading = vm.subtitleLoading,
                currentToken = vm.repo.prefs.assrtToken,
                onSearch = { q, refresh -> vm.searchSubtitles(q, refresh) },
                onTokenChange = { vm.repo.prefs.assrtToken = it },
                onDownload = { c -> vm.downloadSubtitle(c, vod?.name.orEmpty(), episode?.name.orEmpty()) },
                onPickChoice = { vm.pickSubtitleChoice(it) },
                onClear = { vm.clearSubtitle() },
                onDismiss = { showSubtitlePanel = false },
            )
        }
    }
}

/** 详情浮层：四角指标（1:1 _detailsOverlay + player_overlay_settings）。
 *
 * [enabled] 为勾选的指标 id 集合（OverlayMetrics），[fontSize] 为字号(px)。
 * 每项按 OverlayMetrics 定义的角落归位；值为空则该行不显示。
 */
@Composable
private fun DetailsOverlay(
    title: String,
    episode: String,
    source: String,
    line: String,
    resolution: String,
    clock: String,
    position: Long,
    duration: Long,
    buffered: Long,
    enabled: Set<String>,
    fontSize: Float,
    fps: String = "",
    codec: String = "",
    format: String = "",
    audio: String = "",
    net: String = "",
    volume: String = "",
    rate: String = "",
) {
    val base = fontSize.coerceIn(10f, 28f).sp
    val metricStyle = TextStyle(
        color = Color.White,
        fontSize = base,
        fontWeight = FontWeight.Medium,
        lineHeight = (base.value * 1.3f).sp,
        shadow = Shadow(color = Color.Black, blurRadius = 4f),
    )
    fun textFor(id: String): String? = when (id) {
        "title" -> title
        "episode" -> episode
        "resolution" -> resolution
        "fps" -> fps
        "codec" -> codec
        "format" -> format
        "source" -> source
        "line" -> line
        "clock" -> clock
        "progress" -> "${fmtTime(position)} / ${fmtTime(duration)}"
        "remaining" -> if (duration > 0) "-${fmtTime((duration - position).coerceAtLeast(0))}" else ""
        "buffer" -> if (buffered > 0) "缓冲 +${(buffered - position).coerceAtLeast(0) / 1000}s" else ""
        "net" -> net // 实时网速：Media3 onBandwidthEstimate + 中位数平滑（对齐上游）
        "audio" -> audio
        "volume" -> volume
        "rate" -> rate
        else -> ""
    }?.takeIf { it.isNotBlank() }

    Box(Modifier.fillMaxSize().padding(18.dp)) {
        for ((corner, align) in listOf(
            "tl" to Alignment.TopStart, "tr" to Alignment.TopEnd,
            "bl" to Alignment.BottomStart, "br" to Alignment.BottomEnd,
        )) {
            val ids = OverlayMetrics.all.filter { it.corner == corner && it.id in enabled }
            if (ids.isEmpty()) continue
            Column(
                Modifier.align(align),
                horizontalAlignment = if (corner.endsWith("r")) Alignment.End else Alignment.Start,
            ) {
                for (m in ids) {
                    val t = textFor(m.id) ?: continue
                    Text(
                        t,
                        style = if (m.id == "title") metricStyle.copy(
                            fontSize = (base.value + 4f).sp, fontWeight = FontWeight.Bold
                        ) else metricStyle,
                    )
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 直播播放页 — 1:1 对齐上游 lib__ui__pages__live_player_page.dart
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun LivePlayerPage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val player = remember { PlayerHub.get(context) }
    val channel = vm.liveChannel
    // v117：直播 UA 按「全局默认 + 地址片段/正则规则」解析，透传给播放与重定向取址。
    fun liveHeaders(url: String): Map<String, String> = com.misatv.compose.data.LiveUa.headers(
        url, vm.repo.prefs.liveUaGlobal, vm.repo.prefs.liveUaRulesJson
    )
    // v133：合并频道自带的 ua/referer/header（来自 JSON 订阅 / M3U 内联头），频道自身优先。
    fun liveHeaders(ch: com.misatv.compose.data.LiveChannel): Map<String, String> {
        val m = liveHeaders(ch.url).toMutableMap()
        if (ch.ua.isNotBlank()) m["User-Agent"] = ch.ua
        if (ch.referer.isNotBlank()) m["Referer"] = ch.referer
        m.putAll(ch.header)
        // v134：上游 live_parser.dart 的 origin 字段，作为 Origin 头透传（已有同名头不覆盖）。
        if (ch.origin.isNotBlank() && m.keys.none { it.equals("Origin", true) }) m["Origin"] = ch.origin
        return m
    }
    var controls by remember { mutableStateOf(true) }
    var controlsFocusHolding by remember { mutableStateOf(false) }
    // v137：直播控制栏同样按上游 chrome_auto_hide.dart 处理遥控器焦点保持。
    val chromeAutoHide = remember {
        com.misatv.compose.player.PlayerChromeAutoHide(onHide = { controls = false }, isPlaying = { true })
    }
    DisposableEffect(Unit) { onDispose { chromeAutoHide.dispose() } }
    // 音量完全跟随系统媒体音量。
    var volume by remember { mutableFloatStateOf(systemVolumeRatio(context)) }
    var volumeHudVisible by remember { mutableStateOf(false) }
    var volumeHudAt by remember { mutableLongStateOf(0L) }
    var brightness by remember { mutableFloatStateOf(windowBrightness(context)) }
    var brightnessHudVisible by remember { mutableStateOf(false) }
    var brightnessHudAt by remember { mutableLongStateOf(0L) }
    // 直播默认 FIT(contain)：画面完整居中、不裁剪、不溢出屏幕。
    // v56 曾改 ZOOM 铺满，但竖屏会把 16:9 源裁成一条脸部特写、横屏会切掉台标边缘，
    // 用户明确要求「竖屏居中、横屏不溢出」，故回到 FIT；想要无黑边可点比例按钮切 ZOOM。
    var fit by remember { mutableIntStateOf(0) }
    var showInfo by remember { mutableStateOf(false) }
    var showEpg by remember { mutableStateOf(false) }
    var showKeyHelp by remember { mutableStateOf(false) }
    // v135：上游直播播放器「换台」面板（分组 + 频道网格，打开即定位当前频道）。
    var showChannelPicker by remember { mutableStateOf(false) }
    var epgPrograms by remember { mutableStateOf<List<com.misatv.compose.data.EpgCatchup.Program>>(emptyList()) }
    var epgLoading by remember { mutableStateOf(false) }
    var playError by remember { mutableStateOf<String?>(null) }
    var autoSwitchTried by remember { mutableStateOf(false) }
    // v137：遥控器数字键换台输入缓冲（对齐上游 live_player_key_map.dart）。
    var channelInput by remember { mutableStateOf("") }
    fun switchChannelByNumber(input: String) {
        val number = input.toIntOrNull() ?: run { channelInput = ""; return }
        val list = vm.liveChannels
        val index = if (number in 1..list.size) number - 1 else number - 1
        val target = list.getOrNull(index)
        channelInput = ""
        if (target == null) {
            com.misatv.compose.RuntimeLog.warn("Live", "数字键换台越界：$number / ${list.size}")
            return
        }
        com.misatv.compose.RuntimeLog.log("Live", "数字键换台 -> ${target.name}")
        vm.liveChannel = target
        autoSwitchTried = false
        playError = null
        controls = true
    }

    fun stepChannel(delta: Int) {
        val list = vm.liveChannels
        if (list.isEmpty()) return
        val currentIndex = list.indexOfFirst { it.url == channel?.url }
        val next = if (currentIndex < 0) 0 else (currentIndex + delta).coerceIn(0, list.lastIndex)
        val target = list[next]
        if (target.url == channel?.url) return
        com.misatv.compose.RuntimeLog.log("Live", "遥控器换台 -> ${target.name}")
        vm.liveChannel = target
        autoSwitchTried = false
        playError = null
        controls = true
    }
    // v51：直播页支持横屏/竖屏切换（默认横屏），与点播一致。
    var fullscreen by remember { mutableStateOf(true) }
    val liveScope = rememberCoroutineScope()

    // v118：拉取节目单（全局 EPG 地址，频道 tvg-id/名称匹配）。
    fun loadEpg() {
        val ch = channel ?: return
        // v134：线路级地址（逗号分隔）+ 频道级 epg 一起收集，对齐上游 collectEpgUrls。
        val urls = com.misatv.compose.data.EpgCatchup.collectEpgUrls(
            vm.repo.prefs.epgUrl, listOf(ch.epg)
        )
        if (urls.isEmpty()) {
            epgPrograms = emptyList()
            return
        }
        showEpg = true
        epgLoading = true
        liveScope.launch {
            val keys = listOf(ch.tvgId, ch.epg, ch.name)
            com.misatv.compose.data.EpgCatchup.fetch(urls, keys)
                .onSuccess { epgPrograms = it }
                .onFailure { epgPrograms = emptyList() }
            epgLoading = false
        }
    }

    // 上游友好错误提示：原生错误信息是英文且不可操作，转成能直接照做的中文提示。
    fun friendlyLiveError(error: androidx.media3.common.PlaybackException): String {
        val raw = error.message.orEmpty()
        if (raw.contains("Source error", true) || raw.contains("VideoError", true)) {
            return "该线路无法播放：源已失效或地址格式不被识别。\n已尝试自动换线，可点「重试」或返回换一个频道。"
        }
        return "打开直播失败：$raw"
    }

    // 上游逻辑：当前线路打不开时自动换下一条（每次进入最多一次，避免循环重切）。
    fun scheduleNextLine(current: LiveChannel): Boolean {
        if (autoSwitchTried) return false
        val channels = vm.liveChannels
        // 优先切到「同名频道 + 不同线路」（你的订阅里 CCTV1 有两条：live.php 与 .m3u8）；
        // 没有同名备选时退回列表相邻的下一条。
        val next = channels.firstOrNull { it.name == current.name && it.url != current.url }
            ?: channels.let { list ->
                val idx = list.indexOfFirst { it.url == current.url }
                if (idx >= 0 && idx + 1 < list.size) list[idx + 1] else null
            }
        if (next == null || next.url == current.url) return false
        autoSwitchTried = true
        com.misatv.compose.RuntimeLog.log("Live", "线路失败自动切换 ${current.name} -> ${next.name} (${next.group}) url=${next.url.take(120)}")
        vm.liveChannel = next
        return true
    }

    // 直播页同样一进入就横屏全屏，并隐藏三键栏；退出时恢复竖屏与系统栏。
    LaunchedEffect(Unit) {
        (context as? Activity)?.let { forceLandscape(it) }
        fullscreen = true
    }

    // 直播全屏切换：横屏 ↔ 竖屏，与点播播放器一致（居中显示由 PlayerView resizeMode=FIT 保证）。
    fun toggleFullscreen() {
        val activity = context as? Activity ?: return
        fullscreen = !fullscreen
        if (fullscreen) forceLandscape(activity) else forcePortrait(activity)
    }
    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                com.misatv.compose.RuntimeLog.warn("Live", "播放失败: ${error.message}")
                val current = vm.liveChannel
                if (current != null && scheduleNextLine(current)) {
                    // 成功切到下一条线路，LaunchedEffect(channel) 会重新播放；本次不弹错误框。
                    playError = null
                    return
                }
                playError = friendlyLiveError(error)
            }
        }
        player.addListener(listener)
        // 直播播放期间保持屏幕常亮，避免自动熄屏。
        (context as? Activity)?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            (context as? Activity)?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            player.removeListener(listener)
            // 离开直播页必须彻底停流：PlayerHub 是全局单例，只靠页面销毁不会停止播放，
            // 返回主页后声音会一直持续。先移除监听再 stop，避免 stop 过程触发自动换线。
            runCatching {
                player.pause()
                player.stop()
                player.clearMediaItems()
            }
            com.misatv.compose.RuntimeLog.log("Live", "离开直播页，播放器已停止")
            // UDP 组播用独立播放器实例，也要一起停掉。
            PlayerHub.stopUdp()
            runCatching {
                (context as? Activity)?.let { act ->
                    act.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER
                    val p = act.window.attributes
                    p.flags = p.flags and WindowManager.LayoutParams.FLAG_FULLSCREEN.inv()
                    p.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE // 亮度恢复跟随系统
                    act.window.attributes = p
                    WindowCompat.getInsetsController(act.window, act.window.decorView)?.show(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
    }

    LaunchedEffect(channel) {
        if (channel != null) {
            playError = null
            com.misatv.compose.RuntimeLog.log("Live", "播放频道 name=${channel.name} url=${channel.url.take(160)}")
            PlayerHub.playLive(context, channel.url, channel.name, "直播", extraHeaders = liveHeaders(channel))
        }
    }
    LaunchedEffect(controls, controlsFocusHolding) {
        chromeAutoHide.applyFocusHolding(controlsFocusHolding)
        chromeAutoHide.cancel()
        if (controls) chromeAutoHide.schedule()
    }
    // HUD 统一按时间戳收口：按住手势期间每帧 setVisible(true) 不会重启本协程，抬手后必定隐藏。
    LaunchedEffect(Unit) {
        while (true) {
            val nowRt = android.os.SystemClock.elapsedRealtime()
            if (volumeHudVisible && nowRt - volumeHudAt > 1200) volumeHudVisible = false
            if (brightnessHudVisible && nowRt - brightnessHudAt > 1200) brightnessHudVisible = false
            delay(200)
        }
    }

    fun changeVolume(next: Float) {
        val v = next.coerceIn(0f, 1f)
        setSystemVolumeRatio(context, v)
        volume = systemVolumeRatio(context)
        player.volume = 1f
        volumeHudVisible = true
        volumeHudAt = android.os.SystemClock.elapsedRealtime()
    }
    fun changeBrightness(next: Float) {
        brightness = next.coerceIn(0.05f, 1f)
        setWindowBrightness(context, brightness)
        brightnessHudVisible = true
        brightnessHudAt = android.os.SystemClock.elapsedRealtime()
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx -> PlayerView(ctx).apply { this.player = player; useController = false } },
            update = { view ->
                view.resizeMode = when (fit) {
                    1 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    2 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
            modifier = Modifier.fillMaxSize()
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val code = e.nativeKeyEvent.keyCode
                    val layer = when {
                        showChannelPicker || showEpg || showKeyHelp || showInfo -> com.misatv.compose.player.LiveKeyLayer.PANEL
                        controlsFocusHolding -> com.misatv.compose.player.LiveKeyLayer.CHROME
                        else -> com.misatv.compose.player.LiveKeyLayer.ROOT
                    }
                    when (com.misatv.compose.player.TvKeys.actionOf(code, tvSemantics = true, layer = layer)) {
                        com.misatv.compose.player.LiveKeyAction.DIGIT -> {
                            val digit = com.misatv.compose.player.TvKeys.digitOf(code) ?: return@onPreviewKeyEvent false
                            val next = (channelInput + digit.toString()).take(4)
                            channelInput = next
                            controls = true
                            if (next.length >= 3) switchChannelByNumber(next) else chromeAutoHide.schedule()
                            true
                        }
                        com.misatv.compose.player.LiveKeyAction.CHANNEL_UP -> { stepChannel(-1); true }
                        com.misatv.compose.player.LiveKeyAction.CHANNEL_DOWN -> { stepChannel(1); true }
                        com.misatv.compose.player.LiveKeyAction.VOLUME_UP -> { changeVolume(volume + 0.1f); true }
                        com.misatv.compose.player.LiveKeyAction.VOLUME_DOWN -> { changeVolume(volume - 0.1f); true }
                        com.misatv.compose.player.LiveKeyAction.TOGGLE_MUTE -> {
                            changeVolume(if (volume <= 0.001f) 0.5f else 0f); true
                        }
                        com.misatv.compose.player.LiveKeyAction.OPEN_CHANNELS -> { showChannelPicker = true; true }
                        com.misatv.compose.player.LiveKeyAction.SHOW_HELP -> { showKeyHelp = true; true }
                        com.misatv.compose.player.LiveKeyAction.TOGGLE_PLAY -> {
                            if (player.isPlaying) player.pause() else player.play()
                            controls = true; true
                        }
                        com.misatv.compose.player.LiveKeyAction.STOP -> { player.stop(); true }
                        com.misatv.compose.player.LiveKeyAction.CLOSE_PANEL -> {
                            showChannelPicker = false; showEpg = false; showKeyHelp = false; showInfo = false; true
                        }
                        else -> if (code == android.view.KeyEvent.KEYCODE_H || code == android.view.KeyEvent.KEYCODE_F1) {
                            showKeyHelp = true; true
                        } else false
                    }
                }
                .pointerInput(Unit) {
                var lastTap = 0L
                var singleTapJob: kotlinx.coroutines.Job? = null
                val halfWidthPx = context.resources.displayMetrics.widthPixels / 2f
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var totalDy = 0f
                    var mode = 0 // 0=未定 2=纵向(左半屏亮度/右半屏音量)
                    var lastY = down.position.y
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            // issue #81：双击播放/暂停（单击延迟显隐，避免双击先闪一下控制栏）。
                            if (mode == 0) {
                                val now = android.os.SystemClock.elapsedRealtime()
                                if (now - lastTap < 300L) {
                                    singleTapJob?.cancel()
                                    singleTapJob = null
                                    lastTap = 0L
                                    if (player.isPlaying) player.pause() else player.play()
                                } else {
                                    lastTap = now
                                    singleTapJob?.cancel()
                                    singleTapJob = scope.launch {
                                        kotlinx.coroutines.delay(220L)
                                        controls = !controls
                                    }
                                }
                            }
                            break
                        }
                        val dy = change.position.y - lastY
                        totalDy = change.position.y - down.position.y
                        if (mode == 0 && kotlin.math.abs(totalDy) > 20f) mode = 2
                        if (mode == 2) {
                            if (down.position.x < halfWidthPx) changeBrightness(brightness - dy / 320f)
                            else changeVolume(volume - dy / 320f)
                        }
                        lastY = change.position.y
                        change.consume()
                    }
                }
            },
        )

        AnimatedVisibility(visible = controls, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize().onFocusChanged { controlsFocusHolding = it.hasFocus }) {
                Box(Modifier.fillMaxWidth().height(140.dp).align(Alignment.TopCenter).background(playerTopGradient))
                Box(Modifier.fillMaxWidth().height(200.dp).align(Alignment.BottomCenter).background(playerBottomGradient))

                Row(Modifier.fillMaxWidth().align(Alignment.TopStart)
                    .then(if (!fullscreen) Modifier.statusBarsPadding() else Modifier)
                    .padding(start = 8.dp, top = 8.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { actions.back() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Color.White)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(channel?.name ?: "直播", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${channel?.group ?: "直播"} · ${vm.site?.displayName.orEmpty()}",
                            color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                    }
                    IconButton(onClick = { loadEpg() }) {
                        Icon(Icons.Filled.CalendarMonth, "节目单/回看", tint = Color.White)
                    }
                    IconButton(onClick = { showChannelPicker = true }) {
                        Icon(Icons.Filled.GridView, "换台", tint = Color.White)
                    }
                    IconButton(onClick = { showKeyHelp = true }) {
                        Icon(Icons.Filled.Help, "按键帮助", tint = Color.White)
                    }
                    IconButton(onClick = { showInfo = true }) {
                        Icon(Icons.Default.Info, "频道信息", tint = Color.White)
                    }
                }

                Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(22.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    RoundButton(icon = if (player.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, size = 72) {
                        if (player.isPlaying) player.pause() else player.play()
                    }
                }

                // 直播 headline：红点 + 直播 + 实时 + 全屏切换按钮（v55 从顶栏移到底部）
                Row(Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .then(if (!fullscreen) Modifier.navigationBarsPadding() else Modifier)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = Color(0xFFFF5252), shape = CircleShape, modifier = Modifier.size(8.dp)) {}
                    Spacer(Modifier.width(8.dp))
                    Text("直播", color = Color.White.copy(alpha = 0.78f), fontSize = 12.sp, fontWeight = FontWeight.W600)
                    Spacer(Modifier.weight(1f))
                    Text("实时", color = Color.White.copy(alpha = 0.42f), fontSize = 11.sp)
                    Spacer(Modifier.width(4.dp))
                    // 画面比例切换：完整居中(FIT，默认) ↔ 铺满裁剪(ZOOM，无黑边但可能切边)。
                    IconButton(onClick = { fit = if (fit == 2) 0 else 2 }) {
                        Icon(Icons.Default.AspectRatio,
                            if (fit == 2) "画面铺满" else "完整画面", tint = Color.White)
                    }
                    Spacer(Modifier.width(4.dp))
                    // 底部全屏切换：横屏时显示「竖屏播放」图标，竖屏时显示「全屏播放」图标。
                    IconButton(onClick = { toggleFullscreen() }) {
                        Icon(if (fullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                            if (fullscreen) "竖屏播放" else "全屏播放", tint = Color.White)
                    }
                }
            }
        }

        // v78：已移除右下角常驻圆形全屏按钮；直播竖屏全屏切换保留在底部控制栏（headline 行）。

        if (playError != null) {
            Surface(color = Color(0xCC000000), shape = RoundedCornerShape(16.dp), modifier = Modifier.align(Alignment.Center).padding(24.dp)) {
                Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("直播播放失败", color = Color.White, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text(playError.orEmpty(), color = Color.White.copy(alpha = 0.78f), fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextButton(onClick = {
                            playError = null
                            channel?.let { ch -> liveScope.launch { PlayerHub.playLive(context, ch.url, ch.name, "直播", extraHeaders = liveHeaders(ch)) } }
                        }) { Text("重试", color = Color.White) }
                        TextButton(onClick = { actions.back() }) { Text("返回", color = Color.White) }
                    }
                }
            }
        }

        Box(Modifier.align(Alignment.BottomStart).padding(start = 24.dp, bottom = 100.dp)) {
            BrightnessHud(brightness, brightnessHudVisible)
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = 100.dp)) {
            VolumeHud(volume, volumeHudVisible)
        }

        if (showChannelPicker) {
            ChannelPickerSheet(
                channels = vm.liveChannels,
                current = channel,
                onPick = { picked ->
                    vm.liveChannel = picked
                    showChannelPicker = false
                },
                onDismiss = { showChannelPicker = false },
            )
        }

        if (showEpg) {
            AlertDialog(
                onDismissRequest = { showEpg = false },
                title = { Text("${channel?.name ?: "直播"} · 节目单") },
                text = {
                    Column {
                        if (vm.repo.prefs.epgUrl.isBlank()) {
                            Text("未配置 EPG 地址。请在「设置 → 直播源」填写 XMLTV 节目单地址后使用。",
                                style = MaterialTheme.typography.bodySmall)
                        } else if (epgLoading) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                androidx.compose.material3.CircularProgressIndicator(modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(10.dp))
                                Text("正在加载节目单…", style = MaterialTheme.typography.bodySmall)
                            }
                        } else if (epgPrograms.isEmpty()) {
                            Text("没有节目单数据（频道可能未列入该 EPG 源）。", style = MaterialTheme.typography.bodySmall)
                        } else {
                            val canCatchup = channel?.canCatchup == true
                            if (!canCatchup) {
                                Text("该频道未声明回看能力，仅显示节目单。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                                Spacer(Modifier.height(6.dp))
                            }
                            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                                items(epgPrograms) { p ->
                                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(p.title, style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = if (p.isLive) FontWeight.Bold else FontWeight.Normal,
                                                color = if (p.isLive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            val catchupUrl = channel?.let { com.misatv.compose.data.EpgCatchup.buildCatchupUrl(it, p) }
                                            if (canCatchup && (p.isPast || p.isLive) && catchupUrl != null) {
                                                TextButton(onClick = {
                                                    showEpg = false
                                                    val (pure, inline) = com.misatv.compose.player.PlayerHub.splitUrlHeaders(catchupUrl)
                                                    // v135：对齐上游 _channelHeaders（live_catchup_sheet.dart）：
                                                    // 频道自带 UA/Referer/Origin/header + 回看地址内联头合并，
                                                    // 再按「实际回看地址」重解一次 UA 规则（规则命中覆盖，否则不抢已有 UA）。
                                                    val h = (channel?.let { liveHeaders(it) }
                                                        ?: liveHeaders(pure)).toMutableMap().apply { putAll(inline) }
                                                    com.misatv.compose.data.LiveUa.applyLiveStreamUa(
                                                        h, pure, vm.repo.prefs.liveUaGlobal, vm.repo.prefs.liveUaRulesJson
                                                    )
                                                    liveScope.launch {
                                                        PlayerHub.playLive(context, pure, channel?.name ?: "回看",
                                                            "回看 · ${p.rangeFmt()}", extraHeaders = h)
                                                    }
                                                }) { Text(if (p.isLive) "从头看" else "回看") }
                                            } else {
                                                Text(if (p.isLive) "直播中" else if (p.isPast) "已结束" else "未开始",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
                                            }
                                        }
                                        Text("${p.rangeFmt()}", style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showEpg = false }) { Text("关闭") } },
            )
        }

        if (showKeyHelp) {
            PlayerKeyHelpDialog(live = true, onDismiss = { showKeyHelp = false })
        }

        if (showInfo) {
            AlertDialog(
                onDismissRequest = { showInfo = false },
                title = { Text(channel?.name ?: "直播") },
                text = {
                    Column {
                        Text("分组：${channel?.group ?: "默认"}")
                        Text("EPG：${channel?.epg?.ifBlank { "暂无" } ?: "暂无"}")
                        Text("地址：${channel?.url?.take(80) ?: ""}")
                    }
                },
                confirmButton = { TextButton(onClick = { showInfo = false }) { Text("关闭") } },
            )
        }
    }
}

/**
 * 弹幕设置面板（对齐上游弹幕源面板 + DanmakuSettings）：
 * 总开关、字号/速度/透明度/显示区域/密度、屏蔽词、内置弹幕源开关、自定义源、候选切换。
 */
@Composable
private fun DanmakuSettingsDialog(
    settings: DanmakuSettings,
    candidates: List<DanmakuCandidate>,
    status: String,
    loading: Boolean,
    onSettingsChange: (DanmakuSettings) -> Unit,
    onPickCandidate: (DanmakuCandidate) -> Unit,
    onDismiss: () -> Unit,
) {
    var customEndpointsText by remember {
        mutableStateOf(DanmakuUtil.customEndpointsText(settings.endpoints))
    }
    var blockWordsText by remember { mutableStateOf(settings.blockWords.joinToString("\n")) }

    fun commitEndpointToggle(url: String, enabled: Boolean) {
        val next = settings.endpoints.map { if (it.url == url) it.copy(enabled = enabled) else it }
        onSettingsChange(settings.copy(endpoints = next))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("弹幕设置") },
        text = {
            LazyColumn {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("显示弹幕", modifier = Modifier.weight(1f))
                        Switch(checked = settings.enabled, onCheckedChange = {
                            onSettingsChange(settings.copy(enabled = it))
                        })
                    }
                }
                item {
                    Text("字号：${settings.fontSize.toInt()}", style = MaterialTheme.typography.bodySmall)
                    Slider(value = settings.fontSize, valueRange = 12f..48f,
                        onValueChange = { onSettingsChange(settings.copy(fontSize = it)) })
                }
                item {
                    Text("速度：${settings.speed.toInt()}", style = MaterialTheme.typography.bodySmall)
                    Slider(value = settings.speed, valueRange = 20f..400f,
                        onValueChange = { onSettingsChange(settings.copy(speed = it)) })
                }
                item {
                    Text("不透明度：${(settings.opacity * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                    Slider(value = settings.opacity, valueRange = 0.1f..1f,
                        onValueChange = { onSettingsChange(settings.copy(opacity = it)) })
                }
                item {
                    Text("显示区域：${(settings.regionRatio * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                    Slider(value = settings.regionRatio, valueRange = 0.1f..1f,
                        onValueChange = { onSettingsChange(settings.copy(regionRatio = it)) })
                }
                item {
                    Text("密度：${(settings.density * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                    Slider(value = settings.density, valueRange = 0.1f..1f,
                        onValueChange = { onSettingsChange(settings.copy(density = it)) })
                }
                item {
                    OutlinedTextField(
                        value = blockWordsText,
                        onValueChange = { blockWordsText = it; onSettingsChange(settings.copy(blockWords = DanmakuUtil.normalizeBlockWords(it))) },
                        label = { Text("屏蔽词（每行一个，/正则/）") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                    )
                }
                item {
                    OutlinedTextField(
                        value = customEndpointsText,
                        onValueChange = { customEndpointsText = it },
                        label = { Text("自定义弹幕源（名字@地址，每行一个）") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                    )
                    TextButton(onClick = {
                        onSettingsChange(settings.copy(endpoints = DanmakuUtil.mergeEndpoints(settings.endpoints, customEndpointsText)))
                    }) { Text("应用自定义源") }
                }
                item { Text("弹幕源：", style = MaterialTheme.typography.titleSmall) }
                items(settings.endpoints) { ep ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${ep.name}  ${ep.url}", style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Switch(checked = ep.enabled, onCheckedChange = { commitEndpointToggle(ep.url, it) })
                    }
                }
                if (status.isNotBlank()) {
                    item {
                        Text(if (loading) "加载中…" else status, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
                if (candidates.isNotEmpty()) {
                    item { Text("切换弹幕（${candidates.size} 个候选）：", style = MaterialTheme.typography.titleSmall) }
                    items(candidates.take(30)) { c ->
                        TextButton(onClick = { onPickCandidate(c) }) {
                            Text("${c.title} · ${c.episodeTitle.ifBlank { c.episodeNumber }} · ${c.sourceName}",
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } },
    )
}

/**
 * 在线字幕面板（对齐上游 subtitle_panel.dart）：
 * 可编辑检索词、assrt token、来源列表、下载/多条选择、关闭字幕。
 */
@Composable
private fun SubtitlePanelDialog(
    query: SubtitleQuery,
    candidates: List<com.misatv.compose.subtitle.SubtitleCandidate>,
    choices: List<com.misatv.compose.subtitle.SubtitleChoice>,
    currentName: String,
    status: String,
    loading: Boolean,
    currentToken: String,
    onSearch: (SubtitleQuery, Boolean) -> Unit,
    onTokenChange: (String) -> Unit,
    onDownload: (com.misatv.compose.subtitle.SubtitleCandidate) -> Unit,
    onPickChoice: (com.misatv.compose.subtitle.SubtitleChoice) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    var keyword by remember { mutableStateOf(query.effectiveTitle()) }
    var token by remember { mutableStateOf(currentToken) }
    var showToken by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("在线字幕") },
        text = {
            LazyColumn {
                item {
                    OutlinedTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        label = { Text("检索词（可改，回车搜索）") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Row {
                        TextButton(onClick = { onSearch(query.withCustomKeyword(keyword.trim()), true) }) {
                            Text("搜索字幕")
                        }
                        if (currentName.isNotBlank()) {
                            TextButton(onClick = onClear) { Text("关闭字幕") }
                        }
                    }
                }
                item {
                    TextButton(onClick = { showToken = !showToken }) {
                        Text(if (showToken) "隐藏 assrt token" else "设置 assrt token（${if (token.isBlank()) "未填" else "已填"}）")
                    }
                    if (showToken) {
                        OutlinedTextField(
                            value = token,
                            onValueChange = { token = it; onTokenChange(it) },
                            label = { Text("assrt token（留空跳过该源）") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        Text("SubtitleCat 免 token；assrt 需在 assrt.net 申请。", style = MaterialTheme.typography.bodySmall)
                    }
                }
                when {
                    loading -> item { Text("加载中…", color = MaterialTheme.colorScheme.primary) }
                    choices.isNotEmpty() -> {
                        item { Text("压缩包内有 ${choices.size} 条字幕，选择一条：", style = MaterialTheme.typography.titleSmall) }
                        items(choices) { ch ->
                            TextButton(onClick = { onPickChoice(ch) }) {
                                Text("${ch.name} · ${ch.format.uppercase()} · ${ch.byteLength / 1024}KB", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    candidates.isNotEmpty() -> items(candidates) { c ->
                        TextButton(onClick = { onDownload(c) }) {
                            Column {
                                Text(c.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${c.providerName} · ${c.language.ifBlank { "未知语言" }} · ${c.format.uppercase()}" +
                                    if (c.episodeHint.isNotBlank()) " · 第${c.episodeHint}集" else " · 整片",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    else -> item { Text(status.ifBlank { "点「搜索字幕」开始" }, style = MaterialTheme.typography.bodySmall) }
                }
                if (status.isNotBlank() && !loading) {
                    item { Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } },
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// 播放器按键帮助（v119，对齐上游 player_key_help.dart：按 H/F1 或点帮助按钮打开）
// ─────────────────────────────────────────────────────────────────────────────
@Composable
private fun PlayerKeyHelpDialog(live: Boolean, onDismiss: () -> Unit) {
    val entries: List<Pair<String, String>> = if (live) listOf(
        "↑ / ↓" to "音量",
        "M" to "静音",
        "数字键" to "输入频道号换台",
        "Enter" to "全屏切换",
        "Esc" to "退出全屏 / 返回",
        "← / →" to "快退 / 快进（触屏左右半屏手势）",
        "H / F1" to "按键提示",
    ) else listOf(
        "空格" to "播放 / 暂停",
        "← / →" to "快退 / 快进 10 秒",
        "↑ / ↓" to "音量（跟随系统媒体音量）",
        "M" to "静音",
        "F / Enter" to "全屏切换",
        "Esc" to "退出全屏 / 返回",
        "H / F1" to "按键提示",
        "触屏左半屏" to "上下滑动调亮度",
        "触屏右半屏" to "上下滑动调音量",
        "长按" to "临时快进",
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (live) "直播播放器按键" else "播放器按键") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 420.dp)
                .verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                entries.forEach { (key, desc) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                        Text(key, modifier = Modifier.width(110.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        Text(desc, style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("知道了") } },
    )
}
