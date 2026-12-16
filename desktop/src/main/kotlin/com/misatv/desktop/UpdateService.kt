package com.misatv.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 检查更新（对齐上游 services/update/update_service.dart + core/net/github_proxy.dart）。
 *
 * 版本比较、release JSON 解析、资产挑选都是纯函数；网络部分只有 latest()。
 * GitHub API 国内直连经常超时，按上游走 gh-proxy 优先、直连兜底。
 */
object UpdateService {
    /** 上游 kGithubRepo。 */
    const val REPO = "yagami-hue/MisaTV"
    /** 桌面复刻版本（本 Kotlin 实现独立版本号，对齐上游版本节奏）。 */
    const val LOCAL_VERSION = "1.0.0"
    const val RELEASES_URL = "https://github.com/$REPO/releases/latest"
    private const val GITHUB_PROXY = "https://gh-proxy.com/"

    data class Release(
        val version: String,
        val tag: String,
        val notes: String,
        val htmlUrl: String,
        val downloadUrl: String = "",
        val assetName: String = "",
        val assetSize: Long = 0,
        val assetDigest: String = "",
        val publishedAt: String = "",
    ) {
        /** 实际要打开的下载地址：GitHub 资产统一走 gh-proxy 加速。 */
        val openUrl: String get() = if (downloadUrl.isNotEmpty()) ghProxyUrl(downloadUrl) else htmlUrl
    }

    private data class Asset(
        val name: String, val url: String, val size: Long, val digest: String
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true).followSslRedirects(true)
        .build()

    private val json = kotlinx.serialization.json.Json {
        ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true
    }

    /** 给 GitHub 域名加 gh-proxy 前缀（对齐上游 ghProxyUrl）。 */
    fun ghProxyUrl(url: String): String {
        val text = url.trim()
        if (text.isEmpty()) return text
        val host = runCatching { java.net.URI(text).host?.lowercase(Locale.ROOT) }.getOrNull() ?: ""
        val githubHosts = setOf(
            "github.com", "www.github.com", "api.github.com",
            "raw.githubusercontent.com", "objects.githubusercontent.com", "avatars.githubusercontent.com",
        )
        if (host !in githubHosts || text.startsWith(GITHUB_PROXY)) return text
        return GITHUB_PROXY + text
    }

    /** gh-proxy 优先、直连兜底（对齐上游 ghProxyCandidates）。 */
    private fun candidates(url: String): List<String> {
        val p = ghProxyUrl(url)
        return if (p == url) listOf(url) else listOf(p, url)
    }

