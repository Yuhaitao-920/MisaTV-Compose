package com.misatv.compose.player

import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URI
import kotlin.math.max

/**
 * m3u8 去广告 —— 逐函数移植上游 `services/relay/m3u8_purify.dart`（1178 行，
 * 对位 TVBox `util/M3u8.java` 的 purify() 链，作者 asdfgh/FongMi）。
 *
 * 这类站点的正片与广告切在同一个播放列表里，靠 `#EXT-X-DISCONTINUITY` 分段；
 * 播放器直连会把广告一起播完（进度条莫名变长 / 中间插一段不相干画面）。
 *
 * 五级流程（与 M3u8.java 逐级对齐）：
 *   ① removeMinorityUrl 按切片路径前缀/域名统计主导者，删少数派；
 *   ② clean 用订阅 rules[].regex 里带 DISCONTINUITY/EXTINF 的规则整段删；
 *   ③ cleanCommonAdMarkers 删 SCTE-35 / CUE-OUT~CUE-IN / DATERANGE 广告块；
 *   ④⑤ cleanDecimalPrecisionGroups / cleanFrameRateGroups 按小数精度/帧率删短不连续块；
 *   末级 cleanDiscontinuityGroups 删非主导短组。
 *
 * 三道回退保护：单级删除>30% 作废、累计>50% 回退、洗完不可播回退。
 * 调用口径：只有 removed>0 才用清洗结果，否则播原文。
 */
object M3u8Purify {
    private const val TAG_DISC = "#EXT-X-DISCONTINUITY"
    private const val TAG_INF = "#EXTINF"
    private const val TAG_END = "#EXT-X-ENDLIST"
    private const val TAG_KEY = "#EXT-X-KEY"
    private const val TAG_MAP = "#EXT-X-MAP"
    private const val TAG_CUE_OUT = "#EXT-X-CUE-OUT"
    private const val TAG_CUE_IN = "#EXT-X-CUE-IN"
    private const val TAG_DATERANGE = "#EXT-X-DATERANGE"

    private val reXDiscontinuity = Regex("#EXT-X-DISCONTINUITY[\\s\\S]*?(?=#EXT-X-DISCONTINUITY|$)")
    private val reMediaDuration = Regex("#EXTINF:([\\d.]+)\\b")
    private val reUriAttr = Regex("URI=\"(.+?)\"")
    private val reAdSegmentUri = Regex(
        "(^|[/?&=_.-])(ads?|adv|advert(ise(ment)?)?|commercial|preroll|pre-roll|midroll|mid-roll|postroll|post-roll|sponsor|scte|vast|vmap|interstitial|bumper)([/?&=_.-]|$)",
        RegexOption.IGNORE_CASE,
    )
    private val adDomainKeywords = listOf(
        "adservice", "adserver", "adsystem", "doubleclick", "googlesyndication",
        "advertising", "2mdn.net", "moatads", "scorecardresearch", "quantserve",
    )
    private const val MAX_FRAME_RATE_AD_BLOCK_SIZE = 12
    private const val TIMES_NO_AD = 15

    data class PurifyResult(val text: String, val removed: Int, val total: Int)

    private class State {
        var adCount = 0
    }

    private class Group {
        val lines = mutableListOf<String>()
        var segmentCount = 0
        var adLikeCount = 0
        var totalDuration = 0.0
        var host = ""
        var pathPrefix = ""

        fun add(raw: String) {
            lines.add(raw)
            val line = raw.trim()
            val start = getExtInfValueStart(line)
            if (start >= 0) {
                val end = getExtInfValueEnd(line, start)
                jsNumber(line.substring(start, end))?.let { totalDuration += it }
            }
            if (line.isEmpty() || line.startsWith("#")) {
                if (isAdSignalTag(line) || isStandaloneAdTag(line)) adLikeCount++
                return
            }
            segmentCount++
            if (reAdSegmentUri.containsMatchIn(line) || hasAdDomain(line)) adLikeCount++
            if (host.isEmpty()) host = hostOf(line)
            if (pathPrefix.isEmpty()) pathPrefix = pathPrefixOf(line)
        }

        fun hasMedia() = segmentCount > 0
        fun appendTo(sb: StringBuilder) { for (line in lines) sb.append(line).append('\n') }
        fun score() = if (totalDuration > 0) totalDuration else segmentCount.toDouble()
    }

