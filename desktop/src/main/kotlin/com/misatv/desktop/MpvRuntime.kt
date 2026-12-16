package com.misatv.desktop

import java.io.File
import java.io.FileOutputStream

/**
 * 内置 mpv 运行期：把随包发布的 mpv.exe 从 classpath 释放到 data/mpv/。
 *
 * 设计：
 *   · mpv v0.42.0 静态链接单文件（约 118MB，含 FFmpeg/libplacebo，无外部 dll 依赖），
 *     拷到哪都能跑，避免用户还要自己装 VLC/mpv；
 *   · 首次播放时才释放（懒加载），按字节大小跳过重复释放，不拖慢启动；
 *   · 用流式复制，避免 123MB 一次性读进堆内存。
 */
object MpvRuntime {
    private const val RESOURCE = "jvm/mpv/mpv.exe"
    private const val EXE_NAME = "mpv.exe"
    // 内置 mpv 的固定大小，用于判断是否需要重新释放（升级 mpv 时同步更新）。
    private const val EXPECTED_SIZE = 123_703_808L

    @Volatile
    private var cachedPath: String? = null

    /** 释放并返回内置 mpv.exe 绝对路径。失败时返回 failure（调用方回退到系统播放器）。 */
    fun prepare(): Result<String> = runCatching {
        cachedPath?.let { path ->
            val f = File(path)
            if (f.exists() && f.length() == EXPECTED_SIZE) return@runCatching path
        }
        val dir = File(DesktopPaths.root(), "mpv").apply { mkdirs() }
        val target = File(dir, EXE_NAME)
        if (!target.exists() || target.length() != EXPECTED_SIZE) {
            val stream = MpvRuntime::class.java.classLoader.getResourceAsStream(RESOURCE)
                ?: throw IllegalStateException("内置资源缺失: $RESOURCE")
            val tmp = File(dir, "$EXE_NAME.tmp")
            try {
                stream.use { input ->
                    FileOutputStream(tmp).use { output ->
                        val buf = ByteArray(1 shl 20) // 1MB buffer
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                        }
                    }
                }
                if (tmp.length() != EXPECTED_SIZE) {
                    throw IllegalStateException("内置 mpv 释放不完整: ${tmp.length()}/$EXPECTED_SIZE")
                }
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) throw IllegalStateException("内置 mpv 重命名失败")
                DesktopLog.log("MpvRuntime", "首次释放内置 mpv ${target.length() / 1048576}MB -> ${target.absolutePath}")
            } finally {
                if (tmp.exists()) tmp.delete()
            }
        }
        runCatching { target.setExecutable(true) }
        cachedPath = target.absolutePath
        target.absolutePath
    }
}
