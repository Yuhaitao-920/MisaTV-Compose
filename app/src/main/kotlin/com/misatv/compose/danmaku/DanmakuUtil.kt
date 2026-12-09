package com.misatv.compose.danmaku

import java.util.Locale

/** 弹幕端点/关键词/集号匹配的纯函数（对齐上游 danmaku_endpoints.dart + danmaku_query.dart）。 */
internal object DanmakuUtil {
    private val schemeRe = Regex("^[a-z][a-z0-9+.\\-]*://", RegexOption.IGNORE_CASE)
    private val hostCharsRe = Regex("^[A-Za-z0-9.\\-:@\\[\\]%]+$")
    private val nonLetterNumber = Regex("[^\\p{L}\\p{N}]+")

    /** 地址归一：去空白/尾斜杠、无 scheme 补 https；非法地址返回空。 */
    fun normalizeEndpointBase(url: String): String {
        val s = url.trim()
        if (s.isEmpty()) return ""
        val withScheme = if (schemeRe.containsMatchIn(s)) s else "https://$s"
        val hostPart = withScheme.replaceFirst(schemeRe, "").split(Regex("[/?#]")).first()
        if (hostPart.isEmpty() || !hostCharsRe.matches(hostPart)) return ""
        val lower = withScheme.lowercase(Locale.ROOT)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return ""
        val host = withScheme.substringAfter("://").substringBefore("/").substringBefore("?").substringBefore("#")
        if (host.isEmpty()) return ""
        return withScheme.trimEnd('/')
    }

    fun endpointLabel(url: String): String {
        val base = normalizeEndpointBase(url)
        if (base.isEmpty()) return ""
        var host = base.substringAfter("://").substringBefore("/").substringBefore("?")
        if (host.startsWith("www.", ignoreCase = true)) host = host.removePrefix("www.")
        return host
    }

    fun joinApi(base: String, path: String): String = normalizeEndpointBase(base) + path

    fun isBuiltinEndpoint(url: String): Boolean {
        val n = normalizeEndpointBase(url)
        return n.isNotEmpty() && BUILTIN_DANMAKU_ENDPOINTS.any { normalizeEndpointBase(it.url) == n }
    }