    // ── 十进制精确比较（对位 Java BigDecimal）──
    private class Dec(val v: java.math.BigInteger, val s: Int)
    private fun pow10(n: Int) = java.math.BigInteger.TEN.pow(n)
    private fun parseDec(input: String): Dec? {
        val t = input.trim()
        val m = Regex("^([+-]?)(\\d*)(?:\\.(\\d*))?$").matchEntire(t) ?: return null
        val intPart = m.groupValues[2]
        val frac = m.groupValues[3]
        if (intPart.isEmpty() && frac.isEmpty()) return null
        val digits = (if (intPart.isEmpty()) "0" else intPart) + frac
        var v = java.math.BigInteger(digits)
        if (m.groupValues[1] == "-") v = v.negate()
        return Dec(v, frac.length)
    }
    private fun decAdd(a: Dec, b: Dec): Dec {
        val s = max(a.s, b.s)
        return Dec(
            a.v.multiply(pow10(s - a.s)).add(b.v.multiply(pow10(s - b.s))), s,
        )
    }
    private fun decToString(d: Dec): String {
        val neg = d.v.signum() < 0
        var abs = d.v.abs().toString()
        abs = abs.padStart(d.s + 1, '0')
        val intPart = abs.substring(0, abs.length - d.s)
        val fracRaw = if (d.s > 0) abs.substring(abs.length - d.s) else ""
        val frac = fracRaw.trimEnd('0')
        return (if (neg) "-" else "") + (if (intPart.isEmpty()) "0" else intPart) +
            (if (frac.isEmpty()) "" else ".$frac")
    }
    private fun decFraction(d: Dec): String {
        if (d.s == 0) return "0"
        val mod = pow10(d.s)
        var f = d.v.remainder(mod)
        if (f.signum() < 0) f = f.add(mod)
        if (f.signum() == 0) return "0"
        val frac = f.toString().padStart(d.s, '0').trimEnd('0')
        return if (frac.isEmpty()) "0" else "0.$frac"
    }

    // ── 帧率特征表 ──
    private val frameRateFeatures: Map<Int, Set<String>> = prepareFrameRateFeatures()
    private fun fixedStrip(x: Double, scale: Int): String {
        var t = String.format(java.util.Locale.US, "%.${scale}f", x)
        if (t.contains('.')) t = t.trimEnd('0').trimEnd('.')
        return t.ifEmpty { "0" }
    }
    private fun addFrameRateFeatures(features: MutableSet<String>, frameRate: Double, maxFrames: Int) {
        for (frame in 1..maxFrames) {
            val q = ((frame / frameRate) * 1e10).let { kotlin.math.round(it) / 1e10 }
            val frac = q - kotlin.math.floor(q)
            for (scale in 3..6) {
                val v = fixedStrip(frac, scale)
                if (v != "0") features.add(v)
            }
        }
    }
    private fun createFrameRateFeatures(frameRate: Double, includeNtsc: Boolean): Set<String> {
        val set = mutableSetOf<String>()
        addFrameRateFeatures(set, frameRate, frameRate.toInt())
        if (includeNtsc) addFrameRateFeatures(set, frameRate / 1.001, (frameRate * 10).toInt())
        return set
    }
    private fun prepareFrameRateFeatures(): Map<Int, Set<String>> = mapOf(
        30 to createFrameRateFeatures(30.0, true),
        25 to createFrameRateFeatures(25.0, false),
        24 to createFrameRateFeatures(24.0, true),
    )

    // ── 小工具 ──
    private fun replaceAllLiteral(s: String, find: String, repl: String) =
        if (find.isEmpty()) s else s.replace(find, repl)

