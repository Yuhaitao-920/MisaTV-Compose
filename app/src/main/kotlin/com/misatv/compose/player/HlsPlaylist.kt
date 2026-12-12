package com.misatv.compose.player

import java.net.URI

/**
 * HLS 清单解析（逐函数移植上游 `services/download/hls_playlist.dart`，纯逻辑）。
 * 只解析下载所需的最小信息：码率选择、分片地址、AES-128 密钥、初始化段、BYTERANGE。
 */
data class HlsByteRange(val length: Int, val offset: Int) {
    val value: String get() = "bytes=$offset-${offset + length - 1}"
}

data class HlsSegment(
    val url: String,
    val sequence: Int,
    val keyUri: String? = null,
    val ivHex: String? = null,
    val range: HlsByteRange? = null,
)

data class HlsPlaylist(
    val segments: List<HlsSegment>,
    val initUri: String? = null,
) {
    val hasInit: Boolean get() = !initUri.isNullOrEmpty()
}

fun isHlsMasterPlaylist(text: String): Boolean = text.contains("#EXT-X-STREAM-INF")

/** 选出码率最高的一档；没有主清单信息时返回 null。 */
fun pickHlsVariant(text: String, base: String): String? {
    var best: String? = null
    var bestBandwidth = -1
    val lines = text.replace("\r\n", "\n").split("\n")
    for (i in lines.indices) {
        val line = lines[i].trim()
        if (!line.startsWith("#EXT-X-STREAM-INF")) continue
        val bandwidth = hlsAttribute(line, "BANDWIDTH")?.toIntOrNull()
            ?: hlsAttribute(line, "AVERAGE-BANDWIDTH")?.toIntOrNull() ?: 0
        for (j in i + 1 until lines.size) {
            val uri = lines[j].trim()
            if (uri.isEmpty() || uri.startsWith("#")) continue
            if (bandwidth > bestBandwidth) {
                bestBandwidth = bandwidth
                best = resolveHlsUrl(base, uri)
            }
            break
        }
    }
    return best
}

/** 解析媒体清单。遇到不支持的加密方式（SAMPLE-AES 等）抛错，让上层提示"该线路不支持下载"。 */
fun parseHlsMediaPlaylist(text: String, base: String): HlsPlaylist {
    val segments = mutableListOf<HlsSegment>()
    var sequence = 0
    var keyUri: String? = null
    var ivHex: String? = null
    var initUri: String? = null
    var pendingRange: HlsByteRange? = null
    var nextRangeOffset = 0
    for (raw in text.replace("\r\n", "\n").split("\n")) {
        val line = raw.trim()
        if (line.isEmpty()) continue
        if (line.startsWith("#EXT-X-MEDIA-SEQUENCE:")) {
            sequence = line.substringAfter(':').trim().toIntOrNull() ?: sequence
            continue
        }
        if (line.startsWith("#EXT-X-KEY:")) {
            val method = (hlsAttribute(line, "METHOD") ?: "").uppercase()
            if (method.isEmpty() || method == "NONE") {
                keyUri = null; ivHex = null
            } else if (method == "AES-128") {
                val uri = hlsAttribute(line, "URI") ?: ""
                keyUri = if (uri.isEmpty()) null else resolveHlsUrl(base, uri)
                ivHex = hlsAttribute(line, "IV")
            } else {
                throw IllegalStateException("不支持的 HLS 加密方式：$method")
            }
            continue
        }
        if (line.startsWith("#EXT-X-MAP:")) {
            val uri = hlsAttribute(line, "URI") ?: ""
            if (uri.isNotEmpty()) initUri = resolveHlsUrl(base, uri)
            continue
        }
        if (line.startsWith("#EXT-X-BYTERANGE:")) {
            val spec = line.substringAfter(':').split("@")
            val length = spec.firstOrNull()?.trim()?.toIntOrNull() ?: 0
            val offset = if (spec.size > 1) spec[1].trim().toIntOrNull() else null
            if (length > 0) {
                pendingRange = HlsByteRange(length, offset ?: nextRangeOffset)
            }
            continue
        }
        if (line.startsWith("#")) continue
        segments.add(
            HlsSegment(
                url = resolveHlsUrl(base, line),
                sequence = sequence,
                keyUri = keyUri,
                ivHex = ivHex,
                range = pendingRange,
            )
        )
        if (pendingRange != null) {
            nextRangeOffset = pendingRange!!.offset + pendingRange!!.length
            pendingRange = null
        }
        sequence++
    }
    return HlsPlaylist(segments, initUri)
}

/** 读取 `#EXT-X-*` 属性（`NAME=value` 或 `NAME="value"`）。 */
fun hlsAttribute(line: String, name: String): String? {
    val re = Regex("(?:^|[:,])${Regex.escape(name)}=(\"[^\"]*\"|[^,]*)")
    val value = re.find(line)?.groupValues?.getOrNull(1)?.trim() ?: return null
    return if (value.length >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
        value.substring(1, value.length - 1)
    } else value
}

/** 相对地址 → 绝对地址。 */
fun resolveHlsUrl(base: String, ref: String): String {
    val value = ref.trim()
    if (value.isEmpty()) return value
    return runCatching { URI.create(base).resolve(value).toString() }.getOrDefault(value)
}
