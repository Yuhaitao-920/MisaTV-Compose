package com.misatv.compose.subtitle

import java.nio.charset.Charset

/** 字幕正文解码 + SRT/VTT/ASS 解析 + 剧名归一化（对齐上游 subtitle_text.dart / normalize_query.dart）。 */
internal object SubtitleParser {
    private val hmsFull = Regex("(\\d+):(\\d{1,2}):(\\d{1,2})[,.](\\d{1,3})")
    private val hmsShort = Regex("(\\d{1,2}):(\\d{1,2})[,.](\\d{1,3})")
    private val assDialogue = Regex(
        """^Dialogue:\s*([^,]*),([^,]*),([^,]*),([^,]*),([^,]*),([^,]*),([^,]*),([^,]*),([^,]*),(.*)$""",
    )

    /** BOM → UTF-8 严格 → GBK 兜底。 */
    fun decode(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes.copyOfRange(3, bytes.size), Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            val units = StringBuilder()
            var i = 2
            while (i + 1 < bytes.size) {
                val code = (bytes[i].toInt() and 0xFF) or ((bytes[i + 1].toInt() and 0xFF) shl 8)
                units.append(code.toChar())
                i += 2
            }
            return units.toString()
        }
        val strict = runCatching {
            val decoder = Charsets.UTF_8.newDecoder()
            decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        }.getOrNull()
        if (strict != null) return strict
        val gbk = runCatching {
            Charset.forName("GBK").newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        }.getOrNull()
        return gbk ?: String(bytes, Charsets.UTF_8)
    }

    private fun hmsToSec(v: String): Double {
        hmsFull.find(v)?.let { m ->
            val ms = m.groupValues[4].padEnd(3, '0').take(3).toIntOrNull() ?: 0
            return m.groupValues[1].toInt() * 3600.0 + m.groupValues[2].toInt() * 60 + m.groupValues[3].toInt() + ms / 1000.0
        }
        hmsShort.find(v)?.let { m ->
            val ms = m.groupValues[3].padEnd(3, '0').take(3).toIntOrNull() ?: 0
            return m.groupValues[1].toInt() * 60.0 + m.groupValues[2].toInt() + ms / 1000.0
        }
        return Double.NaN
    }

    fun parseSrt(text: String): List<SubtitleCue> {
        val out = mutableListOf<SubtitleCue>()
        text.split(Regex("\\r?\\n\\s*\\r?\\n")).forEach { block ->
            val lines = block.split(Regex("\\r?\\n")).map { it.trim() }
            val timeIdx = lines.indexOfFirst { it.contains("-->") }
            if (timeIdx < 0) return@forEach
            val parts = lines[timeIdx].split("-->")
            val s = hmsToSec(parts.getOrNull(0) ?: "")
            val e = hmsToSec(parts.getOrNull(1) ?: "")
            if (!s.isFinite() || !e.isFinite() || s >= e) return@forEach
            val body = lines.drop(timeIdx + 1).joinToString("\n").trim()
            if (body.isNotEmpty()) out.add(SubtitleCue(s, e, body))
        }
        return out
    }

    fun parseVtt(text: String): List<SubtitleCue> {
        val out = mutableListOf<SubtitleCue>()
        val content = text.replaceFirst(Regex("^\\uFEFF?WEBVTT[^\\n]*(?:\\n|$)"), "")
        content.split(Regex("\\r?\\n\\s*\\r?\\n")).forEach { block ->
            val lines = block.split(Regex("\\r?\\n")).map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) return@forEach
            val head = lines.first().uppercase()
            if (head == "NOTE" || head == "STYLE" || head == "REGION" || head.startsWith("NOTE ")) return@forEach
            val timeIdx = lines.indexOfFirst { it.contains("-->") }
            if (timeIdx < 0) return@forEach
            val tl = lines[timeIdx].split("-->")
            val s = hmsToSec(tl[0].replaceFirst(Regex("^\\d+\\s+"), ""))
            val e = hmsToSec((tl.getOrNull(1) ?: "").trim().split(Regex("\\s+")).firstOrNull().orEmpty())
            if (!s.isFinite() || !e.isFinite() || s >= e) return@forEach
            val body = lines.drop(timeIdx + 1).joinToString("\n").trim()
            if (body.isNotEmpty()) out.add(SubtitleCue(s, e, body))
        }
        return out
    }

    fun parseAss(text: String): List<SubtitleCue> {
        val out = mutableListOf<SubtitleCue>()
        text.split(Regex("\\r?\\n")).forEach { line ->
            val m = assDialogue.find(line) ?: return@forEach
            val start = hmsToSec(m.groupValues[2])
            val end = hmsToSec(m.groupValues[3])
            if (!start.isFinite() || !end.isFinite() || start >= end) return@forEach
            val raw = m.groupValues[10]
                .replace(Regex("\\\\N", RegexOption.IGNORE_CASE), "\n")
                .replace(Regex("\\\\n", RegexOption.IGNORE_CASE), "\n")
                .replace(Regex("\\{[^}]*\\}"), "")
                .trim()
            if (raw.isNotEmpty()) out.add(SubtitleCue(start, end, raw))
        }
        return out
    }

    /** 按扩展名分派，0 cue 时按内容嗅探。 */
    fun parse(fileName: String, text: String): List<SubtitleCue> {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val byExt = when (ext) {
            "srt" -> parseSrt(text)
            "vtt" -> parseVtt(text)
            "ass", "ssa" -> parseAss(text)
            else -> emptyList()
        }
        if (byExt.isNotEmpty()) return byExt
        val head = text.take(3000)
        if (Regex("\\[Script Info\\]|(^|\\r?\\n)\\s*Dialogue:", RegexOption.IGNORE_CASE).containsMatchIn(head)) {
            val ass = parseAss(text)
            if (ass.isNotEmpty()) return ass
        }
        if (Regex("WEBVTT", RegexOption.IGNORE_CASE).containsMatchIn(text.take(200))) {
            val vtt = parseVtt(text)
            if (vtt.isNotEmpty()) return vtt
        }
        return parseSrt(text)
    }

    fun looksLikeSubtitle(text: String): Boolean {
        val head = text.take(2000)
        return head.contains("-->") ||
            Regex("Dialogue:", RegexOption.IGNORE_CASE).containsMatchIn(head) ||
            Regex("\\[Script Info\\]", RegexOption.IGNORE_CASE).containsMatchIn(head) ||
            Regex("WEBVTT", RegexOption.IGNORE_CASE).containsMatchIn(head)
    }

    fun extOf(name: String): String = name.substringAfterLast('.', "").lowercase()
        .let { if (it in setOf("srt", "ass", "ssa", "vtt", "sub", "txt")) it else "" }

    fun normText(s: String): String = s.lowercase().replace(Regex("[^0-9a-z\\u4e00-\\u9fff]+"), "")

    /** assrt 发布名里的集号：S01E03 → 3。 */
    fun epOf(name: String): String =
        Regex("[Ss]\\d{1,3}[Ee](\\d{1,4})").find(name)?.groupValues?.get(1)?.trimStart('0')
            ?: Regex("[Ee](\\d{1,4})").find(name)?.groupValues?.get(1)?.trimStart('0')
            ?: Regex("第\\s*(\\d{1,4})\\s*[集话]").find(name)?.groupValues?.get(1)?.trimStart('0')
            ?: ""
}

