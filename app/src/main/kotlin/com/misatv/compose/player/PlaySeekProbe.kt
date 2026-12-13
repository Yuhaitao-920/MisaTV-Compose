package com.misatv.compose.player

import kotlin.math.max

/**
 * v136：播放器读盘行为观测（对齐上游 services/relay/play_seek_probe.dart）。
 *
 * 目的：识别「纯顺序读、从不 seek 到文件尾」的病态模式——某些网盘 mkv 的
 * Cues 索引在文件尾，读不到索引就没首帧，只能一直顺扫到 25 秒超时。
 *
 * 关键设计（上游三次踩坑后的结论）：按「文件总长」分桶，各文件独立判定；
 * 只看最后写入的桶，且桶淘汰时绝不淘汰刚写入的那个。这样连点换集时上一集
 * 的偏移不会污染新文件。
 */
class PlaySeekProbe {
    private data class Sample(val start: Long, val atMs: Long)

    /** 总长 → 样本列表（不同文件按总长天然分开）。 */
    private val buckets = LinkedHashMap<Long, MutableList<Sample>>()
    private var lastTotal: Long = 0L

    companion object Holder {
        private const val WINDOW_MS = 30_000L
        private const val MAX_PER_BUCKET = 128
        private const val MAX_BUCKETS = 8

        /** 全局单例（与上游 instance 对齐）。 */
        val instance = PlaySeekProbe()
    }

    /** 记一条 Range 结果：[start] 起始偏移，[total] 取自 Content-Range 的 /总长。 */
    @Synchronized
    fun noteRange(start: Long, total: Long) {
        if (start < 0 || total <= 0) return
        val now = System.currentTimeMillis()
        lastTotal = total
        val list = buckets.getOrPut(total) { mutableListOf() }
        list.add(Sample(start, now))
        val cutoff = now - WINDOW_MS
        val drop = list.indexOfFirst { it.atMs >= cutoff }.let { if (it < 0) list.size else it }
        if (drop > 0) list.subList(0, drop).clear()
        if (list.size > MAX_PER_BUCKET) list.subList(0, list.size - MAX_PER_BUCKET).clear()
        pruneBuckets()
    }

    /** 桶太多时淘汰样本最少的，但绝不淘汰刚写入的桶。 */
    private fun pruneBuckets() {
        if (buckets.size <= MAX_BUCKETS) return
        val candidates = buckets.keys.filter { it != lastTotal }
            .sortedBy { buckets[it]?.size ?: 0 }
        var need = buckets.size - MAX_BUCKETS
        for (key in candidates) {
            if (need <= 0) break
            buckets.remove(key)
            need--
        }
    }

    /** 换片 / 换线路时清空全部桶。 */
    @Synchronized
    fun reset() {
        buckets.clear()
        lastTotal = 0L
    }

    private val active: List<Sample> get() = buckets[lastTotal].orEmpty()

    val requests: Int get() = active.size
    val total: Long get() = lastTotal

    val maxStart: Long get() = active.maxOfOrNull { it.start } ?: 0L

    /** 活跃文件里是否摸过尾部（>80% 位置）。 */
    val tailTouched: Boolean
        get() {
            val size = total
            if (size <= 0) return false
            return active.any { it.start > size * 0.8 }
        }

    /** 活跃桶第一条到最后一条的跨度（毫秒）。 */
    val spanMs: Long
        get() {
            val list = active
            if (list.size < 2) return 0L
            return list.last().atMs - list.first().atMs
        }

    val hasData: Boolean get() = requests > 0 && total > 0

    /**
     * 是否像「只顺读、不 seek 尾部」的病态模式。
     * 判据：≥3 条请求、跨度 ≥ 2.5 秒、没摸过尾部、最大偏移 < 总长 5%。
     */
    @Synchronized
    fun looksSequentialOnly(minSpanMs: Long = 2500L, progressLimit: Double = 0.05): Boolean {
        if (!hasData || requests < 3) return false
        if (spanMs < minSpanMs) return false
        if (tailTouched) return false
        return maxStart < total * progressLimit
    }

    override fun toString(): String =
        "bucket=$total requests=$requests maxStart=$maxStart tail=$tailTouched span=${spanMs}ms buckets=${buckets.size}"
}

/** 便捷访问全局单例。 */
val playSeekProbe: PlaySeekProbe get() = PlaySeekProbe.instance
