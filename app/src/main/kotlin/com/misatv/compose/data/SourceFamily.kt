package com.misatv.compose.data

/**
 * v136：源类型家族判定（对齐上游 models/site_config.dart 的 SourceBean +
 * services/source/source_adapter.dart 的 SourceFamily）。
 *
 * 上游把 CMS / JS / PY / JAR / Kazumi 五种源收敛成适配器，判定口径统一放在
 * SourceBean 的派生 getter 里。本地此前这些判定散落在各处（且缺 isKazumi /
 * kindLabel / unsupportedReason），导致：
 *   · 蜘蛛调试页看不出某站点属于哪类源；
 *   · 推送源(type=-1)/未知类型没有明确提示，用户以为「导入了却不能用」。
 *
 * 这里把判定集中到一个纯逻辑扩展，任何 UI/派发处都可直接复用，不改变现有
 * 路由行为（末端仍由 Repository 按 api 前缀走对应蜘蛛）。
 */
enum class SourceFamily {
    CMS, JS, PY, JAR, KAZUMI, PUSH, UNKNOWN;

    val label: String
        get() = when (this) {
            CMS -> "CMS"
            JS -> "JS"
            PY -> "PY"
            JAR -> "JAR"
            KAZUMI -> "KAZUMI"
            PUSH -> "PUSH"
            UNKNOWN -> "UNKNOWN"
        }
}

/** 是否 CMS 源（type 0/1/4）。 */
val SiteConfig.isCms: Boolean get() = type == 0 || type == 1 || type == 4

/** JS 蜘蛛：type=3 且 api 是 nodecat:// 或含 .js。 */
val SiteConfig.isJsSpider: Boolean
    get() = type == 3 && (api.startsWith("nodecat://", true) || api.contains(".js", true))

/** issue #74：猫源 Node 服务包站点（.js.md5 订阅 / nodecat:// api）。
 *  上游用随包 Node 运行时承载；Android/TV 包无该运行时（与上游 TV 包一致），导入可见但取链会给出明确诊断。 */
val SiteConfig.isCatVodNode: Boolean
    get() = type == 3 && (api.startsWith("nodecat://", true) || api.contains(".js.md5", true))

/** PY 蜘蛛：type=3 且 api 含 .py。 */
val SiteConfig.isPySpider: Boolean get() = type == 3 && api.contains(".py", true)

/** JAR 蜘蛛：type=3 且非 JS/PY（加固壳走这里）。 */
val SiteConfig.isJarSpiderValue: Boolean get() = type == 3 && !isJsSpider && !isPySpider

/** Kazumi 规则源（type=5）。 */
val SiteConfig.isKazumi: Boolean get() = type == 5

/** 推荐型源（豆瓣/片单）只有榜单，无播资源。 */
val SiteConfig.isDouban: Boolean
    get() = type == 3 && Regex("douban|豆瓣|豆豆|片单", RegexOption.IGNORE_CASE)
        .containsMatchIn("$api $key $name")

/** 源家族判定（顺序与上游注册表一致：Kazumi→JS→PY→JAR→CMS→PUSH→UNKNOWN）。 */
val SiteConfig.family: SourceFamily
    get() = when {
        isKazumi -> SourceFamily.KAZUMI
        isJsSpider -> SourceFamily.JS
        isPySpider -> SourceFamily.PY
        isJarSpiderValue -> SourceFamily.JAR
        isCms -> SourceFamily.CMS
        type == -1 -> SourceFamily.PUSH
        else -> SourceFamily.UNKNOWN
    }

/** 该源类型是否可用（与上游 supported 对齐；JAR/加固壳本地支持，故算可用）。 */
val SiteConfig.isSupportedSource: Boolean
    get() = family in setOf(
        SourceFamily.CMS, SourceFamily.JS, SourceFamily.PY, SourceFamily.JAR, SourceFamily.KAZUMI,
    )

/** 不支持时给用户的明确原因（对齐上游 unsupportedReason；issue #74 补猫源 Node 诊断）。 */
val SiteConfig.unsupportedReason: String
    get() = when {
        isCatVodNode -> "猫源 Node 服务包（.js.md5 / nodecat://）需 Node 运行时，Android/TV 包不含，暂无法取链"
        family == SourceFamily.PUSH -> "推送源（PUSH）暂不支持"
        family == SourceFamily.UNKNOWN -> "未知源类型（type=$type），无法使用"
        else -> ""
    }

/** 展示用类型标签（对齐上游 kindLabel）。 */
val SiteConfig.kindLabel: String
    get() = when {
        type == 0 -> "CMS XML"
        type == 1 || type == 4 -> "CMS JSON"
        isKazumi -> "KAZUMI"
        isCatVodNode -> "CATVOD-NODE"
        isJsSpider -> "JS"
        isPySpider -> "PY"
        isJarSpiderValue -> "JAR"
        else -> "TYPE $type"
    }
