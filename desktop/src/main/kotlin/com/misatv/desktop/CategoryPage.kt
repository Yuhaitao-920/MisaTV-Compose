package com.misatv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 二级分类浏览页：分类内容网格 + 分页 + 筛选入口（对齐 home_page 的分类内容区）。 */
@Composable
fun CategoryPage(appState: AppState, route: NavRoute.Category) {
    var vods by remember { mutableStateOf<List<VodBrief>>(emptyList()) }
    var page by remember { mutableIntStateOf(1) }
    var pageCount by remember { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("加载中…") }

    fun load(p: Int) {
        loading = true; status = "加载第 $p 页…"
        appState.loadCategory(route.site, route.categoryId, p.toString()) { res ->
            loading = false
            res.onSuccess { r ->
                vods = r.vods; pageCount = r.pageCount; page = p
                status = if (r.vods.isEmpty()) "无内容" else "${r.vods.size} 个视频 · 第 $p/$pageCount 页"
            }.onFailure { status = "加载失败: ${it.message?.take(30)}" }
        }
    }
    LaunchedEffect(route.categoryId) { load(1) }

    SubPageScaffold(title = "${route.site.displayName} · ${route.categoryName}", onBack = { appState.popRoute() }) {
        Column(modifier = Modifier.fillMaxSize()) {
            Text(status, color = AppColors.TextMuted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (vods.isEmpty() && !loading) {
                    EmptyHint(if (status.contains("失败")) status else "暂无内容")
                } else {
                    LazyVerticalGrid(columns = GridCells.Adaptive(120.dp), modifier = Modifier.fillMaxSize()) {
                        items(vods, key = { it.id + it.name }) { vod ->
                            CategoryCard(vod, onClick = {
                                appState.pushRoute(NavRoute.Detail(route.site, vod, route.categoryId))
                            })
                        }
                    }
                }
                if (loading) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("加载中…", color = AppColors.Primary, fontSize = 14.sp)
                    }
                }
            }
            // 分页栏
            Row(
                modifier = Modifier.fillMaxWidth().background(AppColors.Glass).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            ) {
                Button(onClick = { if (page > 1) load(page - 1) }, enabled = page > 1 && !loading) { Text("上一页") }
                Spacer(Modifier.width(16.dp))
                Text("$page / $pageCount", color = AppColors.Text, fontSize = 13.sp)
                Spacer(Modifier.width(16.dp))
                Button(onClick = { if (page < pageCount) load(page + 1) }, enabled = page < pageCount && !loading) { Text("下一页") }
            }
        }
    }
}

@Composable
private fun CategoryCard(vod: VodBrief, onClick: () -> Unit) {
    Column(
        modifier = Modifier.padding(6.dp).clip(RoundedCornerShape(10.dp))
            .background(AppColors.Card).border(0.5.dp, AppColors.GlassBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
    ) {
        NetImage(vod.pic, modifier = Modifier.fillMaxWidth().height(150.dp), contentScale = ContentScale.Crop, placeholder = vod.name)
        Column(modifier = Modifier.padding(8.dp)) {
            Text(vod.name, color = AppColors.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(vod.remarks.ifBlank { vod.year }, color = AppColors.TextMuted, fontSize = 11.sp, maxLines = 1)
        }
    }
}
