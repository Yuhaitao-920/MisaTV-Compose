package com.misatv.compose.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * v136：多端同步包（对齐上游 services/sync/sync_bundle.dart）。
 *
 * 背景：现有 SyncPage 的 WebDAV 同步是「整包 newer-wins」——远端 exportedAt 更大就
 * 用远端整包覆盖本机，会丢掉本机在这之后新增的历史/收藏/片头片尾/订阅名。
 * 本模块把四类数据**各自**按更新时间做 LWW 合并，双向都不丢：
 *   · 历史：沿用 HistorySync 的「版本 + 墓碑」模型，删除/清空不会被旧数据复活；
 *   · 收藏：同 vod.id 取 updatedAt 大的（时间戳来自 Prefs.favoriteTimesJson 映射）；
 *   · 片头片尾：同 key 取 at 大的；
 *   · 订阅名：同归一化链接取 updatedAt 大的。
 *
 * 合并函数是纯函数，WebDAV 与局域网两条通道共用同一套规则。读取端不校验
 * schemaVersion：旧端读新包忽略多出的字段，新端读旧包缺字段按空处理。
 */
object SyncBundle {
    const val SCHEMA_VERSION = 2

    /** 收藏时间戳映射的键：vod.id（与 Repository.isFavorite 口径一致）。 */
    fun favoriteKey(vod: Vod): String = vod.id

    @Serializable
    data class Data(
        val schemaVersion: Int = SCHEMA_VERSION,
        val exportedAt: Long = 0L,
        val deviceName: String = "",
        val historyItems: List<HistoryItem> = emptyList(),
        val historyTombstones: Map<String, String> = emptyMap(),
        val historyClearVersion: String = "",
        /** 收藏条目（Vod 的 JSON 字符串，避免与现有 favoritesJson 结构耦合）。 */
        val favorites: List<String> = emptyList(),
        /** 收藏 key → updatedAt（毫秒）。 */
        val favoriteTimes: Map<String, Long> = emptyMap(),
        /** 片头片尾：key → {记录 JSON, at 毫秒}。 */
        val skips: Map<String, SkipEntry> = emptyMap(),
        /** 归一化链接 → 订阅名记录。 */
        val profileNames: Map<String, ProfileNameSync.NameRecord> = emptyMap(),
    )

    @Serializable
    data class SkipEntry(
        val record: SkipSegments.Record = SkipSegments.Record(),
        val at: Long = 0L,
    )

    data class MergeReport(
        val historyAccepted: Int = 0,
        val favoritesChanged: Int = 0,
        val skipsChanged: Int = 0,
        val profileNamesChanged: Int = 0,
        val remoteDevice: String = "",
        val pushed: Boolean = false,
    ) {
        val hasChanges: Boolean
            get() = historyAccepted > 0 || favoritesChanged > 0 || skipsChanged > 0 || profileNamesChanged > 0

        val summary: String
            get() {
                if (!hasChanges) return "本机数据已是最新，无需合并"
                val parts = mutableListOf<String>()
                if (historyAccepted > 0) parts.add("历史 $historyAccepted 条")
                if (favoritesChanged > 0) parts.add("收藏 $favoritesChanged 条")
                if (skipsChanged > 0) parts.add("片头片尾 $skipsChanged 条")
                if (profileNamesChanged > 0) parts.add("订阅名称 $profileNamesChanged 条")
                return "已合并 ${parts.joinToString("、")}"
            }
    }

    /** 合并结果：写回本机所需的所有数据。 */
    data class Merged(
        val history: HistorySync.MergeResult,
        val favorites: List<Vod>,
        val favoriteTimes: Map<String, Long>,
        val skips: Map<String, SkipEntry>,
        val profileNames: Map<String, ProfileNameSync.NameRecord>,
        val report: MergeReport,
    )

    fun toJson(data: Data): String = AppJson.encodeToString(data)

    fun fromJson(text: String): Result<Data> = runCatching {
        if (text.isBlank()) throw IllegalArgumentException("同步包为空")
        AppJson.decodeFromString<Data>(text)
    }

