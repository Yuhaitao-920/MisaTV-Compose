package com.misatv.desktop

import java.io.File

/**
 * 桌面播放器：用本机 VLC / mpv 外部进程播放直链，支持自定义请求头。
 *
 * 设计取舍（对齐上游桌面 fvp=libvlc 内核，但保持"启动快"）：
 *   · 不随包内置 libVLC（那会让安装包 +200MB、拖慢启动）；
 *   · 播放时才探测本机 VLC / mpv，找到即用；
 *   · 用户可在 data/player-path.txt 指定播放器绝对路径（含 mpv-Yaozhi 整合包）。
 * 这样就地复用了上游"mpv 扩展按需下载、外部播放"的思路，又不牺牲首启速度。
 */
object DesktopPlayer {
    data class PlayRequest(
        val url: String,
        val headers: Map<String, String> = emptyMap(),
        val title: String = "",
    )

    /** 探测到的播放器。 */
    data class Player(
        val path: String,
        val kind: Kind,
    ) {
        enum class Kind { VLC, MPV }
    }

    /** 探测优先级：用户配置 > PATH > 常见安装路径。 */
    fun detect(): Player? {
        val custom = File(DesktopPaths.root(), "player-path.txt")
        if (custom.exists()) {
            val p = custom.readText().trim().trim('"')
            if (p.isNotEmpty() && File(p).exists()) return classify(p)
        }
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
        val headerString = req.headers.entries.joinToString(",") { "${it.key}: ${it.value}" }
            .replace(",", ";") // mpv 用 ; 分隔多个头
        val titleArgs = if (req.title.isNotBlank()) listOf("--title", req.title) else emptyList()
        return when (player.kind) {
            Player.Kind.VLC -> buildList {
                add(player.path)
                add("--no-video-title-show")
                add("--playlist-autostart")
                if (headerString.isNotBlank()) add("--http-headers=$headerString")
                addAll(titleArgs)
                add(req.url)
            }
            Player.Kind.MPV -> buildList {
                add(player.path)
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
                addAll(titleArgs)
                add("--force-window=yes")
                add(req.url)
            }
        }
    }

    /** 启动播放器（异步，不阻塞 UI）。返回 Process，调用方不要 waitFor。 */
    fun play(req: PlayRequest): Result<Process> = runCatching {
        val player = detect() ?: throw IllegalStateException(
            "未找到本机播放器。请安装 VLC 或 mpv，或在 data/player-path.txt 写入播放器路径。"
        )
        DesktopLog.log("DesktopPlayer", "使用 ${player.kind}: ${player.path} -> ${req.url.take(80)}")
        val pb = ProcessBuilder(buildCommand(player, req))
        pb.redirectErrorStream(true)
        // 丢弃播放器输出，避免管道写满卡死
        val p = pb.start()
        Thread({ p.inputStream.bufferedReader().useLines { it.forEach { _ -> } } }, "player-out").apply {
            isDaemon = true; start()
        }
        p
    }
}
