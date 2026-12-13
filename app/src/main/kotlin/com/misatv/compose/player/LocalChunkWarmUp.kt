package com.misatv.compose.player

import com.misatv.compose.RuntimeLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * 加固壳本机取流地址预热（对齐上游 JarSpiderService.warmUpLocalPlayUrl）。
 *
 * 背景：加固壳的 playerContent 有时不返回 CDN 直链，而是返回壳 native 层临时起的
 * 本机分片服务地址 `http://127.0.0.1:<壳端口>/chunk?id=...&thread=...&chunk=...`。
 * 该服务在 playerContent 返回后需要短暂完成「会话登记」，若播放器（Media3）此时
 * 立即并发探测，壳内取流服务在会话登记前后会互相覆盖，导致一直加载不出画面。
 * 上游在把地址交给播放器前先做一次轻量探测完成登记，这里等价实现：
 * 起播前用一个 Range 请求（只取 1 字节）探测本机地址，确认服务就绪并把状态码 /
 * Content-Type 写进运行日志，便于区分「端口不通」与「会话竞态」。
 *
 * 只处理 127.0.0.1/localhost 的 /chunk、/proxy 地址，其它直链原样跳过（零开销）。
 */
object LocalChunkWarmUp {

    data class Result(val ok: Boolean, val detail: String)

    /** 是否是需要预热的壳本机取流地址。 */
    fun isLocalServe(url: String): Boolean {
        val u = url.lowercase()
        if (!(u.contains("127.0.0.1") || u.contains("localhost"))) return false
        return u.contains("/chunk") || u.contains("/proxy")
    }

    /**
     * 预热探测：Range GET 首字节，确认壳本机服务可连。最多 2 次，短超时。
     * 不消费有意义的数据（仅 1 字节），不打断后续 Media3 正常取流。
     */
    suspend fun warmUp(url: String, headers: Map<String, String>): Result = withContext(Dispatchers.IO) {
        var last = Result(false, "未探测")
        repeat(2) { attempt ->
            var conn: HttpURLConnection? = null
            try {
                conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 4_000
                conn.readTimeout = 6_000
                conn.requestMethod = "GET"
                conn.setRequestProperty("Range", "bytes=0-0")
                headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
                val code = conn.responseCode
                val type = conn.contentType.orEmpty()
                val read = runCatching { conn.inputStream.use { it.read() } }.getOrDefault(-1)
                // 206=标准分片响应；200=壳忽略 Range 但仍可连；416=范围不可满足但服务在。
                val ok = code in 200..206 || code == 416
                last = Result(ok, "第${attempt + 1}次 status=$code type=$type firstByte=$read")
                if (ok) return@withContext last
            } catch (e: Throwable) {
                last = Result(false, "第${attempt + 1}次失败：${e.message.orEmpty()}")
            } finally {
                runCatching { conn?.disconnect() }
            }
        }
        last
    }
}