    private fun jsNumber(s: String): Double? {
        val t = s.trim()
        if (t.isEmpty()) return 0.0
        val v = t.toDoubleOrNull() ?: return null
        if (v.isNaN() || v.isInfinite()) return null
        return v
    }
    private fun countSegments(content: String): Int {
        val sep = if (content.contains("\r\n")) "\r\n" else "\n"
        return content.split(sep).count { it.isNotEmpty() && !it.startsWith("#") }
    }
    private fun isMediaUriLine(line: String) = line.isNotEmpty() && !line.startsWith("#")
    private fun isDiscontinuityTag(line: String) =
        line.startsWith(TAG_DISC) && !line.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE")
    private fun hasEndList(content: String): Boolean {
        if (content.isEmpty()) return false
        return content.replace("\r\n", "\n").split("\n").any { it.trim().startsWith(TAG_END) }
    }
    private val reScheme = Regex("(?i)^https?://")
    private fun resolveRef(base: String, ref: String): String {
        val r = ref.trim()
        if (r.isEmpty() || reScheme.containsMatchIn(r)) return r
        return runCatching { URI.create(base).resolve(r).toString() }.getOrDefault(r)
    }
    private fun toAbsoluteUrl(base: String, url: String): String {
        val line = url.trim()
        if (line.isEmpty() || reScheme.containsMatchIn(line)) return line
        return resolveRef(base, line)
    }
    private fun hasUriAttribute(line: String) = line.startsWith(TAG_KEY) || line.startsWith(TAG_MAP)
    private fun resolveUriLine(base: String, line: String): String {
        val value = reUriAttr.find(line)?.groupValues?.getOrNull(1) ?: return line
        return replaceAllLiteral(line, value, resolveRef(base, value))
    }
    private fun shouldResolve(line: String): Boolean {
        val item = line.trim()
        if (item.isEmpty()) return false
        return (!item.startsWith("#") && !item.startsWith("http")) || hasUriAttribute(item)
    }
    private fun shouldResolveLine(base: String, line: String) =
        if (hasUriAttribute(line)) resolveUriLine(base, line) else resolveRef(base, line.trim())
    private fun resolveContent(tsUrlPre: String, content: String): String {
        val out = StringBuilder()
        for (line in content.replace("\r\n", "\n").split("\n")) {
            out.append(if (shouldResolve(line)) shouldResolveLine(tsUrlPre, line) else line).append('\n')
        }
        return out.toString()
    }

