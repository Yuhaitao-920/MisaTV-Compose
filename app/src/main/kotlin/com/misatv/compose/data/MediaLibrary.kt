package com.misatv.compose.data

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * v118：本地媒体库数据层（对齐上游 media_library_page.dart / media_server_service.dart /
 * local_media_service.dart）。上游服务端模块未随快照提供，这里按 Emby/Jellyfin 通用 REST API
 * 实现：X-Emby-Token 认证、Views 列库、Items 浏览/搜索、剧集分集、Static=true 原画直链、
 * 海报 Images/Primary。本地视频走 Android MediaStore（READ_MEDIA_VIDEO），content:// 直链播放。
 * 所有网络/扫描在 IO 线程，结果以 Result 返回，不抛到 UI。
 */
object MediaLibrary {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    @Serializable
    data class Server(
        val id: String = "",
        val kind: String = "jellyfin", // jellyfin / emby
        val name: String = "",
        val baseUrl: String = "",
        val apiKey: String = "",
        val userId: String = "",
        val userName: String = "",
    )

    data class Library(val id: String, val name: String, val collectionType: String = "")

    data class Item(
        val id: String,
        val name: String,
        val kind: String = "",
        val year: Int = 0,
        val overview: String = "",
        val imageTag: String = "",
        val seriesId: String = "",
        val seriesName: String = "",
        val seasonNumber: Int = 0,
        val episodeNumber: Int = 0,
        val runTimeMs: Long = 0L,
        val positionMs: Long = 0L,
        val played: Boolean = false,
    ) {
        val isSeries: Boolean get() = kind.equals("Series", true)
        val isPlayable: Boolean get() = !isSeries && id.isNotBlank()
        val subtitle: String get() = buildString {
            if (seasonNumber > 0 || episodeNumber > 0) append("S$seasonNumber E$episodeNumber")
            if (year > 0) { if (isNotBlank()) append(" · "); append(year) }
        }
    }

    data class LocalFile(
        val uri: String,
        val name: String,
        val size: Long = 0L,
        val modifiedMs: Long = 0L,
        val folder: String = "",
    )

