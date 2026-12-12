package com.misatv.compose.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * v119 按片精确的片头片尾跳过（对齐上游 SkipRecord / SkipSegment / resolveSkip）。
 *
 * 数据以「资源（影片）」为单位，一个资源下可存多个剧集的跳过秒数；
 * resolve 时优先取本集记录，缺失则回落同资源的默认值。
 * JSON 结构（可跨设备导入导出）：
 *   { "资源key": { "label": "片名", "intro": 90, "outro": 120,
 *                  "episodes": { "第1集": { "intro": 80, "outro": 110 } } } }
 */
object SkipSegments {
    @Serializable
    data class Segment(val intro: Int = 0, val outro: Int = 0)

    @Serializable
    data class Record(
        val label: String = "",
        val intro: Int = 0,
        val outro: Int = 0,
        val episodes: Map<String, Segment> = emptyMap(),
    )

    /** 解析结果：本集实际生效的秒数。 */
    data class Resolved(val intro: Int, val outro: Int, val fromEpisode: Boolean)

    /** 本集记录优先，其次资源默认；都无则返回 null。 */
    fun resolve(map: Map<String, Record>, resource: String, episode: String): Resolved? {
        val rec = map[resource] ?: return null
        val ep = rec.episodes[episode]
        if (ep != null && (ep.intro > 0 || ep.outro > 0)) {
            return Resolved(ep.intro, ep.outro, true)
        }
        if (rec.intro > 0 || rec.outro > 0) return Resolved(rec.intro, rec.outro, false)
        return null
    }

    /** 保存本集跳过设置；intro/outro 都为 0 时删除该集记录。scopeAll=true 写资源默认。 */
    fun put(
        map: Map<String, Record>,
        resource: String,
        episode: String,
        segment: Segment,
        label: String = "",
        scopeAll: Boolean = false,
    ): Map<String, Record> {
        val out = LinkedHashMap(map)
        val prev = out[resource] ?: Record(label = label)
        val base = if (label.isNotBlank()) prev.copy(label = label) else prev
        if (scopeAll) {
            if (segment.intro <= 0 && segment.outro <= 0) {
                // 清除资源默认（保留各集记录）
                out[resource] = base.copy(intro = 0, outro = 0)
            } else {
                out[resource] = base.copy(intro = segment.intro, outro = segment.outro)
            }
        } else {
            val eps = LinkedHashMap(base.episodes)
            if (segment.intro <= 0 && segment.outro <= 0) eps.remove(episode)
            else eps[episode] = segment
            out[resource] = base.copy(episodes = eps)
        }
        // 整条资源全空时移除，避免垃圾数据
        val final = out[resource]
        if (final != null && final.intro <= 0 && final.outro <= 0 && final.episodes.isEmpty()) out.remove(resource)
        return out
    }

    /** 序列化到 JSON 字符串。 */
    fun toJson(map: Map<String, Record>): String = buildJsonObject {
        for ((key, rec) in map) {
            put(key, buildJsonObject {
                put("label", rec.label)
                put("intro", rec.intro)
                put("outro", rec.outro)
                val eps = buildJsonObject {
                    for ((ep, seg) in rec.episodes) {
                        put(ep, buildJsonObject { put("intro", seg.intro); put("outro", seg.outro) })
                    }
                }
                put("episodes", eps)
            })
        }
    }.toString()

    /** 从 JSON 解析；同键以导入为准（调用方自行 merge）。容错坏数据。 */
    fun fromJson(text: String): Map<String, Record> {
        val root = runCatching { AppJson.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, Record>()
        for ((key, el) in root) {
            if (el !is JsonObject) continue
            val label = str(el["label"])
            val intro = num(el["intro"])
            val outro = num(el["outro"])
            val eps = LinkedHashMap<String, Segment>()
            (el["episodes"] as? JsonObject)?.forEach { (ep, e) ->
                if (e is JsonObject) eps[ep] = Segment(num(e["intro"]), num(e["outro"]))
            }
            out[key] = Record(label, intro, outro, eps)
        }
        return out
    }

    private fun str(e: kotlinx.serialization.json.JsonElement?): String =
        (e as? JsonPrimitive)?.content?.trim().orEmpty()

    private fun num(e: kotlinx.serialization.json.JsonElement?): Int =
        (e as? JsonPrimitive)?.content?.toIntOrNull()?.coerceAtLeast(0) ?: 0
}