    // ── 广告判据 ──
    private fun isAdBreakStart(line: String) = line.startsWith(TAG_CUE_OUT)
    private fun isAdSignalTag(line: String): Boolean {
        if (line.startsWith("#EXT-OATCLS-SCTE35")) return true
        if (line.startsWith("#EXT-X-SCTE35")) return true
        if (line.startsWith("#EXT-X-SPLICEPOINT-SCTE35")) return true
        if (line.startsWith("#EXT-X-CUE")) return true
        if (line.startsWith("#EXT-X-ASSET")) return true
        if (line.startsWith("#EXT-X-VMAP-AD-BREAK")) return true
        if (line.startsWith("#EXT-X-AD")) return true
        if (line.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE")) return false
        return false
    }
    private fun isSegmentTag(line: String): Boolean {
        if (line.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE")) return false
        return line.startsWith(TAG_INF) ||
            line.startsWith("#EXT-X-BYTERANGE") ||
            line.startsWith("#EXT-X-PROGRAM-DATE-TIME") ||
            line.startsWith(TAG_DISC) ||
            line.startsWith("#EXT-X-PART") ||
            line.startsWith("#EXT-X-PRELOAD-HINT")
    }
    private fun isAdLikeText(line: String): Boolean {
        val lower = line.lowercase()
        return listOf("scte", "cue", "interstitial", "vmap", "vast", "advert", "commercial",
            "ad-", "ad_", "ad.", "preroll", "midroll", "postroll", "bumper").any { lower.contains(it) }
    }
    private fun isStandaloneAdTag(line: String): Boolean {
        if (!line.startsWith(TAG_DATERANGE)) return false
        return isAdLikeText(line) || line.contains("X-ASSET-URI") || line.contains("X-ASSET-LIST")
    }
    private fun isAdSegmentUri(line: String) = reAdSegmentUri.containsMatchIn(line)
    private fun hasAdDomain(url: String): Boolean {
        val lower = url.lowercase()
        return adDomainKeywords.any { lower.contains(it) }
    }
    private fun isDouble(ad: String): Boolean {
        val v = jsNumber(ad) ?: return false
        return v != 0.0
    }
    fun isAd(regex: String): Boolean =
        regex.contains(TAG_DISC) || regex.contains(TAG_INF) || regex.contains(TAG_END) ||
            regex.contains(TAG_KEY) || regex.contains(TAG_CUE_OUT) || regex.contains(TAG_CUE_IN) ||
            regex.contains(TAG_DATERANGE) || isDouble(regex)

    // ── EXTINF 取值 ──
    private fun getExtInfValueStart(line: String?): Int {
        if (line == null) return -1
        var start = 0
        while (start < line.length && line[start].code <= 32) start++
        if (!line.startsWith(TAG_INF, start)) return -1
        start += TAG_INF.length
        if (start >= line.length || line[start] != ':') return -1
        start++
        while (start < line.length && line[start].code <= 32) start++
        return if (start < line.length) start else -1
    }
    private fun getExtInfValueEnd(line: String, start: Int): Int {
        var end = line.indexOf(',', start).let { if (it < 0) line.length else it }
        while (end > start && line[end - 1].code <= 32) end--
        return end
    }
    private fun parseExtInfDuration(line: String): Dec? {
        val start = getExtInfValueStart(line)
        if (start < 0) return null
        val end = getExtInfValueEnd(line, start)
        return parseDec(line.substring(start, end))
    }
    private fun getDecimalPrecision(line: String): Int {
        val start = getExtInfValueStart(line)
        if (start < 0) return -1
        val end = getExtInfValueEnd(line, start)
        val dot = line.indexOf('.', start)
        return if (dot < 0 || dot >= end) 0 else end - dot - 1
    }
    private fun getAdSegmentLimit(content: String): Int {
        var total = 0.0
        for (raw in content.split("\n")) {
            parseExtInfDuration(raw)?.let { total += decToString(it).toDoubleOrNull() ?: 0.0 }
        }
        val minutes = total / 60
        return when {
            minutes <= 30 -> 18
            minutes <= 60 -> 24
            minutes <= 90 -> 30
            else -> 36
        }
    }

    // ── 帧率判定 ──
    private fun isFrameAligned(duration: Dec?, frameRate: Int): Boolean {
        if (duration == null) return false
        return frameRateFeatures[frameRate]?.contains(decFraction(duration)) == true
    }
    private fun getExclusiveFrameRate(duration: Dec?): Int {
        val is30 = isFrameAligned(duration, 30)
        val is25 = isFrameAligned(duration, 25)
        val is24 = isFrameAligned(duration, 24)
        if (is30 && !is25 && !is24) return 30
        if (is25 && !is30 && !is24) return 25
        if (is24 && !is30 && !is25) return 24
        return 0
    }

    // ── 分组 ──
    private fun buildDiscontinuityGroups(lines: List<String>): List<Group> {
        val groups = mutableListOf<Group>()
        var group = Group()
        for (raw in lines) {
            val line = raw.trim()
            if (line.startsWith(TAG_DISC) && group.hasMedia()) {
                groups.add(group); group = Group()
            }
            group.add(raw)
        }
        if (group.hasMedia() || group.lines.isNotEmpty()) groups.add(group)
        return groups
    }
    private fun findMainGroup(groups: List<Group>): Group? {
        var main: Group? = null
        for (g in groups) {
            if (g.segmentCount == 0) continue
            if (main == null || g.score() > main.score()) main = g
        }
        return main
    }
    private fun hostOf(url: String): String {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return ""
        val start = url.indexOf("://") + 3
        val end = url.indexOf('/', start)
        return if (end > start) url.substring(start, end) else url.substring(start)
    }
    private fun pathPrefixOf(url: String): String {
        var clean = url
        val query = clean.indexOf('?')
        if (query >= 0) clean = clean.substring(0, query)
        val slash = clean.lastIndexOf('/')
        return if (slash > 0) clean.substring(0, slash + 1) else ""
    }
    private fun shouldDropGroup(group: Group, main: Group): Boolean {
        if (group === main || group.segmentCount == 0) return false
        val shortGroup = group.segmentCount <= 2 ||
            (main.totalDuration > 0 && group.totalDuration > 0 && group.totalDuration < main.totalDuration * 0.18)
        val differentHost = main.host.isNotEmpty() && group.host.isNotEmpty() && main.host != group.host
        val differentPath = main.pathPrefix.isNotEmpty() && group.pathPrefix.isNotEmpty() && main.pathPrefix != group.pathPrefix
        val hasAdFeature = group.adLikeCount > 0 || hasAdDomain(group.host) || isAdSegmentUri(group.pathPrefix)
        val adLike = hasAdFeature || differentHost || (group.segmentCount <= 2 && differentPath)
        return shortGroup && adLike
    }
    private fun cleanDiscontinuityGroups(content: String, st: State): String {
        val groups = buildDiscontinuityGroups(content.split("\n"))
        if (groups.size < 3) return content
        val main = findMainGroup(groups) ?: return content
        if (main.segmentCount < 3) return content
        val sb = StringBuilder()
        var changed = false
        for (g in groups) {
            if (shouldDropGroup(g, main)) { st.adCount += g.segmentCount; changed = true }
            else g.appendTo(sb)
        }
        return if (changed) sb.toString() else content
    }

    // ── 可播性 ──
    private fun normalizeMediaPlaylist(content: String): String {
        val sb = StringBuilder()
        var seenMedia = false
        var hasPending = false
        var pending = ""
        for (raw in content.replace("\r\n", "\n").split("\n")) {
            val item = raw.trim()
            if (isDiscontinuityTag(item)) {
                if (seenMedia && !hasPending) { pending = raw; hasPending = true }
                continue
            }
            if (hasPending) {
                if (item.isEmpty()) continue
                if (!item.startsWith(TAG_END)) sb.append(pending).append('\n')
                hasPending = false
            }
            if (item.isEmpty() && sb.isEmpty()) continue
            sb.append(raw).append('\n')
            if (isMediaUriLine(item)) seenMedia = true
        }
        return sb.toString()
    }
    private fun isPlayableMediaPlaylist(content: String?): Boolean {
        if (content == null || !content.startsWith("#EXTM3U")) return false
        var mediaCount = 0
        var pendingExtInf = false
        for (raw in content.replace("\r\n", "\n").split("\n")) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith(TAG_INF)) {
                if (pendingExtInf) return false
                pendingExtInf = true
            } else if (isMediaUriLine(line)) {
                mediaCount++; pendingExtInf = false
            } else if (line.startsWith(TAG_END) && pendingExtInf) {
                return false
            }
        }
        return mediaCount > 0 && !pendingExtInf
    }
    private fun keepVodEndList(original: String, result: String): String {
        if (!hasEndList(original) || hasEndList(result)) return result
        return result + (if (result.endsWith("\n")) "" else "\n") + "$TAG_END\n"
    }

