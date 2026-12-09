package com.misatv.compose.spider

import java.io.File
import java.util.zip.ZipFile

/** Cheap check for a class descriptor inside a jar's dex, used to detect hardened shells. */
internal object ZipFileProbe {
    fun hasClass(jar: File, className: String): Boolean {
        val descriptor = className.replace('.', '/')
        val needle = "L$descriptor;".toByteArray(Charsets.US_ASCII)
        try {
            ZipFile(jar).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (!entry.name.endsWith(".dex")) continue
                    val bytes = zip.getInputStream(entry).use { it.readBytes() }
                    if (contains(bytes, needle)) return true
                }
            }
        } catch (_: Throwable) {
        }
        return false
    }

    private fun contains(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty() || needle.size > haystack.size) return false
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }
}
