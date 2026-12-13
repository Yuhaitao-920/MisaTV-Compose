package com.misatv.compose.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * 宽容 JSON 处理（逐函数对齐上游 core/utils/json_utils.dart）。
 *
 * 现实里的站点配置 / 订阅 JSON 常带注释、尾随逗号、无引号键、字符串里裸换行、
 * 错位引号；标准解析器一律失败。本模块按上游顺序做 6 类修复，再尝试解析；
 * 每步都保证字符串内部（URL 里的 `//`、正则里的 `\d`、IPv6 冒号）不被误伤。
 *
 * 组合顺序与上游 repairJsonFull 一致：
 *   错位引号 → 注释 → 尾随逗号 → 未加引号的键 → 字符串转义。
 */
object JsonRepair {

    /** 截取首尾大括号之间的 JSON 对象（对齐 trimJsonObject）。 */
    fun trimJsonObject(content: String?): String {
        if (content == null) return ""
        val t = content.trim()
        val start = t.indexOf('{')
        val end = t.lastIndexOf('}')
        return if (start >= 0 && end > start) t.substring(start, end + 1) else t
    }

    /** 剥离 JSON 注释：`//`、`/* */`，以及行首的 `#`（对齐 stripJsonComments）。 */
    fun stripJsonComments(input: String): String {
        val out = StringBuilder()
        var i = 0
        var inString = false
        var escape = false
        var lineStart = true
        while (i < input.length) {
            val c = input[i]
            val next = if (i + 1 < input.length) input[i + 1] else '\u0000'
            if (inString) {
                out.append(c)
                when {
                    escape -> escape = false
                    c == '\\' -> escape = true
                    c == '"' -> inString = false
                }
                i++
                continue
            }
            if (c == '#' && lineStart) {
                while (i < input.length && input[i] != '\n' && input[i] != '\r') i++
                continue
            }
            if (c == '"') {
                inString = true
                lineStart = false
                out.append(c)
                i++
                continue
            }
            if (c == '/' && next == '/') {
                while (i < input.length && input[i] != '\n' && input[i] != '\r') i++
                continue
            }
            if (c == '/' && next == '*') {
                i += 2
                while (i < input.length && !(input[i] == '*' && i + 1 < input.length && input[i + 1] == '/')) i++
                i += 2
                continue
            }
            out.append(c)
            lineStart = when {
                c == '\n' || c == '\r' -> true
                c != ' ' && c != '\t' -> false
                else -> lineStart
            }
            i++
        }
        return out.toString()
    }

