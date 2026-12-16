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
    // 播放增强：跳过片头/片尾秒数（0 表示关闭）。
    val skipIntroSec: Int = 0,
    val skipOutroSec: Int = 0,
    // 老板键：Ctrl+Alt+<bossKey> 快速隐藏主界面。
    val bossKeyEnabled: Boolean = false,
    val bossKey: String = "B",
    // 外观：dark / light（默认深色玻璃）。
    val themeMode: String = "dark",
    // assrt 外挂字幕 token（网络字幕源检索，对齐上游「配置 → 外挂字幕」）。
    val assrtToken: String = "",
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
    private fun activeSiteFile() = File(DesktopPaths.root(), "active_site.txt")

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

    /** 主页固定站点：保存/读取选中的站点 key，重启后仍固定在同一站点。 */
    fun loadActiveSiteKey(): String = runCatching {
        if (activeSiteFile().exists()) activeSiteFile().readText().trim() else ""
    }.getOrDefault("")

    fun saveActiveSiteKey(key: String) {
        runCatching { activeSiteFile().writeText(key) }
            .onFailure { DesktopLog.warn("DesktopStore", "保存固定站点失败: ${it.message}") }
    }

    /** 同步/备份：把关键 JSON 文件打成一个包，便于导出到 WebDAV 或另一台电脑。 */
    fun exportBundle(target: File) {
        target.parentFile?.mkdirs()
        val names = listOf("history.json", "favorites.json", "settings.json", "search_history.json", "drive_accounts.json")
        val body = names.mapNotNull { name ->
            val f = File(DesktopPaths.root(), name)
            if (!f.exists()) null else "\"$name\":\"${escape(f.readText())}\""
        }.joinToString(",", "{", "}")
        target.writeText(body)
    }

    fun importBundle(source: File) {
        val obj = json.parseToJsonElement(source.readText()) as kotlinx.serialization.json.JsonObject
        obj.forEach { (name, value) ->
            if (!names().contains(name)) return@forEach
            val text = (value as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return@forEach
            File(DesktopPaths.root(), name).writeText(text)
        }
    }

    private fun names() = setOf("history.json", "favorites.json", "settings.json", "search_history.json", "drive_accounts.json")

    private fun escape(v: String) = v.replace("\\", "\\\\").replace("\"", "\\\"")
        .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")
}
