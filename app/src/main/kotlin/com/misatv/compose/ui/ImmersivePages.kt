package com.misatv.compose.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp

private data class ImmersiveTab(val label: String, val icon: ImageVector)

private val immersiveTabs = listOf(
    ImmersiveTab("首页", Icons.Outlined.Home),
    ImmersiveTab("搜索", Icons.Outlined.Search),
    ImmersiveTab("直播", Icons.Outlined.VideoLibrary),
    ImmersiveTab("追片", Icons.Outlined.VideoLibrary),
    ImmersiveTab("功能", Icons.Outlined.Widgets),
    ImmersiveTab("设置", Icons.Outlined.Settings),
)

@Composable
fun ImmersiveShell(vm: AppViewModel) {
    var tab by remember { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Row(
        Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .focusRequester(focus)
            .focusable()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionLeft -> { tab = (tab - 1).coerceAtLeast(0); true }
                    Key.DirectionRight -> { tab = (tab + 1).coerceAtMost(immersiveTabs.lastIndex); true }
                    else -> false
                }
            },
    ) {
        Column(
            Modifier.fillMaxHeight().width(132.dp).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("MisaTV", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(12.dp))
            immersiveTabs.forEachIndexed { index, item ->
                val selected = tab == index
                Surface(
                    color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else Color.Transparent,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth().clickable { tab = index },
                ) {
                    Column(Modifier.padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(item.icon, item.label, tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f), modifier = Modifier.size(26.dp))
                        Spacer(Modifier.height(6.dp))
                        Text(item.label, style = MaterialTheme.typography.labelMedium, color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                    }
                }
            }
        }
        Box(Modifier.fillMaxSize().weight(1f)) {
            when (tab) {
                0 -> ImmersiveHomePage(vm)
                1 -> ImmersiveSearchPage(vm)
                2 -> ImmersiveLivePage(vm)
                3 -> ImmersiveLibraryPage(vm)
                4 -> ImmersiveFeaturesPage()
                else -> ImmersiveSettingsPage(vm)
            }
        }
    }
}

@Composable
fun ImmersiveHomePage(vm: AppViewModel) {
    val actions = LocalAppActions.current
    val sites by vm.repo.sites.collectAsState()
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Box(Modifier.fillMaxWidth().height(300.dp).padding(20.dp)) {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), MaterialTheme.colorScheme.surface)),
                        shape = RoundedCornerShape(28.dp),
                    ),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Column(Modifier.padding(32.dp)) {
                        Text("发现", style = MaterialTheme.typography.displaySmall, color = Color.White)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (sites.isEmpty()) "导入订阅后开始浏览" else "${sites.size} 个可用站点",
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White.copy(alpha = 0.8f),
                        )
                    }
                }
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp)) {
                items(vm.home.items) { vod ->
                    Box(Modifier.width(180.dp)) { PosterCard(vod, { actions.openDetail(vod) }) }
                }
            }
        }
        item { SectionHeader("全部分类") }
        items(vm.home.items.chunked(6)) { row ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                row.forEach { vod -> Box(Modifier.weight(1f)) { PosterCard(vod, { actions.openDetail(vod) }) } }
            }
        }
    }
}

@Composable
fun ImmersiveSearchPage(vm: AppViewModel) = SearchPage(vm)

@Composable
fun ImmersiveLivePage(vm: AppViewModel) = LivePage(vm)

@Composable
fun ImmersiveLibraryPage(vm: AppViewModel) = LibraryPage(vm)

@Composable
fun ImmersiveFeaturesPage() = FeaturesPage()

@Composable
fun ImmersiveSettingsPage(vm: AppViewModel) = SettingsPage(vm)

@Composable
fun ImmersiveCategoryPage(vm: AppViewModel) = HomePage(vm)

@Composable
fun ImmersiveFavoritesPage(vm: AppViewModel) = LibraryPage(vm)

@Composable
fun ImmersiveHistoryPage(vm: AppViewModel) = LibraryPage(vm)
