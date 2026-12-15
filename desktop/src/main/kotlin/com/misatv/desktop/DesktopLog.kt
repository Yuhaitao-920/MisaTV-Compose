package com.misatv.desktop

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 桌面版按天日志，对齐 Android RuntimeLog，写到 data/logs/log-yyyy-MM-dd.txt。 */
object DesktopLog {
    private val lock = Any()
    private val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault())

    fun log(tag: String, message: String) = write("INFO", tag, message)
    fun warn(tag: String, message: String) = write("WARN", tag, message)
    fun error(tag: String, message: String) = write("ERROR", tag, message)

    private fun write(level: String, tag: String, message: String) {
        try {
            synchronized(lock) {
                val day = dayFormat.format(Date())
                val file = java.io.File(DesktopPaths.logsDir(), "log-$day.txt")
                val line = "${timeFormat.format(Date())} [$level] [$tag] $message"
                file.appendText(line + System.lineSeparator())
                // 同时输出到 stderr，便于云端/命令行诊断；stdout 保留给 JVM 桥信封。
                System.err.println(line)
            }
        } catch (_: Throwable) {
            // 日志失败绝不影响主流程
        }
    }
}
