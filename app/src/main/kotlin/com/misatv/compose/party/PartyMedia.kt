package com.misatv.compose.party

import android.util.Base64
import com.misatv.compose.data.AppJson
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 对齐上游 lib/services/party/party_media.dart：一起看里随房间分发的「本集可播地址」。
 *
 * 房间只同步进度时，没有订阅的观众没法跟房主看同一部片。房主已取到可播地址，
 * 把它编码后经聊天分片发给观众，观众即可直接播。
 *
 * 传输通道：Syncplay 的 Chat 单条实测被截断到 150 字符，故按片发送；每条完整消息
 * 形如 `@misa:m:1/4:<分片>`。载荷用 base64url（去填充）。
 *
 * 能播与不能播（产品事实）：公开直链 / 部分需 Referer 的源能播；网盘直链绑定房主
 * 登录态且很快失效，不能分发。发出的 headers 一律经 [sanitizeHeaders] 去掉 Cookie
 * 一类登录凭据，宁可观众播不了也不泄露房主登录态。
 */
data class PartyMedia(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val title: String = "",
    val episodeName: String = "",
    val flag: String = "",
    val positionMs: Long = 0,
) {
    fun toJsonObject(): JsonObject = buildJsonObject {
        put("u", url)
        if (headers.isNotEmpty()) put("h", headers.toJsonObject())
        if (title.isNotEmpty()) put("t", title)
        if (episodeName.isNotEmpty()) put("e", episodeName)
        if (flag.isNotEmpty()) put("f", flag)
        if (positionMs > 0) put("p", positionMs)
    }

    /** 不带前缀的 base64url 载荷。 */
    fun encodePayload(): String? {
        if (url.isBlank()) return null
        // JsonObject.toString() 输出合法紧凑 JSON，避免依赖具体序列化版本的 serializer() API。
        val text = toJsonObject().toString()
        val bytes = text.toByteArray(Charsets.UTF_8)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP)
            .replace("=", "")
    }

    companion object {
        const val CHAT_PREFIX = "@misa:"
        const val CHUNK_COMMAND = "m:"
        const val CHAT_MESSAGE_LIMIT = 150
        const val PAYLOAD_LIMIT = 8000

        fun fromJsonObject(obj: JsonObject): PartyMedia? {
            val url = (obj["u"] as? JsonPrimitive)?.content.orEmpty()
            if (url.isBlank()) return null
            val rawHeaders = obj["h"] as? JsonObject
            val headers = rawHeaders?.entries?.associate { (k, v) ->
                k to ((v as? JsonPrimitive)?.content ?: v.toString().trim('"'))
            }.orEmpty()
            fun str(key: String) = (obj[key] as? JsonPrimitive)?.content.orEmpty()
            val pos = (obj["p"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L
            return PartyMedia(
                url = url,
                headers = headers,
                title = str("t"),
                episodeName = str("e"),
                flag = str("f"),
                positionMs = pos,
            )
        }

        fun decodePayload(payload: String): PartyMedia? {
            if (payload.isBlank()) return null
            return runCatching {
                val padded = payload.padEnd((payload.length + 3) / 4 * 4, '=')
                val bytes = Base64.decode(padded, Base64.URL_SAFE or Base64.NO_WRAP)
                val obj = AppJson.parseToJsonElement(String(bytes, Charsets.UTF_8)) as? JsonObject
                    ?: return null
                fromJsonObject(obj)
            }.getOrNull()
        }

        /** 去掉 Cookie 一类不该外发的头（公网房间，比局域网流转更严）。 */
        fun sanitizeHeaders(raw: Map<String, String>): Map<String, String> {
            val blocked = setOf("cookie", "authorization", "proxy-authorization", "set-cookie")
            return raw.filterKeys { it.lowercase() !in blocked }
        }

        /** 把地址切成聊天控制消息（含 `@misa:` 前缀），超长返回空表（回落手动粘贴）。 */
        fun buildCommands(media: PartyMedia, maxMessageLength: Int = CHAT_MESSAGE_LIMIT): List<String> {
            val payload = media.encodePayload() ?: return emptyList()
            if (payload.length > PAYLOAD_LIMIT) return emptyList()
            var digits = 1
            var chunkSize = 0
            var total = 0
            repeat(4) {
                chunkSize = maxMessageLength - CHAT_PREFIX.length - CHUNK_COMMAND.length - digits * 2 - 2
                if (chunkSize <= 0) return emptyList()
                total = (payload.length + chunkSize - 1) / chunkSize
                val nextDigits = "$total".length
                if (nextDigits != digits) digits = nextDigits
            }
            if (chunkSize <= 0 || total < 1) return emptyList()
            return (0 until total).map { i ->
                val start = i * chunkSize
                val end = minOf(start + chunkSize, payload.length)
                "$CHAT_PREFIX$CHUNK_COMMAND${i + 1}/$total:${payload.substring(start, end)}"
            }
        }
    }
}

/** 地址分片重组器：收齐一整轮后解出 [PartyMedia]，否则返回 null。 */
class PartyMediaAssembler {
    private var total = 0
    private val chunks = mutableMapOf<Int, String>()

    /** 收下一条分片；收齐返回解出的媒体。非本协议消息返回 null。 */
    fun accept(message: String): PartyMedia? {
        if (!message.startsWith(PartyMedia.CHAT_PREFIX)) return null
        val rest = message.substring(PartyMedia.CHAT_PREFIX.length)
        if (!rest.startsWith(PartyMedia.CHUNK_COMMAND)) return null
        val body = rest.substring(PartyMedia.CHUNK_COMMAND.length)
        val sep = body.indexOf(':')
        if (sep <= 0) return null
        val head = body.substring(0, sep)
        val slash = head.indexOf('/')
        if (slash <= 0) return null
        val index = head.substring(0, slash).toIntOrNull() ?: return null
        val count = head.substring(slash + 1).toIntOrNull() ?: return null
        val data = body.substring(sep + 1)
        if (index < 1 || count < 1 || index > count || data.isEmpty()) return null
        // 新一轮广播（总数变了，或又从第 1 片开始）：丢弃上一轮残留。
        if (count != total || (index == 1 && chunks.isNotEmpty())) {
            total = count
            chunks.clear()
        }
        chunks[index] = data
        if (chunks.size != total) return null
        val joined = (1..total).joinToString("") { chunks[it].orEmpty() }
        reset()
        return PartyMedia.decodePayload(joined)
    }

    fun reset() {
        total = 0
        chunks.clear()
    }
}

private fun Map<String, String>.toJsonObject(): JsonObject =
    JsonObject(this.mapValues { JsonPrimitive(it.value) as JsonElement })
