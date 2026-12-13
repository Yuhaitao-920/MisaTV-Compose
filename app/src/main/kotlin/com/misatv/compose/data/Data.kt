package com.misatv.compose.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.FormBody
import com.misatv.compose.spider.ImageRelay
import java.util.concurrent.TimeUnit

val AppJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    encodeDefaults = true
}

private fun JsonElement?.str(default: String = ""): String = when (this) {
    is JsonPrimitive -> contentOrNull ?: default
    is JsonObject -> toString()
    is JsonArray -> toString()
    null -> default
}

private fun JsonElement?.int(default: Int = 0): Int = when (this) {
    is JsonPrimitive -> contentOrNull?.toIntOrNull() ?: default
    else -> default
}

@Serializable
data class SiteConfig(
    val key: String = "",
    val name: String = "",
    val api: String = "",
    val ext: String = "",
    val type: Int = 0,
    val searchable: Int = 1,
    val quickSearch: Int = 0,
    val filterable: Int = 0,
    val jar: String = "",
    val spider: String = "",
    val categories: List<String> = emptyList(),
    /** v125：该站配置的解析接口列表（对齐上游 ParseBean/parses[]），用于 play=1 网页播放页解析。 */
    val parses: List<ParseBean> = emptyList(),
) {
    val displayName: String get() = name.ifBlank { key }
    val spiderToken: String get() = spider.ifBlank { jar }
    val canSearch: Boolean get() = searchable != 0
}

/** v125：解析接口配置（对齐上游 models/site_config.dart ParseBean）。 */
@Serializable
data class ParseBean(
    val name: String = "",
    val url: String = "",
    val ext: String = "",
    val type: Int = 0,
)

@Serializable
data class Episode(
    val name: String,
    val url: String,
    val flag: String = "",
    /** 直链自带的请求头（推送分享链接 / 游客直链用），带默认值兼容旧缓存。 */
    val headers: Map<String, String> = emptyMap(),
)

@Serializable
data class Vod(
    val id: String = "",
    val name: String = "",
    val pic: String = "",
    val remarks: String = "",
    val type: String = "",
    val year: String = "",
    val area: String = "",
    val actor: String = "",
    val director: String = "",
    val description: String = "",
    val episodes: List<Episode> = emptyList(),
    val siteKey: String = "",
    val categoryId: String = "",
    // v84 对齐上游搜索页：站点显示名 + 同片其它源数量（卡片「另有 N 个源」角标）。
    // 均为带默认值字段，旧序列化缓存反序列化时自动取默认值，不破坏历史数据。
    val sourceName: String = "",
    val sameFromOther: Int = 0,
    // v125：网盘目录条目（对齐上游 vod_tag=1/folder）。点开后进入目录浏览而非普通详情。
    val isFolder: Boolean = false,
    // v127：TVBox 蜘蛛 action —— 配置中心 / 网盘扫码登录入口（对齐上游 VodItem.action）。
    val action: String = "",
) {
    val score: String get() = if (remarks.isBlank()) "暂无评分" else remarks
}

/** 单个源的搜索命中统计（对齐上游 SearchPerSource）。 */
data class SearchSourceStat(
    val key: String = "",
    val name: String = "",
    val status: String = "ok", // ok / empty / error
    val count: Int = 0,
)

/**
 * 搜索进度快照（对齐上游 SearchProgress）：驱动结果统计卡片与源标签筛选。
 */
data class SearchProgress(
    val keyword: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val hits: Int = 0,
    val errors: Int = 0,
    val timedOut: Boolean = false,
    val finished: Boolean = false,
    val perSource: List<SearchSourceStat> = emptyList(),
    /** 每个源各自的原始命中（未按片名去重），供「只看某源」筛选展示。 */
    val sourceItems: Map<String, List<Vod>> = emptyMap(),
    /** v132：结构化搜索条件摘要（year:/type:/area:/-词），空串表示普通关键词。 */
    val filterSummary: String = "",
)

@Serializable
data class Category(val id: String, val name: String)

data class LiveChannel(
    val name: String,
    val url: String,
    val group: String = "默认",
    val logo: String = "",
    val epg: String = "",
    /** v118 回看：tvg-id（匹配 EPG 频道）、catchup 类型 / 地址模板 / 天数。 */
    val tvgId: String = "",
    val catchupType: String = "",
    val catchupSource: String = "",
    val catchupDays: String = "",
    /** v133 直播解析增强（对齐上游 live_parser.dart）：逐频道 UA/Referer/请求头、tvg 扩展、catchup-replace。 */
    val ua: String = "",
    val referer: String = "",
    val header: Map<String, String> = emptyMap(),
    val tvgName: String = "",
    val tvgChno: String = "",
    val catchupReplace: String = "",
    /** v134：对齐上游 live_parser.dart 的 click/format/origin/parse 字段。 */
    val click: String = "",
    val format: String = "",
    val origin: String = "",
    val parse: Int? = null,
) {
    /** 是否声明了回看能力（上游：catchup-type 或 catchup-source 非空）。 */
    val canCatchup: Boolean get() = catchupType.isNotBlank() || catchupSource.isNotBlank()
}

/** 订阅顶层 lives/live 列表里的一个直播源（通常是 m3u 播放列表地址）。 */
@Serializable
data class LiveSource(
    val name: String = "",
    val url: String = "",
    val ua: String = "",
)

/** v117：直播自定义 UA 规则（对齐上游 live UA 按地址片段/正则匹配）。 */
@Serializable
data class LiveUaRule(
    val pattern: String = "",
    val ua: String = "",
    val regex: Boolean = false,
    val enabled: Boolean = true,
)