    // ── ④⑤ 短块清洗 ──
    private class DecPrecisionStats(var total: Int, var mismatched: Int)
    private fun getDecimalPrecisionStats(group: Group, major: Int): DecPrecisionStats {
        val st = DecPrecisionStats(0, 0)
        for (raw in group.lines) {
            val precision = getDecimalPrecision(raw)
            if (precision < 0) continue
            st.total++
            if (precision != major) st.mismatched++
        }
        return st
    }
    private fun cleanDecimalPrecisionGroups(content: String, st: State): String {
        val groups = buildDiscontinuityGroups(content.split("\n"))
        if (groups.size < 2) return content
        val precisionCounts = mutableMapOf<Int, Int>()
        var totalSegments = 0
        for (g in groups) for (raw in g.lines) {
            val p = getDecimalPrecision(raw)
            if (p < 0) continue
            totalSegments++
            precisionCounts[p] = (precisionCounts[p] ?: 0) + 1
        }
        if (totalSegments < 8 || precisionCounts.size < 2) return content
        var majorPrecision = -1
        var majorCount = 0
        for ((p, c) in precisionCounts) if (c > majorCount) { majorPrecision = p; majorCount = c }
        if (majorPrecision < 0 || majorCount.toDouble() / totalSegments < 0.7) return content
        val remove = BooleanArray(groups.size)
        var removable = 0
        for (i in groups.indices) {
            val g = groups[i]
            if (i == groups.size - 1 || g.segmentCount == 0 || g.segmentCount > MAX_FRAME_RATE_AD_BLOCK_SIZE) continue
            val s = getDecimalPrecisionStats(g, majorPrecision)
            if (s.total > 0 && s.mismatched == s.total) { remove[i] = true; removable += g.segmentCount }
        }
        if (removable == 0 || removable > getAdSegmentLimit(content) || removable > totalSegments * 0.3) return content
        val sb = StringBuilder()
        for (i in groups.indices) {
            if (remove[i]) st.adCount += groups[i].segmentCount else groups[i].appendTo(sb)
        }
        return normalizeMediaPlaylist(sb.toString())
    }

