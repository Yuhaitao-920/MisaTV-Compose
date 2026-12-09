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

    /** 网盘登录成功后自增，触发播放器重新解析播放地址（此时 Cookie 已注入加固壳）。 */
    var playRetryTick: Int by mutableStateOf(0)

    /** 已因 needLogin 自动跳过登录页的剧集 key，避免从登录页返回后反复自动跳转导致横竖屏死循环。 */
    var autoLoginJumpKey: String by mutableStateOf("")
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
        // 秒显上次缓存的首页内容，不等加固壳 native 解包（约 16 秒）。
        repo.cachedHome(site?.key)?.let { home = it }
        val shellBlocked = repo.shellAutoLoadBlocked()
        // 屏蔽只影响自动解包；有缓存就静默显示缓存，不用红色错误页吓人。
        // 只有完全没有缓存时才给出可操作的温和提示。
        if (shellBlocked && site?.api?.startsWith("csp_") == true && home.items.isEmpty()) {
            homeError = "加固壳暂未就绪，点「重试」加载，或到 设置 → Spider 手动加载 JAR。"
        }
        // 冷启动：加固壳 native 解包放到后台，就绪后再静默刷新成最新内容。
        // 若上次解包把进程打挂，这次只显示缓存，不再自动解包造成闪退循环。
        viewModelScope.launch {
            if (!shellBlocked && site?.api?.startsWith("csp_") == true &&
                repo.prefs.remoteSpider && !repo.spiderReady()
            ) {
                spiderBusy = true
                runCatching { repo.ensureSpider() }
                spiderBusy = false
                // JAR 就绪后静默刷新首页（此时 shellPending 已解除）。
                loadHome(force = true)
            }
            // 冷启动恢复网盘凭据并注入加固壳（Guard 首次取链时读到正确 Cookie）。
            runCatching { repo.applyStoredDriveCookies() }
        }
    }

    /**
     * 导入订阅后：先把站点切到第一个并秒显缓存，加固壳解包放到后台，
     * 就绪后静默刷新成最新内容。导入按钮不再被 16 秒解包卡住。
     */
    fun afterImport() = viewModelScope.launch {
        // 导入订阅是用户主动行为：放宽本进程的自动恢复限制（新订阅可能换了 JAR/md5）。
        repo.allowShellAutoLoad()
        site = repo.sites.value.firstOrNull()
        repo.cachedHome(site?.key)?.let { home = it }
        if (!repo.shellAutoLoadBlocked() && site?.api?.startsWith("csp_") == true &&
            repo.prefs.remoteSpider && !repo.spiderReady()
        ) {
            spiderBusy = true
            runCatching { repo.ensureSpider() }
            spiderBusy = false
        }
        loadHome(force = true)
    }

    /** 首页「重试」：用户主动要求 = 解除屏蔽并重新解包（单次屏蔽期间也需要能恢复）。 */
    fun retryShell() = viewModelScope.launch {
        repo.allowShellAutoLoad()
        homeError = null
        if (site?.api?.startsWith("csp_") == true && repo.prefs.remoteSpider && !repo.spiderReady()) {
            spiderBusy = true
            runCatching { repo.ensureSpider() }
            spiderBusy = false
        }
        loadHome(force = true)
    }

    /** 设置页手动加载 JAR：统一在这里管理忙碌状态与刷新，避免 UI 直接调 repo。 */
    fun loadSpider(token: String) = viewModelScope.launch {
        // 用户手动点击加载 = 明确授权重试，解除上次的闪退保护。
        repo.allowShellAutoLoad()
        homeError = null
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
        // v26：用户主动切站点属于明确授权——即使 v25 因 native 崩溃屏蔽了自动加载，
        // 这里也要解除屏蔽并后台重试解包。否则切到 csp_ 站点时 JAR 永远是 idle，
        // 首页抛「站点没有返回内容 · 加固壳 JAR 状态：idle」红色错误页（真实日志已复现）。
        // 解包串行由 SpiderManager.prepare 的 synchronized(lock) 保证，不会并发 System.load。
        // 不在此处直接调 loadHome()：HomePage 的 LaunchedEffect 监听 site/category/page 变化统一触发。
        if (next != null && next.api.startsWith("csp_") && repo.prefs.remoteSpider && !repo.spiderReady()) {
            repo.allowShellAutoLoad()
            homeError = null
            viewModelScope.launch {
                spiderBusy = true
                runCatching { repo.ensureSpider() }
                spiderBusy = false
                // JAR 就绪后强制刷新一次：LaunchedEffect 那次可能因 shellPending 命中缓存，
                // force 确保拿到新站点的真实数据而不是停留在旧缓存。
                loadHome(force = true)
            }
        }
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

    fun loadHome(force: Boolean = false) = viewModelScope.launch {
        // 加固壳站点未就绪且已有缓存：先显示缓存，跳过会阻塞 ~16 秒的 home() 调用。
        val shellPending = site != null && site!!.api.startsWith("csp_") &&
            repo.prefs.remoteSpider && !repo.spiderReady()
        // 内存缓存（覆盖所有分类/分页，TTL 5 分钟）：切站点/切分类/翻页秒开。
        val cached = repo.cachedHome(site?.key, category, page)
        if (!force && cached != null) {
            // 非强制刷新命中缓存：直接秒显，不再打网络。过期缓存在 cachedHome 里已过滤。
            home = cached
            homeError = null
            return@launch
        }
        // force（如 prepare 完成后刷新）或缓存未命中：先显示缓存占位，再后台取最新，避免白屏等待。
        if (cached != null) {
            home = cached
            homeError = null
        }
        // shellPending 且有缓存：不发起会阻塞 16 秒解包的 home() 调用，只显示缓存。
        if (shellPending && cached != null) return@launch
        homeLoading = true
        if (cached == null) homeError = null
        runCatching { repo.home(site, category, page) }
            .onSuccess {
                home = it
                repo.cacheHome(site?.key, category, page, it)
            }
            .onFailure { error ->
                // 网络失败时回退到缓存，不让用户对着空白页。
                cached?.let {
                    home = it
                    homeError = null
                } ?: run { homeError = error.message ?: "加载失败" }
            }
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
