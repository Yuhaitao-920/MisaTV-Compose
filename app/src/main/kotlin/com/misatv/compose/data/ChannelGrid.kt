package com.misatv.compose.data

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * v135：换台菜单频道网格几何，逐函数对齐上游 `services/live/channel_grid.dart`。
 *
 * 上游是 Flutter 的懒加载 SliverGrid：打开换台菜单时目标频道可能还没被建出来，
 * 只能先按「一行几个 / 一行多高」估算偏移粗定位，下一帧再精确居中。
 * Compose 的 LazyVerticalGrid 可以直接 scrollToItem，这里仍保留同一套算法：
 * 列数用 GridCells.Fixed，和上游 maxCrossAxisExtent 的换算规则一致，
 * 少算一个列间距会整体错位一行。
 */
object ChannelGrid {
    /** 一行放几个频道卡：ceil(可用宽度 / (最大格宽 + 列间距))，夹到 1..64。 */
    fun columns(
        gridWidthPx: Float,
        maxCrossAxisExtentPx: Float = 170f,
        crossAxisSpacingPx: Float = 8f,
    ): Int {
        if (!gridWidthPx.isFinite() || gridWidthPx <= 0f) return 1
        val unit = maxCrossAxisExtentPx + crossAxisSpacingPx
        if (unit <= 0f) return 1
        return min(64, max(1, ceil(gridWidthPx / unit).toInt()))
    }

    /** 第 index 个频道落在第几行（从 0 开始）。 */
    fun row(index: Int, columns: Int): Int {
        if (index <= 0) return 0
        val safe = if (columns <= 0) 1 else columns
        return index / safe
    }

    /**
     * 把第 index 个频道滚到可视区中间时列表应有的偏移，夹在 [minOffset, maxOffset]。
     * cellExtent / cellSpacing 与网格单元格高度、纵向间距一致。
     */
    fun offsetFor(
        index: Int,
        columns: Int,
        viewportExtentPx: Float,
        maxOffsetPx: Float,
        minOffsetPx: Float = 0f,
        cellExtentPx: Float = 54f,
        cellSpacingPx: Float = 8f,
    ): Float {
        val target = row(index, columns) * (cellExtentPx + cellSpacingPx) -
            (viewportExtentPx - cellExtentPx) / 2f
        val upper = if (maxOffsetPx < minOffsetPx) minOffsetPx else maxOffsetPx
        return min(upper, max(minOffsetPx, target))
    }
}
