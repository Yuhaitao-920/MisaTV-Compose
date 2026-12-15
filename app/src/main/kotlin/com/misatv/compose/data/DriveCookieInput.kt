package com.misatv.compose.data

import org.json.JSONObject

/**
 * 网盘手动 Cookie / Token 输入的清洗与校验（纯函数，逐函数对齐上游
 * services/drive/drive_cookie_input.dart）。
 *
 * 背景：用户从浏览器 F12 / cURL 复制的 Cookie 常带 `Cookie:` 前缀、cURL 引号、
 * `Set-Cookie` 的 Path/Domain/Expires 属性，或多行 `a=b`。直接原样保存会让加固壳
 * 判未登录、取链失败。此对象在保存前把它清洗成 `a=b; c=d`，并在保存前给出
 * 「缺哪些登录态字段」的中文提示，避免静默保存半个会话。
 *
 * 只做本地清洗与粗筛，最终以在线校验为准；不改变已保存凭据的注入路径。
 */
object DriveCookieInput {
    /** 各网盘视为「登录态」的 Cookie 名；命中任意一个即可。 */
    val authCookieNames: Map<String, List<String>> = mapOf(
        "quark" to listOf("__puus", "__pus", "__puuk", "__pusd"),
        "uc" to listOf("PUVID", "__puus", "__pus", "drive_uc"),
        "baidu" to listOf("BDUSS"),
        // 115 网盘接口靠 UID + CID + SEID 三件套鉴权，任一缺失都会被判未登录。
        "115" to listOf("UID", "CID", "SEID"),
        // 哔哩哔哩只认 SESSDATA；没有它也能播 360P/480P，有它才能拿高清画质。
        "bili" to listOf("SESSDATA"),
    )

    /** Cookie 应该来自的域名，用于输入提示。 */
    val cookieDomains: Map<String, String> = mapOf(
        "quark" to "pan.quark.cn",
        "uc" to "drive.uc.cn",
        "baidu" to "pan.baidu.com",
        "115" to "115.com",
        "bili" to "bilibili.com",
        "thunder" to "pan.xunlei.com",
        "guangya" to "guangyapan.com",
    )

    /** 除登录态字段外还必须齐全的 Cookie（缺了会被服务端判成半个会话）。 */
    val requiredCookieNames: Map<String, List<String>> = mapOf(
        "115" to listOf("UID", "CID", "SEID"),
    )

    private val cookieAttributes = setOf(
        "path", "domain", "expires", "max-age", "secure", "httponly",
        "samesite", "priority", "partitioned",
    )

    /** Token 型 provider（迅雷/光鸭）：整段是一个 token，不是 a=b Cookie。 */
    fun isTokenDriveProvider(provider: String): Boolean =
        provider == "thunder" || provider == "guangya"

    /**
     * 清洗用户粘贴的 token：去首尾引号、剥 `Bearer ` 前缀、整段是 JSON 时按
     * refresh_token/access_token/token 顺序取第一个非空值（对齐上游 normalizeDriveTokenInput）。
     */
    fun normalizeTokenInput(raw: String): String {
        var value = raw.trim()
        if ((value.startsWith("\"") && value.endsWith("\"")) ||
            (value.startsWith("'") && value.endsWith("'"))
        ) {
            if (value.length >= 2) value = value.substring(1, value.length - 1).trim()
        }
        if (value.startsWith("bearer ", ignoreCase = true)) value = value.substring(7).trim()
        if (value.startsWith("{") && value.endsWith("}")) {
            runCatching {
                val decoded = JSONObject(value)
                val candidates = listOf(
                    "refresh_token", "refreshToken", "access_token", "accessToken", "token",
                )
                for (k in candidates) {
                    val c = decoded.optString(k, "")
                    if (c.trim().isNotEmpty()) return c.trim()
                }
            }
        }
        return value
    }

    /** 已清洗 Cookie 里出现的字段名。 */
    fun cookieNames(cookie: String): Set<String> = buildSet {
        for (part in cookie.split(';')) {
            val seg = part.trim()
            val eq = seg.indexOf('=')
            if (eq <= 0) continue
            add(seg.substring(0, eq).trim())
        }
    }

    /** 是否包含该网盘的登录态字段（只做粗筛，最终以在线校验为准）。 */
    fun cookieHasAuth(provider: String, cookie: String): Boolean {
        if (isTokenDriveProvider(provider)) return cookie.trim().isNotEmpty()
        val required = authCookieNames[provider].orEmpty()
        if (required.isEmpty()) return cookie.trim().isNotEmpty()
        val names = cookieNames(cookie)
        return required.any(names::contains)
    }

    /** 该 Cookie 是否已具备完整会话（登录态字段 + 必需字段）。 */
    fun cookieIsComplete(provider: String, cookie: String): Boolean {
        if (isTokenDriveProvider(provider)) return cookie.trim().isNotEmpty()
        if (!cookieHasAuth(provider, cookie)) return false
        val required = requiredCookieNames[provider].orEmpty()
        if (required.isEmpty()) return true
        val names = cookieNames(cookie)
        return required.all(names::contains)
    }

    /**
     * 把用户粘贴的内容清洗成 `a=b; c=d`。支持：
     *  · 请求头里的原始 Cookie 串；
     *  · 带 `Cookie:` 前缀的整段请求头；
     *  · 从 cURL 里复制的 `-H 'Cookie: ...'`（只取 Cookie 这一段）；
     *  · 每行一个 `a=b` 的列表；
     *  · `Set-Cookie` 形式（丢掉 Path/Domain/Expires 等属性）。
     */
    fun normalizeCookieInput(raw: String): String {
        var text = raw.trim()
        if (text.isEmpty()) return ""
        val prefix = text.indexOf("cookie:", ignoreCase = true)
        if (prefix >= 0) text = text.substring(prefix + 7)
        // cURL 里 Cookie 值后面通常跟着引号，取到引号之前即可。
        val quote = Regex("['\"]").find(text)
        if (quote != null) text = text.substring(0, quote.range.first)
        text = text.replace("\\\r\n", " ").replace("\\\n", " ").replace('\r', '\n')
        val jar = LinkedHashMap<String, String>()
        for (part in text.split(Regex("[;\\n]"))) {
            val segment = part.trim()
            if (segment.isEmpty()) continue
            val eq = segment.indexOf('=')
            if (eq <= 0) continue
            val name = segment.substring(0, eq).trim()
            val value = segment.substring(eq + 1).trim()
            if (name.isEmpty() || value.isEmpty()) continue
            if (Regex("[=;,\\s]").containsMatchIn(name)) continue
            if (name.lowercase() in cookieAttributes) continue
            jar[name] = value
        }
        return jar.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    /** 缺少登录态字段时给用户看的中文提示。 */
    fun missingHint(provider: String): String {
        if (isTokenDriveProvider(provider)) return "Token 为空"
        val names = authCookieNames[provider].orEmpty()
        if (names.isEmpty()) return "Cookie 为空"
        val required = requiredCookieNames[provider].orEmpty()
        if (required.size > 1) {
            return "Cookie 里没有找到完整的登录态字段（需要同时包含 ${required.joinToString(" / ")}），" +
                "请确认复制的是已登录状态下的完整 Cookie"
        }
        return "Cookie 里没有找到登录态字段（${names.joinToString(" / ")}），" +
            "请确认复制的是已登录状态下的完整 Cookie"
    }
}
