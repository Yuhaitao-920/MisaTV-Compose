package com.misatv.compose.data

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonArray

/**
 * 直播自定义 UA（v117 基础 + v135 按上游 `services/live/live_ua_policy.dart` 补齐）。
 *
 * 生效优先级：命中的接口规则 > 订阅/频道已有的 UA > 全局默认 UA > 空（沿用播放器默认）。
 * 直播单地址与真正取流的 CDN 地址常常不同 host，所以播放器与回看都要按实际取流地址再解一次。
 */
object LiveUa {
    /** 解析规则 JSON（UI 用，避免 UI 层依赖 kotlinx.serialization 扩展）。 */
    fun parseRules(json: String): MutableList<LiveUaRule> = runCatching {
        AppJson.parseToJsonElement(json).jsonArray.mapNotNull {
            runCatching { AppJson.decodeFromJsonElement(LiveUaRule.serializer(), it) }.getOrNull()
        }.toMutableList()
    }.getOrDefault(mutableListOf())

    /** 序列化规则（UI 用）。 */
    fun serializeRules(list: List<LiveUaRule>): String = AppJson.encodeToString(list)

    private fun parsedRules(rulesJson: String): List<LiveUaRule> = runCatching {
        AppJson.parseToJsonElement(rulesJson).jsonArray.mapNotNull {
            runCatching { AppJson.decodeFromJsonElement(LiveUaRule.serializer(), it) }.getOrNull()
        }
    }.getOrDefault(emptyList())

    /** 大小写不敏感地取请求头（订阅里常写小写 user-agent）。 */
    fun liveHeaderValue(headers: Map<String, String>, name: String): String {
        val lower = name.lowercase()
        return headers.entries.firstOrNull { it.key.equals(lower, ignoreCase = true) }?.value.orEmpty()
    }

    /** 大小写不敏感地写入 UA，并清掉同名大小写变体，避免一个 Map 里两个 User-Agent。 */
    fun withLiveHeader(headers: Map<String, String>, ua: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        headers.entries.forEach { (k, v) ->
            if (!k.equals("user-agent", ignoreCase = true)) out[k] = v
        }
        out["User-Agent"] = ua
        return out
    }

    /** 第一条命中的启用规则 UA；没有命中返回 null（区别于「命中但 UA 为空」）。 */
    private fun ruleHit(url: String, rulesJson: String): String? {
        for (r in parsedRules(rulesJson)) {
            if (!r.enabled || r.pattern.isBlank() || r.ua.isBlank()) continue
            val hit = if (r.regex) {
                runCatching { Regex(r.pattern).containsMatchIn(url) }.getOrDefault(false)
            } else {
                url.contains(r.pattern, ignoreCase = true)
            }
            if (hit) return r.ua
        }
        return null
    }

    /** 旧调用点：规则命中用规则 UA，否则全局 UA。 */
    fun resolve(url: String, globalUa: String, rulesJson: String): String =
        ruleHit(url, rulesJson) ?: globalUa

    /**
     * 对齐上游 resolveLiveStreamUa：规则命中覆盖一切；否则沿用 currentUa
     * （来自订阅或频道），都没有才用全局默认 UA。
     */
    fun resolveLiveStream(
        url: String,
        currentUa: String,
        globalUa: String,
        rulesJson: String,
    ): String {
        val hit = ruleHit(url, rulesJson)
        if (!hit.isNullOrBlank()) return hit
        val current = currentUa.trim()
        return current.ifBlank { globalUa.trim() }
    }

    /** 供直播列表与频道流统一组装请求头：UA 非空时带上 User-Agent。 */
    fun headers(url: String, globalUa: String, rulesJson: String): Map<String, String> {
        val ua = resolve(url, globalUa, rulesJson)
        return if (ua.isBlank()) emptyMap() else mapOf("User-Agent" to ua)
    }

    /**
     * 对齐上游 applyLiveStreamUa：按实际取流地址把 UA 落到 headers 上。
     * 规则命中覆盖已有 UA；没有规则命中时只在 UA 空位补默认，不抢订阅自带的 UA。
     */
    fun applyLiveStreamUa(
        headers: MutableMap<String, String>,
        url: String,
        globalUa: String,
        rulesJson: String,
    ) {
        val ua = resolveLiveStream(
            url,
            liveHeaderValue(headers, "user-agent"),
            globalUa,
            rulesJson,
        )
        if (ua.isBlank()) return
        val merged = withLiveHeader(headers, ua)
        headers.clear()
        headers.putAll(merged)
    }
}
