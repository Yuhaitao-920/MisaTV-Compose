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
import com.misatv.compose.danmaku.DanmakuCandidate
import com.misatv.compose.danmaku.DanmakuItem
import com.misatv.compose.danmaku.DanmakuService
import com.misatv.compose.danmaku.DanmakuSettings
import com.misatv.compose.subtitle.SubtitleCandidate
import com.misatv.compose.subtitle.SubtitleChoicesException
import com.misatv.compose.subtitle.SubtitleCue
import com.misatv.compose.subtitle.SubtitleParser
import com.misatv.compose.subtitle.SubtitleQuery
import com.misatv.compose.subtitle.SubtitleService
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val repo = Repository.get(app)

    var site: SiteConfig? by mutableStateOf(null)
    var category: String by mutableStateOf("推荐")
    var page: Int by mutableStateOf(1)
    var home: HomeResult by mutableStateOf(DemoCatalog.home("推荐"))

    /**
     * v103：分类条是「站点级元数据」，不是某个分类的内容。categoryContent 响应只含
     * 视频列表、不含 class 字段，加固壳站点偶尔 home 也返回空（dataLen=52）——此时若用
     * home=it 直接覆盖，分类条会被清空；若借用当前 home.categories（v102 的 bug）则会
     * 跨站串数据（花卷站显示豆瓣的"热门电影/热播剧集"）。
     * 正解：按站点 key 从 repo 持久化缓存取本站点上次成功的分类兜底，绝不跨站借用。
     */
    private fun withRememberedCategories(key: String?, fresh: HomeResult): HomeResult {
        if (fresh.categories.isNotEmpty()) {
            repo.rememberCategories(key, fresh.categories)
            return fresh
        }
        val mine = repo.categoriesOf(key)
        return if (mine.isEmpty()) fresh else fresh.copy(categories = mine)
    }

    var homeLoading: Boolean by mutableStateOf(false)
    /** v98 对齐上游 _revalidating：缓存命中后后台刷新时显示缓存内容 + 小转圈，不显示骨架屏。 */
    var homeRevalidating: Boolean by mutableStateOf(false)
    var homeError: String? by mutableStateOf(null)

    // 沉浸式首页「分类货架」：按上游 immersive_home_page.dart 的 _loadCategoryShelves，
    // 取前 2 个分类各拉一页，拼成横向货架（加载完成后追加到沉浸式首页）。
    data class CategoryShelf(val title: String, val items: List<Vod>)
    var categoryShelves: List<CategoryShelf> by mutableStateOf(emptyList())

    /** 加载前 N 个分类的内容货架（仅沉浸式首页调用；失败静默跳过，不影响主货架）。 */
    fun loadCategoryShelves(limit: Int = 2) = viewModelScope.launch {
        val s = site ?: return@launch
        val classes = home.categories.filter { it.id.isNotBlank() && it.name.isNotBlank() }.take(limit)
        val built = mutableListOf<CategoryShelf>()
        for (cls in classes) {
            runCatching { repo.home(s, cls.id, 1) }
                .onSuccess { if (it.items.isNotEmpty()) built += CategoryShelf(cls.name, it.items.take(20)) }
        }
        categoryShelves = built
    }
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

    // v84 对齐上游沉浸式搜索页：逐源进度 + 锁定站点 + 源标签筛选。
    /** 逐源搜索进度快照（结果统计卡片数据源）。 */
    var searchProgress: com.misatv.compose.data.SearchProgress? by mutableStateOf(null)
    /** 从首页「仅搜索当前站点」进入时锁定的站点 key；null = 全源搜索。 */
    var pinnedSiteKey: String? by mutableStateOf(null)
    /** 结果卡片里点选的源标签 key；null = 全部。 */
    var filterSourceKey: String? by mutableStateOf(null)
    /** 锁定站点展示名（避免反复查表）。 */
    val pinnedSiteName: String
        get() = pinnedSiteKey?.let { key -> repo.sites.value.firstOrNull { it.key == key }?.displayName ?: key } ?: ""

    /** 结果页当前可见结果：选中源标签时只看该源的原始命中，否则全部聚合结果。 */
    val visibleSearchResults: List<Vod>
        get() {
            val key = filterSourceKey ?: return searchResults
            return searchProgress?.sourceItems?.get(key)
                ?: searchResults.filter { it.siteKey == key }.ifEmpty { searchResults }
        }

    private fun loadSearchHistory(): List<String> = runCatching {
        val arr = kotlinx.serialization.json.Json.parseToJsonElement(repo.prefs.searchHistoryJson) as? kotlinx.serialization.json.JsonArray
        arr?.map { (it as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty() }?.filter { it.isNotBlank() } ?: emptyList()
    }.getOrDefault(emptyList())

    fun addSearchHistory(keyword: String) {
        val k = keyword.trim()
        if (k.isEmpty()) return
        // 无痕模式：不写入搜索历史。
        if (repo.prefs.incognito) return
        searchHistory = (listOf(k) + searchHistory.filter { it != k }).distinct().take(12)
        repo.prefs.searchHistoryJson = kotlinx.serialization.json.Json.encodeToString(searchHistory)
    }

    fun clearSearchHistory() {
        searchHistory = emptyList()
        repo.prefs.searchHistoryJson = "[]"
    }

    var detail: Vod? by mutableStateOf(null)
    var detailLoading: Boolean by mutableStateOf(false)

    /** v125：网盘目录浏览入口条目（进入 folderBrowse 路由）。 */
    var folderRoot: Vod? by mutableStateOf(null)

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

    /** 网盘登录成功后置位：播放页据此立即恢复横屏全屏（登录页曾强制竖屏）。 */
    var resumeFullscreenAfterLogin: Boolean by mutableStateOf(false)

    /** 本次进入网盘登录是否由播放流程触发；登录成功后需要回到播放页并恢复横屏。 */
    var loginForPlay: Boolean by mutableStateOf(false)

    /** v120 设备流转：本集为接收方临时直链，不写观看历史与断点（对齐上游 ephemeral）。 */
    var flowEphemeral: Boolean by mutableStateOf(false)

    /** v127 蜘蛛 action：配置中心 / 扫码登录要打开的内置网页。 */
    var spiderWeb: com.misatv.compose.spider.SpiderWeb? by mutableStateOf(null)

    /** v120 设备流转：服务开关状态（Compose 可见），FeaturesPage 切换时同步。 */
    var flowReceiveOn: Boolean by mutableStateOf(repo.prefs.flowReceive)

    /** 打开/关闭设备流转接收服务。 */
    fun setFlowReceive(on: Boolean) {
        repo.prefs.flowReceive = on
        flowReceiveOn = on
        if (on) {
            val r = com.misatv.compose.data.FlowReceiver.start(getApplication())
            com.misatv.compose.RuntimeLog.log("FlowReceiver", "用户开启：$r")
        } else {
            com.misatv.compose.data.FlowReceiver.stop()
        }
    }

    /** v120 设备流转：从载荷合成临时 Vod + 直链 Episode 并用直链起播（不查本地订阅）。 */
    fun playIncomingFlow(payload: com.misatv.compose.data.FlowReceiver.FlowPayload) {
        val ep = Episode(
            name = payload.episodeName.ifBlank { "流转播放" },
            url = payload.url,
            flag = payload.flag.ifBlank { "流转" },
            headers = payload.headers,
        )
        val vod = Vod(
            id = payload.vodId.ifBlank { payload.vodName },
            name = payload.vodName.ifBlank { "设备流转" },
            pic = payload.pic,
            episodes = listOf(ep),
            siteKey = "__flow__",
            sourceName = payload.sourceName.ifBlank { payload.fromDevice },
        )
        detail = vod
        currentEpisode = ep
        flowEphemeral = true
        com.misatv.compose.RuntimeLog.log("FlowReceiver", "流转起播：${vod.name} ${payload.positionMs}ms")
    }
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

    // ── 弹幕（对齐上游 DanmakuService + DanmakuSettings）──
    private val danmakuService by lazy { DanmakuService { danmakuSettings } }
    var danmakuSettings: DanmakuSettings by mutableStateOf(
        DanmakuSettings.fromJsonString(repo.prefs.danmakuSettingsJson)
    )
        private set
    /** 当前影片加载出来的弹幕条目（喂给播放器 DanmakuOverlay）。 */
    var danmakuItems: List<DanmakuItem> by mutableStateOf(emptyList())
    /** 当前影片的弹幕搜索候选（弹幕源选择面板用）。 */
    var danmakuCandidates: List<DanmakuCandidate> by mutableStateOf(emptyList())
    var danmakuLoading: Boolean by mutableStateOf(false)
    var danmakuStatus: String by mutableStateOf("")

    fun updateDanmakuSettings(newSettings: DanmakuSettings) {
        danmakuSettings = newSettings
        repo.prefs.danmakuSettingsJson = newSettings.toJsonString()
    }

    /** 按片名搜索弹幕候选：成功取第一条候选直接拉弹幕。 */
    fun loadDanmaku(title: String, ep: String = "") = viewModelScope.launch {
        if (title.isBlank()) return@launch
        danmakuLoading = true
        danmakuStatus = "正在搜索弹幕…"
        danmakuItems = emptyList()
        val candidates = danmakuService.search(title, ep)
        danmakuCandidates = candidates
        if (candidates.isEmpty()) {
            danmakuStatus = "未找到弹幕源"
            danmakuLoading = false
            return@launch
        }
        danmakuStatus = "正在加载弹幕…"
        val items = danmakuService.fetch(candidates.first())
        danmakuItems = items
        danmakuStatus = if (items.isEmpty()) "弹幕加载失败" else "已加载 ${items.size} 条弹幕"
        danmakuLoading = false
    }

    /** 用户手动选择某条弹幕候选。 */
    fun selectDanmakuCandidate(candidate: DanmakuCandidate) = viewModelScope.launch {
        danmakuLoading = true
        danmakuStatus = "正在加载弹幕…"
        val items = danmakuService.fetch(candidate)
        danmakuItems = items
        danmakuStatus = if (items.isEmpty()) "弹幕加载失败" else "已加载 ${items.size} 条弹幕"
        danmakuLoading = false
    }

    fun clearDanmaku() {
        danmakuItems = emptyList()
        danmakuStatus = ""
    }

    // ── 外挂字幕（对齐上游 SubtitleService + subtitle_panel）──
    private val subtitleService by lazy {
        SubtitleService(
            assrtTokenProvider = { repo.prefs.assrtToken },
            customApisProvider = { repo.prefs.customSubtitleApis },
            prefsProvider = { repo.prefs },
        )
    }
    var subtitleCues: List<SubtitleCue> by mutableStateOf(emptyList())
    var subtitleName: String by mutableStateOf(repo.prefs.subtitleName)
    var subtitleCandidates: List<SubtitleCandidate> by mutableStateOf(emptyList())
    var subtitlePackageChoices: List<com.misatv.compose.subtitle.SubtitleChoice> by mutableStateOf(emptyList())
    var subtitleLoading: Boolean by mutableStateOf(false)
    var subtitleStatus: String by mutableStateOf("")
    /** v124：当前字幕的体检徽标（如「疑似摘要（36s/条）」），空串表示正常/未检出。 */
    var subtitleHealthBadge: String by mutableStateOf("")
    /** 待用户从包内多条里选择的候选（选择时回填）。 */
    private var pendingSubtitleCandidate: SubtitleCandidate? = null
    /** v130：当前字幕记忆的 resource/episode（下载时确定，选条目/关闭时复用）。 */
    private var pendingSubtitleResource: String = ""
    private var pendingSubtitleEpisode: String = ""

    /** v130：按 resource|episode 从包缓存召回上次选的字幕（零网络）。 */
    fun recallSubtitleFor(resource: String, episode: String): com.misatv.compose.subtitle.SubtitleFile? =
        subtitleService.recallChoice(resource, episode)

    /** v130：召回命中后挂载（按集隔离，覆盖冷启动恢复的全局字幕）。 */
    fun applySubtitleForRecall(name: String, text: String) {
        if (text.isBlank() || subtitleName == name) return
        applySubtitleFile(name, text)
        subtitleStatus = "已按上次选择挂载字幕：$name"
    }

    /** 冷启动恢复上次字幕正文。 */
    fun restoreSubtitle() {
        val content = repo.prefs.subtitleContent
        if (content.isNotBlank() && subtitleCues.isEmpty()) {
            subtitleCues = SubtitleParser.parse(repo.prefs.subtitleName, content)
            subtitleHealthBadge = com.misatv.compose.subtitle.inspectSubtitleHealth(content).badge
        }
    }

    fun searchSubtitles(query: SubtitleQuery, refresh: Boolean = false) = viewModelScope.launch {
        subtitleLoading = true
        subtitleStatus = "正在搜索字幕…"
        val result = subtitleService.search(query, refresh)
        subtitleCandidates = result
        subtitleStatus = if (result.isEmpty()) "没有搜到字幕（assrt 未配置 token 时会跳过该源）" else "找到 ${result.size} 条字幕"
        subtitleLoading = false
    }

    /** 下载并应用字幕；包内多条时弹出选择列表。 */
    fun downloadSubtitle(c: SubtitleCandidate, videoName: String, ep: String) = viewModelScope.launch {
        subtitleLoading = true
        subtitleStatus = "正在下载字幕…"
        pendingSubtitleResource = videoName
        pendingSubtitleEpisode = ep
        try {
            val file = subtitleService.download(c, videoName, ep)
            applySubtitleFile(file.name, file.text)
            // v130：记住本集选了哪条（provider/id/name），下次按集零网络召回。
            subtitleService.rememberChoice(videoName, ep, c.providerId, c.id, file.name)
            subtitlePackageChoices = emptyList()
            subtitleStatus = "已挂载字幕：${file.name}"
        } catch (e: SubtitleChoicesException) {
            pendingSubtitleCandidate = c
            subtitlePackageChoices = e.choices
            subtitleStatus = "压缩包内有 ${e.choices.size} 条字幕，请选择"
        } catch (e: Exception) {
            subtitleStatus = e.message ?: "字幕下载失败"
        }
        subtitleLoading = false
    }

    /** 用户从包内多条里选中一条。 */
    fun pickSubtitleChoice(choice: com.misatv.compose.subtitle.SubtitleChoice) {
        applySubtitleFile(choice.name, choice.text)
        // v130：记住包内选择的条目名（命中同一候选的缓存）。
        pendingSubtitleCandidate?.let { c ->
            subtitleService.rememberChoice(pendingSubtitleResource, pendingSubtitleEpisode, c.providerId, c.id, choice.name)
        }
        subtitlePackageChoices = emptyList()
        pendingSubtitleCandidate = null
        subtitleStatus = "已挂载字幕：${choice.name}"
    }

    private fun applySubtitleFile(name: String, text: String) {
        subtitleCues = SubtitleParser.parse(name, text)
        subtitleName = name
        repo.prefs.subtitleName = name
        repo.prefs.subtitleContent = text
        // v124：字幕健康体检——识别「AI 摘要/36 秒一条」假字幕，避免用户以为字幕对不上。
        subtitleHealthBadge = com.misatv.compose.subtitle.inspectSubtitleHealth(text).badge
    }

    fun clearSubtitle() {
        // v130：用户主动关闭字幕 → 清掉本集记忆，避免下次又自动挂载回来。
        if (pendingSubtitleResource.isNotBlank() || pendingSubtitleEpisode.isNotBlank()) {
            subtitleService.forgetChoice(pendingSubtitleResource, pendingSubtitleEpisode)
        }
        subtitleCues = emptyList()
        subtitleName = ""
        repo.prefs.subtitleName = ""
        repo.prefs.subtitleContent = ""
        subtitleStatus = ""
        subtitleHealthBadge = ""
    }

    init {
        // 一次性迁移：v11 起默认浅色绿主题以对齐上游首页视觉，只应用一次。
        if (!repo.prefs.lightThemeMigrated) {
            repo.prefs.themeMode = 2
            themeMode = 2
            repo.prefs.lightThemeMigrated = true
        }
        // 恢复上次切换的站点：优先 prefs.selectedSiteKey，找不到（订阅换了站点）再回退第一个。
        // 修复「切站点后关闭软件再打开又变回原始站点」的问题。
        val savedKey = repo.prefs.selectedSiteKey
        site = repo.sites.value.firstOrNull { it.key == savedKey } ?: repo.sites.value.firstOrNull()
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
            // v87：旧版把 14 个对象 ext 的站点丢了（97→83），升级后按订阅静默补齐一次。
            repo.repairSitesOnce()
            if (!shellBlocked && site?.api?.startsWith("csp_") == true &&
                repo.prefs.remoteSpider && !repo.spiderReady()
            ) {
                spiderBusy = true
                runCatching { repo.ensureSpider() }
                spiderBusy = false
                // v100：JAR 就绪后静默刷新（此时 shellPending 已解除）。缓存已秒显，
                // silent=true 让这次刷新不显示"正在后台更新…"转圈——消除"重启还在加载"的错觉。
                loadHome(force = true, silent = true)
            }
            // 冷启动恢复网盘凭据并注入加固壳（Guard 首次取链时读到正确 Cookie）。
            runCatching { repo.applyStoredDriveCookies() }
        }
        // 恢复上次挂载的外挂字幕正文。
        restoreSubtitle()
        // v145 issue#52：WebDAV 自动同步——冷启动后台拉取一次（开关默认关，需显式开启）。
        // 放在独立 launch 且不与加固壳解包抢线程；失败静默、只写运行日志。
        if (com.misatv.compose.data.WebDavAutoSync.isConfigured(repo.prefs)) {
            viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                kotlinx.coroutines.delay(1500)
                com.misatv.compose.data.WebDavAutoSync.syncOnce(repo)
            }
        }
    }

    /** v145：App 切后台时由生命周期层调用——开启自动同步则上传本机最新状态。 */
    fun autoSyncOnBackground() {
        if (!com.misatv.compose.data.WebDavAutoSync.isConfigured(repo.prefs)) return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            com.misatv.compose.data.WebDavAutoSync.syncOnce(repo)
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
        repo.prefs.selectedSiteKey = site?.key.orEmpty()
        repo.cachedHome(site?.key)?.let { home = it }
        // v155：对齐上游 warmup + stale-while-revalidate——导入后先立即加载首页，
        // 缓存命中即秒显，不让用户干等加固壳首次 native 解包（真机日志实测 ~16 秒）。
        // 之后解包放后台，就绪后再静默刷新（silent 不弹"后台更新"转圈）。
        loadHome(force = false)
        if (!repo.shellAutoLoadBlocked() && site?.api?.startsWith("csp_") == true &&
            repo.prefs.remoteSpider && !repo.spiderReady()
        ) {
            spiderBusy = true
            runCatching { repo.ensureSpider() }
            spiderBusy = false
            loadHome(force = true, silent = true)
        }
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
        // 持久化选中站点：冷启动恢复，不再回到订阅里的第一个站点。
        repo.prefs.selectedSiteKey = next?.key.orEmpty()
        homeNavForce = false // v107：切站点不沿用切分类的 force 标志
        category = "推荐"
        page = 1
        // v103：切站点立即切到目标站点的缓存/空壳，避免加载期间残留上一站的内容与分类（串站：
        // 花卷站却显示豆瓣的"云初令/热门电影"）。目标站有缓存就秒显缓存，没有就显示骨架屏，
        // 绝不拿上一站数据冒充。分类用本站点持久化缓存兜底。
        val mine = repo.categoriesOf(next?.key)
        val targetCached = repo.cachedHome(next?.key, "推荐", 1)
        home = when {
            targetCached != null -> if (mine.isNotEmpty()) targetCached.copy(categories = mine) else targetCached
            else -> HomeResult(emptyList(), mine, emptyList(), 1)
        }
        homeError = null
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

    /**
     * v104：切分类/翻页只改状态，不直接调 loadHome()。HomePage 的
     * LaunchedEffect(vm.site?.key, vm.category, vm.page) 会监听这三个 key 统一触发一次。
     * 之前 switchCategory 里 category=next 后又 loadHome()，与 LaunchedEffect 叠加 →
     * 同一分类点击打两次加固壳（日志 170149：17:01:28.574/.583 两次 call category tid=3），
     * 加固壳 native 并发不安全，第二次抽风返回空（dataLen=73）覆盖了第一次的成功结果 → "加载失败"。
     * 与 switchSite 的既有约定一致：状态变化交给 LaunchedEffect 唯一入口。
     */
    /**
     * v107：用户主动切分类/翻页时置位，让 HomePage 的 LaunchedEffect 用 force=true 拉新内容。
     * 修复"重启后点分类 chip 高亮了但内容还是上一分类"——非 force 的 loadHome 命中该分类的
     * 陈旧内存缓存（或持久化缓存串到分类 key）就直接 return，不再拉网络。
     * force 且清除内存缓存后，内容一定对应用户所选分类。消费后由 LaunchedEffect 复位。
     */
    var homeNavForce: Boolean by mutableStateOf(false)

    fun switchCategory(next: String) {
        val target = next
        val unchanged = target == category && page == 1
        category = target
        page = 1
        repo.clearHomeMemory(site?.key, target, 1)
        homeNavForce = true
        // 点已选中的分类：状态没变，LaunchedEffect 不会触发，手动补一次；否则交给 LaunchedEffect。
        if (unchanged) { homeNavForce = false; loadHome(force = true) }
    }

    fun switchPage(next: Int) {
        val target = next.coerceIn(1, home.pageCount)
        val unchanged = target == page
        page = target
        repo.clearHomeMemory(site?.key, category, target)
        homeNavForce = true
        if (unchanged) { homeNavForce = false; loadHome(force = true) }
    }

    /**
     * @param silent v100：冷启动解包完成后刷新专用。有缓存时静默取最新内容，
     *   不显示"正在后台更新…"转圈。缓存已秒显，再转圈 3~16 秒会让人觉得"重启还在加载"。
     *   对齐上游 stale-while-revalidate：内容照常更新，只是不把"后台刷新"暴露成可见转圈。
     */
    fun loadHome(force: Boolean = false, silent: Boolean = false) = viewModelScope.launch {
        // v107 诊断：记录每次首页加载的分类与强制标志，定位"点分类 chip 高亮但内容不更新"。
        com.misatv.compose.RuntimeLog.log("HomeNav", "loadHome site=${site?.key} category=$category page=$page force=$force")
        // 加固壳站点未就绪且已有缓存：先显示缓存，跳过会阻塞 ~16 秒的 home() 调用。
        val shellPending = site != null && site!!.api.startsWith("csp_") &&
            repo.prefs.remoteSpider && !repo.spiderReady()
        // 内存缓存（覆盖所有分类/分页，TTL 5 分钟）：切站点/切分类/翻页秒开。
        val cached = repo.cachedHome(site?.key, category, page)
        if (!force && cached != null) {
            // 非强制刷新命中缓存：直接秒显，不再打网络。过期缓存在 cachedHome 里已过滤。
            home = withRememberedCategories(site?.key, cached)
            homeError = null
            homeLoading = false
            homeRevalidating = false
            return@launch
        }
        // force（如 prepare 完成后刷新）或缓存未命中：先显示缓存占位，再后台取最新，避免白屏等待。
        if (cached != null) {
            home = withRememberedCategories(site?.key, cached)
            homeError = null
        }
        // shellPending 且有缓存：不发起会阻塞 16 秒解包的 home() 调用，只显示缓存。
        if (shellPending && cached != null) return@launch
        // v98 对齐上游 stale-while-revalidate：有缓存时后台刷新只置 revalidating，
        // 显示缓存内容 + 小转圈，绝不能用骨架屏把已秒显的内容盖掉（那是"启动慢"的错觉来源）。
        // 只有完全没有缓存时才置 homeLoading 显示骨架屏。
        // v100：silent 模式（冷启动解包后刷新）有缓存时不转圈——内容已秒显，静默更新即可。
        if (cached != null) {
            homeRevalidating = !silent
            homeLoading = false
        } else {
            homeRevalidating = false
            homeLoading = true
            homeError = null
        }
        runCatching { repo.home(site, category, page) }
            .onSuccess { fresh ->
                // v102：切分类/翻页时 categoryContent 无 class 字段，fresh.categories 为空，
                // 用按站点记住的分类兜底，避免分类条被清空成只剩"推荐"。
                val merged = withRememberedCategories(site?.key, fresh)
                home = merged
                repo.cacheHome(site?.key, category, page, merged)
            }
            .onFailure { error ->
                // 网络失败时回退到缓存，不让用户对着空白页。
                cached?.let {
                    home = withRememberedCategories(site?.key, it)
                    homeError = null
                } ?: run { homeError = error.message ?: "加载失败" }
            }
        homeLoading = false
        homeRevalidating = false
    }

    /** 每次发起新搜索自增；旧搜索的延迟结果/回调据此丢弃，避免覆盖新关键词的结果。 */
    private var searchGeneration = 0

    fun search(query: String) = viewModelScope.launch {
        searchText = query
        val gen = ++searchGeneration
        if (query.isBlank()) {
            searchResults = emptyList()
            searchProgress = null
            searchLoading = false
            return@launch
        }
        addSearchHistory(query)
        searchResults = emptyList()
        searchProgress = null
        filterSourceKey = null
        searchLoading = true
        // v84：首页「仅搜索当前站点」锁定的站点优先；否则用旧的 searchScopeSite/site。
        val lockedSite = pinnedSiteKey?.let { key -> repo.sites.value.firstOrNull { it.key == key } }
            ?: if (searchScopeSite) site else null
        // 实时回填：任一站点出结果就立刻追加并关掉骨架屏；用累加 Map 去重，
        // 回调来自 IO 并发协程，加锁保护，最终再由 onSuccess 用完整结果覆盖。
        val acc = LinkedHashMap<String, Vod>()
        val lock = Any()
        runCatching {
            repo.search(query, lockedSite, onBatch = { batch ->
                synchronized(lock) {
                    // v88：与 Repository 同口径按片名+年份去重，避免跨批次代表条目切换时重复插卡。
                    batch.forEach { acc[repo.dedupeKeyOf(it)] = it }
                    if (gen == searchGeneration && acc.isNotEmpty()) {
                        searchResults = acc.values.toList()
                        searchLoading = false
                    }
                }
            }, onProgress = { progress ->
                if (gen == searchGeneration) searchProgress = progress
            })
        }
            .onSuccess { final ->
                if (gen == searchGeneration) {
                    searchResults = final
                    searchLoading = false
                }
            }
            .onFailure {
                if (gen == searchGeneration) {
                    searchLoading = false
                    if (searchResults.isEmpty() && acc.isEmpty()) searchResults = emptyList()
                }
            }
    }

    suspend fun loadDetail(vod: Vod): Vod {
        detailLoading = true
        val result = runCatching { repo.detail(vod) }.getOrDefault(vod)
        detail = result
        detailLoading = false
        return result
    }

    fun saveProgress(vod: Vod, episode: Int, position: Long, duration: Long, ep: com.misatv.compose.data.Episode? = null) {
        // 无痕模式 / 设备流转临时集：不写入观看历史与断点进度（对齐上游 incognito / ephemeral）。
        if (repo.prefs.incognito) {
            com.misatv.compose.RuntimeLog.log("Incognito", "无痕模式：跳过写入观看历史 ${vod.name}")
            return
        }
        if (flowEphemeral) {
            com.misatv.compose.RuntimeLog.log("FlowReceiver", "流转临时集：跳过写入观看历史 ${vod.name}")
            return
        }
        repo.addHistory(HistoryItem(
            vod = vod, episodeIndex = episode, position = position, duration = duration,
            episodeName = ep?.name.orEmpty(), episodeUrl = ep?.url.orEmpty(),
            episodeFlag = ep?.flag.orEmpty(),
        ))
    }

    fun requestSearch(query: String, siteKey: String? = null) {
        pendingSearch = query
        pinnedSiteKey = siteKey
    }

    /** 清除首页「仅搜索当前站点」锁定，改回全源搜索。 */
    fun clearPinnedSite() {
        pinnedSiteKey = null
        filterSourceKey = null
    }
}
