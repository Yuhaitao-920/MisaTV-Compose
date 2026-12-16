package com.misatv.desktop

import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * mpv JSON IPC 控制器：让桌面版播放器页拥有真实进度/暂停/跳转/音量控制。
 * 通过 Windows 命名管道连接 mpv（`--input-ipc-server=\\.\pipe\<name>`），
 * 若播放器不是 mpv 或连接失败，所有方法静默降级——不影响外部播放器独立播放。
 */
class MpvController(private val pipeName: String) {
    private var pipe: RandomAccessFile? = null
    private val connected = AtomicBoolean(false)
    private val requestId = AtomicLong(0)

    companion object {
        var current: MpvController? = null
            private set

        /** 为一次播放创建唯一 IPC 管道名。 */
        fun newPipeName(): String = "misatv-mpv-" + System.nanoTime().toString(36)

        /**
         * Windows 命名管道完整路径——mpv 启动参数和客户端连接必须共用这一个函数，
         * 否则两端手写转义层数不一致会导致 IPC 永远连不上（进度条 0:00、控制无效）。
         * Kotlin 源码里 "\\\\.\\pipe\\" 运行时正好是 \\.\pipe\ （2 个前导反斜杠）。
         */
        fun pipePath(name: String): String = "\\\\.\\pipe\\$name"

        fun attach(name: String): MpvController = MpvController(name).also { current = it }
    }

    /** IPC 是否已连通——UI 用它显示真实状态，避免 mpv 已退出仍显示"播放中"。 */
    fun isConnected(): Boolean = connected.get()

    /** 等待 mpv 建好管道后连接（播放器进程启动有一小段延迟，最多等 15 秒）。 */
    fun connect(timeoutMs: Long = 15_000) {
        if (connected.get()) return
        val path = pipePath(pipeName)
        val deadline = System.currentTimeMillis() + timeoutMs
        var logged = 0
        while (System.currentTimeMillis() < deadline) {
            try {
                val f = RandomAccessFile(path, "rw")
                pipe = f
                connected.set(true)
                DesktopLog.log("MpvIPC", "已连接 $path")
                return
            } catch (e: Exception) {
                // 只记前三条，避免 15 秒内刷 125 行重复日志；异常类型能区分
                // "管道还没建好" 与 "权限/路径被改写"。
                if (logged++ < 3) {
                    DesktopLog.warn("MpvIPC", "等待管道 $path: ${e.javaClass.simpleName}: ${e.message}")
                }
                Thread.sleep(120)
            }
        }
        DesktopLog.warn("MpvIPC", "连接失败（非 mpv 或管道未就绪）: $path")
    }

    /** 发送一条 JSON IPC 命令并忽略响应（进度/时长靠 poll 主动读）。 */
    fun send(vararg args: Any?) {
        val p = pipe ?: return
        if (!connected.get()) return
        val id = requestId.incrementAndGet()
        val arr = args.joinToString(",") { q(it) }
        val json = "{\"command\":[$arr],\"request_id\":$id}\n"
        runCatching { synchronized(this) { p.write(json.toByteArray(Charsets.UTF_8)) } }
            .onFailure { DesktopLog.warn("MpvIPC", "发送失败: ${it.message}") }
    }

    fun togglePause() {
        val v = queryBool("pause")
        send("set_property", "pause", !v)
    }

    /**
     * 加载外挂字幕文件（对齐上游字幕选单的"加载本地字幕"路径）。
     * mpv 的 `sub-add <路径> select <标题>` 可在播放中动态加轨并选中，无需重启播放器。
     * 路径交给 q() 统一转义（反斜杠/引号），避免 Windows 路径含空格/特殊字符时 IPC 命令损坏。
     * 返回是否成功发出命令（IPC 未连接或文件不存在时返回 false）。
     */
    fun subAdd(path: String): Boolean {
        if (!connected.get() || path.isBlank()) return false
        val f = java.io.File(path)
        if (!f.isFile()) {
            DesktopLog.warn("MpvIPC", "字幕文件不存在: $path")
            return false
        }
        val title = f.nameWithoutExtension
        send("sub-add", f.absolutePath, "select", title)
        DesktopLog.log("MpvIPC", "加载外挂字幕: ${f.name}")
        return true
    }

