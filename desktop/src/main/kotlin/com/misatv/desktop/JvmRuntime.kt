package com.misatv.desktop

import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * 桌面 JVM 蜘蛛运行时：把内置的上游 JVM 桥 jar 释放到用户目录，定位 JRE（必须 17），
 * 构造 SpiderHost 启动所需的 classpath。对齐上游 lib/services/jvm/jvm_runtime.dart。
 */
object JvmRuntime {
    // 内置 shim jar（打包在 resources/jvm/shims/），需释放到可写目录。
    private val SHIM_JARS = listOf(
        "stubs.jar",
        "spider-host.jar",
        "shell-shim.jar",
        "native-bridge.jar",
        "aowu-shim.jar",
        "prefs-shim.jar",
        "okhttp4-compat.jar",
        "proxy-bridge.jar",
        "bigstr-repair.jar",
        "go-proxy-shim.jar",
    )

    // unidbg 0.9.9 运行期（对齐上游 arm_bridge_runtime.dart 的 _jarPaths，共 18 个，约 39MB）。
    // 用于首次解包加固壳 ARM .so：native-bridge.jar 仿真执行 + ASM 改写 DexNative。
    private val NATIVE_JARS = listOf(
        "unidbg-android-0.9.9.jar", "unidbg-api-0.9.9.jar",
        "unidbg-unicorn2-0.9.9.jar", "unidbg-dynarmic-0.9.9.jar",
        "unicorn-1.0.15.jar", "capstone-3.1.8.jar", "keystone-0.9.7.jar",
        "demumble-1.0.4.jar", "commons-codec-1.21.0.jar",
        "commons-collections4-4.5.0.jar", "commons-io-2.21.0.jar",
        "fastjson-1.2.83.jar", "apk-parser-2.6.10.jar", "jna-5.10.0.jar",
        "native-lib-loader-2.3.5.jar", "asm-9.7.jar",
        "slf4j-api-2.0.16.jar", "slf4j-simple-2.0.16.jar",
    )

    @Volatile
    private var prepared = false

    /**
     * JDK 17 下 unidbg 要通过反射访问 java.base 内部类（JarURLConnection$JarURLInputStream 等）。
     * 缺 `--add-opens=java.base/sun.net.www.protocol.jar` 时加固壳解包会在 Init.init 抛
     * InaccessibleObjectException，JVM 直接退出（v12 的“加载失败”根因之一）。
     * 这组参数与上游 jar_spider.dart 的 _runHold/_runServe 完全一致。
     */
    private val OPEN_PACKAGES = listOf(
        "java.base/java.lang",
        "java.base/java.lang.reflect",
        "java.base/java.lang.invoke",
        "java.base/java.util",
        "java.base/java.util.concurrent",
        "java.base/java.io",
        "java.base/java.net",
        "java.base/java.nio",
        "java.base/java.security",
        "java.base/java.text",
        "java.base/sun.net.www.protocol.jar",
    )

    /** SpiderHost / --hold 共用的 JDK 17 兼容参数。 */
    fun jvmCommonArgs(): List<String> = listOf(
        "-noverify",
        "-Xms16m",
        "-XX:MaxMetaspaceSize=256m",
        "-XX:+UseSerialGC",
        "-XX:TieredStopAtLevel=1",
        "-Djava.security.manager=allow",
        "-Dfile.encoding=UTF-8",
        "-Dsun.stdout.encoding=UTF-8",
        "-Dsun.stderr.encoding=UTF-8",
    ) + OPEN_PACKAGES.map { "--add-opens=$it=ALL-UNNAMED" }

