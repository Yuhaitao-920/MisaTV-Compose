package com.misatv.compose.data

import java.util.concurrent.ConcurrentHashMap

/**
 * 源级熔断器（对齐上游 source_circuit_breaker.dart）。
 *
 * 搜索慢的最大根因不是并发不够，而是「坏源每轮都白等 10~40 秒超时」：
 * 连续失败的源冷却 15min/2h/24h；长期 0 结果的源先跳过、每 5 轮探测一次。
 * 成功后立即自愈，避免误伤临时抖动。全部内存态，重启清零（与上游一致）。
 */
object SearchBreaker {
    private const val EMPTY_SKIP_THRESHOLD = 8
    private const val EMPTY_PROBE_EVERY = 5
    private val cooldownLevels = longArrayOf(15L * 60_000, 2L * 3600_000, 24L * 3600_000)

    private data class Record(val failCount: Int, val cooldownUntil: Long)
    private val records = ConcurrentHashMap<String, Record>()
    private val emptyStreaks = ConcurrentHashMap<String, Int>()
    private val emptySkips = ConcurrentHashMap<String, Int>()

    fun failureCount(key: String): Int = records[key]?.failCount ?: 0

    fun isAvailable(key: String): Boolean {
        val r = records[key] ?: return true
        return System.currentTimeMillis() >= r.cooldownUntil
    }

    /** 连续「成功但 0 条」达阈值后跳过，每 5 轮放行一次探测。 */
    fun shouldSkipAsEmpty(key: String): Boolean {
        val streak = emptyStreaks[key] ?: 0
        if (streak < EMPTY_SKIP_THRESHOLD) return false
        val skipped = emptySkips[key] ?: 0
        if (skipped >= EMPTY_PROBE_EVERY - 1) {
            emptySkips[key] = 0
            return false
        }
        emptySkips[key] = skipped + 1
        return true
    }

    fun recordFailure(key: String) {
        if (key.isEmpty()) return
        val next = failureCount(key) + 1
        val cooldown = when {
            next <= 1 -> 0L
            next == 2 -> cooldownLevels[0]
            next == 3 -> cooldownLevels[1]
            else -> cooldownLevels[2]
        }
        records[key] = Record(next, System.currentTimeMillis() + cooldown)
    }

    fun recordSuccess(key: String) {
        if (key.isEmpty()) return
        records.remove(key)
    }

    fun recordEmpty(key: String) {
        if (key.isEmpty()) return
        emptyStreaks[key] = (emptyStreaks[key] ?: 0) + 1
        emptySkips.remove(key)
    }

    fun recordHit(key: String) {
        if (key.isEmpty()) return
        emptyStreaks.remove(key)
        emptySkips.remove(key)
    }

    fun reset() {
        records.clear()
        emptyStreaks.clear()
        emptySkips.clear()
    }
}
