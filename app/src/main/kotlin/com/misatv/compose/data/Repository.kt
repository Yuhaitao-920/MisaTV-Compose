package com.misatv.compose.data

import android.content.Context
import com.misatv.compose.RuntimeLog
import com.misatv.compose.spider.SpiderArtifactInfo
import com.misatv.compose.spider.SpiderCallResult
import com.misatv.compose.spider.SpiderContext
import com.misatv.compose.spider.SpiderManager
import com.misatv.compose.spider.SpiderStateInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class Repository private constructor(context: Context) {
    private val app = context.applicationContext
    val prefs = Prefs(app)
    private val spider = SpiderManager(app) { prefs.remoteSpider }
    /** v127：按配置/站点/分类隔离的首页磁盘缓存（对齐上游 home_cache）。 */
    private val homeDisk = HomeCacheStore(app.filesDir)

    private val _sites = MutableStateFlow(emptyList<SiteConfig>())
    val sites: StateFlow<List<SiteConfig>> = _sites.asStateFlow()

    private val _liveSources = MutableStateFlow(emptyList<LiveSource>())
    val liveSources: StateFlow<List<LiveSource>> = _liveSources.asStateFlow()

    private val _spiderState = MutableStateFlow(SpiderStateInfo())
    val spiderState: StateFlow<SpiderStateInfo> = _spiderState.asStateFlow()

    private val _history = MutableStateFlow(emptyList<HistoryItem>())
    val history: StateFlow<List<HistoryItem>> = _history.asStateFlow()

    private val _favorites = MutableStateFlow(emptyList<Vod>())
    val favorites: StateFlow<List<Vod>> = _favorites.asStateFlow()

    private val _downloads = MutableStateFlow(emptyList<DownloadItem>())
    val downloads: StateFlow<List<DownloadItem>> = _downloads.asStateFlow()

    private val _profiles = MutableStateFlow<List<SiteProfile>>(emptyList())
    val profiles: StateFlow<List<SiteProfile>> = _profiles.asStateFlow()

    init {
        // v132：恢复上一轮搜索学到的源冷却状态（对齐上游 breaker importJsonString）。
        SearchBreaker.importJson(prefs.searchBreakerJson)
        _sites.value = runCatching {
            AppJson.parseToJsonElement(prefs.sitesJson).jsonArray.map { parseSite(it.jsonObject) }
        }.getOrDefault(emptyList())
        _liveSources.value = runCatching {
            AppJson.parseToJsonElement(prefs.liveSourcesJson).jsonArray.map { parseLiveSource(it.jsonObject) }
        }.getOrDefault(emptyList())
        _history.value = runCatching {
            AppJson.parseToJsonElement(prefs.historyJson).jsonArray.mapNotNull { parseHistory(it.jsonObject) }
        }.getOrDefault(emptyList())
        _favorites.value = runCatching {
            AppJson.parseToJsonElement(prefs.favoritesJson).jsonArray.mapNotNull {
                runCatching { AppJson.decodeFromJsonElement(Vod.serializer(), it) }.getOrNull()
            }
        }.getOrDefault(emptyList())
        // 下载记录：重启后把「下载中/排队中」标记为中断（任务不会跨进程续跑），已完成保留。
        _downloads.value = runCatching {
            AppJson.parseToJsonElement(prefs.downloadsJson).jsonArray.mapNotNull {
                runCatching { AppJson.decodeFromJsonElement(DownloadItem.serializer(), it) }.getOrNull()
            }.map {
                if (it.state == "下载中" || it.state == "排队中") it.copy(state = "已中断") else it
            }
        }.getOrDefault(emptyList())
        // 多仓：加载已保存的 profile 列表；active 非 default 时载入对应仓的站点。
        _profiles.value = runCatching {
            AppJson.parseToJsonElement(prefs.siteProfilesJson).jsonArray.mapNotNull {
                runCatching { AppJson.decodeFromJsonElement(SiteProfile.serializer(), it) }.getOrNull()
            }
        }.getOrDefault(emptyList())
        val activeId = prefs.activeProfileId
        if (activeId != "default") {
            val p = _profiles.value.firstOrNull { it.id == activeId }
            if (p != null) {
                _sites.value = runCatching {
                    AppJson.parseToJsonElement(p.sitesJson).jsonArray.map { parseSite(it.jsonObject) }
                }.getOrDefault(_sites.value)
            } else {
                prefs.activeProfileId = "default" // profile 被删但 id 残留：回退默认仓
            }
        }
    }

    companion object {
        @Volatile
        private var INSTANCE: Repository? = null
        @Volatile
        private var APP_CTX: Context? = null
        fun get(context: Context): Repository = INSTANCE ?: synchronized(this) {
            APP_CTX = context.applicationContext
            INSTANCE ?: Repository(context).also { INSTANCE = it }
        }
        /** 供无 Context 的工具类（如 XunleiApi）拿 applicationContext。 */
        fun appContext(): Context =
            APP_CTX ?: error("Repository 尚未初始化")

        /** 迅雷登录设备指纹（固定复用，避免风控）。返回 Pair(deviceId, peerId)。 */
        fun xunleiDevicePair(): Pair<String, String>? {
            val ctx = APP_CTX ?: return null
            val sp = ctx.getSharedPreferences("misatv_compose", Context.MODE_PRIVATE)
            val d = sp.getString("xl_device_id", "").orEmpty()
            val p = sp.getString("xl_peer_id", "").orEmpty()
            return if (d.isNotBlank() && p.isNotBlank()) d to p else null
        }
        fun saveXunleiDevicePair(deviceId: String, peerId: String) {
            val ctx = APP_CTX ?: return
            ctx.getSharedPreferences("misatv_compose", Context.MODE_PRIVATE).edit()
                .putString("xl_device_id", deviceId)
                .putString("xl_peer_id", peerId)
                .apply()
        }

        // ── 搜索常量（v83 对齐上游 SearchService）──────────────────
        const val SEARCH_ROUND_BUDGET_MS = 35_000L     // 一轮搜索硬预算
        const val SEARCH_SITE_TTL_MS = 5 * 60 * 1000L
        const val SEARCH_QUERY_TTL_MS = 3 * 60 * 1000L
        const val SEARCH_TAIL_MIN = 12                  // 结果够这些条且只剩慢源时启动尾部收口
        const val SEARCH_TAIL_GRACE_MS = 6_000L
    }

    /** 迅雷设备指纹读取（实例方法，委托 companion）。 */
    fun xunleiDevice(): Pair<String, String>? = xunleiDevicePair()

    /** 迅雷设备指纹保存（实例方法，委托 companion）。 */
    fun saveXunleiDevice(deviceId: String, peerId: String) = saveXunleiDevicePair(deviceId, peerId)

    /**
     * v87 对齐上游 `_extOf`：ext/jar/spider 可能是字符串，也可能是 JSON 对象/数组。
     * 旧实现用 `jsonPrimitive?.content` 读 ext，遇到对象（如 {"config":"AppV7Dsx","proxyImg":false}）
     * 会抛异常，导致整条站点被 importSubscription 的 mapNotNull 静默丢弃——97 个站点的订阅只剩 83。
     * 这里对象/数组统一 jsonEncode 成字符串，字符串原样，保证一条不丢。
     */
    private fun jsonField(o: JsonObject, name: String): String {
        val el = o[name] ?: return ""
        return when {
            el is kotlinx.serialization.json.JsonPrimitive -> el.content
            el is kotlinx.serialization.json.JsonObject ||
                el is kotlinx.serialization.json.JsonArray -> el.toString()
            else -> runCatching { el.toString() }.getOrDefault("")
        }
    }

    private fun parseSite(o: JsonObject) = SiteConfig(
        key = jsonField(o, "key"),
        name = jsonField(o, "name"),
        api = jsonField(o, "api"),
        ext = jsonField(o, "ext"),
        type = jsonField(o, "type").toIntOrNull() ?: 0,
        searchable = jsonField(o, "searchable").toIntOrNull() ?: 1,
        quickSearch = jsonField(o, "quickSearch").toIntOrNull() ?: 0,
        filterable = jsonField(o, "filterable").toIntOrNull() ?: 0,
        jar = jsonField(o, "jar"),
        spider = jsonField(o, "spider"),
        parses = (o["parses"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { el ->
            runCatching { parseParseBean(el.jsonObject) }.getOrNull()
        } ?: emptyList(),
    )

    private fun parseParseBean(o: JsonObject) = ParseBean(
        name = jsonField(o, "name"),
        url = jsonField(o, "url"),
        ext = jsonField(o, "ext"),
        type = jsonField(o, "type").toIntOrNull() ?: 0,
    )

    private fun parseLiveSource(o: JsonObject) = LiveSource(
        name = o["name"]?.jsonPrimitive?.content.orEmpty(),
        url = (o["url"]?.jsonPrimitive?.content ?: o["api"]?.jsonPrimitive?.content).orEmpty(),
        ua = o["ua"]?.jsonPrimitive?.content.orEmpty(),
    )

    private fun parseHistory(o: JsonObject): HistoryItem? {
        val vod = runCatching { AppJson.decodeFromJsonElement(Vod.serializer(), o["vod"] ?: return null) }.getOrNull() ?: return null
        return HistoryItem(
            vod = vod,
            episodeIndex = o["episodeIndex"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
            position = o["position"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0,
            duration = o["duration"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0,
            updatedAt = o["updatedAt"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0,
            episodeName = o["episodeName"]?.jsonPrimitive?.content.orEmpty(),
            episodeUrl = o["episodeUrl"]?.jsonPrimitive?.content.orEmpty(),
            episodeFlag = o["episodeFlag"]?.jsonPrimitive?.content.orEmpty(),
        )
    }

    /** 当前站点集合的 JSON（供备份导出使用）。 */
    fun currentSitesJson(): String = AppJson.encodeToString(_sites.value)

    fun saveSites(list: List<SiteConfig>) {
        _sites.value = list
        val json = AppJson.encodeToString(list)
        prefs.sitesJson = json
        // 多仓：当前仓同步保存（纯加法；无仓时 createProfile 才激活，零用户不受影响）。
        val id = prefs.activeProfileId
        if (id != "default" || _profiles.value.isNotEmpty()) {
            syncActiveProfileSites(json)
        }
    }

    // ── v117 站点维护（对齐上游订阅页：编辑 / 删除 / 墓碑 / 体检） ──

    /** 墓碑 key 集合（用户手动删除的站点，刷新订阅不再复活）。 */
    fun deletedSiteKeys(): Set<String> = runCatching {
        AppJson.parseToJsonElement(prefs.deletedSiteKeysJson).jsonArray
            .mapNotNull { runCatching { it.jsonPrimitive.content }.getOrNull() }.toSet()
    }.getOrDefault(emptySet())

    /** 编辑站点字段（按 key 定位），保存后即时生效。 */
    fun updateSite(key: String, edited: SiteConfig): Boolean {
        var changed = false
        val next = _sites.value.map { s ->
            if (s.key == key) { changed = true; edited.copy(key = key) } else s
        }
        if (changed) saveSites(next)
        return changed
    }

    /** 删除站点并写入墓碑：刷新订阅时该 key 不再复活；同时从墓碑移除其它站点的 key 时不误删。 */
    fun deleteSite(key: String) {
        saveSites(_sites.value.filterNot { it.key == key })
        val tomb = deletedSiteKeys().toMutableSet().also { it.add(key) }
        prefs.deletedSiteKeysJson = AppJson.encodeToString(tomb.sorted())
        RuntimeLog.log("Site", "删除站点 $key，已写入墓碑")
    }

    /** 从墓碑移除（用户重新导入同名站点时清理），返回受影响数量。 */
    fun clearTombstones(): Int {
        val n = deletedSiteKeys().size
        prefs.deletedSiteKeysJson = "[]"
        return n
    }

    /** 应用一份备份负载：写回所有 prefs 并刷新内存态，立即在 UI 生效。 */
    /** v125：读取持久化的历史墓碑表。 */
    private fun historyTombstones(): Map<String, String> = runCatching {
        val el = AppJson.parseToJsonElement(prefs.historyTombstonesJson)
        (el as? kotlinx.serialization.json.JsonObject).orEmpty().mapNotNull { (k, v) ->
            val s = (v as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return@mapNotNull null
            k to s
        }.toMap()
    }.getOrDefault(emptyMap())

    private fun saveHistoryTombstones(m: Map<String, String>) {
        prefs.historyTombstonesJson = AppJson.encodeToString(m)
    }

    /** v125：用 LWW 合并导入的历史，替代整份覆盖——防止删掉的条目复活、清空后旧数据回灌。 */
    private fun mergeImportedHistory(imported: List<HistoryItem>): List<HistoryItem> {
        val incomingEvents = HistorySync.eventsFromItems(imported)
        val result = HistorySync.merge(
            current = _history.value,
            incoming = incomingEvents,
            deletedVersions = historyTombstones(),
            clearVersion = prefs.historyClearVersion.ifBlank { null },
            keepLimit = prefs.historyLimit,
        )
        saveHistoryTombstones(result.deletedVersions)
        prefs.historyClearVersion = result.clearVersion.orEmpty()
        return result.items
    }

    fun applyBackup(b: BackupManager.BackupPayload) {
        prefs.subscriptionUrl = b.subscriptionUrl
        prefs.liveSourcesJson = b.liveSourcesJson
        prefs.favoritesJson = b.favoritesJson
        prefs.historyJson = b.historyJson
        prefs.searchHistoryJson = b.searchHistoryJson
        prefs.downloadsJson = b.downloadsJson
        prefs.deletedSiteKeysJson = b.deletedSiteKeysJson
        prefs.skipIntroSec = b.skipIntroSec
        prefs.skipOutroSec = b.skipOutroSec
        prefs.blockedWords = b.blockedWords
        prefs.contentFilterEnabled = b.contentFilterEnabled
        prefs.filterPassword = b.filterPassword
        prefs.contentFilterSettingsJson = b.contentFilterSettingsJson
        prefs.liveUaGlobal = b.liveUaGlobal
        prefs.liveUaRulesJson = b.liveUaRulesJson
        prefs.overlayMetrics = b.overlayMetrics
        prefs.overlayFontSize = b.overlayFontSize
        prefs.incognito = b.incognito
        prefs.customSubtitleApis = b.customSubtitleApis
        prefs.skipSegmentsJson = b.skipSegmentsJson.ifBlank { "{}" }
        prefs.historyLimit = b.historyLimit
        // v126④：订阅「链接→自定义名」LWW 合并（对齐上游 profile_name_sync.dart），
        // 不导入订阅内容，只按时间戳大的赢，落回 prefs 保持两端收敛。
        runCatching {
            val localNames = ProfileNameSync.decode(prefs.profileNamesJson)
            val incomingNames = ProfileNameSync.decode(b.profileNamesJson)
            val (mergedNames, changed) = ProfileNameSync.mergeLocal(localNames, incomingNames)
            if (changed > 0 || b.profileNamesJson.isNotBlank()) {
                prefs.profileNamesJson = ProfileNameSync.encode(mergedNames)
            }
            if (changed > 0) {
                RuntimeLog.log("Backup", "订阅名 LWW 合并：采纳 $changed 条")
            }
        }
        // 刷新内存态
        val sites = runCatching {
            AppJson.parseToJsonElement(b.sitesJson).jsonArray.map { parseSite(it.jsonObject) }
        }.getOrDefault(emptyList())
        saveSites(sites)
        _liveSources.value = runCatching {
            AppJson.parseToJsonElement(b.liveSourcesJson).jsonArray.map { parseLiveSource(it.jsonObject) }
        }.getOrDefault(emptyList())
        val importedHistory = runCatching {
            AppJson.parseToJsonElement(b.historyJson).jsonArray.mapNotNull { parseHistory(it.jsonObject) }
        }.getOrDefault(emptyList())
        // v125：LWW 合并（防删除复活/清空回灌），并回写合并后的 JSON 保持一致。
        val mergedHistory = runCatching { mergeImportedHistory(importedHistory) }.getOrDefault(importedHistory)
        _history.value = mergedHistory
        prefs.historyJson = AppJson.encodeToString(mergedHistory)
        _favorites.value = runCatching {
            AppJson.parseToJsonElement(b.favoritesJson).jsonArray.mapNotNull {
                runCatching { AppJson.decodeFromJsonElement(Vod.serializer(), it) }.getOrNull()
            }
        }.getOrDefault(emptyList())
        _downloads.value = runCatching {
            AppJson.parseToJsonElement(b.downloadsJson).jsonArray.mapNotNull {
                runCatching { AppJson.decodeFromString(DownloadItem.serializer(), it.toString()) }.getOrNull()
            }
        }.getOrDefault(emptyList())
        RuntimeLog.log("Backup", "备份已导入：站点 ${sites.size} / 收藏 ${_favorites.value.size} / 历史 ${_history.value.size}")
    }

    // ── v136：多端同步包（逐类 LWW，对齐上游 sync_bundle.dart）─────────────────

    /** 构造本机同步包：四类数据各自带时间戳/墓碑，可被任一端 LWW 合并。 */
    fun buildSyncBundle(deviceName: String = ""): SyncBundle.Data = SyncBundle.Data(
        exportedAt = System.currentTimeMillis(),
        deviceName = deviceName.ifBlank { "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim() },
        historyItems = _history.value.toList(),
        historyTombstones = historyTombstones(),
        historyClearVersion = prefs.historyClearVersion,
        favorites = _favorites.value.map { runCatching { AppJson.encodeToString(it) }.getOrDefault("") }.filter { it.isNotBlank() },
        favoriteTimes = favoriteTimes(),
        skips = skipEntries(),
        profileNames = ProfileNameSync.decode(prefs.profileNamesJson),
    )

    /**
     * 合并远端同步包并落盘（返回上报结果）。
     * 历史走 HistorySync 墓碑内核，收藏/片头片尾/订阅名各自 LWW。
     */
    fun applySyncBundle(incoming: SyncBundle.Data): SyncBundle.MergeReport {
        val merged = SyncBundle.merge(
            incoming = incoming,
            currentHistory = _history.value.toList(),
            currentTombstones = historyTombstones(),
            currentClear = prefs.historyClearVersion,
            currentFavorites = _favorites.value.toList(),
            currentFavoriteTimes = favoriteTimes(),
            currentSkips = skipEntries(),
            currentProfileNames = ProfileNameSync.decode(prefs.profileNamesJson),
            keepLimit = prefs.historyLimit,
        )
        // 历史
        _history.value = merged.history.items
        prefs.historyJson = AppJson.encodeToString(merged.history.items)
        prefs.historyTombstonesJson = AppJson.encodeToString(merged.history.deletedVersions)
        prefs.historyClearVersion = merged.history.clearVersion.orEmpty()
        // 收藏
        _favorites.value = merged.favorites
        prefs.favoritesJson = AppJson.encodeToString(merged.favorites)
        prefs.favoriteTimesJson = AppJson.encodeToString(merged.favoriteTimes)
        // 片头片尾：同步包里带 at；同时把 at 合回 skipSegmentsJson（保留原记录内容）
        val skipsJson = buildJsonRecordMap(merged.skips)
        prefs.skipEntriesJson = skipsJson
        prefs.skipSegmentsJson = AppJson.encodeToString(merged.skips.mapValues { it.value.record })
        // 订阅名
        prefs.profileNamesJson = ProfileNameSync.encode(merged.profileNames)
        RuntimeLog.log("SyncBundle", merged.report.summary)
        return merged.report
    }

    /** 把 SkipEntry 映射序列化成 { key: { record, at } } JSON。 */
    private fun buildJsonRecordMap(entries: Map<String, SyncBundle.SkipEntry>): String =
        kotlinx.serialization.json.buildJsonObject {
            for ((key, entry) in entries) {
                put(key, kotlinx.serialization.json.buildJsonObject {
                    put("record", AppJson.encodeToJsonElement(SkipSegments.Record.serializer(), entry.record))
                    put("at", kotlinx.serialization.json.JsonPrimitive(entry.at))
                })
            }
        }.toString()

    /** v126④：给订阅链接设置自定义名（LWW 写入时间戳），供跨端同步。 */
    fun setSubscriptionName(url: String, name: String) {
        val key = ProfileNameSync.normalizeProfileUrlKey(url)
        if (key.isEmpty()) return
        val records = ProfileNameSync.decode(prefs.profileNamesJson).toMutableMap()
        val now = System.currentTimeMillis()
        val cur = records[key]
        // 名字没变则不刷新时间戳，避免无意义地压过远端。
        if (cur?.name == name.trim()) return
        records[key] = ProfileNameSync.NameRecord(key, name.trim(), maxOf(now, (cur?.updatedAt ?: 0L) + 1))
        prefs.profileNamesJson = ProfileNameSync.encode(records)
        RuntimeLog.log("Backup", "订阅名已设置: ${name.trim()} (${key.take(60)})")
    }

    /** v126④：读取订阅链接的自定义名（空表示未命名）。 */
    fun subscriptionName(url: String): String {
        val key = ProfileNameSync.normalizeProfileUrlKey(url)
        if (key.isEmpty()) return ""
        return ProfileNameSync.decode(prefs.profileNamesJson)[key]?.name.orEmpty()
    }

    /**
     * 体检：对每个站点尝试拉首页，判断源是否可用（对齐上游「体检」）。
     * 并行但限制在 20 个以内，单个站 12s 超时，避免坏源拖垮整批。
     */
    suspend fun healthCheckSites(): List<SiteHealthResult> = withContext(Dispatchers.IO) {
        val sites = _sites.value
        kotlinx.coroutines.coroutineScope {
            val jobs = sites.map { site ->
                async {
                    val r = runCatching {
                        withTimeout(12_000L) {
                            val home = home(site, "推荐", 1)
                            SiteHealthResult(site.key, site.displayName, true, "OK", home.items.size)
                        }
                    }.getOrElse { SiteHealthResult(site.key, site.displayName, false, AppError.describe(it).message) }
                    r
                }
            }
            jobs.map { it.await() }
        }
    }

    // ── 多仓订阅（对齐上游 repo_picker.dart，纯加法向后兼容） ──
    private fun persistProfiles() {
        runCatching { prefs.siteProfilesJson = AppJson.encodeToString(_profiles.value) }
    }

    /** 当前 active profile（可能尚未出现在列表里——默认仓）。 */
    fun activeProfile(): SiteProfile = _profiles.value.firstOrNull { it.id == prefs.activeProfileId }
        ?: SiteProfile(id = "default", name = "默认订阅", sitesJson = prefs.sitesJson)

    private fun syncActiveProfileSites(json: String) {
        val id = prefs.activeProfileId
        val cur = _profiles.value
        val idx = cur.indexOfFirst { it.id == id }
        if (idx >= 0) {
            _profiles.value = cur.toMutableList().also { it[idx] = it[idx].copy(sitesJson = json) }
            persistProfiles()
        } else if (id != "default") {
            // active 指向一个尚未落盘的仓：补一条，避免切换后丢失。
            _profiles.value = cur + SiteProfile(id, "订阅仓 ${cur.size + 1}", json)
            persistProfiles()
        }
    }

    /** 列出所有仓（始终含默认仓作为第一项，即使 profiles 列表为空）。 */
    fun allProfiles(): List<SiteProfile> {
        val base = _profiles.value.toMutableList()
        if (base.none { it.id == "default" }) {
            base.add(0, SiteProfile("default", "默认订阅", prefs.sitesJson))
        }
        return base
    }

    /** 新建仓：以当前站点为模板复制一份，避免新仓空白无站点可用。 */
    fun createProfile(name: String): SiteProfile {
        val id = "p-${System.currentTimeMillis()}"
        val currentJson = AppJson.encodeToString(_sites.value)
        val p = SiteProfile(id, name.ifBlank { "订阅仓 ${_profiles.value.size + 1}" }, currentJson)
        _profiles.value = _profiles.value + p
        persistProfiles()
        return p
    }

    /** 切换仓：先把当前站点存回当前仓，再载入目标仓站点。 */
    fun switchProfile(id: String) {
        // 存当前
        val currentJson = AppJson.encodeToString(_sites.value)
        val curId = prefs.activeProfileId
        if (curId != "default") syncActiveProfileSites(currentJson)
        else prefs.sitesJson = currentJson
        // 载入目标
        val target = allProfiles().firstOrNull { it.id == id } ?: return
        prefs.activeProfileId = id
        val sites = runCatching {
            AppJson.parseToJsonElement(target.sitesJson).jsonArray.map { parseSite(it.jsonObject) }
        }.getOrDefault(emptyList())
        _sites.value = sites
        prefs.sitesJson = target.sitesJson
        prefs.selectedSiteKey = ""
        RuntimeLog.log("Profile", "切换订阅仓: ${target.name} (${sites.size} 站点)")
    }

    fun renameProfile(id: String, name: String) {
        _profiles.value = _profiles.value.map { if (it.id == id) it.copy(name = name) else it }
        persistProfiles()
    }

    /** 删除仓（默认仓不可删，避免无仓可用）。 */
    fun deleteProfile(id: String): Boolean {
        if (id == "default") return false
        val rest = _profiles.value.filterNot { it.id == id }
        _profiles.value = rest
        persistProfiles()
        if (prefs.activeProfileId == id) {
            // 先把 active 改掉，避免 switchProfile 的 syncActiveProfileSites 把已删仓写回。
            prefs.activeProfileId = "default"
            switchProfile("default")
        }
        return true
    }

    /**
     * v87 一次性迁移：旧版 parseSite 用 jsonPrimitive 读 ext，遇到对象 ext 会抛异常，
     * 导致 97 个站点的订阅只导入 83 个。升级后按订阅 URL 静默重拉一次补齐站点。
     * 只补站点本身（不动 JAR/直播/选中站点），且仅当新结果更多时才覆盖，不误伤用户手动增删。
     */
    suspend fun repairSitesOnce(): Int = withContext(Dispatchers.IO) {
        if (prefs.sitesExtRepairDone) return@withContext _sites.value.size
        val url = prefs.subscriptionUrl
        if (url.isBlank()) {
            prefs.sitesExtRepairDone = true
            return@withContext _sites.value.size
        }
        val oldSize = _sites.value.size
        val result = runCatching {
            val text = Net.getFast(url.trim())
            val root = AppJson.parseToJsonElement(text).jsonObject
            val arr: JsonArray = root["sites"]?.jsonArray
                ?: root["list"]?.jsonArray
                ?: JsonArray(emptyList())
            arr.mapNotNull { el ->
                runCatching { parseSite(el.jsonObject) }.getOrNull()?.takeIf { it.key.isNotBlank() }
            }
        }
        val freshSize = result.getOrDefault(emptyList()).size
        result.onSuccess { fresh ->
            if (fresh.size > oldSize) {
                saveSites(fresh)
                RuntimeLog.log("Import", "v87 站点补齐：$oldSize → ${fresh.size}")
            }
        }.onFailure { e ->
            RuntimeLog.warn("Import", "v87 站点补齐失败（下次启动重试）: ${e.message}")
        }
        // 拉到足够站点（或本地本来就够）才置位；拉取失败不置位，下次冷启动重试。
        if (freshSize > oldSize || oldSize >= 90) prefs.sitesExtRepairDone = true
        _sites.value.size
    }

    private fun saveLiveSources(list: List<LiveSource>) {
        _liveSources.value = list
        prefs.liveSourcesJson = AppJson.encodeToString(list)
    }

    /**
     * 把订阅里的 m3u / TXT 直播源解析成频道列表。
     * 每个源单独容错：某个源失效不影响其他源。
     */
    suspend fun loadLiveChannels(): Result<List<LiveChannel>> = withContext(Dispatchers.IO) {
        runCatching {
            val sources = _liveSources.value
            if (sources.isEmpty()) return@runCatching emptyList()
            val t0 = System.currentTimeMillis()
            // 并行拉取所有直播源：原来 forEachIndexed 串行 Net.get，多源时耗时累加
            // （每个源可能 15s 连接 + 30s 读超时）。用 async 并发，取所有源里最慢的那个。
            val lists = sources.mapIndexed { index, source ->
                async {
                    runCatching {
                    // v117：源自带 UA 优先；否则按「全局默认 + 地址片段/正则规则」解析。
                    val headers = if (source.ua.isNotBlank()) {
                        mapOf("User-Agent" to source.ua)
                    } else {
                        LiveUa.headers(source.url, prefs.liveUaGlobal, prefs.liveUaRulesJson)
                    }
                    val text = Net.getFast(source.url.trim(), headers)
                        val label = source.name.ifBlank { "线路${index + 1}" }
                        // v133：对齐上游 live_parser.dart。订阅地址本身是 HLS 媒体清单时按单条流处理，
                        // 否则用增强解析器（支持 JSON 订阅 / #genre# / 多线路 / 内联头 / catchup-replace）。
                        // 默认 UA/Referer 用订阅自带的 UA（若有）补到未声明的频道。
                        val defaultUa = source.ua.trim()
                        val parsed = if (LiveParser.isDirectPlaylist(text)) {
                            LiveParser.directStream(label, source.url.trim(), label)
                        } else {
                            LiveParser.parse(text, label, defaultUa, "")
                                .ifEmpty { parseLiveList(text, label) }
                        }
                        RuntimeLog.log("Live", "直播源加载成功 name=$label count=${parsed.size}")
                        parsed
                    }.onFailure {
                        RuntimeLog.log("Live", "直播源加载失败 name=${source.name} url=${source.url.take(80)} err=${it.message}")
                    }.getOrDefault(emptyList())
                }
            }.awaitAll()
            val out = lists.flatten()
            RuntimeLog.log("Live", "直播源并行加载完成 sources=${sources.size} channels=${out.size} cost=${System.currentTimeMillis() - t0}ms")
            out.distinctBy { Triple(it.group, it.name, it.url) }
        }
    }

    // ── 网盘登录凭据 ───────────────────────────────────────────────────
    /** provider -> Cookie（夸克/uc/baidu/115/bili/thunder/guangya）。 */
    fun driveCookies(): Map<String, String> = runCatching {
        val obj = AppJson.parseToJsonElement(prefs.driveCookiesJson).jsonObject
        obj.entries.associate { it.key to it.value.toString().trim('"') }
    }.getOrDefault(emptyMap())

    /** 保存单个网盘凭据并立刻注入加固壳；cookie 为空表示清除。 */
    fun saveDriveCookie(provider: String, cookie: String) {
        val all = driveCookies().toMutableMap()
        if (cookie.isBlank()) all.remove(provider) else all[provider] = cookie.trim()
        prefs.driveCookiesJson = AppJson.encodeToString(all.toMap())
        if (provider == "quark") prefs.driveCookie = cookie.trim()
        spider.syncDrive(all.toMap())
        RuntimeLog.log("Drive", "已保存并注入凭据 provider=$provider len=${cookie.trim().length}")
    }

    /** 冷启动恢复：把已保存的凭据注入加固壳（在下一次取链时生效）。 */
    fun applyStoredDriveCookies() {
        val all = driveCookies()
        if (all.isNotEmpty()) spider.syncDrive(all)
    }

    suspend fun importSubscription(url: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            // 粘贴的订阅地址常带首尾空格/换行，不 trim 会导致首次请求失败、重输才成功。
            val cleanUrl = url.trim()
            com.misatv.compose.RuntimeLog.log("Import", "导入订阅 url=$cleanUrl")
            val t0 = System.currentTimeMillis()
            val rawText = Net.getFast(cleanUrl)
            // v124 对齐上游 config_parser：先解码 base64/CBC-hex/图片尾部内嵌订阅，
            // 再剥掉前后垃圾字符取最外层 JSON 对象，修复「非裸 JSON 订阅导入失败」。
            // 12-17 对齐上游 #74：苹果 CMS 采集接口直链先合成为 type=1 站点，
            // 再走原有 sites 解析；普通订阅 decodeUrlSubscription 等价于 decodePayload。
            val decoded = ConfigParser.decodeUrlSubscription(rawText, cleanUrl)
            val trimmed = ConfigParser.trimJsonObject(decoded).ifBlank { decoded }
            // issue #74：猫源 CatVodOpen /config 返回 video/read/comic/... 分区结构，本地（和上游根级
            // sites 解析）原本只认根级 sites，导入直接失败。先把分区压平成标准 sites 再走原有流程。
            val text = ConfigParser.flattenCatVodConfig(trimmed)
            RuntimeLog.log("Import", "订阅拉取完成 cost=${System.currentTimeMillis() - t0}ms size=${text.length}" +
                if (text != rawText) "（已解码/压平订阅载体）" else "")
            // v138 对齐上游 json_utils：标准解析失败时用宽容修复（注释/尾逗号/无引号键/错位引号/裸控制字符）重试。
            val parseText = try {
                AppJson.parseToJsonElement(text)
                text
            } catch (e: Exception) {
                val repaired = JsonRepair.repairFull(text)
                RuntimeLog.warn("Import", "标准 JSON 解析失败，已尝试宽容修复: ${e.message?.take(120)}")
                repaired
            }
            val root = AppJson.parseToJsonElement(parseText).jsonObject
            val arr: JsonArray = root["sites"]?.jsonArray
                ?: root["list"]?.jsonArray
                ?: if (root.containsKey("key")) JsonArray(listOf(root)) else error("订阅中没有 sites 列表")
            val tombs = deletedSiteKeys()
            val parsed = arr.mapNotNull { el ->
                runCatching { parseSite(el.jsonObject) }.getOrNull()
                    ?.takeIf { it.key.isNotBlank() && it.key !in tombs }
            }
            // v124 导入报告（对齐上游 ImportReport）：总数/成功/跳过/降级一条日志说清。
            val report = ConfigParser.buildReport(
                total = arr.size,
                ok = parsed.size,
                skipped = arr.size - parsed.size,
                warnings = buildList {
                    if (root.containsKey("storeHouse") && !root.containsKey("sites")) add("storeHouse 仓库格式，已忽略")
                    if (!decoded.contains("\"sites\"") && !decoded.contains("\"live\"")) add("订阅缺少 sites/live 字段")
                },
            )
            RuntimeLog.log("Import", "导入报告：总 ${report.total} / 成功 ${report.ok} / 跳过 ${report.skipped} / 降级 ${report.degraded}" +
                if (report.warnings.isNotEmpty()) "；警告：${report.warnings.joinToString("、")}" else "")
            if (tombs.isNotEmpty()) {
                RuntimeLog.log("Import", "墓碑过滤：跳过 ${tombs.size} 个已删站点")
            }
            saveSites(parsed)
            // 订阅里的 lives/live 是直播源（m3u/TXT），直播页要用它加载真实频道。
            val liveArr: JsonArray = root["lives"]?.jsonArray
                ?: root["live"]?.jsonArray
                ?: JsonArray(emptyList())
            val liveParsed = liveArr.mapNotNull { el ->
                runCatching { parseLiveSource(el.jsonObject) }.getOrNull()?.takeIf { it.url.isNotBlank() }
            }
            saveLiveSources(liveParsed)
            RuntimeLog.log("Live", "导入订阅直播源 count=${liveParsed.size}")
            prefs.subscriptionUrl = cleanUrl
            // TVBox 订阅常在顶层放全局 spider/jar（加固壳 JAR 地址），站点自身 api 只是 csp_ 类名。
            // 优先用站点自己的 token；否则回退到订阅顶层的 spider/jar，否则从 api 里的 csp_ 类名推断。
            val topSpider = root["spider"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            val topJar = root["jar"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            val artifact = parsed.asSequence().map { it.spiderToken }.firstOrNull { it.isNotBlank() }
                ?: topSpider ?: topJar
            if (artifact != null) {
                // 持久化，供应用冷启动后自动恢复（Spider 状态是内存态，重启必为 idle）。
                // 不再在此同步等待加固壳解包（native 解包约 16 秒会卡住导入按钮）；
                // 由 ViewModel 在后台 prepare 完成后再静默刷新首页。
                prefs.spiderArtifact = artifact
            }
            parsed.size
        }
    }

    suspend fun prepareSpider(token: String): SpiderStateInfo = withContext(Dispatchers.IO) {
        val info = SpiderArtifactInfo(
            url = token.substringBefore(';'),
            md5 = token.split(';').getOrNull(1)?.takeIf { it.length == 32 }
                ?: token.split(';').getOrNull(2)?.takeIf { it.length == 32 },
            name = token.split(';').getOrNull(1)?.takeIf { !it.equals("md5", true) && it.length != 32 },
            token = token,
        )
        // 与冷启动 ensureSpider 共用互斥：手动点加载时后台可能正在解包，
        // 两个 System.load 并发会崩溃。复用 SpiderManager 的 synchronized(lock) 已串行，
        // 这里额外同步状态流，避免 _spiderState 被旧结果覆盖。
        spider.prepare(info).also { _spiderState.value = it }
    }

    /** Spider 是否已加载完成（与站点自身 token 无关 —— 加固壳站点 token 为空但走全局 JAR）。 */
    fun spiderReady(): Boolean = spider.getState().status == SpiderManager.STATUS_READY

    /** 上次自动加载加固壳是否导致闪退；为真时冷启动不再自动解包。 */
    fun shellAutoLoadBlocked(): Boolean = spider.shellAutoLoadBlocked()

    /**
     * v27 冷启动单次：进程内自动恢复只尝试一次，避免 init/home/导入三处重复触发
     * 同一份加固壳解包。用户主动重试/切站点/手动加载会通过 allowShellAutoLoad 重置。
     */
    @Volatile
    private var autoEnsureAttempted = false

    /** 用户在设置里手动重试时解除屏蔽，并放开本进程的自动恢复限制。 */
    fun allowShellAutoLoad() {
        autoEnsureAttempted = false
        spider.clearShellAutoLoadBlock()
    }

    /**
     * 冷启动自动恢复：Spider 状态是内存态，重启后必为 idle。
     * 用持久化的 artifact（缓存命中则无需重新下载）自动 prepare，
     * 让加固壳站点无需用户每次手动点"加载 JAR"。
     * v27：进程内只自动尝试一次；用户主动重试不受限（见 allowShellAutoLoad）。
     */
    suspend fun ensureSpider(): SpiderStateInfo? = withContext(Dispatchers.IO) {
        if (!prefs.remoteSpider || spiderReady()) return@withContext null
        if (autoEnsureAttempted) {
            // v99：去重入口不再"立即返回 null"。冷启动 native 解包 15~16 秒期间，
            // loadHome/loadCategoryShelves 也会调到这里；旧逻辑直接返回 null 时
            // spiderReady() 仍 false，repo.home() 跳过 spider 分支 → 8 次"加载失败"，
            // 用户干等 16 秒解包完成才由 init 的 force 刷新救回。改为：若状态处于
            // 解包中间态，就等待解包完成（最多 ~20s），让本次 home() 直接拿到 ready，
            // 不再白失败一轮。轮询只读 @Volatile state，不抢 prepare 的 lock，无 ANR 风险。
            val st = spider.getState().status
            // 只要本进程已发起过自动解包且尚未 ready，就等它出结果。IDLE 也可能是
            // prepare 还没来得及把状态改成 DOWNLOADING 的极窄窗口，这里一并等待，
            // 只有明确失败终态（failed/disabled）才放弃，避免竞态下的秒失败。
            val failed = st == SpiderManager.STATUS_FAILED || st == SpiderManager.STATUS_DISABLED
            if (!failed) {
                val deadline = System.currentTimeMillis() + 22_000L
                while (System.currentTimeMillis() < deadline && !spiderReady()) {
                    val cur = spider.getState().status
                    if (cur == SpiderManager.STATUS_FAILED || cur == SpiderManager.STATUS_DISABLED) break
                    kotlinx.coroutines.delay(120)
                }
                RuntimeLog.log("Spider", "等待解包完成 start=$st end=${spider.getState().status} ready=${spiderReady()}")
            } else {
                RuntimeLog.log("Spider", "自动恢复本进程已尝试过且解包失败，跳过 status=$st")
            }
            return@withContext if (spiderReady()) spider.getState() else null
        }
        if (spider.shellAutoLoadBlocked()) {
            RuntimeLog.warn("Spider", "上次加固壳 native 解包导致闪退，已暂停自动恢复；请在设置 → Spider 手动重试")
            return@withContext null
        }
        var token = prefs.spiderArtifact
        // 旧版本导入时未持久化 artifact：用已保存的订阅 URL 重新解析一次顶层 JAR。
        if (token.isBlank() && prefs.subscriptionUrl.isNotBlank()) {
            runCatching {
                val rawSub = Net.get(prefs.subscriptionUrl)
                // v138：同样走宽容修复，注释/尾逗号订阅也能取到顶层 JAR。
                val subText = runCatching { AppJson.parseToJsonElement(rawSub); rawSub }
                    .getOrDefault(JsonRepair.repairFull(rawSub))
                val root = AppJson.parseToJsonElement(subText).jsonObject
                val topSpider = root["spider"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                val topJar = root["jar"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                val fromSite = root["sites"]?.jsonArray?.asSequence()
                    ?.mapNotNull { runCatching { it.jsonObject["spider"]?.jsonPrimitive?.content }.getOrNull() }
                    ?.firstOrNull { it.isNotBlank() }
                token = fromSite ?: topSpider ?: topJar ?: ""
                if (token.isNotBlank()) prefs.spiderArtifact = token
            }
        }
        if (token.isBlank()) return@withContext null
        // 只有真正拿到 artifact 才标记「已尝试」：首次安装还没导入订阅时 token 为空，
        // 此时不能置位，否则导入订阅后 afterImport 的自动加载会被误挡。
        autoEnsureAttempted = true
        runCatching { prepareSpider(token) }.getOrNull()
    }

    // ── 首页内存缓存：切站点/分类/翻页秒开 ──────────────────────────
    private class HomeCacheEntry(val result: HomeResult, val at: Long)
    private val homeMemory = java.util.LinkedHashMap<String, HomeCacheEntry>()
    /** 内存缓存有效期：5 分钟内切回已访问页面直接秒显，过期才重新请求。 */
    private val homeCacheTtlMs = 5 * 60 * 1000L

    private fun homeCacheKey(siteKey: String?, category: String, page: Int) = "$siteKey|$category|$page"

    /**
     * 读取首页缓存（内存优先，覆盖所有分类/分页）。
     * maxAgeMs=0 表示忽略 TTL 只读内存里最新一条（冷启动秒显持久化缓存用）。
     */
    @Synchronized
    private fun readHomeMemory(key: String, maxAgeMs: Long): HomeResult? {
        val e = homeMemory[key] ?: return null
        if (maxAgeMs > 0 && System.currentTimeMillis() - e.at > maxAgeMs) return null
        return e.result.takeIf { it.items.isNotEmpty() }
    }

    /** v107：切分类/翻页时清掉该 key 的陈旧内存缓存，保证 force 拉到的是真实内容。 */
    @Synchronized
    fun clearHomeMemory(siteKey: String?, category: String, page: Int) {
        if (siteKey.isNullOrBlank()) return
        homeMemory.remove(homeCacheKey(siteKey, category, page))
    }

    @Synchronized
    private fun writeHomeMemory(key: String, result: HomeResult) {
        if (result.items.isEmpty()) return
        homeMemory[key] = HomeCacheEntry(result, System.currentTimeMillis())
        // 简易 LRU：超过 60 条淘汰最先插入的，避免长期运行内存膨胀。
        if (homeMemory.size > 60) {
            val oldest = homeMemory.entries.firstOrNull()?.key
            if (oldest != null) homeMemory.remove(oldest)
        }
    }

    /** 冷启动秒显：只读持久化缓存（推荐第一页），避免等待加固壳 16 秒。 */
    fun cachedHome(siteKey: String?): HomeResult? {
        if (siteKey.isNullOrBlank() || prefs.homeCacheSite != siteKey) {
            RuntimeLog.log("Home", "缓存未命中 site=$siteKey cacheSite=${prefs.homeCacheSite}")
            return null
        }
        val result = runCatching {
            val json = prefs.homeCacheJson
            if (json.isBlank()) null else AppJson.decodeFromString<HomeResult>(json)
        }.getOrNull()?.takeIf { it.items.isNotEmpty() }
            ?: runCatching {
                val site = _sites.value.firstOrNull { it.key == siteKey }
                homeDisk.read(HomeCacheStore.key(prefs.activeProfileId, site, "推荐", 1))?.result
            }.getOrNull()?.takeIf { it.items.isNotEmpty() }
        RuntimeLog.log("Home", "缓存${if (result != null) "命中" else "解析失败/为空"} site=$siteKey items=${result?.items?.size ?: 0}")
        return result
    }

    /**
     * 切站点/分类秒显：先查内存缓存（TTL 内），未命中再降级到持久化缓存（仅推荐第一页）。
     */
    fun cachedHome(siteKey: String?, category: String, page: Int): HomeResult? {
        if (siteKey.isNullOrBlank()) return null
        readHomeMemory(homeCacheKey(siteKey, category, page), homeCacheTtlMs)?.let { return it }
        val site = _sites.value.firstOrNull { it.key == siteKey }
        runCatching {
            homeDisk.read(HomeCacheStore.key(prefs.activeProfileId, site, category, page))?.result
        }.getOrNull()?.takeIf { it.items.isNotEmpty() }?.let { return it }
        if (category == "推荐" && page == 1) return cachedHome(siteKey)
        return null
    }

    /** 首页加载成功后写入缓存：内存缓存所有分类/分页；持久化只存推荐第一页。 */
    fun cacheHome(siteKey: String?, category: String, page: Int, result: HomeResult) {
        if (siteKey.isNullOrBlank() || result.items.isEmpty()) return
        writeHomeMemory(homeCacheKey(siteKey, category, page), result)
        if (result.categories.isNotEmpty()) rememberCategories(siteKey, result.categories)
        // v127：所有分类/分页都写磁盘缓存（配置变更时 key 自然失效），失败不影响主流程。
        runCatching {
            val site = _sites.value.firstOrNull { it.key == siteKey }
            homeDisk.write(HomeCacheStore.key(prefs.activeProfileId, site, category, page), result)
        }.onFailure { RuntimeLog.warn("Home", "磁盘缓存首页失败: ${it.message}") }
        if (category != "推荐" || page != 1) return
        runCatching {
            prefs.homeCacheJson = AppJson.encodeToString(result)
            prefs.homeCacheSite = siteKey
        }.onFailure { RuntimeLog.warn("Home", "缓存首页失败: ${it.message}") }
    }

    // ---- v103：按站点持久化的分类条（切分类/站点抽风返回空时不丢、不串站） ----
    private val categoryCacheLock = Any()

    /** 记住某站点最近一次成功的分类列表（持久化，重启后仍在）。 */
    fun rememberCategories(siteKey: String?, cats: List<Category>) {
        if (siteKey.isNullOrBlank() || cats.isEmpty()) return
        synchronized(categoryCacheLock) {
            runCatching {
                val map = loadCategoryCache().toMutableMap()
                map[siteKey] = cats
                prefs.categoryCacheJson = AppJson.encodeToString(map)
            }.onFailure { RuntimeLog.warn("Home", "缓存分类失败: ${it.message}") }
        }
    }

    /** 读取某站点上次成功的分类；从未成功过返回空列表（绝不返回别的站点的分类）。 */
    fun categoriesOf(siteKey: String?): List<Category> {
        if (siteKey.isNullOrBlank()) return emptyList()
        return runCatching { loadCategoryCache()[siteKey].orEmpty() }.getOrDefault(emptyList())
    }

    private fun loadCategoryCache(): Map<String, List<Category>> {
        val json = prefs.categoryCacheJson
        if (json.isBlank()) return emptyMap()
        return AppJson.decodeFromString<Map<String, List<Category>>>(json)
    }

    /** v125：蜘蛛调试——对某站点跑一次原始 spider 调用，返回原始数据/错误/耗时（对齐上游 spider_debug_service）。 */
    data class DebugCallResult(
        val method: String,
        val raw: String,
        val error: String,
        val elapsedMs: Long,
    )

    suspend fun debugCall(site: SiteConfig, method: String, params: Map<String, String>): DebugCallResult =
        withContext(Dispatchers.IO) {
            val ctx = SpiderContext(site.api, site.ext, site.type, site.canSearch, site.quickSearch != 0, site.filterable != 0)
            val t0 = System.currentTimeMillis()
            val result = runCatching {
                withTimeout(90_000L) { spider.call(method, ctx, params) }
            }.getOrElse { SpiderCallResult(data = null, errorMessage = it.javaClass.simpleName + ": " + it.message) }
            val elapsed = System.currentTimeMillis() - t0
            DebugCallResult(
                method = method,
                raw = result.data.orEmpty(),
                error = result.errorMessage.orEmpty(),
                elapsedMs = elapsed,
            )
        }

    /**
     * v127：调用蜘蛛 action()（配置中心 / 网盘扫码登录），解析成 msg + web。
     * 安卓原生对话框由加固壳蜘蛛自己弹；这里只负责它返回的文本结果。
     */
    suspend fun spiderAction(vod: Vod, action: String): com.misatv.compose.spider.SpiderActionResult =
        withContext(Dispatchers.IO) {
            val site = _sites.value.firstOrNull { it.key == vod.siteKey }
                ?: return@withContext com.misatv.compose.spider.SpiderActionResult()
            val ctx = SpiderContext(site.api, site.ext, site.type, site.canSearch, site.quickSearch != 0, site.filterable != 0)
            val result = runCatching {
                withTimeout(30_000L) { spider.call("action", ctx, mapOf("action" to action)) }
            }.getOrElse {
                RuntimeLog.warn("SpiderAction", "action 调用失败 key=${site.key} action=$action err=${it.message}")
                return@withContext com.misatv.compose.spider.SpiderActionResult()
            }
            if (!result.errorMessage.isNullOrBlank()) {
                RuntimeLog.warn("SpiderAction", "action 返回错误 key=${site.key}: ${result.errorMessage}")
                return@withContext com.misatv.compose.spider.SpiderActionResult()
            }
            com.misatv.compose.spider.SpiderActionParser.parse(result.data.orEmpty())
        }

    suspend fun home(site: SiteConfig?, category: String, page: Int): HomeResult = withContext(Dispatchers.IO) {
        // 只有在完全没有站点时才用演示数据；导入订阅后绝不回退到假数据，避免"首页不显示真实内容"。
        if (site == null) return@withContext DemoCatalog.home(category, page)
        // 加固壳站点的 api 是 csp_类名、spiderToken 为空，JAR 地址在订阅顶层。
        // 因此是否走 Spider 取决于全局 JAR 是否就绪，而不是站点自身 token。
        if (site.api.startsWith("csp_") && !spiderReady() && prefs.remoteSpider &&
            !spider.shellAutoLoadBlocked()
        ) {
            ensureSpider() // 冷启动/未加载时尝试自动恢复 JAR
        }
        val token = site.spiderToken
        var spiderError: String? = null
        if (prefs.remoteSpider && (spiderReady() || token.isNotBlank())) {
            val ctx = SpiderContext(site.api, site.ext, site.type, site.canSearch, site.quickSearch != 0, site.filterable != 0)
            // "推荐" 是 UI 展示名，不是站点分类 ID：先走 homeContent；
            // 部分加固壳站点的 homeContent 只返回分类列表，此时再用首个分类 ID 取内容。
            val recommend = category == "推荐" || category.isBlank()
            val attempts = buildList {
                if (recommend) add("home" to mapOf("tid" to "1", "page" to page.toString()))
                add("category" to mapOf("tid" to category, "page" to page.toString()))
                if (recommend) add("category" to mapOf("tid" to "1", "page" to page.toString()))
                else add("category" to mapOf("tid" to category, "page" to page.toString()))
                // v104：加固壳站点偶发空响应（日志 170149：同一分类两次调用，一次 dataLen=6271
                // 成功、另一次 dataLen=73 空）。非推荐分类原本只有一次 category 调用，抽风即失败。
                // 这里对同一分类再加一次兜底 attempt：循环里 `filtered.isNotEmpty()` 命中即 return，
                // 因此成功路径不受影响、不会重复请求；只有空/失败时才重试一次。
            }
            var cachedCategories: List<Category> = emptyList()
            // v83 对齐上游：首页各次 spider 调用带超时（普通 45s / 加固壳 90s），
            // 坏站点超时后继续下一个 attempt，不再让整页卡死等待。
            val homeTimeoutMs = if (token.isNotBlank() || site.type == 3) 90_000L else 45_000L
            for ((method, extra) in attempts) {
                val result = runCatching {
                    withTimeout(homeTimeoutMs) { spider.call(method, ctx, extra) }
                }.getOrElse {
                    SpiderCallResult(data = null, errorMessage = it.javaClass.name + ": " + it.message)
                }
                if (!result.errorMessage.isNullOrBlank()) {
                    spiderError = result.errorMessage
                    continue
                }
                val data = result.data
                if (data.isNullOrBlank()) continue
                val parsed = VodParser.parseHome(data, site.key)
                if (parsed.categories.isNotEmpty()) cachedCategories = parsed.categories
                val filtered = applyBlocked(parsed.items)
                if (filtered.isNotEmpty()) {
                    return@withContext parsed.copy(items = filtered, categories = parsed.categories.ifEmpty { cachedCategories })
                }
            }
        }
        if (site.api.startsWith("http")) {
            // issue #74：CMS 采集站接口兼容——多数站用 ac=list，部分只认 ac=videolist（上游
            // CmsSource._ac(type=0) 就是 videolist）。先 list，空结果再用 videolist 回退一次，
            // 避免「接口有数据但 ac 名不对」被误判为加载失败。
            val sep = if (site.api.contains('?')) '&' else '?'
            val cat = if (category.isNotBlank() && category != "推荐") "&t=$category" else ""
            val candidates = listOf("list", "videolist").map { ac ->
                "${site.api}${sep}ac=$ac&at=26&pg=$page$cat"
            }
            for (url in candidates) {
                val data = runCatching { Net.get(url) }.getOrNull()
                if (data.isNullOrBlank()) continue
                val parsed = VodParser.parseHome(data, site.key)
                val filtered = applyBlocked(parsed.items)
                if (filtered.isNotEmpty()) return@withContext parsed.copy(items = filtered)
            }
        }
        // 没有可用数据：抛出带诊断信息的错误，让 UI 显示"加载失败/重试"，而不是假装成功显示演示数据。
        val st = spider.getState()
        RuntimeLog.warn("Home", "加载失败 site=${site.name} api=${site.api.take(80)} category=$category spiderErr=${spiderError?.take(160) ?: "-"} jarStatus=${st.status} jarErr=${st.errorMessage?.take(160) ?: "-"}")
        throw IllegalStateException(
            buildString {
                append("站点「${site.name}」没有返回内容")
                if (!spiderError.isNullOrBlank()) append(" · Spider: ${spiderError.take(220)}")
                else if (site.api.startsWith("csp_")) {
                    append(" · 加固壳 JAR 状态：${st.status}")
                    if (!st.errorMessage.isNullOrBlank()) append("（${st.errorMessage}）")
                    else append(" · 请到 设置→Spider 状态 点『加载 JAR』")
                } else if (token.isBlank()) append(" · 该站点未配置 spider/JAR 且 api 不是 http 地址")
                else if (!prefs.remoteSpider) append(" · 远程 Spider 未开启")
            }
        )
    }

    // ── 搜索轮次 / 缓存（v83 对齐上游 SearchService）─────────────────
    private data class SearchCache<T>(val at: Long, val value: T)
    /** 同源同词缓存 5 分钟：切关键词来回不重复打源站。 */
    private val searchSiteCache = ConcurrentHashMap<String, SearchCache<List<Vod>>>()
    /** 关键词级聚合缓存 3 分钟：详情返回再搜同词直接回放上一轮合并结果。 */
    private val searchQueryCache = ConcurrentHashMap<String, SearchCache<List<Vod>>>()
    /** v87：各源原始命中随聚合缓存一起回放，否则缓存命中时卡片「另有 N 个源」点开没有候选。 */
    private val searchQueryItemsCache = ConcurrentHashMap<String, Map<String, List<Vod>>>()
    private val searchGen = AtomicInteger(0)
    @Volatile
    private var activeSearchCancel: (() -> Unit)? = null

    /** 打开详情/播放时调用：立即作废本轮搜索，停止在途源请求与回填。 */
    fun cancelActiveSearch() {
        activeSearchCancel?.invoke()
    }

    /** 单源超时：蜘蛛/加固壳(JAR 冷启动 + 网络)给 40s，普通 CMS 给 10s（对齐上游分源策略）。 */
    private fun searchTimeoutMs(site: SiteConfig): Long =
        if (site.type == 3 || site.spiderToken.isNotBlank()) 40_000L else 10_000L

    /** 源分层：CMS=0 < Kazumi=1 < JS/PY=2 < JAR/加固壳=3，慢源不把快源结果往后挤。 */
    private fun siteTier(site: SiteConfig?): Int = when {
        site == null -> 4
        site.spiderToken.isNotBlank() || site.type == 3 -> 3
        else -> 0
    }

    /**
     * v88 对齐上游 `searchDedupeKey(name, year)`：同一部片在各源的 id 各不相同，
     * 用 id 合并会让「另有 N 个源」永远算成 0。按「规范化片名|年份」去重才能跨源命中。
     * 规范化：折叠全角/半角、去 HTML 标签与画质/集数等噪声后缀（对齐 title_matching.dart）。
     */
    private val dedupeNoise = Regex(
        "(?i)(?:[\\s\\-—_·:：]*" +
            "(?:3d|4k|8k|720p|1080p|2160p|hdr10?|dv|杜比视界|国语|粤语|中字|双语|" +
            "第[一二三四五六七八九十百零\\d]+[季部篇集]|年番[一二三四五六七八九十零\\d]*" +
            "|全[一二三四五六七八九十百零\\d]+[集话]|更新(?:至|到)?[一二三四五六七八九十百零第\\d]+[集话]?" +
            "|已?完结|全集))+$"
    )
    private fun searchDedupeKey(v: Vod): String {
        var title = v.name.trim()
            .replace(Regex("<[^>]*>"), "")
            .replace(Regex("[\\uFF01-\\uFF5E]")) { (it.value[0].code - 0xFEE0).toChar().toString() } // 全角→半角
            .replace("\u3000", " ")
        repeat(5) {
            val n = title.replace(dedupeNoise, "").trim()
            if (n == title || n.length < 2) return@repeat
            title = n
        }
        val key = title.replace(Regex("\\s+"), "").lowercase()
        return "${key.ifEmpty { v.name.trim() }}|${v.year.trim()}"
    }

    /** 供 ViewModel 增量回填按同一口径去重，避免跨批次代表条目切换时重复插卡。 */
    fun dedupeKeyOf(v: Vod): String = searchDedupeKey(v)

    /** 相关度：完全匹配 > 前缀 > 包含 > 模糊（全部字出现）> 无关。 */
    private fun titleScore(query: String, name: String): Int {
        val q = query.trim().lowercase()
        val n = name.trim().lowercase()
        if (n.isEmpty() || q.isEmpty()) return 0
        return when {
            n == q -> 4
            n.startsWith(q) -> 3
            n.contains(q) -> 2
            q.all { n.contains(it) } -> 1
            else -> 0
        }
    }

    /**
     * 全源搜索。v82：由串行 for 循环改为并发 + 单站点硬超时 + 实时回填。
     * 旧实现串行遍历 83 个站点，每个站点同步请求且无总超时；Spider 站点还带全局锁，
     * 任一站点卡住（坏链/等待解包/无响应）整批搜索就永远停在 loading，用户看到的就是一直转的骨架屏。
     * 现在：每个站点一个 async 协程 + withTimeout 兜底，任一站点超时只影响它自己；
     * 每有站点返回结果立刻通过 onBatch 回调推给 UI，边搜边显示，不再等最慢的站点。
     */
    suspend fun search(
        keyword: String,
        site: SiteConfig? = null,
        onBatch: ((List<Vod>) -> Unit)? = null,
        onProgress: ((com.misatv.compose.data.SearchProgress) -> Unit)? = null,
    ): List<Vod> = withContext(Dispatchers.IO) {
        // v132：结构化搜索语法（对齐上游 search_query.dart）——year:/type:/area:/-词。
        // UI 输入框早已提示这些语法却未实现，本轮补上：先解析出干净关键词发给源站，
        // 结果取回后就地按条件过滤（CMS/蜘蛛接口不接受附加条件，无法下推）。
        val parsedQuery = SearchQuery.parse(keyword)
        val query = parsedQuery.keyword
        if (query.isEmpty()) return@withContext emptyList()
        // v91 对齐上游 SearchService：按源健康度过滤 + 排序，坏源/长期空源不参与本轮。
        // 这是"搜索慢"的核心修复——旧实现让坏源每轮白等 10~40s 超时拖垮整轮。
        var targets = if (site != null) listOf(site) else _sites.value.filter { it.canSearch }
        if (site == null) {
            val skipped = mutableListOf<String>()
            targets = targets.filter { s ->
                when {
                    !SearchBreaker.isAvailable(s.key) -> { skipped += s.key; false }
                    SearchBreaker.shouldSkipAsEmpty(s.key) -> { skipped += s.key; false }
                    else -> true
                }
            }
            // 健康源优先：失败次数多的排后；同为 type=3 时 JAR/加固壳(spiderToken)排最后。
            targets = targets.sortedWith(
                compareBy<SiteConfig> { it.type == 3 && it.spiderToken.isNotBlank() }
                    .thenBy { SearchBreaker.failureCount(it.key) }
            )
            if (skipped.isNotEmpty()) {
                RuntimeLog.log("Search", "熔断跳过 ${skipped.size} 个坏源/空源: ${skipped.take(12).joinToString(",")}")
            }
        }
        val t0 = System.currentTimeMillis()
        val gen = searchGen.incrementAndGet()
        val cancelled = AtomicBoolean(false)
        val finishSignal = CompletableDeferred<Unit>()
        fun stale() = cancelled.get() || gen != searchGen.get()
        val cancelRound: () -> Unit = {
            if (!cancelled.get()) {
                cancelled.set(true)
                finishSignal.complete(Unit)
            }
        }
        activeSearchCancel = cancelRound
        RuntimeLog.log("Search", "开始 gen=$gen keyword=$query sites=${targets.size}")

        // 关键词级聚合缓存命中：直接回放上一轮合并结果，不重打源站。
        val queryKey = "$query\u0000${targets.joinToString(",") { it.key }}\u0000${parsedQuery.filterSummary}"
        val cachedRound = searchQueryCache[queryKey]
        if (cachedRound != null && System.currentTimeMillis() - cachedRound.at < SEARCH_QUERY_TTL_MS) {
            RuntimeLog.log("Search", "聚合缓存命中 keyword=$query count=${cachedRound.value.size}")
            onBatch?.invoke(cachedRound.value)
            // v84：缓存回放也发一个"已完成"进度快照，让结果卡片正常收起转圈。
            onProgress?.invoke(
                com.misatv.compose.data.SearchProgress(
                    keyword = query, done = targets.size, total = targets.size,
                    hits = targets.size, errors = 0, timedOut = false, finished = true,
                    perSource = targets.map {
                        com.misatv.compose.data.SearchSourceStat(it.key, it.displayName, "ok", 0)
                    },
                    sourceItems = searchQueryItemsCache[queryKey].orEmpty(),
                    filterSummary = parsedQuery.filterSummary,
                )
            )
            activeSearchCancel = null
            return@withContext cachedRound.value
        }
        if (cachedRound != null) searchQueryCache.remove(queryKey)

        // 增量合并：key = id|name；保留源层级更高的那条（快源优先），补封面。
        val merged = Collections.synchronizedMap(LinkedHashMap<String, Vod>())
        val siteByKey = targets.associateBy { it.key }
        // v84：记录每条结果被哪些源命中，用于卡片「另有 N 个源」角标。
        val sourceNameByKey = targets.associate { it.key to it.displayName }
        val hitSources = Collections.synchronizedMap(HashMap<String, MutableSet<String>>())
        // v84：每个源的原始命中（去重前），供结果卡片「只看某源」筛选。
        val sourceItems = Collections.synchronizedMap(LinkedHashMap<String, List<Vod>>())
        fun absorb(list: List<Vod>) {
            for (v in list) {
                // v88：按片名+年份归并跨源命中（对齐上游 searchDedupeKey）。
                // 旧实现用 id+name，而同一部片各源 id 不同，「另有 N 个源」恒为 0、根本不显示。
                val k = searchDedupeKey(v)
                hitSources.getOrPut(k) { java.util.Collections.synchronizedSet(LinkedHashSet()) }.add(v.siteKey)
                val exist = merged[k]
                if (exist == null) {
                    merged[k] = v
                } else if (siteTier(siteByKey[v.siteKey]) < siteTier(siteByKey[exist.siteKey])) {
                    merged[k] = if (v.pic.isBlank()) v.copy(pic = exist.pic) else v
                } else if (v.pic.isBlank() && exist.pic.isNotBlank()) {
                    merged[k] = exist
                }
            }
        }
        fun snapshot(): List<Vod> = synchronized(merged) {
            merged.values.toList().map { v ->
                val k = searchDedupeKey(v)
                val srcs = hitSources[k]?.toList().orEmpty()
                val keep = siteByKey[v.siteKey]
                val same = (srcs.size - 1).coerceAtLeast(0)
                v.copy(
                    sourceName = v.sourceName.ifBlank { sourceNameByKey[v.siteKey] ?: keep?.displayName ?: v.siteKey },
                    sameFromOther = maxOf(v.sameFromOther, same),
                )
            }.sortedWith(
                compareByDescending<Vod> { titleScore(query, it.name) }
                    .thenBy { siteTier(siteByKey[it.siteKey]) }
                    .thenBy { it.name }
            )
        }

        // 统计快源/慢源完成数，供尾部收口判断。
        val fastTotal = targets.count { it.type != 3 && it.spiderToken.isBlank() }
        val slowTotal = targets.size - fastTotal
        val fastDone = AtomicInteger(0)
        val slowDone = AtomicInteger(0)
        val done = AtomicInteger(0)
        var anyFailed = false

        // v84 对齐上游：逐源命中统计，驱动搜索页结果卡片与源标签筛选。
        // 放在 done 声明之后，emitProgress 才能读取完成数。
        val sourceStats = java.util.concurrent.CopyOnWriteArrayList<com.misatv.compose.data.SearchSourceStat>()
        fun emitProgress(finished: Boolean, timedOut: Boolean) {
            val cb = onProgress ?: return
            cb(
                com.misatv.compose.data.SearchProgress(
                    keyword = query,
                    done = done.get(),
                    total = targets.size,
                    hits = sourceStats.count { it.status == "ok" },
                    errors = sourceStats.count { it.status == "error" },
                    timedOut = timedOut,
                    finished = finished,
                    perSource = sourceStats.sortedByDescending { it.count },
                    sourceItems = synchronized(sourceItems) { LinkedHashMap(sourceItems) },
                    filterSummary = parsedQuery.filterSummary,
                )
            )
        }

        runCatching {
            withTimeout(SEARCH_ROUND_BUDGET_MS) {
                coroutineScope {
                    // 每个源一个协程：同源同词缓存 → Spider/HTTP 请求 → 增量合并 + 实时回填。
                    val jobs = targets.map { s ->
                        async {
                            if (stale()) return@async
                            runCatching {
                                val cacheKey = s.key + "\u0000" + query
                                val cached = searchSiteCache[cacheKey]
                                val items: List<Vod> = if (cached != null &&
                                    System.currentTimeMillis() - cached.at < SEARCH_SITE_TTL_MS
                                ) {
                                    cached.value
                                } else {
                                    val fetched: List<Vod> = withTimeout(searchTimeoutMs(s)) {
                                        if (prefs.remoteSpider && (spiderReady() || s.spiderToken.isNotBlank())) {
                                            val ctx = SpiderContext(s.api, s.ext, s.type, true, s.quickSearch != 0, s.filterable != 0)
                                            val res = spider.call("search", ctx, mapOf("keyword" to query, "page" to "1"))
                                            res.data?.let { VodParser.parseHome(it, s.key).items }.orEmpty()
                                        } else if (s.api.startsWith("http")) {
                                            val url = "${s.api}${if (s.api.contains('?')) '&' else '?'}ac=search&at=26&wd=${java.net.URLEncoder.encode(query, "UTF-8")}"
                                            VodParser.parseHome(Net.get(url), s.key).items
                                        } else emptyList()
                                    }
                                    if (fetched.isNotEmpty() && !stale()) {
                                        searchSiteCache[cacheKey] = SearchCache(System.currentTimeMillis(), fetched)
                                    }
                                    fetched
                                }
                                if (items.isNotEmpty() && !stale()) {
                                    // v132：结构化条件取回后就地过滤（year/type/area/-词）。
                                    val kept = if (parsedQuery.hasFilters) {
                                        applyBlocked(items).filter { v ->
                                            parsedQuery.accepts(v.name, v.year, v.type, v.area)
                                        }
                                    } else applyBlocked(items)
                                    // v91 健康度：请求成功即自愈，按有无结果记账（对齐上游 breaker）。
                                    SearchBreaker.recordSuccess(s.key)
                                    if (kept.isEmpty()) SearchBreaker.recordEmpty(s.key) else SearchBreaker.recordHit(s.key)
                                    sourceItems[s.key] = kept
                                    absorb(kept)
                                    sourceStats.add(
                                        com.misatv.compose.data.SearchSourceStat(
                                            key = s.key, name = s.displayName,
                                            status = if (kept.isEmpty()) "empty" else "ok", count = kept.size,
                                        )
                                    )
                                    RuntimeLog.log("Search", "站点命中 name=${s.name} count=${items.size}")
                                    onBatch?.invoke(snapshot())
                                } else if (!stale()) {
                                    // 请求成功但 0 条：也计入空源健康度（否则永远探测不到长期空源）。
                                    SearchBreaker.recordSuccess(s.key)
                                    SearchBreaker.recordEmpty(s.key)
                                    sourceStats.add(
                                        com.misatv.compose.data.SearchSourceStat(
                                            key = s.key, name = s.displayName, status = "empty", count = 0,
                                        )
                                    )
                                }
                                Unit
                            }.onFailure { e ->
                                // v91：单源 withTimeout 抛的 TimeoutCancellationException 也属于 CancellationException，
                                // 旧代码 `e !is CancellationException` 把它排除，导致超时坏源永远不熔断、每轮白等 40s。
                                // 只要不是本轮被主动作废(stale)，超时和网络异常都计入失败。
                                val isRoundCancel = stale() && e is CancellationException && e !is TimeoutCancellationException
                                if (!isRoundCancel && !stale()) {
                                    anyFailed = true
                                    SearchBreaker.recordFailure(s.key)
                                    sourceStats.add(
                                        com.misatv.compose.data.SearchSourceStat(
                                            key = s.key, name = s.displayName, status = "error", count = 0,
                                        )
                                    )
                                    RuntimeLog.warn("Search", "站点失败/超时 name=${s.name} api=${s.api.take(60)} err=${e.message}")
                                }
                            }.getOrElse { Unit }
                            if (s.type == 3 || s.spiderToken.isNotBlank()) slowDone.incrementAndGet()
                            else fastDone.incrementAndGet()
                            done.incrementAndGet()
                            emitProgress(finished = false, timedOut = false)

                            // 尾部收口：结果够用、快源全完成、只剩慢源时，再等 grace 就收口。
                            if (!stale() && merged.size >= SEARCH_TAIL_MIN &&
                                fastDone.get() >= fastTotal && slowDone.get() < slowTotal
                            ) {
                                launch {
                                    kotlinx.coroutines.delay(SEARCH_TAIL_GRACE_MS)
                                    if (!stale()) {
                                        RuntimeLog.log("Search", "尾部收口：结果已够且只剩慢源，不再等待")
                                        cancelRound()
                                    }
                                }
                            }
                        }
                    }
                    // 收口/取消信号到达时，取消所有在途 job（尾部收口与主动取消都走这里）。
                    val watcher = launch {
                        finishSignal.await()
                        jobs.forEach { it.cancel() }
                    }
                    jobs.awaitAll()
                    watcher.cancel()
                }
            }
        }.onFailure { e ->
            if (e is TimeoutCancellationException || e is CancellationException) {
                RuntimeLog.warn("Search", "达到 ${SEARCH_ROUND_BUDGET_MS / 1000}s 硬预算，收口已返回结果 keyword=$query")
            } else {
                RuntimeLog.error("Search", "搜索异常 keyword=$query", e)
            }
        }

        activeSearchCancel = null
        // v84：发送最终进度快照（含收口/超时标记），驱动结果卡片收起转圈。
        if (!stale()) emitProgress(finished = true, timedOut = cancelled.get())
        val result = snapshot()
        val final = if (result.isEmpty()) DemoCatalog.search(query) else result
        // 只缓存"干净"的一轮：无失败、非超时、未被取消。
        if (!anyFailed && !cancelled.get() && final.isNotEmpty()) {
            searchQueryCache[queryKey] = SearchCache(System.currentTimeMillis(), final)
            searchQueryItemsCache[queryKey] = synchronized(sourceItems) { LinkedHashMap(sourceItems) }
            if (searchQueryCache.size > 40) {
                val oldest = searchQueryCache.keys.first()
                searchQueryCache.remove(oldest)
                searchQueryItemsCache.remove(oldest)
            }
        }
        // v132：把本轮学到的源冷却状态落盘，重启后不再重打已知坏源。
        runCatching { prefs.searchBreakerJson = SearchBreaker.exportJson() }
        RuntimeLog.log(
            "Search", "完成 gen=$gen keyword=$query sites=${targets.size} done=${done.get()}/${targets.size} " +
                "results=${final.size} timeout=${cancelled.get()} cost=${System.currentTimeMillis() - t0}ms"
        )
        final
    }

    // ── 详情内存缓存：再次进入详情秒显，避免每次都等加固壳 45~90s ──────
    private data class DetailCacheEntry(val vod: Vod, val at: Long)
    private val detailMemory = java.util.LinkedHashMap<String, DetailCacheEntry>()
    private val detailCacheTtlMs = 5 * 60 * 1000L

    @Synchronized
    private fun readDetailMemory(id: String): Vod? {
        val e = detailMemory[id] ?: return null
        if (System.currentTimeMillis() - e.at > detailCacheTtlMs) return null
        return e.vod.takeIf { it.episodes.isNotEmpty() }
    }

    @Synchronized
    private fun writeDetailMemory(id: String, vod: Vod) {
        if (vod.episodes.isEmpty()) return
        detailMemory[id] = DetailCacheEntry(vod, System.currentTimeMillis())
        if (detailMemory.size > 40) {
            detailMemory.remove(detailMemory.entries.firstOrNull()?.key)
        }
    }

    /**
     * 详情加载。v109：内存缓存命中秒显（带剧集），后台静默刷新；
     * v83 对齐上游：整段带超时保护（JAR 源 90s / 其它 45s），
     * 卡住时返回原始 vod 而非永久挂起，让 UI 至少能展示已有信息。
     */
    suspend fun detail(vod: Vod): Vod = withContext(Dispatchers.IO) {
        // 缓存命中：直接秒显缓存内容，再后台刷新（stale-while-revalidate），不阻塞 UI。
        readDetailMemory(vod.id)?.let { cached ->
            launch {
                val fresh = fetchDetail(vod)
                if (fresh.episodes.isNotEmpty()) writeDetailMemory(vod.id, fresh)
            }
            return@withContext cached
        }
        val result = fetchDetail(vod)
        if (result.episodes.isNotEmpty()) writeDetailMemory(vod.id, result)
        result
    }

    /** 真正的详情网络/加固壳请求（从原 detail() 抽出）。 */
    private suspend fun fetchDetail(vod: Vod): Vod {
        val site = _sites.value.firstOrNull { it.key == vod.siteKey }
        if (site == null) return DemoCatalog.detail(vod.id) ?: vod
        val timeoutMs = if (site.spiderToken.isNotBlank() || site.type == 3) 90_000L else 45_000L
        return runCatching {
            withTimeout(timeoutMs) {
                if (prefs.remoteSpider && (spiderReady() || site.spiderToken.isNotBlank())) {
                    val ctx = SpiderContext(site.api, site.ext, site.type, site.canSearch, site.quickSearch != 0, site.filterable != 0)
                    val res = spider.call("detail", ctx, mapOf("id" to vod.id))
                    res.data?.let { VodParser.parseDetail(it, site.key).firstOrNull() }?.let { return@withTimeout it }
                }
                if (site.api.startsWith("http")) {
                    val url = "${site.api}${if (site.api.contains('?')) '&' else '?'}ac=detail&at=26&id=${java.net.URLEncoder.encode(vod.id, "UTF-8")}"
                    val text = Net.get(url)
                    VodParser.parseDetail(text, site.key).firstOrNull()?.let { return@withTimeout it }
                }
                vod
            }
        }.onFailure { e ->
            // v154：协程取消（用户已退出详情页）是正常生命周期，不记 warn 误导排查。
            if (e is kotlinx.coroutines.CancellationException) {
                RuntimeLog.log("Detail", "详情加载取消（页面已退出）name=${vod.name}，返回原始条目")
            } else {
                RuntimeLog.warn("Detail", "详情加载超时/失败 name=${vod.name} err=${e.message}，返回原始条目")
            }
        }.getOrDefault(vod)
    }

    /**
     * 取链结果。[needLogin] 为需要登录的网盘 provider（夸克/uc/百度/115/bili/…），
     * 供 UI 精准引导"去登录夸克"而不是笼统报错。
     */
    data class PlayOutcome(
        val url: String = "",
        val needLogin: String = "",
        val message: String = "",
        val headers: Map<String, String> = emptyMap(),
        // v123：上游 normalizeSpiderPlay 归一化结果（带默认值兼容既有调用）。
        /** 非 0=需要外部解析/网页嗅探，不能直连播放器。 */
        val parse: Int = 0,
        /** 磁力/电驴链接，交给上层 BT 引擎。 */
        val externalLink: String = "",
        // v126②：磁力解析结果（对齐上游 magnet.dart），供外部播放器接力/展示。
        val magnetInfo: MagnetInfo? = null,
    )

    /** 线路名/错误文案 -> 网盘 provider（v132 对齐上游 drive_line_hint.dart 全量规则）。 */
    fun detectDriveProvider(hint: String): String = DriveLineHints.detect(hint)?.provider ?: ""

    /** v132：线路是否「可选凭据」（B站：没登录也能播，只是画质受限），不能据此弹登录窗阻断播放。 */
    fun driveHintOptional(hint: String): Boolean = DriveLineHints.fromFlag(hint)?.optional ?: false

    suspend fun playUrl(vod: Vod, episode: Episode): PlayOutcome = withContext(Dispatchers.IO) {
        if (episode.url.startsWith("http")) {
            com.misatv.compose.RuntimeLog.log("Play", "剧集为直链，跳过 Spider: ${episode.url.take(160)}")
            // 直链自带请求头（推送分享链接 / 游客直链）要透传给播放器，否则 CDN 403。
            return@withContext PlayOutcome(url = episode.url, headers = episode.headers)
        }
        val site = _sites.value.firstOrNull { it.key == vod.siteKey } ?: run {
            com.misatv.compose.RuntimeLog.warn("Play", "播放失败：找不到站点 siteKey=${vod.siteKey}")
            return@withContext PlayOutcome(message = "找不到站点，请检查订阅")
        }
        val ctx = SpiderContext(site.api, site.ext, site.type, site.canSearch, site.quickSearch != 0, site.filterable != 0)
        // flag 必须用该集所属线路名（vod_play_from），硬编码"播放"会让加固壳取不到播放源。
        val flag = episode.flag.ifBlank { "播放" }
        com.misatv.compose.RuntimeLog.log("Play", "playerContent flag=$flag id=${episode.url.take(120)} api=${site.api}")
        // v83 对齐上游：取链带超时（JAR/加固壳 5min、type=3 90s、普通 45s），
        // 卡住时不再永久 buffering，返回诊断 outcome 让 UI 提示换线路。
        val playTimeoutMs = when {
            site.spiderToken.isNotBlank() -> 300_000L
            site.type == 3 -> 90_000L
            else -> 45_000L
        }
        val res = runCatching {
            withTimeout(playTimeoutMs) {
                spider.call("play", ctx, mapOf("id" to episode.url, "flag" to flag))
            }
        }.onFailure { e ->
            RuntimeLog.warn("Play", "playerContent 超时/失败 flag=$flag err=${e.message}")
        }.getOrNull() ?: return@withContext PlayOutcome(
            message = "取链超时（${playTimeoutMs / 1000}s），请换线路或稍后重试"
        )
        if (!res.errorMessage.isNullOrBlank()) {
            com.misatv.compose.RuntimeLog.error("Play", "playerContent 调用失败: ${res.errorMessage}")
        }
        val raw = res.data
        // v123：对齐上游 normalizeSpiderPlay——拆内联头、读 header 字段、识别网页播放页/
        // 磁力/电驴/video://。此前只用 VodParser.parsePlay 取裸 url，带鉴权头的站点会 403，
        // 网页播放页会被塞给播放器假播。
        val normalized = if (raw.isNullOrBlank()) {
            PlayResult(flag = flag, message = "蜘蛛没有返回播放地址")
        } else {
            normalizeSpiderPlay(raw, flag)
        }
        if (normalized.url.isNotBlank()) {
            com.misatv.compose.RuntimeLog.log(
                "Play",
                "播放地址: ${normalized.url.take(160)} headers=${normalized.headers.keys} parse=${normalized.parse}",
            )
            // 只有可直接播放（parse==0 且非外链）才送给播放器；parse!=0 交给下面的诊断分支提示换线路。
            if (normalized.canPlayDirectly) {
                // v126①：云播 HTML 分享页解包 + 图片地址拦截（对齐上游 play_page_unwrap.dart）。
                // 云播线路返回 /play/<id> 网页时提内嵌 m3u8；图片地址当播放地址时拦下提示换线路。
                val unwrapped = PlayPageUnwrap.unwrap(normalized)
                if (unwrapped.message.isNotBlank() && unwrapped.url == normalized.url) {
                    // 被判定为图片等、需要直接给用户的诊断。
                    return@withContext PlayOutcome(message = unwrapped.message)
                }
                // v131 上游 bili_dash_fallback.dart：壳下发 DASH(type=mpd) 时 Media3 无法解码，
                // 改用 B 站官方 fnval=1 接口取带音轨的单文件 mp4 直链；失败保留原路径。
                val playable = if (BiliDashFallback.looksLikeShellDash(unwrapped.url)) {
                    val fallback = try {
                        BiliDashFallback.resolve(unwrapped.url, flag = flag)
                    } catch (e: Throwable) {
                        RuntimeLog.warn("Play", "B站 DASH 回退异常: ${e.message}")
                        null
                    }
                    if (fallback != null && fallback.url.isNotBlank()) fallback else unwrapped
                } else unwrapped
                // v123：m3u8 去广告——拉取清单净化，真删了广告段才换成本地清洗后清单。
                val finalUrl = com.misatv.compose.player.M3u8PurifyBridge.purifyIfNeeded(
                    appContext(), playable.url, playable.headers,
                )
                // v147：加固壳本机 /chunk、/proxy 取流地址预热（对齐上游 warmUpLocalPlayUrl）。
                // 壳 native 层临时分片服务在 playerContent 返回后需要完成会话登记，
                // Media3 立即并发探测会触发竞态导致一直加载。起播前先 Range 探测首字节完成登记。
                if (com.misatv.compose.player.LocalChunkWarmUp.isLocalServe(finalUrl)) {
                    val warm = com.misatv.compose.player.LocalChunkWarmUp.warmUp(finalUrl, playable.headers)
                    RuntimeLog.log("Play", "本机取流预热 ok=${warm.ok} ${warm.detail} url=${finalUrl.take(120)}")
                }
                return@withContext PlayOutcome(
                    url = finalUrl,
                    headers = playable.headers,
                    message = if (playable !== unwrapped) "B站 DASH 已回退为 MP4 直链" else unwrapped.message,
                )
            }
            if (normalized.externalLink.isNotBlank()) {
                // v126②：磁力链接解析出 infoHash/显示名（对齐上游 magnet.dart），
                // 供上层外部播放器接力；Android 无内置 BT 引擎，仍以外部接力为准。
                val link = normalized.externalLink
                val magnet = if (link.startsWith("magnet:", ignoreCase = true)) parseMagnet(link) else null
                val msg = if (magnet != null) {
                    "磁力链接（infoHash ${magnet.infoHash.take(12)}…）请用外部 BT 播放器打开"
                } else {
                    normalized.message.ifBlank { "磁力/电驴链接" }
                }
                RuntimeLog.log("Play", "磁力链接解析: ${magnet?.infoHash ?: "非 magnet"} name=${magnet?.displayName.orEmpty()}")
                return@withContext PlayOutcome(
                    externalLink = link,
                    message = msg,
                    magnetInfo = magnet,
                )
            }
            // v125：parse!=0 网页播放页——调用站点配置的解析接口（parses[]）真正解析。
            // 上游顺序：JSON 接口(type 1/2) GET→POST → 网页接口(type 0) 嗅探 → 直嗅原址。
            // 本地 WebSniffer 是异步 WebView，无法在 suspend 链同步返回，这里只走 JSON 接口；
            // v134：hhplayer 原生解析不依赖 parses[]，故移除 site.parses 非空前置条件。
            if (!normalized.canPlayDirectly && normalized.parse != 0) {
                val resolved = try {
                    ParseService.resolve(site.parses, normalized.url, headers = normalized.headers)
                } catch (e: Throwable) {
                    RuntimeLog.warn("Parse", "解析接口异常: ${e.message}")
                    null
                }
                if (resolved != null && resolved.url.isNotBlank() && !ParseService.isErrorVideoUrl(resolved.url)) {
                    RuntimeLog.log("Parse", "解析成功 via=${resolved.via} url=${resolved.url.take(160)} headers=${resolved.headers.keys}")
                    // 解析结果也过一遍 m3u8 净化。
                    val finalUrl = com.misatv.compose.player.M3u8PurifyBridge.purifyIfNeeded(
                        appContext(), resolved.url, resolved.headers,
                    )
                    return@withContext PlayOutcome(url = finalUrl, headers = resolved.headers, message = "解析成功 · ${resolved.via}")
                }
            }
        }
        // v137：海绵源（csp_HmysGuard）两段取链兜底——对齐上游 hyms_native.dart。
        // 壳下发的 id 形如 collection_id@@@old_token@@@cur_time@@@vod_id，旧壳直接调
        // collection 只会拿到空 vod_url / 19 秒广告；这里用旧 token 换新 token 再取链，
        // 需要滑块时弹验证页并把 session 回填。只在常规解析失败后触发，不影响其它源。
        if (episode.url.contains("@@@")) {
            val hymsUrl = try {
                com.misatv.compose.spider.HymsNative.resolve(appContext(), episode.url)
            } catch (e: Throwable) {
                RuntimeLog.warn("Hyms", "原生取链异常: ${e.message}")
                null
            }
            if (!hymsUrl.isNullOrBlank()) {
                RuntimeLog.log("Play", "海绵源原生取链成功: ${hymsUrl.take(160)}")
                return@withContext PlayOutcome(url = hymsUrl, message = "海绵源原生取链")
            }
        }
        // v112：网盘免登录直链（游客态）兜底——对齐上游 JarSpiderService.resolveGuestDrivePlay。
        // 只在功能页开关打开时生效；壳没取到直链（典型是没绑网盘账号）才试，且仅认夸克/UC 分享。
        if (prefs.driveGuestLinks) {
            val guest = com.misatv.compose.spider.DriveGuest.resolveGuest(
                id = episode.url,
                flag = flag,
                episodeName = episode.name,
                enabled = true,
            )
            if (guest != null) {
                com.misatv.compose.RuntimeLog.log("Play", "免登录直链兜底命中: ${guest.url.take(160)} headers=${guest.headers.keys}")
                return@withContext PlayOutcome(url = guest.url, message = "游客态取链", headers = guest.headers)
            }
        }
        // 未解析出地址：判断是否需要网盘登录。
        val hintText = listOf(flag, raw.orEmpty(), res.errorMessage.orEmpty()).joinToString(" ")
        val need = detectDriveProvider(hintText)
        val authRequired = hintText.lowercase().let { it.contains("cookie") || it.contains("auth") || it.contains("登录") || it.contains("未配置") }
        com.misatv.compose.RuntimeLog.warn("Play", "playerContent 未解析出地址，raw=${raw?.take(200)} needLogin=$need parse=${normalized.parse}")
        // v132：B站等「可选凭据」线路不弹登录窗阻断播放（对齐上游 DriveLineHint.optional）。
        val optionalLine = driveHintOptional(flag)
        if (need.isNotBlank() && authRequired && !optionalLine) {
            return@withContext PlayOutcome(needLogin = need, message = raw.orEmpty())
        }
        // v123：归一化的诊断文案优先（网页播放页/占位视频等），否则回落原始 raw。
        val diagnostic = normalized.message.ifBlank { raw.orEmpty() }
        PlayOutcome(message = diagnostic, parse = normalized.parse)
    }

    private fun applyBlocked(list: List<Vod>): List<Vod> {
        // v138：内容过滤做实到上游 content_filter.dart 口径。
        // 从 prefs 构造 Settings：自定义词为空时用默认屏蔽词（R18/成人/伦理片…），
        // 这样「开关默认开」才真正生效（v117 只有两字段且无默认词，等于空转）。
        val settings = ContentFilter.Settings.fromStorage(
            prefs.contentFilterSettingsJson,
            enabledDefault = prefs.contentFilterEnabled,
        )
        if (!settings.active) return list
        return list.filterNot { v ->
            settings.blocksVod(
                name = v.name,
                remarks = v.remarks,
                type = v.type,
                area = v.area,
                tag = v.year,
                sourceName = v.sourceName,
            ) || settings.matches(v.description) || settings.matches(v.actor)
        }
    }

    fun toggleFavorite(vod: Vod) {
        val current = _favorites.value
        val wasFavorite = current.any { it.id == vod.id }
        val next = if (wasFavorite) current.filterNot { it.id == vod.id } else listOf(vod) + current
        _favorites.value = next
        prefs.favoritesJson = AppJson.encodeToString(next)
        // v136：维护收藏时间戳映射（供 SyncBundle 逐类 LWW）。删除时留墓碑时间，
        // 这样另一端更旧的同一条收藏不会被 resurrect。
        runCatching {
            val times = LinkedHashMap(favoriteTimes())
            times[SyncBundle.favoriteKey(vod)] = System.currentTimeMillis()
            prefs.favoriteTimesJson = AppJson.encodeToString(times)
        }
    }

    /** v136：读取收藏 key→updatedAt 映射。 */
    fun favoriteTimes(): Map<String, Long> = runCatching {
        val el = AppJson.parseToJsonElement(prefs.favoriteTimesJson)
        el.jsonObject.entries.associate { it.key to (it.value.jsonPrimitive.content.toLongOrNull() ?: 0L) }
    }.getOrDefault(emptyMap())

    /** v136：读取片头片尾 key→{记录, at} 映射（缺 at 的旧数据按 0 计）。 */
    fun skipEntries(): Map<String, SyncBundle.SkipEntry> = runCatching {
        val el = AppJson.parseToJsonElement(prefs.skipEntriesJson)
        el.jsonObject.entries.associate { (key, value) ->
            val obj = value.jsonObject
            val rec = runCatching {
                AppJson.decodeFromJsonElement(SkipSegments.Record.serializer(), obj["record"]!!)
            }.getOrDefault(SkipSegments.Record())
            val at = obj["at"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
            key to SyncBundle.SkipEntry(rec, at)
        }
    }.getOrDefault(emptyMap())

    fun isFavorite(id: String): Boolean = _favorites.value.any { it.id == id }

    fun addHistory(item: HistoryItem) {
        val next = (listOf(item) + _history.value.filterNot { it.vod.id == item.vod.id }).take(prefs.historyLimit)
        _history.value = next
        prefs.historyJson = AppJson.encodeToString(next)
    }

    // ── v119 按片精确片头片尾 ──
    /** 读取当前所有片头片尾记录。 */
    fun skipSegments(): Map<String, SkipSegments.Record> =
        runCatching { SkipSegments.fromJson(prefs.skipSegmentsJson) }.getOrDefault(emptyMap())

    /** 本集应生效的跳过设置（本集记录 → 资源默认）。 */
    fun resolveSkip(resource: String, episode: String): SkipSegments.Resolved? =
        SkipSegments.resolve(skipSegments(), resource, episode)

    /** 保存某集（或整资源）的片头片尾秒数。 */
    fun saveSkip(resource: String, episode: String, intro: Int, outro: Int, label: String, scopeAll: Boolean) {
        val next = SkipSegments.put(skipSegments(), resource, episode,
            SkipSegments.Segment(intro, outro), label, scopeAll)
        prefs.skipSegmentsJson = SkipSegments.toJson(next)
    }

    /** 清除某资源的全部跳过记录。 */
    fun clearSkipResource(resource: String) {
        val next = LinkedHashMap(skipSegments()); next.remove(resource)
        prefs.skipSegmentsJson = SkipSegments.toJson(next)
    }

    /** 导入 JSON（同键覆盖，其余保留），返回导入条数。 */
    fun importSkipSegments(text: String): Int {
        val incoming = SkipSegments.fromJson(text)
        if (incoming.isEmpty()) throw IllegalArgumentException("片头片尾文件格式不正确")
        val merged = LinkedHashMap(skipSegments()); merged.putAll(incoming)
        prefs.skipSegmentsJson = SkipSegments.toJson(merged)
        return incoming.size
    }

    fun exportSkipSegments(): String = prefs.skipSegmentsJson.ifBlank { "{}" }

    fun clearSkipSegments() { prefs.skipSegmentsJson = "{}" }

    fun clearHistory() {
        // v125：写全局清空墓碑（版本号最大），之后导入旧快照也不会回灌。
        val now = System.currentTimeMillis()
        prefs.historyClearVersion = HistorySync.Version.of(now, "local:clear")
        _history.value = emptyList()
        prefs.historyJson = "[]"
    }

    /** 追片页单条历史右侧 X 删除：按 vod.id 精确移除，不影响其它记录。 */
    fun removeHistory(vodId: String) {
        val removed = _history.value.firstOrNull { it.vod.id == vodId }
        val next = _history.value.filterNot { it.vod.id == vodId }
        // v125：为删除的条目写墓碑，导入含该条目的旧快照时不再复活。
        if (removed != null) {
            val tombstones = historyTombstones().toMutableMap()
            val version = HistorySync.Version.of(System.currentTimeMillis(), "local:del:${removed.key}")
            // 仅当新版本更大才覆盖，保证幂等。
            val old = tombstones[removed.key]
            if (old == null || HistorySync.Version.compare(version, old) > 0) tombstones[removed.key] = version
            saveHistoryTombstones(tombstones)
        }
        _history.value = next
        prefs.historyJson = AppJson.encodeToString(next)
    }

    fun addDownload(item: DownloadItem) {
        _downloads.value = listOf(item) + _downloads.value
        persistDownloads()
    }

    /** 下载进度/状态回填（播放器下载当前视频，对齐上游 video_download_task）。 */
    fun updateDownload(title: String, state: String, progress: Float) {
        var changed = false
        _downloads.value = _downloads.value.map {
            if (it.title == title) { changed = true; it.copy(state = state, progress = progress) } else it
        }
        if (changed) persistDownloads()
    }

    fun removeDownload(title: String) {
        _downloads.value = _downloads.value.filterNot { it.title == title }
        persistDownloads()
    }

    private fun persistDownloads() {
        runCatching { prefs.downloadsJson = AppJson.encodeToString(_downloads.value) }
    }
}
