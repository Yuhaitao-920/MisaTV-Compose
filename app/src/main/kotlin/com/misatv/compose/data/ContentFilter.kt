package com.misatv.compose.data

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * 内容过滤：一键屏蔽 R18 / 成人内容（逐函数对齐上游 services/content_filter.dart）。
 *
 * 相比本地 v117 只按 name/description 两字段、密码明文、无默认词的弱实现，
 * 这里补齐：
 *   · 带随机盐的 SHA-256 密码摘要（不保存明文）+ 常量时间校验；
 *   · 默认屏蔽词与旧版默认词自动升级（补「伦理片」）；
 *   · 关键词归一（行/逗号/顿号/分号切分，忽略大小写去重）；
 *   · 条目多字段 / 分类 / 筛选组 / 筛选选项 / 详情 / 站点过滤；
 *   · 词干去后缀（伦理片→伦理）匹配，覆盖类型字段只写「伦理」的条目。
 */
object ContentFilter {
    const val PASSWORD_MIN_LENGTH = 4

    /** 默认屏蔽词（大小写不敏感）。 */
    val DEFAULT_KEYWORDS = listOf(
        "R18", "18+", "18禁", "NSFW", "adult", "成人", "情色", "色情", "伦理片", "\uD83D\uDE15",
    )
    /** 旧版默认词（没有「伦理片」），用于升级老配置。 */
    private val LEGACY_DEFAULT_KEYWORDS = listOf(
        "R18", "18+", "18禁", "NSFW", "adult", "成人", "情色", "色情", "\uD83D\uDE15",
    )

    private val RANDOM = SecureRandom()

    /** 带盐密码摘要：`<saltHex>:<sha256Hex>`，不保存明文。 */
    fun hashPassword(password: String, salt: String? = null): String {
        val actualSalt = salt ?: randomSalt()
        val digest = sha256("$actualSalt:$password".toByteArray(Charsets.UTF_8))
        return "$actualSalt:$digest"
    }

    /** 常量时间校验密码；摘要格式非法或密码错误都返回 false。 */
    fun verifyPassword(password: String, stored: String): Boolean {
        val separator = stored.indexOf(':')
        if (separator <= 0 || separator >= stored.length - 1) return false
        val salt = stored.substring(0, separator)
        val expected = stored.substring(separator + 1).lowercase()
        val actual = sha256("$salt:$password".toByteArray(Charsets.UTF_8))
        if (actual.length != expected.length) return false
        var diff = 0
        for (i in actual.indices) diff = diff or (actual[i].code xor expected[i].code)
        return diff == 0
    }

    /** 旧版明文密码平滑升级：若存储值不含 ':' 视为旧明文，比较后重算摘要。 */
    fun verifyPasswordCompat(password: String, stored: String): Boolean {
        if (!stored.contains(':')) return password == stored
        return verifyPassword(password, stored)
    }

