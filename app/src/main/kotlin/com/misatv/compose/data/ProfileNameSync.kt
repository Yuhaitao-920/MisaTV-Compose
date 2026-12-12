package com.misatv.compose.data

import kotlinx.serialization.Serializable

/**
 * 订阅「链接 → 自定义名」跨端同步（对齐上游 `services/sync/profile_name_sync.dart`）。
 *
 * 只同步名字，不同步订阅内容 / jar / 凭据：另一端没有这条链接对应的订阅时不会自动导入，
 * 只在下次导入同链接订阅时按 LWW 采用名字。冲突口径与收藏/片头片尾/历史 LWW 一致：
 * 比较毫秒时间戳，大的赢；自动生成的名字（无时间戳）不参与同步。
 */
object ProfileNameSync {
    @Serializable
    data class NameRecord(
        val url: String = "",       // 归一化后的链接键
        val name: String = "",
        val updatedAt: Long = 0L,
    )

    /** 订阅链接归一化：scheme/host 小写、去默认端口、保留 userinfo，与上游口径一致。 */
    fun normalizeProfileUrlKey(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return ""
        if (!Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(text)) return text
        val m = Regex("^(https?)://([^/]*)(.*)$", RegexOption.IGNORE_CASE).find(text) ?: return text
        val scheme = m.groupValues[1].lowercase()
        val authority = m.groupValues[2]
        val rest = m.groupValues[3]
        var userInfo = ""
        var hostPort = authority
        val at = authority.lastIndexOf('@')
        if (at >= 0) {
            userInfo = authority.substring(0, at + 1)
            hostPort = authority.substring(at + 1)
        }
        if (hostPort.isEmpty()) return text
        var host = hostPort
        var port = ""
        if (!hostPort.startsWith("[")) {
            val colon = hostPort.lastIndexOf(':')
            if (colon >= 0 && hostPort.substring(colon + 1).toIntOrNull() != null) {
                host = hostPort.substring(0, colon)
                port = hostPort.substring(colon)
            }
        }
        host = host.lowercase()
        if ((scheme == "http" && port == ":80") || (scheme == "https" && port == ":443")) port = ""
        return "$scheme://$userInfo$host$port$rest"
    }

    /** 把映射编码成 JSON（供备份 payload 携带）。 */
    fun encode(records: Map<String, NameRecord>): String {
        val list = records.values.take(500)
        return AppJson.encodeToString(
            kotlinx.serialization.builtins.ListSerializer(NameRecord.serializer()), list,
        )
    }

    /** 从 JSON 解析映射（防御上限 500 条）。 */
    fun decode(json: String): Map<String, NameRecord> {
        if (json.isBlank()) return emptyMap()
        return runCatching {
            val list = AppJson.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(NameRecord.serializer()), json,
            )
            list.take(500).associateBy { normalizeProfileUrlKey(it.url) }.filterKeys { it.isNotEmpty() }
        }.getOrDefault(emptyMap())
    }

    /**
     * 把远端映射按 LWW 合并进本地映射：同一 key 取 updatedAt 大的；返回合并结果与真正变更的条数。
     */
    fun mergeLocal(
        local: Map<String, NameRecord>,
        incoming: Map<String, NameRecord>,
    ): Pair<Map<String, NameRecord>, Int> {
        val out = local.toMutableMap()
        var changed = 0
        for ((key, record) in incoming) {
            if (key.isEmpty()) continue
            val cur = out[key]
            if (cur == null || record.updatedAt > cur.updatedAt) {
                out[key] = record.copy(url = key)
                changed++
            }
        }
        return out to changed
    }
}
