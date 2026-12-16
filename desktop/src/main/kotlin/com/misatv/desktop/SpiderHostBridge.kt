package com.misatv.desktop

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.atomic.AtomicLong

private fun escapeJson(s: String): String = buildString {
    for (c in s) when (c) {
        '\\' -> append("\\\\")
        '"' -> append("\\\"")
        '\n' -> append("\\n")
        '\r' -> append("\\r")
        '\t' -> append("\\t")
        else -> append(c)
    }
}

/**
 * 与上游 SpiderHost JVM 进程的 JSON-RPC 桥。
 *
 * 协议（与 assets/jvm/src/SpiderHost.java 的 serve() 对齐）：
 *   → stdin : {"id":"r0","className":"com.github.catvod.spider.Xxx","method":"home","args":["ext"]}
 *   ← stdout: {"id":"r0","ok":true,"data":"<结果字符串>","pp":<代理端口>}
 * 主动事件行（无对应请求）：{"ev":"dialogShown",...} / {"ev":"dialogDismissed","id":...}
 *   —— 经 events 流推给 UI 渲染二维码/配置对话框；用户操作经 sendUiCommand 回传。
 * UI 命令：→ stdin {"cmd":"click","node":"..."} 等，宿主按 cmd 字段识别、无应答。
 */
