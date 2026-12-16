package com.misatv.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.rememberDialogState

/**
 * 按上游 Flutter 常规首页逐项复刻的共享组件：
 * 台词头 / 站点条 / 分类条 / 海报卡 / 分页条 / 骨架 / 空状态 / 筛选与站点选择。
 */

private val UpstreamQuotes = listOf(
    "生活就像一盒巧克力，你永远不知道下一颗是什么味道——《阿甘正传》" to "阿甘正传",
    "希望是美好的，也许是人间至善，而美好的事物永不消逝——《肖申克的救赎》" to "肖申克的救赎",
    "我命由我不由天——《哪吒之魔童降世》" to "哪吒之魔童降世",
    "做人如果没有梦想，跟咸鱼有什么分别——《少林足球》" to "少林足球",
    "不要让别人告诉你，你不能做什么——《当幸福来敲门》" to "当幸福来敲门",
)

@Composable
fun UpstreamHomeHeader(
    quoteIndex: Int,
    onQuoteClick: (String) -> Unit,
    onImport: () -> Unit,
    profileName: String = "本地优先 · 无账号 · 无遥测",
) {
    val quote = UpstreamQuotes[quoteIndex % UpstreamQuotes.size]
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(14.dp))
                .background(AppColors.Primary),
            contentAlignment = Alignment.Center,
        ) {
            Text("M", color = AppColors.OnPrimary, fontWeight = FontWeight.Bold, fontSize = 22.sp)
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                quote.first,
                color = AppColors.Text,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable { onQuoteClick(quote.second) },
            )
            Text(profileName, color = AppColors.TextMuted.copy(alpha = 0.7f), fontSize = 12.sp)
        }
        IconButton(onClick = onImport) {
            Text("＋", color = AppColors.Primary, fontSize = 26.sp)
        }
    }
}

@Composable
fun UpstreamSiteBar(
    siteName: String,
    siteCount: Int,
    status: String,
    keyword: String,
    onKeywordChange: (String) -> Unit,
    onPickSource: () -> Unit,
    onImport: () -> Unit,
    onSearch: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.clip(RoundedCornerShape(999.dp))
                    .background(AppColors.Primary.copy(alpha = 0.14f))
                    .clickable(onClick = onPickSource)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Dns, null, tint = AppColors.Primary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    siteName.ifBlank { "未选择站点" },
                    color = AppColors.Primary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 240.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text("⌄", color = AppColors.Primary, fontSize = 14.sp)
            }
            Spacer(Modifier.width(10.dp))
            if (status.contains("失败") || status.contains("不可用")) {
                Text(status.take(24), color = AppColors.Live, fontSize = 11.sp, maxLines = 1)
                Spacer(Modifier.width(8.dp))
            }
            Text("$siteCount 个可用站点", color = AppColors.TextMuted.copy(alpha = 0.65f), fontSize = 11.sp)
        }
        Spacer(Modifier.width(12.dp))
        OutlinedTextField(
            value = keyword,
            onValueChange = onKeywordChange,
            placeholder = { Text("搜索当前站点", color = AppColors.TextMuted) },
            singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, null, tint = AppColors.TextMuted, modifier = Modifier.size(16.dp)) },
            modifier = Modifier.width(220.dp).height(46.dp),
        )
        Spacer(Modifier.width(6.dp))
        Button(onClick = onSearch, enabled = keyword.isNotBlank()) { Text("搜索") }
        Spacer(Modifier.width(6.dp))
        OutlinedButton(onClick = onImport) { Text("导入") }
    }
}

@Composable
fun UpstreamCategoryBar(
    items: List<CategoryItem>,
    selectedId: String?,
    onSelect: (CategoryItem?) -> Unit,
    onFilter: () -> Unit,
    hasFilters: Boolean,
) {
    if (items.isEmpty()) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        LazyRow(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                CategoryChip("推荐", selectedId == null) { onSelect(null) }
            }
            items(items) { cat ->
                CategoryChip(cat.name, selectedId == cat.id) { onSelect(cat) }
            }
        }
        Spacer(Modifier.width(10.dp))
        OutlinedButton(onClick = onFilter, enabled = hasFilters) {
            Icon(Icons.Filled.Tune, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("筛选", fontSize = 12.sp)
        }
    }
}

