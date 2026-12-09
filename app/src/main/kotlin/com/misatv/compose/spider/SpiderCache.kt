package com.misatv.compose.spider

import android.content.Context
import java.io.File
import java.security.MessageDigest

/**
 * Manages spider artifacts in the app-private files directory.
 *
 * Cache identity is the MD5. When the expected MD5 matches the cached file,
 * the file is reused without re-downloading and without creating a new loader.
 */
class SpiderCache(context: Context) {
    private val cacheDir = File(context.applicationContext.filesDir, "spider").apply { mkdirs() }
    private val metaFile = File(cacheDir, "spider_meta.json")

    fun fileFor(artifact: SpiderArtifact): File = File(cacheDir, artifact.fileName)

    /** Returns the cached file only when it exists and its MD5 matches. */
    fun validCached(artifact: SpiderArtifact): File? {
        if (artifact.md5 == null) return null
        val file = fileFor(artifact)
        if (!file.exists()) return null
        return if (md5(file) == artifact.md5!!.lowercase()) file else null
    }

    /** Installs a verified download into the cache. */
    fun install(artifact: SpiderArtifact, source: File): File {
        val target = fileFor(artifact)
        val temp = File(cacheDir, "${target.name}.tmp")
        if (temp.exists() && !temp.delete()) {
            throw SpiderLoadException("无法清理临时文件")
        }
        source.copyTo(temp, overwrite = true)
        if (target.exists()) {
            // A previous install is read-only (Android 14+ requirement). Restore
            // write access just long enough to replace it.
            target.setWritable(true)
            if (!target.delete()) {
                temp.delete()
                throw SpiderLoadException("无法覆盖旧的 spider 缓存")
            }
        }
        if (!temp.renameTo(target)) {
            temp.delete()
            throw SpiderLoadException("无法写入 spider 缓存")
        }
        makeReadOnly(target)
        writeMeta(artifact)
        return target
    }

    /**
     * Android 14 (API 34+) refuses to load a dex/jar that is still writable:
     *   "Writable dex file '...' is not allowed"
     * The artifact is fully verified before this point, so make it read-only
     * before handing it to DexClassLoader.
     */
    fun makeReadOnly(file: File) {
        if (file.exists() && file.canWrite()) {
            file.setWritable(false)
        }
    }

    fun clear() {
        cacheDir.listFiles()?.forEach { file ->
            if (file.isFile) {
                file.setWritable(true)
                if (!file.delete()) {
                    // Best effort: leave the file, never crash.
                }
            }
        }
    }

    fun md5(file: File): String {
        val digest = MessageDigest.getInstance("MD5")
        file.inputStream().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun writeMeta(artifact: SpiderArtifact) {
        val value = buildString {
            append("{\n")
            append("  \"url\": \"${escape(artifact.url)}\",\n")
            append("  \"md5\": \"${escape(artifact.md5 ?: "")}\",\n")
            append("  \"file\": \"${escape(artifact.fileName)}\"\n")
            append("}\n")
        }
        metaFile.writeText(value)
    }

    private fun escape(value: String) = value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
}
