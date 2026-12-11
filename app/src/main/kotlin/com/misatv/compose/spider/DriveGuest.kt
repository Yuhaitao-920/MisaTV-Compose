package com.misatv.compose.spider

import com.misatv.compose.RuntimeLog
import com.misatv.compose.data.AppJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 网盘「免登录（游客态）」直链解析 —— 1:1 移植上游 yagami-hue/MisaTV：
 *   lib/services/drive/drive_descriptor.dart + quark_guest.dart + uc_guest.dart
 *   (+ quark_native.dart / uc_native.dart 的分享描述符解析部分)。
 *
 * 与账号链路并列：账号链路必须带已登录 Cookie，这里**全程不带任何 Cookie**，
 * 只读分享、不转存、不写用户网盘。链路（游客三步）：
 *   1. POST /share/sharepage/token    { pwd_id, passcode } → data.stoken
 *   2. GET  /share/sharepage/detail   递归列目录 → fid / share_fid_token
 *   3. 夸克：GET rich_text/preview（h5 入口）；失败回退 video/preview 三组入口
 *      UC  ：POST /file/download?pr=UCBrowser&fr=wechat（fids_token 字段）
 *
 * ★ 播放请求头与账号链路完全不同：游客直链**不能带 Cookie**（夸克连 Referer
 *   都不能带），否则 CDN 403。返回的 headers 会内联到直链 URL（`@...`），由
 *   PlayerHub.splitUrlHeaders 拆出后注入 DataSource。
 */
internal object DriveGuest {
    private const val TAG = "DriveGuest"

