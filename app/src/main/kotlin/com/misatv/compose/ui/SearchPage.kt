package com.misatv.compose.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.ceil
import coil.compose.AsyncImage
import com.misatv.compose.data.SearchSourceStat
import com.misatv.compose.data.Vod

/**
 * 搜索页：v84 起 1:1 对齐上游沉浸式搜索页（search_page.dart）。
 * 顶部「搜索」+ 全源/锁定站点提示 → 搜索框 → pinned 图钉行 → 结果统计卡片
 * （找到 N 条 / M 个源命中 / 源标签横向筛选）→ 结果网格（站点角标 + 另有 N 个源）。
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SearchPage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    var input by remember { mutableStateOf(vm.searchText) }
    val progress = vm.searchProgress
    val hasResult = vm.searchResults.isNotEmpty() || vm.searchLoading || progress != null
    // v87 对齐上游 _showVariants：点卡片「另有 N 个源」弹出同名跨源候选。
    var variantsSheet by remember { mutableStateOf<Pair<Vod, List<Vod>>?>(null) }

    /**
     * 上游 _variantsFor：从 progress.sourceItems（各源未去重原始结果）按片名+年份归组。
     * 换源进详情必须用候选自身的 siteKey/id，不能拿代表条目的 id 去 B 源。
     */
    val showVariants: (Vod) -> Unit = { vod ->
        // v88：与 Repository 合并同口径（片名+年份规范化），否则候选按 id 分组对不上。
        fun keyOf(v: Vod) = vm.repo.dedupeKeyOf(v)
        val target = keyOf(vod)
        val all = progress?.sourceItems?.values?.flatten().orEmpty()
        // v94：候选来自 sourceItems 的原始 Vod，只有合并快照才补 sourceName，
        // 这里直接用会 fallback 到英文 siteKey。用站点表的 displayName 兜底，
        // 保证弹层显示中文站点名（与结果卡角标、命中日志同一口径）。
        val nameByKey = vm.repo.sites.value.associate { it.key to it.displayName }
        val candidates = all.filter { keyOf(it) == target }
            .distinctBy { it.siteKey + "\u0000" + it.id }
            .map { v -> if (v.sourceName.isBlank()) v.copy(sourceName = nameByKey[v.siteKey] ?: v.siteKey) else v }
            .sortedBy { it.sourceName }
        if (candidates.size > 1) variantsSheet = vod to candidates
    }

    LaunchedEffect(vm.pendingSearch) {
        vm.pendingSearch?.let { query ->
            input = query
            vm.search(query)
            vm.pendingSearch = null
        }
    }

    val submit: (String) -> Unit = { q ->
        input = q
        if (q.isNotBlank()) {
            // 在搜索页本地提交 = 全源搜索；清除从首页带来的站点锁定（对齐上游）。
            vm.clearPinnedSite()
            vm.search(q)
        }
    }

    val reset: () -> Unit = {
        vm.searchResults = emptyList()
        vm.searchProgress = null
        vm.filterSourceKey = null
        vm.clearPinnedSite()
        input = ""
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 8.dp, bottom = 10.dp)) {
                // ── 顶部标题行 ──
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (hasResult) {
                        IconButton(onClick = reset) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回搜索首页")
                        }
                        Spacer(Modifier.width(2.dp))
                    }
                    Text("搜索", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                    val siteCount = vm.repo.sites.value.size
                    val hint = if (vm.pinnedSiteKey == null) "同时搜索 $siteCount 个站点" else "仅搜索 ${vm.pinnedSiteName}"
                    Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
                }
                Spacer(Modifier.height(14.dp))

                // ── 搜索框 ──（无独立搜索按钮，回车/键盘搜索键提交，与上游一致）
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    // v87：截图口径 = 宽屏 28dp 左右边距 + 56dp 高白色填充框（无描边）。
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color.White,
                        unfocusedContainerColor = Color.White,
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                    ),
                    placeholder = { Text("搜索电影、剧集、动漫…；@ 指定站点，year:/type:/area: 过滤，-词 排除", fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submit(input) }),
                    trailingIcon = if (input.isEmpty()) null else {
                        { IconButton(onClick = { input = "" }) { Icon(Icons.Default.Close, "清空") } }
                    },
                )

                // ── pinned 图钉行（图一：仅搜索当前站点）──
                if (vm.pinnedSiteKey != null) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.PushPin, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("只搜索", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { vm.clearPinnedSite(); submit(input) }) {
                                Text(vm.pinnedSiteName, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(start = 12.dp, top = 7.dp, bottom = 7.dp))
                                IconButton(onClick = { vm.clearPinnedSite(); submit(input) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Default.Close, "取消锁定", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }

                // ── 最近搜索（无结果时）──
                if (vm.searchHistory.isNotEmpty() && progress == null && !vm.searchLoading) {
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

                // ── 无结果空态 ──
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

        // ── 结果统计卡片 ──
        if (progress != null && progress.total > 0) {
            item {
                ProgressPanel(vm = vm, progress = progress, onSelect = { key ->
                    vm.filterSourceKey = if (vm.filterSourceKey == key) null else key
                })
            }
        }

        // ── 结果：1:1 上游 SliverGridDelegateWithMaxCrossAxisExtent(188, mainAxisExtent 292) ──
        // 竖屏约 2 列（截图口径），宽屏按 188dp 自动增列；整块网格随页面滚动。
        if (vm.searchLoading && vm.searchResults.isEmpty()) {
            item {
                SearchResultGrid(count = 8, skeleton = true) { _, _ -> }
            }
        } else if (vm.visibleSearchResults.isNotEmpty()) {
            item {
                val list = vm.visibleSearchResults
                SearchResultGrid(count = list.size, skeleton = false) { index, _ ->
                    val vod = list[index]
                    SearchPosterCard(
                        vod = vod,
                        onClick = { actions.openDetail(vod) },
                        onShowSources = { showVariants(vod) },
                    )
                }
            }
        } else if (!vm.searchLoading) {
            item {
                Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), Alignment.Center) {
                    Text(
                        if (vm.filterSourceKey != null) "这个源没有返回结果" else "没有找到相关内容",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    )
                }
            }
        }
    }

    // v87 对齐上游 showSourceVariantsSheet：同名跨源候选列表，点击任一源进详情。
    val sheet = variantsSheet
    if (sheet != null) {
        SourceVariantsSheet(
            anchor = sheet.first,
            variants = sheet.second,
            onDismiss = { variantsSheet = null },
            onOpen = { picked -> variantsSheet = null; actions.openDetail(picked) },
        )
    }
}

