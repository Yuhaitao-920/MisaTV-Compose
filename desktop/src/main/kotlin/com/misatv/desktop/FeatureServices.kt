package com.misatv.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Credentials
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import javax.xml.parsers.DocumentBuilderFactory

/** 视频下载：真实落盘到 data/downloads/，带进度、暂停、继续、取消。 */
object DownloadService {
    data class Task(
        val id: String = "",
        val url: String = "",
        val name: String = "",
        val size: Long = 0L,
        val done: Long = 0L,
        val state: String = "等待",
        val error: String = "",
    ) {
        val file: File get() = File(dir(), name.ifBlank { id })
        val percent: Int get() = if (size > 0) (done * 100 / size).toInt().coerceIn(0, 100) else 0
    }

    private val _tasks = MutableStateFlow<List<Task>>(emptyList())
    val tasks: StateFlow<List<Task>> = _tasks.asStateFlow()
    private val jobs = ConcurrentHashMap<String, Job>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun dir(): File = File(DesktopPaths.root(), "downloads").apply { mkdirs() }

    private fun update(id: String, block: (Task) -> Task) {
        _tasks.value = _tasks.value.map { if (it.id == id) block(it) else it }
    }

    fun enqueue(url: String, name: String? = null, headers: Map<String, String> = emptyMap()): String {
        val id = System.currentTimeMillis().toString(36) + "-" + (0..999).random()
        val safeName = (name ?: url.substringAfterLast('/').substringBefore('?'))
            .ifBlank { id }.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120)
        val task = Task(id = id, url = url, name = safeName)
        _tasks.value = listOf(task) + _tasks.value
        start(task, 0L, headers)
        return id
    }

    fun pause(id: String) {
        jobs.remove(id)?.cancel()
        update(id) { it.copy(state = "已暂停") }
    }

    fun resume(id: String) {
        val task = _tasks.value.firstOrNull { it.id == id } ?: return
        if (task.state == "下载中") return
        val from = if (task.file.exists()) task.file.length() else 0L
        update(id) { it.copy(state = "等待", error = "") }
        start(task.copy(done = from), from, emptyMap())
    }

    fun cancel(id: String) {
        jobs.remove(id)?.cancel()
        update(id) { it.copy(state = "已取消") }
    }

    fun remove(id: String) {
        val task = _tasks.value.firstOrNull { it.id == id }
        jobs.remove(id)?.cancel()
        _tasks.value = _tasks.value.filterNot { it.id == id }
        runCatching { task?.file?.delete() }
    }

    private fun start(task: Task, from: Long, headers: Map<String, String>) {
        jobs[task.id] = scope.launch {
            runCatching {
                val builder = Request.Builder().url(task.url)
                if (from > 0) builder.header("Range", "bytes=$from-")
                headers.forEach { (k, v) -> builder.header(k, v) }
                val resp = AppState.sharedHttp.newCall(builder.build()).execute()
                resp.use { r ->
                    val body = r.body ?: error("响应体为空")
                    val total = if (from > 0) from + body.contentLength() else body.contentLength()
                    update(task.id) { it.copy(size = total, state = "下载中") }
                    val append = from > 0 && task.file.exists()
                    FileOutputStream(task.file, append).use { out ->
                        body.byteStream().use { input ->
                            val buf = ByteArray(64 * 1024)
                            var written = from
                            var last = 0L
                            while (true) {
                                if (!isActive) break
                                val n = input.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                                written += n
                                if (written - last > 256 * 1024) {
                                    last = written
                                    update(task.id) { it.copy(done = written) }
                                }
                            }
                            update(task.id) { it.copy(done = written, state = "完成") }
                        }
                    }
                }
            }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) return@launch
                update(task.id) { it.copy(state = "失败", error = e.message.orEmpty().take(120)) }
                DesktopLog.warn("Download", "${task.name}: ${e.message}")
            }
        }
    }
}

/** WebDAV：PROPFIND 列目录 + GET/PUT，Basic 认证。 */
object DavService {
    data class Entry(val name: String, val href: String, val isDir: Boolean, val size: Long)

    private fun auth(user: String, pass: String) =
        if (user.isBlank()) "" else Credentials.basic(user, pass)

    fun list(url: String, user: String, pass: String): List<Entry> {
        val base = url.trimEnd('/')
        val req = Request.Builder().url(base).header("Depth", "1")
            .header("Authorization", auth(user, pass)).method("PROPFIND", null).build()
        AppState.sharedHttp.newCall(req).execute().use { r ->
            if (!r.isSuccessful) error("WebDAV ${r.code}: ${r.message}")
            val xml = r.body?.string().orEmpty()
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(xml.byteInputStream())
            val out = mutableListOf<Entry>()
            val responses = doc.getElementsByTagNameNS("*", "response")
            for (i in 0 until responses.length) {
                val node = responses.item(i)
                val href = node.childNodes.let { children ->
                    (0 until children.length).firstNotNullOfOrNull { j ->
                        children.item(j).takeIf { it.localName == "href" }?.textContent?.trim()
                    }
                } ?: continue
                val isDir = node.textContent.contains("collection", true)
                val size = Regex("<[a-z]*:?getcontentlength[^>]*>(\\d+)</").find(node.textContent)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                val name = java.net.URLDecoder.decode(href.substringAfterLast('/'), "UTF-8")
                if (name.isNotBlank() && !href.endsWith("/") && name != base.substringAfterLast('/')) {
                    out += Entry(name, href, isDir, size)
                }
            }
            return out.sortedBy { it.name }
        }
    }

    fun download(url: String, user: String, pass: String, target: File) {
        val req = Request.Builder().url(url).header("Authorization", auth(user, pass)).build()
        AppState.sharedHttp.newCall(req).execute().use { r ->
            if (!r.isSuccessful) error("下载失败 ${r.code}")
            r.body?.byteStream()?.use { input -> FileOutputStream(target).use { out -> input.copyTo(out) } }
        }
    }
}

