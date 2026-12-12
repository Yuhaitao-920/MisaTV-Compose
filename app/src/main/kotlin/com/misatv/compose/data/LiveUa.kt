package com.misatv.compose.data

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonArray

/**
 * v117：直播自定义 UA 解析（对齐上游 live_ua.dart）。
 * 规则：从 liveUaRulesJson 里按顺序找第一条命中（regex 或普通包含）的启用规则，
 * 命中则用其 ua；否则用全局 UA；再否则返回空字符串（沿用 PlayerHub 默认）。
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

    /** 对某个直播地址解析出应使用的 User-Agent；空串表示不覆盖默认。 */
    fun resolve(url: String, globalUa: String, rulesJson: String): String {
        val rules = runCatching {
            AppJson.parseToJsonElement(rulesJson).jsonArray.mapNotNull {
                runCatching { AppJson.decodeFromJsonElement(LiveUaRule.serializer(), it) }.getOrNull()
            }
        }.getOrDefault(emptyList())
        for (r in rules) {
            if (!r.enabled || r.pattern.isBlank() || r.ua.isBlank()) continue
            val hit = if (r.regex) {
                runCatching { Regex(r.pattern).containsMatchIn(url) }.getOrDefault(false)
            } else {
                url.contains(r.pattern, ignoreCase = true)
            }
            if (hit) return r.ua
        }
        return globalUa
    }

    /** 供直播列表与频道流统一组装请求头：UA 非空时带上 User-Agent。 */
    fun headers(url: String, globalUa: String, rulesJson: String): Map<String, String> {
        val ua = resolve(url, globalUa, rulesJson)
        return if (ua.isBlank()) emptyMap() else mapOf("User-Agent" to ua)
    }
}