    /** 关闭当前字幕轨（mpv `set_property sid 0`，sid=0 表示不显示字幕）。 */
    fun subDisable() {
        send("set_property", "sid", 0)
        DesktopLog.log("MpvIPC", "已关闭字幕")
    }

    fun seek(seconds: Double, absolute: Boolean = true) {
        send("seek", seconds, if (absolute) "absolute" else "relative")
    }

    fun setVolume(volume: Int) = send("set_property", "volume", volume.coerceIn(0, 100))

    fun timePos(): Double = queryNumber("time-pos")
    fun duration(): Double = queryNumber("duration")
    fun paused(): Boolean = queryBool("pause")

    /**
     * 主动查询属性：mpv IPC 的 get_property 会回一条带 request_id 的响应。
     * 这里用一个轻量读线程缓存所有属性，poll 时直接取缓存值，避免请求/响应错配。
     */
    private val cache = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var readerThread: Thread? = null

    fun startReader() {
        if (readerThread != null) return
        readerThread = Thread({
            val buf = StringBuilder()
            while (connected.get()) {
                try {
                    val p = pipe ?: break
                    val ch = p.readLine() ?: break
                    if (ch.isBlank()) continue
                    buf.append(ch)
                    // 简单解析：从响应里抓 "data":... 与 request_id，写入缓存
                    val req = Regex("\"request_id\":(\\d+)").find(ch)?.groupValues?.get(1)
                    if (req != null) pending[req]?.let { prop ->
                        Regex("\"data\":(?:([-\\d.]+)|\"([^\"]*)\"|true|false)").find(ch)?.let { m ->
                            val v = m.groupValues[1].ifBlank { m.groupValues[2] }
                                .ifBlank { if (ch.contains("\"data\":true")) "true" else if (ch.contains("\"data\":false")) "false" else "" }
                            cache[prop] = v
                        }
                    }
                } catch (_: Exception) { break }
            }
        }, "mpv-ipc-reader").apply { isDaemon = true; start() }
        // 定期刷新属性
        Thread({
            while (connected.get()) {
                queryAsync("time-pos"); queryAsync("duration"); queryAsync("pause")
                Thread.sleep(400)
            }
        }, "mpv-ipc-poll").apply { isDaemon = true; start() }
    }

    private val pending = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun queryAsync(prop: String) {
        val id = requestId.incrementAndGet().toString()
        pending[id] = prop
        val json = "{\"command\":[\"get_property\",\"$prop\"],\"request_id\":$id}\n"
        runCatching { synchronized(this) { pipe?.write(json.toByteArray(Charsets.UTF_8)) } }
    }

    private fun queryNumber(prop: String): Double {
        // 请求一次并短暂等待缓存刷新（poll 线程 400ms 刷新，这里最多等 600ms）
        queryAsync(prop)
        val deadline = System.currentTimeMillis() + 600
        while (System.currentTimeMillis() < deadline) {
            cache[prop]?.let { return it.toDoubleOrNull() ?: 0.0 }
            Thread.sleep(50)
        }
        return 0.0
    }

    private fun queryBool(prop: String): Boolean {
        queryAsync(prop)
        val deadline = System.currentTimeMillis() + 600
        while (System.currentTimeMillis() < deadline) {
            cache[prop]?.let { return it == "true" || it == "1" }
            Thread.sleep(50)
        }
        return false
    }

    fun close() {
        connected.set(false)
        runCatching { pipe?.close() }
        pipe = null
        if (current === this) current = null
    }

    private fun q(v: Any?): String = when (v) {
        null -> "null"
        is String -> "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        is Number -> v.toString()
        is Boolean -> v.toString()
        else -> "\"" + v.toString().replace("\"", "\\\"") + "\""
    }
}
