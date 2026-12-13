package com.misatv.compose.data

import android.content.Context
import com.misatv.compose.RuntimeLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets

/**
 * 设备流转接收端（对齐上游 flow_receiver.dart + lan_server_io.dart 的 /flow 端点）。
 *
 * 上游用 dart:io HttpServer 监听 0.0.0.0:9979，收到 POST /flow（FlowPayload JSON）
 * 后回 FlowAck，并把载荷交给 FlowReceiver 合成临时站点用直链起播。
 * 这里用 Java ServerSocket 实现同等轻量 HTTP 协议，不引入新依赖：
 *  - 仅接受 POST /flow 与 GET /ping；
 *  - 收到流转先立即回 accepted（避免推送方 30s 超时），载荷投递给 UI 弹确认框；
 *  - 是否接受由 [Prefs.flowReceive] 开关决定（关闭时回 accepted=false）。
 *
 * 注意：这是接收端框架，需两台设备同一局域网、由支持上游 LAN 协议的推送方推 /flow 才能实测；
 * 单设备无法验证真实流转，但协议/解析/起播链路完整可用。
 */
object FlowReceiver {
    const val DEFAULT_PORT = 9979

    private var server: ServerSocket? = null
    private var acceptThread: Thread? = null
    @Volatile
    var running: Boolean = false
        private set
    @Volatile
    var boundPort: Int = 0
        private set

    /** v137：浏览器跨站请求必须带的随机令牌，随 /ping 一起返回给同一局域网的推送方。 */
    @Volatile
    private var accessToken: String = ""

    private val _incoming = MutableStateFlow<FlowPayload?>(null)
    val incoming: StateFlow<FlowPayload?> = _incoming

    /** 载荷已被 UI 取走/处理后清空，避免重复弹出确认框。 */
    fun consume() { _incoming.value = null }

