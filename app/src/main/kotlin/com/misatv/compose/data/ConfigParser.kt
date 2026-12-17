package com.misatv.compose.data

import android.util.Base64
import com.misatv.compose.RuntimeLog
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.jsonObject

/**
 * TVBox 订阅配置解析增强（逐函数对齐上游 services/config_parser.dart 的可移植核心）。
 *
 * 现实订阅不总是裸 JSON：潇洒系返回 hex(`$#key#$`+AES-CBC 密文+13 字节 IV)，
 * 饭太硬把 JSON base64 追加在图片末尾，还有整段 base64/带 BOM/前后垃圾字符。
 * 本地此前直接 parseToJsonElement(text)，这类订阅一律导入失败。
 *
 * 本模块只做「解码成可解析 JSON 文本 + 相对路径转绝对 + 多仓识别 + 导入报告」，
 * 不替换本地现有的 sites 解析（parseSite），保持向后兼容。
 */
object ConfigParser {
    private const val TAG = "ConfigParser"

    /** 导入结果报告（对齐上游 ImportReport）。 */
    data class ImportReport(
        val total: Int = 0,
        val ok: Int = 0,
        val skipped: Int = 0,
        val degraded: Int = 0,
        val warnings: List<String> = emptyList(),
    )

    private fun hexVal(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    private fun hexBytes(hex: String): ByteArray? {
        if (hex.length % 2 != 0) return null
        val out = ByteArray(hex.length / 2)
        var i = 0
        while (i < out.size) {
            val hi = hexVal(hex[i * 2]); val lo = hexVal(hex[i * 2 + 1])
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
            i++
        }
        return out
    }

    /** 整段 base64（含 URL-safe）包着的 JSON，能解出就返回明文，否则原样。 */
    fun decodeBase64Payload(body: String): String {
        val trimmed = body.trim()
        if (trimmed.isEmpty() || trimmed.contains('{') || trimmed.contains('[')) return body
        val compact = trimmed.replace(Regex("\\s+"), "")
        if (compact.length < 24 || compact.length % 4 == 1) return body
        if (!Regex("^[A-Za-z0-9+/_=-]+$").matches(compact)) return body
        val padded = compact.replace('-', '+').replace('_', '/')
            .let { if (it.length % 4 == 0) it else it.padEnd(it.length + (4 - it.length % 4), '=') }
        return try {
            val decoded = String(Base64.decode(padded, Base64.DEFAULT), StandardCharsets.UTF_8).trim()
            if (decoded.contains('{') || decoded.contains('[')) decoded else body
        } catch (_: Throwable) {
            body
        }
    }

    /** base64 追加在图片末尾（JPEG + 17KB base64）：从尾部找能解出 sites/urls 的连续段。 */
    private fun decodeEmbeddedBase64Payload(body: String): String {
        if (body.isEmpty()) return body
        val matches = Regex("[A-Za-z0-9+/=]{64,}").findAll(body).toList()
        for (m in matches.asReversed()) {
            var text = m.value
            while (text.length % 4 != 0 && text.isNotEmpty()) text = text.dropLast(1)
            val decoded = try {
                String(Base64.decode(text, Base64.DEFAULT), StandardCharsets.UTF_8)
            } catch (_: Throwable) { continue }
            if (decoded.contains('{') && (decoded.contains("\"sites\"") || decoded.contains("\"urls\""))) {
                return decoded
            }
        }
        return body
    }

    /** 潇洒系 wire format：hex(`$#key#$`+AES-CBC/PKCS7 密文+13 字节 IV)，key/IV 右补 '0' 到 16 字节。 */
    private fun decodeCbcPayload(body: String): String {
        val compact = body.trim().replace(Regex("\\s+"), "")
        if (compact.length < 64 || compact.length % 2 != 0) return body
        if (!Regex("^[0-9a-fA-F]+$").matches(compact)) return body
        val bytes = hexBytes(compact) ?: return body
        if (bytes.size < 42 || bytes[0] != 0x24.toByte() || bytes[1] != 0x23.toByte()) return body // "$#"
        var sep = -1
        var i = 2
        while (i + 1 < bytes.size) {
            if (bytes[i] == 0x23.toByte() && bytes[i + 1] == 0x24.toByte()) { sep = i; break } // "#$"
            i++
        }
        if (sep < 0) return body
        val keyBytes = bytes.copyOfRange(2, sep)
        val payload = bytes.copyOfRange(sep + 2, bytes.size)
        if (keyBytes.isEmpty() || keyBytes.size > 16) return body
        if (keyBytes.any { it < 0x21 || it > 0x7e }) return body
        if (payload.size < 16 + 13) return body
        val cipherBytes = payload.copyOfRange(0, payload.size - 13)
        val ivBytes = payload.copyOfRange(payload.size - 13, payload.size)
        if (cipherBytes.isEmpty() || cipherBytes.size % 16 != 0) return body
        return try {
            val key = ByteArray(16) { 0x30.toByte() }.also { keyBytes.copyInto(it) }
            val iv = ByteArray(16) { 0x30.toByte() }.also { ivBytes.copyInto(it) }
            val cipher = Cipher.getInstance("AES/CBC/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            val out = cipher.doFinal(cipherBytes)
            if (out.isEmpty()) return body
            val pad = out.last().toInt() and 0xff
            if (pad < 1 || pad > 16 || pad > out.size) return body
            if ((out.size - pad until out.size).any { (out[it].toInt() and 0xff) != pad }) return body
            val text = String(out.copyOfRange(0, out.size - pad), StandardCharsets.UTF_8).trim()
            if (text.startsWith('{') || text.startsWith('[')) text else body
        } catch (_: Throwable) {
            body
        }
    }

    /** 订阅载体统一解码入口：内嵌 base64 → CBC → 整段 base64。 */
    fun decodePayload(body: String): String {
        val embedded = decodeEmbeddedBase64Payload(body)
        if (embedded !== body) return embedded
        val cbc = decodeCbcPayload(body)
        if (cbc !== body) return cbc
        return decodeBase64Payload(body)
    }

    /**
     * 对齐上游 config_parser.dart::decodeUrlSubscription（12-17 fix/import #74）：
     * 苹果 CMS 采集接口（如 /api.php/provide/vod 或 /api.php/provide/vod/?ac=list）
     * 直接返回的是当天影片列表 `{"code":1,"list":[...],"class":[...]}`，
     * 不是 TVBox 配置。若按普通订阅导入，会把 list 里的影片当站点解析而失败；
     * 更糟的是把它当订阅快照保存后，每次刷新都产生无意义的历史版本。
     *
     * 本函数先按载体解码，再判定是否为 CMS 影片接口；是则只合成一个 type=1 的
     * CMS 站点定义（api 即原采集地址，key 用 api 的 sha256 保证刷新稳定），
     * 让后续首页/分类/详情/搜索走本地已有的 CmsSource 通路。其它形态原样返回。
     *
     * @param raw  订阅原文（可能带 base64/CBC 载体）
     * @param url  订阅地址，用于归一化出 api 与站点名（host）
     */
    fun decodeUrlSubscription(raw: String, url: String): String {
        val body = decodePayload(raw)
        // 必须是以 { 开头的对象且含 "list" 字段，才是苹果 CMS 影片接口形态。
        if (!body.contains("\"list\"") || !body.trimStart().startsWith('{')) return body
        val api = UrlUtils.normalizeHostUrl(url)
        val uri = try {
            URI.create(api)
        } catch (_: Throwable) {
            return body
        }
        if ((uri.scheme != "http" && uri.scheme != "https") || uri.host.isNullOrEmpty()) return body
        val root = try {
            AppJson.parseToJsonElement(body) as? kotlinx.serialization.json.JsonObject
        } catch (_: Throwable) {
            return body
        } ?: return body
        // 正经 TVBox 配置（含 sites/lives/live/urls/storeHouse）优先，别误判成 CMS。
        val configKeys = listOf("sites", "lives", "live", "urls", "storeHouse")
        if (configKeys.any { root.containsKey(it) }) return body
        // code 存在且不是 1 → 接口报错，不导入。
        root["code"]?.let {
            val code = (it as? kotlinx.serialization.json.JsonPrimitive)?.content
                ?: it.toString().trim('"')
            if (code != "1") return body
        }
        val list = root["list"] as? kotlinx.serialization.json.JsonArray ?: return body
        val classes = root["class"] as? kotlinx.serialization.json.JsonArray
        val hasClasses = classes?.any { c ->
            val obj = c as? kotlinx.serialization.json.JsonObject ?: return@any false
            obj.containsKey("type_id") &&
                (obj["type_name"] as? kotlinx.serialization.json.JsonPrimitive)?.content != null
        } == true
        val hasVideos = list.any { v ->
            val obj = v as? kotlinx.serialization.json.JsonObject ?: return@any false
            obj.containsKey("vod_id") &&
                (obj["vod_name"] as? kotlinx.serialization.json.JsonPrimitive)?.content != null
        }
        // 只认 /provide/vod 采集接口，或带 class 分类表的影片页；纯 JSON 列表不导入。
        val isVodApi = Regex("/provide/vod/?$", RegexOption.IGNORE_CASE).containsMatchIn(uri.path ?: "")
        if (!isVodApi && !hasClasses) return body
        if (!hasVideos && !(isVodApi && hasClasses && list.isEmpty())) return body
        val key = "cms_" + sha256Hex(api)
        val site = kotlinx.serialization.json.JsonObject(
            mapOf(
                "key" to kotlinx.serialization.json.JsonPrimitive(key),
                "name" to kotlinx.serialization.json.JsonPrimitive(uri.host),
                "type" to kotlinx.serialization.json.JsonPrimitive(1),
                "api" to kotlinx.serialization.json.JsonPrimitive(api),
            )
        )
        val out = kotlinx.serialization.json.JsonObject(
            mapOf("sites" to kotlinx.serialization.json.JsonArray(listOf(site)))
        )
        RuntimeLog.log("Import", "识别苹果 CMS 采集接口，合成 type=1 站点 key=$key api=$api")
        return out.toString()
    }

    /** SHA-256 十六进制（对齐上游 crypto.sha256.convert(utf8.encode(api))）。 */
    private fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    /** 取最外层 JSON 对象/数组片段，丢掉前后 HTML/垃圾字符。 */
    fun trimJsonObject(text: String): String {
        val startObj = text.indexOf('{'); val startArr = text.indexOf('[')
        val start = when {
            startObj < 0 -> startArr
            startArr < 0 -> startObj
            else -> minOf(startObj, startArr)
        }
        if (start < 0) return ""
        val open = text[start]
        val close = if (open == '{') '}' else ']'
        var depth = 0; var inStr = false; var esc = false
        for (i in start until text.length) {
            val c = text[i]
            if (inStr) {
                if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false
                continue
            }
            when (c) {
                '"' -> inStr = true
                open -> depth++
                close -> { depth--; if (depth == 0) return text.substring(start, i + 1) }
            }
        }
        return ""
    }

    /** 把订阅里的相对路径按订阅地址解析成绝对地址（ext 里 "./x" / "../x" / "$$$./x"）。 */
    fun fixContentPath(content: String, baseUrl: String): String {
        if (baseUrl.isBlank() || !Regex("^https?://", RegexOption.IGNORE_CASE).matches(baseUrl)) return content
        val dir = baseUrl.substring(0, baseUrl.lastIndexOf('/') + 1)
        if (dir.isEmpty()) return content
        fun resolve(rel: String) = try { URI.create(dir).resolve(rel).toString() } catch (_: Throwable) { dir }
        val dot = resolve("./"); val dotDot = resolve("../"); val sep = "\$\$\$"
        return content
            .replace("\"./", "\"$dot").replace("\"../", "\"$dotDot")
            .replace("'./", "'$dot").replace("'../", "'$dotDot")
            .replace("${sep}./", "$sep$dot").replace("${sep}../", "$sep$dotDot")
    }

    /**
     * issue #74 / 对齐上游 node_cat_vod.dart `flattenCatVodConfig`：
     * 猫源 CatVodOpen `/config` 返回的是**分区结构**
     * `{"video":{"sites":[...]},"read":{...},"comic":{...},"music":{...},"pan":{...}}`，
     * 而订阅导入只认根级 `sites`。不压平的话用户看到的就是「导入转圈后失败 / 站点一个都没有」。
     *
     * 兼容三种形态：① 标准猫源分区；② 已压平的根级 sites；③ `{config:{sites:{list:[...]}}}` 包装。
     * 同时把 `/spider/<key>/<type>` 的相对 api 改写成 `nodecat://<id>/spider/...`，
     * 并剥掉 `/full-config` 拼出的 `http://127.0.0.1:<port>/spider/...` 绝对地址。
     *
     * 注：本地无随包 Node 运行时（平台限制，与上游 TV 包一致），故 nodecat:// 站点导入后
     * 只是「可见、可选」，真正取链会给出明确诊断，不会伪装成可用源。
     *
     * @param rawText 订阅原始文本（已是 JSON）
     * @return 压平后的 JSON 文本；未发生压平则返回原文（引用相等判断由调用方用 !== 无效，改用 == 比较内容）
     */
    fun flattenCatVodConfig(rawText: String): String {
        val root = try {
            AppJson.parseToJsonElement(rawText).jsonObject
        } catch (_: Throwable) {
            return rawText
        }
        // 已有根级 sites 且非空，或完全不是分区结构 → 不处理。
        val hasRootSites = (root["sites"] as? kotlinx.serialization.json.JsonArray)?.isNotEmpty() == true
        val sectionKeys = listOf("video", "read", "comic", "music", "pan")
        val hasSection = sectionKeys.any { (root[it] as? kotlinx.serialization.json.JsonObject)?.containsKey("sites") == true }
        val wrapper = root["config"] as? kotlinx.serialization.json.JsonObject
        val wrapperSites = wrapper?.get("sites")
        val hasWrapper = wrapperSites is kotlinx.serialization.json.JsonArray ||
            (wrapperSites as? kotlinx.serialization.json.JsonObject)?.containsKey("list") == true
        if (hasRootSites || (!hasSection && !hasWrapper)) return rawText

        val passthrough = listOf(
            "parses", "lives", "live", "spider", "flags", "hosts", "headers",
            "wallpaper", "danmaku", "doh", "ads", "proxy", "rules", "jarCache",
        )
        // 猫源 id：优先用配置里的 id，否则用视频分区的 key 列表哈希派生（稳定值即可）。
        val id = (root["id"]?.toString()?.trim('"') ?: "catvod").ifBlank { "catvod" }
        val seen = mutableSetOf<String>()
        val sites = mutableListOf<kotlinx.serialization.json.JsonObject>()
        fun addSites(raw: kotlinx.serialization.json.JsonElement?) {
            val arr = raw as? kotlinx.serialization.json.JsonArray ?: return
            for (el in arr) {
                val obj = el as? kotlinx.serialization.json.JsonObject ?: continue
                val key = (obj["key"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim().orEmpty()
                if (key.isEmpty() || !seen.add(key)) continue
                // api 改写：127.0.0.1/localhost:<port>/spider/... → /spider/...；空 api 按 key 补。
                val mutable = obj.toMutableMap()
                var api = (mutable["api"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim().orEmpty()
                val abs = Regex("^https?://(?:127\\.0\\.0\\.1|localhost):\\d+(/spider/.*)$", RegexOption.IGNORE_CASE)
                    .find(api)
                if (abs != null) api = abs.groupValues[1].trim()
                if (api.isEmpty()) {
                    var k = key
                    if (k.startsWith("nodejs_", true)) k = k.substring(7)
                    val t = (mutable["type"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: 3
                    if (k.isNotEmpty()) api = "/spider/$k/$t"
                }
                if (api.startsWith("/spider/", true)) api = "nodecat://$id$api"
                if (api.isNotEmpty()) mutable["api"] = kotlinx.serialization.json.JsonPrimitive(api)
                if (!mutable.containsKey("type")) mutable["type"] = kotlinx.serialization.json.JsonPrimitive(3)
                sites.add(kotlinx.serialization.json.JsonObject(mutable))
            }
        }
        sectionKeys.forEach { sec ->
            val section = root[sec] as? kotlinx.serialization.json.JsonObject ?: return@forEach
            addSites(section["sites"])
        }
        addSites(root["sites"])
        if (wrapperSites is kotlinx.serialization.json.JsonArray) addSites(wrapperSites)
        if (wrapperSites is kotlinx.serialization.json.JsonObject) addSites(wrapperSites["list"])
        if (sites.isEmpty()) return rawText

        val out = mutableMapOf<String, kotlinx.serialization.json.JsonElement>()
        passthrough.forEach { key -> root[key]?.let { out[key] = it } }
        out["sites"] = kotlinx.serialization.json.JsonArray(sites)
        RuntimeLog.log("Import", "猫源分区配置已压平：${sites.size} 个站点 → nodecat://（id=$id）")
        return kotlinx.serialization.json.JsonObject(out).toString()
    }

    /** gzip 解压（部分订阅返回 gzip body 但被当文本读）。 */
    fun gunzipIfNeeded(bytes: ByteArray): String = try {
        GZIPInputStream(bytes.inputStream()).use { it.readBytes() }.let { String(it, StandardCharsets.UTF_8) }
    } catch (_: Throwable) {
        String(bytes, StandardCharsets.UTF_8)
    }

    /** 组装导入报告：ok / skipped（已删墓碑或无效）/ degraded。 */
    fun buildReport(total: Int, ok: Int, skipped: Int, warnings: List<String> = emptyList()): ImportReport =
        ImportReport(total, ok, skipped, (total - ok - skipped).coerceAtLeast(0), warnings)
}
