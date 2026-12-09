package com.misatv.compose.spider

import dalvik.system.DexClassLoader
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * WexGuard-style hardened jars read their payload via
 * `Init.classLoader().getResourceAsStream("assets/wexguard_v8.so")` and
 * `getSystemResourceAsStream("assets/xxx.guard")`. Android's BaseDexClassLoader
 * does not reliably expose non-dex resources inside a jar across versions, so we
 * override resource lookups to read entries straight from the zip. This mirrors
 * MisaTV upstream's SpiderDexClassLoader.
 */
internal class ShellSpiderClassLoader(
    dexPath: String,
    optimizedDirectory: String?,
    librarySearchPath: String?,
    parent: ClassLoader?,
    private val jars: List<File>,
) : DexClassLoader(dexPath, optimizedDirectory, librarySearchPath, parent) {

    private fun jarEntryUrl(name: String): java.net.URL? {
        val key = name.removePrefix("/")
        for (jar in jars) {
            try {
                ZipFile(jar).use { zip ->
                    if (zip.getEntry(key) == null) return@use
                    return java.net.URL("jar:" + jar.toURI().toURL().toExternalForm() + "!/" + key)
                }
            } catch (_: Throwable) {
                // Try next jar.
            }
        }
        return null
    }

    override fun getResourceAsStream(name: String?): InputStream? {
        if (name.isNullOrEmpty()) return null
        val key = name.removePrefix("/")
        for (jar in jars) {
            try {
                ZipFile(jar).use { zip ->
                    val entry = zip.getEntry(key) ?: return@use
                    val bytes = zip.getInputStream(entry).use { it.readBytes() }
                    return ByteArrayInputStream(bytes)
                }
            } catch (_: Throwable) {
                // Try next jar.
            }
        }
        return super.getResourceAsStream(name)
    }

    override fun findResource(name: String?): java.net.URL? {
        if (name.isNullOrEmpty()) return super.findResource(name)
        return jarEntryUrl(name) ?: super.findResource(name)
    }

    override fun getResource(name: String?): java.net.URL? {
        if (name.isNullOrEmpty()) return super.getResource(name)
        return jarEntryUrl(name) ?: super.getResource(name)
    }

    override fun getResources(name: String?): java.util.Enumeration<java.net.URL> {
        if (name.isNullOrEmpty()) return super.getResources(name)
        val url = jarEntryUrl(name)
        if (url == null) return super.getResources(name)
        return java.util.Collections.enumeration(listOf(url) + super.getResources(name).toList())
    }
}

/** Extract the jar assets directory into a private dir as a native-side fallback. */
internal fun extractShellAssets(jar: File, outDir: File, makeReadOnly: (File) -> Boolean) {
    try {
        outDir.mkdirs()
        ZipFile(jar).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val name = entry.name
                if (entry.isDirectory || !name.startsWith("assets/")) continue
                val target = File(outDir, name.removePrefix("assets/"))
                if (!target.canonicalPath.startsWith(outDir.canonicalPath + File.separator)) continue
                if (target.exists() && target.length() == entry.size) continue
                target.parentFile?.mkdirs()
                zip.getInputStream(entry).use { input ->
                    FileOutputStream(target).use { out -> input.copyTo(out) }
                }
                if (name.endsWith(".so")) {
                    makeReadOnly(target)
                    val leaf = target.name
                    if (!leaf.startsWith("lib")) {
                        val alias = File(target.parentFile, "lib$leaf")
                        if (!alias.exists()) {
                            target.copyTo(alias, overwrite = true)
                            makeReadOnly(alias)
                        }
                    }
                }
            }
        }
    } catch (_: Throwable) {
        // Plain jar / non-zip: no assets is normal.
    }
}