class SpiderHostBridge private constructor(
    private val javaExe: String,
    private val classPath: String,
    private val jarList: String,
) : DialogCommandTarget {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val seq = AtomicLong(0)
    private val pending = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<Reply>>()
    private val writeLock = Mutex()
    private val stateLock = Any()

    private val _events = MutableSharedFlow<DialogEvent>(extraBufferCapacity = 64)
    /** 对话框事件流：dialogShown / dialogDismissed（UI 层收集后渲染/关闭二维码弹窗）。 */
    override val events: SharedFlow<DialogEvent> = _events

    @Volatile
    private var process: Process? = null
    @Volatile
    private var stdin: java.io.OutputStream? = null
    @Volatile
    private var alive = false

    data class Reply(val ok: Boolean, val data: String, val proxyPort: Int)
    class BridgeException(message: String) : Exception(message)

    companion object {
        fun create(jarList: String): Result<SpiderHostBridge> = runCatching {
            val java = JvmRuntime.findJava().getOrThrow()
            val shims = JvmRuntime.prepareShims().getOrThrow()
            JvmRuntime.prepareNative().getOrThrow()
            val cp = JvmRuntime.buildClassPath(shims)
            SpiderHostBridge(java, cp, jarList)
        }
    }

    /** 启动常驻 JVM。--serve <jars> 模式：环境只初始化一次，服务多请求。 */
    suspend fun start() {
        // 只在 writeLock 内做进程启动；预热探针 call() 自己也取 writeLock，
        // Mutex 不可重入——若在锁内调用会永久死锁（日志停在“启动 JVM”且再无输出）。
        val needStart = writeLock.withLock {
            if (alive) return@withLock false
            // v13：JVM 17 add-opens + security manager + 原生桥 d2j 参数全部对齐上游。
            // 少 --add-opens=java.base/sun.net.www.protocol.jar 时 unidbg 解包会在
            // Init.init 抛 InaccessibleObjectException，进程启动即退出；
            // 少 -Dtvbox.d2j.* 时首次解包产物落不到 runtime_dex，后续快路径无 payload。
            val cmd = listOf(javaExe) +
                JvmRuntime.jvmCommonArgs() +
                listOf("-Xmx1024m") +
                JvmRuntime.nativeProps(javaExe) +
                listOf(
                    "-cp", classPath,
                    "SpiderHost", // 默认包（_up_SpiderHost.java 无 package 声明）
                    "--serve", jarList,
                )
            DesktopLog.log("Bridge", "启动 JVM: ${cmd.joinToString(" ")}".take(500))
            val pb = ProcessBuilder(cmd)
            pb.redirectErrorStream(false) // stdout=信封, stderr=SpiderLog 诊断
            val p = pb.start()
            process = p
            stdin = p.outputStream
            alive = true

            // stderr 消费线程：防止管道写满卡死 JVM，同时把关键行写入日志。
            Thread({
                BufferedReader(InputStreamReader(p.errorStream, Charsets.UTF_8)).useLines { lines ->
                    lines.forEach { line ->
                        // 解包诊断行必须留痕：native-bridge 会在这里报告 payload 是否成功落盘，
                        // ShellShim 的 getSpider 失败也只写 stderr。
                        if (line.contains("Exception") || line.contains("ERROR") ||
                            line.contains("错误") || line.contains("[native-bridge]") ||
                            line.contains("[ShellShim]") || line.contains("[Init]")
                        ) {
                            DesktopLog.log("JvmStderr", line.take(400))
                        }
                    }
                }
            }, "jvm-stderr").apply { isDaemon = true; start() }

            // stdout 读线程：解析信封，按 id 找回 pending 请求。
            Thread({
                BufferedReader(InputStreamReader(p.inputStream, Charsets.UTF_8)).useLines { lines ->
                    lines.forEach { line -> handleLine(line) }
                }
                // 进程退出：所有 pending 收到失败，alive 置 false。
                synchronized(stateLock) { alive = false }
                pending.values.forEach { it.complete(Reply(false, "JVM 进程已退出", 0)) }
                pending.clear()
                DesktopLog.warn("Bridge", "JVM 进程退出 code=${process?.exitValue()}")
            }, "jvm-stdout").apply { isDaemon = true; start() }
            true
        }
        if (!needStart) return
        // 预热探针必须在 writeLock 之外：call() 内部会再次获取同一把锁。
        val reply = call("", "__ping__", emptyList(), timeoutMs = 20_000)
        DesktopLog.log("Bridge", "ping ok=${reply.ok}")
    }

    @Serializable
    private data class Envelope(
        val id: String = "",
        val ok: Boolean = false,
        val data: String = "",
        val pp: Int = 0,
    )

    private fun handleLine(line: String) {
        val t = line.trim()
        if (t.isEmpty()) return
        try {
            // 先探测 ev 字段：带 ev 的行是主动事件，不是 RPC 应答。
            // 只转发对话框事件；playResult 等其它事件带 id，绝不能误配给 pending。
            if (t.contains("\"ev\":")) {
                val de = json.decodeFromString<DialogEvent>(t)
                if (de.ev == "dialogShown" || de.ev == "dialogDismissed") {
                    DesktopLog.log("Bridge", "对话框事件 ${de.ev} id=${de.id} img=${de.image.length} tree=${de.tree != null}")
                    _events.tryEmit(de)
                }
                return
            }
            val env = json.decodeFromString<Envelope>(t)
            val id = env.id.ifEmpty { return }
            val d = pending[id] ?: return
            d.complete(Reply(env.ok, env.data, env.pp))
        } catch (_: Throwable) {
            // 非信封行（SpiderLog 混入 stderr 之外的输出）忽略
        }
    }

    /** 发送一次 RPC 调用并等待应答。 */
    suspend fun call(
        className: String,
        method: String,
        args: List<String>,
        timeoutMs: Long = 15_000,
    ): Reply {
        if (!alive) throw BridgeException("JVM 桥未启动")
        val id = "r${seq.incrementAndGet()}"
        val deferred = CompletableDeferred<Reply>()
        pending[id] = deferred
        // 手工拼 JSON（协议只有字符串字段），避开 kotlinx-serialization DSL 的 API 版本差异。
        val argsJson = args.joinToString(",") { "\"" + escapeJson(it) + "\"" }
        val req = "{\"id\":\"$id\",\"className\":\"${escapeJson(className)}\"," +
            "\"method\":\"${escapeJson(method)}\",\"args\":[$argsJson]}"
        try {
            writeLock.withLock {
                val out = stdin ?: throw BridgeException("stdin 已关闭")
                out.write((req + "\n").toByteArray(Charsets.UTF_8))
                out.flush()
            }
            return withTimeoutOrNull(timeoutMs) { deferred.await() }
                ?: throw BridgeException("调用超时: $method")
        } finally {
            pending.remove(id)
        }
    }

    /**
     * 回传 UI 命令给 SpiderHost 的 handleUiCommand（serve 主循环按 "cmd" 字段识别，无应答）。
     * 与 RPC 共用 stdin，靠 writeLock 串行化写入；不注册 pending，因为宿主不回信封。
     *
     * @param cmd   click / input / check / button / dismiss / cancel
     * @param node  视图树节点 id（click/input/check 用）
     * @param text  input 的文本
     * @param which AlertDialog 按钮序号（button 用）
     * @param dlg   对话框 id（button/dismiss/cancel 用）
     */
    override suspend fun sendUiCommand(
        cmd: String,
        node: String,
        text: String,
        checked: Boolean?,
        which: Int?,
        dlg: String,
    ) {
        if (!alive) throw BridgeException("JVM 桥未启动")
        val parts = mutableListOf("\"cmd\":\"${escapeJson(cmd)}\"")
        if (node.isNotEmpty()) parts += "\"node\":\"${escapeJson(node)}\""
        if (cmd == "input") parts += "\"text\":\"${escapeJson(text)}\""
        if (checked != null) parts += "\"checked\":$checked"
        if (which != null) parts += "\"which\":$which"
        if (dlg.isNotEmpty()) parts += "\"dlg\":\"${escapeJson(dlg)}\""
        val req = "{" + parts.joinToString(",") + "}"
        writeLock.withLock {
            val out = stdin ?: throw BridgeException("stdin 已关闭")
            out.write((req + "\n").toByteArray(Charsets.UTF_8))
            out.flush()
        }
        DesktopLog.log("Bridge", "UI 命令 $req")
    }

    fun isAlive(): Boolean = alive && (process?.isAlive == true)

    fun shutdown() {
        try {
            stdin?.use { it.write("quit\n".toByteArray(Charsets.UTF_8)); it.flush() }
        } catch (_: Throwable) {}
        try { process?.waitFor(2, java.util.concurrent.TimeUnit.SECONDS) } catch (_: Throwable) {}
        try { process?.destroyForcibly() } catch (_: Throwable) {}
        alive = false
    }
}