    private class FrameStats(var matched: Int, var mismatched: Int)
    private fun getFrameRateStats(group: Group, master: Int): FrameStats {
        val s = FrameStats(0, 0)
        for (raw in group.lines) {
            if (getExtInfValueStart(raw) < 0) continue
            val fr = getExclusiveFrameRate(parseExtInfDuration(raw))
            if (fr == master) s.matched++
            else if (fr != 0) s.mismatched++
        }
        return s
    }
    private fun findDominantFrameRate(groups: List<Group>): Int {
        var c30 = 0; var c25 = 0; var c24 = 0
        for (g in groups) for (raw in g.lines) {
            if (getExtInfValueStart(raw) < 0) continue
            when (getExclusiveFrameRate(parseExtInfDuration(raw))) {
                30 -> c30++; 25 -> c25++; 24 -> c24++
            }
        }
        val m = max(c30, max(c25, c24))
        if (m < 2) return 0
        val winners = (if (c30 == m) 1 else 0) + (if (c25 == m) 1 else 0) + (if (c24 == m) 1 else 0)
        if (winners != 1) return 0
        return if (c30 == m) 30 else if (c25 == m) 25 else 24
    }
    private fun cleanFrameRateGroups(content: String, st: State): String {
        val groups = buildDiscontinuityGroups(content.split("\n"))
        if (groups.size < 2) return content
        val master = findDominantFrameRate(groups)
        if (master == 0) return content
        var removable = 0
        val remove = BooleanArray(groups.size)
        for (i in groups.indices) {
            val g = groups[i]
            if (i == groups.size - 1 || g.segmentCount == 0 || g.segmentCount > MAX_FRAME_RATE_AD_BLOCK_SIZE) continue
            val s = getFrameRateStats(g, master)
            if (s.mismatched > 0 && s.mismatched >= s.matched) { remove[i] = true; removable += g.segmentCount }
        }
        if (removable == 0 || removable > getAdSegmentLimit(content)) return content
        val sb = StringBuilder()
        for (i in groups.indices) {
            if (remove[i]) st.adCount += groups[i].segmentCount else groups[i].appendTo(sb)
        }
        return normalizeMediaPlaylist(sb.toString())
    }

    // ── ②③ 规则删 / 通用广告标记 ──
    private fun scanAd(line: String, tagAd: String, st: State): String {
        val re = runCatching { Regex(tagAd) }.getOrElse { return line }
        val toRemove = mutableListOf<String>()
        for (m in re.findAll(line)) {
            val group = m.value
            val cleaned = replaceAllLiteral(group, TAG_END, "")
            var tCount = 0
            for (dm in reMediaDuration.findAll(group)) tCount++
            toRemove.add(cleaned)
            st.adCount += tCount
        }
        var out = line
        for (rem in toRemove) out = replaceAllLiteral(out, rem, "")
        return out
    }
    private fun scan(line: String, ads: List<String>, st: State): String {
        val toRemove = mutableListOf<String>()
        for (m in reXDiscontinuity.findAll(line)) {
            val group = m.value
            val cleaned = replaceAllLiteral(group, TAG_END, "")
            var ft: Dec? = null; var lt: Dec? = null; var t: Dec? = null; var tCount = 0
            for (dm in reMediaDuration.findAll(group)) {
                val d = parseDec(dm.groupValues[1]) ?: continue
                if (ft == null) ft = d
                lt = d
                t = if (t == null) d else decAdd(t, d)
                tCount++
            }
            val ftStr = ft?.let { decToString(it) } ?: "0"
            val ltStr = lt?.let { decToString(it) } ?: "0"
            val tStr = t?.let { decToString(it) } ?: "0"
            for (ad in ads) {
                if (ad.startsWith("-")) {
                    if (ltStr.startsWith(ad.substring(1))) { toRemove.add(cleaned); st.adCount += tCount; break }
                } else if (ftStr.startsWith(ad) || tStr.startsWith(ad)) {
                    toRemove.add(cleaned); st.adCount += tCount; break
                }
            }
        }
        var out = line
        for (rem in toRemove) out = replaceAllLiteral(out, rem, "")
        return out
    }
    private fun clean(line: String, ads: List<String>, st: State): String {
        var out = line
        var doScan = false
        for (ad in ads) {
            if (ad.contains(TAG_DISC) || ad.contains(TAG_INF)) out = scanAd(out, ad, st)
            else if (isDouble(ad)) doScan = true
        }
        return if (doScan) scan(out, ads, st) else out
    }
    private fun flush(sb: StringBuilder, pending: MutableList<String>) {
        for (line in pending) sb.append(line).append('\n')
        pending.clear()
    }
    private fun hasAdSignal(pending: List<String>): Boolean =
        pending.any { val t = it.trim(); isAdBreakStart(t) || isAdSignalTag(t) }