    private fun str(e: JsonElement?, default: String = ""): String =
        (e as? JsonPrimitive)?.contentOrNull ?: default
    private fun num(e: JsonElement?, default: Long = 0L): Long =
        (e as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: default
    private fun bool(e: JsonElement?): Boolean = e is JsonPrimitive &&
        (e.contentOrNull?.equals("true", true) == true)

    private fun obj(e: JsonElement?): JsonObject? = e as? JsonObject
    private fun arr(e: JsonElement?): List<JsonElement> =
        (e as? kotlinx.serialization.json.JsonArray)?.toList().orEmpty()

    private fun normalize(base: String): String = base.trim().trimEnd('/')

    private fun getJson(url: String, apiKey: String): JsonObject = run {
        val req = Request.Builder()
            .url(url)
            .header("X-Emby-Token", apiKey)
            .header("Accept", "application/json")
            .get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) return@run JsonObject(emptyMap())
            json.parseToJsonElement(body) as? JsonObject ?: JsonObject(emptyMap())
        }
    }

    private fun userId(server: Server): String {
        if (server.userId.isNotBlank()) return server.userId
        // 未填 userId：查第一个可见用户（Jellyfin/Emby 通用）。
        val root = getJson("${normalize(server.baseUrl)}/Users/Query?Limit=10", server.apiKey)
        val users = arr(root["Items"]).ifEmpty { arr(root["users"]) }
        return users.firstOrNull()?.let { str(obj(it)?.get("Id")) }.orEmpty()
    }

    /** 校验服务器连接：能取到用户列表或系统信息即视为成功。 */
    suspend fun check(server: Server): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val root = getJson("${normalize(server.baseUrl)}/System/Info", server.apiKey)
            val name = str(root["ServerName"]).ifBlank { str(root["serverName"]) }
            name.ifBlank { "连接成功" }
        }
    }

    /** 列出媒体库（CollectionFolder / View）。 */
    suspend fun libraries(server: Server): Result<List<Library>> = withContext(Dispatchers.IO) {
        runCatching {
            val uid = userId(server)
            val root = getJson("${normalize(server.baseUrl)}/Users/$uid/Views", server.apiKey)
            arr(root["Items"]).mapNotNull { el ->
                val o = obj(el) ?: return@mapNotNull null
                val id = str(o["Id"])
                if (id.isBlank()) null else Library(
                    id = id,
                    name = str(o["Name"], "未命名"),
                    collectionType = str(o["CollectionType"]),
                )
            }
        }
    }

    /** 浏览目录 / 搜索。search 非空时按 searchTerm 全库搜索。 */
    suspend fun items(server: Server, parentId: String, search: String = ""): Result<List<Item>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val uid = userId(server)
                val base = normalize(server.baseUrl)
                val url = if (search.isNotBlank()) {
                    val q = java.net.URLEncoder.encode(search, "UTF-8")
                    "$base/Users/$uid/Items?searchTerm=$q&Limit=200&Recursive=true"
                } else {
                    "$base/Users/$uid/Items?ParentId=$parentId&Limit=300"
                }
                val root = getJson(url, server.apiKey)
                arr(root["Items"]).mapNotNull { el -> parseItem(el) }
            }
        }

    /** 取剧集的所有分集。 */
    suspend fun episodes(server: Server, seriesId: String): Result<List<Item>> = withContext(Dispatchers.IO) {
        runCatching {
            val uid = userId(server)
            val url = "${normalize(server.baseUrl)}/Users/$uid/Items?ParentId=$seriesId" +
                "&IncludeItemTypes=Episode&Limit=500&SortBy=SortName"
            val root = getJson(url, server.apiKey)
            arr(root["Items"]).mapNotNull { el -> parseItem(el) }
        }
    }

    private fun parseItem(el: JsonElement): Item? {
        val o = obj(el) ?: return null
        val id = str(o["Id"])
        if (id.isBlank()) return null
        val ud = obj(o["UserData"])
        val imageTags = obj(o["ImageTags"])
        val imageTag = str(imageTags?.get("Primary")).ifBlank { str(o["PrimaryImageTag"]) }
        return Item(
            id = id,
            name = str(o["Name"], "未命名"),
            kind = str(o["Type"]),
            year = num(o["ProductionYear"]).toInt(),
            overview = str(o["Overview"]),
            imageTag = imageTag,
            seriesId = str(o["SeriesId"]),
            seriesName = str(o["SeriesName"]),
            seasonNumber = num(o["ParentIndexNumber"]).toInt(),
            episodeNumber = num(o["IndexNumber"]).toInt(),
            runTimeMs = num(o["RunTimeTicks"]) / 10000L,
            positionMs = (ud?.get("PlaybackPositionTicks")?.let { num(it) } ?: 0L) / 10000L,
            played = bool(ud?.get("Played")),
        )
    }

    /** 原画直链（Static=true，不经服务端转码）。返回 (地址, 认证头)。 */
    fun streamUrl(server: Server, item: Item): Pair<String, Map<String, String>> {
        val base = normalize(server.baseUrl)
        val url = "$base/Videos/${item.id}/stream?Static=true&MediaSourceId=${item.id}"
        return url to mapOf("X-Emby-Token" to server.apiKey)
    }

    /** 海报地址（无 tag 时空串，UI 回退占位）。 */
    fun imageUrl(server: Server, item: Item): String {
        if (item.imageTag.isBlank()) return ""
        val base = normalize(server.baseUrl)
        return "$base/Items/${item.id}/Images/Primary?width=300&quality=90&tag=${item.imageTag}&api_key=${server.apiKey}"
    }

    private val VIDEO_EXT = listOf(
        ".mp4", ".m4v", ".mkv", ".avi", ".mov", ".webm", ".ts", ".m2ts",
        ".flv", ".rmvb", ".wmv", ".mpg", ".mpeg", ".3gp",
    )

    private fun isVideo(name: String): Boolean {
        val n = name.lowercase(java.util.Locale.getDefault())
        return VIDEO_EXT.any { n.endsWith(it) }
    }

    /**
     * 扫描本机视频（MediaStore，无需存储权限，Android 10+ 分区存储友好）。
     * 按修改时间倒序，最多 2000 条，避免大库卡 UI。
     */
    suspend fun scanLocal(context: Context): Result<List<LocalFile>> = withContext(Dispatchers.IO) {
        runCatching {
            val out = mutableListOf<LocalFile>()
            val collection = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
            val projection = arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.DATE_MODIFIED,
                MediaStore.Video.Media.RELATIVE_PATH,
            )
            val sort = "${MediaStore.Video.Media.DATE_MODIFIED} DESC"
            context.contentResolver.query(collection, projection, null, null, sort)?.use { c ->
                val idIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val sizeIdx = c.getColumnIndex(MediaStore.Video.Media.SIZE)
                val dateIdx = c.getColumnIndex(MediaStore.Video.Media.DATE_MODIFIED)
                val relIdx = c.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
                while (c.moveToNext() && out.size < 2000) {
                    val name = c.getString(nameIdx).orEmpty()
                    if (!isVideo(name)) continue
                    val id = c.getLong(idIdx)
                    val uri = Uri.withAppendedPath(collection, id.toString()).toString()
                    out += LocalFile(
                        uri = uri,
                        name = name,
                        size = if (sizeIdx >= 0) c.getLong(sizeIdx) else 0L,
                        modifiedMs = if (dateIdx >= 0) c.getLong(dateIdx) * 1000L else 0L,
                        folder = if (relIdx >= 0) c.getString(relIdx).orEmpty() else "",
                    )
                }
            }
            out
        }
    }
}
