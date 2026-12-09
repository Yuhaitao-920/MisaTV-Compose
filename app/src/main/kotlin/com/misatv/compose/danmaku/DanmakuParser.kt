package com.misatv.compose.danmaku

import com.misatv.compose.data.AppJson
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** B 站弹幕解析（XML + 新版 JSON），对齐上游 danmaku_xml.dart。 */
internal object DanmakuParser {
    private val selfClosingD = Regex("""<d\s+([^>]*?)\s*/>""")
    private val dElement = Regex("""<d\s+([^>]*)>([\s\S]*?)</d>""")
    private val pAttr = Regex("""(?:^|\s)p\s*=\s*(?:"([^"]*)"|'([^']*)')""")
    private val cdata = Regex("""<!\[CDATA\[([\s\S]*?)]]>""")
    private val leadingFloat = Regex("""^\s*[+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?""")
    private val leadingInt = Regex("""^\s*([+-]?\d+)""")

    fun unescapeXml(s: String): String = s
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")

    private fun parseFloat(s: String): Double? =
        leadingFloat.find(s)?.value?.trim()?.toDoubleOrNull()

    private fun parseInt(s: String): Int? =
        leadingInt.find(s)?.groupValues?.get(1)?.toIntOrNull()

    private fun toType(mode: Int): String? = when (mode) {
        1, 2, 3, 6 -> "scroll"
        4 -> "bottom"
        5 -> "top"
        else -> null
    }

    private fun toHexColor(n: Int): String {
        val hex = (n and 0xFFFFFFFF.toInt()).toUInt().toString(16).padStart(6, '0')
        return "#" + hex.takeLast(6)
    }

    fun parseXml(xml: String): List<DanmakuItem> {
        val out = mutableListOf<DanmakuItem>()
        // 自闭合 <d .../> 统一成空对，避免正则吞后续弹幕
        val normalized = xml.replace(selfClosingD, "")
        for (m in dElement.findAll(normalized)) {
            val attrs = m.groupValues[1]
            val pm = pAttr.find(attrs) ?: continue
            val p = (pm.groupValues[1].ifBlank { pm.groupValues[2] }).split(",")
            val time = parseFloat(p.getOrNull(0) ?: "") ?: continue
            if (!time.isFinite()) continue
            val mode = parseInt(p.getOrNull(1) ?: "") ?: 0
            val type = toType(mode) ?: continue
            val sizeRaw = parseInt(p.getOrNull(2) ?: "") ?: 25
            val size = (if (sizeRaw == 0) 25 else sizeRaw).coerceIn(12, 40)
            val color = toHexColor(parseInt(p.getOrNull(3) ?: "") ?: 0)
            var text = cdata.replace(m.groupValues[2]) { it.groupValues[1] }
            text = unescapeXml(text).replace("\r", "")
            if (text.isBlank()) continue
            out.add(DanmakuItem(time, type, text, size, color))
        }
        return out
    }

    fun parseJson(jsonText: String): List<DanmakuItem> {
        val root = runCatching { AppJson.parseToJsonElement(jsonText) }.getOrNull() ?: return emptyList()
        val arr = when {
            root is kotlinx.serialization.json.JsonArray -> root
            root is kotlinx.serialization.json.JsonObject && root["comments"] is kotlinx.serialization.json.JsonArray ->
                root["comments"]!!.jsonArray
            else -> return emptyList()
        }
        val out = mutableListOf<DanmakuItem>()
        for (el in arr) {
            if (el !is kotlinx.serialization.json.JsonObject) continue
            val p = el["p"]?.jsonPrimitive?.content ?: continue
            val attrs = p.split(",")
            val time = parseFloat(attrs.getOrNull(0) ?: "") ?: continue
            if (!time.isFinite()) continue
            val type = toType(parseInt(attrs.getOrNull(1) ?: "") ?: 0) ?: continue
            val color = toHexColor(parseInt(attrs.getOrNull(2) ?: "") ?: 0xFFFFFF)
            val text = el["m"]?.jsonPrimitive?.content.orEmpty()
            if (text.isBlank()) continue
            out.add(DanmakuItem(time, type, text, 25, color))
        }
        return out
    }

    /** 按首字符探测：'<' 走 XML，否则 JSON。 */
    fun parseResponse(text: String): List<DanmakuItem> {
        val t = text.trim()
        if (t.isEmpty()) return emptyList()
        return if (t.startsWith("<")) parseXml(t) else parseJson(t)
    }
}