    /**
     * 加固壳原生桥参数。首次调用时 SpiderHost 会用 native-bridge.jar + unidbg 执行
     * 壳内 ARM .so，把加密 payload 解到 native/runtime_dex/，并把改写后的 DexNative
     * 放进 spider_cache/payloads 目录的 .patched 产物（由 SpiderHost 自己加到 spider jar 前面）。
     */
    fun nativeProps(javaExe: String, scanDialogs: Boolean = false): List<String> {
        val cache = DesktopPaths.spiderCacheDir()
        val patch = DesktopPaths.payloadsDir()
        val native = DesktopPaths.nativeDir()
        val runtimeDex = File(native, "runtime_dex").apply { mkdirs() }
        val d2j = File(DesktopPaths.root(), "d2j")
        val d2jCp = d2j.listFiles { _, n -> n.endsWith(".jar") }
            ?.sortedBy { it.name }?.joinToString(File.pathSeparator) { it.absolutePath } ?: ""
        return listOf(
            "-Dtvbox.native.backend=dynarmic",
            "-Dtvbox.native.work=${cache.absolutePath}",
            "-Dtvbox.native.patch=${patch.absolutePath}",
            "-Dtvbox.d2j.java=$javaExe",
            "-Dtvbox.d2j.cp=$d2jCp",
            "-Dtvbox.d2j.cache=${runtimeDex.absolutePath}",
            "-Dtvbox.spiderCacheDir=${cache.absolutePath}",
            "-Dmisatv.spider.playbackScanDialogs=$scanDialogs",
            "-Djna.nosys=true",
        )
    }

    /** 把内置 jar 释放到 data/shims/。用大小+存在性判断，避免每次启动重复写。 */
    fun prepareShims(): Result<File> = runCatching {
        val out = DesktopPaths.shimsDir()
        val classLoader = JvmRuntime::class.java.classLoader
        for (name in SHIM_JARS) {
            val target = File(out, name)
            val stream = classLoader.getResourceAsStream("jvm/shims/$name")
                ?: throw IllegalStateException("内置资源缺失: jvm/shims/$name")
            val bytes = stream.use { it.readBytes() }
            // 大小不一致才重写（上游 jar 有版本号，内容变了大小通常也变）。
            if (!target.exists() || target.length() != bytes.size.toLong()) {
                FileOutputStream(target).use { it.write(bytes) }
            }
        }
        prepared = true
        DesktopLog.log("JvmRuntime", "shims 就绪: ${out.absolutePath} (${SHIM_JARS.size} jars)")
        out
    }

    /** 把内置 unidbg 运行期释放到 data/native/（首次约 39MB，之后按大小跳过）。 */
    fun prepareNative(): Result<File> = runCatching {
        val out = DesktopPaths.nativeDir()
        val cl = JvmRuntime::class.java.classLoader
        var written = 0
        for (name in NATIVE_JARS) {
            val target = File(out, name)
            val stream = cl.getResourceAsStream("jvm/native/$name")
                ?: throw IllegalStateException("内置资源缺失: jvm/native/$name")
            val bytes = stream.use { it.readBytes() }
            if (!target.exists() || target.length() != bytes.size.toLong()) {
                FileOutputStream(target).use { it.write(bytes) }
                written++
            }
        }
        DesktopLog.log("JvmRuntime", "unidbg 就绪: ${out.absolutePath} (${NATIVE_JARS.size} jars, 新写 $written)")
        out
    }

    /**
     * 定位 java 可执行文件。优先级：
     * 1) 程序自带 jre/bin/java.exe（CI 下载的完整 Temurin JRE 17，含 java.exe 与全部模块，
     *    供 SpiderHost 独立 JVM 进程使用；Compose 自带的 runtime 是 jlink 精简版，只有 java.dll
     *    没有 java.exe 启动器，不能直接拿来起子进程）
     * 2) 程序自带 runtime/bin/java.exe（某些打包形态下 jlink 会带 launcher）
     * 3) JAVA_HOME/bin/java
     * 4) 系统 PATH 里的 java（仅当版本 >= 17）
     */
    fun findJava(): Result<String> = runCatching {
        val candidates = mutableListOf<String>()
        val base = System.getProperty("user.dir")
        // 完整 JRE（CI 打包进便携包 app/jre/），这是 SpiderHost 的首选运行时。
        val fullJre = File(base, "jre/bin/java.exe")
        if (fullJre.exists()) candidates += fullJre.absolutePath
        val bundled = File(base, "runtime/bin/java.exe")
        if (bundled.exists()) candidates += bundled.absolutePath
        System.getenv("JAVA_HOME")?.let { candidates += File(it, "bin/java.exe").absolutePath }
        candidates += "java"

        var lastError: String? = null
        for (exe in candidates) {
            try {
                val pb = ProcessBuilder(exe, "-version")
                pb.redirectErrorStream(true)
                val p = pb.start()
                val out = p.inputStream.bufferedReader().readText()
                p.waitFor()
                if (majorVersion(out) >= 17) {
                    DesktopLog.log("JvmRuntime", "使用 JRE: $exe")
                    return@runCatching exe
                } else {
                    lastError = "版本不足 17: $exe"
                }
            } catch (e: Throwable) {
                lastError = "${e.message} @ $exe"
            }
        }
        throw IllegalStateException("未找到 Java 17+（$lastError）。请安装 JDK 17 或设置 JAVA_HOME。")
    }

