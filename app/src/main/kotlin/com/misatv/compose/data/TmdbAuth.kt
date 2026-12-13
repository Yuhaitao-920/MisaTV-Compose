package com.misatv.compose.data

/**
 * TMDB 鉴权与网络诊断纯逻辑层（对齐上游 services/artwork/tmdb_auth.dart +
 * services/artwork/tmdb_network.dart）。
 *
 * 这些是无需平台通道、无副作用的纯函数，Android 端可直接移植：
 *  · 凭据归一：v3 API Key（query `api_key`）/ v4 Read Access Token（Bearer header）严格区分；
 *  · 用户整段粘贴（`Authorization: Bearer xxx` / `Bearer xxx` / 带引号 / 中文引号）先归一再判断；
 *  · 填了但明显不是 Key/Token 时给出一句话 problem 提示，设置页可即时显示；
 *  · 脱敏 masked 供日志/界面显示，绝不回显明文；
 *  · 疑似 DNS 污染地址判定（Facebook 网段/保留地址）+ 给用户看的诊断文案。
 *
 * 不配置时所有方法安全返回，零配置用户行为完全不变。
 */
object TmdbAuth {

    enum class Kind { NONE, API_KEY, READ_TOKEN }

    /**
     * 解析后的凭据。
     * [value] 为已归一（去前缀/引号/空白）的实际 Key 或 Token；[problem] 为填错时的提示。
     */
    data class Credential(
        val kind: Kind,
        val value: String,
        val problem: String = "",
    ) {
        val configured: Boolean get() = kind != Kind.NONE
        val usesBearer: Boolean get() = kind == Kind.READ_TOKEN

        /** v4 Token 才需要 Authorization 头。 */
        fun headers(): Map<String, String> =
            if (usesBearer) mapOf("Authorization" to "Bearer $value") else emptyMap()

        /** v3 Key 才需要 api_key 查询参数。 */
        fun queryParams(): Map<String, String> =
            if (configured && !usesBearer) mapOf("api_key" to value) else emptyMap()

        /** 设置页一行说明。 */
        val label: String get() = when (kind) {
            Kind.READ_TOKEN -> "v4 Read Access Token"
            Kind.API_KEY -> "v3 API Key"
            Kind.NONE -> ""
        }

        /** 日志/界面脱敏显示：保留前 4 后 4 位。 */
        val masked: String get() = when {
            !configured -> ""
            value.length <= 8 -> "••••"
            else -> "${value.take(4)}…${value.takeLast(4)}"
        }

        override fun toString(): String =
            if (configured) "TmdbCredential(${kind.name}, $masked)" else "TmdbCredential(none)"
    }

    private val V3_KEY = Regex("^[0-9a-fA-F]{32}$")
    private val JWT = Regex("^eyJ[A-Za-z0-9_-]*\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+$")
    private val RE_AUTH_PREFIX = Regex("^authorization\\s*:\\s*", RegexOption.IGNORE_CASE)
    private val RE_BEARER_PREFIX = Regex("^bearer\\s+", RegexOption.IGNORE_CASE)
    private val RE_ALNUM = Regex("^[A-Za-z0-9]+$")

    val NONE = Credential(Kind.NONE, "", "")

    /**
     * 解析用户粘贴的原始字符串：整段粘贴归一 + 形态判断 + 兜底容错。
     */
    fun parse(raw: String): Credential {
        var text = raw.trim()
        if (text.isEmpty()) return NONE
        // 整段粘贴：`Authorization: Bearer xxx`、`Bearer xxx`、带引号/中文引号的值。
        text = text.replaceFirst(RE_AUTH_PREFIX, "")
        text = text.replaceFirst(RE_BEARER_PREFIX, "")
        text = text.replace('\u201C', '"').replace('\u201D', '"')
        if (text.length >= 2 &&
            ((text.startsWith('"') && text.endsWith('"')) ||
                (text.startsWith('\'') && text.endsWith('\'')))
        ) {
            text = text.substring(1, text.length - 1)
        }
        text = text.trim()
        if (text.isEmpty()) return NONE
        if (JWT.matches(text)) return Credential(Kind.READ_TOKEN, text)
        if (V3_KEY.matches(text)) return Credential(Kind.API_KEY, text)
        // 兜底：带点的长串按 v4；≥24 位纯字母数字按 v3。
        if (text.length > 60 && !text.contains(' ')) return Credential(Kind.READ_TOKEN, text)
        if (text.length >= 24 && RE_ALNUM.matches(text)) return Credential(Kind.API_KEY, text)
        return Credential(
            Kind.NONE,
            "",
            "看起来不是 TMDB 的 API Key（32 位）或 v4 Read Access Token（eyJ 开头的长串）",
        )
    }

    /**
     * 从设置里的两个框解析出实际使用的凭据。
     * 两份都填时优先 token（走请求头，不把 key 带进 URL/日志）；
     * 兼容旧配置：令牌粘在 key 框里也能识别。
     */
    fun resolve(apiKey: String = "", readToken: String = ""): Credential {
        val token = parse(readToken)
        if (token.configured && token.usesBearer) return token
        val key = parse(apiKey)
        if (key.configured) return key
        if (token.configured) return token
        // 两份都认不出：把更具体的提示带出去（有内容的那个优先）。
        return if (readToken.trim().isNotEmpty()) token else key
    }

    // ───────────────────────── DNS 污染诊断（tmdb_network.dart） ─────────────────────────

    /** 疑似被污染 / 明显不可用的地址。 */
    fun looksLikePoisonedAddress(address: String): Boolean {
        val ip = address.trim().lowercase()
        if (ip.isEmpty()) return false
        // 保留 / 本机 / 链路本地 / 测试网段：不可能承载 TMDB。
        if (ip == "0.0.0.0" || ip == "::" || ip == "::1") return true
        if (ip.startsWith("127.") || ip.startsWith("10.")) return true
        if (ip.startsWith("192.168.") || ip.startsWith("169.254.")) return true
        if (ip.startsWith("198.18.") || ip.startsWith("198.19.")) return true
        // Facebook 网段：GB 级 DNS 污染的典型返回。
        if (ip.startsWith("157.240.")) return true
        if (Regex("^69\\.63\\.").containsMatchIn(ip)) return true
        if (Regex("^2a03:2880:").containsMatchIn(ip)) return true
        if (ip.startsWith("31.13.")) return true
        return false
    }

    /** 给用户看的一句话诊断（addresses 为直连解析到的地址）。 */
    fun describeTmdbDns(addresses: List<String>, proxyActive: Boolean): String {
        if (proxyActive) return "当前已走代理，域名由代理远端解析。"
        val usable = addresses.filterNot(::looksLikePoisonedAddress)
        if (addresses.isEmpty()) {
            return "解析不到 api.themoviedb.org 的任何地址：当前网络 DNS 有问题，改用代理即可绕过。"
        }
        if (usable.isEmpty()) {
            return "当前网络把 api.themoviedb.org 解析到 ${addresses.take(2).joinToString("、")}" +
                "（Facebook/保留地址，典型 DNS 污染），直连必然超时。请在代理软件打开「系统代理」后到" +
                " 设置 → 播放 → 网络代理 开启「跟随系统代理」，或直接填写手动代理端口。"
        }
        return "解析到 ${usable.take(2).joinToString("、")}，域名本身没被污染；若仍超时请检查代理是否在运行。"
    }
}
