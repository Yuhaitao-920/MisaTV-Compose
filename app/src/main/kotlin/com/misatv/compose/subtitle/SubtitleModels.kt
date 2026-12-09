package com.misatv.compose.subtitle

/** 外挂字幕数据模型（对齐上游 subtitle_models.dart）。 */

data class SubtitleQuery(
    val title: String = "",
    val year: Int? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val rawName: String = "",
    val customKeyword: String = "",
) {
    /** 实际检索词：手填优先，否则归一化剧名。 */
    fun effectiveTitle(): String {
        val custom = customKeyword.trim()
        if (custom.isNotEmpty()) return custom
        val cleaned = SubtitleNormalizer.normalizeTitle(if (title.isNotBlank()) title else rawName)
        return cleaned.ifBlank { if (title.isNotBlank()) title.trim() else rawName.trim() }
    }

    fun withCustomKeyword(keyword: String) = copy(customKeyword = keyword)
}

data class SubtitleCandidate(
    val providerId: String,
    val providerName: String,
    val id: String,
    val title: String,
    val language: String,
    val format: String,
    val downloadUrl: String = "",
    val subname: String = "",
    val detail: String = "",
    val videoName: String = "",
    val episodeHint: String = "",
)

data class SubtitleFile(
    val name: String,
    val format: String,
    val text: String,
)

data class SubtitleChoice(
    val name: String,
    val format: String,
    val text: String,
) {
    val byteLength: Int get() = text.length
    fun toFile() = SubtitleFile(name, format, text)
}

/** 压缩包内多条字幕，需用户选择。 */
class SubtitleChoicesException(val choices: List<SubtitleChoice>) : Exception("压缩包内有 ${choices.size} 条字幕，请选择")

class SubtitleException(message: String) : Exception(message)

/** 单条字幕 cue（秒）。 */
data class SubtitleCue(val start: Double, val end: Double, val text: String)