/** 解析 m3u / TVBox「频道名,地址」文本为可播放频道。 */
fun parseLiveList(text: String, sourceName: String = ""): List<LiveChannel> {
    val lines = text.lineSequence().map { it.trim().trimStart('\uFEFF') }.filter { it.isNotEmpty() }.toList()
    val out = mutableListOf<LiveChannel>()
    var pendingName = ""
    var pendingGroup = ""
    var pendingLogo = ""
    var pendingEpg = ""
    var pendingTvgId = ""
    var pendingCatchupType = ""
    var pendingCatchupSource = ""
    var pendingCatchupDays = ""
    fun attribute(info: String, key: String): String {
        val regex = Regex("$key=\"([^\"]*)\"", RegexOption.IGNORE_CASE)
        return regex.find(info)?.groupValues?.getOrNull(1).orEmpty()
    }
    for (line in lines) {
        if (line.startsWith("#EXTINF", true)) {
            val comma = line.indexOf(',')
            pendingName = if (comma >= 0) line.substring(comma + 1).trim() else ""
            pendingGroup = attribute(line, "group-title").ifBlank { "默认" }
            pendingLogo = attribute(line, "tvg-logo")
            pendingEpg = attribute(line, "tvg-name")
            // v118 回看：m3u 标准 catchup 属性（coldwater / 各直播源通用写法）。
            pendingTvgId = attribute(line, "tvg-id")
            pendingCatchupType = attribute(line, "catchup")
                .ifBlank { attribute(line, "catchup-type") }
            pendingCatchupSource = attribute(line, "catchup-source")
            pendingCatchupDays = attribute(line, "catchup-days")
            continue
        }
        if (line.startsWith("#")) continue
        val (name, url) = if (line.contains(',')) {
            val parts = line.split(',', limit = 2)
            parts[0].trim() to parts[1].trim()
        } else if (pendingName.isNotBlank()) {
            pendingName to line
        } else {
            "" to line
        }
        val supportedScheme = url.startsWith("http", true) || url.startsWith("rtmp", true) ||
            url.startsWith("rtsp", true) || url.startsWith("udp://", true) ||
            url.startsWith("tvbus://", true) // v117 TVBus P2P 频道
        if (!supportedScheme) continue
        val finalName = name.ifBlank { pendingName.ifBlank { url.substringAfterLast('/').take(24) } }
        out += LiveChannel(
            name = finalName,
            url = url,
            group = if (sourceName.isNotBlank()) "$sourceName · $pendingGroup" else pendingGroup,
            logo = pendingLogo,
            epg = pendingEpg,
            tvgId = pendingTvgId,
            catchupType = pendingCatchupType,
            catchupSource = pendingCatchupSource,
            catchupDays = pendingCatchupDays,
        )
        pendingName = ""; pendingGroup = "默认"; pendingLogo = ""; pendingEpg = ""
        pendingTvgId = ""; pendingCatchupType = ""; pendingCatchupSource = ""; pendingCatchupDays = ""
    }
    return out
}

@Serializable
data class HistoryItem(
    val vod: Vod,
    val episodeIndex: Int,
    val position: Long,
    val duration: Long,
    val updatedAt: Long = System.currentTimeMillis(),
    // v122 跨线路续播定位：详情刷新后剧集顺序/线路可能变化，仅靠 index 会定位错集。
    // 记录当初正在看的集名/地址/线路，用集名归一精确定位（对齐上游 locateHistoryEpisode）。
    // 带默认值以兼容旧 JSON 缓存（旧记录只有 index）。
    val episodeName: String = "",
    val episodeUrl: String = "",
    val episodeFlag: String = "",
) {
    /** v125：历史条目稳定键（站点+视频ID），供 LWW 同步墓碑使用；派生不序列化。 */
    val key: String get() = "$siteKeyKey|$vodIdKey"
    private val siteKeyKey get() = vod.siteKey
    private val vodIdKey get() = vod.id
}

@Serializable
data class DownloadItem(
    val title: String,
    val url: String,
    val progress: Float = 0f,
    val state: String = "排队中",
)

/** 订阅仓（对齐上游 site_config.dart 的 profile/depot 概念）。 */
@Serializable
data class SiteProfile(
    val id: String,
    val name: String,
    val sitesJson: String = "[]",
)

/** v117 站点体检结果（对齐上游订阅维护「体检」）。 */
data class SiteHealthResult(
    val key: String,
    val name: String,
    val ok: Boolean,
    val detail: String = "",
    val count: Int = 0,
)

@Serializable
data class FilterGroup(val name: String, val values: List<String>)

@Serializable
data class HomeResult(
    val items: List<Vod>,
    val categories: List<Category>,
    val filters: List<FilterGroup>,
    val pageCount: Int = 1,
)

/** Tolerant TVBox/CMS JSON decoder: handles `list`, `class`, `filters` and
 * `vod_play_url` / `vod_play_list` in one place. */
object VodParser {

    @Volatile
    private var diagnosticLogged = 0