    /** 把快照里的历史还原成 LWW 事件（版本号用 `|` 后的 eventId，比较口径与来源端一致）。 */
    private fun historyEventsOf(data: Data): List<HistorySync.Event> {
        val events = mutableListOf<HistorySync.Event>()
        val clear = data.historyClearVersion
        if (clear.isNotBlank()) {
            events.add(
                HistorySync.Event(
                    op = HistorySync.Op.CLEAR_ALL.value,
                    eventId = eventIdOf(clear),
                    updatedAt = updatedAtOf(clear),
                ),
            )
        }
        for ((key, version) in data.historyTombstones) {
            if (key.isEmpty() || version.isEmpty()) continue
            events.add(
                HistorySync.Event(
                    op = HistorySync.Op.DELETE.value,
                    eventId = eventIdOf(version),
                    updatedAt = updatedAtOf(version),
                    key = key,
                ),
            )
        }
        for (item in data.historyItems) {
            if (item.key.isBlank()) continue
            val version = data.historyTombstones[item.key]
            val eventId = if (version.isNullOrEmpty()) "remote:${item.key}:${item.updatedAt}" else eventIdOf(version)
            val updatedAt = if (version.isNullOrEmpty()) item.updatedAt else updatedAtOf(version)
            events.add(
                HistorySync.Event(
                    op = HistorySync.Op.UPSERT.value,
                    eventId = eventId,
                    updatedAt = updatedAt,
                    key = item.key,
                    itemJson = runCatching { AppJson.encodeToString(item) }.getOrDefault(""),
                ),
            )
        }
        return events
    }

    private fun eventIdOf(version: String): String {
        val sep = version.indexOf('|')
        val tail = if (sep < 0) "" else version.substring(sep + 1).trim()
        return if (tail.isEmpty()) "remote:$version" else tail
    }

    private fun updatedAtOf(version: String): Long {
        val head = version.substringBefore('|')
        return head.toLongOrNull() ?: 0L
    }

    /**
     * 把 incoming 同步包逐类 LWW 合并进本机四类数据。
     *
     * @param currentHistory 本机当前历史列表
     * @param currentTombstones 本机历史删除墓碑（key→version）
     * @param currentClear 本机历史清空版本
     * @param currentFavorites 本机收藏（Vod 列表）
     * @param currentFavoriteTimes 本机收藏 key→updatedAt
     * @param currentSkips 本机片头片尾（key→{记录, at}）
     * @param currentProfileNames 本机订阅名映射
     * @param keepLimit 历史保留条数上限
     */
    fun merge(
        incoming: Data,
        currentHistory: List<HistoryItem>,
        currentTombstones: Map<String, String>,
        currentClear: String,
        currentFavorites: List<Vod>,
        currentFavoriteTimes: Map<String, Long>,
        currentSkips: Map<String, SkipEntry>,
        currentProfileNames: Map<String, ProfileNameSync.NameRecord>,
        keepLimit: Int = 200,
    ): Merged {
        // 1) 历史：交给 HistorySync 的墓碑内核
        val historyResult = HistorySync.merge(
            current = currentHistory,
            incoming = historyEventsOf(incoming),
            deletedVersions = currentTombstones,
            clearVersion = currentClear.ifBlank { null },
            keepLimit = keepLimit,
        )

        // 2) 收藏：同 key 按 updatedAt 取新；远端 key 不存在则按 vod.id 取
        val favMap = LinkedHashMap<String, Vod>()
        for (vod in currentFavorites) favMap[favoriteKey(vod)] = vod
        val times = LinkedHashMap(currentFavoriteTimes)
        var favChanged = 0
        for (json in incoming.favorites) {
            val vod = runCatching { AppJson.decodeFromString<Vod>(json) }.getOrNull() ?: continue
            val key = favoriteKey(vod)
            if (key.isBlank()) continue
            val remoteTime = incoming.favoriteTimes[key] ?: 0L
            val localTime = times[key] ?: 0L
            if (!favMap.containsKey(key) || remoteTime > localTime) {
                favMap[key] = vod
                times[key] = remoteTime
                favChanged++
            }
        }

        // 3) 片头片尾：同 key 按 at 取新
        val skipsMap = LinkedHashMap(currentSkips)
        var skipsChanged = 0
        for ((key, entry) in incoming.skips) {
            if (key.isBlank()) continue
            val cur = skipsMap[key]
            if (cur == null || entry.at > cur.at) {
                skipsMap[key] = entry
                skipsChanged++
            }
        }

        // 4) 订阅名：交给 ProfileNameSync 的 LWW
        val nameMerge = ProfileNameSync.mergeLocal(currentProfileNames, incoming.profileNames)

        val report = MergeReport(
            historyAccepted = historyResult.accepted,
            favoritesChanged = favChanged,
            skipsChanged = skipsChanged,
            profileNamesChanged = nameMerge.second,
            remoteDevice = incoming.deviceName,
        )
        return Merged(
            history = historyResult,
            favorites = favMap.values.toList(),
            favoriteTimes = times,
            skips = skipsMap,
            profileNames = nameMerge.first,
            report = report,
        )
    }
}
