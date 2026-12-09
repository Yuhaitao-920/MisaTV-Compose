package com.misatv.compose.ui

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.misatv.compose.data.Category
import com.misatv.compose.data.DemoCatalog
import com.misatv.compose.data.Episode
import com.misatv.compose.data.HistoryItem
import com.misatv.compose.data.HomeResult
import com.misatv.compose.data.LiveChannel
import com.misatv.compose.data.Repository
import com.misatv.compose.data.SiteConfig
import com.misatv.compose.data.Vod
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val repo = Repository.get(app)

    var site: SiteConfig? by mutableStateOf(null)
    var category: String by mutableStateOf("推荐")
    var page: Int by mutableStateOf(1)
    var home: HomeResult by mutableStateOf(DemoCatalog.home("推荐"))
    var homeLoading: Boolean by mutableStateOf(false)
    var homeError: String? by mutableStateOf(null)
    /** 加固壳 JAR 初始化期间为 true：此时壳会弹本地代理提示，隐藏状态栏避免重叠。 */
    var spiderBusy: Boolean by mutableStateOf(false)

    // 主题配置提升为 Compose State，改色/改模式即时重组生效（prefs 本身不触发重组）。
    // 用自定义 setter 的委托：属性赋值同时持久化到 prefs，避免与 by 生成的 setter JVM 签名冲突。
    var seedColor: Int by androidx.compose.runtime.mutableStateOf(repo.prefs.seedColor)
    var themeMode: Int by androidx.compose.runtime.mutableStateOf(repo.prefs.themeMode)
    var navSize: Int by androidx.compose.runtime.mutableStateOf(repo.prefs.navSize)
    var immersiveMode: Boolean by androidx.compose.runtime.mutableStateOf(repo.prefs.immersiveMode)

    fun updateSeedColor(value: Int) { seedColor = value; repo.prefs.seedColor = value }
    fun updateThemeMode(value: Int) { themeMode = value; repo.prefs.themeMode = value }
    fun updateNavSize(value: Int) { navSize = value; repo.prefs.navSize = value }
    fun updateImmersiveMode(value: Boolean) { immersiveMode = value; repo.prefs.immersiveMode = value }

    var searchText: String by mutableStateOf("")
    var searchResults: List<Vod> by mutableStateOf(emptyList())
    var searchLoading: Boolean by mutableStateOf(false)
    var searchScopeSite: Boolean by mutableStateOf(false)
    var searchHistory: List<String> by mutableStateOf(loadSearchHistory())
    var searchScopeSites: List<SiteConfig> by mutableStateOf(emptyList())

    private fun loadSearchHistory(): List<String> = runCatching {
        val arr = kotlinx.serialization.json.Json.parseToJsonElement(repo.prefs.searchHistoryJson) as? kotlinx.serialization.json.JsonArray
        arr?.map { (it as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty() }?.filter { it.isNotBlank() } ?: emptyList()
    }.getOrDefault(emptyList())

    fun addSearchHistory(keyword: String) {
        val k = keyword.trim()
        if (k.isEmpty()) return
        searchHistory = (listOf(k) + searchHistory.filter { it != k }).distinct().take(12)
        repo.prefs.searchHistoryJson = kotlinx.serialization.json.Json.encodeToString(searchHistory)
    }

    fun clearSearchHistory() {
        searchHistory = emptyList()
        repo.prefs.searchHistoryJson = "[]"
    }

    var detail: Vod? by mutableStateOf(null)
    var detailLoading: Boolean by mutableStateOf(false)

    var liveGroup: String by mutableStateOf("全部")
    /** 订阅 lives/live 解析出的真实频道；不再使用 demo:// 假数据。 */
    var liveChannels: List<LiveChannel> by mutableStateOf(emptyList())
    var liveLoading: Boolean by mutableStateOf(false)
    var liveError: String by mutableStateOf("")
    var liveChannel: LiveChannel? by mutableStateOf(null)

    fun loadLiveChannels(force: Boolean = false) {
        if (liveLoading || (liveChannels.isNotEmpty() && !force)) return
        liveLoading = true
        liveError = ""
        viewModelScope.launch {
            repo.loadLiveChannels()
                .onSuccess { channels ->
                    liveChannels = channels
                    if (channels.isEmpty()) liveError = "订阅里没有直播源，请先导入包含 lives/live 的订阅"
                }
                .onFailure { liveError = "直播源加载失败：${it.message}" }
            liveLoading = false
        }
    }
    var currentEpisode: Episode? by mutableStateOf(null)
    var pendingSearch: String? by mutableStateOf(null)
    /** 取链时发现需要登录的网盘 provider（如 quark），由播放页设置、登录页消费。 */
    var pendingLoginProvider: String by mutableStateOf("")
    /**
     * 订阅地址输入框内容提升到 VM：无论从主页站点胶囊/设置页哪个入口进入，
     * 导航重建或输入法弹出都不会丢失已输入内容（修复"要输两遍"）。
     */
    var subscriptionInput: String by mutableStateOf(repo.prefs.subscriptionUrl)
    /**
     * 从首页站点弹窗的搜索框直接粘贴订阅地址并点「导入订阅」时置位，
     * 订阅页首次进入即自动提交，彻底避免"输一次跳过去还要再输一次"。
     */
    var subscriptionAutoImport: Boolean by mutableStateOf(false)

    init {
        // 一次性迁移：v11 起默认浅色绿主题以对齐上游首页视觉，只应用一次。
        if (!repo.prefs.lightThemeMigrated) {
            repo.prefs.themeMode = 2
            themeMode = 2
            repo.prefs.lightThemeMigrated = true
        }
        site = repo.sites.value.firstOrNull()
        // 冷启动自动恢复加固壳 JAR（内存态丢失），恢复完成后再加载首页。
        viewModelScope.launch {
            spiderBusy = true
            runCatching { repo.ensureSpider() }
            // 冷启动恢复网盘凭据并注入加固壳（Guard 首次取链时读到正确 Cookie）。
            runCatching { repo.applyStoredDriveCookies() }
            spiderBusy = false
            loadHome()
        }
    }

    /** 设置页手动加载 JAR：统一在这里管理忙碌状态与刷新，避免 UI 直接调 repo。 */
    fun loadSpider(token: String) = viewModelScope.launch {
        spiderBusy = true
        runCatching { repo.prepareSpider(token) }
        spiderBusy = false
        loadHome()
    }

    fun switchSite(next: SiteConfig?) {
        com.misatv.compose.RuntimeLog.log("Site", "切换站点 -> ${next?.displayName ?: "无"} api=${next?.api?.take(80) ?: "-"}")
        site = next
        category = "推荐"
        page = 1
        // 不在这里调 loadHome()：HomePage 的 LaunchedEffect 监听 site/category/page 变化，
        // 会统一触发一次加载，避免双重并发导致 homeLoading 状态竞态。
    }

    fun switchCategory(next: String) {
        category = next
        page = 1
        loadHome()
    }

    fun switchPage(next: Int) {
        page = next.coerceIn(1, home.pageCount)
        loadHome()
    }

    fun loadHome() = viewModelScope.launch {
        homeLoading = true
        homeError = null
        runCatching { repo.home(site, category, page) }
            .onSuccess { home = it }
            .onFailure { homeError = it.message ?: "加载失败" }
        homeLoading = false
    }

    fun search(query: String) = viewModelScope.launch {
        searchText = query
        if (query.isBlank()) {
            searchResults = emptyList()
            return@launch
        }
        addSearchHistory(query)
        searchLoading = true
        runCatching { repo.search(query, if (searchScopeSite) site else null) }
            .onSuccess { searchResults = it }
            .onFailure { searchResults = emptyList() }
        searchLoading = false
    }

    suspend fun loadDetail(vod: Vod): Vod {
        detailLoading = true
        val result = runCatching { repo.detail(vod) }.getOrDefault(vod)
        detail = result
        detailLoading = false
        return result
    }

    fun saveProgress(vod: Vod, episode: Int, position: Long, duration: Long) {
        repo.addHistory(HistoryItem(vod, episode, position, duration))
    }

    fun requestSearch(query: String) {
        pendingSearch = query
    }
}
