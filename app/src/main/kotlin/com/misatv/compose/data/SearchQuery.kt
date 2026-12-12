package com.misatv.compose.data

/**
 * 结构化搜索语法（逐函数对齐上游 services/matching/search_query.dart）。
 *
 * 本项目搜索是「一个关键词广播给所有源」：CMS 接口只接受 wd 关键词、蜘蛛同理，
 * 因此 year/type/area 等条件只能取回结果后就地过滤，不下推源站。
 *
 * 支持语法（中英文冒号都认、字段名大小写不敏感）：
 *   year:2024            精确年份
 *   year:2020-2024       年份区间（-/../~/至/到，可写反、可半开区间）
 *   type:电影            类型包含（可重复，多个之间是「或」）
 *   area:大陆            地区包含（可重复，或）
 *   -词                  排除含该词的结果
 *
 * 刻意不做 site: ——搜索页已用 @源名 收窄 scope，再实现会出现两套语义打架。
 * 未识别的 xxx:yyy 不当语法，原样留在关键词里（搜 http:// 或带冒号片名不被误吃）。
 * 缺失 year/type/area 元数据的结果一律放行：很多 CMS 源不带这些字段，
 * 严格过滤会让用户看到「0 条」，比不精确结果更糟。
 */
data class StructuredQuery(
    val raw: String,
    val keyword: String,
    val year: Int? = null,
    val yearMin: Int? = null,
    val yearMax: Int? = null,
    val types: List<String> = emptyList(),
    val areas: List<String> = emptyList(),
    val excludes: List<String> = emptyList(),
) {
    val isEmpty: Boolean get() = keyword.isEmpty()

    val hasFilters: Boolean
        get() = year != null || yearMin != null || yearMax != null ||
            types.isNotEmpty() || areas.isNotEmpty() || excludes.isNotEmpty()

    /** 生效条件的一行摘要，给搜索页顶部提示条用；没有条件返回空串。 */
    val filterSummary: String
        get() {
            val parts = mutableListOf<String>()
            if (year != null) {
                parts.add(year.toString())
            } else if (yearMin != null || yearMax != null) {
                parts.add("${yearMin ?: ""}–${yearMax ?: ""}")
            }
            if (types.isNotEmpty()) parts.add(types.joinToString("/"))
            if (areas.isNotEmpty()) parts.add(areas.joinToString("/"))
            if (excludes.isNotEmpty()) parts.add("排除 ${excludes.joinToString(" ") { "-$it" }}")
            return parts.joinToString(" · ")
        }

    /** 该结果是否通过过滤。缺失元数据一律放行（见文件头说明）。 */
    fun accepts(name: String, year: String = "", type: String = "", area: String = ""): Boolean {
        val lowerName = name.lowercase()
        for (word in excludes) {
            if (lowerName.contains(word.lowercase())) return false
        }
        val itemYear = Regex("\\d{4}").find(year)?.value?.toIntOrNull()
        if (this.year != null) {
            if (itemYear != null && itemYear != this.year) return false
        } else if (yearMin != null || yearMax != null) {
            if (itemYear != null) {
                if (yearMin != null && itemYear < yearMin!!) return false
                if (yearMax != null && itemYear > yearMax!!) return false
            }
        }
        if (types.isNotEmpty() && type.isNotBlank()) {
            val haystack = type.lowercase()
            if (!types.any { haystack.contains(it.lowercase()) }) return false
        }
        if (areas.isNotEmpty() && area.isNotBlank()) {
            val haystack = area.lowercase()
            if (!areas.any { haystack.contains(it.lowercase()) }) return false
        }
        return true
    }
}

object SearchQuery {
    private val FIELD_ALIASES = mapOf(
        "year" to "year", "年份" to "year",
        "type" to "type", "类型" to "type",
        "area" to "area", "地区" to "area",
    )