    /** 去掉 `,]` / `,}` 里的尾随逗号（对齐 stripTrailingCommas）。 */
    fun stripTrailingCommas(input: String): String {
        val out = StringBuilder()
        var inString = false
        var escape = false
        var pending: String? = null
        for (c in input) {
            if (inString) {
                out.append(c)
                when {
                    escape -> escape = false
                    c == '\\' -> escape = true
                    c == '"' -> inString = false
                }
                continue
            }
            if (c == '"') {
                inString = true
                if (pending != null) { out.append(pending); pending = null }
                out.append(c)
                continue
            }
            if (c == ',') {
                if (pending != null) out.append(pending)
                pending = ","
                continue
            }
            if (c == ']' || c == '}') {
                pending = null
                out.append(c)
                continue
            }
            if (pending != null) {
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    pending += c
                    continue
                }
                out.append(pending)
                pending = null
            }
            out.append(c)
        }
        if (pending != null) out.append(pending)
        return out.toString()
    }

    private val ID_START = Regex("[A-Za-z_\$\u4e00-\u9fa5]")
    private val ID_PART = Regex("[A-Za-z0-9_\$\u4e00-\u9fa5-]")
    private fun isWs(c: Char) = c == ' ' || c == '\t' || c == '\n' || c == '\r'

    /** 给未加引号的对象键补上双引号（对齐 quoteUnquotedKeys）。 */
    fun quoteUnquotedKeys(input: String): String {
        val out = StringBuilder()
        var i = 0
        var inString = false
        var escape = false
        var expectKey = false
        while (i < input.length) {
            val c = input[i]
            if (inString) {
                out.append(c)
                when {
                    escape -> escape = false
                    c == '\\' -> escape = true
                    c == '"' -> inString = false
                }
                i++
                continue
            }
            if (c == '"') {
                inString = true
                expectKey = false
                out.append(c)
                i++
                continue
            }
            if (c == '{' || c == ',' || c == '}' || c == ']') {
                expectKey = true
                out.append(c)
                i++
                continue
            }
            if (isWs(c)) {
                out.append(c)
                i++
                continue
            }
            if (expectKey && ID_START.matches(c.toString())) {
                var j = i
                while (j < input.length && ID_PART.matches(input[j].toString())) j++
                var k = j
                while (k < input.length && isWs(input[k])) k++
                var end = k
                var hit = false
                if (k < input.length && input[k] == ':') {
                    hit = true
                } else if (k < input.length && input[k] == '"') {
                    var m = k + 1
                    while (m < input.length && isWs(input[m])) m++
                    if (m < input.length && input[m] == ':') { hit = true; end = m }
                }
                if (hit) {
                    out.append('"').append(input.substring(i, j)).append('"')
                    i = end
                    expectKey = false
                    continue
                }
            }
            expectKey = false
            out.append(c)
            i++
        }
        return out.toString()
    }

    /** 修正字符串内裸控制字符和非法转义（对齐 repairJsonStrings）。 */
    fun repairJsonStrings(input: String): String {
        val out = StringBuilder()
        var inString = false
        var i = 0
        val legal = "\"\\/bfnrtu"
        while (i < input.length) {
            val c = input[i]
            if (!inString) {
                if (c == '"') inString = true
                out.append(c)
                i++
                continue
            }
            if (c == '"') {
                inString = false
                out.append(c)
                i++
                continue
            }
            if (c == '\\') {
                val next = if (i + 1 < input.length) input[i + 1] else '\u0000'
                if (next == '\u0000') {
                    out.append("\\\\")
                    i++
                    continue
                }
                if (next == '\'') {
                    out.append('\'')
                    i += 2
                    continue
                }
                if (next in legal) {
                    out.append(c).append(next)
                    i += 2
                    continue
                }
                out.append("\\\\")
                i++
                continue
            }
            val code = c.code
            if (code < 0x20) {
                when (c) {
                    '\n' -> out.append("\\n")
                    '\r' -> out.append("\\r")
                    '\t' -> out.append("\\t")
                    else -> out.append("\\u").append(code.toString(16).padStart(4, '0'))
                }
                i++
                continue
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    private fun isJsonScalarLiteral(text: String): Boolean {
        if (text == "true" || text == "false" || text == "null") return true
        return text.toDoubleOrNull() != null
    }

    /** 修正错位引号：`"k":0"}` / `,style":{` / 冒号后裸标量（对齐 fixMisplacedQuotes）。 */
    fun fixMisplacedQuotes(input: String): String {
        val out = StringBuilder()
        var inString = false
        var escape = false
        // none / colon / comma / open / close / value / number / ident
        var token = "none"
        var scalar: StringBuilder? = null
        var scalarQuote = false

        fun flush() {
            if (scalar != null) {
                val text = scalar.toString()
                if (scalarQuote && !isJsonScalarLiteral(text)) {
                    out.append('"').append(text).append('"')
                    token = "value"
                } else {
                    out.append(text)
                }
                scalar = null
                scalarQuote = false
            }
        }

        fun nextSignificant(i: Int): Char {
            var j = i + 1
            while (j < input.length && isWs(input[j])) j++
            return if (j < input.length) input[j] else '\u0000'
        }

        for (i in input.indices) {
            val c = input[i]
            if (inString) {
                out.append(c)
                when {
                    escape -> escape = false
                    c == '\\' -> escape = true
                    c == '"' -> { inString = false; token = "value" }
                }
                continue
            }
            if (c == '"') {
                val next = nextSignificant(i)
                if (token == "ident" && next == ':') {
                    out.append('"').append(scalar.toString()).append('"')
                    scalar = null
                    token = "none"
                    continue
                }
                if ((token == "number" || token == "value" || token == "ident" || token == "close") &&
                    (next == ',' || next == '}' || next == ']')
                ) {
                    continue
                }
                flush()
                inString = true
                out.append(c)
                continue
            }
            if (isWs(c)) {
                flush()
                out.append(c)
                continue
            }
            if (c == '{' || c == '[' || c == '}' || c == ']' || c == ':' || c == ',') {
                flush()
                out.append(c)
                token = when (c) {
                    '{', '[' -> "open"
                    '}', ']' -> "close"
                    ':' -> "colon"
                    else -> "comma"
                }
                continue
            }
            val code = c.code
            val isDigit = (code in 0x30..0x39) || c == '.' || c == '-'
            if (token != "number" && token != "ident") {
                val afterColon = token == "colon"
                flush()
                token = if (isDigit) "number" else "ident"
                scalarQuote = afterColon
            }
            (scalar ?: StringBuilder().also { scalar = it }).append(c)
        }
        flush()
        return out.toString()
    }

    /** 组合修复全部 5 类问题（对齐 repairJsonFull）。 */
    fun repairFull(input: String): String {
        val fixed = fixMisplacedQuotes(input)
        val noComments = stripJsonComments(fixed)
        val noCommas = stripTrailingCommas(noComments)
        val keys = quoteUnquotedKeys(noCommas)
        return repairJsonStrings(keys)
    }

    /** 宽容解析成 JSONObject；逐级尝试修复，全部失败抛异常（对齐 parseJsonLenient）。 */
    fun parseObjectLenient(text: String): JSONObject {
        val raw = trimJsonObject(text)
        if (raw.isEmpty()) throw IllegalArgumentException("空 JSON")
        try { return JSONObject(raw) } catch (_: Exception) {}
        val candidates = listOf<(String) -> String>(
            { stripJsonComments(it) },
            { stripTrailingCommas(stripJsonComments(it)) },
            { quoteUnquotedKeys(stripTrailingCommas(stripJsonComments(it))) },
            { repairFull(it) },
        )
        for (candidate in candidates) {
            try { return JSONObject(candidate(raw)) } catch (_: Exception) {}
        }
        val head = raw.substring(0, minOf(80, raw.length))
        throw IllegalArgumentException("不是合法 JSON 对象：$head")
    }

    /** 宽容解析成任意 JSON 元素（对象或数组），修复失败抛异常。 */
    fun parseLenient(text: String): Any {
        val raw = text.trim()
        try { return if (raw.startsWith("{")) JSONObject(raw) else JSONArray(raw) } catch (_: Exception) {}
        val repaired = repairFull(raw)
        return if (repaired.trim().startsWith("{")) JSONObject(repaired) else JSONArray(repaired)
    }
}
