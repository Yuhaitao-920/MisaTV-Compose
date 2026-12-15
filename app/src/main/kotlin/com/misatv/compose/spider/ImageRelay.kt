package com.misatv.compose.spider

import com.misatv.compose.RuntimeLog
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 本地图片中继（对齐上游 local_relay 的 `/img?u=...&ref=...`）。
 *
 * 豆瓣图床 img*.doubanio.com 对没有 Referer 的请求一律返回 418，
 * Coil/Image.network 直连原始地址会全部显示占位灰块。上游的做法不是给
 * 每个图片组件塞 header，而是把图片地址改写到本机 `/img` 中继，由中继统一
 * 补 Referer + 浏览器 UA 回源——这样首页/详情/搜索/追片所有入口都覆盖，
 * 且不依赖具体图片组件是否支持自定义 header。
 *
 * 独立固定端口（18188），与 [LocalSpiderProxy] 的随机取流端口分开：
 *  · 普通 http 站点的豆瓣图在 spider 未加载时也能显示；
 *  · 端口固定，写进持久缓存的图片 URL 重启后依然可用。
 */
internal object ImageRelay {
    private const val TAG = "ImageRelay"
    const val PORT = 18188

    /**
     * 上游 poster_image.dart 的 `_embedded` 分支：小雅等目录源把站点图标作为
     * `data:image/...` 内嵌封面返回，这类图不是真片名海报，优先级应低于网络图和片名补图。
     */
    fun isDataImage(raw: String): Boolean = raw.trim().startsWith("data:", ignoreCase = true)

    /**
     * `data:` URI → Bitmap（对齐上游 `UriData.parse` + `contentAsBytes` + `MemoryImage`）。
     * Coil 对 data URI 支持不稳定，这里显式解码成 Bitmap 再交给 Coil，保证一定能显示。
     * 非 image/ MIME、非 base64 的 percent-encoding 内容、解码失败都返回 null 安全降级。
     */
    fun decodeDataImage(raw: String): android.graphics.Bitmap? = runCatching {
        val src = raw.trim()
        val comma = src.indexOf(',')
        if (comma <= 0) return@runCatching null
        val meta = src.substring(0, comma)
        if (!meta.startsWith("data:image/", ignoreCase = true)) return@runCatching null
        val payload = src.substring(comma + 1)
        val bytes = if (meta.contains(";base64", ignoreCase = true)) {
            android.util.Base64.decode(payload, android.util.Base64.DEFAULT)
        } else {
            URLDecoder.decode(payload, "UTF-8").toByteArray(Charsets.UTF_8)
        }
        if (bytes.isEmpty()) return@runCatching null
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }.getOrNull()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val executor = Executors.newCachedThreadPool { r ->
        Thread(r, "misatv-image-relay").apply { isDaemon = true }
    }

    @Volatile
    private var server: ServerSocket? = null

    /** 已成功回源的图片内存缓存：key = target|referer，避免首屏重复回源被豆瓣限流。 */
    private val cache = ConcurrentHashMap<String, CachedImage>()

    private data class CachedImage(val contentType: String, val bytes: ByteArray)

    /** 供诊断日志读取中继实际监听状态。 */
    fun describe(): String {
        val s = server
        return "port=$PORT listening=" + (s != null && !s.isClosed) + " bound=" + (s?.localPort ?: -1)
    }

    @Synchronized
    fun start() {
        if (server?.isClosed == false) return
        try {
            val socket = ServerSocket(PORT, 32, InetAddress.getByName("127.0.0.1"))
            server = socket
            executor.execute {
                while (!socket.isClosed) {
                    val clientSocket = try {
                        socket.accept()
                    } catch (_: Throwable) {
                        null
                    } ?: break
                    executor.execute { handle(clientSocket) }
                }
            }
            RuntimeLog.log(TAG, "图片中继已启动 port=$PORT")
        } catch (e: Throwable) {
            RuntimeLog.warn(TAG, "图片中继启动失败 port=$PORT: ${e.message}")
        }
    }

    private const val DEFAULT_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    /**
     * 解析 TVBox/CatVod 的图床 URL 格式：`图片地址@Header1=值1@Header2=值2`。
     * 加固壳返回的 vod_pic 就是这个格式（实测 `@Referer=...@User-Agent=...`），
     * 之前直接用 URI.create 解析整串会拿到错误 host，导致豆瓣判断与改写全部失效。
     */
    private data class ParsedImage(val url: String, val headers: Map<String, String>)

    private fun parseImage(raw: String): ParsedImage {
        val parts = raw.trim().split('@')
        val url = parts.firstOrNull()?.trim().orEmpty()
        val headers = LinkedHashMap<String, String>()
        for (i in 1 until parts.size) {
            val part = parts[i]
            val eq = part.indexOf('=')
            if (eq > 0) {
                val key = part.substring(0, eq).trim()
                val value = part.substring(eq + 1).trim()
                if (key.isNotEmpty()) headers[key.lowercase(Locale.ROOT)] = value
            }
        }
        return ParsedImage(url, headers)
    }

