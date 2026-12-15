package com.misatv.compose.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.misatv.compose.data.Repository
import com.misatv.compose.data.Vod
import com.misatv.compose.spider.CoverResolver
import com.misatv.compose.spider.ImageRelay
import com.misatv.compose.spider.TmdbArtwork

/**
 * 全窗口共享对角渐变背景，1:1 对应上游 AppBackdropPainter。
 * 深色：0F130D → 121810 → 0D110C；浅色：F6FAF2 → F1F6ED → EDF3E9。
 */
@Composable
fun AppBackdrop(dark: Boolean, modifier: Modifier = Modifier) {
    val colors = if (dark) {
        listOf(Color(0xFF0F130D), Color(0xFF121810), Color(0xFF0D110C))
    } else {
        listOf(Color(0xFFF6FAF2), Color(0xFFF1F6ED), Color(0xFFEDF3E9))
    }
    Box(
        modifier
            .fillMaxSize()
            .background(Brush.linearGradient(colors, start = Offset.Zero, end = Offset.Infinite))
    )
}

/**
 * 半透明玻璃面板，1:1 对应上游 GlassPanel：对角渐变 + 1px 边框 + 22 模糊阴影。
 * 刻意不用 BackdropFilter，与上游性能策略一致。
 */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    radius: Int = 24,
    padding: androidx.compose.foundation.layout.PaddingValues = androidx.compose.foundation.layout.PaddingValues(16.dp),
    color: Color? = null,
    content: @Composable () -> Unit,
) {
    val dark = !MaterialTheme.colorScheme.isLight
    // 玻璃卡片：用有明确色相的淡墨绿半透明填充（而不是近白色），避免与浅色背景叠加后
    // 看起来像"白色长方形"；阴影压到很轻，去掉卡片外圈那道灰色边框感。
    // 注意：不能用 Offset.Infinite 作渐变终点——那会让卡片内几乎只显示 top 近白色。
    val bg = color ?: if (dark) Color(0xD61B2218) else Color(0x2E667A4E)
    val top = if (dark) Color(0xE0292F26) else Color(0x245F7247)
    val border = if (dark) Color(0x33FFFFFF) else Color(0x3C667A4E)
    val shape = RoundedCornerShape(radius.dp)
    Box(
        modifier
            .shadow(8.dp, shape, ambientColor = Color(0x12000000), spotColor = Color(0x12000000))
            .background(Brush.verticalGradient(listOf(top, bg)), shape)
            .border(1.dp, border, shape)
            .padding(padding),
        content = { content() },
    )
}

private val ColorScheme.isLight: Boolean
    get() = background.luminance() > 0.5f

private fun Color.luminance(): Float = (0.299f * red + 0.587f * green + 0.114f * blue)

@Composable
fun PageTitle(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    /** SubPage 顶部栏已经显示页面标题，内容区不要再重复一个大标题（避免顶部重叠/被裁切）。 */
    showTitle: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = if (showTitle) 14.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            if (showTitle) {
                Text(title, style = MaterialTheme.typography.headlineSmall)
                if (!subtitle.isNullOrBlank()) Spacer(Modifier.height(3.dp))
            }
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.66f))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

@Composable
fun SectionHeader(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        if (action != null) {
            Text(
                action,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { onAction() },
            )
        }
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, subtitle: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(48.dp, 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
            modifier = Modifier.size(72.dp),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.68f),
            textAlign = TextAlign.Center,
        )
        if (action != null) {
            Spacer(Modifier.height(18.dp))
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { onAction() },
            ) {
                Text(action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(horizontal = 20.dp, vertical = 9.dp))
            }
        }
    }
}

@Composable
fun LoadingBox(label: String = "正在加载…") {
    Column(
        modifier = Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(10.dp))
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun ChipRow(
    items: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp),
    ) {
        items(items) { item ->
            FilterChip(
                selected = item == selected,
                onClick = { onSelect(item) },
                label = { Text(item, style = MaterialTheme.typography.labelMedium) },
                shape = RoundedCornerShape(999.dp),
            )
        }
    }
}

private val posterGradients = listOf(
    Color(0xFF2E5038) to Color(0xFF131C19),
    Color(0xFF4A3B62) to Color(0xFF171420),
    Color(0xFF5A4030) to Color(0xFF1C1713),
    Color(0xFF2B4A5C) to Color(0xFF111A1F),
    Color(0xFF5B3648) to Color(0xFF1D1219),
)

/**
 * 历史 / 继续观看条目的海报（对齐上游 b0a7fcc `history_page.dart` /
 * `immersive_widgets.dart` 的 PosterImage 用法）：
 *   1. 先用记录里的 pic；
 *   2. 为空或加载失败时按片名走 CoverResolver 补图（豆瓣 rexxar，缓存 + 并发闸门）；
 *   3. 都不成功才显示占位。
 *
 * 关键点：上游同时移除了把「播放用 headers」传给海报站点的行为，这里同样不带任何
 * 站点 Cookie / Referer（只给豆瓣中继补固定 Referer），避免凭据泄露到图片 CDN。
 */