    private fun getText(url: String): String? {
        for (c in candidates(url)) {
            try {
                val req = Request.Builder().url(c)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "MisaTV-updater").build()
                client.newCall(req).execute().use { r ->
                    if (r.code == 200) {
                        val body = r.body?.string()
                        if (!body.isNullOrBlank()) return body
                    }
                }
            } catch (e: Exception) {
                DesktopLog.warn("Update", "请求失败（$c）：${e.message}")
            }
        }
        return null
    }

    /** 取最新版本：先看 release，其次 release 列表，最后退回 tag。 */
    suspend fun latest(): Release? = withContext(Dispatchers.IO) {
        val directRaw = getText("https://api.github.com/repos/$REPO/releases/latest")
        if (directRaw != null) {
            runCatching {
                val obj = json.parseToJsonElement(directRaw) as? kotlinx.serialization.json.JsonObject
                if (obj != null) parseGithubRelease(obj)?.let { return@withContext it }
            }
        }
        val listRaw = getText("https://api.github.com/repos/$REPO/releases?per_page=10")
        if (listRaw != null) {
            runCatching {
                val arr = json.parseToJsonElement(listRaw) as? kotlinx.serialization.json.JsonArray
                if (arr != null) for (item in arr) {
                    val obj = item as? kotlinx.serialization.json.JsonObject ?: continue
                    if (obj["draft"]?.toString() == "true" || obj["prerelease"]?.toString() == "true") continue
                    val release = parseGithubRelease(obj)
                    if (release != null && release.tag.isNotEmpty()) return@withContext release
                }
            }
        }
        val tagsRaw = getText("https://api.github.com/repos/$REPO/tags?per_page=30")
        if (tagsRaw != null) {
            runCatching {
                val arr = json.parseToJsonElement(tagsRaw) as? kotlinx.serialization.json.JsonArray ?: return@runCatching
                var best = ""
                for (item in arr) {
                    val name = (item as? kotlinx.serialization.json.JsonObject)?.get("name")?.toString()?.trim('"') ?: continue
                    if (!looksLikeVersionTag(name)) continue
                    if (best.isEmpty() || compareVersions(normalizeVersion(name), normalizeVersion(best)) > 0) best = name
                }
                if (best.isNotEmpty()) return@withContext Release(
                    version = normalizeVersion(best), tag = best, notes = "",
                    htmlUrl = "https://github.com/$REPO/releases/tag/$best",
                )
            }
        }
        DesktopLog.log("Update", "仓库里还没有 release 或 tag，跳过更新提示")
        null
    }

    /** 只有确实比本地新才返回 release。 */
    suspend fun check(): Release? {
        val release = latest() ?: return null
        val newer = isNewer(release.version, LOCAL_VERSION)
        DesktopLog.log("Update", "检查更新：远端 v${release.version} / 本地 v$LOCAL_VERSION → ${if (newer) "有更新" else "已是最新"}")
        return if (newer) release else null
    }

    fun parseGithubRelease(obj: kotlinx.serialization.json.JsonObject): Release? {
        fun s(key: String, fallback: String = "") =
            (obj[key] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it != "null" } ?: fallback
        val tag = s("tag_name", s("name"))
        val picked = pickAsset(obj["assets"] as? kotlinx.serialization.json.JsonArray)
        val version = normalizeVersion(tag)
        if (version.isEmpty()) return null
        return Release(
            version = version,
            tag = tag,
            notes = s("body").trim(),
            htmlUrl = s("html_url", RELEASES_URL),
            downloadUrl = picked?.url ?: "",
            assetName = picked?.name ?: "",
            assetSize = picked?.size ?: 0,
            assetDigest = picked?.digest ?: "",
            publishedAt = s("published_at"),
        )
    }

    /** 挑 Windows 资产：.zip(带 windows/win token) 优先，其次 .exe/.msi，绝不跨平台回退。 */
    private fun pickAsset(assets: kotlinx.serialization.json.JsonArray?): Asset? {
        if (assets == null) return null
        val usable = mutableListOf<Asset>()
        for (item in assets) {
            val o = item as? kotlinx.serialization.json.JsonObject ?: continue
            val url = (o["browser_download_url"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: continue
            if (url.isEmpty()) continue
            val size = (o["size"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() ?: 0
            usable += Asset(
                name = (o["name"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "",
                url = url, size = size,
                digest = (o["digest"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "",
            )
        }
        val matches = usable.filter { a ->
            val l = a.name.lowercase(Locale.ROOT)
            l.endsWith(".exe") || l.endsWith(".msi") ||
                (l.endsWith(".zip") && hasPlatformToken(l, listOf("windows", "win", "win32", "win64")))
        }
        matches.firstOrNull { it.name.lowercase(Locale.ROOT).endsWith(".zip") }?.let { return it }
        return matches.firstOrNull { it.name.lowercase(Locale.ROOT).let { n -> n.endsWith(".exe") || n.endsWith(".msi") } }
    }

    private fun hasPlatformToken(name: String, tokens: List<String>): Boolean {
        for (t in tokens) {
            val re = Regex("(^|[-_.])${Regex.escape(t)}([-_.]|$)", RegexOption.IGNORE_CASE)
            if (re.containsMatchIn(name)) return true
        }
        return false
    }

    /** tag 是否长得像版本号：v0.9.1 / 0.9 / 1.2.3.4 / v1.0.0-beta.1。 */
    fun looksLikeVersionTag(raw: String): Boolean =
        Regex("^[vV]?\\d+(\\.\\d+){1,3}(-[-\\w.]+)?$").matches(raw.trim())

    /** v0.9.1、0.9.1-beta+3 一律归一到 0.9.1。 */
    fun normalizeVersion(raw: String): String {
        var text = raw.trim()
        if (text.lowercase(Locale.ROOT).startsWith("v")) text = text.substring(1)
        val cut = text.indexOf('+')
        if (cut >= 0) text = text.substring(0, cut)
        return text.trim()
    }

    /** 逐段数值比较（0.10.0 > 0.9.9），段数不同补 0，同号预发布更低。 */
    fun compareVersions(a: String, b: String): Int {
        fun split(raw: String): Pair<List<Int>, String> {
            val text = normalizeVersion(raw)
            val dash = text.indexOf('-')
            val core = if (dash >= 0) text.substring(0, dash) else text
            val pre = if (dash >= 0) text.substring(dash + 1) else ""
            val parts = core.split('.').map { it.replace(Regex("[^0-9]"), "").toIntOrNull() ?: 0 }
            return parts to pre
        }
        val (left, leftPre) = split(a)
        val (right, rightPre) = split(b)
        val depth = maxOf(left.size, right.size)
        for (i in 0 until depth) {
            val l = if (i < left.size) left[i] else 0
            val r = if (i < right.size) right[i] else 0
            if (l != r) return l - r
        }
        if (leftPre == rightPre) return 0
        if (leftPre.isEmpty()) return 1
        if (rightPre.isEmpty()) return -1
        return leftPre.compareTo(rightPre)
    }

    fun isNewer(remote: String, local: String): Boolean = compareVersions(remote, local) > 0
}
