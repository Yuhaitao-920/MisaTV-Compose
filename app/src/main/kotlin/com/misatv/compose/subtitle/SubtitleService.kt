package com.misatv.compose.subtitle

import com.misatv.compose.RuntimeLog
import com.misatv.compose.data.AppJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/** 多字幕源聚合服务（对齐上游 SubtitleService）：assrt（需 token）+ SubtitleCat（免 token）。 */
class SubtitleService(
    private val assrtTokenProvider: () -> String,
    private val customApisProvider: () -> String = { "" },
    private val prefsProvider: () -> com.misatv.compose.data.Prefs? = { null },
) {
    init {
        // v124：字幕包缓存落盘（对齐上游 configurePackageStore）。
        runCatching { SubtitlePackageStore.configure(com.misatv.compose.data.Repository.appContext()) }
    }
    /** v119 一条自定义字幕接口：显示名 + URL 模板。 */
    private data class CustomApi(val name: String, val template: String)

    /** 解析「名称@URL」多行配置，跳过注释/空行/缺 @ 的行。 */
    private fun parseCustomApis(text: String): List<CustomApi> = text.lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .mapNotNull { line ->
            val at = line.indexOf('@')
            if (at <= 0 || at >= line.length - 1) return@mapNotNull null
            val name = line.substring(0, at).trim()
            val tpl = line.substring(at + 1).trim()
            if (name.isEmpty() || !tpl.startsWith("http", true)) return@mapNotNull null
            CustomApi(name, tpl)
        }

    /** 占位符替换：{title}/{year}/{season}/{episode}/{rawName}，值做 URL 编码。 */
    private fun fillTemplate(tpl: String, q: SubtitleQuery): String {
        val ep = q.episode?.toString()
            ?: if (q.customKeyword.isNotBlank()) "" else SubtitleNormalizer.extractEp(q.rawName.ifBlank { q.title })
        return tpl
            .replace("{title}", enc(q.effectiveTitle()))
            .replace("{year}", enc(q.year?.toString().orEmpty()))
            .replace("{season}", enc(q.season?.toString().orEmpty()))
            .replace("{episode}", enc(ep))
            .replace("{rawName}", enc(q.rawName.ifBlank { q.title }))
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val searchCache = LinkedHashMap<String, List<SubtitleCandidate>>()
    private val packageCache = LinkedHashMap<String, List<SubtitleChoice>>()

    private fun httpGet(url: String, headers: Map<String, String> = emptyMap()): String? = runCatching {
        val b = Request.Builder().url(url).header("User-Agent", UA)
        headers.forEach { (k, v) -> b.header(k, v) }
        client.newCall(b.build()).execute().use { r ->
            if (!r.isSuccessful) return null
            r.body?.string()
        }
    }.getOrNull()

    private fun httpBytes(url: String, headers: Map<String, String> = emptyMap()): ByteArray? = runCatching {
        val b = Request.Builder().url(url).header("User-Agent", UA)
        headers.forEach { (k, v) -> b.header(k, v) }
        client.newCall(b.build()).execute().use { r ->
            if (!r.isSuccessful) return null
            r.body?.bytes()
        }
    }.getOrNull()

    private fun searchKey(q: SubtitleQuery): String =
        "${q.title}|${q.episode}|${q.rawName}|${q.customKeyword}"

    fun cachedSearch(q: SubtitleQuery): List<SubtitleCandidate>? = searchCache[searchKey(q)]

    /** 并行检索两源，单源失败不影响其它。 */
    suspend fun search(q: SubtitleQuery, refresh: Boolean = false): List<SubtitleCandidate> = withContext(Dispatchers.IO) {
        val key = searchKey(q)
        if (!refresh) searchCache[key]?.let { if (it.isNotEmpty()) return@withContext it }

        val effective = q.effectiveTitle()
        val ep = if (q.episode != null) q.episode.toString()
                 else if (q.customKeyword.isNotBlank()) "" else SubtitleNormalizer.extractEp(q.rawName.ifBlank { q.title })
        val keywords = LinkedHashSet<String>()
        if (effective.isNotBlank() && !SubtitleNormalizer.isJunkKeyword(effective)) keywords.add(effective)
        SubtitleNormalizer.titleVariants(effective).forEach { if (!SubtitleNormalizer.isJunkKeyword(it)) keywords.add(it) }
        if (ep.isNotBlank()) {
            keywords.add("$effective $ep")
            SubtitleNormalizer.titleVariants(effective).forEach { keywords.add("$it $ep") }
        }
        val kwList = keywords.take(6).toList()
        RuntimeLog.log("Subtitle", "检索 title=$effective ep=$ep kw=$kwList tokenLen=${assrtTokenProvider().trim().length}")

        val jobs = mutableListOf<kotlinx.coroutines.Deferred<List<SubtitleCandidate>>>()
        if (assrtTokenProvider().isNotBlank()) {
            jobs.add(async { runCatching { searchAssrt(assrtTokenProvider().trim(), kwList) }.getOrElse {
                RuntimeLog.warn("Subtitle", "assrt 检索失败: ${it.message.orEmpty()}"); emptyList()
            } })
        }
        jobs.add(async { runCatching { searchCat(effective, ep) }.getOrElse {
            RuntimeLog.warn("Subtitle", "SubtitleCat 检索失败: ${it.message.orEmpty()}"); emptyList()
        } })
        // v119 自定义字幕接口：配置若干「名称@URL模板」，逐个检索，单条失败不影响其它。
        val customApis = parseCustomApis(customApisProvider())
        customApis.forEach { api ->
            jobs.add(async {
                runCatching { searchCustom(api, q) }.getOrElse {
                    RuntimeLog.warn("Subtitle", "自定义字幕接口「${api.name}」检索失败: ${it.message.orEmpty()}"); emptyList()
                }
            })
        }

        val all = jobs.awaitAll().flatten()
        val result = sortCandidates(all, effective)
        if (result.isNotEmpty()) searchCache[key] = result
        result
    }

    /** 候选排序：中文优先 + 标题精确命中优先。 */
    private fun sortCandidates(list: List<SubtitleCandidate>, title: String): List<SubtitleCandidate> {
        val want = title.trim().lowercase().replace(Regex("\\s+"), "")
        fun zhOf(c: SubtitleCandidate) = if (Regex("简|繁|中文|中英|双语|zh", RegexOption.IGNORE_CASE)
                .containsMatchIn("${c.language} ${c.detail} ${c.subname}")) 0 else 1
        fun exactOf(c: SubtitleCandidate) = if (want.isNotEmpty() && c.title.trim().lowercase().replace(Regex("\\s+"), "") == want) 0 else 1
        return list.sortedWith(compareBy<SubtitleCandidate> { zhOf(it) }.thenBy { exactOf(it) })
    }

    // ── assrt ──
    private fun searchAssrt(token: String, keywords: List<String>): List<SubtitleCandidate> {
        val tried = HashSet<String>()
        val out = mutableListOf<SubtitleCandidate>()
        for (rawKw in keywords) {
            val kw = rawKw.trim()
            if (kw.isEmpty() || !tried.add(kw.lowercase())) continue
            var body = assrtSearchOnce(token, kw)
            if (body == null) continue
            if (out.isEmpty()) {
                // 主关键词空结果重试一次（避开瞬时抖动/首次限流）
                val parsed0 = parseAssrtSearch(body)
                if (parsed0.isEmpty()) {
                    Thread.sleep(800)
                    body = assrtSearchOnce(token, kw)
                    if (body == null) continue
                }
            }
            val parsed = parseAssrtSearch(body)
            if (parsed.isNotEmpty()) { out.addAll(parsed); break }
        }
        return out
    }

    private fun assrtSearchOnce(token: String, kw: String): String? {
        val url = "https://api.assrt.net/v1/sub/search?q=${enc(kw)}&token=${enc(token)}"
        return httpGet(url)
    }

    private fun parseAssrtSearch(body: String): List<SubtitleCandidate> {
        val root = runCatching { AppJson.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return emptyList()
        val status = (root["status"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: 0
        if (status != 0) {
            val errmsg = (root["errmsg"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
            throw SubtitleException(errmsg.ifBlank { "assrt 错误码 $status" })
        }
        val sub = root["sub"] as? JsonObject ?: return emptyList()
        val subs = sub["subs"] as? JsonArray ?: return emptyList()
        val out = mutableListOf<SubtitleCandidate>()
        for (el in subs) {
            if (el !is JsonObject) continue
            val id = str(el["id"]).ifBlank { str(el["fileid"]) }
            if (id.isEmpty()) continue
            val nativeName = str(el["native_name"])
            val mTitleBot = str(el["m_title_bot"])
            val mTitle = str(el["m_title"])
            val videoName = str(el["videoname"]).ifBlank { str(el["m_videoname"]) }
            val subName = str(el["sub_name"])
            val display = listOf(nativeName, mTitleBot, mTitle, videoName, subName).firstOrNull { it.isNotBlank() && it != "不知道" }
            if (display.isNullOrBlank()) continue
            val langObj = el["lang"] as? JsonObject
            val lang = (langObj?.get("desc") as? kotlinx.serialization.json.JsonPrimitive)?.content
                ?.ifBlank { str(el["m_lang"]) } ?: str(el["m_lang"])
            val site = str(el["release_site"]).ifBlank { str(el["m_rl_name"]) }
            val subType = str(el["subtype"])
            val mSubType = str(el["m_subtype"])
            val format = if (subType.matches(Regex("^\\d+$"))) mSubType else subType.ifBlank { mSubType }
            out.add(SubtitleCandidate(
                providerId = "assrt", providerName = "assrt（伪射手，需 token）",
                id = id, title = display, language = lang,
                format = format.lowercase(), downloadUrl = "",
                subname = videoName.ifBlank { display }, detail = site,
                videoName = videoName, episodeHint = SubtitleParser.epOf(videoName.ifBlank { display }),
            ))
        }
        return out
    }

    private fun assrtDetail(token: String, id: String): AssrtDetail {
        val url = "https://api.assrt.net/v1/sub/detail?id=${enc(id)}&token=${enc(token)}"
        val body = httpGet(url) ?: return AssrtDetail()
        val root = runCatching { AppJson.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return AssrtDetail()
        val sub = root["sub"] as? JsonObject ?: return AssrtDetail()
        val subs = sub["subs"] as? JsonArray ?: return AssrtDetail()
        val first = subs.firstOrNull() as? JsonObject ?: return AssrtDetail()
        var direct = ""
        var directName = ""
        (first["filelist"] as? JsonArray)?.forEach { f ->
            if (f !is JsonObject || direct.isNotEmpty()) return@forEach
            val fn = str(f["f"]); val fu = str(f["url"])
            if (!Regex("\\.(srt|ass|ssa|vtt|sub)$", RegexOption.IGNORE_CASE).containsMatchIn(fn.ifBlank { fu })) return@forEach
            if (fu.isNotEmpty()) { direct = fu; directName = fn.ifBlank { fu.substringAfterLast('/') } }
        }
        return AssrtDetail(str(first["url"]), str(first["filename"]), direct, directName)
    }

    // ── SubtitleCat（网页源）──
    private fun searchCat(title: String, ep: String): List<SubtitleCandidate> {
        val url = "https://www.subtitlecat.com/index.php?search=${enc(title)}"
        val html = httpGet(url) ?: return emptyList()
        val rows = mutableListOf<SubtitleCandidate>()
        val anchor = Regex("""<a[^>]*?href\s*=\s*(?:"([^"]*)"|'([^']*)')[^>]*>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)
        for (m in anchor.findAll(html)) {
            val href = (m.groupValues.getOrNull(1)?.ifBlank { m.groupValues.getOrNull(2) } ?: "").trim()
            if (!href.contains("subs/") || !Regex("\\.html?(\\?|#|$)", RegexOption.IGNORE_CASE).containsMatchIn(href)) continue
            val name = cleanHtml(m.groupValues.getOrNull(3).orEmpty())
            if (name.isBlank()) continue
            val abs = if (href.startsWith("http")) href else "https://www.subtitlecat.com${if (href.startsWith("/")) "" else "/"}$href"
            if (rows.any { it.id == abs }) continue
            rows.add(SubtitleCandidate(
                providerId = "subtitlecat", providerName = "SubtitleCat（免 token）",
                id = abs, title = name, language = "多语（下载时优先简中）", format = "srt",
                downloadUrl = abs, subname = name, detail = "", videoName = name, episodeHint = ep,
            ))
            if (rows.size >= 12) break
        }
        return rankCat(rows, title)
    }

    private fun rankCat(rows: List<SubtitleCandidate>, title: String): List<SubtitleCandidate> {
        val kws = listOf(SubtitleParser.normText(title)).filter { it.length >= 2 }
        data class R(val c: SubtitleCandidate, val exact: Int)
        val scored = rows.map { r ->
            val n = SubtitleParser.normText(r.title)
            val exact = if (kws.any { n == it }) 0 else if (kws.any { n.startsWith(it) }) 1 else 2
            R(r, exact)
        }.filter { r -> kws.any { SubtitleParser.normText(r.c.title).contains(it) } }
            .sortedBy { it.exact }
        return scored.take(6).map { it.c }
    }

    private fun cleanHtml(html: String): String = html.replace(Regex("<[^>]*>"), " ")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace(Regex("\\s+"), " ").trim()

    // ── v119 自定义字幕接口 ──
    /** 请求模板 URL：JSON 候选列表（url/title/language/format）或直接字幕文本。 */
    private fun searchCustom(api: CustomApi, q: SubtitleQuery): List<SubtitleCandidate> {
        val url = fillTemplate(api.template, q)
        RuntimeLog.log("Subtitle", "自定义接口「${api.name}」url=$url")
        val body = httpGet(url) ?: return emptyList()
        val trimmed = body.trim()
        // 直接返回字幕文本：包成一个候选（downloadUrl 就是模板 URL 本身）。
        if (SubtitleParser.looksLikeSubtitle(trimmed) || trimmed.startsWith("PK")) {
            return listOf(SubtitleCandidate(
                providerId = "custom:${api.name}", providerName = api.name,
                id = url, title = q.title.ifBlank { q.rawName }, language = "自定义", format = "srt",
                downloadUrl = url, subname = "${api.name}-${q.title}", detail = "",
                videoName = q.rawName, episodeHint = q.episode?.toString().orEmpty(),
            ))
        }
        // JSON 候选列表：支持根数组或 data/results/subtitles/list 字段。
        val root = runCatching { AppJson.parseToJsonElement(trimmed) }.getOrNull() ?: return emptyList()
        val arr: JsonArray? = when (root) {
            is JsonArray -> root
            is JsonObject -> {
                var found: JsonArray? = null
                for (key in listOf("data", "results", "subtitles", "list", "subs", "items")) {
                    val a = root[key] as? JsonArray
                    if (a != null) { found = a; break }
                }
                found
            }
            else -> null
        }
        if (arr == null) return emptyList()
        val out = mutableListOf<SubtitleCandidate>()
        for (el in arr) {
            if (el !is JsonObject) continue
            val dl = str(el["url"]).ifBlank { str(el["download"]) }.ifBlank { str(el["link"]) }
            if (dl.isEmpty()) continue
            val abs = if (dl.startsWith("http")) dl else
                if (dl.startsWith("/")) url.substringBefore("/") + dl
                else url.substringBeforeLast('/') + "/" + dl
            val title = str(el["title"]).ifBlank { str(el["name"]) }.ifBlank { q.title }
            val lang = str(el["language"]).ifBlank { str(el["lang"]) }
            val fmt = str(el["format"]).ifBlank { str(el["ext"]) }.ifBlank { "srt" }
            out.add(SubtitleCandidate(
                providerId = "custom:${api.name}", providerName = api.name,
                id = abs, title = title, language = lang, format = fmt.lowercase(),
                downloadUrl = abs, subname = str(el["subname"]).ifBlank { title },
                detail = str(el["detail"]), videoName = str(el["videoName"]).ifBlank { q.rawName },
                episodeHint = str(el["episode"]).ifBlank { str(el["ep"]) },
            ))
        }
        return out
    }

    /** 下载并解出字幕。包内多条时：返回第一条；choices 回调里带回全部供 UI 选。 */
    suspend fun download(c: SubtitleCandidate, videoName: String = "", ep: String = ""): SubtitleFile = withContext(Dispatchers.IO) {
        val cacheKey = "${c.providerId}|${c.id}"
        packageCache[cacheKey]?.let { if (it.isNotEmpty()) return@withContext it.first().toFile() }
        // v124：内存未命中再读落盘缓存（重启后复用，避免重复下载/解压）。
        SubtitlePackageStore.read(cacheKey)?.let { disk ->
            if (disk.isNotEmpty()) {
                packageCache[cacheKey] = disk
                return@withContext disk.first().toFile()
            }
        }

        val bytes: ByteArray
        val fileName: String
        if (c.providerId == "assrt") {
            val token = assrtTokenProvider().trim()
            if (token.isEmpty()) throw SubtitleException("尚未配置 assrt token，请先在「播放设置 → 外挂字幕」填写")
            val detail = assrtDetail(token, c.id)
            if (detail.direct.isNotBlank()) {
                val db = httpBytes(detail.direct)
                if (db != null && detectArchive(db) == null) {
                    val text = SubtitleParser.decode(db)
                    if (SubtitleParser.looksLikeSubtitle(text)) {
                        val name = detail.directName.ifBlank { c.subname }
                        val choice = SubtitleChoice(name, SubtitleParser.extOf(name), text)
                        packageCache[cacheKey] = listOf(choice)
                        SubtitlePackageStore.write(cacheKey, listOf(choice)) // v124 落盘
                        return@withContext choice.toFile()
                    }
                }
            }
            val pkgUrl = detail.url.ifBlank { detail.direct }
            if (pkgUrl.isBlank()) throw SubtitleException("未取得字幕下载地址（assrt detail 为空）")
            bytes = httpBytes(pkgUrl) ?: throw SubtitleException("字幕包下载失败")
            fileName = detail.filename.ifBlank { c.subname }
        } else if (c.providerId.startsWith("custom:")) {
            // v119 自定义接口：downloadUrl 是字幕直链（srt/ass/vtt/zip），直接下载解压。
            val direct = c.downloadUrl.ifBlank { c.id }
            if (direct.isBlank()) throw SubtitleException("自定义字幕候选缺少地址")
            bytes = httpBytes(direct) ?: throw SubtitleException("自定义字幕下载失败：$direct")
            fileName = c.subname.ifBlank { direct.substringAfterLast('/').substringBefore('?') }
        } else {
            val detailUrl = c.downloadUrl.ifBlank { c.id }
            if (detailUrl.isBlank()) throw SubtitleException("SubtitleCat 候选缺少详情页地址")
            val html = httpGet(detailUrl, mapOf("Referer" to "https://www.subtitlecat.com"))
                ?: throw SubtitleException("SubtitleCat 详情页打开失败")
            val srtUrl = pickCatSrt(html) ?: throw SubtitleException("该条目没有可直接下载的字幕")
            bytes = httpBytes(srtUrl, mapOf("Referer" to detailUrl)) ?: throw SubtitleException("字幕文件下载失败")
            fileName = srtUrl.substringAfterLast('/').substringBefore('?')
        }

        val choices = unpack(bytes, fileName, videoName.ifBlank { c.videoName.ifBlank { c.subname } }, ep.ifBlank { c.episodeHint })
        if (choices.isEmpty()) throw SubtitleException("字幕包内未找到可识别的字幕")
        packageCache[cacheKey] = choices
        SubtitlePackageStore.write(cacheKey, choices) // v124 落盘
        // 多条时抛异常让 UI 弹出选择；单条直接返回。
        if (choices.size > 1) throw SubtitleChoicesException(choices)
        choices.first().toFile()
    }

    fun cachedChoices(c: SubtitleCandidate): List<SubtitleChoice>? {
        val key = "${c.providerId}|${c.id}"
        return packageCache[key] ?: SubtitlePackageStore.read(key)?.also { packageCache[key] = it }
    }

    /**
     * v130 上游「记住上次选择的字幕」：按 resource|episode 找到上次选的 {p,i,n}，
     * 从包缓存读回该条（命中即返回，零网络）。缓存丢失/条目不在时返回 null 走正常搜索。
     */
    fun recallChoice(resource: String, episode: String): SubtitleFile? {
        val prefs = prefsProvider() ?: return null
        val remembered = SubtitleChoiceMemory.get(prefs, resource, episode) ?: return null
        if (remembered.providerId.isBlank() || remembered.id.isBlank()) return null
        val key = "${remembered.providerId}|${remembered.id}"
        val choices = packageCache[key] ?: SubtitlePackageStore.read(key)?.also { packageCache[key] = it }
            ?: return null
        val hit = if (remembered.name.isNotBlank()) {
            // 上游 v83 SubtitleChoice.restoreFile：同一字幕包可能覆盖整季，
            // 记忆项失效时绝不能用第一条顶上，否则会把别集字幕贴到本集。
            choices.firstOrNull { it.name == remembered.name }
        } else {
            // 早期记忆没有文件名，维持原来的第一条兜底。
            choices.firstOrNull()
        }
        return hit?.toFile()
    }

    /** 记住本集选了哪条字幕。 */
    fun rememberChoice(resource: String, episode: String, providerId: String, id: String, name: String) {
        val prefs = prefsProvider() ?: return
        SubtitleChoiceMemory.remember(prefs, resource, episode, RememberedSubtitle(providerId, id, name))
    }

    /** 关闭字幕时清掉本集记忆。 */
    fun forgetChoice(resource: String, episode: String) {
        val prefs = prefsProvider() ?: return
        SubtitleChoiceMemory.forget(prefs, resource, episode)
    }

    /** v124：体检指定字幕文本（SRT/ASS 时间轴），返回「疑似摘要」等徽标；判不出来返回空串。 */
    fun healthBadgeOf(key: String): String {
        val choices = packageCache[key] ?: SubtitlePackageStore.read(key) ?: return ""
        val text = choices.firstOrNull()?.text ?: return ""
        return inspectSubtitleHealth(text).badge
    }

    /** 清除落盘字幕缓存（设置页入口调用）。 */
    fun clearPackageCache() {
        packageCache.clear()
        SubtitlePackageStore.clear()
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
        // 简中 > 繁中 > 中文 > 英文 > 第一条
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
        if (bytes.size < 6) return null
        if (bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) return "zip"
        if (bytes[0] == 0x52.toByte() && bytes[1] == 0x61.toByte() && bytes[2] == 0x72.toByte() && bytes[3] == 0x21.toByte()) return "rar"
        // 7z 魔数：37 7A BC AF 27 1C
        if (bytes[0] == 0x37.toByte() && bytes[1] == 0x7A.toByte() && bytes[2] == 0xBC.toByte() &&
            bytes[3] == 0xAF.toByte() && bytes[4] == 0x27.toByte() && bytes[5] == 0x1C.toByte()) return "7z"
        return null
    }

    /** zip 解压出所有字幕条目；非 zip 当作单个字幕文本。 */
    private fun unpack(bytes: ByteArray, fileName: String, videoName: String, ep: String): List<SubtitleChoice> {
        val kind = detectArchive(bytes)
        // v130：RAR/7z 明确诊断，不再当成乱码文本误报「包内未找到字幕」。
        // Android 侧不引入第三方解压库（体积/兼容风险），提示换 ZIP 源或手动解压。
        if (kind == "rar" || kind == "7z") {
            throw SubtitleException("字幕包是 ${kind.uppercase()} 格式，当前不支持直接解包；请换 ZIP 源或手动解压后本地导入")
        }
        if (kind != "zip") {
            val text = SubtitleParser.decode(bytes)
            if (!SubtitleParser.looksLikeSubtitle(text)) return emptyList()
            return listOf(SubtitleChoice(fileName.ifBlank { "字幕.srt" }, SubtitleParser.extOf(fileName), text))
        }
        val out = mutableListOf<SubtitleChoice>()
        runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val name = entry.name.substringAfterLast('/')
                        val ext = SubtitleParser.extOf(name)
                        if (ext in setOf("srt", "ass", "ssa", "vtt")) {
                            val text = SubtitleParser.decode(zis.readBytes())
                            if (SubtitleParser.looksLikeSubtitle(text) || text.isNotBlank()) {
                                out.add(SubtitleChoice(name, ext, text))
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
        // v130 上游 pick_entry.dart：扩展名+片名/集号匹配+语言优先+SDH降权+噪声剔除。
        // 打分只用于排序（最优排第一并交给 UI 标"推荐"），不剥夺用户选择权。
        if (out.size > 1) {
            val ranked = rankSubtitleChoices(
                out,
                nameOf = { it.name },
                sizeOf = { it.byteLength },
                videoName = videoName,
                ep = ep,
            )
            out.clear()
            out.addAll(ranked)
        }
        return out
    }

    private fun str(e: kotlinx.serialization.json.JsonElement?): String =
        (e as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim().orEmpty()

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    fun close() { client.dispatcher.executorService.shutdown() }

    private data class AssrtDetail(
        val url: String = "", val filename: String = "", val direct: String = "", val directName: String = "",
    )

    companion object { const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/126.0 Safari/537.36" }
}