    fun parseHome(json: String, siteKey: String): HomeResult {
        val root = runCatching { AppJson.parseToJsonElement(json).jsonObject }.getOrElse { return HomeResult(emptyList(), emptyList(), emptyList()) }
        val list = root["list"]?.jsonArray.orEmpty()
        val items = list.mapNotNull { runCatching { parseVod(it.jsonObject, siteKey) }.getOrNull() }
        // v101 对齐上游 movie_parser.parseClasses：class 既可能是数组，也可能是对象（map）。
        // 加固壳站点（如花卷 csp_AiNewHuaJuanGuard）实测返回对象形式 {"1":"电视剧","2":"电影"}，
        // 旧逻辑只认 jsonArray → 分类为空 → 首页只剩硬编码的"推荐"，没有分类条。
        // v113（对齐上游 2fe9435）：嗷呜系蜘蛛用复数键 classes，标准键是 class，两者都认。
        val cats = parseCategories(root["class"] ?: root["classes"])
        val filters = root["filters"]?.jsonObject?.entries?.mapNotNull { (key, value) ->
            val group = value as? JsonObject ?: return@mapNotNull null
            val name = group["key"].str(key)
            val values = mutableListOf<String>()
            group.forEach { (k, v) ->
                if (k == "key") return@forEach
                val arr = v as? JsonArray ?: return@forEach
                arr.forEach { pair ->
                    val p = pair as? JsonArray ?: return@forEach
                    if (p.size >= 2) values += p[1].str()
                }
            }
            if (values.isEmpty()) null else FilterGroup(name, values)
        }.orEmpty()
        val pageCount = root["pagecount"].int(1).coerceAtLeast(1)
        return HomeResult(items, cats, filters, pageCount)
    }

    /**
     * 对齐上游 movie_parser.parseClasses：兼容 class 为数组或对象两种形态。
     *  - 数组：[{"type_id":"1","type_name":"电影"}, ...]
     *  - 对象：{"1":"电影", "2":{"type_name":"电视剧"}}（key 即分类 id）
     * 字段别名：id = type_id/id/tid；name = type_name/name/title。
     */
    private fun parseCategories(raw: JsonElement?): List<Category> {
        val entries = mutableListOf<Pair<String, String>>()
        when (raw) {
            is JsonArray -> raw.forEach { el ->
                val o = el as? JsonObject ?: return@forEach
                val id = (o["type_id"] ?: o["id"] ?: o["tid"]).str()
                val name = (o["type_name"] ?: o["name"] ?: o["title"]).str()
                entries += id to name
            }
            is JsonObject -> raw.entries.forEach { (key, value) ->
                when (value) {
                    is JsonObject -> {
                        val id = (value["type_id"] ?: value["id"] ?: value["tid"]).str(key)
                        val name = (value["type_name"] ?: value["name"] ?: value["title"]).str()
                        entries += id to name
                    }
                    else -> entries += key to value.str()
                }
            }
            else -> Unit // JsonNull / 其它形态：无分类
        }
        val result = entries.mapNotNull { (id0, name) ->
            val id = id0.trim()
            val n = name.trim()
            // 上游要求 id、name 均非空；但部分对象形态的 value 直接是分类名而 key 为序号，
            // 仍保留。仅当 name 为空（无法展示）时丢弃。
            if (n.isBlank()) null else Category(id, n)
        }.distinctBy { it.id.ifBlank { it.name } }
        val rawKind = when (raw) {
            is JsonArray -> "array"
            is JsonObject -> "object"
            null -> "null"
            else -> "other"
        }
        val preview = result.take(3).joinToString { it.id + ":" + it.name }
        com.misatv.compose.RuntimeLog.log("Home", "分类解析 raw=$rawKind 条目=${result.size} 前3=$preview")
        return result
    }

    fun parseDetail(json: String, siteKey: String): List<Vod> {
        val root = runCatching { AppJson.parseToJsonElement(json).jsonObject }.getOrElse { return emptyList() }
        val list = root["list"]?.jsonArray
            ?: root["detail"]?.jsonArray
            ?: return emptyList()
        return list.mapNotNull { runCatching { parseVod(it.jsonObject, siteKey) }.getOrNull() }
    }

    fun parseVod(o: JsonObject, siteKey: String = ""): Vod {
        val episodes = parseEpisodes(o)
        // 上游口径：豆瓣图床无 Referer 返回 418，统一改写到本机 /img 中继，
        // 由中继补 Referer + UA 回源（覆盖首页/详情/搜索/追片所有入口）。
        val rawPic = o["vod_pic"].str()
        // v73 诊断：把首页前几条原始 pic 打到运行日志，定位灰图根因（域名/空值/代理地址）。
        if (diagnosticLogged < 6 && rawPic.isNotBlank()) {
            diagnosticLogged++
            com.misatv.compose.RuntimeLog.log(
                "PicDiag",
                "name=${o["vod_name"].str("?")} rawPic=${rawPic.take(240)} wrapped=${ImageRelay.wrap(rawPic).take(240)}",
            )
        }
        return Vod(
            id = o["vod_id"].str(),
            name = o["vod_name"].str("未命名"),
            pic = ImageRelay.wrap(rawPic),
            remarks = o["vod_remarks"].str(),
            type = o["vod_type"].str(),
            year = o["vod_year"].str(),
            area = o["vod_area"].str(),
            actor = o["vod_actor"].str(),
            director = o["vod_director"].str(),
            description = o["vod_content"].str(),
            episodes = episodes,
            siteKey = siteKey,
            categoryId = o["type_id"].str(),
            isFolder = runCatching {
                val tag = o["vod_tag"].str()
                tag == "1" || tag.equals("folder", true) || o["vod_class"].str().equals("folder", true)
            }.getOrDefault(false),
            action = o["action"].str(),
        )
    }