    private fun randomSalt(): String {
        val bytes = ByteArray(16)
        RANDOM.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun sha256(input: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(input).joinToString("") { "%02x".format(it) }

    /** 关键词归一：行/逗号/顿号/分号切分，去空白、忽略大小写去重、保持顺序。 */
    fun normalizeKeywords(raw: Iterable<String>): List<String> {
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        for (chunk in raw) {
            for (part in chunk.split(Regex("[\\r\\n,，、;；]+"))) {
                val word = part.trim()
                if (word.isEmpty()) continue
                if (!seen.add(word.lowercase())) continue
                out.add(word)
            }
        }
        return out
    }

    data class Settings(
        val enabled: Boolean,
        val keywords: List<String>,
        val passwordHash: String = "",
    ) {
        val hasPassword: Boolean get() = passwordHash.isNotEmpty()
        val active: Boolean get() = enabled && keywords.isNotEmpty()

        fun verifyPassword(password: String) = hasPassword && ContentFilter.verifyPassword(password, passwordHash)

        /** 单个文本是否命中（大小写不敏感子串）。 */
        fun matches(text: String): Boolean {
            if (!active || text.isEmpty()) return false
            val lower = text.lowercase()
            return keywords.any { lower.contains(it.lowercase()) }
        }

        fun matchesAny(fields: Iterable<String?>): Boolean {
            if (!active) return false
            return fields.any { it != null && matches(it) }
        }

        /** 词干去后缀匹配：关键词「伦理片」也能命中类型字段「伦理」。 */
        private fun matchesGenreStem(text: String): Boolean {
            if (!active || text.isEmpty()) return false
            val lower = text.lowercase()
            for (keyword in keywords) {
                val k = keyword.lowercase().trim()
                for (suffix in listOf("片", "剧", "区", "类")) {
                    if (k.length < suffix.length + 2 || !k.endsWith(suffix)) continue
                    val stem = k.substring(0, k.length - suffix.length)
                    if (lower.contains(stem)) return true
                }
            }
            return false
        }

        fun blocksVod(name: String, remarks: String, type: String, area: String, tag: String, sourceName: String): Boolean =
            matchesAny(listOf(name, remarks, type, area, tag, sourceName)) || matchesGenreStem(type)

        fun blocksClass(name: String, id: String): Boolean =
            matchesAny(listOf(name, id)) || matchesGenreStem(name)

        fun blocksFilterOption(n: String, v: String, tab: String): Boolean =
            matchesAny(listOf(n, v, tab)) || matchesGenreStem(n) || matchesGenreStem(v)

        fun blocksFilterGroup(name: String, key: String): Boolean =
            matchesAny(listOf(name, key)) || matchesGenreStem(name)

        fun blocksDetail(name: String, type: String, area: String, actor: String, des: String, remarks: String): Boolean =
            matchesAny(listOf(name, type, area, actor, des, remarks))

        fun blocksSource(name: String, api: String, key: String): Boolean =
            matchesAny(listOf(name, api, key))

        /** 手动序列化为 JSON（不依赖 kotlinx @Serializable，与上游 toJsonString 对齐）。 */
        fun toJsonString(): String {
            val arr = org.json.JSONArray()
            keywords.forEach { arr.put(it) }
            return org.json.JSONObject()
                .put("enabled", enabled)
                .put("keywords", arr)
                .put("passwordHash", passwordHash)
                .toString()
        }

        companion object {
            fun defaults() = Settings(enabled = false, keywords = DEFAULT_KEYWORDS)

            /** 从 prefs 的存储 JSON 或旧版换行字符串解析（宽容 + 旧词升级）。 */
            fun fromStorage(stored: String?, enabledDefault: Boolean): Settings {
                if (stored.isNullOrBlank()) return Settings(enabledDefault, DEFAULT_KEYWORDS)
                // 新格式：JSON {"enabled":..,"keywords":[..],"passwordHash":..}
                if (stored.trimStart().startsWith("{")) {
                    return try {
                        val o = JsonRepair.parseObjectLenient(stored)
                        val enabled = if (o.has("enabled")) o.getBoolean("enabled") else enabledDefault
                        val pwd = if (o.has("passwordHash")) o.getString("passwordHash") else ""
                        val storedWords = if (o.has("keywords")) o.get("keywords") else null
                        val keywords = if (storedWords == null) {
                            DEFAULT_KEYWORDS
                        } else {
                            val raw = when (storedWords) {
                                is org.json.JSONArray -> (0 until storedWords.length()).map { storedWords.optString(it) }
                                else -> listOf(storedWords.toString())
                            }
                            upgradeLegacy(normalizeKeywords(raw))
                        }
                        Settings(enabled, keywords, pwd)
                    } catch (_: Exception) {
                        Settings(enabledDefault, DEFAULT_KEYWORDS)
                    }
                }
                // 旧格式：换行分隔的屏蔽词字符串
                val words = upgradeLegacy(normalizeKeywords(listOf(stored)))
                return Settings(enabledDefault, words)
            }

            private fun upgradeLegacy(keywords: List<String>): List<String> {
                val legacy = normalizeKeywords(LEGACY_DEFAULT_KEYWORDS)
                val isLegacy = keywords.size == legacy.size &&
                    keywords.all { w -> legacy.any { old -> old.equals(w, ignoreCase = true) } }
                return if (isLegacy) DEFAULT_KEYWORDS else keywords
            }
        }
    }
}
