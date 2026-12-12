package com.misatv.compose.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * 对齐上游 core/net/{doh_client,doh_client_io,github_proxy,download_mirrors,runtime_fetch}.dart。
 *
 * 只做「下载/取址可靠性」这一层，不改动 [Net.client] 的常规请求语义，避免影响订阅、
 * 直播、图片等既有链路：
 *  - [DohDns]：连接前用 DoH JSON 拿真实 A 记录，绕开被污染的本地 DNS；失败回退系统解析。
 *  - [ghProxyCandidates]：GitHub 域名加 gh-proxy 加速前缀，代理失败仍可直连兜底。
 *  - [rankMirrors] / [probeSpeed]：多线路并发测速，按实测速度降序返回可达地址。
 *  - [fetchToFile] / [fetchToString]：带响应头超时、静默超时、每地址重试的可靠取件，
 *    日志只记去 query 的 URL，不泄露 token/签名。
 */
object NetReliability {
    private const val USER_AGENT = "MisaTV-Compose/0.1"
    private const val PROBE_BYTES = 256 * 1024
    private const val MIN_PROBE_BYTES = 32 * 1024
    private const val PROBE_LIMIT_MS = 5_000L
    private const val HEADER_TIMEOUT_MS = 30_000L
    private const val STALL_TIMEOUT_MS = 45_000L
    private const val ATTEMPTS_PER_URL = 2

    /** 国内可用的 DoH JSON 接口，按序尝试。 */
    private val DOH_SERVERS = listOf(
        "https://doh.pub/dns-query",
        "https://dns.alidns.com/resolve",
        "https://1.12.12.12/dns-query",
    )

    /** GitHub 加速线路。 */
    private const val GH_PROXY = "https://gh-proxy.com/"
    private val GITHUB_HOSTS = setOf(
        "github.com", "www.github.com", "api.github.com",
        "raw.githubusercontent.com", "objects.githubusercontent.com",
        "avatars.githubusercontent.com",
    )

    /** 给 GitHub 域名加 gh-proxy 前缀；非 GitHub 地址原样返回。 */
    fun ghProxyUrl(url: String): String {
        val text = url.trim()
        if (text.isEmpty()) return text
        val host = runCatching { java.net.URI(text).host }.getOrNull()?.lowercase().orEmpty()
        if (host !in GITHUB_HOSTS) return text
        if (text.startsWith(GH_PROXY, ignoreCase = true)) return text
        return GH_PROXY + text
    }

    /** gh-proxy 优先、直连兜底的候选列表。 */
    fun ghProxyCandidates(url: String): List<String> {
        val text = url.trim()
        if (text.isEmpty()) return emptyList()
        val proxied = ghProxyUrl(text)
        return if (proxied == text) listOf(text) else listOf(proxied, text)
    }

    // ── DoH ──────────────────────────────────────────────────────────────────

    /** 用 DoH JSON 解析域名；任何环节失败回退系统 DNS，保证可用性。 */
    object DohDns : Dns {
        private val cache = java.util.concurrent.ConcurrentHashMap<String, InetAddress>()
        // 解析 DoH 服务器自身必须走系统 DNS，避免递归；超时短，避免拖慢连接。
        private val dohHttp = OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .dns(Dns.SYSTEM)
            .build()

        override fun lookup(hostname: String): List<InetAddress> {
            if (hostname.isEmpty() || hostname == "localhost") return Dns.SYSTEM.lookup(hostname)
            val addresses = Dns.SYSTEM.lookup(hostname)
            // 域名已能解析到非保留地址时不额外查询，避免给所有请求加延迟。
            if (addresses.any { usable(it) }) return addresses
            cache[hostname]?.let { return listOf(it) }
            for (server in DOH_SERVERS) {
                val ip = query(server, hostname) ?: continue
                val parsed = runCatching { InetAddress.getByName(ip) }.getOrNull()
                if (parsed != null && usable(parsed)) {
                    cache[hostname] = parsed
                    return listOf(parsed) + addresses
                }
            }
            return addresses
        }

        private fun usable(addr: InetAddress): Boolean {
            val raw = addr.address
            // 排除系统 DNS 劫持常见的 127./0.0.0.0，避免把拦截页当有效解析。
            if (raw.size == 4 && (raw[0] == 0.toByte() || raw[0] == 127.toByte())) return false
            return true
        }