    /** 解析自定义接口文本（一行一个，`名字@URL` 或 `URL`）；同地址去重。 */
    fun parseCustomEndpoints(text: String): List<DanmakuEndpoint> {
        val out = LinkedHashMap<String, DanmakuEndpoint>()
        text.split(Regex("\\r?\\n")).forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            val at = line.lastIndexOf('@')
            var name = ""
            var url = line
            if (at > 0) {
                val tail = line.substring(at + 1).trim()
                if (schemeRe.containsMatchIn(tail)) {
                    name = line.substring(0, at).trim()
                    url = tail
                }
            }
            val base = normalizeEndpointBase(url)
            if (base.isEmpty() || out.containsKey(base)) return@forEach
            out[base] = DanmakuEndpoint(name.ifBlank { endpointLabel(base) }, base, true)
        }
        return out.values.toList()
    }

    /** 合成新接口清单 = 内置项（保留开关状态）+ 自定义。 */
    fun mergeEndpoints(current: List<DanmakuEndpoint>, customText: String): List<DanmakuEndpoint> {
        val enabledOf = current.associate { normalizeEndpointBase(it.url) to it.enabled }
        val out = mutableListOf<DanmakuEndpoint>()
        BUILTIN_DANMAKU_ENDPOINTS.forEach { e ->
            val n = normalizeEndpointBase(e.url)
            if (n.isNotEmpty()) out.add(e.copy(url = n, enabled = enabledOf[n] ?: e.enabled))
        }
        val seen = out.map { it.url }.toHashSet()
        parseCustomEndpoints(customText).forEach { c ->
            if (seen.add(c.url)) out.add(c.copy(enabled = enabledOf[c.url] ?: true))
        }
        return out
    }

    fun customEndpointsText(current: List<DanmakuEndpoint>): String = current
        .filterNot { isBuiltinEndpoint(it.url) }
        .joinToString("\n") { "${it.name.ifBlank { endpointLabel(it.url) }}@${normalizeEndpointBase(it.url)}" }

    /** 全角转半角。 */
    fun fullToHalf(s: String): String {
        val sb = StringBuilder()
        s.forEach { c ->
            val code = c.code
            if (code in 0xFF01..0xFF5E) sb.append((code - 0xFEE0).toChar())
            else if (c == '\u3000') sb.append(' ')
            else sb.append(c)
        }
        return sb.toString()
    }

    /** 标题净化：全角转半角 + 小写 + 去所有非字母数字。 */
    fun cleanTitle(s: String): String = fullToHalf(s).lowercase(Locale.ROOT).replace(nonLetterNumber, "")

    /** 从剧名提取季号：第2季 / Season 2 / S01。 */
    fun seasonOf(name: String): Int? {
        val s = fullToHalf(name)
        Regex("(?:S|SEASON)\\s*0*(\\d{1,2})(?=[Ee\\D]|$)", RegexOption.IGNORE_CASE).find(s)?.let {
            return it.groupValues[1].toIntOrNull()?.takeIf { n -> n in 1..99 }
        }
        Regex("第\\s*([0-9零〇一二三四五六七八九十百两兩]+)\\s*[季部]").find(s)?.let {
            return parseChineseNumber(it.groupValues[1])
        }
        return null
    }

    fun seasonRank(title: String, season: Int?): Int {
        val t = seasonOf(title) ?: return 1
        if (season == null) return 1
        return if (t == season) 0 else 2
    }

    /** 中文数字解析（一二三...十百）。 */
    fun parseChineseNumber(raw: String): Int? {
        val s = raw.trim()
        s.toIntOrNull()?.let { return it }
        val digits = mapOf('零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2, '兩' to 2,
            '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)
        var total = 0
        var section = 0
        var number = 0
        var hasDigit = false
        for (ch in s) {
            if (ch == '十') {
                section += (if (number == 0) 1 else number) * 10
                number = 0
                hasDigit = true
            } else if (ch == '百') {
                section += (if (number == 0) 1 else number) * 100
                number = 0
                hasDigit = true
            } else {
                digits[ch]?.let { number = it; hasDigit = true }
            }
        }
        return if (hasDigit) (total + section + number).takeIf { it > 0 } else null
    }

    /** 弹幕关键词候选（去重、按原意优先，最多 6 个）。 */
    fun queryCandidates(raw: String): List<String> {
        if (raw.isEmpty()) return emptyList()
        val base = fullToHalf(raw).trim()
        val seen = LinkedHashSet<String>()
        val out = mutableListOf<String>()
        fun push(s: String) {
            val v = s.trim()
            if (v.length >= 2 && seen.add(v)) out.add(v)
        }
        push(base)
        val noEp = base.replace(Regex("\\s*(?:第)?\\d+[集话期章]\\s*$"), "")
            .replace(Regex("\\s*全\\d+[集话]\\s*$"), "")
            .replace(Regex("\\s*更新至\\s*\\d+\\s*$"), "").trim()
        push(noEp)
        val pureBase = base.replace(nonLetterNumber, "")
        val pureNoEp = noEp.replace(nonLetterNumber, "")
        push(pureNoEp)
        push(pureBase)
        fun segment(s: String): String {
            s.split(Regex("[-/~·:：|_]")).firstOrNull { it.trim().isNotEmpty() }?.let { return it.trim() }
            return s
        }
        push(segment(noEp))
        push(segment(base))
        return out.take(6)
    }

    /**
     * 从剧集标题里提集号（骨架：SxxExx / 第N集 / 更新至N / 1xN / 纯数字非年份）。
     * 上游 normalizeEpisodeInfo 的 Kotlin 精简版，够弹幕匹配用。
     */
    fun episodeNumberOf(title: String): Int? {
        val s = fullToHalf(title)
        Regex("(?:^|[^A-Za-z0-9])0*(\\d{1,4})\\s*[xX]\\s*0*(\\d{1,4})(?=$|[^A-Za-z0-9])").find(s)?.let {
            return it.groupValues[2].toIntOrNull()
        }
        Regex("\\b(?:S\\s*\\d{1,2}\\s*)?E(?:P)?\\s*0*(\\d{1,4})", RegexOption.IGNORE_CASE).find(s)?.let {
            return it.groupValues[1].toIntOrNull()
        }
        Regex("第\\s*([0-9零〇一二三四五六七八九十百两兩]+)\\s*(?:[-~+到至连播]\\s*(?:第)?\\s*([0-9零〇一二三四五六七八九十百两兩]+)\\s*)?[集话話期回]").find(s)?.let {
            return parseChineseNumber(it.groupValues[1])
        }
        Regex("(?:更新至|更新到|至)\\s*0*(\\d{1,4})\\s*[集话話期]?").find(s)?.let {
            return it.groupValues[1].toIntOrNull()
        }
        Regex("(?:^|[^A-Za-z0-9])0*(\\d{1,4})\\s*(?:集|话|期)?(?=$|[^A-Za-z0-9])").find(s)?.let {
            val n = it.groupValues[1].toIntOrNull() ?: return@let
            if (n in 1900..2099) return null
            return n
        }
        return null
    }

    fun candidateMatchesEp(c: DanmakuCandidate, targetEp: String): Boolean {
        val t = targetEp.replace(Regex("^0+"), "").trim()
        if (t.isEmpty()) return false
        val n = c.episodeNumber.trim().toIntOrNull() ?: episodeNumberOf(c.episodeTitle)
        if (n != null) return "$n" == t
        return episodeNumberOf(c.episodeTitle)?.toString() == t
    }

    /** 候选番剧排序+去重：同名优先、同季优先、集数多优先。 */
    fun rankAnimes(list: List<DanmakuAnime>, keyword: String, season: Int?): List<DanmakuAnime> {
        data class Ranked(val a: DanmakuAnime, val rank: Int, val seasonRank: Int, val count: Int, val idx: Int)
        val k = cleanTitle(keyword)
        val seen = HashSet<String>()
        val items = mutableListOf<Ranked>()
        list.forEachIndexed { idx, a ->
            val key = "${a.source}::${a.title}"
            if (!seen.add(key)) return@forEachIndexed
            val t = cleanTitle(a.title)
            val rank = if (k.isEmpty() || t.isEmpty()) 2 else if (t == k) 0 else if (t.contains(k) || k.contains(t)) 1 else 2
            items.add(Ranked(a, rank, seasonRank(a.title, season), a.episodeCount, idx))
        }
        items.sortWith(compareBy<Ranked> { it.rank }.thenBy { it.seasonRank }.thenByDescending {
            if (season != null) it.count else 0
        }.thenBy { it.idx })
        return items.map { it.a }
    }

    /** 展开剧集时来源多样性优先，取前 max 部。 */
    fun pickAnimesForExpand(list: List<DanmakuAnime>, max: Int): List<DanmakuAnime> {
        val out = mutableListOf<DanmakuAnime>()
        val used = HashSet<String>()
        fun take(a: DanmakuAnime) {
            if (out.size >= max) return
            val key = "${a.source}::${a.animeId}"
            if (used.add(key)) out.add(a)
        }
        list.forEach { if (out.size < max && out.none { x -> x.source == it.source }) take(it) }
        list.forEach { if (out.size < max) take(it) }
        return out
    }

    /** 候选显示排序：有集号的按集号升序在前。 */
    fun sortCandidatesByEp(list: List<DanmakuCandidate>): List<DanmakuCandidate> {
        val withEp = mutableListOf<Pair<Int, DanmakuCandidate>>()
        val noEp = mutableListOf<DanmakuCandidate>()
        list.forEach { c ->
            val n = c.episodeNumber.trim().toIntOrNull() ?: episodeNumberOf(c.episodeTitle)
            if (n == null) noEp.add(c) else withEp.add(n to c)
        }
        withEp.sortBy { it.first }
        return withEp.map { it.second } + noEp
    }

    /** 屏蔽词归一：按行/逗号/顿号/分号切分去重。 */
    fun normalizeBlockWords(raw: String): List<String> {
        val seen = HashSet<String>()
        return raw.split(Regex("[\\r\\n,，、;；]+")).map { it.trim() }.filter {
            it.isNotEmpty() && seen.add(if (it.length > 2 && it.startsWith("/") && it.endsWith("/")) it else it.lowercase(Locale.ROOT))
        }
    }

    /** 弹幕文本是否命中屏蔽词。 */
    fun isBlocked(text: String, blockWords: List<String>): Boolean {
        if (blockWords.isEmpty() || text.isEmpty()) return false
        val lower = text.lowercase(Locale.ROOT)
        return blockWords.any { w ->
            if (w.length > 2 && w.startsWith("/") && w.endsWith("/")) {
                runCatching { Regex(w.substring(1, w.length - 1), RegexOption.IGNORE_CASE).containsMatchIn(text) }.getOrDefault(false)
            } else lower.contains(w.lowercase(Locale.ROOT))
        }
    }
}
