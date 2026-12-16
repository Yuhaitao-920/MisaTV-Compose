package com.misatv.desktop

import java.io.File

/**
 * 桌面播放器：用本机 VLC / mpv 外部进程播放直链，支持自定义请求头。
 *
 * 设计取舍（对齐上游桌面 fvp=libvlc 内核，但保持"启动快"）：
 *   · 随包内置 mpv v0.42.0 静态单文件（首次播放才解压到 data/mpv/，不拖慢启动）；
 *   · 内置优先，找不到/释放失败才回退本机 VLC / mpv；
 *   · 用户可在 data/player-path.txt 指定播放器绝对路径（优先级最高）。
 * 这样开箱即播，同时保留用本机播放器的自由度。
 */
object DesktopPlayer {
    data class PlayRequest(
        val url: String,
        val headers: Map<String, String> = emptyMap(),
        val title: String = "",
        val ipcPipe: String = "",
        /** 非 0 时把 mpv 画面嵌进该原生窗口句柄（对齐上游「内置播放器」应用内渲染）。 */
        val hwnd: Long = 0L,
    )

    /** 探测到的播放器。 */
    data class Player(
        val path: String,
        val kind: Kind,
    ) {
        enum class Kind { VLC, MPV }
    }

    /** 探测优先级：用户配置 > 内置 mpv > PATH > 常见安装路径。 */
    fun detect(): Player? {
        val custom = File(DesktopPaths.root(), "player-path.txt")
        if (custom.exists()) {
            val p = custom.readText().trim().trim('"')
            if (p.isNotEmpty() && File(p).exists()) return classify(p)
        }
        // 内置 mpv（首次会释放 118MB，之后按大小跳过）
        MpvRuntime.prepare()
            .onFailure { DesktopLog.warn("DesktopPlayer", "内置 mpv 不可用: ${it.message}") }
            .getOrNull()?.let { return classify(it) }
        // PATH 探测
        for (name in listOf("mpv.exe", "vlc.exe", "mpv", "vlc")) {
            findOnPath(name)?.let { return classify(it) }
        }
        // Windows 常见安装路径
        val pf = listOfNotNull(
            System.getenv("ProgramFiles"), System.getenv("ProgramFiles(x86)"),
            System.getenv("LOCALAPPDATA"),
        )
        for (base in pf) {
            for (rel in listOf(
                "VideoLAN\\VLC\\vlc.exe",
                "Microsoft VS Code\\mpv.exe",
                "mpv\\mpv.exe",
                "Programs\\mpv\\mpv.exe",
            )) {
                val f = File(base, rel)
                if (f.exists()) return classify(f.absolutePath)
            }
        }
        // 上游 mpv-Yaozhi 整合包目录
        val yaozhi = File(DesktopPaths.root(), "mpv-yaozhi")
        if (yaozhi.exists()) {
            yaozhi.walkTopDown().firstOrNull {
                it.isFile && it.name.equals("mpv.exe", true)
            }?.let { return classify(it.absolutePath) }
        }
        return null
    }

    private fun classify(path: String): Player {
        val lower = path.lowercase()
        return Player(path, if (lower.contains("vlc")) Player.Kind.VLC else Player.Kind.MPV)
    }

    private fun findOnPath(name: String): String? {
        val pathEnv = System.getenv("PATH") ?: return null
        for (dir in pathEnv.split(File.pathSeparator)) {
            if (dir.isBlank()) continue
            val f = File(dir, name)
            if (f.exists()) return f.absolutePath
        }
        return null
    }