@Composable
private fun CategoryChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier.clip(RoundedCornerShape(999.dp))
            .background(if (selected) AppColors.Primary.copy(alpha = 0.22f) else AppColors.Glass)
            .border(1.dp, if (selected) AppColors.Primary else AppColors.GlassBorder, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(label, color = if (selected) AppColors.Primary else AppColors.Text, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
fun UpstreamPosterCard(
    vod: VodBrief,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sourceName: String = "",
    badge: String = "",
    onSecondaryLongPress: () -> Unit = {},
) {
    var hover by remember(vod.id) { mutableStateOf(false) }
    Column(
        modifier = modifier.clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(bottom = 4.dp),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().aspectRatio(188f / 292f)
                .clip(RoundedCornerShape(16.dp))
                .background(AppColors.Card),
        ) {
            NetImage(
                url = vod.pic,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                placeholder = vod.name,
            )
            Box(
                modifier = Modifier.fillMaxSize().background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(Color.Transparent, Color(0x99000000)),
                    ),
                ),
            )
            if (vod.year.isNotBlank()) {
                Box(
                    modifier = Modifier.padding(8.dp).align(Alignment.TopStart)
                        .clip(RoundedCornerShape(8.dp)).background(Color(0x99000000)).padding(horizontal = 7.dp, vertical = 3.dp),
            ) {
                Text(vod.year, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            }
            if (badge.isNotBlank()) {
                Box(
                    modifier = Modifier.padding(8.dp).align(Alignment.TopEnd)
                        .clip(RoundedCornerShape(8.dp)).background(AppColors.Primary).padding(horizontal = 7.dp, vertical = 3.dp),
                ) {
                    Text(badge, color = AppColors.OnPrimary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            } else if (sourceName.isNotBlank()) {
                Box(
                    modifier = Modifier.padding(8.dp).align(Alignment.TopEnd)
                        .clip(RoundedCornerShape(8.dp)).background(Color(0x99000000)).padding(horizontal = 7.dp, vertical = 3.dp),
                ) {
                    Text(sourceName, color = Color.White, fontSize = 10.sp, maxLines = 1)
                }
            }
            if (vod.remarks.isNotBlank()) {
                Text(
                    vod.remarks,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 9.dp, vertical = 9.dp),
                )
            }
            if (hover) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.24f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            vod.name.ifBlank { "未命名" },
            color = AppColors.Text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun UpstreamPosterGrid(
    vods: List<VodBrief>,
    onOpen: (VodBrief) -> Unit,
    sourceNameOf: (VodBrief) -> String = { "" },
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 188.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        items(vods, key = { it.id + it.name + it.pic }) { vod ->
            UpstreamPosterCard(
                vod = vod,
                sourceName = sourceNameOf(vod),
                badge = if (vod.isFolder) "分类" else "",
                onClick = { onOpen(vod) },
            )
        }
    }
}

@Composable
fun UpstreamPageBar(
    page: Int,
    pageCount: Int,
    loading: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onJump: (String) -> Unit,
) {
    var input by remember(page) { mutableStateOf(page.toString()) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(onClick = onPrev, enabled = !loading && page > 1) {
            Icon(Icons.Filled.KeyboardArrowLeft, null, modifier = Modifier.size(18.dp))
            Text("上一页", fontSize = 12.sp)
        }
        Spacer(Modifier.width(10.dp))
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            singleLine = true,
            modifier = Modifier.width(56.dp).height(38.dp),
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp, textAlign = TextAlign.Center),
        )
        Spacer(Modifier.width(6.dp))
        Text("/ ${if (pageCount > 0) pageCount else "?"}", color = AppColors.TextMuted, fontSize = 12.sp)
        Spacer(Modifier.width(10.dp))
        OutlinedButton(onClick = { onJump(input) }, enabled = !loading) { Text("跳转", fontSize = 12.sp) }
        Spacer(Modifier.width(10.dp))
        OutlinedButton(onClick = onNext, enabled = !loading) {
            Text("下一页", fontSize = 12.sp)
            Icon(Icons.Filled.KeyboardArrowRight, null, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
fun UpstreamLoadingBanner(siteName: String, slow: Boolean, jarSource: Boolean, onPickSource: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(AppColors.Glass).border(1.dp, AppColors.GlassBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = AppColors.Primary, strokeWidth = 2.dp)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                if (slow && jarSource) "「$siteName」首次加载较慢，正在后台转换 / 解包 JAR 蜘蛛…" else "正在加载「$siteName」的最新内容…",
                color = AppColors.Text,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TextButtonMini("切换站点", onPickSource)
    }
}

@Composable
fun UpstreamSkeletonGrid() {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 188.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        items(12) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(188f / 292f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(AppColors.Card.copy(alpha = 0.6f)),
            )
        }
    }
}

@Composable
fun UpstreamEmptyState(title: String, message: String, action: @Composable () -> Unit = {}) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("◌", color = AppColors.Primary.copy(alpha = 0.6f), fontSize = 46.sp)
        Spacer(Modifier.height(10.dp))
        Text(title, color = AppColors.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(message, color = AppColors.TextMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        action()
    }
}

@Composable
fun UpstreamFilterDialog(
    selected: CategoryItem?,
    initial: Map<String, String>,
    onDismiss: () -> Unit,
    onApply: (Map<String, String>) -> Unit,
) {
    if (selected == null || selected.filters.isEmpty()) return
    var current by remember { mutableStateOf(initial) }
    Dialog(
        onCloseRequest = onDismiss,
        title = "筛选 · ${selected.name}",
        state = rememberDialogState(width = 520.dp, height = 560.dp),
    ) {
        Column(modifier = Modifier.fillMaxSize().background(AppColors.appBackground).padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("筛选「${selected.name}」", color = AppColors.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "关闭", tint = AppColors.Text) }
            }
            Spacer(Modifier.height(10.dp))
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            ) {
                selected.filters.forEach { group ->
                    Text(group.name, color = AppColors.Primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    val values = listOf("") + group.values.map { it }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(values) { value ->
                            val label = value.ifBlank { "全部" }
                            val chosen = value.isBlank() && !current.containsKey(group.name) || current[group.name] == value
                            Box(
                                modifier = Modifier.clip(RoundedCornerShape(999.dp))
                                    .background(if (chosen) AppColors.Primary else AppColors.Glass)
                                    .border(1.dp, if (chosen) AppColors.Primary else AppColors.GlassBorder, RoundedCornerShape(999.dp))
                                    .clickable {
                                        current = current.toMutableMap().apply {
                                            if (value.isBlank()) remove(group.name) else put(group.name, value)
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(label, color = if (chosen) AppColors.OnPrimary else AppColors.Text, fontSize = 12.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { current = emptyMap() }) { Text("重置") }
                Button(onClick = { onFilter(current); }) { Text("应用") }
            }
        }
    }
}

@Composable
fun UpstreamSourcePickerDialog(
    sites: List<Site>,
    activeKey: String?,
    onSelect: (Site) -> Unit,
    onDismiss: () -> Unit,
    onImport: () -> Unit,
) {
    Dialog(
        onCloseRequest = onDismiss,
        title = "切换站点",
        state = rememberDialogState(width = 520.dp, height = 620.dp),
    ) {
        Column(modifier = Modifier.fillMaxSize().background(AppColors.appBackground).padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("可用站点 · ${sites.size}", color = AppColors.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Button(onClick = onImport) { Text("导入") }
            }
            Spacer(Modifier.height(12.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(sites, key = { it.key }) { site ->
                    val active = site.key == activeKey
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) AppColors.Primary.copy(alpha = 0.16f) else AppColors.Glass)
                            .border(1.dp, if (active) AppColors.Primary else AppColors.GlassBorder, RoundedCornerShape(12.dp))
                            .clickable { onSelect(site) }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(site.displayName, color = AppColors.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Spacer(Modifier.height(3.dp))
                            Text(if (site.isJarSpider) "JAR 蜘蛛" else "在线源", color = AppColors.TextMuted, fontSize = 11.sp)
                        }
                        if (active) Text("✓", color = AppColors.Primary, fontSize = 16.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun UpstreamLoadingBanner(siteName: String, status: String, onPickSource: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(AppColors.Glass).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = AppColors.Primary, strokeWidth = 2.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            if (status.isNotBlank()) status else "正在加载「${siteName}」的最新内容…",
            color = AppColors.TextMuted,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TextButtonMini("切换站点", onPickSource)
    }
}

@Composable
fun TextButtonMini(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier.clip(RoundedCornerShape(999.dp))
            .background(AppColors.Primary.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(label, color = AppColors.Primary, fontSize = 11.sp)
    }
}
