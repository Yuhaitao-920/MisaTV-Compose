package com.misatv.compose.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.misatv.compose.data.SiteConfig
import com.misatv.compose.data.Vod
import com.misatv.compose.spider.MovieQuote
import com.misatv.compose.spider.QuoteService
import kotlinx.coroutines.delay
import kotlin.random.Random

/**
 * 首页：1:1 对应上游 home_page.dart 的常规（非沉浸）布局。
 * Header（品牌/台词/站点胶囊/站点搜索）→ 分类条 → 自适应海报网格 → 页码条。
 */
@Composable
fun HomePage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    val sites by vm.repo.sites.collectAsState()
    val spider by vm.repo.spiderState.collectAsState()
    var showFilter by remember { mutableStateOf(false) }
    var selectedFilters by remember { mutableStateOf(emptyMap<String, String>()) }
    var showSitePicker by remember { mutableStateOf(false) }

    // 上游 _Header 影视台词：先用缓存/内置顶上，异步刷新在线台词库，30s 随机轮换。
    val context = LocalContext.current
    var quotes by remember { mutableStateOf<List<MovieQuote>>(emptyList()) }
    var quoteIndex by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        val cached = withContext(Dispatchers.IO) { QuoteService.cachedPool(context) }
        quotes = cached
        quoteIndex = Random.nextInt(cached.size)
        val online = withContext(Dispatchers.IO) { QuoteService.load(context) }
        if (online.isNotEmpty()) {
            quotes = online
            quoteIndex = Random.nextInt(online.size)
        }
        while (true) {
            delay(30_000)
            if (quotes.size >= 2) {
                var next = Random.nextInt(quotes.size)
                if (next == quoteIndex) next = (next + 1) % quotes.size
                quoteIndex = next
            }
        }
    }

    // v107：用户主动切分类/翻页时 homeNavForce=true → force 拉新内容（绕过陈旧分类缓存），
    // 修复"重启后点分类 chip 高亮但内容还是上一分类"。首次进入/冷启动 homeNavForce=false，
    // 保持秒显缓存行为不变。消费后立即复位，避免影响下次普通重组。
    LaunchedEffect(vm.site?.key, vm.category, vm.page) {
        val force = vm.homeNavForce
        vm.homeNavForce = false
        vm.loadHome(force = force)
    }

    val actionsRef = actions
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // 顶部柔和渐变（对应上游浅绿氛围），只覆盖头部区域。
        Box(
            Modifier
                .fillMaxWidth()
                .height(220.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.04f),
                            androidx.compose.ui.graphics.Color.Transparent,
                        ),
                    ),
                ),
        )
        LazyColumn(Modifier.fillMaxSize()) {
        item {
            HomeHeader(
                vm, sites.size, spider.status,
                quote = quotes.getOrNull(quoteIndex),
                onImport = { actionsRef.go("subscription") },
                onPickSite = { showSitePicker = true },
                onSubmitSearch = { query ->
                    if (query.isNotBlank()) {
                        // v84 对齐上游：首页内联搜索 = 「仅搜索当前站点」，锁定当前站点进入沉浸式结果页。
                        vm.requestSearch(query, vm.site?.key)
                        actionsRef.go("search")
                    }
                },
                onQuoteSearch = { keyword ->
                    if (keyword.isNotBlank()) {
                        // 上游：点头像旁的影视台词 = 全源搜索（不锁定站点）。
                        vm.requestSearch(keyword)
                        actionsRef.go("search")
                    }
                },
            )
        }
        item { CategoryBar(vm, hasFilters = vm.home.filters.isNotEmpty(), onFilter = { showFilter = true }) }
        // v98 对齐上游 _revalidating：缓存命中后台刷新时，首页内容照常显示，只在顶部加一个小转圈提示。
        // 骨架屏（_LoadingBanner + _SkeletonGrid）只在完全没有缓存的首帧显示。
        if (vm.homeRevalidating) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("正在后台更新…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                }
            }
        }
        when {
            // 关键：有内容优先显示内容，骨架屏不能盖住已秒显的缓存（否则用户误以为"启动很慢"）。
            vm.home.items.isNotEmpty() -> {
                item {
                    // 动态高度：按屏幕宽度估算列数，避免固定 2000dp 在手机上留大片空白
                    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
                    val narrow = cfg.screenWidthDp < 720
                    val gridPadding = if (narrow) 20 else 28
                    val availW = cfg.screenWidthDp - gridPadding * 2
                    // 手机竖屏至少 3 列（对齐上游）；宽屏按 188dp 自适应。
                    val cols = if (narrow) maxOf(3, (availW + 14) / 202) else maxOf(1, (availW + 14) / 202)
                    val cardWidth = (availW - 14f * (cols - 1)) / cols
                    val rows = (vm.home.items.size + cols - 1) / cols
                    val cardH = cardWidth / 0.68f + 34f
                    val gridH = (rows * cardH + 16).dp
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(cols),
                        modifier = Modifier.fillMaxWidth().height(gridH),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        contentPadding = PaddingValues(horizontal = gridPadding.dp, vertical = 4.dp),
                        userScrollEnabled = false,
                    ) {
                        gridItems(vm.home.items) { vod ->
                            PosterCard(
                                vod = vod,
                                modifier = Modifier.fillMaxWidth(),
                                badge = if (vod.type == "分类") "分类" else null,
                                onClick = { actions.openDetail(vod) },
                            )
                        }
                    }
                }
                item { PageBar(vm) }
            }
            vm.homeLoading -> item {
                // 上游 _LoadingBanner + _SkeletonGrid：加载横幅 + 骨架卡片墙。
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text("正在加载「${vm.site?.displayName ?: "演示数据"}」…", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                val shell = vm.site?.api?.startsWith("csp_") == true
                                Text(
                                    if (shell) "加固壳站点首次解包约需 15 秒，请稍候…" else "正在获取站点内容…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        repeat(3) {
                            Column(Modifier.weight(1f)) {
                                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                    modifier = Modifier.fillMaxWidth().aspectRatio(0.68f)) {}
                            }
                        }
                    }
                }
            }
            vm.homeError != null -> item {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("加载失败：${vm.homeError}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(6.dp))
                    Text("若使用加固壳站点，请在「设置 → Spider 状态」确认 JAR 已加载；也可切换普通 http api 站点。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f))
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { vm.retryShell() }) { Text("重试") }
                        OutlinedButton(onClick = { showSitePicker = true }) { Text("切换站点") }
                        OutlinedButton(onClick = { actions.go("settings") }) { Text("去设置") }
                    }
                }
            }
            vm.home.items.isEmpty() -> item {
                EmptyState(Icons.Default.Search, "这个站点暂时没有内容", "换一个站点或分类看看，或导入你自己的 TVBox 订阅。", "导入订阅") { actions.go("subscription") }
            }
        }
        item { Spacer(Modifier.height(56.dp)) }
        }
    }

    if (showFilter) {
        AlertDialog(
            onDismissRequest = { showFilter = false },
            title = { Text("筛选") },
            text = {
                Column {
                    if (vm.home.filters.isEmpty()) {
                        Text("当前分类没有可用的筛选项", style = MaterialTheme.typography.bodySmall)
                    } else {
                        vm.home.filters.forEach { group ->
                            Text(group.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                            Row(Modifier.horizontalScroll(rememberScrollState())) {
                                group.values.forEach { value ->
                                    FilterChip(
                                        selected = selectedFilters[group.name] == value,
                                        onClick = { selectedFilters = selectedFilters + (group.name to value) },
                                        label = { Text(value) },
                                        modifier = Modifier.padding(end = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showFilter = false; vm.loadHome(force = true) }) { Text("应用") } },
            dismissButton = { TextButton(onClick = { selectedFilters = emptyMap(); showFilter = false }) { Text("清空") } },
        )
    }

    if (showSitePicker) {
        // 搜索框粘贴订阅地址 → 弹窗内直接导入并加载，不再跳转订阅页。
        SitePickerDialog(
            vm = vm,
            sites = sites,
            onDismiss = { showSitePicker = false },
        )
    }
}

/** 站点选择器：列出全部已导入站点，标注加固壳/http 类型，可搜索，点击即切换并刷新首页。 */
@Composable
private fun SitePickerDialog(
    vm: AppViewModel,
    sites: List<SiteConfig>,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var importing by remember { mutableStateOf(false) }
    var importMsg by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    // 搜索框内容看起来像订阅地址（含 http 或 .json 等）时，直接在本弹窗导入，
    // 不再跳转到「订阅与站点」页。普通关键字仍只做站点过滤。
    fun looksLikeSubscription(s: String): Boolean {
        val t = s.trim()
        return t.contains("http", true) || t.contains(".json", true) || t.contains(".txt", true)
    }

    fun doImport() {
        val target = query.trim()
        if (target.isBlank() || importing) return
        importing = true
        importMsg = "正在导入订阅…"
        scope.launch {
            vm.repo.importSubscription(target).fold(
                onSuccess = { count ->
                    importMsg = "已导入 $count 个站点，正在加载内容…"
                    vm.afterImport()
                    onDismiss() // 导入成功即关闭弹窗，首页直接显示新站点内容
                },
                onFailure = { error ->
                    importMsg = "导入失败：${error.message ?: "未知错误"}"
                    importing = false
                },
            )
        }
    }

    val showImportHint = query.isNotBlank() && looksLikeSubscription(query)
    val filtered = sites.filter {
        query.isBlank() || it.displayName.contains(query, true) || it.api.contains(query, true)
    }.sortedWith(
        // HTTP 站点可直接加载，优先展示；加固壳（csp_）需 JAR，排后面。
        compareByDescending<SiteConfig> { it.api.startsWith("http") }
            .thenBy { it.displayName }
    )
    AlertDialog(
        onDismissRequest = { if (!importing) onDismiss() },
        title = { Text("切换站点（${sites.size} 个）") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it; if (importMsg.isNotBlank() && !importing) importMsg = "" },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("搜索站点 / 粘贴订阅地址", maxLines = 1) },
                    leadingIcon = { Icon(Icons.Default.Search, null, modifier = Modifier.size(18.dp)) },
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (showImportHint && !importing) doImport() }),
                )
                if (showImportHint) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "检测到订阅地址，将直接导入并加载（无需跳转）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (importMsg.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        importMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (importMsg.startsWith("导入失败")) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.primary,
                    )
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    if (filtered.isEmpty()) {
                        item {
                            Text(
                                if (showImportHint) "点下方「导入订阅」即可直接加载此订阅" else "没有匹配的站点",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                    items(filtered) { site ->
                        val selected = vm.site?.key == site.key
                        val isCsp = site.api.startsWith("csp_")
                        val isHttp = site.api.startsWith("http")
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                                .clickable {
                                    vm.switchSite(site)
                                    onDismiss()
                                },
                        ) {
                            Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    if (isHttp) Icons.Default.Language else Icons.Default.Dns,
                                    null,
                                    tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(site.displayName, fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                                        fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        when {
                                            isCsp -> "加固壳 · 需加载 JAR"
                                            isHttp -> "HTTP · ${site.api.removePrefix("http://").removePrefix("https://").take(36)}"
                                            else -> site.api.take(36)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (selected) Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, enabled = !importing) { Text("关闭") } },
        dismissButton = {
            TextButton(
                onClick = {
                    if (showImportHint || query.isNotBlank()) doImport()
                    else importMsg = "请先粘贴订阅地址（http://... 或 .json）"
                },
                enabled = !importing,
            ) {
                Text(if (importing) "导入中…" else "导入订阅")
            }
        },
    )
}

/**
 * 首页头部（对齐上游 _Header：台词行关闭时的紧凑形态）。
 * 单行：站点胶囊 + 可用站点数 + 搜索图标 + 导入图标；
 * 点搜索图标在本行下方内联展开搜索框（不再跳二级页），图标变成关闭。
 */
@Composable
private fun HomeHeader(
    vm: AppViewModel,
    siteCount: Int,
    spiderStatus: String,
    quote: MovieQuote?,
    onImport: () -> Unit,
    onPickSite: () -> Unit,
    onSubmitSearch: (String) -> Unit,
    onQuoteSearch: (String) -> Unit,
) {
    val site = vm.site
    var searchExpanded by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 720
    LaunchedEffect(searchExpanded) {
        if (searchExpanded) runCatching { focusRequester.requestFocus() }
    }
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp, top = 4.dp, bottom = 8.dp)) {
        // 上游 _Header 台词行：应用图标 + 影视台词（点击全源搜索）+ 档案名 + 导入。
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                modifier = Modifier.size(40.dp),
            ) {
                Box(Modifier.fillMaxSize(), Alignment.Center) {
                    Icon(Icons.Default.Language, "MisaTV", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                // 上游 AnimatedSwitcher：台词轮换时 350ms 淡入淡出，点击用 searchKeyword 全源搜索。
                AnimatedContent(
                    targetState = quote?.display.orEmpty(),
                    transitionSpec = {
                        fadeIn(tween(350)) togetherWith fadeOut(tween(350))
                    },
                    label = "movieQuote",
                ) { display ->
                    Text(
                        display.ifBlank { "本地优先 · 无账号 · 无遥测" },
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable {
                            quote?.searchKeyword?.let { keyword ->
                                if (keyword.isNotBlank()) onQuoteSearch(keyword)
                            }
                        },
                    )
                }
                Text(
                    "本地优先 · 无账号 · 无遥测",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
            }
            IconButton(onClick = onImport) {
                Icon(Icons.Default.AddCircleOutline, "导入配置", tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f), modifier = Modifier.size(21.dp))
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // 站点胶囊：浅绿底、圆角 999、左侧 dns 图标、右侧上下箭头。
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                modifier = Modifier.clickable(onClick = onPickSite).widthIn(min = 132.dp, max = 200.dp),
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Dns, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(
                        site?.displayName ?: "未选择站点",
                        fontWeight = FontWeight.Bold, fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(5.dp))
                    Icon(Icons.Default.UnfoldMore, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(
                "$siteCount 个可用站点",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                modifier = Modifier.weight(1f),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            // 上游：宽屏站点行右侧直接放常驻「仅搜索当前站点」输入框；窄屏收成图标点击展开。
            if (wide) {
                Spacer(Modifier.width(12.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("搜索「${site?.displayName ?: "当前站点"}」", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Default.Search, null, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    shape = RoundedCornerShape(999.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmitSearch(query) }),
                    modifier = Modifier.width(280.dp).focusRequester(focusRequester),
                )
            } else {
                IconButton(onClick = {
                    searchExpanded = !searchExpanded
                    if (!searchExpanded) query = ""
                }) {
                    Icon(
                        if (searchExpanded) Icons.Default.Close else Icons.Default.Search,
                        if (searchExpanded) "关闭搜索" else "搜索",
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
                        modifier = Modifier.size(21.dp),
                    )
                }
            }
        }
        // 窄屏内联搜索框：绿色描边胶囊 + 放大镜 + 占位「搜索「站点名」」，回车即搜。
        if (!wide && searchExpanded) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("搜索「${site?.displayName ?: "当前站点"}」", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Default.Search, null, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                shape = RoundedCornerShape(999.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmitSearch(query) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
            )
        }
    }
}

/** 分类条：推荐 + 各分类 Chip（横向滚动）+ 右侧固定筛选按钮。 */
@Composable
private fun CategoryBar(vm: AppViewModel, hasFilters: Boolean, onFilter: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp, top = 6.dp, bottom = 12.dp).height(42.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            // 去重：上游数据里第一个分类通常就叫"推荐"，避免与硬编码项重复
            val chips = vm.home.categories.distinctBy { it.name }
            chips.forEachIndexed { idx, c ->
                if (idx > 0) Spacer(Modifier.width(10.dp))
                CategoryChip(c.name, selected = vm.category == c.id || (c.name == "推荐" && vm.category == "推荐")) { vm.switchCategory(c.id) }
            }
            if (chips.isEmpty()) {
                CategoryChip("推荐", selected = vm.category == "推荐") { vm.switchCategory("推荐") }
            }
        }
        Spacer(Modifier.width(10.dp))
        val enabled = hasFilters
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = if (enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.clickable(enabled = enabled) { onFilter() },
        ) {
            Row(Modifier.padding(horizontal = 15.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.FilterList, null, tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f), modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("筛选", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f))
            }
        }
    }
}

@Composable
private fun CategoryChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.26f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.62f),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f),
        )
    }
}

