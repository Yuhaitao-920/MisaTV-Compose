package com.misatv.desktop

import java.io.File

/**
 * 外部播放器回退（v29：已彻底移除 mpv）。
 *
 * 内置播放统一走 VlcVideo + PlaybackController，画面在 Compose Canvas 内；
 * 这里只负责「用户显式指定外部播放器」或本地文件在工具页打开的场景，
 * 仅探测本机 VLC，不再释放/启动 mpv.exe，也不再使用命名管道与 --wid。
 */
object DesktopPlayer {
    data class PlayRequest(
        val url: String,
        val headers: Map<String, String> = emptyMap(),
        val title: String = "",
    )

    /** 探测优先级：用户配置 > PATH > 常见安装路径。 */
    fun detect(): String? {
        val custom = File(DesktopPaths.root(), "player-path.txt")
        if (custom.exists()) {
            val p = custom.readText().trim().trim('"')
            if (p.isNotEmpty() && File(p).isFile()) return p
        }
        findOnPath("vlc.exe")?.let { return it }
        findOnPath("vlc")?.let { return it }
        val bases = listOfNotNull(
            System.getenv("ProgramFiles"),
            System.getenv("ProgramFiles(x86)"),
            System.getenv("LOCALAPPDATA"),
        )
        for (base in bases) {
            val f = File(base, "VideoLAN\\VLC\\vlc.exe")
            if (f.isFile) return f.absolutePath
        }
        return null
    }

    private fun findOnPath(name: String): String? {
        val pathEnv = System.getenv("PATH") ?: return null
        for (dir in pathEnv.split(File.pathSeparator)) {
            if (dir.isBlank()) continue
            val f = File(dir, name)
            if (f.isFile) return f.absolutePath
        }
        return null
    }

    fun buildCommand(exe: String, req: PlayRequest): List<String> = buildList {
        add(exe)
        add("--no-video-title-show")
        add("--playlist-autostart")
        val headerString = req.headers.entries
            .filter { it.key.isNotBlank() && it.value.isNotBlank() }
            .joinToString(",") { "${it.key}: ${it.value}" }
        if (headerString.isNotBlank()) add("--http-headers=$headerString")
        if (req.title.isNotBlank()) {
            add("--meta-title=${req.title}")
        }
        add(req.url)
    }

    /** 启动外部 VLC（异步，不阻塞 UI）。 */
    fun play(req: PlayRequest): Result<Process> = runCatching {
        val exe = detect() ?: throw IllegalStateException(
            "未找到外部 VLC。内置播放器请直接使用播放页；或在 data/player-path.txt 写入 vlc.exe 路径。"
        )
        val cmd = buildCommand(exe, req)
        DesktopLog.log("DesktopPlayer", "启动外部 VLC: ${cmd.joinToString(" ") { if (it.contains(" ")) "\"$it\"" else it }}")
        val pb = ProcessBuilder(cmd)
        pb.redirectErrorStream(true)
        val p = pb.start()
        Thread({
            var lines = 0
            p.inputStream.bufferedReader().useLines { seq ->
                seq.forEach { line ->
                    if (lines++ < 120) DesktopLog.log("VlcOut", line.take(300))
                }
            }
        }, "vlc-out").apply { isDaemon = true; start() }
        Thread({
            val code = p.waitFor()
            DesktopLog.warn("VlcOut", "外部播放器进程退出 code=$code")
        }, "vlc-watch").apply { isDaemon = true; start() }
        p
    }
}