        private fun query(server: String, host: String): String? = try {
            val url = "$server?name=${java.net.URLEncoder.encode(host, "UTF-8")}&type=A"
            val req = Request.Builder().url(url).header("Accept", "application/dns-json").get().build()
            dohHttp.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return null
                val obj = JSONObject(res.body?.string().orEmpty())
                val answers = obj.optJSONArray("Answer") ?: return null
                for (i in 0 until answers.length()) {
                    val a = answers.optJSONObject(i) ?: continue
                    if (a.optInt("type", -1) == 1) {
                        val data = a.optString("data", "")
                        if (data.isNotEmpty() && !data.startsWith("127.")) return data
                    }
                }
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    /** 带 DoH 解析的下载客户端（仅下载/取址用，不影响全局请求）。 */
    val dohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(STALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .dns(DohDns)
            .followRedirects(true)
            .build()
    }

    // ── 镜像测速 ─────────────────────────────────────────────────────────────

    /** 单条线路实测速度（bytes/ms），不可达返回 0；只读开头一小段（Range）。 */
    suspend fun probeSpeed(url: String): Double = withContext(Dispatchers.IO) {
        val client = OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(PROBE_LIMIT_MS, TimeUnit.MILLISECONDS)
            .build()
        try {
            val req = Request.Builder().url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept-Encoding", "identity")
                .header("Range", "bytes=0-${PROBE_BYTES - 1}")
                .get().build()
            val start = System.nanoTime()
            client.newCall(req).execute().use { res ->
                if (res.code >= 400) return@withContext 0.0
                val body = res.body ?: return@withContext 0.0
                var bytes = 0
                body.byteStream().use { input ->
                    val buf = ByteArray(16 * 1024)
                    var read: Int
                    while (input.read(buf).also { read = it } != -1) {
                        bytes += read
                        if (bytes >= PROBE_BYTES) break
                    }
                }
                if (bytes < MIN_PROBE_BYTES) return@withContext 0.0
                val ms = (System.nanoTime() - start) / 1_000_000.0
                bytes / (ms.coerceAtLeast(1.0))
            }
        } catch (_: Throwable) {
            0.0
        } finally {
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
        }
    }

    /** 并发测速后按速度降序返回可达地址；全部不可达返回空表。 */
    suspend fun rankMirrors(urls: Iterable<String>): List<String> = withContext(Dispatchers.IO) {
        val list = urls.toSet().toList()
        if (list.size <= 1) return@withContext list
        val scored = list.map { url -> async { url to probeSpeed(url) } }.awaitAll()
        scored.filter { it.second > 0 }
            .sortedByDescending { it.second }
            .map { it.first }
    }

    // ── 可靠取件 ─────────────────────────────────────────────────────────────

    /** 日志里的 URL 去掉 query，避免把 token/签名写进日志。 */
    private fun safeUrl(url: String): String = try {
        val u = java.net.URI(url)
        if (u.query != null) "${u.scheme}://${u.authority}${u.path}?…" else url
    } catch (_: Throwable) {
        url.substringBefore("?")
    }

    /**
     * 按顺序尝试多个地址，返回第一个取到的文本。
     * 每个地址最多重试 [ATTEMPTS_PER_URL] 次；超时/失败换下一个。全失败抛最后一次错误。
     */
    suspend fun fetchToString(
        urls: List<String>,
        headers: Map<String, String> = emptyMap(),
        tag: String = "fetch",
    ): String = withContext(Dispatchers.IO) {
        var lastError: Throwable? = null
        for (url in urls) {
            repeat(ATTEMPTS_PER_URL) { attempt ->
                val req = Request.Builder().url(url).header("User-Agent", USER_AGENT)
                    .header("Accept-Encoding", "identity").get().apply {
                        headers.forEach { (k, v) -> header(k, v) }
                    }.build()
                try {
                    dohClient.newCall(req).execute().use { res ->
                        if (!res.isSuccessful) throw IllegalStateException("HTTP ${res.code}")
                        return@withContext res.body?.string().orEmpty()
                    }
                } catch (e: Throwable) {
                    lastError = e
                    com.misatv.compose.RuntimeLog.log(tag, "取文本失败（${safeUrl(url)} 第${attempt + 1}次）：${e.message ?: ""}")
                }
            }
        }
        throw lastError ?: IllegalStateException("所有地址均失败")
    }

    /**
     * 下载到文件：先写 `.part`，确认写满（收到字节 ≥ minBytes）再改名为目标，
     * 中途失败不留残缺文件。每地址重试，失败换下一个。返回实际字节数。
     */
    suspend fun fetchToFile(
        urls: List<String>,
        target: java.io.File,
        headers: Map<String, String> = emptyMap(),
        minBytes: Long = 1L,
        tag: String = "fetch",
        onProgress: ((received: Long, total: Long) -> Unit)? = null,
    ): Long = withContext(Dispatchers.IO) {
        var lastError: Throwable? = null
        for (url in urls) {
            repeat(ATTEMPTS_PER_URL) { attempt ->
                val req = Request.Builder().url(url).header("User-Agent", USER_AGENT)
                    .header("Accept-Encoding", "identity").get().apply {
                        headers.forEach { (k, v) -> header(k, v) }
                    }.build()
                val part = java.io.File(target.absolutePath + ".part")
                try {
                    dohClient.newCall(req).execute().use { res ->
                        if (!res.isSuccessful) throw IllegalStateException("HTTP ${res.code}")
                        val body = res.body ?: throw IllegalStateException("空响应")
                        val total = body.contentLength()
                        part.parentFile?.mkdirs()
                        var received = 0L
                        part.outputStream().use { out ->
                            body.byteStream().use { input ->
                                val buf = ByteArray(64 * 1024)
                                var read: Int
                                while (input.read(buf).also { read = it } != -1) {
                                    out.write(buf, 0, read)
                                    received += read
                                    if (received % (512 * 1024) < buf.size) onProgress?.invoke(received, total)
                                }
                            }
                        }
                        if (received < minBytes) throw IllegalStateException("内容过小（$received < $minBytes）")
                        if (target.exists() && !target.delete()) throw IllegalStateException("无法覆盖旧文件")
                        if (!part.renameTo(target)) throw IllegalStateException("无法写入目标文件")
                        onProgress?.invoke(received, total)
                        return@withContext received
                    }
                } catch (e: Throwable) {
                    lastError = e
                    part.delete()
                    com.misatv.compose.RuntimeLog.log(tag, "下载失败（${safeUrl(url)} 第${attempt + 1}次）：${e.message ?: ""}")
                }
            }
        }
        throw lastError ?: IllegalStateException("所有地址均失败")
    }
}