    private fun parseEpisodes(o: JsonObject): List<Episode> {
        // 对齐上游 vod_parser.dart：优先结构化 vod_play_list，其次 vod_play_url。
        // 注意：线路分隔是 "$$$"，集之间是 '#'，集名与地址之间是单个 '$'。
        // 之前的 bug：先按 '$' 切再找 '$'，导致集名全丢、地址串入集名，播放必然失败。
        val fromList = (o["vod_play_list"] as? JsonArray)?.flatMap { group ->
            val g = group as? JsonObject ?: return@flatMap emptyList()
            val flag = g["flag"].str(g["name"].str("播放"))
            val urls = (g["urls"] as? JsonArray).orEmpty()
            urls.mapNotNull { u ->
                val ue = u as? JsonObject ?: return@mapNotNull null
                Episode(ue["name"].str("播放"), ue["url"].str(), flag)
            }
        }.orEmpty()
        if (fromList.isNotEmpty()) return fromList

        val from = o["vod_play_from"].str().ifBlank { o["play_from"].str() }
        val raw = o["vod_play_url"].str().ifBlank { o["play_url"].str() }
        if (raw.isBlank()) return emptyList()
        val dollar = '\u0024'
        val sep = "$dollar$dollar$dollar"
        val flags = from.split(sep)
        val blocks = raw.split(sep)
        val result = mutableListOf<Episode>()
        for (i in blocks.indices) {
            val flag = flags.getOrNull(i)?.trim().takeUnless { it.isNullOrBlank() } ?: "播放"
            for (seg in blocks[i].split('#')) {
                if (seg.isBlank()) continue
                val idx = seg.indexOf(dollar)
                val name = (if (idx >= 0) seg.substring(0, idx) else seg).trim()
                val url = (if (idx >= 0) seg.substring(idx + 1) else "").trim()
                if (name.isEmpty() && url.isEmpty()) continue
                result += Episode(if (name.isEmpty()) "第${result.size + 1}集" else name, url, flag)
            }
        }
        return result
    }

    /** 对齐上游 parsePlayUrl：兼容纯 URL、JSON 字符串、{"url"/"playurl"/"link"}、{"list":[...]}、数组。 */
    fun parsePlay(json: String): Episode? {
        val text = json.trim()
        if (text.isEmpty()) return null
        if (text.startsWith("http://", true) || text.startsWith("https://", true)) return Episode("播放", text)
        val root = runCatching { AppJson.parseToJsonElement(text) }.getOrNull() ?: return null
        if (root is JsonPrimitive) {
            val u = root.content.trim()
            if (u.startsWith("http", true)) return Episode("播放", u)
            return null
        }
        if (root is JsonArray) {
            val first = root.firstOrNull() as? JsonObject ?: return null
            val u = first["url"].str().ifBlank { first["playurl"].str() }
            if (u.isBlank()) return null
            return Episode(first["flag"].str("播放"), u)
        }
        val obj = root as? JsonObject ?: return null
        val list = obj["list"]?.jsonArray.orEmpty()
        val first = list.firstOrNull() as? JsonObject ?: obj
        val url = first["url"].str()
            .ifBlank { first["playurl"].str() }
            .ifBlank { first["link"].str() }
        if (url.isBlank()) return null
        return Episode(first["flag"].str("播放"), url)
    }
}

/** Local preferences. All data stays on this device. */
class Prefs(context: Context) {
    private val sp: SharedPreferences = context.applicationContext.getSharedPreferences("misatv_compose", Context.MODE_PRIVATE)

    var seedColor: Int
        get() = sp.getInt("seed_color", 0xFF8BC34A.toInt())
        set(value) = sp.edit().putInt("seed_color", value).apply()

    var themeMode: Int // 0=system, 1=dark, 2=light
        get() = sp.getInt("theme_mode", 2)
        set(value) = sp.edit().putInt("theme_mode", value).apply()

    /** 一次性迁移标记：v11 起默认浅色主题，仅首次应用，不覆盖用户之后手动的选择。 */
    var lightThemeMigrated: Boolean
        get() = sp.getBoolean("light_theme_migrated_v11", false)
        set(value) = sp.edit().putBoolean("light_theme_migrated_v11", value).apply()

    var immersiveMode: Boolean
        get() = sp.getBoolean("immersive_mode", false)
        set(value) = sp.edit().putBoolean("immersive_mode", value).apply()

    var navAutoHide: Boolean
        get() = sp.getBoolean("nav_auto_hide", false)
        set(value) = sp.edit().putBoolean("nav_auto_hide", value).apply()

    var navSize: Int
        get() = sp.getInt("nav_size", 1)
        set(value) = sp.edit().putInt("nav_size", value).apply()

    var eulaAccepted: Boolean
        get() = sp.getBoolean("eula_accepted", false)
        set(value) = sp.edit().putBoolean("eula_accepted", value).apply()

    var subscriptionUrl: String
        get() = sp.getString("subscription_url", "").orEmpty()
        set(value) = sp.edit().putString("subscription_url", value).apply()

    /** v126④：订阅「链接→自定义名」映射 JSON（ProfileNameSync，LWW 跨端同步）。 */
    var profileNamesJson: String
        get() = sp.getString("profile_names_json", "[]").orEmpty()
        set(value) = sp.edit().putString("profile_names_json", value).apply()

    var sitesJson: String
        get() = sp.getString("sites_json", "").orEmpty()
        set(value) = sp.edit().putString("sites_json", value).apply()

    /** v87 一次性迁移：旧版 parseSite 读对象 ext 抛异常，97 个站点的订阅只导入 83 个。
     *  升级后用订阅 URL 静默重拉一次补齐，仅做一次，不覆盖用户后续手动改动。 */
    var sitesExtRepairDone: Boolean
        get() = sp.getBoolean("sites_ext_repair_v87", false)
        set(value) = sp.edit().putBoolean("sites_ext_repair_v87", value).apply()

    /** 上次选中的站点 key：切换站点后冷启动仍停留在用户选择的站点，不再回到第一个。 */
    var selectedSiteKey: String
        get() = sp.getString("selected_site_key", "").orEmpty()
        set(value) = sp.edit().putString("selected_site_key", value).apply()

    /** 播放器「跳过片头片尾」默认秒数（片头从 0 跳到该位置，片尾跳到 duration-该位置）。 */
    var skipIntroSec: Int
        get() = sp.getInt("skip_intro_sec", 90)
        set(value) = sp.edit().putInt("skip_intro_sec", value).apply()

