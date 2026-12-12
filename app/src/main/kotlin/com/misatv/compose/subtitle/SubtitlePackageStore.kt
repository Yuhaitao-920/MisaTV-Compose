package com.misatv.compose.subtitle

import android.content.Context
import com.misatv.compose.RuntimeLog
import com.misatv.compose.data.AppJson
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.Serializable
import java.io.File

/**
 * 字幕包缓存落盘（逐字对齐上游 services/subtitle/subtitle_package_store_io.dart）。
 *
 * 把已解析的字幕包（一条候选 → 多条 SubtitleChoice）写到
 * `<filesDir>/subtitles/cache/<key>.json`，重启后直接复用，避免重复下载/解压。
 * 用同步 IO：一次读 ~1MB JSON 在本地盘只要几毫秒，放在字幕面板点击路径上无感。
 */
@Serializable
private data class CachedPackage(val choices: List<CachedChoice>)

@Serializable
private data class CachedChoice(val name: String, val format: String, val text: String)

object SubtitlePackageStore {
    private const val TAG = "SubtitlePkgStore"
    private var cacheDir: File? = null

    /** 由宿主启动时注入（未注入时首次访问自动取 filesDir）。 */
    fun configure(context: Context) {
        cacheDir = File(context.filesDir, "subtitles/cache").apply { mkdirs() }
    }

    private fun dir(): File? {
        if (cacheDir != null) return cacheDir
        return null
    }

    /** key 可能含 | / 空格 —— 统一转成安全文件名。 */
    private fun fileNameOf(key: String): String =
        key.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".json"

    fun read(key: String): List<SubtitleChoice>? {
        val d = dir() ?: return null
        return runCatching {
            val f = File(d, fileNameOf(key))
            if (!f.exists()) return null
            val raw = f.readText(Charsets.UTF_8)
            val pkg = AppJson.decodeFromString<CachedPackage>(raw)
            pkg.choices.map { SubtitleChoice(it.name, it.format, it.text) }
        }.getOrElse {
            RuntimeLog.warn(TAG, "读取缓存失败 key=$key ${it.message}")
            null
        }
    }

    fun write(key: String, choices: List<SubtitleChoice>) {
        val d = dir() ?: return
        runCatching {
            val pkg = CachedPackage(choices.map { CachedChoice(it.name, it.format, it.text) })
            File(d, fileNameOf(key)).writeText(AppJson.encodeToString(pkg), Charsets.UTF_8)
        }.onFailure { RuntimeLog.warn(TAG, "落盘缓存失败 key=$key ${it.message}") }
    }

    /** 清空缓存目录（供「清除字幕缓存」入口调用）。 */
    fun clear() {
        val d = dir() ?: return
        runCatching {
            d.listFiles()?.forEach { if (it.isFile) it.delete() }
        }.onFailure { RuntimeLog.warn(TAG, "清空缓存失败 ${it.message}") }
    }
}
