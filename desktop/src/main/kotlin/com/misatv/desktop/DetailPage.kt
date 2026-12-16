package com.misatv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 影片详情页：对齐上游 detail_page.dart 常规模式。
 * 背景大图 + 详情头（海报/标题/元信息/简介/按钮）+ 线路切换 + 选集网格 + 相关推荐。
 */
@Composable
fun DetailPage(appState: AppState, route: NavRoute.Detail) {
    var vod by remember(route.vod.id) { mutableStateOf(route.vod) }
    val flags = remember(vod) { vod.flags().ifEmpty { listOf("默认") } }
    var selectedFlag by remember(vod.id) { mutableStateOf(flags.firstOrNull() ?: "默认") }
    var descExpanded by remember(vod.id) { mutableStateOf(false) }
    var fav by remember(vod.id) { mutableStateOf(appState.isFavorite(route.site.key, route.vod)) }

    LaunchedEffect(route.vod.id) {
        appState.loadDetail(route.site, route.vod) { res ->
            res.onSuccess { vod = it }.onFailure {
                DesktopLog.warn("Detail", "详情加载失败: ${it.message}")
            }
        }
    }

    // 线路切换后选集列表联动
    val effectiveFlag = if (selectedFlag in flags) selectedFlag else (flags.firstOrNull() ?: selectedFlag)
    val episodes = remember(vod, effectiveFlag) {
        val list = vod.episodes.filter { it.flag.ifBlank { "默认" } == effectiveFlag }
        if (list.isNotEmpty()) list else vod.episodes
    }

    SubPageScaffold(
        title = "详情",
        onBack = { appState.popRoute() },
        actions = {
            IconButton(onClick = {
                fav = appState.toggleFavorite(route.site, vod)
            }) {
                Icon(
                    if (fav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    "收藏", tint = if (fav) AppColors.Primary else AppColors.TextMuted,
                )
            }
        },
    ) {
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            item {
                // 背景大图 + 详情头
                Box(modifier = Modifier.fillMaxWidth().height(260.dp)) {
                    NetImage(vod.pic, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(
                        modifier = Modifier.fillMaxSize().background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                listOf(AppColors.BgStart.copy(alpha = 0.15f), AppColors.BgStart.copy(alpha = 0.95f)),
                                startY = 80f,
                            ),
                        ),
                    )
                }
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        NetImage(
                            vod.pic,
                            modifier = Modifier.size(120.dp, 168.dp).clip(RoundedCornerShape(10.dp))
                                .border(1.dp, AppColors.GlassBorder, RoundedCornerShape(10.dp)),
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(vod.name, color = AppColors.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(6.dp))
                            Text("${vod.score} · ${vod.year.ifBlank { "年份未知" }} · ${vod.type.ifBlank { "类型未知" }}",
                                color = AppColors.Primary, fontSize = 13.sp)
                            Spacer(Modifier.height(4.dp))
                            Text(vod.area, color = AppColors.TextMuted, fontSize = 12.sp)
                            Text(vod.remarks, color = AppColors.TextMuted, fontSize = 12.sp)
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    // 播放按钮 + 收藏
                    Row {
                        Button(
                            onClick = {
                                val (flag, id) = if (episodes.isNotEmpty()) {
                                    val ep = episodes.first()
                                    effectiveFlag to ep.url
                                } else vod.firstPlay()
                                if (flag.isNotBlank() && id.isNotBlank()) {
                                    appState.pushRoute(NavRoute.Player(route.site, vod, flag, id, 0))
                                }
                            },
                            modifier = Modifier.height(40.dp),
                        ) {
                            Icon(Icons.Filled.PlayArrow, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("播放")
                        }
                        Spacer(Modifier.width(10.dp))
                        Button(
                            onClick = { fav = appState.toggleFavorite(route.site, vod) },
                            modifier = Modifier.height(40.dp),
                        ) {
                            Text(if (fav) "已收藏" else "收藏")
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    InfoRow("导演", vod.director)
                    InfoRow("主演", vod.actor)
                    // 简介（展开/收起）
                    if (vod.description.isNotBlank()) {
                        val clean = androidText(vod.description)
                        Text(
                            text = if (descExpanded || clean.length <= 90) clean else clean.take(90) + "…",
                            color = AppColors.TextMuted, fontSize = 13.sp, lineHeight = 20.sp,
                            modifier = Modifier.clickable { descExpanded = !descExpanded },
                        )
                        Text(if (descExpanded) "收起" else "展开", color = AppColors.Primary, fontSize = 12.sp,
                            modifier = Modifier.clickable { descExpanded = !descExpanded }.padding(vertical = 4.dp))
                    }
                }
            }

            // 线路选择
            item {
                SectionTitle("播放线路")
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                    flags.forEach { f ->
                        val active = f == effectiveFlag
                        Box(
                            modifier = Modifier.clip(RoundedCornerShape(16.dp))
                                .background(if (active) AppColors.Primary else AppColors.Card)
                                .border(0.5.dp, AppColors.GlassBorder, RoundedCornerShape(16.dp))
                                .clickable { selectedFlag = f }.padding(horizontal = 14.dp, vertical = 7.dp),
                        ) {
                            Text(f, color = if (active) AppColors.OnPrimary else AppColors.Text, fontSize = 12.sp)
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                }
            }

            // 选集网格
            item {
                SectionTitle("选集（${episodes.size}）")
                if (episodes.isEmpty()) {
                    Text("暂无选集，点播放直接取链", color = AppColors.TextMuted, fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 20.dp))
                } else {
                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                        episodes.chunked(5).forEach { row ->
                            Row(modifier = Modifier.fillMaxWidth()) {
                                row.forEach { ep ->
                                    val idx = episodes.indexOf(ep)
                                    Box(
                                        modifier = Modifier.weight(1f).height(40.dp).padding(2.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(AppColors.Card)
                                            .border(0.5.dp, AppColors.GlassBorder, RoundedCornerShape(8.dp))
                                            .clickable {
                                                appState.pushRoute(
                                                    NavRoute.Player(route.site, vod, effectiveFlag, ep.url, idx)
                                                )
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(ep.name, color = AppColors.Text, fontSize = 12.sp,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                                    }
                                }
                                repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

/** 清理简介里的 HTML 标签与空白（对齐上游 description 展示）。 */
private fun androidText(raw: String): String = raw
    .replace(Regex("<[^>]+>"), "")
    .replace("&nbsp;", " ").replace("\r", "")
    .trim()