/**
 * 结果网格：对齐上游 `SliverGridDelegateWithMaxCrossAxisExtent(
 * maxCrossAxisExtent=188, mainAxisExtent=292, crossAxisSpacing=14, mainAxisSpacing=18)`。
 * 手机竖屏可用宽约 324dp → ceil(324/188)=2 列，与截图一致；宽屏按 188dp 自动增列。
 */
@Composable
private fun SearchResultGrid(
    count: Int,
    skeleton: Boolean,
    content: @Composable (index: Int, cols: Int) -> Unit,
) {
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    val narrow = cfg.screenWidthDp < 720
    val gridPadding = if (narrow) 18 else 28
    val availW = cfg.screenWidthDp - gridPadding * 2
    // Flutter: crossAxisCount = ceil(width / maxCrossAxisExtent)
    val cols = maxOf(1, ceil(availW / 188f).toInt())
    val rows = (count + cols - 1) / cols
    val gridH = (rows * 292 + maxOf(0, rows - 1) * 18 + 8).dp
    LazyVerticalGrid(
        columns = GridCells.Fixed(cols),
        modifier = Modifier.fillMaxWidth().height(gridH),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        contentPadding = PaddingValues(horizontal = gridPadding.dp, vertical = 4.dp),
        userScrollEnabled = false,
    ) {
        gridItems((0 until count).toList()) { index ->
            if (skeleton) {
                Column(Modifier.fillMaxWidth().height(292.dp)) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth().height(250.dp),
                    ) {}
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.height(12.dp).width(100.dp),
                    ) {}
                }
            } else {
                Box(Modifier.fillMaxWidth().height(292.dp)) {
                    content(index, cols)
                }
            }
        }
    }
}

/**
 * 同名影片跨源候选底部弹层（对齐上游 source_variants_sheet.dart）。
 * 候选来自各源未去重原始结果，换源进详情必须用候选自身的 siteKey/id。
 */
