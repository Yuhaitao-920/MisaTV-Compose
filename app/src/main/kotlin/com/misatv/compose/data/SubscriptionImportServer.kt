package com.misatv.compose.data

import android.content.Context
import com.misatv.compose.RuntimeLog
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * TV 免软键盘订阅导入（issue #75：遥控器在订阅输入框点不动 / 软键盘输不了长 URL）。
 *
 * TV 本机起一个轻量局域网 HTTP 服务：手机 / PC 浏览器打开屏幕上显示的
 * `http://<TV的IP>:<端口>/?t=<令牌>`，在网页里粘贴订阅地址提交，TV 端收到后
 * 写入订阅输入框并自动导入。完全绕开 TV 端软键盘与遥控器逐字输入。
 *
 * 对齐上游 LAN 接收端（FlowReceiver / lan_server_io）的轻量 ServerSocket 思路，
 * 并复用 [RelaySecurity] 的私网校验 + 常量时间令牌比较：
 *  - 只监听局域网，访问令牌随展示 URL 下发，POST 必须带令牌；
 *  - GET / 返回内嵌表单页；POST /import 提交订阅地址；GET /ping 探活。
 *  - 生命周期跟随订阅页：进入页面 start，离开 stop，不常驻。
 */
object SubscriptionImportServer {
    private const val TAG = "SubImportServer"
    const val DEFAULT_PORT = 9981 // 避开 FlowReceiver 9979 / SpiderProxy 随机端口

    private var server: ServerSocket? = null
    private var acceptThread: Thread? = null
    @Volatile
    var running: Boolean = false
        private set
    @Volatile
    private var portValue: Int = 0
    @Volatile
    private var tokenValue: String = ""

    private val _submitted = MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** 手机端提交上来的订阅地址（已 trim、已校验 http 开头）。 */
    val submitted: SharedFlow<String> = _submitted

    data class StartResult(val port: Int, val token: String, val urls: List<String>) {
        /** 首选展示地址（带令牌），手机浏览器直接打开即可。 */
        val primaryUrl: String get() = urls.firstOrNull().orEmpty()
    }

    /** 启动服务并返回可展示的地址列表。重复调用返回当前结果。 */
    @Synchronized
    fun start(context: Context, port: Int = DEFAULT_PORT): StartResult {
        if (running && portValue > 0) return StartResult(portValue, tokenValue, displayUrls(portValue, tokenValue))
        return try {
            val ss = ServerSocket()
            ss.reuseAddress = true
            ss.bind(InetSocketAddress("0.0.0.0", port))
            server = ss
            portValue = ss.localPort
            tokenValue = java.util.UUID.randomUUID().toString().replace("-", "")
            running = true
            acceptThread = Thread({ acceptLoop(ss) }, "SubImportServer-accept").apply {
                isDaemon = true
                start()
            }
            val result = StartResult(portValue, tokenValue, displayUrls(portValue, tokenValue))
            RuntimeLog.log(TAG, "局域网导入服务已启动 0.0.0.0:$portValue urls=${result.urls}")
            result
        } catch (e: Throwable) {
            RuntimeLog.warn(TAG, "启动失败：${e.message}")
            server = null
            running = false
            portValue = 0
            StartResult(0, "", emptyList())
        }
    }

    @Synchronized
    fun stop() {
        running = false
        runCatching { server?.close() }
        server = null
        acceptThread = null
        portValue = 0
        tokenValue = ""
        RuntimeLog.log(TAG, "局域网导入服务已停止")
    }

