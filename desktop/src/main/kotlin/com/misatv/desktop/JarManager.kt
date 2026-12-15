package com.misatv.desktop

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * 站点 JAR 下载 + dex2jar 转换 + 缓存管理，对齐上游 lib/services/jar_spider.dart。
 *
 * 订阅的 spider 字段 / 站点 jar 字段形如 `https://...jpg;md5;abc123`：
 *   · 取 `;` 前的 URL 下载原始包到 <cache>/jars/<key>.jar
 *   · key 优先用声明的 md5，否则用 URL 的 md5（32 位）
 *   · 若原始包含 classes.dex，用 dex2jar 2.4 转成 class（JVM 才能加载）
 *   · dex2jar 只产 class，需把原包的 assets/、*.so、*.guard 合并回产物
 *   · 转换产物缓存到 <cache>/converted/<key>.jar，避免每次启动重转
 * 最终返回所有可用 jar 的绝对路径，拼进 SpiderHost --serve。
 */
object JarManager {
    private const val CONVERTED_REV = 3 // 转换产物版本，算法变更时 +1 触发重转
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true).build()

    private data class JarSpec(val url: String, val md5: String, val key: String)

    /** 从 `url;md5;hash` 解析出 URL / md5 / 缓存 key。 */
    private fun parseSpec(raw: String): JarSpec? {
        val spec = raw.trim()
        if (spec.isEmpty()) return null
        val parts = spec.split(';')
        val url = parts.first().trim()
        if (!url.startsWith("http", ignoreCase = true)) return null
        var md5 = ""
        for (i in 1 until parts.size - 1) {
            if (parts[i].trim().equals("md5", ignoreCase = true)) {
                md5 = parts[i + 1].trim().lowercase()
            }
        }
        val key = md5.ifEmpty { md5Hex(url) }
        return JarSpec(url, md5, key)
    }

    /** 收集订阅里引用到的所有 jar spec（全局 spider + 各站点 jar，去重）。 */
    private fun collectSpecs(sites: List<Site>, globalSpider: String): List<JarSpec> {
        val map = LinkedHashMap<String, JarSpec>()
        fun add(raw: String) {
            parseSpec(raw)?.let { map.putIfAbsent(it.key, it) }
        }
        add(globalSpider)
        for (s in sites) add(if (s.jar.isNotBlank()) s.jar else globalSpider)
        return map.values.toList()
    }

    /**
     * 准备所有 jar，返回绝对路径字符串（分号分隔，SpiderHost --serve 格式）。
     * [onProgress] 用于 UI 显示"正在下载/转换 x/n"。
     */
    fun prepareJarList(
        sites: List<Site>,
        globalSpider: String,
        onProgress: (String) -> Unit = {},
    ): Result<String> = runCatching {
        val specs = collectSpecs(sites, globalSpider)
        if (specs.isEmpty()) {
            DesktopLog.log("JarManager", "订阅未声明任何 jar，走空列表")
            return@runCatching ""
        }
        val java = JvmRuntime.findJava().getOrThrow()
        val d2jCp = prepareD2j().getOrThrow()
        val paths = mutableListOf<String>()
        specs.forEachIndexed { idx, spec ->
            onProgress("准备 JAR ${idx + 1}/${specs.size}: ${spec.key.take(8)}")
            val jar = prepareOne(spec, java, d2jCp).getOrThrow()
            if (jar != null) paths += jar.absolutePath
        }
        DesktopLog.log("JarManager", "JAR 就绪 ${paths.size}/${specs.size}")
        paths.joinToString(";")
    }

    /** 单个 jar：下载原始包 → 判定是否需转换 → 返回可用文件。 */
    private fun prepareOne(spec: JarSpec, java: String, d2jCp: String): Result<File?> = runCatching {
        val jarsDir = DesktopPaths.jarsDir()
        val convertedDir = File(DesktopPaths.spiderCacheDir(), "converted").apply { mkdirs() }
        val raw = File(jarsDir, "${spec.key}.jar")
        // 1) 下载原始包
        if (!raw.exists() || raw.length() < 512 || !looksLikeSpiderJar(raw)) {
            onDownload(spec.url, raw)
            if (!looksLikeSpiderJar(raw)) {
                throw IllegalStateException("下载内容不是有效蜘蛛 JAR: ${spec.url.take(80)}")
            }
        }
        // 2) 不需要 dex 转换（已是 class jar）直接用
        val names = zipNames(raw)
        if (!names.any { it.lowercase().endsWith(".dex") }) {
            DesktopLog.log("JarManager", "${spec.key.take(8)} 已是 class jar，直接用")
            return@runCatching raw
        }
        // 3) 转换产物缓存命中
        val target = File(convertedDir, "${spec.key}.v$CONVERTED_REV.jar")
        val needsAssets = names.any {
            val l = it.lowercase()
            l.endsWith(".so") || l.endsWith(".guard") || (l.startsWith("assets/") && l.endsWith(".bin"))
        }
        if (target.exists() && target.length() > 1024) {
            if (!needsAssets || zipNames(target).any { it.startsWith("assets/") }) {
                DesktopLog.log("JarManager", "${spec.key.take(8)} 转换缓存命中")
                return@runCatching target
            }
            target.delete()
        }
        // 4) dex2jar 转换
        DesktopLog.log("JarManager", "${spec.key.take(8)} 开始 dex2jar 转换（较慢）…")
        val part = File(convertedDir, "${spec.key}.part.jar")
        if (part.exists()) part.delete()
        val cmd = listOf(
            java, "-Xmx512m", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1",
            "-Dfile.encoding=UTF-8", "-cp", d2jCp,
            "com.googlecode.dex2jar.tools.Dex2jarCmd",
            raw.absolutePath, "-o", part.absolutePath, "--force",
        )
        val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val out = proc.inputStream.bufferedReader().readText()
        val code = proc.waitFor()
        if (code != 0 || !part.exists() || part.length() < 512) {
            val tail = out.trim().lines().lastOrNull { it.isNotBlank() } ?: "dex2jar 失败"
            part.delete()
            throw IllegalStateException("dex2jar 转换失败: ${tail.take(120)}")
        }
        // 5) DexJarRepair：修 dex2jar 的 super 自递归 invokespecial 误译（加固壳必需，对齐上游）
        var product = part
        val repaired = repairClasses(raw, part, java, d2jCp)
        if (repaired != null) product = repaired
        // 6) 合并 assets / .so / .guard（加固壳读 .so 必需）
        mergeAssets(raw, product)
        if (target.exists()) target.delete()
        product.renameTo(target)
        // 清理中间产物
        if (product != part && product.name != target.name) product.delete()
        part.delete()
        DesktopLog.log("JarManager", "${spec.key.take(8)} 转换完成 → ${target.length()} bytes")
        target
    }

    /** 用 native-bridge.jar 的 DexJarRepair 修 dex2jar 误译，失败则保留原产物。 */
    private fun repairClasses(raw: File, part: File, java: String, d2jCp: String): File? {
        val bridge = File(DesktopPaths.shimsDir(), "native-bridge.jar")
        if (!bridge.exists()) return null
        val work = File(part.absolutePath + ".fixed.jar")
        return try {
            val cmd = listOf(
                java, "-Xmx512m", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1",
                "-Dfile.encoding=UTF-8", "-cp", "${bridge.absolutePath};$d2jCp",
                "com.winbox.nativebridge.DexJarRepair",
                raw.absolutePath, work.absolutePath, java, d2jCp,
            )
            val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
            proc.inputStream.bufferedReader().readText()
            val code = proc.waitFor()
            if (code == 0 && work.exists() && work.length() > 1024 &&
                zipNames(work).any { it.endsWith(".class") }) work else { work.delete(); null }
        } catch (e: Throwable) {
            DesktopLog.warn("JarManager", "DexJarRepair 跳过: ${e.message}")
            work.delete(); null
        }
    }

    private fun onDownload(url: String, target: File) {
        DesktopLog.log("JarManager", "下载 JAR: ${url.take(100)}")
        val req = Request.Builder().url(url).header("User-Agent", "MisaTV/1.0").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("JAR 下载 HTTP ${resp.code}")
            val body = resp.body ?: throw IllegalStateException("JAR 下载空响应")
            val tmp = File(target.absolutePath + ".part")
            body.byteStream().use { input ->
                FileOutputStream(tmp).use { output -> input.copyTo(output, 64 * 1024) }
            }
            if (tmp.length() < 512) { tmp.delete(); throw IllegalStateException("JAR 过小") }
            if (target.exists()) target.delete()
            tmp.renameTo(target)
        }
    }

    /** 释放 dex2jar 工具链到 data/d2j/，返回分号分隔的 classpath。 */
    private fun prepareD2j(): Result<String> = runCatching {
        val out = File(DesktopPaths.root(), "d2j").apply { mkdirs() }
        val cl = JarManager::class.java.classLoader
        // 从资源目录列出所有 d2j jar（用已知清单，resources 无目录列举 API）
        val names = D2J_JARS
        val parts = mutableListOf<String>()
        for (name in names) {
            val target = File(out, name)
            val stream = cl.getResourceAsStream("jvm/d2j/$name")
                ?: throw IllegalStateException("内置资源缺失: jvm/d2j/$name")
            val bytes = stream.use { it.readBytes() }
            if (!target.exists() || target.length() != bytes.size.toLong()) {
                FileOutputStream(target).use { it.write(bytes) }
            }
            parts += target.absolutePath
        }
        parts.joinToString(";")
    }

    private fun looksLikeSpiderJar(file: File): Boolean {
        return try {
            zipNames(file).any {
                val n = it.lowercase()
                n.endsWith(".class") || n.endsWith(".dex") || n.endsWith(".so") ||
                    n.endsWith(".guard") || n.startsWith("assets/")
            }
        } catch (_: Throwable) { false }
    }

    private fun zipNames(file: File): List<String> {
        val result = mutableListOf<String>()
        ZipFile(file).use { zf ->
            val entries = zf.entries()
            while (entries.hasMoreElements()) {
                val e = entries.nextElement() as ZipEntry
                if (!e.isDirectory) result += e.name
            }
        }
        return result
    }

    /** 把原包的 assets/、*.so、*.guard、assets/*.bin 合并进 dex2jar 产物。 */
    private fun mergeAssets(raw: File, jar: File) {
        try {
            val existing = zipNames(jar).toHashSet()
            val out = File(jar.absolutePath + ".merged")
            FileOutputStream(out).use { fos ->
                java.util.zip.ZipOutputStream(fos).use { zos ->
                    // 先写产物全部条目
                    ZipFile(jar).use { zf ->
                        val en = zf.entries()
                        while (en.hasMoreElements()) {
                            val e = en.nextElement() as ZipEntry
                            if (e.isDirectory) continue
                            zos.putNextEntry(ZipEntry(e.name))
                            zf.getInputStream(e).use { it.copyTo(zos) }
                            zos.closeEntry()
                        }
                    }
                    // 再补原包资源
                    var added = 0
                    ZipFile(raw).use { zf ->
                        val en = zf.entries()
                        while (en.hasMoreElements()) {
                            val e = en.nextElement() as ZipEntry
                            if (e.isDirectory) continue
                            val name = e.name
                            val l = name.lowercase()
                            val keep = name.startsWith("assets/") || l.endsWith(".so") || l.endsWith(".guard")
                            if (!keep || existing.contains(name)) continue
                            zos.putNextEntry(ZipEntry(name))
                            zf.getInputStream(e).use { it.copyTo(zos) }
                            zos.closeEntry()
                            added++
                        }
                    }
                }
            }
            if (out.length() > 1024 && jar.delete()) out.renameTo(jar)
            else out.delete()
        } catch (e: Throwable) {
            DesktopLog.warn("JarManager", "assets 合并失败（保留原产物）: ${e.message}")
        }
    }

    private fun md5Hex(s: String): String {
        val md5 = MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8))
        return md5.joinToString("") { "%02x".format(it) }
    }

    private val D2J_JARS = listOf(
        "dex-tools-v2.4.jar", "d2j-base-cmd-v2.4.jar", "d2j-jasmin-v2.4.jar",
        "d2j-smali-v2.4.jar", "dex-ir-v2.4.jar", "dex-reader-api-v2.4.jar",
        "dex-reader-v2.4.jar", "dex-translator-v2.4.jar", "dex-writer-v2.4.jar",
        "dx-30.0.2.jar", "asm-9.5.jar", "asm-analysis-9.5.jar",
        "asm-commons-9.5.jar", "asm-tree-9.5.jar", "asm-util-9.5.jar",
        "antlr-3.5.2.jar", "antlr-runtime-3.5.2.jar", "antlr4-4.9.3.jar",
        "antlr4-runtime-4.9.3.jar", "ST4-4.3.1.jar", "icu4j-69.1.jar",
        "javax.json-1.0.4.jar", "org.abego.treelayout.core-1.0.3.jar",
    )
}
