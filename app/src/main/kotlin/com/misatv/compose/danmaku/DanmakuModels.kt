package com.misatv.compose.danmaku

import com.misatv.compose.danmaku.DanmakuUtil.endpointLabel
import com.misatv.compose.danmaku.DanmakuUtil.normalizeEndpointBase
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 弹幕显示偏好与接口清单（对齐上游 DanmakuSettings / DanmakuEndpoint）。 */
private val dmJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
}

@Serializable
data class DanmakuEndpoint(
    val name: String = "",
    val url: String = "",
    val enabled: Boolean = true,
)

/** 内置弹幕源清单：默认只启用「炊烟袅袅」，对齐上游 builtinDanmakuEndpoints。 */
val BUILTIN_DANMAKU_ENDPOINTS: List<DanmakuEndpoint> = listOf(
    DanmakuEndpoint("炊烟袅袅", "https://danmu.cynn.top/cynnsq", true),
    DanmakuEndpoint("LogVar", "https://dm.abai.ccwu.cc/abai", false),
    DanmakuEndpoint("御坂", "https://dmk.abai.ccwu.cc/api/v1/abaibai", false),
    DanmakuEndpoint("Lily", "https://danmu.lily.lat/lilyemby", false),
    DanmakuEndpoint("Lily", "https://danmu.longemby.com/lilyemby", false),
    DanmakuEndpoint("墨云阁", "https://danmu.wangziyang.top/020116", false),
    DanmakuEndpoint("麦当劳", "https://logo.saodu.work:8888", false),
    DanmakuEndpoint("麦当劳", "https://ybdm.saodu.wang:9999/api/v1/IN5H9udKhmMMklvDYVPs", false),
    DanmakuEndpoint("W佬", "https://dm.660505.xyz:8443/a123456", false),
    DanmakuEndpoint("稳健", "https://dandan.wenjian.de/wenjian", false),
    DanmakuEndpoint("鸢尾 Iris", "https://justdanmu.irisnb.com/iris-danmu", false),
    DanmakuEndpoint("夏天", "https://dm.wodenas.xin/xiatianemby", false),
    DanmakuEndpoint("Uncle Joel", "https://dmfl.us.ci", false),
    DanmakuEndpoint("小助理", "https://danmu.qianting168.com/456765847636987622146901", false),
    DanmakuEndpoint("睡觉", "https://danmu.0000996.xyz", false),
    DanmakuEndpoint("晨曦", "https://dm.199333.xyz/dm", false),
    DanmakuEndpoint("乔蒂深", "https://logvarrn.278612356.xyz/steven", false),
    DanmakuEndpoint("乔蒂深", "https://logvardm.278612356.xyz/steven", false),
    DanmakuEndpoint("dx.sld.tw", "https://dx.sld.tw", false),
    DanmakuEndpoint("dm.626258.xyz", "https://dm.626258.xyz", false),
    DanmakuEndpoint("dmapi.6565n.xyz", "https://dmapi.6565n.xyz", false),
    DanmakuEndpoint("88920.dpdns.org", "https://88920.dpdns.org", false),
    DanmakuEndpoint("logvar.hhht.cc.cd", "https://logvar.hhht.cc.cd", false),
    DanmakuEndpoint("logvar-danmu.rinrin.top", "https://logvar-danmu.rinrin.top", false),
    DanmakuEndpoint("Dm.lJiaoVm.com", "https://Dm.lJiaoVm.com/luosen", false),
    DanmakuEndpoint("logvar-rinrin.netlify.app", "https://logvar-rinrin.netlify.app/r1NYa9i", false),
    DanmakuEndpoint("danmu-api-five-pink", "https://danmu-api-five-pink.vercel.app/999999", false),
    DanmakuEndpoint("logdanmu.kongcheng666", "https://logdanmu.kongcheng666.dpdns.org/a123456", false),
)

fun defaultDanmakuEndpoints(): List<DanmakuEndpoint> = BUILTIN_DANMAKU_ENDPOINTS.toList()

/** 一条弹幕（B 站格式解析后）。 */
data class DanmakuItem(
    val time: Double,
    val type: String,   // scroll / top / bottom
    val text: String,
    val size: Int,
    val color: String,  // #rrggbb
)

/** 剧集级候选（comment 接口需要 episodeId）。 */
@Serializable
data class DanmakuCandidate(
    val episodeId: Int = 0,
    val title: String = "",
    val episodeTitle: String = "",
    val episodeNumber: String = "",
    val source: String = "",
    val sourceName: String = "",
)

/** 番剧级候选（search/anime 返回，episode 列表需再用 bangumiId 拉取）。 */
data class DanmakuAnime(
    val animeId: Int,
    val title: String,
    val bangumiId: Int,
    val kind: String = "",
    val episodeCount: Int = 0,
    val source: String = "",
    val sourceName: String = "",
)

/** 弹幕设置（JSON 存 SharedPreferences，字段对齐上游 DanmakuSettings）。 */
@Serializable
data class DanmakuSettings(
    val enabled: Boolean = false,
    val regionRatio: Float = 1f,
    val fontSize: Float = 24f,
    val opacity: Float = 0.85f,
    val density: Float = 1f,
    val speed: Float = 110f,
    val offset: Float = 0f,
    val endpoints: List<DanmakuEndpoint> = defaultDanmakuEndpoints(),
    val blockWords: List<String> = emptyList(),
    val endpointsRev: Int = 2,
) {
    fun toJsonString(): String = runCatching { dmJson.encodeToString(this) }.getOrDefault("{}")

    companion object {
        fun fromJsonString(raw: String?): DanmakuSettings {
            if (raw.isNullOrBlank()) return DanmakuSettings()
            val d = runCatching { dmJson.decodeFromString<DanmakuSettings>(raw) }.getOrNull()
                ?: return DanmakuSettings()
            val valid = d.endpoints.mapNotNull { e ->
                val n = normalizeEndpointBase(e.url)
                if (n.isEmpty()) null else e.copy(url = n, name = e.name.ifBlank { endpointLabel(n) })
            }.distinctBy { it.url }
            return d.copy(
                regionRatio = d.regionRatio.coerceIn(0.1f, 1f),
                fontSize = d.fontSize.coerceIn(12f, 48f),
                opacity = d.opacity.coerceIn(0.1f, 1f),
                density = d.density.coerceIn(0.1f, 1f),
                speed = d.speed.coerceIn(20f, 400f),
                endpoints = if (valid.isEmpty()) defaultDanmakuEndpoints() else valid,
            )
        }
    }
}
