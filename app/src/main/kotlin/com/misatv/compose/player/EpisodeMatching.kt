package com.misatv.compose.player

import com.misatv.compose.data.Episode
import kotlin.math.round

/**
 * 剧集智能匹配（对齐上游 services/matching/{text_key,episode_normalizer,title_matching}.dart
 * + services/player/auto_line_switch.dart）。
 *
 * 纯逻辑、无 IO：把各源五花八门的剧集标题解析成结构化集数信息，供「切线路按集名归一定位
 * 同一集」「跨源同集判断」「搜索标题相似度」使用。这里逐函数对齐上游正则与判定口径。
 */

// ── text_key.dart ────────────────────────────────────────────────────────────

/** 全角转半角（覆盖标题里最常见的全角区间）。 */
fun normalizeWidth(value: String): String {
    val sb = StringBuilder(value.length)
    for (ch in value) {
        sb.append(
            when {
                ch in '\uFF01'..'\uFF5E' -> (ch.code - 0xFEE0).toChar()
                ch == '\u3000' -> ' '
                else -> ch
            }
        )
    }
    return sb.toString()
}

private val RE_COMPACT = Regex("""[^\p{L}\p{N}]+""")

/** 紧凑键：小写并去掉所有非字母数字。 */
fun compactTitle(value: String): String =
    normalizeWidth(value).lowercase().replace(RE_COMPACT, "")

private val CHINESE_DIGITS = mapOf(
    '零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2, '兩' to 2,
    '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9,
)

/** 中文数字（一~九十九 / 一百二十三）→ 整数；无法识别返回 null。 */
fun parseChineseNumber(value: String): Int? {
    val text = value.trim()
    if (text.isEmpty()) return null
    if (text.matches(Regex("""^\d+$"""))) return text.toIntOrNull()
    var total = 0
    var current = 0
    var matched = false
    for (ch in text) {
        val digit = CHINESE_DIGITS[ch]
        if (digit != null) {
            current = digit
            matched = true
            continue
        }
        when (ch) {
            '十' -> { total += (if (current == 0) 1 else current) * 10; current = 0; matched = true }
            '百' -> { total += (if (current == 0) 1 else current) * 100; current = 0; matched = true }
            else -> return null
        }
    }
    val result = total + current
    return if (matched && result > 0) result else null
}

// ── episode_normalizer.dart ──────────────────────────────────────────────────

data class EpisodeInfo(
    val raw: String,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeEnd: Int? = null,
    /** 综艺日期集：20240510。 */
    val dateOrdinal: String? = null,
    val isSpecial: Boolean = false,
    val cleanTitle: String = "",
)

private val RE_SPECIAL = Regex("""(?:^|[^\p{L}\p{N}])(?:SP|OVA|OAD|特别篇|番外篇?|彩蛋|花絮|前传)""", RegexOption.IGNORE_CASE)
private val RE_SPECIAL_NUMBER = Regex("""(?:SP|OVA|OAD|特别篇|番外篇?)\s*0*(\d{1,3})""", RegexOption.IGNORE_CASE)
private val RE_SEASON_CODE = Regex("""\bS(?:EASON)?\s*0*(\d{1,2})(?=[Ee\D]|$)""", RegexOption.IGNORE_CASE)
private val RE_SEASON_CN = Regex("""第\s*([0-9零〇一二三四五六七八九十百两兩]+)\s*[季部]""")
private val RE_DATE_SEPARATED = Regex("""(?:^|\D)((?:19|20)\d{2})[-.年/](1[0-2]|0?[1-9])[-.月/]([12]\d|3[01]|0?[1-9])[日号期\s]?""")
private val RE_DATE_COMPACT = Regex("""(?:^|\D)((?:19|20)\d{2})(0[1-9]|1[0-2])(0[1-9]|[12]\d|3[01])(?=\D|$)""")
private val RE_EPISODE_CODE = Regex("""\b(?:S\s*\d{1,2}\s*)?E(?:P)?\s*0*(\d{1,4})(?:\s*[-~+到至]\s*(?:E(?:P)?)?\s*0*(\d{1,4}))?\b""", RegexOption.IGNORE_CASE)
private val RE_EPISODE_CROSS = Regex("""(?:^|[^\p{L}\p{N}])0*(\d{1,2})\s*[xX]\s*0*(\d{1,4})(?=$|[^\p{L}\p{N}])""")
private val RE_EPISODE_CN = Regex("""第\s*([0-9零〇一二三四五六七八九十百两兩]+)\s*(?:[-~+到至连播]\s*(?:第)?\s*([0-9零〇一二三四五六七八九十百两兩]+)\s*)?[集话話期回](?:\s*[-~+到至连播]\s*(?:第)?\s*([0-9零〇一二三四五六七八九十百两兩]+)\s*[集话話期回]?)?""")
private val RE_EPISODE_UPDATE = Regex("""(?:更新至|更新到|已更新至|至)\s*0*(\d{1,4})\s*[集话話期]?""")
private val RE_EPISODE_RANGE = Regex("""(?:^|[^\p{L}\p{N}])0*(\d{1,4})\s*[-~+到至连播]\s*0*(\d{1,4})\s*(?:集|话|期)?(?=$|[^\p{L}\p{N}])""")
private val RE_EPISODE_STANDALONE = Regex("""(?:^|[^\p{L}\p{N}])0*(\d{1,4})\s*(?:集|话|期)?(?=$|[^\p{L}\p{N}])""")

