package com.misatv.compose.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.security.MessageDigest

/**
 * v127：JAR 源首页磁盘缓存（stale-while-revalidate），逐函数对齐上游
 * services/home_cache.dart + home_cache_store_io.dart。
 *
 * 本地原有的 homeCacheJson 只存「当前站点推荐第一页」，换站点/换订阅/换 jar 后
 * 可能读到脏数据，且无过期/清理策略。这里按 profile+站点 key+api+jar+分类+页码
 * 做键，14 天内可秒显，30 天未用自动清理，最多保留 24 个文件，单源最多 200 条。
 */
class HomeCacheStore(private val filesDir: File) {
    private val dir = File(filesDir, "home_cache")

    data class Entry(val result: HomeResult, val savedAtMs: Long)

    companion object {
        private const val VERSION = 1
        private const val TTL_MS = 14L * 24 * 3600_000
        private const val MAX_AGE_MS = 30L * 24 * 3600_000
        private const val CLOCK_SKEW_MS = 24L * 3600_000
        private const val MAX_ENTRIES = 24
        private const val MAX_ITEMS = 200
        private const val MAX_BYTES = 4 shl 20

        fun key(
            profileId: String,
            site: SiteConfig?,
            category: String,
            page: Int,
        ): String {
            val raw = listOf(
                profileId,
                site?.key.orEmpty(),
                site?.api.orEmpty(),
                site?.jar.orEmpty(),
                site?.spider.orEmpty(),
                category,
                page.toString(),
            ).joinToString("\u0001")
            val md5 = MessageDigest.getInstance("MD5").digest(raw.toByteArray(Charsets.UTF_8))
            return md5.joinToString("") { "%02x".format(it) }
        }
    }

    fun read(key: String, nowMs: Long = System.currentTimeMillis()): Entry? {
        val file = File(dir, "$key.json")
        if (!file.exists()) return null
        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        return runCatching {
            val root = AppJson.parseToJsonElement(text) as? JsonObject ?: return@runCatching null
            val v = (root["v"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: return@runCatching null
            if (v != VERSION) return@runCatching null
            val savedAt = (root["savedAt"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull()
                ?: return@runCatching null
            if (savedAt <= 0 || savedAt - nowMs > CLOCK_SKEW_MS || nowMs - savedAt > TTL_MS) return@runCatching null
            val raw = root["result"] ?: return@runCatching null
            val result = AppJson.decodeFromString<HomeResult>(raw.toString())
            Entry(result.copy(items = result.items.take(MAX_ITEMS)), savedAt)
        }.getOrNull()
    }

    fun write(key: String, result: HomeResult, nowMs: Long = System.currentTimeMillis()) {
        if (!dir.exists() && !dir.mkdirs()) return
        val trimmed = result.copy(items = result.items.take(MAX_ITEMS))
        val envelope = buildJsonObject {
            put("v", VERSION)
            put("savedAt", nowMs)
            put("result", AppJson.parseToJsonElement(AppJson.encodeToString(trimmed)))
        }
        val text = envelope.toString()
        if (text.toByteArray(Charsets.UTF_8).size > MAX_BYTES) return
        val file = File(dir, "$key.json")
        runCatching { file.writeText(text, Charsets.UTF_8) }
        prune(nowMs)
    }

    /** 超龄的先删，其余按修改时间只留最新 24 个。 */
    private fun prune(nowMs: Long) {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") }.orEmpty().toList()
        val stale = files.filter { nowMs - it.lastModified() > MAX_AGE_MS }
        stale.forEach { runCatching { it.delete() } }
        val fresh = files.filter { it.exists() }.sortedByDescending { it.lastModified() }
        fresh.drop(MAX_ENTRIES).forEach { runCatching { it.delete() } }
    }
}