/** EPG：XMLTV 节目单。 */
object EpgService {
    data class Program(val channel: String, val title: String, val start: String, val end: String)

    fun fetch(url: String): List<Program> {
        val req = Request.Builder().url(url).build()
        AppState.sharedHttp.newCall(req).execute().use { r ->
            if (!r.isSuccessful) error("EPG ${r.code}")
            val xml = r.body?.string().orEmpty()
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream())
            val nodes = doc.getElementsByTagName("programme")
            val out = mutableListOf<Program>()
            for (i in 0 until nodes.length) {
                val n = nodes.item(i)
                val attrs = n.attributes
                val ch = attrs.getNamedItem("channel")?.textContent.orEmpty()
                val attrsMap = (0 until attrs.length).associate { attrs.item(it).nodeName to attrs.item(it).textContent }
                val title = (0 until n.childNodes.length).firstOrNull {
                    n.childNodes.item(it).nodeName == "title"
                }?.let { n.childNodes.item(it).textContent }.orEmpty()
                out += Program(ch, title, attrsMap["start"].orEmpty(), attrsMap["stop"].orEmpty())
            }
            return out.take(300)
        }
    }
}

/** TVBus：局域网 UDP 发现（对齐上游 tvbus 的广播/监听思路）。 */
object TvBusService {
    private val _devices = MutableStateFlow<List<String>>(emptyList())
    val devices: StateFlow<List<String>> = _devices.asStateFlow()
    @Volatile private var socket: DatagramSocket? = null
    @Volatile private var running = false

    fun start() {
        if (running) return
        running = true
        val s = DatagramSocket(null).apply {
            reuseAddress = true
            broadcast = true
            bind(java.net.InetSocketAddress(9911))
        }
        socket = s
        Thread({
            val buf = ByteArray(2048)
            while (running) {
                runCatching {
                    val packet = DatagramPacket(buf, buf.size)
                    s.receive(packet)
                    val msg = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    val from = packet.address.hostAddress ?: return@runCatching
                    if (msg.startsWith("MISA TVBUS")) {
                        val name = msg.removePrefix("MISA TVBUS").trim().ifBlank { from }
                        val entry = "$name ($from)"
                        _devices.value = (_devices.value + entry).distinct().take(30)
                    }
                }.onFailure { if (running.not()) return@Thread }
            }
        }, "tvbus-listen").apply { isDaemon = true; start() }
        broadcast("MISA TVBUS DESKTOP")
    }

    fun broadcast(msg: String) {
        runCatching {
            val s = socket ?: return
            val bytes = msg.toByteArray(Charsets.UTF_8)
            s.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName("255.255.255.255"), 9911))
        }.onFailure { DesktopLog.warn("TvBus", "广播失败: ${it.message}") }
    }

    fun sendTo(address: String, msg: String) {
        runCatching {
            val s = socket ?: DatagramSocket().apply { broadcast = true }
            val bytes = msg.toByteArray(Charsets.UTF_8)
            s.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(address), 9911))
        }.onFailure { DesktopLog.warn("TvBus", "发送失败: ${it.message}") }
    }

    fun stop() { running = false; socket?.close(); socket = null; _devices.value = emptyList() }
}

/** 一起看：局域网房间（主机监听 TCP，加入者连接，行分隔 JSON 消息广播）。 */
object PartyService {
    private val _messages = MutableStateFlow<List<String>>(emptyList())
    val messages: StateFlow<List<String>> = _messages.asStateFlow()
    @Volatile private var server: ServerSocket? = null
    @Volatile private var client: Socket? = null
    @Volatile private var writer: PrintWriter? = null
    @Volatile private var running = false
    private val clients = ConcurrentHashMap<Socket, PrintWriter>()

    val isConnected: Boolean get() = server != null || client != null

    fun host(port: Int = 9912): String {
        stop()
        running = true
        server = ServerSocket(port)
        Thread({
            while (running) {
                runCatching {
                    val s = server?.accept() ?: return@Thread
                    val w = PrintWriter(s.getOutputStream().bufferedWriter(Charsets.UTF_8), true)
                    clients[s] = w
                    Thread({
                        BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8)).useLines { lines ->
                            lines.forEach { line -> broadcastLine(line) }
                        }
                        clients.remove(s); s.close()
                    }, "party-client").apply { isDaemon = true; start() }
                }.onFailure { if (running.not()) return@Thread }
            }
        }, "party-host").apply { isDaemon = true; start() }
        return "房间已开启，端口 $port"
    }

    fun join(address: String, port: Int = 9912): String {
        stop()
        running = true
        val s = Socket(address, port)
        client = s
        writer = PrintWriter(s.getOutputStream().bufferedWriter(Charsets.UTF_8), true)
        Thread({
            BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8)).useLines { lines ->
                lines.forEach { line -> broadcastLine(line) }
            }
        }, "party-read").apply { isDaemon = true; start() }
        return "已加入 $address:$port"
    }

    private fun broadcastLine(line: String) {
        _messages.value = (listOf(line) + _messages.value).take(60)
        clients.values.forEach { runCatching { it.println(line) } }
        runCatching { writer?.println(line) }
    }

    fun send(type: String, url: String, position: Double = 0.0) {
        val body = "{\"type\":\"$type\",\"url\":\"${url.replace("\"", "\\\"")}\",\"position\":$position}"
        broadcastLine(body)
    }

    fun stop() {
        running = false
        clients.values.forEach { runCatching { it.close() } }; clients.clear()
        runCatching { server?.close() }; server = null
        runCatching { client?.close() }; client = null
        writer = null
    }
}
