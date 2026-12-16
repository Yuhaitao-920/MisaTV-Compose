package com.misatv.desktop

import kotlinx.serialization.Serializable
import kotlinx.serialization.serializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 桌面版本地持久化：观看历史、收藏、搜索历史、设置。
 * 对齐 Android Repository.prefs（historyJson / favoritesJson / searchHistoryJson / incognito 等），
 * 便携模式下统存到 <data>/ 目录的 JSON 文件，读写失败一律降级为空/默认，绝不影响启动。
 */

@Serializable
data class FavItem(
    val siteKey: String = "",
    val siteName: String = "",
    val vod: VodBrief = VodBrief(),
    val addedAt: Long = 0L,
) {
    val key: String get() = "$siteKey|${vod.id.ifBlank { vod.name }}"
}

@Serializable
data class HistItem(
    val siteKey: String = "",
    val siteName: String = "",
    val vod: VodBrief = VodBrief(),
    val episodeName: String = "",
    val updatedAt: Long = 0L,
) {
    val key: String get() = "$siteKey|${vod.id.ifBlank { vod.name }}"
}

@Serializable
data class DesktopSettings(
    val incognito: Boolean = false,
    val filterEnabled: Boolean = false,
    val blockedWords: String = "",
    val liveUaGlobal: String = "",
    val playerPath: String = "",
    val keepWarm: Boolean = false,
    val jsParallel: Boolean = false,
) {
    val blockedList: List<String>
        get() = blockedWords.split(',', '，', '\n').map { it.trim() }.filter { it.isNotEmpty() }
}

object DesktopStore {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private fun historyFile() = File(DesktopPaths.root(), "history.json")
    private fun favFile() = File(DesktopPaths.root(), "favorites.json")
    private fun searchFile() = File(DesktopPaths.root(), "search_history.json")
    private fun settingsFile() = File(DesktopPaths.root(), "settings.json")

    private inline fun <reified T> read(file: File, fallback: T): T = runCatching {
        if (!file.exists()) return fallback
        val text = file.readText().trim()
        if (text.isEmpty()) return fallback
        json.decodeFromString<T>(text)
    }.getOrDefault(fallback)

    private inline fun <reified T> write(file: File, value: T) {
        runCatching { file.writeText(json.encodeToString(kotlinx.serialization.serializer<T>(), value)) }
            .onFailure { DesktopLog.warn("DesktopStore", "写入 ${file.name} 失败: ${it.message}") }
    }

    fun loadHistory(): List<HistItem> = read(historyFile(), emptyList())
    fun saveHistory(items: List<HistItem>) = write(historyFile(), items)

    fun loadFavorites(): List<FavItem> = read(favFile(), emptyList())
    fun saveFavorites(items: List<FavItem>) = write(favFile(), items)

    fun loadSearchHistory(): List<String> = read(searchFile(), emptyList())
    fun saveSearchHistory(items: List<String>) = write(searchFile(), items)

    fun loadSettings(): DesktopSettings = read(settingsFile(), DesktopSettings())
    fun saveSettings(s: DesktopSettings) = write(settingsFile(), s)
}