/**
 * 目录源常在片名前挂一个拼音首字母（如「L兰香如故」）。上游 PosterImage 在原名补图
 * 失败后再试去掉首字母的片名（仅当形如 `^[A-Z][一-龥]`）。返回 null 表示不适用。
 */
private fun stripPinyinInitial(name: String): String? {
    val t = name.trim()
    if (t.length < 2) return null
    if (t[0] !in 'A'..'Z') return null
    if (t[1] !in '\u4e00'..'\u9fff') return null
    return t.substring(1)
}

@Composable
fun HistoryPosterImage(
    name: String,
    url: String,
    modifier: Modifier = Modifier,
    placeholder: @Composable () -> Unit = {
        Box(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.Movie, null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                modifier = Modifier.size(30.dp),
            )
        }
    },
) {
    // 对齐上游 poster_image.dart 的候选顺序：网络图 → 片名补图(原名 → 去拼音首字母) → data URI → 占位。
    // data:image 内嵌图是小雅等目录源的站点图标，不是真海报，优先级最低；Coil 直连不稳，显式解码成 Bitmap。
    val isData = ImageRelay.isDataImage(url)
    val stripped = remember(name) { stripPinyinInitial(name) }
    // 候选列表在后台一次性算好（含两次按片名补图），UI 用索引逐个尝试，onError 推进 —— 避免多 effect 竞态。
    var candidates by remember(url, name) { mutableStateOf<List<String>>(emptyList()) }
    var attempt by remember(url, name) { mutableIntStateOf(0) }
    LaunchedEffect(url, name) {
        val list = mutableListOf<String>()
        if (url.isNotBlank() && !isData) list.add(url)
        var fill = runCatching { CoverResolver.resolve(name) }.getOrDefault("")
        if (fill.isBlank() && stripped != null) {
            fill = runCatching { CoverResolver.resolve(stripped) }.getOrDefault("")
        }
        if (fill.isNotBlank()) list.add(fill)
        if (isData && url.isNotBlank()) list.add(url)
        candidates = list
        attempt = 0
    }
    val candidate = candidates.getOrNull(attempt).orEmpty()
    if (candidate.isBlank()) {
        placeholder()
    } else {
        val context = LocalContext.current
        val model = remember(candidate) {
            if (ImageRelay.isDataImage(candidate)) {
                ImageRelay.decodeDataImage(candidate) ?: candidate
            } else {
                val display = ImageRelay.wrap(candidate)
                if (display != candidate) {
                    ImageRequest.Builder(context).data(display)
                        .addHeader("Referer", "https://www.douban.com/")
                        .build()
                } else display
            }
        }
        AsyncImage(
            model = model,
            contentDescription = name,
            contentScale = ContentScale.Crop,
            modifier = modifier,
            onError = { attempt++ },
        )
    }
}

