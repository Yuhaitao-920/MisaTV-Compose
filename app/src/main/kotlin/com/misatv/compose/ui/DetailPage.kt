package com.misatv.compose.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.misatv.compose.data.DemoCatalog
import com.misatv.compose.data.DownloadItem
import com.misatv.compose.data.Vod
import com.misatv.compose.data.Episode
import com.misatv.compose.data.HistoryItem

/**
 * 详情页：1:1 对应上游 detail_page.dart 常规模式。
 * 背景大图 + 顶部栏 + 详情头（海报/标题/元信息/简介/按钮）+ 选集 + 相关推荐。
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun DetailPage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    val vod = vm.detail
    var favorite by remember { mutableStateOf(vod?.let { vm.repo.isFavorite(it.id) } ?: false) }
    // 详情头简介展开/收起（对齐参考样式：长简介先折叠，点「展开」看全文）
    var descExpanded by remember(vod?.id) { mutableStateOf(false) }

    LaunchedEffect(vod?.id) {
        val current = vod ?: return@LaunchedEffect
        vm.loadDetail(current)
    }

    if (vod == null) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { Text("内容不存在") }
        return
    }

    // 线路状态提升到顶层，播放按钮与选集区共用同一份「当前线路」。
    val flags = remember(vod.episodes) { vod.episodes.map { it.flag.ifBlank { "默认" } }.distinct() }
    var selectedFlag by remember(vod.id) { mutableStateOf(flags.firstOrNull() ?: "默认") }
    // v105：详情是异步加载的——进入时 vod.episodes 可能为空，selectedFlag 被 remember(vod.id)
    // 初始化成"默认"；随后 loadDetail 填充剧集（flag="夸克原画"），但 vod.id 没变 → selectedFlag
    // 卡在"默认"，导致 filter{flag==selectedFlag} 全过滤掉：线路 chip 不高亮、集数列表空、登录提示不显示
    // （截图"共14话"却只有"夸克原画"一个 chip、无集数，即此因）。派生有效值：旧值失效时自动回退首个线路。
    val effectiveFlag = if (selectedFlag in flags) selectedFlag else (flags.firstOrNull() ?: selectedFlag)
    val loggedCookies = vm.repo.driveCookies()
    // 播放按钮状态：①当前线路需网盘登录且未登录 → 去登录；②有该片播放记录 → 继续播放；③否则普通播放。
    val playHistory by vm.repo.history.collectAsState()
    val activeProvider = vm.repo.detectDriveProvider(effectiveFlag)
    val needLoginForPlay = activeProvider.isNotBlank() && loggedCookies[activeProvider].isNullOrBlank()
    val resumeRecord: HistoryItem? = playHistory.firstOrNull { it.vod.id == vod.id }
    // v122 跨线路续播定位（对齐上游 locateHistoryEpisode）：详情刷新后剧集顺序/线路可能变化，
    // 先用记忆的集名/地址精确归一，只有无集号标签才退回 index，避免续播错位到第一集。
    val resumeEpisode: Episode? = resumeRecord?.let { rec ->
        val located = com.misatv.compose.player.locateHistoryEpisode(
            allEpisodes = vod.episodes,
            rememberedFlag = rec.episodeFlag,
            rememberedUrl = rec.episodeUrl,
            rememberedName = rec.episodeName,
            historyIndex = rec.episodeIndex,
        )
        // 旧历史记录（无 name/url）走原 index 兜底，保持向后兼容。
        located?.let { vod.episodes.getOrNull(it) }
            ?: if (rec.episodeName.isBlank() && rec.episodeUrl.isBlank())
                vod.episodes.getOrNull(rec.episodeIndex) else null
    }
    val playLabel = when {
        needLoginForPlay -> "登录网盘"
        resumeRecord != null -> "继续播放"
        else -> "播放"
    }

    // 豆瓣附加区：按上游一次拉「相关推荐 + 影评」真实数据（取消原来的 DemoCatalog 假数据）。
    // 异步加载，失败保留空列表，不影响选集与播放。
    var doubanExtra by remember(vod.id) { mutableStateOf<com.misatv.compose.spider.DoubanApi.DetailExtra?>(null) }
    var recLoading by remember(vod.id) { mutableStateOf(true) }
    var selectedReview by remember(vod.id) { mutableStateOf<com.misatv.compose.spider.DoubanApi.Review?>(null) }
    LaunchedEffect(vod.id, vod.name) {
        recLoading = true
        // loadDetailExtra 是同步 OkHttp 请求，必须在 IO 线程执行；主线程会抛
        // NetworkOnMainThreadException 并被吞成 -1，导致「暂无相关推荐」。
        doubanExtra = withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.misatv.compose.spider.DoubanApi.loadDetailExtra(vod.name, vod.year)
        }
        recLoading = false
    }
    val doubanRecs = doubanExtra?.recommendations.orEmpty()
    val doubanReviews = doubanExtra?.reviews.orEmpty()
    // 豆瓣条目 → Vod 映射，供横向卡片墙复用 PosterCard（1:1 上游样式）
    val related = remember(doubanRecs) {
        doubanRecs.map { rec ->
            com.misatv.compose.data.Vod(
                id = "douban:" + rec.id,
                name = rec.title,
                pic = rec.poster,
                year = rec.year,
                remarks = rec.rating?.let { "豆瓣 ${String.format(java.util.Locale.US, "%.1f", it)}" }.orEmpty(),
                description = rec.subtitle,
            )
        }
    }
    // 上游默认：有相关推荐则选「相关推荐」，否则有影评选「影评」。
    var recommendTab by remember(vod.id, doubanExtra) {
        mutableStateOf(if (doubanRecs.isNotEmpty()) "相关推荐" else if (doubanReviews.isNotEmpty()) "影评" else "相关推荐")
    }
    // 点击推荐：对齐上游「回主界面并执行一次全源搜索」（而非直接开详情）。
    fun onRecommend(item: com.misatv.compose.data.Vod) {
        val kw = item.name
        vm.pendingSearch = kw
        vm.searchScopeSite = false // 全源
        actions.go("search")
    }
    val bg = MaterialTheme.colorScheme.background
    // 浅色主题下详情头是浅色背景，白字会看不清 → 跟随主题选文字色。
    val isLight = (0.299f * bg.red + 0.587f * bg.green + 0.114f * bg.blue) > 0.5f
    val heroTitle = if (isLight) MaterialTheme.colorScheme.onSurface else Color.White
    val heroBody = if (isLight) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f) else Color.White.copy(alpha = 0.82f)
    val heroIcon = if (isLight) MaterialTheme.colorScheme.onSurface else Color.White

    Box(Modifier.fillMaxSize().background(bg)) {
        // 可滚动内容
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            // 背景大图区（含顶部栏 + 详情头）
            Box(Modifier.fillMaxWidth()) {
                // 背景
                Box(Modifier.fillMaxWidth().height(260.dp)) {
                    if (vod.pic.isNotBlank()) {
                        AsyncImage(vod.pic, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Box(Modifier.fillMaxSize().background(bg.copy(alpha = 0.45f)))
                    Box(Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(bg.copy(alpha = 0.1f), bg.copy(alpha = 0.6f), bg),
                        )
                    ))
                }
                Column {
                    // 顶部栏
                    // 顶部只留返回 + 收藏两个圆钮（对齐参考图，避免多按钮拥挤重叠）。
                    // statusBarsPadding 避开状态栏，防止图标与状态栏重叠。
                    Row(
                        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(shape = RoundedCornerShape(50), color = Color.White.copy(alpha = 0.22f)) {
                            IconButton(onClick = { actions.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = heroIcon) }
                        }
                        Spacer(Modifier.weight(1f))
                        Surface(shape = RoundedCornerShape(50), color = Color.White.copy(alpha = 0.22f)) {
                            IconButton(onClick = { favorite = !favorite; vm.repo.toggleFavorite(vod) }) {
                                Icon(if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "收藏", tint = if (favorite) Color(0xFFFF6B6B) else heroIcon)
                            }
                        }
                    }
                    // 详情头
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                        // 小海报（2:3）：占左侧约 1/3，标题区留足宽度，对齐参考图比例
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f), shadowElevation = 12.dp,
                            modifier = Modifier.width(92.dp).aspectRatio(2f / 3f)) {
                            if (vod.pic.isNotBlank()) {
                                AsyncImage(vod.pic, vod.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(vod.name, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold, color = heroTitle, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(8.dp))
                            // v96：对齐上游 detail_page.dart 标签区——用 Wrap（这里 FlowRow）
                            // 自动换行，放不下就换下一行；remarks 是角标定位，部分源把诊断
                            // 信息塞进去，超 16 字截断成角标长度（如「更新至170集/共180集」），
                            // 否则原样 Row 会被压成两行撑破胶囊、盖住真正的元数据。
                            androidx.compose.foundation.layout.FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (vod.year.isNotBlank()) MetaPill(vod.year.trim())
                                if (vod.area.isNotBlank()) MetaPill(vod.area.trim())
                                if (vod.type.isNotBlank()) MetaPill(vod.type.trim())
                                if (vod.remarks.isNotBlank()) {
                                    val r = vod.remarks.trim()
                                    MetaPill(if (r.length > 16) r.substring(0, 16) + "…" else r, highlight = true)
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            if (vod.director.isNotBlank()) Text("导演 ${vod.director}", style = MaterialTheme.typography.bodySmall, color = heroBody)
                            if (vod.actor.isNotBlank()) Text("主演 ${vod.actor}", style = MaterialTheme.typography.bodySmall, color = heroBody, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(12.dp))
                            val desc = vod.description.ifBlank { "暂无简介" }
                            Text(
                                desc,
                                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                                color = heroBody,
                                maxLines = if (descExpanded) Int.MAX_VALUE else 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (desc.length > 48) {
                                Text(
                                    if (descExpanded) "收起" else "展开",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.clickable { descExpanded = !descExpanded }.padding(vertical = 2.dp),
                                )
                            }
                        }
                    }
                    // 播放按钮独占整行（对齐参考图：单个宽绿胶囊）。
                    // 文案：未登录网盘→"登录网盘"；有播放记录→"继续播放"；否则→"播放"。
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.fillMaxWidth().height(48.dp).clickable {
                                if (needLoginForPlay) {
                                    // 当前线路需网盘登录：直接进登录页，登录后返回可继续播放。
                                    vm.pendingLoginProvider = activeProvider
                                    actions.go("driveLogin")
                                    return@clickable
                                }
                                // 详情可能仍在异步加载，剧集为空时先补详情再进播放，避免"无可播剧集"卡死。
                                if (vod.episodes.isEmpty()) {
                                    kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.Main) {
                                        val fresh = withContext(kotlinx.coroutines.Dispatchers.IO) { vm.repo.detail(vod) }
                                        if (fresh.episodes.isNotEmpty()) vm.detail = fresh
                                        actions.openPlayer(if (fresh.episodes.isNotEmpty()) fresh else vod, fresh.episodes.firstOrNull())
                                    }
                                } else {
                                    // 有播放记录则定位到记录剧集（继续播放），否则第一集。
                                    actions.openPlayer(vod, resumeEpisode ?: vod.episodes.firstOrNull())
                                }
                            },
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(if (needLoginForPlay) Icons.Default.Cloud else Icons.Default.PlayArrow,
                                    null, tint = Color.White, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(playLabel, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
            // 选集：对齐上游按线路（vod_play_from）分组，Tab 切换后显示该线路集数。
            if (vod.episodes.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("选集", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                        Spacer(Modifier.width(8.dp))
                        Text("共 ${vod.episodes.size} 话", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                    }
                    Spacer(Modifier.height(6.dp))
                    // 线路 Tab（横向滚动）
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                            flags.forEach { flag ->
                                val selected = flag == effectiveFlag
                                val provider = vm.repo.detectDriveProvider(flag)
                                val needLogin = provider.isNotBlank() && loggedCookies[provider].isNullOrBlank()
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.clickable { selectedFlag = flag },
                                ) {
                                    Row(Modifier.padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (selected) Icon(Icons.Default.Check, null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onPrimary)
                                        Text(flag, fontSize = 13.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                                        if (needLogin) {
                                            Spacer(Modifier.width(5.dp))
                                            Text("需登录", fontSize = 10.sp, color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                    }
                    Spacer(Modifier.height(6.dp))
                    // 当前线路的网盘登录提示
                    val currentProvider = vm.repo.detectDriveProvider(effectiveFlag)
                    if (currentProvider.isNotBlank() && loggedCookies[currentProvider].isNullOrBlank()) {
                        androidx.compose.material3.Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth().clickable {
                                vm.pendingLoginProvider = currentProvider
                                actions.go("driveLogin")
                            },
                        ) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Cloud, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                                Spacer(Modifier.width(8.dp))
                                Text("「$effectiveFlag」需登录网盘，点此登录", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    // 该线路集数：对齐上游 detail_page.dart 的 Wrap 流式网格 chip（每集一个方块，
                    // minWidth 64 / 圆角 10 / 选中 primary 底），而非单列垂直列表。
                    val lineEpisodes = vod.episodes.filter { (it.flag.ifBlank { "默认" }) == effectiveFlag }
                    if (lineEpisodes.isEmpty()) {
                        Text("暂无选集", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                    } else {
                        androidx.compose.foundation.layout.FlowRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            lineEpisodes.forEach { ep ->
                                val epFlag = ep.flag.ifBlank { "默认" }
                                val epProvider = vm.repo.detectDriveProvider(epFlag)
                                val epNeedLogin = epProvider.isNotBlank() && vm.repo.driveCookies()[epProvider].isNullOrBlank()
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (epNeedLogin) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                            else MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable {
                                        // 该集所属线路需网盘登录且未登录 → 跳登录页；否则直接播放。
                                        if (epNeedLogin) {
                                            vm.pendingLoginProvider = epProvider
                                            actions.go("driveLogin")
                                        } else {
                                            actions.openPlayer(vod, ep)
                                        }
                                    },
                                ) {
                                    Text(
                                        ep.name,
                                        fontSize = 13.sp,
                                        color = if (epNeedLogin) MaterialTheme.colorScheme.onSurface
                                                else MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            // v111 演职员：对齐上游 detail_page.dart 的 _CastCard —— 豆瓣人物真实头像 + 名字 + 饰演角色，
            // 点击头像/名字全源搜索；豆瓣未返回或无头像时回退到源字段名字 + 人像剪影占位（不再显示姓氏首字）。
            val doubanCast = doubanExtra?.cast.orEmpty()
            val staff: List<com.misatv.compose.spider.DoubanApi.CastMember> = remember(vod.id, doubanCast) {
                if (doubanCast.isNotEmpty()) {
                    doubanCast.take(12)
                } else {
                    // v166：对齐上游 detail_page.dart::_castMembers —— 源字段按 [,，/、;；|] 切开，
                    // 逐个走 castNameFromToken 清洗（"孟子义(饰暮晚摇)"→"孟子义"，职务/角色片段丢弃），去重。
                    // 保留本地导演/演员两组展示结构，但两组都清洗，避免角色后缀和职务词刷进演员列表。
                    val sep = Regex("[,，/、;；|]")
                    val seen = HashSet<String>()
                    fun clean(field: String): List<String> = field.split(sep)
                        .mapNotNull { com.misatv.compose.spider.DoubanApi.castNameFromToken(it) }
                        .filter { seen.add(it) }
                    val directors = clean(vod.director)
                    val actors = clean(vod.actor)
                    (directors.map { com.misatv.compose.spider.DoubanApi.CastMember(it, "", "导演", "导演") } +
                        actors.map { com.misatv.compose.spider.DoubanApi.CastMember(it, "", "演员", "演员") }).take(12)
                }
            }
            if (staff.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text("演职员", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        staff.forEach { member ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.width(76.dp).clickable {
                                    // 对齐上游：点演员头像/名字 → 回主界面全源搜索该演员。
                                    vm.pendingSearch = member.name
                                    vm.searchScopeSite = false
                                    actions.go("search")
                                },
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                    modifier = Modifier.size(width = 76.dp, height = 96.dp).clip(RoundedCornerShape(14.dp)),
                                ) {
                                    Box(Modifier.fillMaxSize(), Alignment.Center) {
                                        if (member.avatar.isNotBlank()) {
                                            AsyncImage(
                                                model = member.avatar,
                                                contentDescription = member.name,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        } else {
                                            // 无头像占位：渐变底 + 人像剪影（对齐上游 _CastPlaceholder，不再用姓氏首字）。
                                            Box(
                                                Modifier.fillMaxSize().background(
                                                    Brush.linearGradient(
                                                        listOf(
                                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                                            MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                                                        )
                                                    )
                                                ),
                                                Alignment.Center,
                                            ) {
                                                Icon(
                                                    Icons.Default.Person,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(30.dp),
                                                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                                                )
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(member.name, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurface)
                                val roleLabel = member.role.ifBlank { member.category }
                                if (roleLabel.isNotBlank()) {
                                    Text(roleLabel, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                                }
                            }
                        }
                    }
                }
            }
            // 豆瓣附加区：标题 + Tab（相关推荐 / 影评），对齐上游 _DoubanExtraPanel。
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text("豆瓣", fontSize = 17.sp, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    val tabs = when {
                        recLoading -> listOf("相关推荐", "影评")
                        doubanRecs.isEmpty() && doubanReviews.isEmpty() -> listOf("相关推荐")
                        else -> listOf("相关推荐", "影评").filter {
                            (it == "相关推荐" && doubanRecs.isNotEmpty()) || (it == "影评" && doubanReviews.isNotEmpty())
                        }
                    }
                    tabs.forEach { tab ->
                        val active = tab == recommendTab
                        Column(horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable { recommendTab = tab }) {
                            Text(tab, fontSize = if (active) 17.sp else 15.sp,
                                fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium,
                                color = if (active) MaterialTheme.colorScheme.onSurface
                                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
                            if (active) {
                                Spacer(Modifier.height(4.dp))
                                Box(Modifier.size(width = 24.dp, height = 3.dp).clip(RoundedCornerShape(2.dp))
                                    .background(MaterialTheme.colorScheme.primary))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            // 相关推荐：对齐上游 — 豆瓣真实数据 + 横向滚动卡片墙（124dp 竖海报 + 年份 + 豆瓣评分）。
            // 点击条目回主界面全源搜索。
            if (recommendTab == "相关推荐") {
                when {
                    recLoading -> {
                        Box(Modifier.fillMaxWidth().height(200.dp), Alignment.Center) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
                        }
                    }
                    related.isEmpty() -> {
                        Box(Modifier.fillMaxWidth().height(160.dp), Alignment.Center) {
                            Text("暂无相关推荐", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
                        }
                    }
                    else -> {
                        androidx.compose.foundation.lazy.LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        ) {
                            items(related.size) { idx ->
                                Box(Modifier.width(124.dp)) {
                                    PosterCard(related[idx], { onRecommend(related[idx]) })
                                }
                            }
                        }
                    }
                }
            } else if (recommendTab == "影评") {
                // 对齐上游 _DoubanExtraPanel：标题（2 行）+ 摘要（3 行）+ 作者 · 评分，点击弹窗看全文。
                when {
                    recLoading -> {
                        Box(Modifier.fillMaxWidth().height(200.dp), Alignment.Center) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
                        }
                    }
                    doubanReviews.isEmpty() -> {
                        Box(Modifier.fillMaxWidth().height(160.dp), Alignment.Center) {
                            Text("暂无影评", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
                        }
                    }
                    else -> {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                            doubanReviews.forEachIndexed { idx, review ->
                                if (idx > 0) {
                                    Box(Modifier.fillMaxWidth().height(1.dp)
                                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)))
                                }
                                Column(Modifier.fillMaxWidth().clickable { selectedReview = review }
                                    .padding(vertical = 6.dp)) {
                                    Text(review.title, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (review.abstract.isNotBlank()) {
                                        Spacer(Modifier.height(5.dp))
                                        Text(review.abstract, fontSize = 13.sp, lineHeight = 20.sp,
                                            maxLines = 3, overflow = TextOverflow.Ellipsis,
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.66f))
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    val meta = mutableListOf<String>()
                                    if (review.author.isNotBlank()) meta.add(review.author)
                                    review.rating?.let {
                                        meta.add("${String.format(java.util.Locale.US, "%.1f", it)} 星")
                                    }
                                    if (meta.isNotEmpty()) {
                                        Text(meta.joinToString(" · "), fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.42f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(40.dp))
        }
        // 影评弹窗：对齐上游 _showReview。
        selectedReview?.let { review ->
            AlertDialog(
                onDismissRequest = { selectedReview = null },
                title = { Text(review.title, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
                text = {
                    Column {
                        val meta = mutableListOf<String>()
                        if (review.author.isNotBlank()) meta.add(review.author)
                        review.rating?.let {
                            meta.add("${String.format(java.util.Locale.US, "%.1f", it)} 星")
                        }
                        if (meta.isNotEmpty()) {
                            Text(meta.joinToString(" · "), fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(review.abstract.ifBlank { "暂无摘要" }, fontSize = 14.sp, lineHeight = 22.sp)
                    }
                },
                confirmButton = { TextButton(onClick = { selectedReview = null }) { Text("关闭") } },
            )
        }
    }
}

@Composable
private fun MetaPill(text: String, highlight: Boolean = false) {
    val bg = MaterialTheme.colorScheme.background
    val isLight = (0.299f * bg.red + 0.587f * bg.green + 0.114f * bg.blue) > 0.5f
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (highlight) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                else if (isLight) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                else Color.White.copy(alpha = 0.15f),
    ) {
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            color = if (highlight) MaterialTheme.colorScheme.primary
                    else if (isLight) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
                    else Color.White.copy(alpha = 0.9f),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp))
    }
}