    /** 构造命令行。headers 转成播放器原生参数（VLC --http-header, mpv --http-header-fields）。 */
    fun buildCommand(player: Player, req: PlayRequest): List<String> {
        // mpv / VLC 都用逗号分隔多个头（形如 "Referer: x,User-Agent: y"）。
        val headerString = req.headers.entries.joinToString(",") { "${it.key}: ${it.value}" }
        // VLC 用 "--title <值>" 两参数形式（其选项解析容忍空格分隔）。
        val vlcTitleArgs = if (req.title.isNotBlank()) listOf("--title", req.title) else emptyList()
        // mpv 必须用 "--title=<值>" 单参数形式：标题常含空格与中文标点，用空格分隔的
        // "--title <值>" 时 ProcessBuilder 会因标题中的空格把它拆开，mpv 读到 --title 后
        // 紧跟的是下一个 flag，判定 "option requires parameter" 直接 Fatal error 退出
        // （code=1）→ 命名管道从不建立 → IPC 一直连不上、进度条停 0:00。
        // mpv 自身的报错也明确提示 "use '--title=value' instead of '--title value'"。
        // 本仓库其它 mpv 参数（--input-ipc-server= / --http-header-fields= 等）均为等号形式。
        val mpvTitleArgs = if (req.title.isNotBlank()) listOf("--title=${req.title}") else emptyList()
        return when (player.kind) {
            Player.Kind.VLC -> buildList {
                add(player.path)
                add("--no-video-title-show")
                add("--playlist-autostart")
                if (headerString.isNotBlank()) add("--http-headers=$headerString")
                addAll(vlcTitleArgs)
                add(req.url)
            }
            Player.Kind.MPV -> buildList {
                add(player.path)
                // 用户 mpv.conf 可能覆盖 IPC / 音频 / 视频输出，命令行优先且禁用外部配置，
                // 避免"管道名正确但 mpv 没建管道"的幽灵问题。
                add("--no-config")
                // 上游加固壳返回的 /chunk 直链没有常见视频扩展名，ytdl_hook 会先尝试外部
                // youtube-dl 并打印一堆失败；直接关掉可缩短起播时间。
                add("--ytdl=no")
                // 取流结束后保留窗口与 IPC，控制页仍能读到正确时长/进度。
                add("--keep-open=yes")
                if (req.ipcPipe.isNotBlank()) {
                    // 与 MpvController 共用同一路径生成，避免手写转义层数不一致。
                    add("--input-ipc-server=${MpvController.pipePath(req.ipcPipe)}")
                }
                if (headerString.isNotBlank()) {
                    add("--http-header-fields=$headerString")
                }
                val ua = req.headers.entries.firstOrNull {
                    it.key.equals("User-Agent", true)
                }?.value
                if (!ua.isNullOrBlank()) add("--user-agent=$ua")
                val ref = req.headers.entries.firstOrNull {
                    it.key.equals("Referer", true)
                }?.value
                if (!ref.isNullOrBlank()) add("--referrer=$ref")
                addAll(mpvTitleArgs)
                if (req.hwnd != 0L) {
                    // 内置播放器：把画面渲染进 Compose 内嵌的 AWT Canvas（上游 fvp/libmdk 等价）。
                    // --wid 与 --force-window 互斥：内嵌时 mpv 不自建窗口。
                    add("--wid=${req.hwnd}")
                    // 内嵌画面由父容器控制尺寸，--autofit 用窗口初始尺寸。
                    add("--autofit=100%x100%")
                    add("--no-border")
                } else {
                    add("--force-window=yes")
                }
                add(req.url)
            }
        }
    }

    /** 启动播放器（异步，不阻塞 UI）。返回 Process，调用方不要 waitFor。 */
    fun play(req: PlayRequest): Result<Process> = runCatching {
        val player = detect() ?: throw IllegalStateException(
            "未找到可用播放器。内置 mpv 释放失败，请安装 VLC/mpv 或在 data/player-path.txt 写入播放器路径。"
        )
        val cmd = buildCommand(player, req)
        // 记录完整命令行：IPC 失败时可以直接核对 mpv 收到的管道名和头文件。
        DesktopLog.log("DesktopPlayer", "启动命令: ${cmd.joinToString(" ") { if (it.contains(" ")) "\"$it\"" else it }}")
        val pb = ProcessBuilder(cmd)
        pb.redirectErrorStream(true)
        // 播放器输出不再静默丢弃：首 120 行写入日志，IPC 连不上时能直接看到 mpv 的报错。
        val p = pb.start()
        Thread({
            var lines = 0
            p.inputStream.bufferedReader().useLines { seq ->
                seq.forEach { line ->
                    if (lines++ < 120) DesktopLog.log("MpvOut", line.take(300))
                }
            }
        }, "player-out").apply { isDaemon = true; start() }
        Thread({
            val code = p.waitFor()
            DesktopLog.warn("MpvOut", "播放器进程退出 code=$code")
        }, "player-watch").apply { isDaemon = true; start() }
        p
    }
}
