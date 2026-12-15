package com.misatv.desktop

import java.io.File

/**
 * 桌面版应用数据目录，对齐上游 core/platform/portable_app_data.dart。
 * 优先用程序目录下的 data/（便携模式），不可写时回退到 user.home/.misatv-desktop。
 */
object DesktopPaths {
    @Volatile
    private var rootDir: File? = null

    fun root(): File {
        rootDir?.let { return it }
        val portable = File(System.getProperty("user.dir"), "data")
        val usable = try {
            portable.mkdirs()
            val probe = File(portable, ".write_test")
            probe.writeText("ok")
            probe.delete()
            portable
        } catch (_: Throwable) {
            File(System.getProperty("user.home"), ".misatv-desktop")
        }
        usable.mkdirs()
        rootDir = usable
        return usable
    }

    fun shimsDir(): File = File(root(), "shims").apply { mkdirs() }
    fun spiderCacheDir(): File = File(root(), "spider_cache").apply { mkdirs() }
    fun logsDir(): File = File(root(), "logs").apply { mkdirs() }
    fun payloadsDir(): File = File(spiderCacheDir(), "payloads").apply { mkdirs() }
    /** unidbg 运行期目录（对应上游 <data>/jvm/native/unidbg-0.9.9） */
    fun nativeDir(): File = File(root(), "native").apply { mkdirs() }
    /** 站点 JAR 缓存目录（上游 <cache>/jars/） */
    fun jarsDir(): File = File(spiderCacheDir(), "jars").apply { mkdirs() }

    fun configFile(): File = File(root(), "config.json")
    fun subscriptionFile(): File = File(root(), "subscription.json")
}
