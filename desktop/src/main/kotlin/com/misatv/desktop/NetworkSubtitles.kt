package com.misatv.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * 网络字幕源检索 + 下载（对齐上游 services/subtitle/assrt_provider.dart + subtitlecat_provider.dart，
 * 逐函数移植 Android SubtitleService.kt）：assrt（需 token）+ SubtitleCat（免 token）。
 *
 * 下载产物落盘到 data/subtitles/，由 PlayerPage 交给 PlaybackController.subAdd() 动态加载。
 * 与本地字幕选择共用同一条 VLCJ 字幕从轨路径，零新依赖。
 */
object NetworkSubtitles {
    data class Candidate(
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

    data class SubtitleFile(val name: String, val format: String, val text: String)

    class SubtitleException(message: String) : Exception(message)

    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/126.0 Safari/537.36"
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true).followSslRedirects(true).build()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    private val packageCache = java.util.concurrent.ConcurrentHashMap<String, List<SubtitleFile>>()

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun str(e: JsonElement?): String = (e as? JsonPrimitive)?.content?.trim().orEmpty()

    private fun httpGet(url: String, headers: Map<String, String> = emptyMap()): String? {
        val b = Request.Builder().url(url).header("User-Agent", UA)
        headers.forEach { (k, v) -> b.header(k, v) }
        return try {
            client.newCall(b.build()).execute().use { r ->
                if (!r.isSuccessful) return null
                val body = r.body?.bytes() ?: return null
                decode(body)
            }
        } catch (e: Exception) {
            DesktopLog.warn("Subtitle", "请求失败: ${e.message}"); null
        }
    }

    private fun httpBytes(url: String, headers: Map<String, String> = emptyMap()): ByteArray? {
        val b = Request.Builder().url(url).header("User-Agent", UA)
        headers.forEach { (k, v) -> b.header(k, v) }
        return try {
            client.newCall(b.build()).execute().use { r ->
                if (!r.isSuccessful) return null
                r.body?.bytes()
            }
        } catch (e: Exception) {
            DesktopLog.warn("Subtitle", "下载失败: ${e.message}"); null
        }
    }

