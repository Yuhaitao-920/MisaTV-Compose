package com.misatv.compose.subtitle

/**
 * 压缩包内「挑哪条字幕」的纯函数打分。
 * 对齐上游 services/subtitle/pick_entry.dart：
 * 扩展名优先级 + 片名/集号匹配 + 语言优先（简中>繁中>双语>英文）+ SDH 降权 + 噪声剔除。
 */

private val EXT_SCORE = mapOf(
    "ass" to 40, "ssa" to 40, "srt" to 30, "vtt" to 20, "sub" to 5, "txt" to 5,
)

private val NOISE_RE = Regex(
    "(^|/)(readme|readme\\.txt|readme\\.md|.*\\.nfo|.*\\.sfv|.*\\.md5|.*\\.url|.*\\.ini|.*\\.ds_store)$",
    RegexOption.IGNORE_CASE,
)
private val EXT_RE = Regex("\\.([a-z0-9]{1,5})$", RegexOption.IGNORE_CASE)
private val SE_RE = Regex("s\\d{1,2}[\\s._-]*e(\\d{1,3})", RegexOption.IGNORE_CASE)
private val EP_RE = Regex("(?:^|[^a-z])e(?:p)?[\\s._-]*(\\d{1,3})(?:[^0-9]|$)", RegexOption.IGNORE_CASE)
private val CN_EP_RE = Regex("第[\\s._-]*(\\d{1,3})[\\s._-]*[集话]")

private val LANG_CHS = Regex("简中|简體|简体|chs|zh[-_.]?cn|\\.chi|中文", RegexOption.IGNORE_CASE)
private val LANG_CHT = Regex("繁中|繁體|繁体|cht|zh[-_.]?tw|\\.chtc?", RegexOption.IGNORE_CASE)
private val LANG_BILINGUAL = Regex("双语|雙語|中英|bilingual", RegexOption.IGNORE_CASE)
private val LANG_CHS_ENG = Regex("chs&eng|简英|简繁", RegexOption.IGNORE_CASE)
private val LANG_ENG = Regex("eng|english|\\.en\\b", RegexOption.IGNORE_CASE)
private val SDH_RE = Regex("sdh|听障|聽障|hearing", RegexOption.IGNORE_CASE)

private fun extOf(name: String): String =
    EXT_RE.find(name.trim())?.groupValues?.getOrNull(1)?.lowercase().orEmpty()

private fun epOf(name: String): String {
    val s = name.lowercase()
    SE_RE.find(s)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it.toString() }
    EP_RE.find(s)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it.toString() }
    CN_EP_RE.find(s)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it.toString() }
    return ""
}

private fun norm(s: String): String = s.substringAfterLast('/').substringAfterLast('\\')
    .lowercase()
    .replace(Regex("\\.[a-z0-9]{1,5}$"), "")
    .replace(Regex("[\\s._\\-\\[\\](){}（）【】]+"), "")

private fun isNoise(name: String, size: Int): Boolean {
    val p = name.replace('\\', '/')
    if (p.isBlank() || p.endsWith("/")) return true
    if (Regex("(^|/)__MACOSX/", RegexOption.IGNORE_CASE).containsMatchIn(p)) return true
    if (Regex("(^|/)\\.").containsMatchIn(p)) return true
    if (NOISE_RE.containsMatchIn(p)) return true
    if (extOf(p) == "txt" && size > 200 * 1024) return true
    return false
}

/** 单条目打分：越高越该选；负无穷表示直接排除。 */
fun scoreSubtitleEntry(name: String, size: Int, videoName: String = "", ep: String = ""): Double {
    if (isNoise(name, size)) return Double.NEGATIVE_INFINITY
    val base = EXT_SCORE[extOf(name)] ?: return Double.NEGATIVE_INFINITY
    if (size < 32) return Double.NEGATIVE_INFINITY
    var score = base.toDouble()

    val nVideo = norm(videoName)
    val nName = norm(name)
    if (nVideo.isNotEmpty() && nName.isNotEmpty()) {
        when {
            nName == nVideo -> score += 30
            nName.contains(nVideo) || nVideo.contains(nName) -> score += 22
            else -> {
                val head = nVideo.take(10)
                if (head.isNotEmpty() && nName.contains(head)) score += 10
            }
        }
    }

    val lower = name.lowercase()
    when {
        LANG_CHS.containsMatchIn(lower) -> score += 26
        LANG_CHT.containsMatchIn(lower) -> score += 20
        LANG_CHS_ENG.containsMatchIn(lower) -> score += 22
        LANG_BILINGUAL.containsMatchIn(lower) -> score += 16
        LANG_ENG.containsMatchIn(lower) -> score += 4
    }
    if (SDH_RE.containsMatchIn(lower)) score -= 12

    val wantEp = ep.filter { it.isDigit() }
    val gotEp = epOf(name)
    if (wantEp.isNotEmpty() && gotEp.isNotEmpty()) {
        score += if (wantEp == gotEp) 20.0 else -15.0
    }
    return score
}

/** 按分数降序排序字幕条目；同分按文本长度降序（对齐上游）。 */
fun <T> rankSubtitleChoices(
    entries: List<T>,
    nameOf: (T) -> String,
    sizeOf: (T) -> Int,
    videoName: String = "",
    ep: String = "",
): List<T> = entries
    .map { it to scoreSubtitleEntry(nameOf(it), sizeOf(it), videoName, ep) }
    .filter { it.second.isFinite() }
    .sortedWith(compareByDescending<Pair<T, Double>> { it.second }
        .thenByDescending { sizeOf(it.first) })
    .map { it.first }
