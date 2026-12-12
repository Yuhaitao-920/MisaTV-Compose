package com.misatv.compose.data

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * 磁力（BT）解析纯函数层（对齐上游 `services/torrent/magnet.dart`）。
 *
 * 只做与平台无关的纯逻辑：magnet URI 解析、infoHash 归一（40 hex / 32 base32 → 40 hex 小写）、
 * 公共 tracker 追加、种子内选片（扩展名白名单 + 集名线索打分）、容器可播判定、piece 位判定。
 * Android 端无桌面 aria2 子进程 / 本机 /bt 中继，故只把「解析 + 选片判定」做实，
 * 播放交给上层外部播放器接力；piece/bitfield 相关函数保留以完整对齐上游口径。
 */

/** 可被内置播放器直接播的容器。 */
val webPlayableExts = setOf("mp4", "m4v", "webm")

/** 种子内视为「正片」的扩展名白名单。 */
val videoExts = setOf(
    "mp4", "m4v", "mkv", "avi", "mov", "wmv", "flv", "ts", "m2ts",
    "webm", "rmvb", "rm", "mpg", "mpeg", "vob", "3gp",
)

/** 兜底公共 tracker（仅在磁力自带之外追加缺失项）。 */
val publicTrackers = listOf(
    "udp://tracker.opentrackr.org:1337/announce",
    "udp://open.tracker.cl:1337/announce",
    "udp://tracker.openbittorrent.com:6969/announce",
    "udp://opentracker.i2p.rocks:6969/announce",
    "udp://explodie.org:6969/announce",
    "udp://tracker.torrent.eu.org:451/announce",
)

data class MagnetInfo(
    val raw: String,
    val infoHash: String,
    val displayName: String,
    val trackers: List<String>,
)

data class TorrentFile(
    val index: Int,
    val path: String,
    val length: Long,
    val offset: Long,
)

/** btih 归一：40 位 hex 或 32 位 base32 → 40 位小写 hex；非法返回 ''。 */
fun normalizeBtih(raw: String): String {
    val s = raw.trim()
    if (Regex("^[0-9a-fA-F]{40}$").matches(s)) return s.lowercase()
    if (Regex("^[A-Za-z2-7]{32}$").matches(s)) {
        val hex = base32ToHex(s.uppercase())
        return if (hex.length == 40) hex else ""
    }
    return ""
}

/** base32（RFC4648，无填充，A-Z2-7）→ hex（160 bit）。 */
private fun base32ToHex(b32: String): String {
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    val bits = StringBuilder()
    for (c in b32) {
        val value = alphabet.indexOf(c)
        if (value < 0) return ""
        bits.append(value.toString(2).padStart(5, '0'))
    }
    val all = bits.toString()
    val hex = StringBuilder()
    var i = 0
    while (i + 4 <= 160) {
        hex.append(all.substring(i, i + 4).toInt(2).toString(16))
        i += 4
    }
    return hex.toString()
}

private fun decode(value: String): String = runCatching {
    URLDecoder.decode(value, "UTF-8")
}.getOrDefault(value)

/** magnet URI 解析。非法（非 magnet / 缺 xt=urn:btih / infoHash 归一失败）→ null。 */
fun parseMagnet(uri: String): MagnetInfo? {
    val raw = uri.trim()
    if (!Regex("^magnet:\\?", RegexOption.IGNORE_CASE).containsMatchIn(raw)) return null
    val query = raw.substring(raw.indexOf('?') + 1)
    var infoHash = ""
    val trackers = mutableListOf<String>()
    var displayName = ""
    for (part in query.split('&')) {
        if (part.isEmpty()) continue
        val eq = part.indexOf('=')
        val key = (if (eq < 0) part else part.substring(0, eq)).lowercase()
        val value = if (eq < 0) "" else part.substring(eq + 1)
        when {
            key == "xt" && infoHash.isEmpty() -> {
                val decoded = decode(value)
                val m = Regex("^urn:btih:(.+)$", RegexOption.IGNORE_CASE).find(decoded)
                if (m != null) infoHash = normalizeBtih(m.groupValues[1])
            }
            key == "tr" -> {
                val tracker = decode(value).trim()
                if (tracker.isNotEmpty() && !trackers.contains(tracker)) trackers.add(tracker)
            }
            key == "dn" && displayName.isEmpty() -> displayName = decode(value).trim()
        }
    }
    if (infoHash.isEmpty()) return null
    return MagnetInfo(raw, infoHash, displayName, trackers)
}