private val NOISE_TAGS = listOf(
    Regex("""\[[^\]]*]"""), Regex("""\([^)]*\)"""),
    Regex("""【[^】]*】"""), Regex("""（[^）]*）"""),
)
private val NOISE_WORDS = listOf(
    Regex("""\b(?:2160p|1440p|1080p|1080i|720p|576p|480p|4k|8k|uhd|fhd|hd|sd)\b""", RegexOption.IGNORE_CASE),
    Regex("""\b(?:hdr10\+?|hdr|hlg|dolby[\s._-]*(?:vision)?|dovi|dv)\b""", RegexOption.IGNORE_CASE),
    Regex("""(?:4k|1080p|720p|超清|高清|标清|蓝光|原画|杜比视界|杜比音效)""", RegexOption.IGNORE_CASE),
    Regex("""\b(?:x264|h264|x265|h265|hevc|avc|av1|vc-1|vp9|10bit|8bit)\b""", RegexOption.IGNORE_CASE),
    Regex("""\b(?:dts(?:-hd)?|truehd|atmos|aac(?:\d\.\d)?|flac|ac3|ddp\+?|dd|mp3)\b""", RegexOption.IGNORE_CASE),
    Regex("""\b(?:web-?dl|web-?rip|bluray|blu-?ray|remux|bdrip|dvdrip|hdtv|tvrip|dvd)\b""", RegexOption.IGNORE_CASE),
    Regex("""(?:中英双字|中文字幕|国粤双语|双语字幕|官方双语|内嵌字幕|简繁中字|纯净版|抢先版|修复版|无删减版?|未删减版?|加长版|导演剪辑版|典藏版|重制版|正片|电影版|完结|全集|连播)""", RegexOption.IGNORE_CASE),
    Regex("""\.(?:mkv|mp4|ts|m2ts|avi|rmvb|flv|mov|wmv|webm)$""", RegexOption.IGNORE_CASE),
)

