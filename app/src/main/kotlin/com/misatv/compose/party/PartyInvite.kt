package com.misatv.compose.party

import android.util.Base64
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 对齐上游 lib/services/party/party_invite.dart：一起看邀请码。
 *
 * 格式：MISAPARTY1. + base64url(版本(1) + IV(16) + AES-256-CBC/PKCS7 密文 + HMAC-SHA256 前 12 字节)
 * 密钥随包分发，只防误改、不防逆向；房间本身无密码。
 */
object PartyInvite {
    private const val PREFIX = "MISAPARTY1."
    private const val VERSION = 1
    private const val IV_LEN = 16
    private const val TAG_LEN = 12
    private const val BLOCK = 16
    private const val MAX_ROOM = 64
    private const val MAX_ENDPOINT = 255

    private val encKey: ByteArray by lazy { sha256("kniephos.party.invite.v1.enc".toByteArray()) }
    private val macKey: ByteArray by lazy { "kniephos.party.invite.v1.mac".toByteArray() }
    private val json = Json { ignoreUnknownKeys = true }

    data class Invite(val endPoint: String, val room: String)

    fun create(endPoint: String, room: String): String {
        val server = endPoint.trim()
        val roomName = room.trim()
        if (server.isEmpty() || roomName.isEmpty()) return ""
        val payload = buildJsonObject { put("s", server); put("r", roomName) }.toString().toByteArray(Charsets.UTF_8)
        val iv = ByteArray(IV_LEN).also { java.security.SecureRandom().nextBytes(it) }
        // AES/CBC/PKCS5Padding 在 16 字节块下等价于 PKCS7，JCE 会自动补齐，不要再手动 pad。
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(encKey, "AES"), IvParameterSpec(iv))
        val encrypted = cipher.doFinal(payload)
        val body = ByteArray(1 + IV_LEN + encrypted.size)
        body[0] = VERSION.toByte()
        System.arraycopy(iv, 0, body, 1, IV_LEN)
        System.arraycopy(encrypted, 0, body, 1 + IV_LEN, encrypted.size)
        val tag = hmac(body).copyOfRange(0, TAG_LEN)
        val full = body + tag
        val b64 = Base64.encodeToString(full, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        return PREFIX + b64
    }

    fun parse(input: String): Invite? {
        var text = input.trim().replace(Regex("\\s+"), "")
        if (!text.startsWith(PREFIX)) return null
        text = text.substring(PREFIX.length)
        if (text.isEmpty()) return null
        val bytes = try {
            Base64.decode(text, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        } catch (_: Throwable) { return null }
        if (bytes.size < 1 + IV_LEN + BLOCK + TAG_LEN) return null
        if (bytes[0].toInt() != VERSION) return null
        val body = bytes.copyOfRange(0, bytes.size - TAG_LEN)
        val tag = bytes.copyOfRange(bytes.size - TAG_LEN, bytes.size)
        val expected = hmac(body)
        var matched = true
        for (i in 0 until TAG_LEN) if (tag[i] != expected[i]) matched = false
        if (!matched) return null
        val iv = bytes.copyOfRange(1, 1 + IV_LEN)
        val encrypted = bytes.copyOfRange(1 + IV_LEN, bytes.size - TAG_LEN)
        if (encrypted.isEmpty() || encrypted.size % BLOCK != 0) return null
        val plain = try {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(encKey, "AES"), IvParameterSpec(iv))
            cipher.doFinal(encrypted)
        } catch (_: Throwable) { return null }
        return try {
            val obj = json.parseToJsonElement(String(plain, Charsets.UTF_8)) as? kotlinx.serialization.json.JsonObject
                ?: return null
            val server = obj["s"]?.toString()?.trim('"') ?: return null
            val roomName = obj["r"]?.toString()?.trim('"') ?: return null
            if (roomName.isEmpty() || roomName.length > MAX_ROOM) return null
            if (server.length > MAX_ENDPOINT) return null
            if (parseEndpoint(server) == null) return null
            Invite(endPoint = server, room = roomName)
        } catch (_: Throwable) { null }
    }

    /** 解析 host:port；返回 host/port，非法返回 null。 */
    fun parseEndpoint(text: String): Pair<String, Int>? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val (host, portStr) = if (t.startsWith("[") && t.contains("]:")) {
            val close = t.indexOf(']')
            t.substring(1, close) to t.substring(close + 2)
        } else {
            val i = t.lastIndexOf(':')
            if (i <= 0) return null
            t.substring(0, i) to t.substring(i + 1)
        }
        val port = portStr.toIntOrNull() ?: return null
        if (host.isEmpty() || port !in 1..65535) return null
        return host to port
    }

    private fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)
    private fun hmac(data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(macKey, "HmacSHA256"))
        return mac.doFinal(data)
    }
}