/** 追加缺失的公共 tracker，返回新 URI（原样保留其它参数顺序）。 */
fun withTrackers(magnet: String, extra: List<String> = publicTrackers): String {
    val info = parseMagnet(magnet) ?: return magnet
    val add = extra.filter { it.isNotEmpty() && !info.trackers.contains(it) }
    if (add.isEmpty()) return magnet
    val sep = if (magnet.contains("?")) "&" else "?"
    return magnet + sep + add.joinToString("&") { "tr=${URLEncoder.encode(it, "UTF-8")}" }
}

/** 给 aria2 getFiles 结果补 torrent 内偏移（按条目顺序累加，padding 文件同样占位）。 */
fun withTorrentOffsets(files: List<Triple<Int, String, Long>>): List<TorrentFile> {
    var offset = 0L
    val out = mutableListOf<TorrentFile>()
    for (f in files) {
        out.add(TorrentFile(f.first, f.second, f.third, offset))
        offset += f.third
    }
    return out
}

/** 文件名（含路径）→ 小写扩展名。 */
fun extOf(name: String): String {
    val base = name.split(Regex("[\\\\/]")).last()
    val dot = base.lastIndexOf('.')
    if (dot <= 0 || dot == base.length - 1) return ""
    return base.substring(dot + 1).lowercase()
}

fun isVideoFile(name: String): Boolean = videoExts.contains(extOf(name))

/** 文件名归一（去扩展名→小写→只留字母数字 CJK）。 */
fun stemKey(name: String): String {
    val base = name.split(Regex("[\\\\/]")).last()
    val ext = extOf(base)
    val noExt = if (ext.isEmpty()) base else base.substring(0, base.length - ext.length - 1)
    return noExt.lowercase().replace(Regex("[^0-9a-z\\u4e00-\\u9fff]+"), "")
}

/** 选片：优先集名线索（互含），其次体积最大的正片；无正片 → null。 */
fun pickVideoFile(files: List<TorrentFile>, preferName: String = ""): TorrentFile? {
    val videos = files.filter { isVideoFile(it.path) && it.length > 0 }
    if (videos.isEmpty()) return null
    val hint = stemKey(preferName)
    if (hint.isNotEmpty()) {
        for (f in videos) {
            val key = stemKey(f.path)
            if (key.isNotEmpty() && (key.contains(hint) || hint.contains(key))) return f
        }
    }
    return videos.maxByOrNull { it.length }
}

/** 该文件能否被内置播放器直连播；null=可播，否则返回人话原因。 */
fun webPlayBlockReason(name: String): String? {
    val ext = extOf(name)
    if (!webPlayableExts.contains(ext)) {
        return "${if (ext.isEmpty()) "未知" else ext.uppercase()} 容器内置播放器不支持"
    }
    val base = name.split(Regex("[\\\\/]")).last()
    if (Regex("(^|[^a-z0-9])(hevc|x265|h\\.?265)([^a-z0-9]|$)", RegexOption.IGNORE_CASE).containsMatchIn(base)) {
        return "HEVC（H.265）编码内置播放器多数环境不支持"
    }
    return null
}

fun magnetKey(magnet: String): String = parseMagnet(magnet)?.infoHash ?: ""

/** piece 是否已下载（hex 串第 i>>2 字符、自高位起第 i&3 位；MSB-first）。越界按未下载。 */
fun isPieceSet(hex: String, piece: Int): Boolean {
    if (piece < 0) return false
    val index = piece shr 2
    if (index >= hex.length) return false
    val nibble = hex[index].digitToIntOrNull(16) ?: return false
    return ((nibble shr (3 - (piece and 3))) and 1) == 1
}

/** [first, last] 闭区间内 piece 是否全部已下载。 */
fun isPieceRangeSet(hex: String, first: Int, last: Int): Boolean {
    if (last < first) return true
    for (i in first..last) if (!isPieceSet(hex, i)) return false
    return true
}

/** 文件内字节区间 [start,end] 落在哪些 torrent piece 上。 */
fun piecesForByteRange(fileOffset: Long, pieceLength: Long, start: Long, end: Long): Pair<Long, Long> {
    if (pieceLength <= 0) return 0L to 0L
    val absStart = fileOffset + (if (start < 0) 0 else start)
    val absEnd = fileOffset + (if (end < 0) 0 else end)
    return absStart / pieceLength to absEnd / pieceLength
}
