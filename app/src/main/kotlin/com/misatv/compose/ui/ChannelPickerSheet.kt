package com.misatv.compose.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.misatv.compose.data.ChannelGrid
import com.misatv.compose.data.LiveChannel

/**
 * v135：直播播放器换台面板，对齐上游 `ui/pages/live_player_page.dart` 的
 * `_ChannelPickerSheet`：左侧分组、右侧频道网格；打开时默认停在「当前频道真正
 * 所在的那一组」，并把当前频道滚到可视区中间，不再从头开始。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelPickerSheet(
    channels: List<LiveChannel>,
    current: LiveChannel?,
    onPick: (LiveChannel) -> Unit,
    onDismiss: () -> Unit,
) {
    // 按订阅里的 group 字段分组，保留原始顺序；空组名落到「默认」。
    val groups = remember(channels) {
        val linked = LinkedHashMap<String, MutableList<LiveChannel>>()
        channels.forEach { ch ->
            val name = ch.group.ifBlank { "默认" }
            linked.getOrPut(name) { mutableListOf() }.add(ch)
        }
        linked.map { it.key to it.value.toList() }
    }
    if (groups.isEmpty()) {
        ModalBottomSheet(onDismissRequest = onDismiss, modifier = Modifier.fillMaxWidth()) {
            Text("当前订阅没有可换台的频道", modifier = Modifier.padding(24.dp))
        }
        return
    }
    val initialGroup = remember(groups, current) {
        val idx = groups.indexOfFirst { (_, list) ->
            list.any { it.name == current?.name && it.url == current.url }
        }
        if (idx >= 0) idx else 0
    }
    var groupIndex by remember(groups, initialGroup) { mutableIntStateOf(initialGroup) }

    ModalBottomSheet(onDismissRequest = onDismiss, modifier = Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(
                "换台 · ${groups.getOrNull(groupIndex)?.first.orEmpty()}",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            )
            Row(Modifier.fillMaxWidth().weight(1f)) {
                LazyColumn(Modifier.width(96.dp).fillMaxHeight()) {
                    listItems(groups.indices.toList()) { idx ->
                        val selected = idx == groupIndex
                        Surface(
                            color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                            else Color.Transparent,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { groupIndex = idx },
                        ) {
                            Text(
                                groups[idx].first,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                val list = groups.getOrNull(groupIndex)?.second.orEmpty()
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                    val density = LocalDensity.current
                    val gridState = rememberLazyGridState()
                    val columns = remember(constraints.maxWidth) {
                        ChannelGrid.columns(
                            gridWidthPx = constraints.maxWidth.toFloat(),
                            maxCrossAxisExtentPx = with(density) { 170.dp.toPx() },
                            crossAxisSpacingPx = with(density) { 8.dp.toPx() },
                        ).coerceAtLeast(1)
                    }
                    val targetIndex = remember(list, current) {
                        list.indexOfFirst { it.name == current?.name && it.url == current.url }
                    }
                    LaunchedEffect(groupIndex, targetIndex, columns) {
                        if (targetIndex >= 0) {
                            // Compose 的懒网格按目标项精确滚动；列数换算沿用上游 channelGridColumns，
                            // 保证打开面板时当前频道所在行与上游一致。
                            gridState.animateScrollToItem(targetIndex)
                        }
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        gridItems(
                            list,
                            key = { it.name + "\u0000" + it.url },
                        ) { ch ->
                            val isCurrent = ch.name == current?.name && ch.url == current.url
                            Surface(
                                color = if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onPick(ch) },
                            ) {
                                Column(
                                    Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        ch.name,
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                    )
                                    Text(
                                        ch.url.substringBefore("?").takeLast(28),
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