/** 剧名归一化（对齐上游 normalize_query.dart 的核心规则）。 */
internal object SubtitleNormalizer {
    private val blockRe = Regex("\\[[^\\]]*\\]|【[^】]*】")
    private val bracketRe = Regex("[（(]([^（()）]*)[)）]")
    private val noiseRe = Regex(
        "(1080[pPiI]?|2160[pPiI]?|720[pPiI]?|4k|web[-_.]?dl|web[-_.]?rip|bd[-_.]?(rip|720|1080)?|blu[-_.]?ray|remux|uhd|bdmv|hdtv|h\\.?264|x264|h\\.?265|x265|hevc|avc|10[-_.]?bit|8[-_.]?bit|hdr(10\\+?)?|dolby[-_.]?vision|dv|dts[-_.]?hd?|truehd|atmos|dd[+p]?|eac3|ac3|aac(2\\.?0)?|flac|opus|mkv|mp4b?|srt|ass|ssa|vtt|uniqp|yysubs|fnf|dmhy|简体|简体中文|繁体|繁体中文|中字|国语|粤语|双语|中英|国粤|英语|日语|韩语|[/_#].*)",
        RegexOption.IGNORE_CASE,
    )
    private val labelRe = Regex(
        "(臻彩|真彩|原画|高码率|臻享|蓝光|超清|高清|标清|抢鲜|抢先|杜比视界|杜比|视界|HDR10?\\+?|SDR|国语版|粤语版|中字版|未删减|完整版|加长版|修复版|修復版|国配|台配|国粤|英字|双语|中字)",
        RegexOption.IGNORE_CASE,
    )
    private val qualityRe = Regex(
        "(8k|4k|2160[pi]?|1080[pi]?|720[pi]?|576[pi]?|480[pi]?|web[-_.]?dl|web[-_.]?rip|blu[-_.]?ray|remux|bdrip|bdmv|hdtv|hdr10\\+?|hdr|sdr|dolby|x\\.?264|x\\.?265|h\\.?264|h\\.?265|hevc|avc|10bit|8bit|aac|ac3|eac3|ddp?|dts|truehd|atmos|flac|opus|60fps|50fps|hq|hd|fhd|uhd|sd)",
        RegexOption.IGNORE_CASE,
    )
    private val cjkRun = Regex("[\\u4e00-\\u9fff]{2,}")

