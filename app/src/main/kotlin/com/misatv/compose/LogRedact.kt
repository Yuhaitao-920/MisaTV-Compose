package com.misatv.compose

import java.net.URI

/**
 * 日志脱敏（对齐上游 `core/logging/log_redact.dart`）。
 *
 * 网盘直链、m3u8、解析接口的 query 里常带 token / auth_key / Cookie，
 * 原样落盘会把登录态写进日志；用户经常导出/分享运行日志排查问题，
 * 这些凭据不该外传。这里只保留 URL 的协议/主机/路径与 query **键名**，值打码。
 */
object LogRedact {
    /** 只保留 URL 的协议 / 主机 / 端口 / 路径与 query 键名，不写值。 */
    fun redactUrl(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return ""
        if (!Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(text)) return shorten(text, 240)
        return runCatching {
            val u = URI(text)
            val port = if (u.port >= 0) ":${u.port}" else ""
            val keys = u.rawQuery?.split('&')?.mapNotNull { part ->
                val eq = part.indexOf('=')
                val key = if (eq < 0) part else part.substring(0, eq)
                key.ifEmpty { null }
            }.orEmpty()
            val query = if (keys.isEmpty()) "" else "?<${keys.joinToString(",")}>"
            "${u.scheme}://${u.host}$port${u.path}$query"
        }.getOrDefault(shorten(text, 240))
    }

    /** 把文本里 URL 的 query 值打码，只留键名。 */
    fun redactQueryValues(text: String): String =
        text.replace(Regex("([?&][A-Za-z0-9_.\\-]+=)[^&\\s)\"\\]]+")) {
            "${it.groupValues[1]}<hidden>"
        }

    /** 截断过长文本（堆栈 / 蜘蛛返回原文）。 */
    fun shorten(text: String, max: Int = 400): String {
        val v = text.trim()
        return if (v.length <= max) v else "${v.take(max)}…"
    }

    /** 只保留异常类型 + 首行信息，并把 query 值打码。 */
    fun errorBrief(error: Throwable?): String {
        if (error == null) return ""
        val text = redactQueryValues((error.message ?: "").replace('\n', ' ').trim())
        val brief = shorten(text, 300)
        return error.javaClass.name + if (brief.isEmpty()) "" else ": $brief"
    }
}