    private fun cleanCommonAdMarkers(content: String, st: State): String {
        val sb = StringBuilder()
        var pending = mutableListOf<String>()
        var inAdBreak = false
        var changed = false
        for (raw in content.split("\n")) {
            val item = raw.trim()
            if (item.isEmpty()) {
                if (pending.isEmpty()) sb.append(raw).append('\n') else pending.add(raw)
                continue
            }
            if (item.startsWith("#")) {
                if (item.startsWith(TAG_CUE_IN)) {
                    if (inAdBreak || hasAdSignal(pending)) {
                        inAdBreak = false; pending = mutableListOf(); changed = true; continue
                    }
                }
                if (isAdBreakStart(item)) {
                    flush(sb, pending); inAdBreak = true; pending.add(raw); changed = true; continue
                }
                if (inAdBreak) { pending.add(raw); changed = true; continue }
                if (isStandaloneAdTag(item)) { flush(sb, pending); st.adCount++; changed = true; continue }
                if (isSegmentTag(item) || isAdSignalTag(item)) pending.add(raw)
                else { flush(sb, pending); sb.append(raw).append('\n') }
                continue
            }
            if (inAdBreak || hasAdSignal(pending) || isAdSegmentUri(item) || hasAdDomain(item)) {
                pending = mutableListOf(); st.adCount++; changed = true; continue
            }
            flush(sb, pending); sb.append(raw).append('\n')
        }
        if (!inAdBreak) flush(sb, pending)
        return if (changed) sb.toString() else content
    }

    // ── ① 少数派 URL ──
    private fun maxPercent(map: Map<String, Int>): Double {
        var maxTimes = 0; var total = 0
        for (v in map.values) { if (v > maxTimes) maxTimes = v; total += v }
        return if (total == 0) 0.0 else maxTimes.toDouble() / total
    }
    private fun shouldKeepMediaUrl(absolute: String, domainFiltering: Boolean, maxPreUrl: String, map: Map<String, Int>): Boolean {
        if (!domainFiltering) return absolute.startsWith(maxPreUrl)
        val first = absolute.indexOf('/', 9)
        val domain = if (first > 0) absolute.substring(0, first) else absolute
        val cnt = map[domain]
        return domain == maxPreUrl || (cnt != null && cnt > TIMES_NO_AD)
    }
    private fun removeMinorityUrl(tsUrlPre: String, content: String, st: State): String? {
        val linesplit = if (content.contains("\r\n")) "\r\n" else "\n"
        val lines = content.split(linesplit)
        var totalSegments = 0
        for (line in lines) if (line.isNotEmpty() && !line.startsWith("#")) totalSegments++
        val preUrlMap = mutableMapOf<String, Int>()
        fun bump(key: String) { preUrlMap[key] = (preUrlMap[key] ?: 0) + 1 }
        for (line in lines) {
            if (line.isEmpty() || line.startsWith("#")) continue
            val absolute = toAbsoluteUrl(tsUrlPre, line)
            val last = absolute.lastIndexOf('.')
            if (last <= 4) continue
            bump(absolute.substring(0, last - 4))
        }
        if (preUrlMap.size <= 1) return null
        var domainFiltering = false
        if (maxPercent(preUrlMap) < 0.8) {
            preUrlMap.clear()
            for (line in lines) {
                if (line.isEmpty() || line.startsWith("#")) continue
                val absolute = toAbsoluteUrl(tsUrlPre, line)
                if (!absolute.startsWith("http://") && !absolute.startsWith("https://")) return null
                val first = absolute.indexOf('/', 9)
                if (first <= 0) continue
                bump(absolute.substring(0, first))
            }
            if (preUrlMap.size <= 1) return null
            if (maxPercent(preUrlMap) < 0.8) return null
            if (preUrlMap.values.all { it > TIMES_NO_AD }) return null
            domainFiltering = true
        }
        var maxTimes = 0
        var maxPreUrl = ""
        for ((key, count) in preUrlMap) if (count > maxTimes) { maxPreUrl = key; maxTimes = count }
        if (maxTimes == 0) return null
        val filtered = mutableListOf<String>()
        var pendingTags = mutableListOf<String>()
        fun appendLine(sb: MutableList<String>, line: String) { sb.add(line + linesplit) }
        fun flushWith(sb: MutableList<String>) { for (line in pendingTags) appendLine(sb, line); pendingTags.clear() }
        for (i in lines.indices) {
            val item = lines[i].trim()
            if (item.isEmpty()) {
                if (pendingTags.isEmpty()) appendLine(filtered, lines[i]) else pendingTags.add(lines[i])
                continue
            }
            if (item.startsWith("#")) {
                val output = if (hasUriAttribute(item)) resolveUriLine(tsUrlPre, lines[i]) else lines[i]
                if (isSegmentTag(item)) pendingTags.add(output)
                else { flushWith(filtered); appendLine(filtered, output) }
                continue
            }
            val absolute = toAbsoluteUrl(tsUrlPre, lines[i])
            if (shouldKeepMediaUrl(absolute, domainFiltering, maxPreUrl, preUrlMap)) {
                flushWith(filtered); appendLine(filtered, absolute)
            } else { pendingTags = mutableListOf(); st.adCount++ }
        }
        if (totalSegments > 0 && st.adCount > totalSegments * 0.3) { st.adCount = 0; return null }
        return normalizeMediaPlaylist(filtered.joinToString(""))
    }