    var skipOutroSec: Int
        get() = sp.getInt("skip_outro_sec", 120)
        set(value) = sp.edit().putInt("skip_outro_sec", value).apply()

    /** 首页缓存（JSON）：冷启动先秒显上次内容，Spider 后台就绪后再静默刷新。 */
    var homeCacheJson: String
        get() = sp.getString("home_cache_json", "").orEmpty()
        set(value) = sp.edit().putString("home_cache_json", value).apply()

    /** 首页缓存归属的站点 key，站点切换后缓存作废。 */
    var homeCacheSite: String
        get() = sp.getString("home_cache_site", "").orEmpty()
        set(value) = sp.edit().putString("home_cache_site", value).apply()

    /**
     * v103：按站点 key 持久化的分类条（JSON map: siteKey -> List<Category>）。
     * categoryContent 不带 class 字段、加固壳站点偶尔 home 返回空，分类列表不能因此清空；
     * 也不能借用上一个站点的分类（跨站串数据）。记住每个站点自己上次成功的分类，
     * 单站缓存失效时用本站点历史分类兜底。
     */
    var categoryCacheJson: String
        get() = sp.getString("category_cache_json", "{}").orEmpty()
        set(value) = sp.edit().putString("category_cache_json", value).apply()

    /** 订阅里自带的直播源（lives/live），用于直播页加载真实频道。 */
    var liveSourcesJson: String
        get() = sp.getString("live_sources_json", "[]").orEmpty()
        set(value) = sp.edit().putString("live_sources_json", value).apply()

    var favoritesJson: String
        get() = sp.getString("favorites_json", "[]").orEmpty()
        set(value) = sp.edit().putString("favorites_json", value).apply()

    /** v136：收藏 key(vod.id)→updatedAt 毫秒映射，供 SyncBundle 逐类 LWW 合并。 */
    var favoriteTimesJson: String
        get() = sp.getString("favorite_times_json", "{}").orEmpty()
        set(value) = sp.edit().putString("favorite_times_json", value).apply()

    /** v136：片头片尾 key→{记录, at} 映射，供 SyncBundle 逐类 LWW 合并。 */
    var skipEntriesJson: String
        get() = sp.getString("skip_entries_json", "{}").orEmpty()
        set(value) = sp.edit().putString("skip_entries_json", value).apply()

    var historyJson: String
        get() = sp.getString("history_json", "[]").orEmpty()
        set(value) = sp.edit().putString("history_json", value).apply()

    /** v125：历史删除/清空的墓碑版本表（JSON object: key→version），供 LWW 合并防复活。 */
    var historyTombstonesJson: String
        get() = sp.getString("history_tombstones_json", "{}").orEmpty()
        set(value) = sp.edit().putString("history_tombstones_json", value).apply()

    /** v125：最近一次清空历史的版本号（全局墓碑）。 */
    var historyClearVersion: String
        get() = sp.getString("history_clear_version", "").orEmpty()
        set(value) {
            val editor = sp.edit()
            if (value.isBlank()) editor.remove("history_clear_version") else editor.putString("history_clear_version", value)
            editor.apply()
        }

    var downloadsJson: String
        get() = sp.getString("downloads_json", "[]").orEmpty()
        set(value) = sp.edit().putString("downloads_json", value).apply()

    /** 播放详情悬浮指标（对齐上游 playerSettings.overlayMetrics）。逗号分隔的指标 id。 */
    var overlayMetrics: String
        get() = sp.getString("overlay_metrics", "title,episode,source,line,clock,resolution,progress,remaining,buffer")
            ?: "title,episode,source,line,clock,resolution,progress,remaining,buffer"
        set(value) = sp.edit().putString("overlay_metrics", value).apply()

    /** 悬浮指标字号（对齐上游 overlayFontSize，10~28）。 */
    var overlayFontSize: Float
        get() = sp.getFloat("overlay_font_size", 13f)
        set(value) = sp.edit().putFloat("overlay_font_size", value).apply()

    /** 多仓订阅（对齐上游 repo_picker.dart 的 profile/depot）。空=仅默认仓，行为与旧版一致。 */
    var siteProfilesJson: String
        get() = sp.getString("site_profiles_json", "[]").orEmpty()
        set(value) = sp.edit().putString("site_profiles_json", value).apply()

    var activeProfileId: String
        get() = sp.getString("active_profile_id", "default").orEmpty().ifBlank { "default" }
        set(value) = sp.edit().putString("active_profile_id", value).apply()

    var remoteSpider: Boolean
        get() = sp.getBoolean("remote_spider", true)
        set(value) = sp.edit().putBoolean("remote_spider", value).apply()

    /** 订阅顶层的全局 spider/JAR 地址（加固壳站点的 api 只是 csp_ 类名，token 为空）。 */
    var spiderArtifact: String
        get() = sp.getString("spider_artifact", "").orEmpty()
        set(value) = sp.edit().putString("spider_artifact", value).apply()

    var blockedWords: String
        get() = sp.getString("blocked_words", "").orEmpty()
        set(value) = sp.edit().putString("blocked_words", value).apply()

    /** 无痕模式：开启后播放不写入观看历史与断点进度（对齐上游 incognito）。 */
    var incognito: Boolean
        get() = sp.getBoolean("incognito", false)
        set(value) = sp.edit().putBoolean("incognito", value).apply()

    /** 老板键组合（对齐上游 boss key）：保存用户所选组合键文案。 */
    var bossKey: String
        get() = sp.getString("boss_key", "未设置").orEmpty().ifBlank { "未设置" }
        set(value) = sp.edit().putString("boss_key", value).apply()

