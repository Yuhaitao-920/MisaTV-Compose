package com.misatv.compose.player

import com.misatv.compose.RuntimeLog
import com.misatv.compose.data.Repository
import com.misatv.compose.data.Vod
import com.misatv.compose.data.Episode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.LinkedHashMap

/**
 * issue #73 无缝预加载：点播播到阈值时，后台提前解析「下一集」的播放地址并缓存；
 * 用户切到该集时直接命中缓存起播，省去最耗时的蜘蛛 playerContent 解析等待。
 *
 * 设计要点（对齐「能用的 APP」优先，零副作用）：
 *  - 只缓存「可直接播放」的成功结果（url 非空）；needLogin / 外链 / 失败一律不缓存，
 *    保证需要登录的线路在真正切到时仍走原逻辑弹登录，不被预加载吞掉。
 *  - 进程内存缓存、TTL + 容量上限，退出播放器/换剧不影响其它剧；不落盘、不跨会话。
 *  - 预加载调用的是纯解析 playUrl（无跳转/无播放副作用），在 IO 线程执行。
 *  - per-key 在途去重：同一集并发触发只解析一次（Mutex 保护）。
 */
object EpisodePrefetch {
    private const val TAG = "Prefetch"
    private const val TTL_MS = 10 * 60 * 1000L   // 10 分钟内复用
    private const val MAX_ENTRIES = 8            // 最多缓存 8 集，防内存膨胀

    private data class Entry(val outcome: Repository.PlayOutcome, val at: Long)

    private val lock = Mutex()
    private val cache = LinkedHashMap<String, Entry>()

    fun keyOf(vodId: String, epUrl: String): String = "$vodId\u0000$epUrl"

    /** 命中且未过期则返回缓存；不命中/过期返回 null。命中即视为消费一次（保留，便于回看同集复用）。 */
    fun get(vodId: String, epUrl: String): Repository.PlayOutcome? = synchronized(cache) {
        val e = cache[keyOf(vodId, epUrl)] ?: return@synchronized null
        if (System.currentTimeMillis() - e.at > TTL_MS) {
            cache.remove(keyOf(vodId, epUrl))
            return@synchronized null
        }
        e.outcome
    }

    /**
     * 后台预解析下一集并写缓存。重复/在途/失败安全，全部静默，绝不抛到调用方。
     * @param onHit 命中可播放结果时回调（仅用于打点，UI 未接）
     */
    suspend fun prefetch(
        repo: Repository,
        vod: Vod,
        episode: Episode,
        onDone: ((Boolean) -> Unit)? = null,
    ) = withContext(Dispatchers.IO) {
        val key = keyOf(vod.id, episode.url)
        // 在途/已缓存去重
        val already = lock.withLock { get(vod.id, episode.url) != null }
        if (already) { onDone?.invoke(true); return@withContext }
        runCatching {
            lock.withLock {
                // 二次检查（等锁期间可能已被别的协程填充）
                if (get(vod.id, episode.url) != null) { onDone?.invoke(true); return@withLock }
                val outcome = repo.playUrl(vod, episode)
                if (outcome.url.isNotBlank()) {
                    cache[key] = Entry(outcome, System.currentTimeMillis())
                    trim()
                    RuntimeLog.log(TAG, "已缓存下一集：${episode.name} urlHead=${outcome.url.take(80)}")
                    onDone?.invoke(true)
                } else {
                    RuntimeLog.log(TAG, "下一集无可缓存地址：${episode.name} needLogin=${outcome.needLogin} msg=${outcome.message.take(60)}")
                    onDone?.invoke(false)
                }
            }
        }.onFailure { t ->
            RuntimeLog.warn(TAG, "预加载异常（已忽略）：${t.message}")
            onDone?.invoke(false)
        }
        Unit
    }

    /** 切换到别的剧时清理旧缓存，避免跨剧命中错误地址。 */
    fun retainVod(vodId: String) = synchronized(cache) {
        val it = cache.entries.iterator()
        while (it.hasNext()) {
            if (!it.next().key.startsWith("$vodId\u0000")) it.remove()
        }
    }

    fun clear() = synchronized(cache) { cache.clear() }

    private fun trim() = synchronized(cache) {
        while (cache.size > MAX_ENTRIES) {
            val oldest = cache.entries.minByOrNull { it.value.at }?.key ?: break
            cache.remove(oldest)
        }
    }
}
