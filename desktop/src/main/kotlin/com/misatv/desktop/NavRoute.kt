package com.misatv.desktop

/**
 * 页面路由：对齐上游 app_shell 的 Navigator 栈。
 * 主 Tab 为空栈；进入详情/播放/工具页时压栈，返回时出栈。
 */
sealed class NavRoute {
    /** 影片详情页（二级）：站点 + 影片条目。 */
    data class Detail(val site: Site, val vod: VodBrief, val categoryId: String = "") : NavRoute()

    /** 分类浏览页（二级）：某站点的分类内容网格，支持分页。 */
    data class Category(val site: Site, val categoryName: String, val categoryId: String) : NavRoute()

    /** 点播播放页（二级/三级）：选集、线路、进度、播放器控制。 */
    data class Player(
        val site: Site,
        val vod: VodBrief,
        val flag: String,
        val playId: String,
        val episodeIndex: Int = 0,
    ) : NavRoute()

    /** 直播播放页（二级）：频道 + 分组。 */
    data class LivePlayer(val source: LiveSource, val channel: LiveData.LiveChannel) : NavRoute()

    /** 通用工具子页（二级）：媒体库/下载/同步/网盘/订阅/历史/收藏等。 */
    data class Tool(val tool: ToolKind) : NavRoute()

    /** 设置子页（三级）：外观/播放设置/站点管理/直播UA/EPG等。 */
    data class SettingsSub(val sub: SettingsSubKind) : NavRoute()
}

/** 二级工具页枚举（对齐 Android SecondaryPages.kt）。 */
enum class ToolKind(val title: String) {
    MediaLibrary("本地媒体库"),
    Downloads("下载任务"),
    VideoDownloads("视频下载"),
    Sync("同步 / 一起看"),
    Party("一起看房间"),
    DavBrowse("WebDAV 浏览"),
    DriveLogin("网盘登录"),
    Subscription("订阅管理"),
    ContentFilter("内容过滤"),
    Logs("运行日志"),
    About("关于"),
    FolderBrowse("文件夹浏览"),
    SharePush("分享推送"),
    Profiles("配置管理"),
    WebSniffer("网页嗅探"),
    SpiderDebug("蜘蛛调试"),
}

/** 设置子页枚举（对齐 Android SettingsPage + SecondaryPages 中的设置入口）。 */
enum class SettingsSubKind(val title: String) {
    PlayerSettings("播放设置"),
    Appearance("外观设置"),
    SiteList("站点列表"),
    SiteManage("站点管理"),
    History("观看历史"),
    Favorites("我的收藏"),
    LiveUa("直播 UA 规则"),
    Epg("EPG 节目单"),
    SkipSegments("跳过片头片尾"),
    TvBus("TVBus 跨端"),
    BossKey("老板键"),
}