    /** BOM → UTF-8 严格 → GBK 兜底（对齐 SubtitleParser.decode）。 */
    internal fun decode(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte())
            return String(bytes.copyOfRange(3, bytes.size), Charsets.UTF_8)
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            val sb = StringBuilder(); var i = 2
            while (i + 1 < bytes.size) {
                sb.append(((bytes[i].toInt() and 0xFF) or ((bytes[i + 1].toInt() and 0xFF) shl 8)).toChar())
                i += 2
            }
            return sb.toString()
        }
        runCatching { Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString() }.getOrNull()?.let { return it }
        return runCatching { Charset.forName("GBK").newDecoder().decode(ByteBuffer.wrap(bytes)).toString() }
            .getOrDefault(String(bytes, Charsets.UTF_8))
    }

    private fun extOf(name: String): String = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        .let { if (it in setOf("srt", "ass", "ssa", "vtt", "sub", "txt")) it else "" }

    private fun normText(s: String): String = s.lowercase(Locale.ROOT).replace(Regex("[^0-9a-z\\u4e00-\\u9fff]+"), "")

    private fun epOf(name: String): String =
        Regex("[Ss]\\d{1,3}[Ee](\\d{1,4})").find(name)?.groupValues?.get(1)?.trimStart('0')
            ?: Regex("[Ee](\\d{1,4})").find(name)?.groupValues?.get(1)?.trimStart('0')
            ?: Regex("第\\s*(\\d{1,4})\\s*[集话]").find(name)?.groupValues?.get(1)?.trimStart('0')
            ?: ""

    private fun looksLikeSubtitle(text: String): Boolean {
        val head = text.take(2000)
        return head.contains("-->") ||
            Regex("Dialogue:", RegexOption.IGNORE_CASE).containsMatchIn(head) ||
            Regex("\\[Script Info\\]", RegexOption.IGNORE_CASE).containsMatchIn(head) ||
            Regex("WEBVTT", RegexOption.IGNORE_CASE).containsMatchIn(head)
    }

    /** 剧名归一化（对齐 normalize_query.dart 核心：去标签/质量/语言噪声）。 */
    private fun normalizeTitle(raw: String): String {
        var t = raw.trim()
        t = Regex("\\[[^\\]]*\\]|【[^】]*】").replace(t, "")
        t = Regex(
            "(1080[pPiI]?|2160[pPiI]?|720[pPiI]?|4k|web[-_.]?dl|web[-_.]?rip|bd[-_.]?(rip|720|1080)?|blu[-_.]?ray|remux|uhd|hdtv|h\\.?264|x264|h\\.?265|x265|hevc|10[-_.]?bit|8[-_.]?bit|hdr(10\\+?)?|dolby[-_.]?vision|dts[-_.]?hd?|truehd|atmos|aac|flac|mkv|mp4b?|简体|繁体|中字|国语|粤语|双语|英语|日语|韩语)",
            RegexOption.IGNORE_CASE,
        ).replace(t, " ")
        t = t.replace(Regex("[_#.]+"), " ").replace(Regex("\\s+"), " ").trim()
        return t
    }

    /** 多源聚合检索。token 为空则只走 SubtitleCat。 */
    suspend fun search(title: String, token: String = "", episode: String = ""): List<Candidate> = withContext(Dispatchers.IO) {
        val kw = normalizeTitle(title).ifBlank { title.trim() }
        if (kw.isEmpty()) return@withContext emptyList()
        val out = mutableListOf<Candidate>()
        if (token.isNotBlank()) {
            runCatching { searchAssrt(token.trim(), listOf(kw, title.trim())) }
                .onSuccess { out.addAll(it) }
                .onFailure { DesktopLog.warn("Subtitle", "assrt 检索失败: ${it.message}") }
        }
        runCatching { searchCat(kw, episode) }
            .onSuccess { out.addAll(it) }
            .onFailure { DesktopLog.warn("Subtitle", "SubtitleCat 检索失败: ${it.message}") }
        DesktopLog.log("Subtitle", "检索 '$kw' → ${out.size} 条候选")
        out
    }

    private fun searchAssrt(token: String, keywords: List<String>): List<Candidate> {
        val tried = HashSet<String>(); val out = mutableListOf<Candidate>()
        for (rawKw in keywords) {
            val kw = rawKw.trim()
            if (kw.isEmpty() || !tried.add(kw.lowercase(Locale.ROOT))) continue
            var body = httpGet("https://api.assrt.net/v1/sub/search?q=${enc(kw)}&token=${enc(token)}") ?: continue
            if (parseAssrtSearch(body).isEmpty()) {
                Thread.sleep(800)
                body = httpGet("https://api.assrt.net/v1/sub/search?q=${enc(kw)}&token=${enc(token)}") ?: continue
            }
            val parsed = parseAssrtSearch(body)
            if (parsed.isNotEmpty()) { out.addAll(parsed); break }
        }
        return out
    }

    private fun parseAssrtSearch(body: String): List<Candidate> {
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return emptyList()
        val status = (root["status"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
        if (status != 0) {
            val errmsg = str(root["errmsg"])
            throw SubtitleException(errmsg.ifBlank { "assrt 错误码 $status" })
        }
        val subs = (root["sub"] as? JsonObject)?.get("subs") as? JsonArray ?: return emptyList()
        val out = mutableListOf<Candidate>()
        for (el in subs) {
            if (el !is JsonObject) continue
            val id = str(el["id"]).ifBlank { str(el["fileid"]) }
            if (id.isEmpty()) continue
            val nativeName = str(el["native_name"])
            val display = listOf(nativeName, str(el["m_title_bot"]), str(el["m_title"]), str(el["videoname"]), str(el["sub_name"]))
                .firstOrNull { it.isNotBlank() && it != "不知道" } ?: continue
            val lang = (el["lang"] as? JsonObject)?.get("desc")?.let { str(it) }.orEmpty().ifBlank { str(el["m_lang"]) }
            val subType = str(el["subtype"]); val mSubType = str(el["m_subtype"])
            val format = if (subType.matches(Regex("^\\d+$"))) mSubType else subType.ifBlank { mSubType }
            val videoName = str(el["videoname"]).ifBlank { str(el["m_videoname"]) }
            out.add(Candidate(
                providerId = "assrt", providerName = "assrt（伪射手，需 token）",
                id = id, title = display, language = lang, format = format.lowercase(Locale.ROOT),
                subname = videoName.ifBlank { display }, detail = str(el["release_site"]),
                videoName = videoName, episodeHint = epOf(videoName.ifBlank { display }),
            ))
        }
        return out
    }

    private fun assrtDetail(token: String, id: String): Triple<String, String, String> {
        val body = httpGet("https://api.assrt.net/v1/sub/detail?id=${enc(id)}&token=${enc(token)}") ?: return Triple("", "", "")
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return Triple("", "", "")
        val subs = (root["sub"] as? JsonObject)?.get("subs") as? JsonArray ?: return Triple("", "", "")
        val first = subs.firstOrNull() as? JsonObject ?: return Triple("", "", "")
        var direct = ""
        (first["filelist"] as? JsonArray)?.forEach { f ->
            if (f !is JsonObject || direct.isNotEmpty()) return@forEach
            val fn = str(f["f"]); val fu = str(f["url"])
            if (!Regex("\\.(srt|ass|ssa|vtt|sub)$", RegexOption.IGNORE_CASE).containsMatchIn(fn.ifBlank { fu })) return@forEach
            if (fu.isNotEmpty()) direct = fu
        }
        return Triple(str(first["url"]), str(first["filename"]), direct)
    }

    private fun searchCat(title: String, ep: String): List<Candidate> {
        val html = httpGet("https://www.subtitlecat.com/index.php?search=${enc(title)}") ?: return emptyList()
        val rows = mutableListOf<Candidate>()
        val anchor = Regex("""<a[^>]*?href\s*=\s*(?:"([^"]*)"|'([^']*)')[^>]*>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)
        for (m in anchor.findAll(html)) {
            val href = (m.groupValues.getOrNull(1)?.ifBlank { m.groupValues.getOrNull(2) } ?: "").trim()
            if (!href.contains("subs/") || !Regex("\\.html?(\\?|#|$)", RegexOption.IGNORE_CASE).containsMatchIn(href)) continue
            val name = cleanHtml(m.groupValues.getOrNull(3).orEmpty())
            if (name.isBlank()) continue
            val abs = if (href.startsWith("http")) href else "https://www.subtitlecat.com${if (href.startsWith("/")) "" else "/"}$href"
            if (rows.any { it.id == abs }) continue
            rows.add(Candidate(
                providerId = "subtitlecat", providerName = "SubtitleCat（免 token）",
                id = abs, title = name, language = "多语（下载时优先简中）", format = "srt",
                downloadUrl = abs, subname = name, videoName = name, episodeHint = ep,
            ))
            if (rows.size >= 12) break
        }
        // 精确 > 前缀 > 包含，取前 6
        val kws = listOf(normText(title)).filter { it.length >= 2 }
        return rows.map { r ->
            val n = normText(r.title)
            val exact = if (kws.any { n == it }) 0 else if (kws.any { n.startsWith(it) }) 1 else 2
            exact to r
        }.filter { (_, r) -> kws.any { normText(r.title).contains(it) } }
            .sortedBy { it.first }.take(6).map { it.second }
    }

    private fun cleanHtml(html: String): String = html.replace(Regex("<[^>]*>"), " ")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace(Regex("\\s+"), " ").trim()

    /** 下载候选字幕，落盘到 data/subtitles/ 返回绝对路径（供 subAdd）。多条时返回全部路径。 */
    suspend fun download(c: Candidate, token: String = ""): List<String> = withContext(Dispatchers.IO) {
        val cacheKey = "${c.providerId}|${c.id}"
        packageCache[cacheKey]?.let { return@withContext writeAll(it) }

        val bytes: ByteArray
        val fileName: String
        if (c.providerId == "assrt") {
            val t = token.trim()
            if (t.isEmpty()) throw SubtitleException("尚未配置 assrt token，请在「设置 → 外挂字幕 token」填写")
            val (url, fname, direct) = assrtDetail(t, c.id)
            if (direct.isNotBlank()) {
                val db = httpBytes(direct)
                if (db != null && detectArchive(db) == null) {
                    val text = decode(db)
                    if (looksLikeSubtitle(text)) {
                        val f = listOf(SubtitleFile(fname.ifBlank { c.subname }, extOf(fname.ifBlank { "x.srt" }), text))
                        packageCache[cacheKey] = f
                        return@withContext writeAll(f)
                    }
                }
            }
            val pkg = url.ifBlank { direct }
            if (pkg.isBlank()) throw SubtitleException("未取得字幕下载地址（assrt detail 为空）")
            bytes = httpBytes(pkg) ?: throw SubtitleException("字幕包下载失败")
            fileName = fname.ifBlank { c.subname }
        } else {
            val detailUrl = c.downloadUrl.ifBlank { c.id }
            if (detailUrl.isBlank()) throw SubtitleException("SubtitleCat 候选缺少详情页地址")
            val html = httpGet(detailUrl, mapOf("Referer" to "https://www.subtitlecat.com"))
                ?: throw SubtitleException("SubtitleCat 详情页打开失败")
            val srtUrl = pickCatSrt(html) ?: throw SubtitleException("该条目没有可直接下载的字幕")
            bytes = httpBytes(srtUrl, mapOf("Referer" to detailUrl)) ?: throw SubtitleException("字幕文件下载失败")
            fileName = srtUrl.substringAfterLast('/').substringBefore('?')
        }

        val choices = unpack(bytes, fileName)
        if (choices.isEmpty()) throw SubtitleException("字幕包内未找到可识别的字幕")
        packageCache[cacheKey] = choices
        writeAll(choices)
    }

    private fun pickCatSrt(html: String): String? {
        val anchor = Regex("""<a[^>]*?href\s*=\s*(?:"([^"]*)"|'([^']*)')[^>]*>[\s\S]*?</a>""", RegexOption.IGNORE_CASE)
        val links = mutableListOf<String>()
        anchor.findAll(html).forEach { m ->
            val href = (m.groupValues.getOrNull(1)?.ifBlank { m.groupValues.getOrNull(2) } ?: "").trim()
            if (!Regex("\\.srt(\\?|$)", RegexOption.IGNORE_CASE).containsMatchIn(href)) return@forEach
            val abs = if (href.startsWith("http")) href else "https://www.subtitlecat.com${if (href.startsWith("/")) "" else "/"}$href"
            if (!links.contains(abs)) links.add(abs)
        }
        val order = listOf(
            Regex("zh-cn|chinese.?simplified|简体|简中", RegexOption.IGNORE_CASE),
            Regex("zh-tw|chinese.?traditional|繁體|繁体|繁中", RegexOption.IGNORE_CASE),
            Regex("-zh([-_.]|$)|chinese|中文", RegexOption.IGNORE_CASE),
            Regex("-en([-_.]|$)|english|英文", RegexOption.IGNORE_CASE),
        )
        for (re in order) links.firstOrNull { re.containsMatchIn(it) }?.let { return it }
        return links.firstOrNull()
    }

    private fun detectArchive(bytes: ByteArray): String? {
        if (bytes.size < 4) return null
        if (bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) return "zip"
        if (bytes[0] == 0x52.toByte() && bytes[1] == 0x61.toByte() && bytes[2] == 0x72.toByte() && bytes[3] == 0x21.toByte()) return "rar"
        if (bytes.size >= 6 && bytes[0] == 0x37.toByte() && bytes[1] == 0x7A.toByte() && bytes[2] == 0xBC.toByte() &&
            bytes[3] == 0xAF.toByte() && bytes[4] == 0x27.toByte() && bytes[5] == 0x1C.toByte()) return "7z"
        return null
    }

    private fun unpack(bytes: ByteArray, fileName: String): List<SubtitleFile> {
        val kind = detectArchive(bytes)
        if (kind == "rar" || kind == "7z") throw SubtitleException("字幕包是 ${kind.uppercase()} 格式，请换 ZIP 源或手动解压后本地导入")
        if (kind != "zip") {
            val text = decode(bytes)
            if (!looksLikeSubtitle(text)) return emptyList()
            return listOf(SubtitleFile(fileName.ifBlank { "字幕.srt" }, extOf(fileName).ifBlank { "srt" }, text))
        }
        val out = mutableListOf<SubtitleFile>()
        runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val name = entry.name.substringAfterLast('/')
                        val ext = extOf(name)
                        if (ext in setOf("srt", "ass", "ssa", "vtt")) {
                            val text = decode(zis.readBytes())
                            if (text.isNotBlank()) out.add(SubtitleFile(name, ext, text))
                        }
                    }
                    zis.closeEntry(); entry = zis.nextEntry
                }
            }
        }
        return out
    }

    /** 按简中优先排序（zip 多条时第一条通常是简中）。 */
    private fun writeAll(choices: List<SubtitleFile>): List<String> {
        val dir = java.io.File(DesktopPaths.root(), "subtitles").apply { mkdirs() }
        val sorted = choices.sortedByDescending { f ->
            val n = f.name
            when {
                Regex("zh[-_.]?cn|简体|简中|sc", RegexOption.IGNORE_CASE).containsMatchIn(n) -> 3
                Regex("zh[-_.]?tw|繁体|繁中|tc", RegexOption.IGNORE_CASE).containsMatchIn(n) -> 2
                Regex("chinese|中文|zh", RegexOption.IGNORE_CASE).containsMatchIn(n) -> 1
                else -> 0
            }
        }
        return sorted.map { f ->
            val safe = f.name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            val out = java.io.File(dir, "${System.currentTimeMillis()}-${safe}")
            out.writeBytes(f.text.toByteArray(Charsets.UTF_8))
            DesktopLog.log("Subtitle", "字幕落盘: ${out.absolutePath}")
            out.absolutePath
        }
    }

    fun clearCache() { packageCache.clear() }
}