    /** v136：集号提取前要抹掉的非集号数字（体积/分辨率/位深/声道/帧率 + 音频编码串）。 */
    private val nonEpisodeNumbers = Regex(
        "(\\d+(\\.\\d+)?\\s*[GgMm][Bb]|\\d{3,4}[pPiI]|\\d+\\s*[Bb]it|\\d+\\.\\d+|\\d+\\s*[Ff][Pp][Ss])|" +
            "(dts|truehd|atmos|dd\\+?|eac3|ac3|aac|flac|opus)[-_.a-z0-9]*",
        RegexOption.IGNORE_CASE,
    )

    fun normalizeTitle(name: String): String {
        var title = name.replace(blockRe, " ")
        title = title.split(Regex("[-—–]\\s*第\\s*\\d+\\s*[集话][^-—–]*")).firstOrNull().orEmpty()
        val dash = Regex("^(.*?)[-\\s]*(第\\s*\\d+\\s*[集话]).*$").find(title)
        if (dash != null) {
            title = dash.groupValues[1]
        } else {
            val epIdx = Regex("第\\s*\\d+\\s*[集话]").find(title)?.range?.first
            if (epIdx != null && epIdx > 0) title = title.substring(0, epIdx)
        }
        Regex("^(.*?)\\s*[-—–]\\s*([^-—–]{1,20})$").find(title.trim())?.let {
            if (it.groupValues[1].length >= 2) title = it.groupValues[1]
        }
        title = title.replace(bracketRe) { m ->
            val inner = m.groupValues[1].trim()
            if (inner.isEmpty()) return@replace " "
            val isTag = inner.matches(Regex("^\\d{1,4}$")) ||
                Regex("^(全\\s*)?\\d{1,4}\\s*[集话季]").containsMatchIn(inner) ||
                labelRe.containsMatchIn(inner) ||
                (qualityRe.containsMatchIn(inner) && inner.replace(qualityRe, "").replace(Regex("[\\s.\\-_,/+&]"), "").isEmpty())
            if (isTag) " " else m.value
        }
        title = title.replace(noiseRe, " ").replace(Regex("\\s{2,}"), " ").replace('.', ' ').trim()
        title = title.replace(Regex("(?<=[\\s\\-—–_])(?:19|20)\\d{2}(?=\\s|$)"), " ")
            .replace(Regex("[\\[【].*?[\\]】]"), " ").replace(labelRe, " ").replace(Regex("\\s{2,}"), " ").trim()
        if (!cjkRun.containsMatchIn(title)) {
            var best = ""
            blockRe.findAll(name).forEach { block ->
                cjkRun.findAll(block.value).forEach { r -> if (r.value.length > best.length) best = r.value }
            }
            if (best.isNotEmpty()) title = best
        }
        return title
    }

