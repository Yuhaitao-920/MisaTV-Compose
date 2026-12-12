package com.misatv.compose.spider

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * 按片名补封面（逐函数对齐上游 services/discover/cover_images.dart 的 CoverResolver + CoverImages）。
 *
 * 背景：卡片是成屏出现的，直接按片名查豆瓣会被打成 403/429。这里做三件事：
 *   · 同片名（含年份）只查一次，结果（含「查不到」）进内存缓存；
 *   · 并发查询共享同一个结果（同一部片不会发两次）；
 *   · 最多 3 个并发、每个之间留一点间隔；缓存 LRU 上限，避免无限膨胀。
 *
 * 查找链路：DoubanApi.coverFor（rexxar search 的 cover_url → 竖版海报 → 本机 /img 中继补 Referer）。
 * 纯加法：海报卡片 pic 为空时才调用，不影响已有封面和 TMDB 兜底。
 */
object CoverResolver {
    private const val MAX_CONCURRENT = 3
    private const val MAX_ENTRIES = 600
    private const val SPACING_MS = 120L

    private val cache = LinkedHashMap<String, String>()       // key -> url（空串=查不到，同样缓存）
    private val inflight = HashMap<String, String>()           // 进行中的 key（去重）
    private val gate = Semaphore(MAX_CONCURRENT)
    private var lastStartMs = 0L

    /**
     * 返回可显示的中继海报地址；查不到/失败返回空串（结果同样缓存，避免反复请求）。
     * IO 线程调用（内部切 Dispatchers.IO）。
     */
    suspend fun resolve(name: String, year: String = ""): String {
        val title = name.trim()
        if (title.isEmpty()) return ""
        val key = "$title|${year.trim()}"
        synchronized(this) {
            cache[key]?.let { return it }
            // 已有同 key 正在查：调用方直接拿到空串即可，结果会进缓存供下一次命中。
            if (inflight.containsKey(key)) return ""
            inflight[key] = ""
        }
        return try {
            withContext(Dispatchers.IO) {
                gate.withPermit {
                    // 请求之间留间隔，降低豆瓣风控概率。
                    val wait = SPACING_MS - (System.currentTimeMillis() - lastStartMs)
                    if (wait > 0) kotlinx.coroutines.delay(wait)
                    lastStartMs = System.currentTimeMillis()
                    val url = try {
                        DoubanApi.coverFor(title, year.trim())
                    } catch (_: Throwable) {
                        ""
                    }
                    synchronized(this@CoverResolver) {
                        if (cache.size >= MAX_ENTRIES) {
                            cache.keys.firstOrNull()?.let { cache.remove(it) }
                        }
                        cache[key] = url
                    }
                    url
                }
            }
        } finally {
            synchronized(this) { inflight.remove(key) }
        }
    }

    /** 清空缓存（换订阅/调试用）。 */
    fun clear() {
        synchronized(this) { cache.clear(); inflight.clear() }
    }
}