    /** 流转载荷（对齐上游 flow_payload.dart 的字段）。 */
    data class FlowPayload(
        val vodName: String,
        val episodeName: String,
        val episodeIndex: Int,
        val url: String,
        val fromDevice: String,
        val flag: String,
        val positionMs: Long,
        val headers: Map<String, String>,
        val pic: String,
        val sourceName: String,
        val sourceKey: String,
        val vodId: String,
        val sentAtMs: Long,
        val replyPort: Int,
        val remoteHost: String,
    ) {
        companion object {
            fun fromJson(obj: JSONObject, host: String): FlowPayload {
                val h = obj.optJSONObject("headers")
                val headers = mutableMapOf<String, String>()
                if (h != null) {
                    val keys = h.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        headers[k] = h.optString(k, "")
                    }
                }
                return FlowPayload(
                    vodName = obj.optString("vodName", ""),
                    episodeName = obj.optString("episodeName", ""),
                    episodeIndex = (obj.optInt("episodeIndex", 0)),
                    url = obj.optString("url", ""),
                    fromDevice = obj.optString("fromDevice", ""),
                    flag = obj.optString("flag", ""),
                    positionMs = obj.optLong("positionMs", 0L),
                    headers = headers,
                    pic = obj.optString("pic", ""),
                    sourceName = obj.optString("sourceName", ""),
                    sourceKey = obj.optString("sourceKey", ""),
                    vodId = obj.optString("vodId", ""),
                    sentAtMs = obj.optLong("sentAtMs", 0L),
                    replyPort = obj.optInt("replyPort", 0),
                    remoteHost = host,
                )
            }
        }
    }

    /** 启动服务；端口被占用时回落到临时端口。返回展示用结果文本。 */
    fun start(context: Context, port: Int = DEFAULT_PORT): String {
        if (running) return "设备流转服务已在运行（端口 $boundPort）"
        return try {
            val ss = ServerSocket()
            ss.reuseAddress = true
            ss.bind(InetSocketAddress("0.0.0.0", port))
            server = ss
            boundPort = ss.localPort
            accessToken = java.util.UUID.randomUUID().toString().replace("-", "")
            running = true
            acceptThread = Thread({
                acceptLoop(context, ss)
            }, "FlowReceiver-accept").apply { isDaemon = true; start() }
            RuntimeLog.log("FlowReceiver", "LAN 接收服务已启动 0.0.0.0:$boundPort")
            "已启动：0.0.0.0:$boundPort"
        } catch (e: Throwable) {
            RuntimeLog.warn("FlowReceiver", "启动失败：${e.message}")
            "启动失败：${e.message}"
        }
    }

    fun stop() {
        running = false
        try { server?.close() } catch (_: Throwable) {}
        server = null
        acceptThread = null
        boundPort = 0
        accessToken = ""
        _incoming.value = null
        RuntimeLog.log("FlowReceiver", "LAN 接收服务已停止")
    }

    private fun acceptLoop(context: Context, ss: ServerSocket) {
        while (running && !ss.isClosed) {
            try {
                val client = ss.accept()
                client.soTimeout = 12_000
                Thread({
                    handle(context, client)
                }, "FlowReceiver-handle").apply { isDaemon = true; start() }
            } catch (_: Throwable) {
                if (!running) break
            }
        }
    }

    private fun handle(context: Context, client: Socket) {
        try {
            client.use { sock ->
                val reader = BufferedReader(InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8))
                val requestLine = reader.readLine() ?: return
                val parts = requestLine.split(" ")
                val method = parts.getOrNull(0).orEmpty()
                val path = parts.getOrNull(1).orEmpty()
                var contentLength = 0
                val headers = HashMap<String, String>()
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                    }
                    if (line.startsWith("Content-Length:", ignoreCase = true)) {
                        contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                    }
                }
                // v137：浏览器跨站访问 /flow 必须带 /ping 下发的令牌，且不能访问敏感路由。
                if (RelayAccessPolicy.isBrowserRequest(
                        headers["origin"], headers["sec-fetch-site"], headers["sec-fetch-mode"]
                    ) && !RelayAccessPolicy.tokenMatches(accessToken, headers["x-misatv-token"])
                ) {
                    RuntimeLog.warn("FlowReceiver", "拒绝浏览器跨站请求（缺少访问令牌）")
                    respond(sock, JSONObject().put("accepted", false).put("message", "forbidden").toString(), 403)
                    return
                }
                val verdict = RelayOriginPolicy.evaluate(
                    path = path,
                    origin = headers["origin"],
                    host = headers["host"],
                    secFetchSite = headers["sec-fetch-site"],
                )
                if (verdict == RelayOriginVerdict.CROSS_SITE_DENIED) {
                    RuntimeLog.warn("FlowReceiver", "拒绝浏览器跨站访问 $path")
                    respond(sock, JSONObject().put("accepted", false).put("message", "cross-site denied").toString(), 403)
                    return
                }
                when {
                    method == "POST" && path.startsWith("/flow") -> {
                        val buf = CharArray(contentLength.coerceAtMost(1 shl 20))
                        var read = 0
                        while (read < buf.size) {
                            val n = reader.read(buf, read, buf.size - read)
                            if (n < 0) break
                            read += n
                        }
                        val body = String(buf, 0, read)
                        val obj = JSONObject(body)
                        val host = (sock.remoteSocketAddress as? InetSocketAddress)?.address?.hostAddress.orEmpty()
                        val payload = FlowPayload.fromJson(obj, host)
                        val enabled = context.getSharedPreferences("misatv_compose", Context.MODE_PRIVATE)
                            .getBoolean("flow_receive", false)
                        val ack: JSONObject
                        if (enabled && payload.url.startsWith("http", ignoreCase = true)) {
                            RuntimeLog.log(
                                "FlowReceiver",
                                "收到流转 from=${payload.fromDevice} 片=${payload.vodName} 集=${payload.episodeName} url=${payload.url.take(120)}",
                            )
                            _incoming.value = payload
                            ack = JSONObject().put("accepted", true).put("message", "")
                        } else {
                            RuntimeLog.warn("FlowReceiver", "拒绝流转：开关关闭或地址无效")
                            ack = JSONObject().put("accepted", false)
                                .put("message", if (!enabled) "接收方未开启设备流转" else "播放地址无效")
                        }
                        respond(sock, ack.toString())
                    }
                    method == "GET" && path.startsWith("/ping") -> {
                        respond(
                            sock,
                            JSONObject().put("ok", true).put("port", boundPort)
                                .put("token", accessToken).toString(),
                        )
                    }
                    else -> respond(sock, JSONObject().put("accepted", false).put("message", "unknown").toString(), 404)
                }
            }
        } catch (e: Throwable) {
            RuntimeLog.warn("FlowReceiver", "处理请求失败：${e.message}")
        }
    }

    private fun respond(sock: Socket, body: String, code: Int = 200) {
        val reason = when (code) {
            200 -> "OK"
            403 -> "Forbidden"
            else -> "Not Found"
        }
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val header = (
            "HTTP/1.1 $code $reason\r\n" +
                "Content-Type: application/json; charset=utf-8\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Connection: close\r\n\r\n"
            ).toByteArray(StandardCharsets.US_ASCII)
        sock.getOutputStream().use { out ->
            out.write(header)
            out.write(bytes)
            out.flush()
        }
    }
}