    fun extractEp(name: String): String {
        // 顺序有讲究：先 S01E10 再 E10，再中文「第N集」，最后括号里的「(第N集)」。
        val patterns = listOf(
            Regex("\\b[Ss](\\d{1,3})[Ee](\\d{1,3})\\b"),
            Regex("\\b[Ee](\\d{1,3})\\b"),
            Regex("第\\s*(\\d{1,3})\\s*[集话季](?:\\s*[-~]\\s*第?\\s*(\\d{1,3})\\s*[集话季])?"),
            Regex("[（(\\[]\\s*第?\\s*(\\d{1,3})\\s*[集话][）)\\] ]"),
        )
        for (re in patterns) {
            for (m in re.findAll(name)) {
                val raw = m.groupValues.getOrNull(2)?.takeIf { it.isNotEmpty() } ?: m.groupValues.getOrNull(1)
                if (!raw.isNullOrEmpty()) return raw.trimStart('0').ifEmpty { "0" }
            }
        }
        // v136：退化路径先抹掉体积/分辨率/声道/位深/帧率与音频编码串，
        // 否则 `[82.2GB]2160p…` 会取到 82、`DTS-HD.MA.5.1` 会取到 5。
        val cleaned = name.replace(blockRe, " ").replace(nonEpisodeNumbers, " ")
        return Regex("(?<![0-9A-Za-z])(\\d{1,3})(?![0-9])").find(cleaned)?.groupValues?.get(1)?.trimStart('0')?.ifEmpty { "0" } ?: ""
    }

    fun titleVariants(title: String): List<String> {
        val t = title.trim()
        if (t.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        out.add(t)
        val noSpace = t.replace(Regex("\\s+"), "").replace(Regex("[·/]"), "")
        if (noSpace.isNotEmpty() && noSpace != t) out.add(noSpace)
        val parts = t.split(Regex("\\s+"))
        if (parts.size > 1 && parts.last().length > 1) {
            val joined = parts.dropLast(1).joinToString(" ")
            if (joined.isNotEmpty()) out.add(joined)
        }
        Regex("^(.{2,}?)((?:19|20)\\d{2})$").find(t)?.let { m ->
            val base = m.groupValues[1].trim()
            if (base.isNotEmpty()) out.add(base)
        }
        return out.take(4).toList()
    }

    fun isJunkKeyword(keyword: String): Boolean {
        val k = keyword.trim()
        if (k.isEmpty()) return true
        if (Regex("[\\[\\]【】()（）]").containsMatchIn(k)) return true
        if (Regex("^[Ss]\\d{1,3}([Ee]\\d{1,3})?$").matches(k)) return true
        val stripped = k.replace(Regex("[Ss]\\d{1,3}[Ee]\\d{1,3}"), " ")
            .replace(Regex("\\b[Ee]\\d{1,3}\\b"), " ")
            .replace(qualityRe, " ")
            .replace(nonEpisodeNumbers, " ")
            .replace(labelRe, " ")
            .replace(Regex("[\\s._\\-·/&+,:;|]+"), " ").trim()
        if (stripped == k) return false
        return stripped.replace(Regex("[\\d\\s._\\-·/&+,:;|]+"), "").length < 2
    }

    /** v136：归一后的完整查询对象（对齐上游 normalizeSubtitleQuery）。 */
    data class NormalizedQuery(val title: String, val ep: String)

    fun normalizedQuery(name: String): NormalizedQuery = NormalizedQuery(normalizeTitle(name), extractEp(name))

    /** v136：拼成单个检索词「剧名 [集号]」（对齐上游 buildSearchQuery）。 */
    fun buildSearchQuery(name: String): String {
        val q = normalizedQuery(name)
        return (q.title + if (q.ep.isEmpty()) "" else " ${q.ep}").trim()
    }

    /** v136：取剧名副名（优先已知标题，否则从资源名按 -—–~ 截第一段）。 */
    fun animeTitleForQuery(resourceName: String, knownTitle: String? = null): String {
        val t = knownTitle?.trim().orEmpty()
        if (t.isNotEmpty()) return t
        val seg = resourceName.split(Regex("[-—–~]")).firstOrNull()?.trim().orEmpty()
        return if (seg.isNotEmpty()) seg else resourceName.trim()
    }
}