    /**
     * 把图片地址（含 TVBox @header 格式）改写到本地中继：
     *  · 豆瓣图、或带自定义 header 的图 → 走中继，把 header 交给中继回源；
     *  · 普通无 header 的非豆瓣图 → 原样返回，交给 Coil 直连。
     * 幂等：已是本机中继地址则原样返回。
     */
    fun wrap(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return raw
        if (trimmed.contains("127.0.0.1:$PORT", ignoreCase = true)) return raw
        val parsed = parseImage(trimmed)
        if (parsed.url.isEmpty()) return raw
        val douban = isDoubanImage(parsed.url)
        // 只有豆瓣图或带 @header 的图需要中继；普通图直连即可。
        if (!douban && parsed.headers.isEmpty()) return raw
        val host = runCatching { java.net.URI.create(parsed.url).host }
            .getOrDefault("")
        RuntimeLog.log(TAG, "wrap host=$host douban=$douban headers=${parsed.headers.keys} raw=${parsed.url.take(120)}")
        val referer = parsed.headers["referer"].takeIf { !it.isNullOrBlank() }
            ?: if (douban) "https://www.douban.com/" else ""
        val ua = parsed.headers["user-agent"].takeIf { !it.isNullOrBlank() } ?: DEFAULT_UA
        fun enc(v: String) = java.net.URLEncoder.encode(v, "UTF-8")
        return "http://127.0.0.1:$PORT/img?u=${enc(parsed.url)}&ref=${enc(referer)}&ua=${enc(ua)}"
    }

    /** 判断是否为豆瓣图床（img*.doubanio.com / douban.com），与上游 isDoubanImageUrl 对齐。 */
    fun isDoubanImage(raw: String): Boolean {
        // 兼容传入带 @header 的整串：先剥出真实 URL 再解析 host。
        val url = if (raw.contains('@')) parseImage(raw).url else raw.trim()
        val host = runCatching { java.net.URI.create(url).host?.lowercase(Locale.ROOT) }
            .getOrNull() ?: return false
        return host.endsWith("doubanio.com") ||
            host.endsWith("douban.com") ||
            host.endsWith("doubanio.com.cn")
    }

    private fun handle(socket: Socket) {
        try {
            socket.soTimeout = 20_000
            val reader = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) return
            val isHead = parts[0].equals("HEAD", ignoreCase = true)
            val uri = runCatching { java.net.URI.create("http://localhost" + parts[1]) }.getOrNull() ?: return
            if (uri.rawPath != "/img") {
                write(socket, 404, "text/plain; charset=utf-8", "not found".toByteArray(Charsets.UTF_8), isHead)
                return
            }
            // 读完请求头（中继不需要它们，但要消费掉以免连接异常）
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
            }
            val params = LinkedHashMap<String, String>()
            uri.rawQuery?.split('&')?.forEach { pair ->
                if (pair.isEmpty()) return@forEach
                val eq = pair.indexOf('=')
                if (eq > 0) params[URLDecoder.decode(pair.substring(0, eq), "UTF-8")] =
                    URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
            }
            val target = (params["u"] ?: params["url"] ?: "").trim()
            val referer = (params["ref"] ?: "").trim()
            val ua = (params["ua"] ?: "").trim().ifBlank { DEFAULT_UA }
            if (target.isEmpty()) {
                write(socket, 400, "text/plain; charset=utf-8", "缺少 url".toByteArray(Charsets.UTF_8), isHead)
                return
            }
            if (!target.startsWith("http://", true) && !target.startsWith("https://", true)) {
                write(socket, 400, "text/plain; charset=utf-8", "仅支持 http(s)".toByteArray(Charsets.UTF_8), isHead)
                return
            }

            val key = "$target|$referer"
            cache[key]?.let { cached ->
                write(socket, 200, cached.contentType, cached.bytes, isHead)
                return
            }

            val builder = Request.Builder().url(target)
                .header("User-Agent", ua)
            if (referer.isNotBlank()) builder.header("Referer", referer)
            try {
                client.newCall(builder.build()).execute().use { response ->
                    val bytes = response.body?.bytes()
                    val ct = response.header("Content-Type")?.takeIf { it.isNotBlank() }
                        ?: "image/jpeg"
                    if (response.code == 200 && bytes != null && bytes.isNotEmpty()) {
                        if (cache.size > 400) cache.clear()
                        cache[key] = CachedImage(ct, bytes)
                        write(socket, 200, ct, bytes, isHead)
                    } else {
                        write(socket, response.code, "text/plain; charset=utf-8",
                            "upstream ${response.code}".toByteArray(Charsets.UTF_8), isHead)
                    }
                }
            } catch (e: Throwable) {
                RuntimeLog.warn(TAG, "回源失败 target=$target err=${e.message}")
                write(socket, 502, "text/plain; charset=utf-8",
                    "relay error".toByteArray(Charsets.UTF_8), isHead)
            }
        } catch (_: Throwable) {
            // 页面滑走/图片请求被取消属正常，忽略
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun write(socket: Socket, status: Int, contentType: String, body: ByteArray, isHead: Boolean) {
        val head = buildString {
            val phrase = when (status) {
                200 -> "OK"; 400 -> "Bad Request"; 404 -> "Not Found"
                502 -> "Bad Gateway"; else -> "OK"
            }
            append("HTTP/1.1 $status $phrase\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Cache-Control: public, max-age=86400\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Connection: close\r\n\r\n")
        }
        val out = socket.getOutputStream()
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        if (!isHead && body.isNotEmpty()) out.write(body)
        out.flush()
    }
}
