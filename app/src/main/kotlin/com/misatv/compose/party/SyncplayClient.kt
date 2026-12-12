package com.misatv.compose.party

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.Writer
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * 对齐上游 lib/services/party/syncplay_client.dart：Syncplay 协议客户端（精简但完整可用）。
 *
 * 协议：TCP 长连接，CRLF 分行的 JSON 消息。官方 syncplay.pl:8996 需 STARTTLS：
 * 明文发 {"TLS":{"startTLS":"send"}}，收到 startTLS=true/ok/yes 后整条连接升级为 TLS。
 * 之后 Hello 入房、Set.file 声明片名、State 同步进度、Chat 聊天、List 成员、Ping 保活。
 *
 * 用协程在 IO 线程读消息，主线程回调给 UI；不阻塞播放器。
 */
class SyncplayClient(private val host: String, private val port: Int) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var socket: Socket? = null
    private var writer: Writer? = null
    private var reader: BufferedReader? = null
    private var readJob: Job? = null
    private var pingJob: Job? = null
    @Volatile private var closed = false
    private val sendLock = Any()

    var username: String? = null
        private set
    var room: String? = null
        private set
    var assignedUsername: String? = null
        private set

    // 回调（上游是 Stream，这里精简为函数，UI 层按需设置）
    var onJoined: ((room: String, assignedName: String) -> Unit)? = null
    var onRemoteState: ((position: Double, paused: Boolean, doSeek: Boolean, setBy: String) -> Unit)? = null
    var onChat: ((user: String, message: String) -> Unit)? = null
    var onRoster: ((List<String>) -> Unit)? = null
    var onError: ((String) -> Unit)? = null
    var onDisconnected: ((String) -> Unit)? = null

    val connected: Boolean get() = !closed && socket != null && socket?.isConnected == true

    /** 连接（可选 STARTTLS）。上游 connect(enableTls:)，官方服务器需 true。 */
    suspend fun connect(enableTls: Boolean) = withContext(Dispatchers.IO) {
        closed = false
        val s = Socket()
        s.tcpNoDelay = true
        s.soTimeout = 0
        s.connect(InetSocketAddress(host, port), 15_000)
        socket = s
        if (enableTls) {
            // STARTTLS：明文阶段只读这一行应答（不用 BufferedReader 预读，避免吞掉 TLS 握手字节），
            // 收到 startTLS=true 后在同一 socket 上包 SSLSocket 升级。
            soTimeout(s, 15_000)
            sendRaw(s, "{\"TLS\":{\"startTLS\":\"send\"}}")
            val verdict = readOneLine(s) // 例：{"TLS":{"startTLS":"true"}}
            val ok = verdict?.contains("\"startTLS\"") == true &&
                (verdict.contains("true") || verdict.contains("ok") || verdict.contains("yes"))
            if (!ok) {
                disconnect()
                throw IllegalStateException("STARTTLS 被拒绝或超时（回复：$verdict）")
            }
            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val tls = factory.createSocket(s, host, port, true) as SSLSocket
            tls.soTimeout = 0
            tls.startHandshake()
            socket = tls
            tlsSocket = tls
            tlsDone = true
            writer = OutputStreamWriter(tls.getOutputStream(), StandardCharsets.UTF_8)
            reader = BufferedReader(InputStreamReader(tls.getInputStream(), StandardCharsets.UTF_8))
            startReadLoop(tls)
        } else {
            writer = OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8)
            reader = BufferedReader(InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8))
            startReadLoop(s)
        }
        startPingLoop()
    }

    @Volatile private var tlsDone = false
    @Volatile private var tlsSocket: SSLSocket? = null

    /** 入房。上游 joinRoom：Hello{username,room,version,features}，等 Hello 应答。 */
    suspend fun joinRoom(roomName: String, user: String) = withContext(Dispatchers.IO) {
        username = user
        room = roomName
        val hello = buildJsonObject {
            putJsonObject("Hello") {
                put("username", user)
                putJsonObject("room") { put("name", roomName) }
                put("version", "1.7.0")
                putJsonObject("features") {
                    put("sharedPlaylists", false)
                    put("chat", true)
                    put("featureList", true)
                    put("readiness", true)
                    put("managedRooms", false)
                }
            }
        }
        send(hello)
        // 等 Hello 应答（joined 信号）
        val deadline = System.currentTimeMillis() + 12_000
        while (assignedUsername == null && !joined && System.currentTimeMillis() < deadline) delay(30)
        if (!joined && assignedUsername == null) throw IllegalStateException("等待服务器 Hello 应答超时")
        requestList()
    }

    @Volatile private var joined = false

    /** 声明房间当前文件（上游 setFile：Set.file.name 承载片名/地址）。 */
    suspend fun setFile(name: String, duration: Double = 0.0, size: Long = 0, force: Boolean = false) = withContext(Dispatchers.IO) {
        if (room == null) return@withContext
        if (name == fileName && !force) return@withContext
        fileName = name
        send(buildJsonObject {
            putJsonObject("Set") {
                putJsonObject("file") {
                    put("name", name)
                    put("duration", duration)
                    put("size", size)
                }
            }
        })
    }

    private var fileName: String? = null

    /** 发送进度（上游 publish：State{position,paused,doSeek,...}）。 */
    suspend fun publish(position: Double, paused: Boolean, doSeek: Boolean = false) = withContext(Dispatchers.IO) {
        if (!connected) return@withContext
        send(buildJsonObject {
            putJsonObject("State") {
                putJsonObject("playstate") {
                    put("position", position)
                    put("paused", paused)
                    put("doSeek", doSeek)
                }
                put("clientLatencyCalculation", System.currentTimeMillis() / 1000.0)
                if (doSeek) put("ping", JsonObject(emptyMap<String, kotlinx.serialization.json.JsonElement>()))
            }
        })
    }

    suspend fun sendChat(message: String) = withContext(Dispatchers.IO) {
        val text = message.trim()
        if (text.isEmpty() || !connected) return@withContext
        send(buildJsonObject { put("Chat", text) })
    }

    /** 同步发送（房主退出前广播 close 用）：不走协程，保证在 disconnect 之前写出。 */
    fun sendChatNow(message: String) {
        val text = message.trim()
        if (text.isEmpty() || !connected) return
        runCatching { send(buildJsonObject { put("Chat", text) }) }
    }

    suspend fun requestList() = withContext(Dispatchers.IO) {
        if (connected) send(buildJsonObject { put("List", JsonObject(emptyMap<String, kotlinx.serialization.json.JsonElement>())) })
    }

    /** 上游 _setReady：Set.ready=true，服务器要求，否则可能被移出房间。 */
    private fun setReady() {
        send(buildJsonObject {
            putJsonObject("Set") {
                put("ready", true)
            }
        })
    }

    private fun startPingLoop() {
        pingJob?.cancel()
        pingJob = scope.launch {
            while (!closed) {
                delay(1500)
                if (!connected) continue
                // 上游保活：播 / 未播都由客户端定时发 State（不带 doSeek），避免 13 秒被移出房间。
                send(buildJsonObject {
                    putJsonObject("State") {
                        put("clientLatencyCalculation", System.currentTimeMillis() / 1000.0)
                    }
                })
            }
        }
    }

    private fun soTimeout(s: Socket, ms: Int) {
        try { s.soTimeout = ms } catch (_: Throwable) {}
    }

    /** 明文阶段读一行（到 \n），不用 BufferedReader 缓冲，避免吞掉随后的 TLS 握手字节。 */
    private fun readOneLine(s: Socket): String? {
        val out = ByteArrayOutputStreamCompat()
        val buf = ByteArray(1)
        val input = s.getInputStream()
        try {
            while (true) {
                val n = input.read(buf, 0, 1)
                if (n <= 0) break
                if (buf[0] == '\n'.code.toByte()) break
                if (buf[0] != '\r'.code.toByte()) out.write(buf[0])
            }
        } catch (_: Throwable) { return null }
        return out.toString().ifBlank { null }
    }

    /** 极简字节缓冲（避免额外依赖）。 */
    private class ByteArrayOutputStreamCompat {
        private val data = mutableListOf<Byte>()
        fun write(b: Byte) { data.add(b) }
        override fun toString(): String = String(data.toByteArray(), StandardCharsets.UTF_8)
    }

    private fun startReadLoop(s: Socket) {
        readJob?.cancel()
        readJob = scope.launch {
            val br = reader ?: return@launch
            try {
                while (!closed) {
                    val line = br.readLine() ?: break // readLine 按 \n 分，兼容 CRLF
                    handleLine(line.trim())
                }
                if (!closed) {
                    onDisconnected?.invoke("服务器断开了连接")
                }
            } catch (e: Throwable) {
                if (!closed) onError?.invoke("连接出错：${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    private fun handleLine(line: String) {
        if (line.isEmpty()) return
        val obj = try {
            json.parseToJsonElement(line) as? JsonObject ?: return
        } catch (e: Throwable) {
            onError?.invoke("收到无法解析的消息：${e.message}")
            return
        }
        when {
            "TLS" in obj -> {
                // TLS 应答已在 connect() 明文阶段消费；这里仅兜底忽略，避免误当普通消息。
            }
            "Hello" in obj -> {
                joined = true
                val hello = obj["Hello"] as? JsonObject
                hello?.get("username")?.toString()?.trim('"')?.let { assignedUsername = it }
                setReady()
                scope.launch { requestList() }
                onJoined?.invoke(room ?: "", assignedUsername ?: username ?: "")
            }
            "State" in obj -> {
                val state = obj["State"] as? JsonObject ?: return
                val ps = state["playstate"] as? JsonObject ?: return
                val pos = ps["position"]?.toString()?.toDoubleOrNull() ?: 0.0
                val paused = ps["paused"]?.toString()?.equals("true", true) == true
                val doSeek = ps["doSeek"]?.toString()?.equals("true", true) == true
                val by = ps["setBy"]?.toString()?.trim('"') ?: ""
                onRemoteState?.invoke(pos, paused, doSeek, by)
            }
            "Chat" in obj -> {
                val chat = obj["Chat"]?.toString()?.trim('"') ?: return
                // 上游 Chat 是 {"Chat":{"user":..,"message":..}} 或字符串，这里兼容两种。
                val (u, m) = if (chat.startsWith("{")) {
                    val c = json.parseToJsonElement(chat) as? JsonObject
                    (c?.get("user")?.toString()?.trim('"') ?: "") to (c?.get("message")?.toString()?.trim('"') ?: "")
                } else "" to chat
                onChat?.invoke(u, m)
            }
            "List" in obj -> {
                val list = obj["List"] as? JsonObject ?: return
                val users = list["users"] as? JsonObject ?: return
                onRoster?.invoke(users.keys.toList())
            }
            "Set" in obj -> {
                // 成员变更：Set.user 里的键即成员，上游据此更新 roster。
                val set = obj["Set"] as? JsonObject ?: return
                (set["user"] as? JsonObject)?.let { onRoster?.invoke(it.keys.toList()) }
            }
            "Error" in obj -> onError?.invoke("服务器：${obj["Error"]?.toString()?.trim('"')}")
        }
    }

    private fun sendRaw(s: Socket, text: String) {
        synchronized(s) {
            val w = OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8)
            w.write(text); w.write("\r\n"); w.flush()
        }
    }

    private fun send(obj: JsonObject) {
        val w = writer ?: return
        synchronized(sendLock) {
            try {
                w.write(obj.toString()); w.write("\r\n"); w.flush()
            } catch (e: Throwable) {
                onError?.invoke("发送消息失败：${e.message}")
            }
        }
    }

    fun disconnect() {
        closed = true
        joined = false
        tlsDone = false
        readJob?.cancel()
        pingJob?.cancel()
        try { socket?.close() } catch (_: Throwable) {}
        socket = null
        writer = null
        reader = null
    }
}