@Composable
private fun SourceVariantsSheet(
    anchor: Vod,
    variants: List<Vod>,
    onDismiss: () -> Unit,
    onOpen: (Vod) -> Unit,
) {
    // 上游 showModalBottomSheet(showDragHandle=true, isScrollControlled=true,
    //   maxHeight = 屏高 * 0.6)，顶部圆点拖手 + 60% 屏高上限。
    val maxSheetH = (LocalConfiguration.current.screenHeightDp * 0.6f).dp
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // v95：Dialog 内容 fillMaxSize 占满全屏，没有「外部区域」，
        // onDismissRequest 点遮罩收不起；给遮罩套 clickable 主动收起。
        Box(
            Modifier.fillMaxSize().clickable { onDismiss() },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                color = Color.White, // 上游 showModalBottomSheet 浅色主题为纯白底
                // v95：Dialog 独立 window 的 navigationBars inset 常为 0（拿不到系统栏高度），
                // 单靠 navigationBarsPadding() 挡不住三键栏。追加固定 48dp 兜底避让，
                // 让最后一行完整显示在系统栏之上（三键栏标准高度≈48dp）。
                // clickable{} 消费点击，避免点弹层内部穿透到遮罩误收起。
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 48.dp)
                    .clickable { },
            ) {
                Column(Modifier.fillMaxWidth().heightIn(max = maxSheetH)) {
                    // 拖手（Flutter showDragHandle 的灰色圆角小横条）
                    Box(
                        Modifier.padding(top = 10.dp, bottom = 6.dp)
                            .size(width = 48.dp, height = 20.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onDismiss() }
                            .align(Alignment.CenterHorizontally),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.size(width = 32.dp, height = 4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(0xFFB0B0B0))
                        )
                    }
                    // 标题区：variants.first.name + 副标题，fromLTRB(20, 0, 20, 12)
                    Column(
                        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
                        horizontalAlignment = Alignment.Start,
                    ) {
                        Text(
                            variants.firstOrNull()?.name?.takeIf { it.isNotBlank() } ?: anchor.name,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = Color(0xFF1A1A1A)),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "共 ${variants.size} 个来源，点击任一来源进入详情",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF757575),
                        )
                    }
                    // Divider(height: 1)
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFEEEEEE)))
                    // ListView.separated(vertical padding 6, separator Divider(indent:20))
                    Column(
                        Modifier.fillMaxWidth().weight(1f, fill = false)
                            .heightIn(max = maxSheetH - 120.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 6.dp)
                    ) {
                        variants.forEachIndexed { index, picked ->
                            if (index > 0) {
                                Box(
                                    Modifier.fillMaxWidth().padding(start = 20.dp).height(1.dp)
                                        .background(Color(0xFFEEEEEE))
                                )
                            }
                            ListVariantRow(
                                item = picked,
                                current = picked.siteKey == anchor.siteKey,
                                onClick = { onOpen(picked) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 上游 ListTile：CircleAvatar(18) + title(sourceName +「当前」) + subtitle(year·remarks·type) + chevron。 */
@Composable
private fun ListVariantRow(item: Vod, current: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        // leading: CircleAvatar(radius 18) = 36dp；上游当前项浅绿底+深绿勾，非当前浅灰底+灰电视图标
        Surface(
            shape = RoundedCornerShape(50),
            color = if (current) Color(0xFFC8E6C9) else Color(0xFFECEFF1),
            modifier = Modifier.size(40.dp),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    if (current) Icons.Default.Check else Icons.Default.LiveTv,
                    null,
                    tint = if (current) Color(0xFF2E7D32) else Color(0xFF78909C),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            // title: sourceName + 当前标签
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.sourceName.ifBlank { item.siteKey },
                    fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    color = Color(0xFF1A1A1A),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (current) {
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Color(0xFFE8F5E9),
                    ) {
                        Text(
                            "当前", fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            color = Color(0xFF2E7D32),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            // subtitle: [year, remarks, type].join(' · ')
            val sub = listOf(item.year, item.remarks, item.type).filter { it.isNotBlank() }.joinToString(" · ")
            if (sub.isNotBlank()) {
                Text(sub, fontSize = 13.sp,
                    color = Color(0xFF757575), maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(8.dp))
        Icon(Icons.Default.KeyboardArrowRight, null,
            tint = Color(0xFF757575), modifier = Modifier.size(24.dp))
    }
}

/**
 * 结果统计卡片（对齐上游 _ProgressPanel）：✓ + 找到 N 条结果 + M 个源命中
 * + 源标签横向筛选 + 提示语。
 */
@Composable
private fun ProgressPanel(
    vm: AppViewModel,
    progress: com.misatv.compose.data.SearchProgress,
    onSelect: (String?) -> Unit,
) {
    val searching = !progress.finished
    val accent = MaterialTheme.colorScheme.primary
    // 只展示真正有结果的源（对齐上游：空源/失败源不占标签位）。
    val hitSources = progress.perSource.filter { (it.status == "ok" && it.count > 0) }
    val selectedKey = vm.filterSourceKey
    val selectedName = hitSources.firstOrNull { it.key == selectedKey }?.name
    val visibleCount = if (selectedKey == null) {
        vm.searchResults.size
    } else {
        progress.sourceItems[selectedKey]?.size ?: 0
    }
    val filterLabel = if (selectedKey == null) "" else "（只看 ${selectedName ?: selectedKey}）"

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (searching) {
                    CircularProgressIndicator(strokeWidth = 2.dp, color = accent, modifier = Modifier.size(14.dp))
                } else {
                    Icon(Icons.Default.CheckCircle, null, tint = accent, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    if (searching) {
                        "正在搜索「${progress.keyword}」 · ${progress.done}/${progress.total}$filterLabel"
                    } else {
                        buildString {
                            append("「${progress.keyword}」找到 $visibleCount 条结果$filterLabel")
                            if (progress.timedOut) append(" · 部分源未返回")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (progress.hits > 0) {
                    Text("${progress.hits} 个源命中", style = MaterialTheme.typography.labelSmall, color = accent)
                }
            }
            // v132：结构化搜索条件摘要（year:/type:/area:/-词），让玩家确认过滤已生效。
            if (progress.filterSummary.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "筛选：${progress.filterSummary}",
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                )
            }
            if (hitSources.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    var first = true
                    if (hitSources.size > 1) {
                        SourceChip(label = "全部 ${vm.searchResults.size}", selected = selectedKey == null, onTap = { onSelect(null) })
                        first = false
                    }
                    hitSources.forEach { src ->
                        if (!first) Spacer(Modifier.width(8.dp))
                        first = false
                        SourceChip(label = "${src.name} ${src.count}", selected = selectedKey == src.key, onTap = { onSelect(src.key) })
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "只显示有结果的源；点标签只看该源，再点一次回到全部",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.60f),
                )
            }
        }
    }
}

@Composable
private fun SourceChip(label: String, selected: Boolean, onTap: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier.clickable { onTap() }
            .border(1.dp, if (selected) accent.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), RoundedCornerShape(14.dp)),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp)) {
            if (selected) {
                Icon(Icons.Default.Check, null, tint = accent, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(
                label, fontSize = 12.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) accent else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
            )
        }
    }
}

/**
 * 搜索结果海报卡：封面 + 顶部站点角标 + 右上「另有 N 个源」+ 底部渐变 + 标题。
 */
@Composable
private fun SearchPosterCard(vod: Vod, onClick: () -> Unit, onShowSources: () -> Unit) {
    val ctx = LocalContext.current
    var failed by remember(vod.pic) { mutableStateOf(false) }
    val model = remember(vod.pic) {
        val url = com.misatv.compose.spider.ImageRelay.wrap(vod.pic)
        if (url != vod.pic) {
            coil.request.ImageRequest.Builder(ctx).data(url)
                .addHeader("Referer", "https://www.douban.com/").build()
        } else vod.pic
    }
    Column(Modifier.fillMaxWidth().fillMaxHeight().clickable { onClick() }) {
        Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(16.dp))) {
            if (vod.pic.isNotBlank() && !failed) {
                AsyncImage(model = model, contentDescription = vod.name, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(), onError = { failed = true })
            } else {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)), Alignment.Center) {
                    Text(vod.name.take(6), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                }
            }
            // 顶部渐变 + 站点角标
            Box(Modifier.fillMaxWidth().height(60.dp).align(Alignment.TopCenter).background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent)
                )
            ))
            // 上游 PosterCard(showSource=true)：站点名白色胶囊在右上；site displayName 自带 💕。
            val sourceLabel = vod.sourceName.ifBlank { vod.siteKey }
            if (sourceLabel.isNotBlank()) {
                Surface(shape = RoundedCornerShape(8.dp), color = Color.White.copy(alpha = 0.86f),
                    modifier = Modifier.padding(8.dp).align(Alignment.TopEnd)) {
                    Text(sourceLabel, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF222222),
                        maxLines = 1, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
                }
            }
            if (vod.remarks.isNotBlank()) {
                Text(vod.remarks, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1,
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = 9.dp, end = 9.dp, bottom = 9.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(vod.name, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface, maxLines = 2)
        // 上游 _SourceCountLabel：Icons.layers_rounded(12dp) + 4dp + 「另有 N 个源」。
        // 点这行展开同名跨源候选（有候选才响应，避免吞掉整张卡的点击）。
        if (vod.sameFromOther > 0) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { onShowSources() },
            ) {
                Icon(Icons.Default.Layers, null, tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(12.dp))
                Spacer(Modifier.width(4.dp))
                Text("另有 ${vod.sameFromOther} 个源", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