    // ── 主链 ──
    private fun runLevels(tsUrlPre: String, content: String, rules: List<String>, st: State): String {
        var line = resolveContent(tsUrlPre, content)
        if (rules.isNotEmpty()) line = clean(line, rules, st)
        line = cleanCommonAdMarkers(line, st)
        if (hasEndList(line) && line.contains(TAG_DISC)) {
            line = cleanDecimalPrecisionGroups(line, st)
            line = cleanFrameRateGroups(line, st)
        }
        return cleanDiscontinuityGroups(line, st)
    }

    /** 订阅 rules 里该播放地址所属 host 的 regex 规则表（第一个命中即返回）。 */
    fun hostRegexFor(tsUrlPre: String, rules: List<Map<String, Any>>?): List<String> {
        if (rules == null) return emptyList()
        for (r in rules) {
            val host = (r["host"] as? String)?.trim().orEmpty()
            if (host.isEmpty() || !tsUrlPre.contains(host)) continue
            val regexRaw = r["regex"] as? List<*> ?: continue
            return regexRaw.filterIsInstance<String>().filter { it.isNotEmpty() }
        }
        return emptyList()
    }

    /** 净化主入口。返回 null=不适用；removed==0 时调用方应继续用原文。 */
    fun purifyM3u8(content: String?, tsUrlPre: String, rules: List<String> = emptyList()): PurifyResult? {
        if (content.isNullOrEmpty()) return null
        var text = content
        if (text.startsWith('\uFEFF')) text = text.substring(1)
        if (!text.startsWith("#EXTM3U")) return null
        val total = countSegments(text)
        val st = State()
        val minority = removeMinorityUrl(tsUrlPre, text, st)
        val result = if (minority != null && st.adCount > 0) runLevels(tsUrlPre, minority, rules, st)
        else runLevels(tsUrlPre, text, rules, st)
        var out = keepVodEndList(text, result)
        if (total > 0 && st.adCount > total * 0.5) { st.adCount = 0; out = text }
        if (st.adCount > 0 && !isPlayableMediaPlaylist(out)) { st.adCount = 0; out = text }
        return PurifyResult(out, st.adCount, total)
    }

    /** 接线入口：仅点播清单（含 ENDLIST）参与清洗，挡掉直播滚动清单。 */
    fun purifyVodM3u8(content: String?, tsUrlPre: String, rules: List<String> = emptyList()): PurifyResult? {
        if (content.isNullOrEmpty()) return null
        val text = if (content.startsWith('\uFEFF')) content.substring(1) else content
        if (!text.startsWith("#EXTM3U") || !hasEndList(text)) return null
        return purifyM3u8(text, tsUrlPre, rules)
    }
}