    /** 接收设备流转开关（对齐上游 flow receiver）。 */
    var flowReceive: Boolean
        get() = sp.getBoolean("flow_receive", false)
        set(value) = sp.edit().putBoolean("flow_receive", value).apply()

    /** JS 蜘蛛并行开关（对齐上游功能页性能卡）。 */
    var jsParallel: Boolean
        get() = sp.getBoolean("js_parallel", true)
        set(value) = sp.edit().putBoolean("js_parallel", value).apply()

    /** 常驻宿主/保温开关（对齐上游功能页性能卡；Android 端加固壳解包后保持进程）。 */
    var keepHosts: Boolean
        get() = sp.getBoolean("keep_hosts", false)
        set(value) = sp.edit().putBoolean("keep_hosts", value).apply()

    var playerSpeed: Float
        get() = sp.getFloat("player_speed", 1f)
        set(value) = sp.edit().putFloat("player_speed", value).apply()

    var playerFit: Int
        get() = sp.getInt("player_fit", 0)
        set(value) = sp.edit().putInt("player_fit", value).apply()

    /** v139②：起播预缓冲秒数（对齐上游 PlayerSettings.bufferMinSec，默认 1.0，clamp 0.2~30）。 */
    var bufferMinSec: Float
        get() = sp.getFloat("buffer_min_sec", 1f).coerceIn(0.2f, 30f)
        set(value) = sp.edit().putFloat("buffer_min_sec", value.coerceIn(0.2f, 30f)).apply()

    /** v139②：最大缓冲秒数（对齐上游 PlayerSettings.bufferMaxSec，默认 4.0，clamp 1~120）。 */
    var bufferMaxSec: Float
        get() = sp.getFloat("buffer_max_sec", 4f).coerceIn(1f, 120f)
        set(value) = sp.edit().putFloat("buffer_max_sec", value.coerceIn(1f, 120f)).apply()

    /** issue #73：无缝预加载开关——播到阈值时后台提前解析下一集，切集直接命中缓存。默认开。 */
    var episodePrefetch: Boolean
        get() = sp.getBoolean("episode_prefetch", true)
        set(value) = sp.edit().putBoolean("episode_prefetch", value).apply()

    /** issue #73：触发预加载的进度比例（0..1），默认 0.8（播到 80% 时预取下一集）。 */
    var prefetchRatio: Float
        get() = sp.getFloat("prefetch_ratio", 0.8f).coerceIn(0.5f, 0.95f)
        set(value) = sp.edit().putFloat("prefetch_ratio", value.coerceIn(0.5f, 0.95f)).apply()

    var danmakuEnabled: Boolean
        get() = sp.getBoolean("danmaku", false)
        set(value) = sp.edit().putBoolean("danmaku", value).apply()

    var subtitleSize: Int
        get() = sp.getInt("subtitle_size", 18)
        set(value) = sp.edit().putInt("subtitle_size", value).apply()

    /** 弹幕设置 JSON（DanmakuSettings），对齐上游 danmaku 配置。 */
    var danmakuSettingsJson: String
        get() = sp.getString("danmaku_settings_json", "").orEmpty()
        set(value) = sp.edit().putString("danmaku_settings_json", value).apply()

    /** 当前字幕正文（已选字幕），空表示未挂载。 */
    var subtitleContent: String
        get() = sp.getString("subtitle_content", "").orEmpty()
        set(value) = sp.edit().putString("subtitle_content", value).apply()

    /** 当前字幕文件名/来源名，用于显示与「记住上次选择」。 */
    var subtitleName: String
        get() = sp.getString("subtitle_name", "").orEmpty()
        set(value) = sp.edit().putString("subtitle_name", value).apply()

    /**
     * v130：上次选过的在线字幕：`资源|集` → JSON 对象 {map}。
     * 只记「选了哪一条」，正文仍在字幕包缓存里，重复播放读盘+挂载零网络。
     */
    var subtitleChoicesJson: String
        get() = sp.getString("subtitle_choices_json", "{}").orEmpty()
        set(value) = sp.edit().putString("subtitle_choices_json", value).apply()

    /** assrt（伪射手）API token，留空则跳过该源。 */
    var assrtToken: String
        get() = sp.getString("assrt_token", "").orEmpty()
        set(value) = sp.edit().putString("assrt_token", value).apply()

    /** v124 TMDB 封面刮削凭据：v3 API Key 或 v4 Read Access Token（任一即可，留空跳过）。 */
    var tmdbApiKey: String
        get() = sp.getString("tmdb_api_key", "").orEmpty()
        set(value) = sp.edit().putString("tmdb_api_key", value).apply()

    var tmdbReadToken: String
        get() = sp.getString("tmdb_read_token", "").orEmpty()
        set(value) = sp.edit().putString("tmdb_read_token", value).apply()

    /** v119 自定义字幕 API：每行「名称@URL模板」，占位符 {title}/{year}/{season}/{episode}/{rawName}。 */
    var customSubtitleApis: String
        get() = sp.getString("custom_subtitle_apis", "").orEmpty()
        set(value) = sp.edit().putString("custom_subtitle_apis", value).apply()

    /** v119 按片片头片尾记录 JSON（SkipSegments）。 */
    var skipSegmentsJson: String
        get() = sp.getString("skip_segments_json", "{}").orEmpty()
        set(value) = sp.edit().putString("skip_segments_json", value).apply()

    /** v119 观看历史保留条数（30~500，默认 200）。 */
    var historyLimit: Int
        get() = sp.getInt("history_limit", 200).coerceIn(30, 500)
        set(value) = sp.edit().putInt("history_limit", value.coerceIn(30, 500)).apply()

    var liveSource: String
        get() = sp.getString("live_source", "").orEmpty()
        set(value) = sp.edit().putString("live_source", value).apply()