    private fun majorVersion(versionOutput: String): Int {
        val regex = Regex("""version\s+"?(\d+)(?:\.(\d+))?""")
        val m = regex.find(versionOutput) ?: return 0
        val first = m.groupValues[1].toIntOrNull() ?: return 0
        // Java 8 输出 "1.8"，Java 9+ 直接是主版本号。
        return if (first == 1) (m.groupValues[2].toIntOrNull() ?: 0) else first
    }

    /**
     * 构造 SpiderHost 的 classpath：shims 全部 jar + SpiderHost 依赖的 maven 库。
     * maven 库同样从 resources/jvm/maven/ 释放（若不存在则用系统已装的兜底）。
     */
    fun buildClassPath(shimsDir: File): String {
        val parts = mutableListOf<String>()
        // ★ v13：绝不能把 shell-shim.jar 放进 SpiderHost 的 classpath。
        // shell-shim 是无真实实现的“纯 Java 影子 DexNative”，只在有
        // -Dtvbox.shellShimClasses=<解包 payload> 时才能工作；常驻桥没有这个属性，
        // 它会抢在 native-bridge 改写产物之前被加载，getSpider 恒返回 null →
        // Guard.init(Context,String) 首个调用就 NPE（v12 首页“加载失败”的直接原因）。
        // 去掉它后 SpiderHost 会把改写产物目录放到 spider jar 最前面，走原生解包路径，
        // 实测豆瓣 homeContent 4.1s 返回真实数据。
        shimsDir.listFiles { _, n -> n.endsWith(".jar") && n != "shell-shim.jar" }
            ?.forEach { parts += it.absolutePath }
        // unidbg 运行期（解包加固壳用）
        val nativeDir = DesktopPaths.nativeDir()
        nativeDir.listFiles { _, n -> n.endsWith(".jar") }?.forEach { parts += it.absolutePath }
        // SpiderHost 依赖：gson / json / okhttp / okio / jsoup / slf4j / bcprov / sqlite
        val mavenDir = File(DesktopPaths.root(), "maven")
        val released = releaseMavenJars(mavenDir)
        parts += released
        return parts.joinToString(File.pathSeparator)
    }

    private fun releaseMavenJars(outDir: File): List<String> {
        outDir.mkdirs()
        val names = listOf(
            "gson-2.10.1.jar", "json-20180813.jar", "okhttp-3.14.9.jar",
            "okio-1.17.5.jar", "jsoup-1.17.2.jar", "slf4j-api-2.0.16.jar",
            "slf4j-simple-2.0.16.jar", "bcprov-jdk18on-1.78.1.jar",
            "sqlite-jdbc-3.46.1.0.jar",
        )
        val cl = JvmRuntime::class.java.classLoader
        val result = mutableListOf<String>()
        for (name in names) {
            val target = File(outDir, name)
            val stream = cl.getResourceAsStream("jvm/maven/$name") ?: continue
            val bytes = stream.use { it.readBytes() }
            if (!target.exists() || target.length() != bytes.size.toLong()) {
                FileOutputStream(target).use { it.write(bytes) }
            }
            result += target.absolutePath
        }
        return result
    }
}
