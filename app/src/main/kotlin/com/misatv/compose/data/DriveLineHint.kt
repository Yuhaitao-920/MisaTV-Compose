package com.misatv.compose.data

/**
 * 网盘线路提示（逐规则对齐上游 services/drive/drive_line_hint.dart）。
 *
 * 回答三个问题：这条线路要登录哪个网盘？本机能保存这条凭据吗？没登录能不能照常播？
 * 用于把线路名 / 蜘蛛错误文案映射到精准的「去登录夸克」提示，而不是笼统报错。
 */
data class DriveLineHint(
    val provider: String,
    val name: String,
    val supported: Boolean,
    val webLogin: Boolean = false,   // 本机内置网页扫码登录（夸克/UC/百度）
    val optional: Boolean = false,   // 凭据是可选增强（B站：没登录也能播，只是画质受限）
    val needsToken: Boolean = false, // 除 Cookie 外还需额外授权（UC 电视端令牌）
)

object DriveLineHints {
    private data class Rule(
        val provider: String,
        val name: String,
        val patterns: List<Regex>,
        val supported: Boolean = false,
        val webLogin: Boolean = false,
        val optional: Boolean = false,
    )

    // 顺序即优先级：先认能扫码的三家，B站排数字规则之前（避免线路被 115 抢走）。
    private val rules = listOf(
        Rule("quark", "夸克网盘", listOf(Regex("夸克"), Regex("quark", RegexOption.IGNORE_CASE)), true, true),
        Rule("baidu", "百度网盘", listOf(Regex("百度"), Regex("baidu", RegexOption.IGNORE_CASE)), true, true),
        Rule("uc", "UC网盘", listOf(Regex("(^|[^a-z])uc([^a-z]|$)", RegexOption.IGNORE_CASE), Regex("优视")), true, true),
        Rule("bili", "哔哩哔哩", listOf(
            Regex("^b\\s*站", RegexOption.IGNORE_CASE),
            Regex("bilibili", RegexOption.IGNORE_CASE),
            Regex("(^|[^a-z])bili([^a-z]|$)", RegexOption.IGNORE_CASE),
            Regex("哔哩"),
        ), true, false, true),
        Rule("115", "115网盘", listOf(Regex("(^|[^0-9])115([^0-9]|$)")), true),
        Rule("aliyun", "阿里云盘", listOf(
            Regex("阿里"), Regex("aliyun", RegexOption.IGNORE_CASE),
            Regex("(^|[^a-z])ali([^a-z]|$)", RegexOption.IGNORE_CASE),
        )),
        Rule("pan123", "123云盘", listOf(Regex("(^|[^0-9])123([^0-9]|$)"), Regex("123盘"))),
        Rule("pan139", "移动云盘", listOf(Regex("(^|[^0-9])139([^0-9]|$)"), Regex("移动云"))),
        Rule("pan189", "天翼云盘", listOf(Regex("(^|[^0-9])189([^0-9]|$)"), Regex("天翼"))),
        Rule("guangya", "光鸭云盘", listOf(
            Regex("光雅"), Regex("光鸭"), Regex("guangya", RegexOption.IGNORE_CASE),
        ), true, true),
        Rule("thunder", "迅雷云盘", listOf(
            Regex("迅雷"), Regex("thunder", RegexOption.IGNORE_CASE), Regex("xunlei", RegexOption.IGNORE_CASE),
        ), true, true),
        Rule("pikpak", "PikPak", listOf(Regex("pikpak", RegexOption.IGNORE_CASE))),
        Rule("magnet", "磁力链接", listOf(Regex("磁力"), Regex("magnet", RegexOption.IGNORE_CASE))),
    )

    private val ucTokenPattern = Regex("token|高会|电视端|TV\\s*授权", RegexOption.IGNORE_CASE)

    private fun matchRule(text: String): Rule? {
        val value = text.trim()
        if (value.isEmpty()) return null
        for (rule in rules) {
            for (p in rule.patterns) {
                if (p.containsMatchIn(value)) return rule
            }
        }
        return null
    }

    private fun Rule.toHint() = DriveLineHint(provider, name, supported, webLogin, optional)

    /** 线路名（如「夸克原画」「百度」「UC」）→ 需要的网盘。 */
    fun fromFlag(flag: String): DriveLineHint? = matchRule(flag)?.toHint()

    /** 蜘蛛错误文案（如「还没有配置百度网盘 Cookie」）→ 需要补登录的网盘。 */
    fun fromMessage(message: String): DriveLineHint? {
        val rule = matchRule(message) ?: return null
        val hint = rule.toHint()
        if (!hint.supported || hint.provider != "uc") return hint
        if (!ucTokenPattern.containsMatchIn(message)) return hint
        // UC 电视端令牌：需额外授权，标记 needsToken。
        return hint.copy(needsToken = true)
    }

    /** 线路名 + 错误文案综合判断（保持与旧 detectDriveProvider 相同的返回值语义）。 */
    fun detect(hintText: String): DriveLineHint? =
        fromFlag(hintText) ?: fromMessage(hintText)
}