    var driveCookie: String
        get() = sp.getString("drive_cookie", "").orEmpty()
        set(value) = sp.edit().putString("drive_cookie", value).apply()

    /** 分网盘凭据：provider -> Cookie 文本（JSON 对象）。对齐上游 driveAccounts。 */
    var driveCookiesJson: String
        get() = sp.getString("drive_cookies_json", "{}").orEmpty()
        set(value) = sp.edit().putString("drive_cookies_json", value).apply()

    /** 网盘免登录直链（游客态）开关，默认关。对齐上游 PlayerSettings.driveGuestLinks。 */
    var driveGuestLinks: Boolean
        get() = sp.getBoolean("drive_guest_links", false)
        set(value) = sp.edit().putBoolean("drive_guest_links", value).apply()

    /// 最近搜索词（JSON 数组，最多 12 条），1:1 对应上游 searchHistory。
    var searchHistoryJson: String
        get() = sp.getString("search_history_json", "[]").orEmpty()
        set(value) = sp.edit().putString("search_history_json", value).apply()

    /** v132：源熔断器冷却状态（跨启动保留，避免重启后第一次搜索重打已知坏源）。 */
    var searchBreakerJson: String
        get() = sp.getString("search_breaker_json", "").orEmpty()
        set(value) = sp.edit().putString("search_breaker_json", value).apply()

    // ── v117 新增：直播自定义 UA / WebDAV / 备份 / 站点墓碑 ──

    /** v117 直播全局默认 UA，空则沿用 PlayerHub 的 okhttp/3.12.0。 */
    var liveUaGlobal: String
        get() = sp.getString("live_ua_global", "").orEmpty()
        set(value) = sp.edit().putString("live_ua_global", value).apply()

    /** v117 直播 UA 按地址片段/正则匹配规则（JSON 数组 List<LiveUaRule>）。 */
    var liveUaRulesJson: String
        get() = sp.getString("live_ua_rules_json", "[]").orEmpty()
        set(value) = sp.edit().putString("live_ua_rules_json", value).apply()

    /** v117 WebDAV 服务器连接配置（DAV 浏览 + 多端同步共用）。 */
    var webdavUrl: String
        get() = sp.getString("webdav_url", "").orEmpty()
        set(value) = sp.edit().putString("webdav_url", value).apply()

    var webdavUser: String
        get() = sp.getString("webdav_user", "").orEmpty()
        set(value) = sp.edit().putString("webdav_user", value).apply()

    var webdavPassword: String
        get() = sp.getString("webdav_password", "").orEmpty()
        set(value) = sp.edit().putString("webdav_password", value).apply()

    /** v145 issue#52：WebDAV 自动同步总开关（默认关，需用户显式开启才联网）。 */
    var webdavAutoSync: Boolean
        get() = sp.getBoolean("webdav_auto_sync", false)
        set(value) = sp.edit().putBoolean("webdav_auto_sync", value).apply()

    /** v145：自动同步的远端文件路径（与手动同步页共用，记忆上次填写值）。 */
    var webdavSyncPath: String
        get() = sp.getString("webdav_sync_path", "/MisaTV/sync.json").orEmpty().ifBlank { "/MisaTV/sync.json" }
        set(value) = sp.edit().putString("webdav_sync_path", value).apply()

    /** v145：上次成功同步时间（毫秒），仅供设置页展示。 */
    var webdavLastSync: Long
        get() = sp.getLong("webdav_last_sync", 0L)
        set(value) = sp.edit().putLong("webdav_last_sync", value).apply()

    /** v117 内容过滤开关（关闭时需密码）。默认开。 */
    var contentFilterEnabled: Boolean
        get() = sp.getBoolean("content_filter_enabled", true)
        set(value) = sp.edit().putBoolean("content_filter_enabled", value).apply()

    /** v117 内容过滤密码，空=未设置（首次关闭时设置）。 */
    var filterPassword: String
        get() = sp.getString("filter_password", "").orEmpty()
        set(value) = sp.edit().putString("filter_password", value).apply()

    /**
     * v138 内容过滤设置 JSON（对齐上游 ContentFilterSettings：enabled/keywords/passwordHash）。
     * 空串表示旧版：Repository 回退到 blockedWords + contentFilterEnabled + 默认词。
     */
    var contentFilterSettingsJson: String
        get() = sp.getString("content_filter_settings_json", "").orEmpty()
        set(value) = sp.edit().putString("content_filter_settings_json", value).apply()

    /** v117 站点墓碑 JSON 数组：被删除的站点 key，刷新订阅时不复活。 */
    var deletedSiteKeysJson: String
        get() = sp.getString("deleted_site_keys_json", "[]").orEmpty()
        set(value) = sp.edit().putString("deleted_site_keys_json", value).apply()

    /** v118 媒体服务器列表 JSON（Emby/Jellyfin）。 */
    var mediaServersJson: String
        get() = sp.getString("media_servers_json", "[]").orEmpty()
        set(value) = sp.edit().putString("media_servers_json", value).apply()

    /** v118 网页嗅探自定义 UA（空=用默认桌面 UA）。 */
    var sniffUa: String
        get() = sp.getString("sniff_ua", "").orEmpty()
        set(value) = sp.edit().putString("sniff_ua", value).apply()

    /** v118 EPG 节目单地址（留空用频道自带 epg 字段）。 */
    var epgUrl: String
        get() = sp.getString("epg_url", "").orEmpty()
        set(value) = sp.edit().putString("epg_url", value).apply()
}

/** Small HTTP helper with cleartext support for user-provided subscriptions. */
object Net {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    /** 订阅/直播源等小文本请求专用：连接更快失败、读超时适中，避免单个坏源拖慢整批。 */
    private val fastClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    suspend fun get(url: String, headers: Map<String, String> = emptyMap()): String = withContext(Dispatchers.IO) {
        getWith(client, url, headers)
    }

