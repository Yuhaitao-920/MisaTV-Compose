package com.misatv.compose.spider

/** Parses one token of the subscription `spider` field into URL + optional MD5. */
data class SpiderArtifact(
    val url: String,
    val md5: String?,
    val name: String?,
    val token: String,
) {
    val hasValidMd5: Boolean
        get() = md5 != null && MD5_RE.matches(md5!!)

    val fileName: String
        get() = "spider_${(md5 ?: url.hashCode().toString())}.jar"

    companion object {
        private val MD5_RE = Regex("^[0-9a-fA-F]{32}$")

        fun parse(token: String): SpiderArtifact? {
            val trimmed = token.trim()
            if (trimmed.isEmpty()) return null
            val parts = trimmed.split(';').map { it.trim() }.filter { it.isNotEmpty() }
            val url = parts.firstOrNull() ?: return null
            var md5: String? = null
            var name: String? = null
            for (part in parts.drop(1)) {
                if (MD5_RE.matches(part) && md5 == null) {
                    md5 = part.lowercase()
                } else {
                    if (name == null) name = part
                }
            }
            return SpiderArtifact(url = url, md5 = md5, name = name, token = trimmed)
        }
    }
}