    /** 解析用户输入；清洗掉语法标记后留下真正发给源站的关键词。 */
    fun parse(rawInput: String): StructuredQuery {
        val input = rawInput.trim()
        if (input.isEmpty()) return StructuredQuery(raw = "", keyword = "")

        val keywords = mutableListOf<String>()
        val types = mutableListOf<String>()
        val areas = mutableListOf<String>()
        val excludes = mutableListOf<String>()
        var exactYear: Int? = null
        var yearMin: Int? = null
        var yearMax: Int? = null

        // 先按空白切，再逐个判断是否是 字段:值；值里允许空白以外的任意字符。
        for (token in input.split(Regex("\\s+"))) {
            if (token.isEmpty()) continue
            // 排除词 -广告；单独的 - 视作普通关键词。
            if (token.length > 1 && token.startsWith("-") && !token.startsWith("--")) {
                val word = token.substring(1).trim().lowercase()
                if (word.isNotEmpty()) excludes.add(word)
                continue
            }
            val sep = fieldSeparatorIndex(token)
            if (sep > 0) {
                val field = FIELD_ALIASES[token.substring(0, sep).lowercase()]
                val value = token.substring(sep + 1).trim()
                if (field != null && value.isNotEmpty()) {
                    when (field) {
                        "year" -> {
                            val parsed = parseYear(value)
                            if (parsed != null) {
                                exactYear = parsed.first
                                yearMin = parsed.second
                                yearMax = parsed.third
                                continue
                            }
                        }
                        "type" -> { splitMulti(value).forEach { types.add(it.lowercase()) }; continue }
                        "area" -> { splitMulti(value).forEach { areas.add(it.lowercase()) }; continue }
                    }
                    // 字段名合法但值解析不了（如 year:abcd）：退回关键词，不静默吞掉。
                }
            }
            keywords.add(token)
        }

        return StructuredQuery(
            raw = input,
            keyword = keywords.joinToString(" ").trim(),
            year = exactYear,
            yearMin = yearMin,
            yearMax = yearMax,
            types = types,
            areas = areas,
            excludes = excludes,
        )
    }

    /** 找字段分隔位置（半角 : 或全角 ：）；只看第一个且要求前面是合法字段名，
     *  因此 http://x 这类冒号不会被误判成字段。 */
    private fun fieldSeparatorIndex(token: String): Int {
        val half = token.indexOf(':')
        val full = token.indexOf('：')
        val index = when {
            half < 0 -> full
            full < 0 -> half
            else -> minOf(half, full)
        }
        if (index <= 0) return -1
        return if (FIELD_ALIASES.containsKey(token.substring(0, index).lowercase())) index else -1
    }

    /** year: 取值 → (exact, min, max)；2024 / 2020-2024 / 2020.. / ..2024 等。 */
    private fun parseYear(value: String): Triple<Int?, Int?, Int?>? {
        if (Regex("^(\\d{4})$").matches(value)) {
            val y = value.toIntOrNull() ?: return null
            return Triple(y, null, null)
        }
        val range = Regex("^(\\d{4})\\s*(?:-|\\.\\.|~|～|至|到)\\s*(\\d{4})$").find(value)
        if (range != null) {
            var a = range.groupValues[1].toIntOrNull() ?: return null
            var b = range.groupValues[2].toIntOrNull() ?: return null
            if (a > b) { val t = a; a = b; b = t } // 容忍写反
            return Triple(null, a, b)
        }
        val openMin = Regex("^(\\d{4})\\s*(?:\\.\\.|~|至|到)\\s*$").find(value)
        if (openMin != null) return Triple(null, openMin.groupValues[1].toIntOrNull(), null)
        val openMax = Regex("^(?:\\.\\.|~|至|到)\\s*(\\d{4})$").find(value)
        if (openMax != null) return Triple(null, null, openMax.groupValues[1].toIntOrNull())
        return null
    }

    /** 多值分隔：type:电影,电视剧 / type:电影/电视剧。 */
    private fun splitMulti(value: String): List<String> =
        value.split(Regex("[,/、|]")).map { it.trim() }.filter { it.isNotEmpty() }
}