    /** 枚举本机局域网 IPv4（过滤回环 / 链路本地），用于展示访问地址。 */
    private fun localIps(): List<String> {
        val out = LinkedHashSet<String>()
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            while (ifaces.hasMoreElements()) {
                val ni = ifaces.nextElement()
                if (!ni.isUp || ni.isLoopback || ni.isVirtual) continue
                val addrs = ni.inetAddresses ?: continue
                while (addrs.hasMoreElements()) {
                    val a = addrs.nextElement()
                    if (a !is Inet4Address || a.isLoopbackAddress || a.isLinkLocalAddress) continue
                    val host = a.hostAddress ?: continue
                    if (RelayAccessPolicy.isPrivateHost(host)) out.add(host)
                }
            }
        } catch (_: Throwable) {
        }
        return out.toList()
    }

    private fun displayUrls(port: Int, token: String): List<String> =
        localIps().map { "http://$it:$port/?t=$token" }

    private fun acceptLoop(ss: ServerSocket) {
        while (running && !ss.isClosed) {
            val client = try {
                ss.accept()
            } catch (_: Throwable) {
                null
            } ?: break
            client.soTimeout = 12_000
            Thread({ handle(client) }, "SubImportServer-handle").apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun handle(client: Socket) {
        try {
            client.use { sock ->
                val reader = BufferedReader(InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8))
                val requestLine = reader.readLine() ?: return
                val parts = requestLine.split(" ")
                val method = parts.getOrNull(0).orEmpty()
                val rawPath = parts.getOrNull(1).orEmpty()
                val path = rawPath.substringBefore('?')
                val query = rawPath.substringAfter('?', "")
                var contentLength = 0
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    if (line.startsWith("Content-Length:", ignoreCase = true)) {
                        contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                    }
                }
                val queryToken = queryToken(query)
                when {
                    method == "GET" && path == "/" -> {
                        respondHtml(sock, formPage(tokenValue, queryToken))
                    }

                    method == "GET" && path.startsWith("/ping") -> {
                        respondJson(sock, "{\"ok\":true,\"port\":$portValue}")
                    }

                    method == "POST" && path.startsWith("/import") -> {
                        val buf = CharArray(contentLength.coerceAtMost(64 * 1024))
                        var read = 0
                        while (read < buf.size) {
                            val n = reader.read(buf, read, buf.size - read)
                            if (n < 0) break
                            read += n
                        }
                        val body = String(buf, 0, read)
                        val params = parseForm(body)
                        val suppliedToken = params["t"] ?: queryToken
                        val url = (params["url"] ?: "").trim()
                        when {
                            tokenValue.isBlank() ||
                                !RelayAccessPolicy.tokenMatches(tokenValue, suppliedToken) -> {
                                RuntimeLog.warn(TAG, "拒绝提交：令牌无效")
                                respondJson(sock, "{\"ok\":false,\"message\":\"令牌无效，请刷新页面\"}")
                            }

                            !url.startsWith("http", ignoreCase = true) -> {
                                respondJson(sock, "{\"ok\":false,\"message\":\"请输入 http(s) 订阅地址\"}")
                            }

                            else -> {
                                val accepted = _submitted.tryEmit(url)
                                RuntimeLog.log(TAG, "收到订阅地址 accepted=$accepted url=${url.take(120)}")
                                respondJson(
                                    sock,
                                    if (accepted) "{\"ok\":true,\"message\":\"已发送到电视，正在导入\"}"
                                    else "{\"ok\":false,\"message\":\"电视端未就绪，请重试\"}",
                                )
                            }
                        }
                    }

                    else -> respondJson(sock, "{\"ok\":false,\"message\":\"unknown\"}", 404)
                }
            }
        } catch (e: Throwable) {
            RuntimeLog.warn(TAG, "处理请求失败：${e.message}")
        }
    }

    private fun queryToken(query: String): String {
        if (query.isBlank()) return ""
        return query.split('&').firstOrNull { it.startsWith("t=") }
            ?.substringAfter("=", "")
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
            .orEmpty()
    }

    private fun parseForm(body: String): Map<String, String> {
        val out = HashMap<String, String>()
        if (body.isBlank()) return out
        body.split('&').forEach { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) return@forEach
            val k = runCatching { URLDecoder.decode(pair.substring(0, eq), "UTF-8") }.getOrDefault(pair.substring(0, eq))
            val v = runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }.getOrDefault(pair.substring(eq + 1))
            out[k] = v
        }
        return out
    }

    private fun formPage(token: String, supplied: String): String {
        val safeToken = if (RelayAccessPolicy.tokenMatches(token, supplied)) token else ""
        return buildString {
            append("<!doctype html><html lang='zh-CN'><head><meta charset='utf-8'>")
            append("<meta name='viewport' content='width=device-width,initial-scale=1'>")
            append("<title>MisaTV 订阅导入</title>")
            append("<style>body{font-family:system-ui,sans-serif;margin:0;padding:28px;background:#12141a;color:#eef1f6}")
            append("h1{font-size:20px}p{color:#a9b0be;line-height:1.6}input{width:100%;box-sizing:border-box;padding:14px;")
            append("font-size:16px;border-radius:12px;border:1px solid #333a48;background:#1c2029;color:#fff}")
            append("button{margin-top:16px;width:100%;padding:14px;font-size:16px;border:0;border-radius:12px;")
            append("background:#4f8cff;color:#fff;font-weight:bold}.box{max-width:640px;margin:0 auto}</style></head><body>")
            append("<div class='box'><h1>MisaTV · 导入订阅到电视</h1>")
            append("<p>粘贴 TVBox / CatVod 订阅地址（http 开头的 json），点下面的按钮即可发送到电视自动导入。</p>")
            append("<form id='f' onsubmit='go(event)'><input id='url' name='url' placeholder='http://example.com/subscription.json' autocomplete='off'>")
            append("<input type='hidden' name='t' value='$safeToken'><button type='submit'>发送到电视</button></form>")
            append("<p id='msg'></p></div><script>")
            append("function go(e){e.preventDefault();var u=document.getElementById('url').value.trim();")
            append("if(!/^https?:/i.test(u)){document.getElementById('msg').textContent='请输入 http(s) 开头的地址';return;}")
            append("fetch('/import',{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},")
            append("body:'url='+encodeURIComponent(u)+'&t='+encodeURIComponent('$safeToken')})")
            append(".then(r=>r.json()).then(j=>{document.getElementById('msg').textContent=j.message||(j.ok?'已发送':'失败');")
            append("if(j.ok)document.getElementById('url').value='';}).catch(err=>{document.getElementById('msg').textContent='发送失败：'+err});}")
            append("</script></body></html>")
        }
    }

    private fun respondHtml(sock: Socket, html: String, code: Int = 200) {
        val bytes = html.toByteArray(StandardCharsets.UTF_8)
        val header = (
            "HTTP/1.1 $code ${if (code == 200) "OK" else "Not Found"}\r\n" +
                "Content-Type: text/html; charset=utf-8\r\n" +
                "Cache-Control: no-store\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Connection: close\r\n\r\n"
            ).toByteArray(StandardCharsets.US_ASCII)
        sock.getOutputStream().use { out -> out.write(header); out.write(bytes); out.flush() }
    }

    private fun respondJson(sock: Socket, body: String, code: Int = 200) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val header = (
            "HTTP/1.1 $code ${if (code == 200) "OK" else "Not Found"}\r\n" +
                "Content-Type: application/json; charset=utf-8\r\n" +
                "Cache-Control: no-store\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Connection: close\r\n\r\n"
            ).toByteArray(StandardCharsets.US_ASCII)
        sock.getOutputStream().use { out -> out.write(header); out.write(bytes); out.flush() }
    }
}