/** 把原始剧集标题解析成结构化信息。 */
fun normalizeEpisodeInfo(raw: String): EpisodeInfo {
    val text = normalizeWidth(raw).trim()
    if (text.isEmpty()) return EpisodeInfo(raw = "")
    var season: Int? = null
    var episode: Int? = null
    var episodeEnd: Int? = null
    var dateOrdinal: String? = null
    var isSpecial = false

    if (RE_SPECIAL.containsMatchIn(text)) {
        isSpecial = true
        val sp = RE_SPECIAL_NUMBER.find(text)
        if (sp != null) episode = sp.groupValues[1].toIntOrNull()
    }

    val seasonCode = RE_SEASON_CODE.find(text)
    if (seasonCode != null) {
        season = seasonCode.groupValues[1].toIntOrNull()
    } else {
        val seasonCn = RE_SEASON_CN.find(text)
        if (seasonCn != null) season = parseChineseNumber(seasonCn.groupValues[1])
    }

    val separatedDate = RE_DATE_SEPARATED.find(text)
    if (separatedDate != null) {
        val month = separatedDate.groupValues[2].padStart(2, '0')
        val day = separatedDate.groupValues[3].padStart(2, '0')
        dateOrdinal = "${separatedDate.groupValues[1]}$month$day"
    } else {
        val compactDate = RE_DATE_COMPACT.find(text)
        if (compactDate != null) {
            dateOrdinal = compactDate.groupValues[1] + compactDate.groupValues[2] + compactDate.groupValues[3]
        }
    }

    if (episode == null) {
        val code = RE_EPISODE_CODE.find(text)
        if (code != null) {
            episode = code.groupValues[1].toIntOrNull()
            if (code.groupValues[2].isNotEmpty()) episodeEnd = code.groupValues[2].toIntOrNull()
        }
    }
    if (episode == null) {
        val cross = RE_EPISODE_CROSS.find(text)
        if (cross != null) {
            season = cross.groupValues[1].toIntOrNull()
            episode = cross.groupValues[2].toIntOrNull()
        }
    }
    if (episode == null) {
        val cn = RE_EPISODE_CN.find(text)
        if (cn != null) {
            episode = parseChineseNumber(cn.groupValues[1])
            val end = cn.groupValues[2].ifEmpty { cn.groupValues[3] }
            if (end.isNotEmpty()) episodeEnd = parseChineseNumber(end)
        }
    }
    if (episode == null) {
        val update = RE_EPISODE_UPDATE.find(text)
        if (update != null) episode = update.groupValues[1].toIntOrNull()
    }
    // 日期集（综艺）本身已能标识集数，不再把日期里的数字当集号。
    if (episode == null && dateOrdinal == null) {
        val range = RE_EPISODE_RANGE.find(text)
        if (range != null) {
            episode = range.groupValues[1].toIntOrNull()
            episodeEnd = range.groupValues[2].toIntOrNull()
        }
    }
    if (episode == null && dateOrdinal == null) {
        val standalone = RE_EPISODE_STANDALONE.find(text)
        if (standalone != null) {
            val value = standalone.groupValues[1].toIntOrNull()
            val marked = Regex("""[集话期]""").containsMatchIn(standalone.value)
            // 未标注「集/话/期」的四位数按年份处理，避免 2024 被当成第 2024 集。
            if (value != null && (marked || value < 1900 || value > 2099)) episode = value
        }
    }

    var clean = text
    for (pattern in NOISE_TAGS) clean = clean.replace(pattern, " ")
    for (pattern in NOISE_WORDS) clean = clean.replace(pattern, " ")
    clean = clean
        .replace(Regex("""\bS\d{1,2}\s*E(?:P)?\d{1,4}\b""", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("""\bS(?:EASON)?\s*\d{1,2}(?![0-9A-Za-z])""", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("""第\s*[0-9零〇一二三四五六七八九十百两兩]+\s*[季部]"""), " ")
        .replace(Regex("""\bE(?:P)?\s*\d{1,4}(?:\s*[-~+到至]\s*(?:E(?:P)?)?\s*\d{1,4})?\b""", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("""\b\d{1,2}x\d{1,4}\b""", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("""第\s*[0-9零〇一二三四五六七八九十百两兩]+\s*(?:[-~+到至连播]\s*(?:第)?\s*[0-9零〇一二三四五六七八九十百两兩]+\s*)?[集话話期回](?:\s*[-~+到至连播]\s*(?:第)?\s*[0-9零〇一二三四五六七八九十百两兩]+\s*[集话話期回]?)?"""), " ")
        .replace(Regex("""(?:更新至|更新到|全)\s*\d{1,4}\s*[集话話期]?"""), " ")
        .replace(Regex("""\s+"""), " ")
        .replace(Regex("""\s*\.\s*"""), ".")
        .replace(Regex("""\.{2,}"""), ".")
        .replace(Regex("""^[\s.]+|[\s.]+$"""), "")
        .trim()

    return EpisodeInfo(
        raw = text, season = season, episode = episode, episodeEnd = episodeEnd,
        dateOrdinal = dateOrdinal, isSpecial = isSpecial, cleanTitle = clean,
    )
}

/** 判断两条剧集标题是否指向同一集。 */
fun matchEpisodes(target: String, candidate: String): Boolean {
    val a = normalizeEpisodeInfo(target)
    val b = normalizeEpisodeInfo(candidate)
    if (a.isSpecial != b.isSpecial) return false
    if (a.dateOrdinal != null && b.dateOrdinal != null) return a.dateOrdinal == b.dateOrdinal
    if (a.season != null && b.season != null && a.season != b.season) return false
    if (a.episode != null && b.episode != null) {
        if (a.episode == b.episode) return true
        if (a.episodeEnd != null && b.episode!! >= a.episode!! && b.episode!! <= a.episodeEnd!!) return true
        if (b.episodeEnd != null && a.episode!! >= b.episode!! && a.episode!! <= b.episodeEnd!!) return true
        return false
    }
    if (a.episode == null && b.episode == null) {
        val left = compactTitle(a.cleanTitle)
        val right = compactTitle(b.cleanTitle)
        return left.isNotEmpty() && left == right
    }
    return false
}

// ── title_matching.dart ──────────────────────────────────────────────────────

private val RE_HTML_TAG = Regex("""<[^>]*>""")
private val RE_QUOTED_TITLE = Regex("""《([^》]+)》""")
private val RE_METADATA_TAG = Regex("""[【\[（(]([^】\]）)]*)[】\]）)]""")
private val RE_METADATA_VALUE = Regex(
    """^(?:\d{4}|\d*[kp]|hd|hd中字|1080p|2160p|4k|国语|國語|粤语|粵語|日语|日語|英语|英語|中字|中英双字|简体|繁体|超清|高清|蓝光|藍光|完整版|全集|完结|完結|无删减|無刪減|独播|獨播|抢先|搶先|杜比|hdr|内嵌字幕|內嵌字幕|3d|动漫|动画|国漫|日漫|电视剧|电影|综艺|纪录片|tv|ova)(?:[\s+/·-].*)?$""",
    RegexOption.IGNORE_CASE,
)
private const val EPISODE_NUMBER = "[0-9零〇一二三四五六七八九十百两兩]+"
private val RE_EPISODE_SUFFIX = Regex(
    """(?:第\s*$EPISODE_NUMBER\s*[集话話回]|(?:剧集|劇集)?更新(?:至|到)?\s*$EPISODE_NUMBER|全\s*$EPISODE_NUMBER\s*[集话話]|[0-9]+\s*[-~～至]\s*[0-9]+\s*[集话話]?).*$""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
)
private val RE_EPISODE_CODE_SUFFIX = Regex("""(?:\bS\d{1,2}\s*E(?:P)?\d{1,4}\b|\bE(?:P)?\d{1,4}\b|\b\d{1,2}x\d{1,4}\b)\s*$""", RegexOption.IGNORE_CASE)
private val RE_RELEASE_NOISE = Regex("""\b(?:2160p|1440p|1080p|1080i|720p|576p|480p|4k|8k|uhd|hdr10\+?|hdr|hevc|x265|x264|av1|web-?dl|web-?rip|bluray|blu-?ray|remux|bdrip|hdtv)\b""", RegexOption.IGNORE_CASE)
private val RE_EPISODE_CODE_TM = Regex("""\bS\d{1,2}\s*E(?:P)?\d{1,4}\b|\bE(?:P)?\d{1,4}\b|\b\d{1,2}x\d{1,4}\b""", RegexOption.IGNORE_CASE)
private val RE_STATUS_SUFFIX = Regex("""(?:\s*(?:全\s*\d+\s*[集话話]|更新(?:至|到)\s*(?:第)?\s*\d+\s*[集话話]?|已?完结|已?完結|全集))\s*$""", RegexOption.IGNORE_CASE)

/** 搜索标题清洗：去掉分辨率/语言/年份等发布标签、更新状态与剧集后缀（保留季数标记）。 */
fun movieSearchTitle(value: String): String {
    var title = normalizeWidth(value).replace(RE_HTML_TAG, "").trim()
    val quoted = RE_QUOTED_TITLE.find(title)
    if (quoted != null) {
        val rest = title.substring(quoted.range.last + 1)
        if (RE_EPISODE_SUFFIX.containsMatchIn(rest)) title = quoted.groupValues[1]
    }
    title = title.replace(RE_METADATA_TAG) { m ->
        val inner = m.groupValues[1].trim()
        if (RE_METADATA_VALUE.containsMatchIn(inner)) " " else m.value
    }
    title = title.replace(RE_RELEASE_NOISE, " ")
        .replace(RE_EPISODE_CODE_TM, " ")
        .replace(RE_EPISODE_SUFFIX, " ")
        .replace(RE_EPISODE_CODE_SUFFIX, " ")
        .replace(Regex("""(?:全集|完整版|无删减|無刪減|在线观看|在線觀看|一口气看完|一口氣看完).*$"""), " ")
        .replace(Regex("""\s+"""), " ")
        .replace(Regex("""\s*\.\s*"""), ".")
        .replace(Regex("""\.{2,}"""), ".")
        .trim()
    title = title.replace(Regex("""^[\s《》「」『』:：-]+|[\s《》「」『』:：,，。._—-]+$"""), "").trim()
    return if (title.isEmpty()) value.trim() else title
}

/** 跨源去重键：清洗发布标签与状态，但保留具体集号（集号做前导零归一）。 */
fun searchDedupeKey(name: String, year: String = ""): String {
    var title = normalizeWidth(name).replace(RE_HTML_TAG, "").trim()
    title = title.replace(RE_METADATA_TAG) { m ->
        val inner = m.groupValues[1].trim()
        if (RE_METADATA_VALUE.containsMatchIn(inner)) " " else m.value
    }
    title = title.replace(RE_RELEASE_NOISE, " ")
        .replace(RE_STATUS_SUFFIX, " ")
        .replace(Regex("""第\s*0*(\d+)\s*([集话話期回])""")) { m -> "第${m.groupValues[1]}${m.groupValues[2]}" }
        .replace(Regex("""[Ss]\s*0*(\d{1,2})\s*[Ee]\s*0*(\d{1,4})""")) { m -> "S${m.groupValues[1]}E${m.groupValues[2]}" }
    val key = compactTitle(title)
    return "${if (key.isEmpty()) compactTitle(name) else key}|${year.trim()}"
}

/** Sørensen–Dice 系数：2-gram 多重集合相似度。 */
fun diceCoefficient(a: String, b: String): Double {
    if (a == b) return 1.0
    if (a.length < 2 || b.length < 2) return 0.0
    val bigrams = mutableMapOf<String, Int>()
    for (i in 0 until a.length - 1) {
        val gram = a.substring(i, i + 2)
        bigrams[gram] = (bigrams[gram] ?: 0) + 1
    }
    var intersection = 0
    for (i in 0 until b.length - 1) {
        val gram = b.substring(i, i + 2)
        val count = bigrams[gram] ?: 0
        if (count > 0) {
            bigrams[gram] = count - 1
            intersection++
        }
    }
    return 2.0 * intersection / ((a.length - 1) + (b.length - 1))
}

/** 标题相似度 0–100：完全一致 > 前缀 > 包含 > Dice 模糊；季数/续作冲突判 0。 */
fun searchTitleScore(query: String, candidate: String): Int {
    val title = movieSearchTitle(query)
    val queryKey = compactTitle(title)
    val rawSource = normalizeWidth(candidate)
    val raw = compactTitle(candidate)
    val clean = compactTitle(movieSearchTitle(candidate))
    if (queryKey.isEmpty() || raw.isEmpty()) return 0
    if (raw == queryKey) return 100

    val querySeason = seasonOf(title)
    val candidateSeason = seasonOf(rawSource)
    if (querySeason != null && candidateSeason != null && querySeason != candidateSeason) return 0

    if (Regex("""^[a-z]{1,3}$""").containsMatchIn(title.lowercase())) {
        val boundary = Regex("""(?:^|[^a-z])${Regex.escape(title.lowercase())}(?:$|[^a-z])""")
        if (!boundary.containsMatchIn(rawSource.lowercase())) return 0
    }

    val clip = Regex("""解说|解說|速看|预告|預告|片段|首播|第\s*[0-9零一二三四五六七八九十百]+\s*[集话話]""")
        .containsMatchIn(rawSource)
    val penalty = if (clip) 15 else 0

    if (!raw.contains(queryKey) && !clean.contains(queryKey)) {
        val digitEndA = Regex("""(?:^|\D)(\d+)$""").find(queryKey)?.groupValues?.get(1)
        val digitEndB = Regex("""(?:^|\D)(\d+)$""").find(clean)?.groupValues?.get(1)
        if (digitEndA != digitEndB && (digitEndA != null || digitEndB != null)) return 0
        val similarity = diceCoefficient(queryKey, clean)
        if (similarity >= 0.75) {
            val score = round(similarity * 70).toInt() - penalty
            return if (score > 0) score else 1
        }
        return 0
    }

    val base = if (clean == queryKey) 90 else if (raw.startsWith(queryKey)) 75 else 60
    val score = base - penalty
    return if (score > 0) score else 1
}

private fun seasonOf(value: String): Int? {
    val cn = Regex("""第\s*([0-9零〇一二三四五六七八九十百两兩]+)\s*[季部]""").find(value)
    if (cn != null) return parseChineseNumber(cn.groupValues[1])
    val en = Regex("""(?:^|[^a-z0-9])s(?:eason)?\s*0*(\d{1,2})(?![0-9])""", RegexOption.IGNORE_CASE).find(value)
    if (en != null) return en.groupValues[1].toIntOrNull()
    return null
}

// ── auto_line_switch.dart ────────────────────────────────────────────────────

private val RE_DATE_EP = Regex("""\d{4}[-/.年]\d{1,2}[-/.月]\d{1,2}""")
private val RE_STRIP_DATE = Regex("""[\s\-_:：·,，。!！?？【】\[\]()（）/\.年月日号]""")
private val RE_SE = Regex("""s\d+e(\d+)""")
private val RE_CN_EP = Regex("""第\s*(\d{1,4})\s*[集期话]""")
private val RE_SUFFIX_EP = Regex("""(\d{1,4})\s*[集期话]""")
private val RE_BARE_EP = Regex("""^[\s【\[(（]*(\d{1,4})[\s】\])）]*$""")
private val RE_STRIP_GENERIC = Regex("""[\s\-_:：·,，。!！?？【】\[\]()（）第集话期]""")

/** 集名归一：第16集 / 【16】 / S01E16 → n16；日期型综艺保留完整文本。 */
fun episodeSignature(raw: String): String {
    val text = raw.trim().lowercase()
    if (text.isEmpty()) return ""
    if (RE_DATE_EP.containsMatchIn(text)) return text.replace(RE_STRIP_DATE, "")
    val se = RE_SE.find(text)
    if (se != null) {
        val n = se.groupValues[1].toIntOrNull()
        if (n != null) return "n$n"
    }
    val cn = RE_CN_EP.find(text)
    if (cn != null) {
        val n = cn.groupValues[1].toIntOrNull()
        if (n != null) return "n$n"
    }
    val suffix = RE_SUFFIX_EP.find(text)
    if (suffix != null) {
        val n = suffix.groupValues[1].toIntOrNull()
        if (n != null) return "n$n"
    }
    val bare = RE_BARE_EP.find(text)
    if (bare != null) {
        val n = bare.groupValues[1].toIntOrNull() ?: 0
        if (n < 1900 || n > 2099) return "n$n"
    }
    return text.replace(RE_STRIP_GENERIC, "")
}

/**
 * 目标集在下一条线路里的下标：先按集名/集号匹配，再退回同下标。
 * 目标是明确的第 N 集但对方没有这一集时返回 -1，避免把 16 集误播成第 1 集。
 */
fun matchEpisodeIndex(episodes: List<Episode>, targetName: String, fallback: Int): Int {
    if (episodes.isEmpty()) return -1
    val target = episodeSignature(targetName)
    if (target.isNotEmpty()) {
        for (i in episodes.indices) {
            if (episodeSignature(episodes[i].name) == target) return i
        }
        if (target.startsWith("n")) return -1
    }
    if (fallback >= 0 && fallback < episodes.size) return fallback
    return 0
}

/** 当前线路之后的其它线路（循环一圈，不回头）。 */
fun nextLineCandidates(flags: List<String>, current: String): List<String> {
    if (flags.size <= 1) return emptyList()
    val start = flags.indexOf(current)
    if (start < 0) return flags.toList()
    val out = mutableListOf<String>()
    for (offset in 1 until flags.size) out.add(flags[(start + offset) % flags.size])
    return out
}

private val RE_TITLE_YEAR = Regex("""[（(\[【]\s*(19|20)\d{2}\s*[）)\]】]""")
private val RE_TITLE_STRIP = Regex("""[\s\-_:：·,，。!！?？]""")

/** 片名归一：去空白/标点与尾部年份，不去季数/集数后缀（避免跨季串源）。 */
fun titleSignature(raw: String): String =
    raw.lowercase().replace(RE_TITLE_YEAR, "").replace(RE_TITLE_STRIP, "")

// ── history_playlist.dart ────────────────────────────────────────────────────

/**
 * 在（可能已刷新的）详情剧集里定位正在续播的那一集，返回下标；找不到返回 null。
 *
 * 对齐上游 locateHistoryEpisode：优先按记忆的 url 精确匹配；否则按集名归一定位；
 * 集名是「正片/空」这类无集号标签时才允许退回 historyIndex（避免把第 N 集误播成第 1 集）。
 * 本地剧集是扁平列表，这里按线路 flag 分组后套用同样口径。
 *
 * @param allEpisodes 详情里的全部集（扁平，含 flag）
 * @param rememberedFlag 历史记录的线路（可空）
 * @param rememberedUrl 历史记录的集地址（可空）
 * @param rememberedName 历史记录的集名（可空）
 * @param historyIndex 历史记录的集下标（兜底用）
 */
fun locateHistoryEpisode(
    allEpisodes: List<Episode>,
    rememberedFlag: String,
    rememberedUrl: String,
    rememberedName: String,
    historyIndex: Int?,
): Int? {
    if (allEpisodes.isEmpty()) return null
    val normalizedFlag = rememberedFlag.ifBlank { "默认" }
    val flagGroups = allEpisodes.groupBy { it.flag.ifBlank { "默认" } }
    val original = flagGroups[normalizedFlag].orEmpty()
    val url = rememberedUrl.trim()

    if (original.isEmpty()) {
        if (url.isEmpty()) return null
        // 记忆的线路已不存在：全线路按 url 精确找，唯一命中才采用。
        var match: Int? = null
        for (ep in allEpisodes) {
            if (ep.url.trim() != url) continue
            if (match != null) return null
            match = allEpisodes.indexOf(ep)
        }
        return match
    }

    if (url.isNotEmpty()) {
        val byUrl = original.mapIndexedNotNull { i, ep -> if (ep.url.trim() == url) i else null }
        if (byUrl.size == 1) {
            val idx = original[byUrl[0]]
            return allEpisodes.indexOf(idx)
        }
    }
    val signature = episodeSignature(rememberedName)
    if (signature.isNotEmpty()) {
        val byName = original.mapIndexedNotNull { i, ep ->
            if (episodeSignature(ep.name) == signature) i else null
        }
        if (byName.size == 1) return allEpisodes.indexOf(original[byName[0]])
        if (byName.isNotEmpty()) return null
    }
    // 仅当集名无明确集号（空/正片）时才按历史 index 兜底。
    val allowsIndexFallback = signature.isEmpty() || signature == "正片"
    if (allowsIndexFallback && historyIndex != null &&
        historyIndex >= 0 && historyIndex < original.size
    ) {
        return allEpisodes.indexOf(original[historyIndex])
    }
    return null
}
