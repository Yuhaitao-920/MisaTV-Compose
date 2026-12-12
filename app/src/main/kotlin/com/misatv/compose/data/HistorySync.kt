package com.misatv.compose.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * v125：观看历史的 LWW（last-write-wins）同步内核（纯逻辑，对齐上游 history_sync.dart）。
 *
 * 解决两个真实问题：
 *   ① 删掉的条目导入后复活；
 *   ② 清空历史后再导入旧快照又满了。
 *
 * 做法：把每次改动表达成带版本号的事件，删除/清空留下墓碑（tombstone），
 * 合并时一律「版本号大的赢」。版本号形如 `<16位零填充毫秒>|<eventId>`，
 * 字符串字典序 == 时间先后序，同时用 eventId 破平，保证各端结果一致。
 */
object HistorySync {
    enum class Op(val value: String) {
        UPSERT("upsert"), DELETE("delete"), CLEAR_ALL("clearAll");

        companion object {
            fun from(value: String) = values().firstOrNull { it.value == value } ?: UPSERT
        }
    }

    /** 版本号工具：updatedAt + eventId 拼成可字典序比较的字符串。 */
    object Version {
        fun of(updatedAt: Long, eventId: String) = "${updatedAt.toString().padStart(16, '0')}|$eventId"
        fun compare(a: String, b: String) = a.compareTo(b)
    }

    @Serializable
    data class Event(
        val op: String = "upsert",
        val eventId: String = "",
        val updatedAt: Long = 0,
        val key: String = "",
        /** upsert 的历史条目（JSON 字符串，避免循环依赖 HistoryItem 序列化）。 */
        val itemJson: String = "",
    ) {
        val parsedOp: Op get() = Op.from(op)
        val version: String get() = Version.of(updatedAt, eventId)

        companion object {
            fun fromItem(item: HistoryItem, deviceId: String, seq: Long): Event =
                Event(
                    op = Op.UPSERT.value,
                    eventId = "$deviceId:$seq",
                    updatedAt = item.updatedAt,
                    key = item.key,
                    itemJson = runCatching { AppJson.encodeToString(item) }.getOrDefault(""),
                )

            fun delete(key: String, updatedAt: Long, deviceId: String, seq: Long): Event =
                Event(Op.DELETE.value, "$deviceId:$seq", updatedAt, key, "")

            fun clear(updatedAt: Long, deviceId: String, seq: Long): Event =
                Event(Op.CLEAR_ALL.value, "$deviceId:$seq", updatedAt, "", "")
        }
    }

    data class MergeResult(
        val items: List<HistoryItem> = emptyList(),
        val deletedVersions: Map<String, String> = emptyMap(),
        val clearVersion: String? = null,
        val accepted: Int = 0,
    )

    private fun parseItem(json: String): HistoryItem? =
        if (json.isBlank()) null else runCatching { AppJson.decodeFromString<HistoryItem>(json) }.getOrNull()

    private fun isNewerThanClear(version: String, clear: String?): Boolean =
        clear == null || Version.compare(version, clear) > 0

    /**
     * 把 incoming 事件流合并进现有历史 current。
     * 规则：每条目独立 LWW；删除墓碑版本 ≥ 后续 upsert 时丢弃 upsert（不复活）；
     * 清空是全局墓碑，版本早于它的事件一律丢弃；同毫秒用 eventId 字典序破平。
     */
    fun merge(
        current: List<HistoryItem>,
        incoming: List<Event>,
        deletedVersions: Map<String, String> = emptyMap(),
        clearVersion: String? = null,
        keepLimit: Int? = null,
    ): MergeResult {
        val items = LinkedHashMap<String, HistoryItem>()
        val versions = HashMap<String, String>()
        for (item in current) {
            if (item.key.isBlank()) continue
            items[item.key] = item
            versions[item.key] = Version.of(item.updatedAt, "local:${item.key}")
        }
        val tombstones = HashMap(deletedVersions)
        var clear = clearVersion

        // 先按版本升序应用，保证「旧后到」与「旧先到」结果一致。
        val ordered = incoming.sortedBy { it.version }
        var accepted = 0
        for (event in ordered) {
            if (!isNewerThanClear(event.version, clear)) continue
            when (event.parsedOp) {
                Op.CLEAR_ALL -> {
                    items.clear(); versions.clear(); tombstones.clear()
                    clear = event.version
                    accepted++
                }
                Op.DELETE -> {
                    val key = event.key.trim()
                    if (key.isBlank()) continue
                    val itemVersion = versions[key]
                    val tombVersion = tombstones[key]
                    if (itemVersion != null && Version.compare(event.version, itemVersion) <= 0) continue
                    if (tombVersion != null && Version.compare(event.version, tombVersion) <= 0) continue
                    items.remove(key); versions.remove(key)
                    tombstones[key] = event.version
                    accepted++
                }
                Op.UPSERT -> {
                    val item = parseItem(event.itemJson)
                    if (item == null || item.key.isBlank()) continue
                    val key = item.key
                    val tombVersion = tombstones[key]
                    if (tombVersion != null && Version.compare(event.version, tombVersion) <= 0) continue
                    val existing = versions[key]
                    if (existing != null && Version.compare(event.version, existing) <= 0) continue
                    items[key] = item
                    versions[key] = event.version
                    tombstones.remove(key)
                    accepted++
                }
            }
        }

        val merged = items.values.sortedByDescending { it.updatedAt }
        val limited = if (keepLimit != null && merged.size > keepLimit) merged.take(keepLimit) else merged
        return MergeResult(limited, tombstones, clear, accepted)
    }

    /** 由当前历史列表构造「本地快照事件」（全部视为 upsert，eventId=local:key 天然幂等）。 */
    fun eventsFromItems(items: List<HistoryItem>): List<Event> = items.mapNotNull { item ->
        if (item.key.isBlank()) null else Event(
            op = Op.UPSERT.value,
            eventId = "local:${item.key}",
            updatedAt = item.updatedAt,
            key = item.key,
            itemJson = runCatching { AppJson.encodeToString(item) }.getOrDefault(""),
        )
    }
}