    /** 快速请求：用于订阅文本、m3u 直播源等小响应，超时更短。 */
    suspend fun getFast(url: String, headers: Map<String, String> = emptyMap()): String = withContext(Dispatchers.IO) {
        getWith(fastClient, url, headers)
    }

    private fun getWith(client: OkHttpClient, url: String, headers: Map<String, String>): String {
        // v138 对齐上游 url_utils.normalizeHostUrl：中文/Unicode 域名转 punycode。
        val builder = Request.Builder().url(UrlUtils.normalizeHostUrl(url))
        headers.forEach { (k, v) -> builder.header(k, v) }
        // v152 对齐上游 app_http.dart：网络异常/状态码统一转中文用户文案（原始异常仍写运行日志）。
        return executeText(client, builder, url)
    }

    /** v152：执行请求并把底层网络异常转成中文文案；HTTP 状态码文案原样保留。 */
    private fun executeText(client: OkHttpClient, builder: Request.Builder, url: String): String {
        val response = try {
            client.newCall(builder.build()).execute()
        } catch (t: Throwable) {
            com.misatv.compose.RuntimeLog.warn("Net", "网络异常 ${t.javaClass.simpleName}: ${t.message} url=${url.take(120)}")
            error(AppError.describe(t).message)
        }
        return response.use { resp ->
            if (!resp.isSuccessful) error(AppError.describeStatus(resp.code, url))
            try {
                resp.body?.string() ?: error("空响应")
            } catch (t: Throwable) {
                if (t.message == "空响应") throw t
                com.misatv.compose.RuntimeLog.warn("Net", "读响应失败 ${t.javaClass.simpleName}: ${t.message} url=${url.take(120)}")
                error(AppError.describe(t).message)
            }
        }
    }

    /** v125：POST 表单（解析接口用）。使用 fastClient 的超时配置。 */
    suspend fun postForm(url: String, fields: Map<String, String>, headers: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) {
            val body = FormBody.Builder().apply { fields.forEach { (k, v) -> add(k, v) } }.build()
            val builder = Request.Builder().url(UrlUtils.normalizeHostUrl(url)).post(body)
            headers.forEach { (k, v) -> builder.header(k, v) }
            executeText(fastClient, builder, url)
        }
}

/** Demo catalogue only: MisaTV ships with no built-in content source. */
object DemoCatalog {
    private val titles = listOf(
        "星际漫游", "山海寻梦", "霓虹街区", "深蓝档案", "长夜将明", "风起洛阳",
        "无声证言", "平行日落", "最后一班列车", "青苹果乐园", "迷雾灯塔", "荒野来信",
        "春日序曲", "城市边缘", "银河旅店", "逆光奔跑", "旧城新事", "海街日记",
        "云端之上", "沉默的证人", "远方来客", "时间的形状", "午夜剧场", "追光的人",
    )
    private val genres = listOf("科幻", "悬疑", "剧情", "动画", "纪录片", "喜剧", "动作", "爱情")
    private val years = listOf("2026", "2025", "2024", "2023", "2022")
    private val areas = listOf("中国大陆", "中国香港", "日本", "韩国", "美国")

    fun categories(): List<Category> = listOf(
        Category("推荐", "推荐"),
        Category("电影", "电影"),
        Category("电视剧", "电视剧"),
        Category("综艺", "综艺"),
        Category("动漫", "动漫"),
        Category("纪录片", "纪录片"),
    )

    fun home(category: String, page: Int = 1): HomeResult {
        val offset = (page - 1) * 12
        val items = (0 until 12).map { i ->
            val seed = (offset + i) % titles.size
            val title = titles[seed]
            Vod(
                id = "demo-$seed",
                name = title,
                pic = "",
                remarks = when (seed % 4) { 0 -> "更新至 24 集"; 1 -> "HD 1080P"; 2 -> "完结"; else -> "热播中" },
                type = genres[seed % genres.size],
                year = years[seed % years.size],
                area = areas[seed % areas.size],
                actor = "演员 ${(seed % 9) + 1}、演员 ${(seed % 7) + 2}",
                director = "导演 ${(seed % 5) + 1}",
                description = "《$title》是一部${genres[seed % genres.size]}题材作品。本条目为界面演示数据，导入你自己的订阅源后即可显示真实内容。",
                episodes = (1..12).map { n -> Episode("第 $n 集", "demo://$seed/$n") },
                categoryId = category,
            )
        }
        return HomeResult(items, categories(), emptyList(), 12)
    }

    fun detail(id: String): Vod? {
        val seed = id.removePrefix("demo-").toIntOrNull() ?: return null
        return home("推荐", seed / 12 + 1).items.firstOrNull { it.id == id }
            ?: home("推荐").items.firstOrNull { it.id == "demo-${seed % titles.size}" }
    }

    fun search(keyword: String): List<Vod> {
        if (keyword.isBlank()) return emptyList()
        return (0 until titles.size).mapNotNull { i ->
            val item = home("推荐", i / 12 + 1).items.firstOrNull { it.id == "demo-$i" }
            if (item != null && (item.name.contains(keyword, true) || item.type.contains(keyword, true))) item else null
        }.take(40)
    }

    fun channels(): List<LiveChannel> = listOf(
        "央视一套", "央视新闻", "央视体育", "北京卫视", "东方卫视", "湖南卫视",
        "浙江卫视", "江苏卫视", "广东卫视", "深圳卫视", "影视频道", "纪实频道",
    ).mapIndexed { i, name ->
        LiveChannel(name, "demo://live/$i", if (i < 3) "央视" else "卫视")
    }
}