    // ── 公共常量 ─────────────────────────────────────────────────────────
    /** 夸克游客 UA：普通桌面浏览器（免登录接口认这个，不能用客户端 UA）。 */
    const val GUEST_BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    /** UC 免登录 UA：UC 网盘客户端（换成普通浏览器 UA 会被判非法请求）。 */
    const val GUEST_CLIENT_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) uc-cloud-drive/2.5.20 Chrome/100.0.4896.160 " +
            "Electron/18.3.5.4-b478491100 Safari/537.36 Channel/pckk_other_ch"

    /** 游客直链播放头：夸克不带 Cookie / Referer。 */
    val QUARK_PLAY_HEADERS = linkedMapOf(
        "User-Agent" to GUEST_BROWSER_UA,
        "Accept" to "*/*",
        "Accept-Encoding" to "identity",
    )

    /** UC 播放头：UC 客户端 UA + Referer，不带 Cookie。 */
    val UC_PLAY_HEADERS = linkedMapOf(
        "User-Agent" to GUEST_CLIENT_UA,
        "Referer" to "https://drive.uc.cn/",
        "Accept" to "*/*",
        "Accept-Encoding" to "identity",
    )

    /** 取链结果。 */
    data class Link(
        val ok: Boolean,
        val url: String = "",
        val headers: Map<String, String> = emptyMap(),
        val reason: String = "",
    ) {
        companion object {
            fun failed(reason: String) = Link(ok = false, reason = reason)
        }
    }

    // ── 传输层（OkHttp 同步，短连接 + 超时） ──────────────────────────────
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /** 一次游客响应：status + body + contentType。 */
    private data class Resp(val status: Int, val text: String, val contentType: String) {
        val json: JsonObject? get() = runCatching {
            when (val e = AppJson.parseToJsonElement(text)) {
                is JsonObject -> e
                else -> null
            }
        }.getOrNull()

        val code: Int? get() = json?.let { j -> guestInt(j["code"]) }

        /** 业务成功：HTTP 200 且 code == 0。 */
        val ok: Boolean get() = status == 200 && code == 0

        val errorText: String get() {
            val message = json?.let { guestStr(it["message"]) }.orEmpty()
            if (message.isNotEmpty()) return message
            return code?.let { "code=$it" } ?: "HTTP $status"
        }

        val looksLikeHtml: Boolean
            get() = contentType.contains("text/html", true) || text.trimStart().startsWith("<")
    }

    private fun send(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
        contentType: String? = null,
    ): Resp = try {
        val builder = Request.Builder().url(url)
        headers.forEach { (k, v) -> builder.header(k, v) }
        val req = if (body != null && method == "POST") {
            val ct = (contentType ?: "application/json; charset=utf-8").toMediaType()
            builder.post(body.toRequestBody(ct)).build()
        } else {
            builder.build()
        }
        client.newCall(req).execute().use { res ->
            val text = res.body?.string().orEmpty()
            Resp(res.code, text, res.header("Content-Type") ?: "")
        }
    } catch (e: Exception) {
        Resp(0, "", "").also { RuntimeLog.warn(TAG, "request failed ${brief(e)}") }
    }

    // ── 全局串行锁：分享会话（stoken / 目录遍历）是共享状态机 ──────────────
    private val quarkMutex = Mutex()
    private val ucMutex = Mutex()

    // ── 会话级负缓存：游客接口无 SLA，失败一次后再打只会再失败 ─────────────
    private val guestDead = mutableSetOf<String>()

    /** 供外部判断某分享本会话是否已判失败。 */
    @Synchronized
    fun isDead(key: String) = guestDead.contains(key)

    @Synchronized
    private fun markDead(key: String) { guestDead.add(key) }

    // ── 描述符解析（对齐 drive_descriptor.dart + 短键映射） ────────────────
    private val descriptorKeyRe = Regex("^(quark|uc|baidu|115|ali|alipan)@([A-Za-z0-9_+/=-]+)$")
    private val bareBase64Re = Regex("^[A-Za-z0-9_+/=-]+$")

    private data class Descriptor(val provider: String, val data: JsonObject)

    private fun decodeBase64Json(source: String): JsonObject? {
        val b64 = source.replace('-', '+').replace('_', '/')
        val mod = b64.length % 4
        val padded = when (mod) {
            2 -> b64 + "=="
            3 -> b64 + "="
            else -> b64
        }
        return runCatching {
            val bytes = java.util.Base64.getDecoder().decode(padded)
            val text = String(bytes, Charsets.UTF_8)
            AppJson.parseToJsonElement(text) as? JsonObject
        }.getOrNull()
    }

    private val nestedShortKeyMap = mapOf(
        "quark" to mapOf("a" to "fileId", "b" to "fileToken", "c" to "shareId", "d" to "stoken", "e" to "name"),
        "uc" to mapOf("a" to "fileId", "b" to "fileToken", "c" to "shareId", "d" to "stoken", "e" to "name"),
    )

    private fun decodeNestedEnvelope(raw: String): Descriptor? {
        val s = raw.trim()
        if (s.isEmpty() || s.contains('@') || !bareBase64Re.matches(s)) return null
        val outer = decodeBase64Json(s) ?: return null
        val providerRaw = (outer["a"] as? JsonPrimitive)?.content ?: return null
        val provider = providerRaw.trim().lowercase()
        if (provider !in setOf("quark", "uc", "baidu", "115", "ali", "alipan", "thunder")) return null
        val innerRaw = (outer["b"] as? JsonPrimitive)?.content ?: return null
        if (innerRaw.isBlank()) return null
        val inner = runCatching { AppJson.parseToJsonElement(innerRaw) as? JsonObject }.getOrNull() ?: return null
        val key = if (provider == "alipan") "ali" else provider
        val data = inner.toMutableMap()
        nestedShortKeyMap[key]?.forEach { (short, long) ->
            if (!data.containsKey(long) && inner.containsKey(short)) data[long] = inner[short]!!
        }
        val displayName = (outer["d"] as? JsonPrimitive)?.content
        if (!data.containsKey("name") && !displayName.isNullOrBlank()) {
            data["name"] = JsonPrimitive(displayName.trim())
        }
        return Descriptor(key, JsonObject(data))
    }

    private fun parseDriveDescriptor(id: String): Descriptor? {
        val s = id.trim()
        descriptorKeyRe.matchEntire(s)?.let { m ->
            val decoded = decodeBase64Json(m.groupValues[2]) ?: return null
            val rawKey = m.groupValues[1]
            return Descriptor(if (rawKey == "alipan") "ali" else rawKey, decoded)
        }
        return decodeNestedEnvelope(s)
    }

    private fun descriptorField(data: JsonObject, names: List<String>): String {
        for (name in names) {
            val v = data[name] ?: continue
            if (v is JsonPrimitive) {
                if (v.isString && v.content.isNotBlank()) return v.content.trim()
                if (!v.isString) return v.toString().trim()
            }
        }
        return ""
    }

    // ── 公共工具 ─────────────────────────────────────────────────────────
    private fun guestStr(v: JsonElement?): String = when (v) {
        is JsonPrimitive -> v.content.trim()
        else -> ""
    }

    private fun guestInt(v: JsonElement?): Int? = when (v) {
        is JsonPrimitive -> v.content.trim().toIntOrNull()
        else -> null
    }

    private fun dig(node: JsonObject?, path: List<String>): JsonElement? {
        var cur: JsonElement? = node
        for (key in path) {
            cur = (cur as? JsonObject)?.get(key) ?: return null
        }
        return cur
    }

    private fun iterUrls(node: JsonElement?, out: MutableList<String>) {
        when (node) {
            is JsonObject -> node.values.forEach { iterUrls(it, out) }
            is JsonArray -> node.forEach { iterUrls(it, out) }
            is JsonPrimitive -> if (node.isString && node.content.startsWith("http")) out.add(node.content)
            else -> Unit
        }
    }

    private fun clip(text: String, max: Int) = if (text.length <= max) text else text.take(max) + "…"

    private fun brief(e: Exception) = clip(e.toString().replace('\n', ' ').trim(), 120)

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** 分享树里挑目标文件（fid 精确 → 集名唯一 → 整树唯一）。 */
    private data class ShareFile(val fid: String, val token: String, val name: String, val size: Long)

    private fun pickShareFile(all: List<ShareFile>, preferFid: String, preferName: String): ShareFile? {
        if (all.isEmpty()) return null
        if (preferFid.isNotBlank()) all.firstOrNull { it.fid == preferFid }?.let { return it }
        if (preferName.isNotBlank()) {
            val exact = all.filter { it.name == preferName }
            if (exact.size == 1) return exact.first()
            val loose = all.filter { it.name.contains(preferName) || preferName.contains(it.name) }
            if (loose.size == 1) return loose.first()
        }
        return if (all.size == 1) all.first() else null
    }

    /** Range 探针：只读第一块确认直链真能下（返回 null = 可用）。 */
    private fun validateMediaUrl(url: String, headers: Map<String, String>, expectedSize: Long): String? {
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return "地址无效"
        return try {
            val builder = Request.Builder().url(url)
            headers.forEach { (k, v) -> builder.header(k, v) }
            builder.header("Range", "bytes=0-1023").get()
            client.newCall(builder.build()).execute().use { res ->
                val status = res.code
                val type = res.header("Content-Type") ?: ""
                val length = res.body?.contentLength() ?: -1
                // 只读 1 字节就断开：CDN 忽略 Range 回 200 时不拖完整文件。
                val stream = res.body?.byteStream()
                stream?.read()
                runCatching { stream?.close() }
                if (status != 200 && status != 206) return "HTTP $status"
                if (type.contains("json", true) || type.contains("text/html", true)) return "返回了 $type 而不是媒体流"
                if (expectedSize > 0 && status == 200 && length > 0 && length != expectedSize) {
                    return "大小不符（$length ≠ $expectedSize）"
                }
                null
            }
        } catch (e: Exception) {
            brief(e)
        }
    }

    // ══════════════════════════════════════════════════════════════════════
    // 夸克
    // ══════════════════════════════════════════════════════════════════════
    private const val Q_API = "https://drive-pc.quark.cn/1/clouddrive"
    private const val Q_QUERY = "pr=ucpro&fr=pc"
    private const val Q_RICH_PREVIEW = "https://drive.quark.cn/1/clouddrive/share/sharepage/rich_text/preview"
    private const val Q_REFERER = "https://pan.quark.cn/"
    private const val Q_ACCEPT = "application/json, text/plain, */*"
    private val QUARK_VIDEO_ATTEMPTS = listOf(
        Triple("https://drive.quark.cn/1/clouddrive", "h5", "https://vt.quark.cn"),
        Triple("https://drive.quark.cn/1/clouddrive", "pc", "https://pan.quark.cn"),
        Triple("https://drive-h.quark.cn/1/clouddrive", "h5", "https://pan.quark.cn"),
    )

    private data class QuarkRef(
        val pwdId: String,
        val passcode: String = "",
        val fileId: String = "",
        val fileToken: String = "",
        val dirFid: String = "",
        val name: String = "",
        val stoken: String = "",
    )

    private val quarkFlagRe = Regex("夸父|夸克|quark", RegexOption.IGNORE_CASE)
    private val digitsRe = Regex("^\\d+$")

    private fun looksLikeQuarkShare(text: String, flag: String): Boolean {
        parseDriveDescriptor(text)?.let { return it.provider == "quark" }
        return extractQuarkShare(text, flag) != null
    }

    private fun extractQuarkShare(text: String, flag: String): QuarkRef? {
        parseDriveDescriptor(text)?.let { desc ->
            if (desc.provider != "quark") return null
            val pwdId = descriptorField(desc.data, listOf("shareId", "pwdId", "sId"))
            if (pwdId.isEmpty()) return null
            val passcode = descriptorField(desc.data, listOf("passcode")).ifBlank {
                descriptorField(desc.data, listOf("pwd"))
            }
            return QuarkRef(
                pwdId = pwdId,
                passcode = passcode,
                fileId = descriptorField(desc.data, listOf("fileId", "fid", "fs_id")),
                fileToken = descriptorField(desc.data, listOf("fileToken", "share_fid_token", "fid_token")),
                dirFid = descriptorField(desc.data, listOf("pdir_fid", "pdirFid")),
                name = descriptorField(desc.data, listOf("name", "fileName", "file_name", "vodName")),
                stoken = descriptorField(desc.data, listOf("stoken")),
            )
        }
        if (quarkFlagRe.containsMatchIn(flag) || flag.isEmpty()) {
            runCatching {
                val d = AppJson.parseToJsonElement(text.trim()) as? JsonObject
                if (d != null) {
                    val sid = descriptorField(d, listOf("sId")).ifBlank { descriptorField(d, listOf("pwd_id")) }
                    val fid = descriptorField(d, listOf("fid"))
                    if (sid.isNotEmpty() && !digitsRe.matches(sid) && !sid.contains(Regex("[/:?]"))) {
                        return QuarkRef(
                            pwdId = sid,
                            passcode = descriptorField(d, listOf("passcode")).ifBlank { descriptorField(d, listOf("pwd")) },
                            fileId = fid,
                            fileToken = descriptorField(d, listOf("share_fid_token")).ifBlank { descriptorField(d, listOf("shareFidToken")) },
                            dirFid = descriptorField(d, listOf("pdir_fid")),
                            name = descriptorField(d, listOf("file_name")).ifBlank { descriptorField(d, listOf("vodName")) },
                            stoken = descriptorField(d, listOf("sToken")).ifBlank { descriptorField(d, listOf("stoken")) },
                        )
                    }
                }
            }
        }
        Regex("pan\\.quark\\.cn/s/([0-9a-zA-Z_-]+)", RegexOption.IGNORE_CASE).find(text)?.let { link ->
            val pwd = Regex("[?&](?:pwd|password|passcode)=([0-9a-zA-Z]{4})", RegexOption.IGNORE_CASE).find(text)
            return QuarkRef(pwdId = link.groupValues[1], passcode = pwd?.groupValues?.get(1) ?: "")
        }
        if (quarkFlagRe.containsMatchIn(flag)) {
            extractQuarkTilde(text)?.let { return it }
        }
        return null
    }

    private fun extractQuarkTilde(text: String): QuarkRef? {
        val t = text.trim()
        if (!t.contains("~~") || t.length < 20 || t.startsWith("http", true)) return null
        var from = 0
        val cut = mutableListOf<String>()
        repeat(3) {
            val at = t.indexOf("~~", from)
            if (at < 0) return null
            cut.add(t.substring(from, at))
            from = at + 2
        }
        val name = t.substring(from).trim()
        val fid = cut[0].trim()
        val token = cut[1].trim()
        val pwdId = cut[2].trim()
        if (!Regex("^[0-9a-fA-F]{8,64}$").matches(fid)) return null
        if (!Regex("^[0-9a-fA-F]{8,64}$").matches(token)) return null
        if (!Regex("^[0-9a-zA-Z]{8,64}$").matches(pwdId)) return null
        return QuarkRef(pwdId = pwdId, fileId = fid, fileToken = token, name = name)
    }

    private fun qApiHeaders() = mapOf(
        "User-Agent" to GUEST_BROWSER_UA,
        "Referer" to Q_REFERER,
        "Accept" to Q_ACCEPT,
    )

    private fun qShareToken(ref: QuarkRef): String {
        val url = "$Q_API/share/sharepage/token?$Q_QUERY&__t=${System.currentTimeMillis()}"
        val res = send(
            url,
            "POST",
            qApiHeaders() + ("Content-Type" to "application/json; charset=utf-8"),
            body = "{\"pwd_id\":\"${ref.pwdId}\",\"passcode\":\"${ref.passcode}\"}",
        )
        if (!res.ok) return ""
        return guestStr(dig(res.json, listOf("data", "stoken")))
    }

    private fun qLocateFile(ref: QuarkRef, stoken: String, preferName: String): ShareFile? {
        val queue = ArrayDeque<Pair<String, String>>()
        queue.add((if (ref.dirFid.isEmpty()) "0" else ref.dirFid) to "")
        val visited = mutableSetOf<String>()
        val all = mutableListOf<ShareFile>()
        var pages = 0
        val maxPages = 10
        val pageSize = 50
        val maxTotalPages = 60
        outer@ while (queue.isNotEmpty()) {
            val (dir, dirToken) = queue.removeFirst()
            if (!visited.add(dir)) continue
            for (page in 1..maxPages) {
                if (pages >= maxTotalPages) break@outer
                pages++
                val query = buildString {
                    append("pr=ucpro&fr=pc&pwd_id=${enc(ref.pwdId)}&stoken=${enc(stoken)}")
                    append("&pdir_fid=${enc(dir)}&force=0&_fetch_banner=0&_fetch_share=0&_fetch_total=1")
                    append("&_sort=file_type:asc,file_name:asc&share_fid_token=${enc(dirToken)}")
                    append("&_page=$page&_size=$pageSize")
                }
                val res = send("$Q_API/share/sharepage/detail?$query", headers = qApiHeaders())
                if (!res.ok) return null
                val list = dig(res.json, listOf("data", "list")) as? JsonArray
                if (list == null || list.isEmpty()) break
                for (raw in list) {
                    val item = raw as? JsonObject ?: continue
                    val fid = guestStr(item["fid"])
                    if (fid.isEmpty()) continue
                    val isDir = (item["dir"] as? JsonPrimitive)?.content == "true" || guestInt(item["file_type"]) == 0
                    if (isDir) {
                        queue.add(fid to guestStr(item["share_fid_token"]))
                        continue
                    }
                    all.add(ShareFile(fid, guestStr(item["share_fid_token"]), guestStr(item["file_name"]), guestInt(item["size"])?.toLong() ?: 0))
                }
                if (list.size < pageSize) break
            }
        }
        return pickShareFile(all, ref.fileId, preferName)
    }

    private fun qRichPreviewUrl(pwdId: String, stoken: String, fid: String, fidToken: String): String {
        val query = "fid=${enc(fid)}&fid_token=${enc(fidToken)}&fr=h5&pr=ucpro&pwd_id=${enc(pwdId)}&stoken=${enc(stoken)}"
        val res = send(
            "$Q_RICH_PREVIEW?$query",
            headers = mapOf(
                "User-Agent" to GUEST_BROWSER_UA,
                "Accept" to Q_ACCEPT,
                "Referer" to "https://vt.quark.cn/",
                "Origin" to "https://vt.quark.cn",
                "x-clouddrive-st" to "null",
            ),
        )
        if (res.looksLikeHtml || !res.ok) return ""
        return guestStr(dig(res.json, listOf("data", "download_url")))
    }

    private fun qVideoPreview(pwdId: String, stoken: String, fid: String, fidToken: String): String {
        var m3u8 = ""
        for ((base, fr, site) in QUARK_VIDEO_ATTEMPTS) {
            val query = buildString {
                append("fid=${enc(fid)}&fid_token=${enc(fidToken)}&fr=$fr&pr=ucpro")
                append("&pwd_id=${enc(pwdId)}&stoken=${enc(stoken)}")
                append("&resolution=low,normal,high,super,2k,4k&supports=fmp4,m3u8,dolby_vision")
            }
            val res = send(
                "$base/share/sharepage/video/preview?$query",
                headers = mapOf(
                    "User-Agent" to GUEST_BROWSER_UA,
                    "Accept" to Q_ACCEPT,
                    "Referer" to "$site/",
                    "Origin" to site,
                    "x-clouddrive-st" to "null",
                ),
            )
            if (res.looksLikeHtml || !res.ok) continue
            val urls = mutableListOf<String>()
            iterUrls(dig(res.json, listOf("data")), urls)
            for (url in urls) {
                if (!url.contains("drive.quark.cn") && !url.contains("dl-c-")) continue
                if (!url.contains(".m3u8", true)) return url
                if (m3u8.isEmpty()) m3u8 = url
            }
        }
        return m3u8
    }

    /** 夸克游客取链（全局串行）。 */
    suspend fun resolveQuark(text: String, flag: String, episodeName: String, validate: Boolean = true): Link =
        withContext(Dispatchers.IO) {
            quarkMutex.withLock {
                try {
                    qResolveInner(text, flag, episodeName, validate)
                } catch (e: Exception) {
                    Link.failed("夸克免登录请求失败（${brief(e)}）")
                }
            }
        }

    private fun qResolveInner(text: String, flag: String, episodeName: String, validate: Boolean): Link {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return Link.failed("播放地址为空")
        val ref = extractQuarkShare(trimmed, flag) ?: return Link.failed("未识别夸克分享")
        if (ref.pwdId.isEmpty()) return Link.failed("分享 ID 为空")

        var stoken = ref.stoken
        if (stoken.isEmpty()) {
            stoken = qShareToken(ref)
            if (stoken.isEmpty()) return Link.failed("分享不可用（游客取 token 失败）")
        }

        var fid = ref.fileId
        var fileToken = ref.fileToken
        var fileName = ref.name
        var size = 0L
        if (fid.isEmpty() || fileToken.isEmpty()) {
            val located = qLocateFile(ref, stoken, episodeName.ifBlank { fileName })
                ?: return Link.failed("分享内未定位到目标文件（可能已失效或集数不匹配）")
            fid = located.fid
            fileToken = located.token
            size = located.size
            if (located.name.isNotEmpty()) fileName = located.name
        }
        if (fid.isEmpty()) return Link.failed("目标文件 fid 为空")
        if (fileToken.isEmpty()) return Link.failed("目标文件「${clip(fileName.ifBlank { fid }, 30)}」缺少分享令牌")

        var url = qRichPreviewUrl(ref.pwdId, stoken, fid, fileToken)
        if (url.isEmpty()) url = qVideoPreview(ref.pwdId, stoken, fid, fileToken)
        if (url.isEmpty()) return Link.failed("未取到免登录直链（接口拒绝或分享受限）")

        if (validate) {
            val invalid = validateMediaUrl(url, QUARK_PLAY_HEADERS, size)
            if (invalid != null) return Link.failed("免登录直链不可用（$invalid）")
        }
        RuntimeLog.log(TAG, "夸克免登录直链 ${clip(url, 120)}")
        return Link(true, url, QUARK_PLAY_HEADERS)
    }

    // ══════════════════════════════════════════════════════════════════════
    // UC
    // ══════════════════════════════════════════════════════════════════════
    private const val U_API = "https://pc-api.uc.cn/1/clouddrive"
    private const val U_QUERY = "pr=UCBrowser&fr=pc"
    private const val U_WECHAT_QUERY = "pr=UCBrowser&fr=wechat"
    private const val U_REFERER = "https://drive.uc.cn"
    private const val U_ACCEPT = "application/json, text/plain, */*"
    private val U_DOWNLOAD_ATTEMPTS = listOf(
        U_WECHAT_QUERY to "fids_token",
        U_QUERY to "fids_token",
        U_WECHAT_QUERY to "fid_token_list",
        U_QUERY to "fid_token_list",
    )
    private val ucCompoundRe = Regex("^(.*?)__([0-9a-f]{32})\\+([0-9a-z]{10,32})\\+([0-9a-f]{32})$", RegexOption.IGNORE_CASE)
    private val ucFlagRe = Regex("^(?:UC(?:\\b|网盘)|优汐)", RegexOption.IGNORE_CASE)
    private val ucShareIdRe = Regex("(?:drive|fast)\\.uc\\.cn/s/([0-9a-zA-Z_-]+)", RegexOption.IGNORE_CASE)

    private data class UcRef(val pwdId: String, val passcode: String = "", val fileId: String = "", val name: String = "")

    private fun looksLikeUcShare(text: String, flag: String): Boolean {
        parseDriveDescriptorSafe(text)?.let { if (it == "uc") return true }
        return extractUcShare(text, flag) != null
    }

    /** 只取 provider（避免复刻整个 Descriptor 对象）。 */
    private fun parseDriveDescriptorSafe(text: String): String? = parseDriveDescriptor(text)?.provider

    private fun looksLikeUcCompound(text: String) = ucCompoundRe.matches(text.trim())

    private fun shareTextCandidates(text: String): List<String> {
        val out = mutableListOf<String>()
        var cur = text
        for (i in 0..2) {
            if (cur.isEmpty()) break
            out.add(cur)
            val next = runCatching { java.net.URLDecoder.decode(cur, "UTF-8") }.getOrNull() ?: break
            if (next == cur) break
            cur = next
        }
        return out
    }

    private fun extractUcShare(text: String, flag: String): UcRef? {
        parseDriveDescriptor(text)?.let { desc ->
            if (desc.provider == "uc") {
                val pwdId = descriptorField(desc.data, listOf("shareId", "pwdId", "sId"))
                if (pwdId.isNotEmpty()) {
                    return UcRef(
                        pwdId = pwdId,
                        passcode = descriptorField(desc.data, listOf("passcode")).ifBlank { descriptorField(desc.data, listOf("pwd")) },
                        fileId = descriptorField(desc.data, listOf("fileId", "fid", "fs_id", "file_id")),
                        name = descriptorField(desc.data, listOf("name", "fileName", "file_name")),
                    )
                }
            }
        }
        ucCompoundRe.find(text.trim())?.let { m ->
            return UcRef(pwdId = m.groupValues[3], fileId = m.groupValues[2], name = m.groupValues[1])
        }
        if (ucFlagRe.containsMatchIn(flag)) {
            runCatching {
                val d = AppJson.parseToJsonElement(text) as? JsonObject
                if (d != null) {
                    val sid = (d["sId"] as? JsonPrimitive)?.content
                    val fid = (d["fid"] as? JsonPrimitive)?.content
                    if (!sid.isNullOrBlank() && Regex("^[0-9a-z_-]+$", RegexOption.IGNORE_CASE).matches(sid) &&
                        !fid.isNullOrEmpty() && !fid.contains(Regex("[/:?]"))
                    ) {
                        return UcRef(
                            pwdId = sid,
                            passcode = descriptorField(d, listOf("passcode")).ifBlank { descriptorField(d, listOf("pwd")) },
                            fileId = fid,
                            name = descriptorField(d, listOf("name")),
                        )
                    }
                }
            }
        }
        for (candidate in shareTextCandidates(text)) {
            ucShareIdRe.find(candidate)?.let { m ->
                val pwd = Regex("[?&](?:pwd|password|passcode)=([0-9a-zA-Z]{4})", RegexOption.IGNORE_CASE).find(candidate)
                return UcRef(pwdId = m.groupValues[1], passcode = pwd?.groupValues?.get(1) ?: "")
            }
        }
        return null
    }

    private fun uApiHeaders() = mapOf(
        "User-Agent" to GUEST_CLIENT_UA,
        "Referer" to U_REFERER,
        "Accept" to U_ACCEPT,
    )

    private fun uShareToken(ref: UcRef): String {
        val res = send(
            "$U_API/share/sharepage/token?$U_QUERY",
            method = "POST",
            headers = uApiHeaders() + ("Content-Type" to "application/json"),
            body = "{\"pwd_id\":\"${ref.pwdId}\",\"passcode\":\"${ref.passcode}\"}",
        )
        if (!res.ok) return ""
        return guestStr(dig(res.json, listOf("data", "stoken")))
    }

    private fun uLocateFile(ref: UcRef, stoken: String, preferName: String): ShareFile? {
        val queue = ArrayDeque<Pair<String, String>>()
        queue.add("" to "")
        val visited = mutableSetOf<String>()
        val all = mutableListOf<ShareFile>()
        var pages = 0
        while (queue.isNotEmpty()) {
            val (dir, dirToken) = queue.removeFirst()
            if (!visited.add(dir)) continue
            for (page in 1..10) {
                if (pages >= 60) return pickShareFile(all, ref.fileId, preferName)
                pages++
                val query = buildString {
                    append("pr=UCBrowser&fr=pc&pwd_id=${enc(ref.pwdId)}&stoken=${enc(stoken)}")
                    append("&pdir_fid=$dir&force=0&_fetch_total=1")
                    append("&_sort=file_type:asc,file_name:asc&share_fid_token=${enc(dirToken)}")
                    append("&_page=$page&_size=100")
                }
                val res = send("$U_API/share/sharepage/detail?$query", headers = uApiHeaders())
                if (!res.ok) return null
                val list = dig(res.json, listOf("data", "list")) as? JsonArray
                if (list.isNullOrEmpty()) break
                for (raw in list) {
                    val obj = raw as? JsonObject ?: continue
                    val fid = guestStr(obj["fid"])
                    if (fid.isEmpty()) continue
                    val isDir = (obj["dir"] as? JsonPrimitive)?.content == "true" ||
                        (guestInt(obj["file_type"]) ?: -1) == 0
                    if (isDir) {
                        queue.add(fid to guestStr(obj["share_fid_token"]))
                        continue
                    }
                    all.add(ShareFile(fid, guestStr(obj["share_fid_token"]), guestStr(obj["file_name"]), guestInt(obj["size"])?.toLong() ?: 0L))
                }
                if (list.size < 100) break
            }
        }
        return pickShareFile(all, ref.fileId, preferName)
    }

    private fun uDownload(pwdId: String, stoken: String, fid: String, fidToken: String): String {
        for ((query, tokenField) in U_DOWNLOAD_ATTEMPTS) {
            val body = "{\"fids\":[\"$fid\"],\"$tokenField\":[\"$fidToken\"],\"pwd_id\":\"$pwdId\",\"stoken\":\"$stoken\",\"speedup_session\":\"\"}"
            val res = send(
                "$U_API/file/download?$query",
                method = "POST",
                headers = uApiHeaders() + ("Content-Type" to "application/json"),
                body = body,
            )
            if (res.looksLikeHtml || !res.ok) continue
            val data = res.json?.get("data")
            val item = if (data is JsonArray && data.isNotEmpty()) data[0] else data
            val url = (item as? JsonObject)?.let { guestStr(it["download_url"]) }.orEmpty()
            if (url.startsWith("http")) return url
        }
        return ""
    }

    /** UC 游客取链（全局串行）。 */
    suspend fun resolveUc(text: String, flag: String, episodeName: String, validate: Boolean = true): Link =
        withContext(Dispatchers.IO) {
            ucMutex.withLock {
                try {
                    uResolveInner(text, flag, episodeName, validate)
                } catch (e: Exception) {
                    Link.failed("UC 免登录请求失败（${brief(e)}）")
                }
            }
        }

    private fun uResolveInner(text: String, flag: String, episodeName: String, validate: Boolean): Link {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return Link.failed("播放地址为空")
        val ref = extractUcShare(trimmed, flag) ?: return Link.failed("未识别 UC 分享")
        if (ref.pwdId.isEmpty()) return Link.failed("分享 ID 为空")

        val stoken = uShareToken(ref)
        if (stoken.isEmpty()) return Link.failed("分享不可用（游客取 token 失败）")

        val compoundToken = ucCompoundRe.find(trimmed)?.groupValues?.get(4) ?: ""
        var fid = ref.fileId
        var fileToken = compoundToken
        var fileName = ref.name
        var size = 0L

        var url = ""
        if (fid.isNotEmpty() && fileToken.isNotEmpty()) {
            url = uDownload(ref.pwdId, stoken, fid, fileToken)
        }
        if (url.isEmpty()) {
            val located = uLocateFile(ref, stoken, episodeName.ifBlank { fileName })
                ?: return Link.failed("分享内未定位到目标文件（可能已失效或集数不匹配）")
            fid = located.fid
            fileToken = located.token
            size = located.size
            if (located.name.isNotEmpty()) fileName = located.name
            if (fileToken.isEmpty()) return Link.failed("目标文件「${clip(fileName.ifBlank { fid }, 30)}」缺少分享令牌")
            url = uDownload(ref.pwdId, stoken, fid, fileToken)
        }
        if (url.isEmpty()) return Link.failed("未取到免登录直链（接口拒绝或分享受限）")

        if (validate) {
            val invalid = validateMediaUrl(url, UC_PLAY_HEADERS, size)
            if (invalid != null) return Link.failed("免登录直链不可用（$invalid）")
        }
        RuntimeLog.log(TAG, "UC 免登录直链 ${clip(url, 120)}")
        return Link(true, url, UC_PLAY_HEADERS)
    }

    // ══════════════════════════════════════════════════════════════════════
    // 统一入口（对齐 JarSpiderService.resolveGuestDrivePlay）
    // ══════════════════════════════════════════════════════════════════════

    /**
     * 兜底取链：仅当 `flag/id` 看起来是 UC 或夸克分享时尝试。
     * 返回 null 表示不适用或失败（调用方继续原有报错/登录流程）。
     * [deadKey] 用于会话级负缓存；[enabled] 由功能页开关传入。
     */
    suspend fun resolveGuest(
        id: String,
        flag: String,
        episodeName: String,
        enabled: Boolean,
    ): Link? {
        if (!enabled) return null
        val ucLike = looksLikeUcShare(id, flag)
        val quarkLike = looksLikeQuarkShare(id, flag)
        if (!ucLike && !quarkLike) return null
        val provider = if (ucLike) "uc" else "quark"
        val key = "$provider|$id"
        if (isDead(key)) {
            RuntimeLog.log(TAG, "$provider 免登录取链本会话已判失败，跳过 ${clip(id, 80)}")
            return null
        }
        var link: Link? = null
        if (ucLike) {
            link = resolveUc(id, flag, episodeName)
        }
        // 壳常把 UC 分享标成「夸克无限」：UC 失败后再按夸克试一次。
        if ((link == null || !link.ok) && quarkLike && !looksLikeUcCompound(id)) {
            link = resolveQuark(id, flag, episodeName)
        }
        if (link == null || !link.ok || link.url.isEmpty()) {
            markDead(key)
            RuntimeLog.warn(TAG, "$provider 免登录取链失败：${link?.reason ?: "未识别"}")
            return null
        }
        return link
    }

    /** 把直链 + 游客头打包成内联形式（`地址@User-Agent=...@Referer=...`）。 */
    fun joinUrlHeaders(url: String, headers: Map<String, String>): String {
        if (headers.isEmpty()) return url
        // Referer 不能带（夸克游客），就不写；header 值里不能含 @ / = 分隔符。
        val parts = headers.filter { (k, v) ->
            k.equals("Accept-Encoding", true).not() && !v.contains('@') && !v.contains('=')
        }.map { (k, v) -> "$k=$v" }
        return if (parts.isEmpty()) url else "$url@" + parts.joinToString("@")
    }
}