/**
 * 海报卡片，1:1 对应上游 PosterCard：
 * 圆角16 封面 + 顶部到底部透明→黑渐变(stops 0.55→1) + 左上年份徽标 +
 * 右上自定义徽标/来源 + 底部评分文字 + 卡片下方两行标题。
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PosterCard(
    vod: Vod,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
    showSource: Boolean = false,
) {
    val (start, end) = posterGradients[kotlin.math.abs(vod.name.hashCode()) % posterGradients.size]
    // 豆瓣图片有防盗链（无 Referer 返回 418）：统一改写到本机 /img 中继补 Referer + UA，
    // 覆盖实时解析、持久缓存（旧原始 URL）、豆瓣推荐等所有来源；非豆瓣原样加载。
    val context = LocalContext.current
    // 上游 poster_image.dart：data:image 内嵌图（目录源站点图标）优先级低于片名补图。
    // 因此 pic 为空或是 data URI 时都先按片名补图，补不到才回落到内嵌图。
    val picIsData = ImageRelay.isDataImage(vod.pic)
    var imageFailed by remember(vod.pic) { mutableStateOf(false) }
    // 站点无海报（pic 为空或 data URI）时按片名补图：v132 豆瓣兜底（无需凭据）→ v124 TMDB（需用户配置凭据）。
    var fallbackPoster by remember(vod.pic, vod.name) { mutableStateOf("") }
    LaunchedEffect(vod.pic, vod.name) {
        if (vod.pic.isNotBlank() && !picIsData) return@LaunchedEffect
        val year = Regex("(19|20)\\d{2}").find(vod.name)?.value.orEmpty()
        // v132：先试豆瓣（对齐上游 cover_images.dart，按片名补图、缓存 + 3 并发闸门防风控）。
        var douban = runCatching { com.misatv.compose.spider.CoverResolver.resolve(vod.name, year) }.getOrDefault("")
        // 对齐上游 PostImage：目录源首字拼音（如「L兰香如故」）补不到时再试去掉首字母。
        if (douban.isBlank()) stripPinyinInitial(vod.name)?.let {
            douban = runCatching { com.misatv.compose.spider.CoverResolver.resolve(it, year) }.getOrDefault("")
        }
        if (douban.isNotBlank()) { fallbackPoster = douban; imageFailed = false; return@LaunchedEffect }
        val prefs = Repository.get(context).prefs
        if (!TmdbArtwork.isConfigured(prefs.tmdbApiKey, prefs.tmdbReadToken)) return@LaunchedEffect
        val url = TmdbArtwork.poster(vod.name, year, prefs.tmdbApiKey, prefs.tmdbReadToken)
        if (url.isNotBlank()) { fallbackPoster = url; imageFailed = false }
    }
    val effectivePic = when {
        fallbackPoster.isNotBlank() -> fallbackPoster
        vod.pic.isNotBlank() -> vod.pic  // 含 data URI：补图失败后的最后兜底
        else -> ""
    }
    val imageModel = remember(effectivePic) {
        if (ImageRelay.isDataImage(effectivePic)) {
            ImageRelay.decodeDataImage(effectivePic) ?: effectivePic
        } else {
            val displayUrl = ImageRelay.wrap(effectivePic)
            if (displayUrl != effectivePic) {
                // 已被改写到中继：中继负责 Referer；这里再补一份 header 作双保险。
                ImageRequest.Builder(context)
                    .data(displayUrl)
                    .addHeader("Referer", "https://www.douban.com/")
                    .build()
            } else {
                effectivePic
            }
        }
    }
    val interactionSource = remember { MutableInteractionSource() }
    val hover by interactionSource.collectIsHoveredAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (hover) 1.025f else 1f,
        animationSpec = androidx.compose.animation.core.tween(160),
        label = "posterScale",
    )
    Column(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clickable { onClick() }
            .hoverable(interactionSource),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.68f)
                .clip(RoundedCornerShape(16.dp))
        ) {
            if (effectivePic.isNotBlank() && !imageFailed) {
                AsyncImage(
                    model = imageModel,
                    contentDescription = vod.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    onError = { imageFailed = true },
                )
            } else {
                Box(
                    Modifier.fillMaxSize().background(Brush.linearGradient(listOf(start, end))),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        vod.name.take(6),
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White.copy(alpha = 0.88f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 10.dp),
                    )
                }
            }
            // 顶部透明 → 底部 60% 黑，stops 0.55→1
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color(0x99000000)),
                        startY = 0f,
                    )
                )
            )
            if (vod.year.isNotBlank()) {
                BadgeChip(text = vod.year, light = false, modifier = Modifier.padding(8.dp).align(Alignment.TopStart))
            }
            if (!badge.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.padding(8.dp).align(Alignment.TopStart),
                ) {
                    Text(badge, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
                }
            } else if (showSource && vod.siteKey.isNotBlank()) {
                BadgeChip(text = vod.siteKey, light = true, modifier = Modifier.padding(8.dp).align(Alignment.TopEnd))
            }
            if (vod.remarks.isNotBlank()) {
                Text(
                    vod.remarks,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = 9.dp, end = 9.dp, bottom = 9.dp),
                )
            }
            if (hover) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.18f)), Alignment.Center) {
                    Surface(shape = RoundedCornerShape(50), color = Color.White.copy(alpha = 0.24f), modifier = Modifier.size(44.dp)) {
                        Box(Modifier.fillMaxSize(), Alignment.Center) { Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(30.dp)) }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        // 对齐上游 hover_marquee_text：单行标题，鼠标悬停且被截断时跑马灯滚动；移动端无悬停保持静态省略。
        Text(
            vod.name,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = if (hover) Modifier.basicMarquee(
                iterations = Int.MAX_VALUE,
                velocity = 48.dp,
            ) else Modifier,
        )
    }
}

@Composable
private fun BadgeChip(text: String, light: Boolean, modifier: Modifier = Modifier) {
    Surface(
        color = if (light) Color.White.copy(alpha = 0.86f) else Color.Black.copy(alpha = 0.55f),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier,
    ) {
        Text(
            text,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = if (light) Color(0xFF222222) else Color.White,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
        )
    }
}

@Composable
fun PosterGrid(
    items: List<Vod>,
    onOpen: (Vod) -> Unit,
    columns: Int = 4,
    modifier: Modifier = Modifier,
) {
    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
        columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(columns),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        modifier = modifier,
    ) {
        items(items.size) { index -> PosterCard(vod = items[index], onClick = { onOpen(items[index]) }) }
    }
}

@Composable
fun SettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    trailing: @Composable () -> Unit = {},
    onClick: () -> Unit = {},
) {
    Surface(
        // 透明底 + 细边框：避免玻璃卡片内部再出现一块不透明白/灰长方形。
        // 关键：必须显式给 contentColor，否则 contentColorFor(Transparent) 返回黑色，导致深色主题下标题变黑字看不清。
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp).clickable { onClick() },
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            }
            trailing()
        }
    }
}
