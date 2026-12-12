package com.misatv.compose.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 检查更新（对齐上游 update_dialog.dart / update_gate.dart）。
 *
 * 复刻版版本号与上游 Flutter 版独立（本地 versionName=1.0-compose），
 * 因此这里只做「提示型」：拉取本项目 GitHub Releases 的最新 tag + 更新说明 +
 * 发布页链接，弹窗展示并提供跳转下载，不自动下载替换 APK（避免误导用户）。
 */
object UpdateChecker {
    private const val REPO = "Yuhaitao-920/MisaTV-Compose"
    private const val API = "https://api.github.com/repos/$REPO/releases/latest"
    const val RELEASES_PAGE = "https://github.com/$REPO/releases"

    data class Release(
        val version: String,
        val notes: String,
        val pageUrl: String,
        val apkUrl: String,
        val publishedAt: String,
        /** GitHub asset 的 digest（形如 sha256:xxx），用于应用内下载后校验；可能为空。 */
        val digest: String = "",
        val apkSize: Long = 0L,
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    suspend fun latest(): Result<Release> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(API)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "MisaTV-Compose")
                .get().build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) error("检查更新失败：HTTP ${res.code}")
                val body = res.body?.string().orEmpty()
                val obj = JSONObject(body)
                val tag = obj.optString("tag_name", "").ifBlank { obj.optString("name", "") }
                if (tag.isBlank()) error("发布信息中没有版本号")
                val notes = obj.optString("body", "").ifBlank { "本次发布没有填写更新说明。" }
                val page = obj.optString("html_url", RELEASES_PAGE).ifBlank { RELEASES_PAGE }
                var apk = ""
                var digest = ""
                var apkSize = 0L
                val assets = obj.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        val name = a.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apk = a.optString("browser_download_url", "")
                            digest = a.optString("digest", "")
                            apkSize = a.optLong("size", 0L)
                            break
                        }
                    }
                }
                Release(
                    version = tag,
                    notes = notes,
                    pageUrl = page,
                    apkUrl = apk,
                    publishedAt = obj.optString("published_at", ""),
                    digest = digest,
                    apkSize = apkSize,
                )
            }
        }
    }
}
