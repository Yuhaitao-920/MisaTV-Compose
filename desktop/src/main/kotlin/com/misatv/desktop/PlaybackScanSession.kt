package com.misatv.desktop

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * 交互式扫码取链会话（对齐上游 jar_spider.dart 的播放扫描路径）。
 *
 * 网盘（夸克/夸父/UC 智选）播放需要先在原生对话框扫码登录。常驻 --serve 桥无法处理：
 * serve() 主循环同步执行 playerContent，弹窗等待扫码时主线程阻塞，读不到回传的 UI 命令。
 * 上游为此对扫码场景单独起 --hold 进程：playerContent 在 worker 跑，专用线程读 stdin 的
 * UI 命令；取的流地址是 http://127.0.0.1:<shellPort>/chunk，服务活在该 JVM 内，
 * 所以取链后进程必须保持存活直到播放结束/显式关闭。
 *
 * 协议（_up_SpiderHost.java）：
 *   启动: SpiderHost --hold <jars> <className> playerContent <ext> <flag> <id> <vips>
 *   stdout: 首行非事件 = 取链结果裸字符串；事件行 {"ev":...}（dialogShown/playResult）
 *   stdin : {"cmd":"click"/"input"/"button"/...} UI 命令；"quit" 退出
 */
class PlaybackScanSession private constructor(
    private val javaExe: String,
    private val classPath: String,
    private val jarList: String,
    private val className: String,
    private val ext: String,
    private val flag: String,
    private val playId: String,
) : DialogCommandTarget {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val writeLock = Mutex()
    private val resultDeferred = CompletableDeferred<Result<String>>()
    private var process: Process? = null
    private var stdin: java.io.OutputStream? = null
    @Volatile private var closed = false

    /** 对话框事件（dialogShown/dialogDismissed），供 UI 渲染；playResult 内部消费。 */
    private val _events = kotlinx.coroutines.flow.MutableSharedFlow<DialogEvent>(extraBufferCapacity = 64)
    override val events: kotlinx.coroutines.flow.SharedFlow<DialogEvent> = _events

    companion object {
        fun create(jarList: String, className: String, ext: String, flag: String, playId: String): Result<PlaybackScanSession> = runCatching {
            val java = JvmRuntime.findJava().getOrThrow()
            val shims = JvmRuntime.prepareShims().getOrThrow()
            JvmRuntime.prepareNative().getOrThrow()
            val cp = JvmRuntime.buildClassPath(shims)
            PlaybackScanSession(java, cp, jarList, className, ext, flag, playId)
        }
    }

    /** 启动 --hold 进程，异步取链；结果经 awaitResult() 获取。 */
    fun start() {
        val patchDir = DesktopPaths.payloadsDir().absolutePath
        val workDir = DesktopPaths.spiderCacheDir().absolutePath
        val cmd = listOf(
            javaExe, "-cp", classPath,
            "-Dfile.encoding=UTF-8", "-Dsun.stdout.encoding=UTF-8", "-Dsun.stderr.encoding=UTF-8",
            "-Dtvbox.native.patch=$patchDir",
            "-Dtvbox.native.work=$workDir",
            "-Dtvbox.spiderCacheDir=$workDir",
            "-Dmisatv.spider.playbackScanDialogs=true",
            "-Dmisatv.spider.persistPreferences=true",
            "-Djna.nosys=true",
            "-Djava.security.manager=allow",
            "-Xmx1024m",
            "SpiderHost", "--hold", jarList, className, "playerContent", ext, flag, playId, "",
        )
        DesktopLog.log("ScanSession", "启动扫码取链 --hold: ${cmd.joinToString(" ")}".take(600))
        val p = ProcessBuilder(cmd).redirectErrorStream(false).start()
        process = p
        stdin = p.outputStream

        Thread({
            BufferedReader(InputStreamReader(p.errorStream, Charsets.UTF_8)).useLines { lines ->
                lines.forEach { line ->
                    if (line.contains("Exception") || line.contains("ERROR")) DesktopLog.warn("ScanStderr", line.take(300))
                }
            }
        }, "scan-stderr").apply { isDaemon = true; start() }

        Thread({
            var resultSeen = false
            BufferedReader(InputStreamReader(p.inputStream, Charsets.UTF_8)).useLines { lines ->
                lines.forEach { line ->
                    val t = line.trim()
                    if (t.isEmpty()) return@forEach
                    if (t.contains("\"ev\":")) {
                        val ev = runCatching { json.decodeFromString<DialogEvent>(t) }.getOrNull() ?: return@forEach
                        when (ev.ev) {
                            "dialogShown", "dialogDismissed" -> _events.tryEmit(ev)
                            "playResult" -> {
                                // playResult 事件：带 id/ok/data，作为一次 playAgain 的结果。
                                // 首次取链结果走裸字符串行，这里只记录日志。
                                DesktopLog.log("ScanSession", "playResult id=${ev.id} data=${ev.message.take(80)}")
                            }
                        }
                        return@forEach
                    }
                    // 首个非事件行 = playerContent 结果裸字符串。
                    if (!resultSeen) {
                        resultSeen = true
                        resultDeferred.complete(Result.success(t))
                        DesktopLog.log("ScanSession", "取链结果 ${t.take(160)}")
                    }
                }
            }
            if (!resultDeferred.isCompleted) {
                resultDeferred.complete(Result.failure(IllegalStateException("扫码取链进程退出且无结果")))
            }
        }, "scan-stdout").apply { isDaemon = true; start() }
    }

    suspend fun awaitResult(): Result<String> = resultDeferred.await()

    /** 回传 UI 命令（与 --hold 的专用命令线程通信，无应答）。 */
    override suspend fun sendUiCommand(
        cmd: String, node: String = "", text: String = "", checked: Boolean? = null,
        which: Int? = null, dlg: String = "",
    ) {
        if (closed) return
        val parts = mutableListOf("\"cmd\":\"${escapeJson(cmd)}\"")
        if (node.isNotEmpty()) parts += "\"node\":\"${escapeJson(node)}\""
        if (cmd == "input") parts += "\"text\":\"${escapeJson(text)}\""
        if (checked != null) parts += "\"checked\":$checked"
        if (which != null) parts += "\"which\":$which"
        if (dlg.isNotEmpty()) parts += "\"dlg\":\"${escapeJson(dlg)}\""
        val req = "{" + parts.joinToString(",") + "}"
        writeLock.withLock {
            val out = stdin ?: return@withLock
            out.write((req + "\n").toByteArray(Charsets.UTF_8))
            out.flush()
        }
        DesktopLog.log("ScanSession", "UI 命令 $req")
    }

    /** 取链完成后关闭进程（quit 让壳释放取流服务；注意：播放若用 /chunk 需在播放结束后再关）。 */
    fun close() {
        if (closed) return
        closed = true
        try { stdin?.use { it.write("quit\n".toByteArray(Charsets.UTF_8)); it.flush() } } catch (_: Throwable) {}
        try { process?.waitFor(2, java.util.concurrent.TimeUnit.SECONDS) } catch (_: Throwable) {}
        try { process?.destroyForcibly() } catch (_: Throwable) {}
    }
}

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