/** 页码条：上一页 / 当前页（点击跳转）/ 下一页。 */
@Composable
private fun PageBar(vm: AppViewModel) {
    var showJump by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 30.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        OutlinedButton(onClick = { vm.switchPage(vm.page - 1) }, enabled = vm.page > 1 && !vm.homeLoading, shape = RoundedCornerShape(999.dp)) {
            Text("上一页", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.width(16.dp))
        // 当前页码纯文本显示；点击弹出对话框跳页。避免常驻 OutlinedTextField 聚焦后出现绿色光标手柄遮挡数字（用户截图反馈）。
        Text(
            "${vm.page} / ${if (vm.home.pageCount > 0) vm.home.pageCount else "?"}",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clickable { showJump = true },
        )
        Spacer(Modifier.width(16.dp))
        OutlinedButton(onClick = { vm.switchPage(vm.page + 1) }, enabled = !vm.homeLoading, shape = RoundedCornerShape(999.dp)) {
            Text("下一页", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
    if (showJump) {
        var target by remember { mutableStateOf(vm.page.toString()) }
        AlertDialog(
            onDismissRequest = { showJump = false },
            title = { Text("跳转到页码") },
            text = {
                OutlinedTextField(
                    value = target,
                    onValueChange = { target = it },
                    label = { Text("页码（1 - ${if (vm.home.pageCount > 0) vm.home.pageCount else 999}）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number, imeAction = ImeAction.Done),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    target.toIntOrNull()?.let { if (it >= 1) vm.switchPage(it) }
                    showJump = false
                }) { Text("跳转") }
            },
            dismissButton = { TextButton(onClick = { showJump = false }) { Text("取消") } },
        )
    }
}
