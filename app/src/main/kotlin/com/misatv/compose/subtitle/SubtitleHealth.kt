package com.misatv.compose.subtitle

/**
 * 字幕质量体检（逐字对齐上游 services/subtitle/subtitle_health.dart）。
 *
 * 背景：assrt 上有些条目是「字幕智能体自主生成」的剧情摘要（例如 104 条 / 3753 秒
 * → 平均 36 秒一条），时间轴能和画面走，但内容只在换场时出现一句梗概，用户会
 * 以为「字幕对不上」。与其让人猜，不如在列表里直接标出来。
 */

/** 体检结果。 */
data class SubtitleHealth(
    /** 解析到的时间轴条数（0 表示不是可识别的时间轴格式）。 */
    val entries: Int,
    /** 首条开始到末条结束的总跨度（秒）。 */
    val spanSeconds: Double,
    /** 平均间隔（秒）：spanSeconds / (entries - 1)。 */
    val averageGapSeconds: Double,
    /** 是否判定为「疑似 AI 摘要」。 */
    val isLikelySummary: Boolean,
) {
    /** 给人看的短标签；判不出来时返回空串（不占用界面）。 */
    val badge: String
        get() {
            if (entries < 5) return ""
            return if (isLikelySummary) "疑似摘要（${averageGapSeconds.toInt()}s/条）" else ""
        }

    companion object {
        val UNKNOWN = SubtitleHealth(0, 0.0, 0.0, false)
    }
}

/** 摘要阈值：平均间隔超过这个秒数就不是逐句对白字幕（正常 1–3s，慢文艺片很少超 8s）。 */
const val SUMMARY_GAP_SECONDS = 15.0

private val TIME_CODE_RE = Regex(
    """(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})\s*-->\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})"""
)

private val ASS_DIALOGUE_RE = Regex(
    """^Dialogue:\s*[^,]*,\s*(\d+):(\d{2}):(\d{2})[.,](\d{1,2})\s*,\s*(\d+):(\d{2}):(\d{2})[.,](\d{1,2})""",
    RegexOption.MULTILINE,
)

private fun hhmmss(h: Int, m: Int, s: Int, fraction: Int, ms: Boolean = true): Double =
    h * 3600.0 + m * 60 + s + fraction.toDouble() / if (ms) 1000 else 100

private fun padRight3(s: String) = s.padEnd(3, '0').take(3)
private fun padRight2(s: String) = s.padEnd(2, '0').take(2)

/** 体检一条字幕文本（纯函数，不发网络）。 */
fun inspectSubtitleHealth(text: String): SubtitleHealth {
    if (text.isBlank()) return SubtitleHealth.UNKNOWN
    val spans = mutableListOf<Pair<Double, Double>>()

    TIME_CODE_RE.findAll(text).forEach { m ->
        spans.add(
            hhmmss(
                m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt(),
                padRight3(m.groupValues[4]).toInt(),
            ) to hhmmss(
                m.groupValues[5].toInt(), m.groupValues[6].toInt(), m.groupValues[7].toInt(),
                padRight3(m.groupValues[8]).toInt(),
            )
        )
    }
    if (spans.isEmpty()) {
        ASS_DIALOGUE_RE.findAll(text).forEach { m ->
            spans.add(
                hhmmss(
                    m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt(),
                    padRight2(m.groupValues[4]).toInt(), ms = false,
                ) to hhmmss(
                    m.groupValues[5].toInt(), m.groupValues[6].toInt(), m.groupValues[7].toInt(),
                    padRight2(m.groupValues[8]).toInt(), ms = false,
                )
            )
        }
    }
    if (spans.size < 2) {
        return SubtitleHealth(spans.size, 0.0, 0.0, false)
    }

    val start = spans.first().first
    val end = spans.maxOf { it.second }
    val span = end - start
    val gap = span / (spans.size - 1)
    return SubtitleHealth(spans.size, span, gap, gap > SUMMARY_GAP_SECONDS)
}
