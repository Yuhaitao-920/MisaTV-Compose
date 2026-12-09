package com.misatv.compose.spider

import com.misatv.compose.RuntimeLog
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 加固壳取流的进程内 HTTP 代理（对齐上游 SpiderHostPlugin.startProxy/handleProxy）。
 *
 * 加固壳的 playerContent 有时不返回 CDN 直链，而是返回 `http://127.0.0.1:<壳端口>/proxy?do=...`
 * 这样的回放地址：壳自己只负责把请求转给蜘蛛的 proxy(Map) 方法。桌面端由 spider-host.jar
 * 的 com.github.catvod.Proxy 监听，安卓端必须在 app 进程内起一个等价的最小 HTTP server。
 *
 * 只接管 `/proxy` 路由；壳自己用于多线程分片的 `/chunk` 等地址保持原样，交给壳的本地服务。
 */
internal data class SpiderProxyResponse(
    val status: Int = 200,
    val contentType: String? = null,
    val body: ByteArray? = null,
    val stream: InputStream? = null,
    val headers: Map<String, String> = emptyMap(),
)

internal object LocalSpiderProxy {
    private const val TAG = "SpiderProxy"

    @Volatile
    private var portValue = 0

    private var server: ServerSocket? = null

    @Volatile
    private var responder: ((Map<String, String>) -> SpiderProxyResponse)? = null

    private val executor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "misatv-spider-proxy").apply { isDaemon = true }
    }

    /** 只改写 127.0.0.1/localhost 的 /proxy 地址，不碰壳自己的 /chunk 服务。 */
    private val proxyUrlPattern =
        Regex("""(?i)https?://(?:127\.0\.0\.1|localhost):-?\d+/proxy""")

    fun port(): Int = portValue

    @Synchronized
    fun start(handler: (Map<String, String>) -> SpiderProxyResponse) {
        responder = handler
        val existing = server
        if (existing != null && !existing.isClosed && portValue > 0) return
        try {
            val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
            server = socket
            portValue = socket.localPort
            executor.execute {
                while (!socket.isClosed) {
                    val client = try {
                        socket.accept()
                    } catch (_: Throwable) {
                        null
                    } ?: break
                    executor.execute { handle(client) }
                }
            }
            RuntimeLog.log(TAG, "本地取流代理已启动 port=$portValue")
        } catch (e: Throwable) {
            server = null
            portValue = 0
            RuntimeLog.warn(TAG, "本地取流代理启动失败：${e.message.orEmpty()}")
        }
    }

    @Synchronized
    fun stop() {
        runCatching { server?.close() }
        server = null
        portValue = 0
        responder = null
    }

    fun rewrite(raw: String?): String? {
        val current = raw ?: return null
        val port = portValue
        if (port <= 0 || current.isEmpty()) return current
        return proxyUrlPattern.replace(current) { "http://127.0.0.1:$port/proxy" }
    }

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value.replace("+", " "), "UTF-8") }.getOrDefault(value)

    private fun handle(client: Socket) {
        try {
            client.soTimeout = 30_000
            val reader = client.getInputStream().bufferedReader(Charsets.ISO_8859_1)
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) return
            val isHead = parts[0].equals("HEAD", ignoreCase = true)
            val uri = runCatching { java.net.URI.create("http://localhost" + parts[1]) }.getOrNull() ?: return

            val params = LinkedHashMap<String, String>()
            uri.rawQuery?.split('&')?.forEach { pair ->
                if (pair.isEmpty()) return@forEach
                val eq = pair.indexOf('=')
                if (eq > 0) params[decode(pair.substring(0, eq))] = decode(pair.substring(eq + 1))
                else params[decode(pair)] = ""
            }

            // 对齐上游：/proxy/<do>/<path> 形式的路径片段也折进 do/path 参数。
            val rawPath = uri.rawPath.orEmpty()
            if (rawPath.startsWith("/proxy/")) {
                val sub = rawPath.removePrefix("/proxy/")
                val slash = sub.indexOf('/')
                val first = if (slash >= 0) sub.substring(0, slash) else sub
                val rest = if (slash >= 0) sub.substring(slash + 1) else ""
                if (first.isNotEmpty() && !params.containsKey("do")) params["do"] = decode(first)
                params["path"] = decode(sub)
                params["uri"] = rawPath
                if (rest.isNotEmpty()) params["subpath"] = decode(rest)
            }

            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon <= 0) continue
                val key = line.substring(0, colon).trim().lowercase(Locale.ROOT)
                val value = line.substring(colon + 1).trim()
                if (key.isNotEmpty() && !params.containsKey(key)) params[key] = value
            }

            val result = if (params["do"] == "ck") {
                SpiderProxyResponse(
                    200, "text/plain; charset=utf-8",
                    "ok".toByteArray(Charsets.UTF_8), null, emptyMap(),
                )
            } else {
                runCatching { responder?.invoke(params) }
                    .getOrElse {
                        RuntimeLog.warn(TAG, "代理调用失败：${it.message.orEmpty()}")
                        SpiderProxyResponse(500, "text/plain; charset=utf-8", ByteArray(0), null, emptyMap())
                    }
                    ?: SpiderProxyResponse(500, "text/plain; charset=utf-8", ByteArray(0), null, emptyMap())
            }
            writeResponse(client, result, isHead)
        } catch (_: Throwable) {
            // 播放器中断/换集会直接断开连接，属正常情况，不能影响 UI。
        } finally {
            runCatching { client.close() }
        }
    }

    private fun writeResponse(client: Socket, result: SpiderProxyResponse, isHead: Boolean) {
        val bytes = result.body
        val keys = result.headers.keys.map { it.lowercase(Locale.ROOT) }.toSet()
        val text = buildString {
            append("HTTP/1.1 ${result.status} ${phrase(result.status)}\r\n")
            if ("content-type" !in keys && !result.contentType.isNullOrBlank()) {
                append("Content-Type: ${result.contentType}\r\n")
            }
            result.headers.forEach { (key, value) ->
                val lower = key.lowercase(Locale.ROOT)
                if (lower != "connection" && lower != "transfer-encoding") {
                    append("$key: $value\r\n")
                }
            }
            if ("content-length" !in keys && bytes != null) append("Content-Length: ${bytes.size}\r\n")
            if ("access-control-allow-origin" !in keys) append("Access-Control-Allow-Origin: *\r\n")
            append("Connection: close\r\n\r\n")
        }
        val out = client.getOutputStream()
        out.write(text.toByteArray(Charsets.ISO_8859_1))
        if (isHead) {
            runCatching { result.stream?.close() }
        } else {
            if (result.stream != null) {
                result.stream.use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                    }
                }
            } else if (bytes != null && bytes.isNotEmpty()) {
                out.write(bytes)
            }
        }
        out.flush()
    }

    private fun phrase(code: Int): String = when (code) {
        200 -> "OK"
        201 -> "Created"
        204 -> "No Content"
        206 -> "Partial Content"
        301 -> "Moved Permanently"
        302 -> "Found"
        303 -> "See Other"
        304 -> "Not Modified"
        307 -> "Temporary Redirect"
        308 -> "Permanent Redirect"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        403 -> "Forbidden"
        404 -> "Not Found"
        416 -> "Range Not Satisfiable"
        500 -> "Internal Server Error"
        502 -> "Bad Gateway"
        503 -> "Service Unavailable"
        else -> "OK"
    }
}
