package com.misatv.compose.player

import android.content.Context
import com.misatv.compose.RuntimeLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * m3u8 去广告接线桥（对齐上游「/play 中继取到清单后、回给播放器之前净化」）。
 *
 * 本地播放器直接吃 URL，没有中间的清单层，因此在 [com.misatv.compose.data.Repository.playUrl]
 * 拿到 http(s) 的 .m3u8 直链后调本桥：
 *   1. OkHttp 带本次请求的 headers 拉取清单原文；
 *   2. [M3u8Purify.purifyVodM3u8] 只处理点播清单（含 ENDLIST），直播滚动清单不碰；
 *   3. 只有 removed>0（真删了广告段）才把清洗后的清单写到 cacheDir 本地文件——
 *      清洗过程已把相对分片地址 resolve 成绝对 URL，分片请求仍走播放器的 http factory，
 *      全局 headers（Referer/UA/Cookie）照常携带，不会 403；
 *   4. 任何异常 / 未删段 / 不适用 → 静默返回原 URL，不改变原有播放路径。
 */
object M3u8PurifyBridge {
    private const val TAG = "M3u8Purify"
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun purifyIfNeeded(
        context: Context,
        url: String,
        headers: Map<String, String>,
    ): String = withContext(Dispatchers.IO) {
        runCatching {
            val lower = url.lowercase()
            if (!lower.startsWith("http")) return@runCatching url
            // 只对明确的 m3u8 清单地址做净化；加固壳的 127.0.0.1/proxy 取流地址不动。
            if (!lower.substringBefore('?').endsWith(".m3u8") && !lower.contains(".m3u8?")) {
                return@runCatching url
            }
            val reqBuilder = Request.Builder().url(url)
            headers.forEach { (k, v) -> if (v.isNotBlank()) reqBuilder.header(k, v) }
            val response = client.newCall(reqBuilder.build()).execute()
            val text = response.use { resp ->
                if (!resp.isSuccessful) return@runCatching url
                resp.body?.string().orEmpty()
            }
            if (text.isEmpty()) return@runCatching url
            val result = M3u8Purify.purifyVodM3u8(text, url, emptyList())
            if (result == null || result.removed <= 0) {
                RuntimeLog.log(TAG, "未删广告段或点播清单不适用，用原文 url=${url.take(100)}")
                return@runCatching url
            }
            // 写本地清单：分片已在净化过程中 resolve 为绝对地址。
            val key = md5(url)
            val dir = File(context.applicationContext.cacheDir, "m3u8_purify")
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, "$key.m3u8")
            file.writeText(result.text, Charsets.UTF_8)
            RuntimeLog.log(TAG, "去广告命中：删除 ${result.removed}/${result.total} 段 → ${file.absolutePath}")
            "file://${file.absolutePath}"
        }.getOrElse { e ->
            RuntimeLog.warn(TAG, "净化失败，回退原地址：${e.message.orEmpty()}")
            url
        }
    }

    private fun md5(s: String): String {
        val bytes = MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
