package com.misatv.compose.data

import android.util.Base64
import com.misatv.compose.RuntimeLog
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPInputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * TVBox 订阅配置解析增强（逐函数对齐上游 services/config_parser.dart 的可移植核心）。
 *
 * 现实订阅不总是裸 JSON：潇洒系返回 hex(`$#key#$`+AES-CBC 密文+13 字节 IV)，
 * 饭太硬把 JSON base64 追加在图片末尾，还有整段 base64/带 BOM/前后垃圾字符。
 * 本地此前直接 parseToJsonElement(text)，这类订阅一律导入失败。
 *
 * 本模块只做「解码成可解析 JSON 文本 + 相对路径转绝对 + 多仓识别 + 导入报告」，
 * 不替换本地现有的 sites 解析（parseSite），保持向后兼容。
 */
object ConfigParser {
    private const val TAG = "ConfigParser"

    /** 导入结果报告（对齐上游 ImportReport）。 */
    data class ImportReport(
        val total: Int = 0,
        val ok: Int = 0,
        val skipped: Int = 0,
        val degraded: Int = 0,
        val warnings: List<String> = emptyList(),
    )

    private fun hexVal(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    private fun hexBytes(hex: String): ByteArray? {
        if (hex.length % 2 != 0) return null
        val out = ByteArray(hex.length / 2)
        var i = 0
        while (i < out.size) {
            val hi = hexVal(hex[i * 2]); val lo = hexVal(hex[i * 2 + 1])
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
            i++
        }
        return out
    }

    /** 整段 base64（含 URL-safe）包着的 JSON，能解出就返回明文，否则原样。 */
    fun decodeBase64Payload(body: String): String {
        val trimmed = body.trim()
        if (trimmed.isEmpty() || trimmed.contains('{') || trimmed.contains('[')) return body
        val compact = trimmed.replace(Regex("\\s+"), "")
        if (compact.length < 24 || compact.length % 4 == 1) return body
        if (!Regex("^[A-Za-z0-9+/_=-]+$").matches(compact)) return body
        val padded = compact.replace('-', '+').replace('_', '/')
            .let { if (it.length % 4 == 0) it else it.padEnd(it.length + (4 - it.length % 4), '=') }
        return try {
            val decoded = String(Base64.decode(padded, Base64.DEFAULT), StandardCharsets.UTF_8).trim()
            if (decoded.contains('{') || decoded.contains('[')) decoded else body
        } catch (_: Throwable) {
            body
        }
    }

    /** base64 追加在图片末尾（JPEG + 17KB base64）：从尾部找能解出 sites/urls 的连续段。 */
    private fun decodeEmbeddedBase64Payload(body: String): String {
        if (body.isEmpty()) return body
        val matches = Regex("[A-Za-z0-9+/=]{64,}").findAll(body).toList()
        for (m in matches.asReversed()) {
            var text = m.value
            while (text.length % 4 != 0 && text.isNotEmpty()) text = text.dropLast(1)
            val decoded = try {
                String(Base64.decode(text, Base64.DEFAULT), StandardCharsets.UTF_8)
            } catch (_: Throwable) { continue }
            if (decoded.contains('{') && (decoded.contains("\"sites\"") || decoded.contains("\"urls\""))) {
                return decoded
            }
        }
        return body
    }

    /** 潇洒系 wire format：hex(`$#key#$`+AES-CBC/PKCS7 密文+13 字节 IV)，key/IV 右补 '0' 到 16 字节。 */
    private fun decodeCbcPayload(body: String): String {
        val compact = body.trim().replace(Regex("\\s+"), "")
        if (compact.length < 64 || compact.length % 2 != 0) return body
        if (!Regex("^[0-9a-fA-F]+$").matches(compact)) return body
        val bytes = hexBytes(compact) ?: return body
        if (bytes.size < 42 || bytes[0] != 0x24.toByte() || bytes[1] != 0x23.toByte()) return body // "$#"
        var sep = -1
        var i = 2
        while (i + 1 < bytes.size) {
            if (bytes[i] == 0x23.toByte() && bytes[i + 1] == 0x24.toByte()) { sep = i; break } // "#$"
            i++
        }
        if (sep < 0) return body
        val keyBytes = bytes.copyOfRange(2, sep)
        val payload = bytes.copyOfRange(sep + 2, bytes.size)
        if (keyBytes.isEmpty() || keyBytes.size > 16) return body
        if (keyBytes.any { it < 0x21 || it > 0x7e }) return body
        if (payload.size < 16 + 13) return body
        val cipherBytes = payload.copyOfRange(0, payload.size - 13)
        val ivBytes = payload.copyOfRange(payload.size - 13, payload.size)
        if (cipherBytes.isEmpty() || cipherBytes.size % 16 != 0) return body
        return try {
            val key = ByteArray(16) { 0x30.toByte() }.also { keyBytes.copyInto(it) }
            val iv = ByteArray(16) { 0x30.toByte() }.also { ivBytes.copyInto(it) }
            val cipher = Cipher.getInstance("AES/CBC/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            val out = cipher.doFinal(cipherBytes)
            if (out.isEmpty()) return body
            val pad = out.last().toInt() and 0xff
            if (pad < 1 || pad > 16 || pad > out.size) return body
            if ((out.size - pad until out.size).any { (out[it].toInt() and 0xff) != pad }) return body
            val text = String(out.copyOfRange(0, out.size - pad), StandardCharsets.UTF_8).trim()
            if (text.startsWith('{') || text.startsWith('[')) text else body
        } catch (_: Throwable) {
            body
        }
    }

    /** 订阅载体统一解码入口：内嵌 base64 → CBC → 整段 base64。 */
    fun decodePayload(body: String): String {
        val embedded = decodeEmbeddedBase64Payload(body)
        if (embedded !== body) return embedded
        val cbc = decodeCbcPayload(body)
        if (cbc !== body) return cbc
        return decodeBase64Payload(body)
    }

    /** 取最外层 JSON 对象/数组片段，丢掉前后 HTML/垃圾字符。 */
    fun trimJsonObject(text: String): String {
        val startObj = text.indexOf('{'); val startArr = text.indexOf('[')
        val start = when {
            startObj < 0 -> startArr
            startArr < 0 -> startObj
            else -> minOf(startObj, startArr)
        }
        if (start < 0) return ""
        val open = text[start]
        val close = if (open == '{') '}' else ']'
        var depth = 0; var inStr = false; var esc = false
        for (i in start until text.length) {
            val c = text[i]
            if (inStr) {
                if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false
                continue
            }
            when (c) {
                '"' -> inStr = true
                open -> depth++
                close -> { depth--; if (depth == 0) return text.substring(start, i + 1) }
            }
        }
        return ""
    }

    /** 把订阅里的相对路径按订阅地址解析成绝对地址（ext 里 "./x" / "../x" / "$$$./x"）。 */
    fun fixContentPath(content: String, baseUrl: String): String {
        if (baseUrl.isBlank() || !Regex("^https?://", RegexOption.IGNORE_CASE).matches(baseUrl)) return content
        val dir = baseUrl.substring(0, baseUrl.lastIndexOf('/') + 1)
        if (dir.isEmpty()) return content
        fun resolve(rel: String) = try { URI.create(dir).resolve(rel).toString() } catch (_: Throwable) { dir }
        val dot = resolve("./"); val dotDot = resolve("../"); val sep = "\$\$\$"
        return content
            .replace("\"./", "\"$dot").replace("\"../", "\"$dotDot")
            .replace("'./", "'$dot").replace("'../", "'$dotDot")
            .replace("${sep}./", "$sep$dot").replace("${sep}../", "$sep$dotDot")
    }

    /** gzip 解压（部分订阅返回 gzip body 但被当文本读）。 */
    fun gunzipIfNeeded(bytes: ByteArray): String = try {
        GZIPInputStream(bytes.inputStream()).use { it.readBytes() }.let { String(it, StandardCharsets.UTF_8) }
    } catch (_: Throwable) {
        String(bytes, StandardCharsets.UTF_8)
    }

    /** 组装导入报告：ok / skipped（已删墓碑或无效）/ degraded。 */
    fun buildReport(total: Int, ok: Int, skipped: Int, warnings: List<String> = emptyList()): ImportReport =
        ImportReport(total, ok, skipped, (total - ok - skipped).coerceAtLeast(0), warnings)
}
