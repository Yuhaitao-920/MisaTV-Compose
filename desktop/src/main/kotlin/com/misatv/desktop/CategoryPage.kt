package com.misatv.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 二级分类浏览页：与常规首页同一套海报网格 + 分页条（对齐 home_page 的分类内容区）。 */
@Composable
fun CategoryPage(appState: AppState, route: NavRoute.Category) {
    var vods by remember { mutableStateOf<List<VodBrief>>(emptyList()) }
    var page by remember { mutableIntStateOf(1) }
    var pageCount by remember { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }

    fun load(p: Int) {
        loading = true; error = ""
        appState.loadCategory(route.site, route.categoryId, p.toString(), onResult = { res ->
            loading = false
            res.onSuccess { r ->
                vods = r.vods; pageCount = r.pageCount; page = p
            }.onFailure { error = it.message?.take(160) ?: "加载失败" }
        })
    }
    LaunchedEffect(route.categoryId) { load(1) }

    SubPageScaffold(title = "${route.site.displayName} · ${route.categoryName}", onBack = { appState.popRoute() }) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 10.dp)) {
            if (loading && vods.isEmpty()) {
                UpstreamSkeletonGrid()
            } else if (error.isNotBlank()) {
                UpstreamEmptyState(title = "加载失败", message = error)
            } else if (vods.isEmpty()) {
                UpstreamEmptyState(title = "暂无内容", message = "换一个分类或站点看看")
            } else {
                if (loading) {
                    Text("正在更新…", color = AppColors.Primary, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                }
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    UpstreamPosterGrid(
                        vods = vods,
                        onOpen = { vod ->
                            appState.pushRoute(NavRoute.Detail(route.site, vod, route.categoryId))
                        },
                    )
                }
                UpstreamPageBar(
                    page = page,
                    pageCount = pageCount,
                    loading = loading,
                    onPrev = { if (page > 1) load(page - 1) },
                    onNext = { if (page < pageCount || pageCount <= 1) load(page + 1) },
                    onJump = { input -> load(input.toIntOrNull()?.coerceAtLeast(1) ?: 1) },
                )
            }
        }
    }
}
