package com.misatv.desktop

import kotlinx.coroutines.CompletableDeferred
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
 * 另有无 id 的事件行 {"ev":"dialogShown",...}，忽略即可。
 */
class SpiderHostBridge private constructor(
    private val javaExe: String,
    private val classPath: String,
    private val jarList: String,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val seq = AtomicLong(0)
    private val pending = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<Reply>>()
    private val writeLock = Mutex()
    private val stateLock = Any()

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
    suspend fun start() = writeLock.withLock {
        if (alive) return@withLock
        val patchDir = DesktopPaths.payloadsDir().absolutePath
        val workDir = DesktopPaths.spiderCacheDir().absolutePath
        val cacheDir = DesktopPaths.spiderCacheDir().absolutePath
        val cmd = listOf(
            javaExe, "-cp", classPath,
            "-Dfile.encoding=UTF-8",
            "-Dtvbox.native.patch=$patchDir",
            "-Dtvbox.native.work=$workDir",
            "-Dtvbox.spiderCacheDir=$cacheDir",
            "-Dmisatv.spider.playbackScanDialogs=false",
            "-Djna.nosys=true",
            "-Xmx1024m",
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
                    if (line.contains("Exception") || line.contains("ERROR") || line.contains("错误")) {
                        DesktopLog.warn("JvmStderr", line.take(300))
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

        // 预热探针：确认 env 就绪。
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
            val env = json.decodeFromString<Envelope>(t)
            val id = env.id.ifEmpty { return } // 无 id 的事件行（dialogShown 等）忽略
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
