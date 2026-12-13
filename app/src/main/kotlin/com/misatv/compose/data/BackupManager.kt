package com.misatv.compose.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v117：设置备份导出 / 导入（对齐上游备份导出 / 导入）。
 * 备份内容：订阅、直播源、收藏、历史、搜索历史、下载、站点墓碑、跳过片头、订阅地址、
 * 内容过滤密码/开关、直播 UA、悬浮指标等关键偏好。全部以本机 JSON 文件形式落地，
 * 不上传任何服务器（多端同步另由 WebDAV 页面负责）。
 */
object BackupManager {
    @Serializable
    data class BackupPayload(
        val version: Int = 1,
        val exportedAt: Long = 0L,
        val app: String = "MisaTV-Compose",
        val subscriptionUrl: String = "",
        val sitesJson: String = "[]",
        val liveSourcesJson: String = "[]",
        val favoritesJson: String = "[]",
        val historyJson: String = "[]",
        val searchHistoryJson: String = "[]",
        val downloadsJson: String = "[]",
        val deletedSiteKeysJson: String = "[]",
        val skipIntroSec: Int = 90,
        val skipOutroSec: Int = 120,
        val blockedWords: String = "",
        val contentFilterEnabled: Boolean = true,
        val filterPassword: String = "",
        // v138：内容过滤设置 JSON（带盐密码摘要 + 归一关键词），旧备份缺该字段取默认。
        val contentFilterSettingsJson: String = "",
        val liveUaGlobal: String = "",
        val liveUaRulesJson: String = "[]",
        val overlayMetrics: String = "",
        val overlayFontSize: Float = 13f,
        val incognito: Boolean = false,
        val customSubtitleApis: String = "",
        val skipSegmentsJson: String = "{}",
        val historyLimit: Int = 200,
        // v126④：订阅「链接→自定义名」LWW 映射（对齐上游 profile_name_sync.dart）。
        val profileNamesJson: String = "[]",
    )

    /** 从当前 prefs 收集备份负载。注意 sites 用 activeProfile 的当前站点。 */
    fun collect(prefs: Prefs, sitesJson: String): BackupPayload = BackupPayload(
        version = 1,
        exportedAt = System.currentTimeMillis(),
        subscriptionUrl = prefs.subscriptionUrl,
        sitesJson = sitesJson,
        liveSourcesJson = prefs.liveSourcesJson,
        favoritesJson = prefs.favoritesJson,
        historyJson = prefs.historyJson,
        searchHistoryJson = prefs.searchHistoryJson,
        downloadsJson = prefs.downloadsJson,
        deletedSiteKeysJson = prefs.deletedSiteKeysJson,
        skipIntroSec = prefs.skipIntroSec,
        skipOutroSec = prefs.skipOutroSec,
        blockedWords = prefs.blockedWords,
        contentFilterEnabled = prefs.contentFilterEnabled,
        filterPassword = prefs.filterPassword,
        contentFilterSettingsJson = prefs.contentFilterSettingsJson,
        liveUaGlobal = prefs.liveUaGlobal,
        liveUaRulesJson = prefs.liveUaRulesJson,
        overlayMetrics = prefs.overlayMetrics,
        overlayFontSize = prefs.overlayFontSize,
        incognito = prefs.incognito,
        customSubtitleApis = prefs.customSubtitleApis,
        skipSegmentsJson = prefs.skipSegmentsJson,
        historyLimit = prefs.historyLimit,
        profileNamesJson = prefs.profileNamesJson,
    )

    fun toJson(payload: BackupPayload): String = AppJson.encodeToString(BackupPayload.serializer(), payload)

    /** 解析备份 JSON，校验来源与版本。 */
    fun parse(json: String): Result<BackupPayload> = runCatching {
        val payload = AppJson.decodeFromString(BackupPayload.serializer(), json)
        require(payload.app == "MisaTV-Compose" || payload.version in 1..9) { "不是有效的 MisaTV 备份" }
        payload
    }

    /** 把任意 JSON 写进 Downloads（自定义文件名前缀），返回展示用路径。 */
    fun exportJsonToDownloads(context: Context, json: String, prefix: String): String? {
      return try {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val fileName = "$prefix-$stamp.json"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/json")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) } ?: return null
            "Download/$fileName"
        } else {
            @Suppress("DEPRECATION")
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, fileName)
            file.writeText(json, Charsets.UTF_8)
            file.absolutePath
        }
      } catch (_: Throwable) {
        null
      }
    }

    /** 把备份写进 Downloads，返回展示用路径（失败返回 null）。 */
    fun exportToDownloads(context: Context, json: String): String? {
      return try {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val fileName = "MisaTV-备份-$stamp.json"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/json")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) } ?: return null
            "Download/$fileName"
        } else {
            @Suppress("DEPRECATION")
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, fileName)
            file.writeText(json, Charsets.UTF_8)
            file.absolutePath
        }
      } catch (_: Throwable) {
        null
      }
    }

    /** 从 Downloads 读取最新一份备份 JSON（供导入预览，展示用）。 */
    fun latestBackupText(context: Context): String? {
      return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val projection = arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME)
            val cursor = context.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection, null, null,
                "${MediaStore.Downloads.DATE_ADDED} DESC"
            ) ?: return null
            cursor.use {
                while (it.moveToNext()) {
                    val name = it.getString(it.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME))
                    if (name.startsWith("MisaTV-备份-") && name.endsWith(".json")) {
                        val id = it.getLong(it.getColumnIndexOrThrow(MediaStore.Downloads._ID))
                        val uri = android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                        return context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { r -> r.readText() }
                    }
                }
            }
            null
        } else {
            @Suppress("DEPRECATION")
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            dir.listFiles { f -> f.name.startsWith("MisaTV-备份-") && f.name.endsWith(".json") }
                ?.maxByOrNull { it.lastModified() }?.readText(Charsets.UTF_8)
        }
      } catch (_: Throwable) {
        null
      }
    }
}
