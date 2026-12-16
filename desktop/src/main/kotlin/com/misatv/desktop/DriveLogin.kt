package com.misatv.desktop

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.net.URI

/**
 * 桌面端网盘登录（对齐上游 drive_login_types.dart / drive_cookie_input.dart /
 * spider_env.dart）。
 *
 * 上游 Windows 版把登录态直接存到几类蜘蛛固定读取的文件里；桌面复刻必须写同样
 * 的文件，否则蜘蛛 playerContent 会回「还没有配置夸克 Cookie，请先去配置中心
 * 登录夸克」。这里把全部通道一次写齐，并在每次保存/删除凭据后、引擎启动前同步。
 */
@Serializable
data class DriveAccount(
    val provider: String = "",
    val label: String = "",
    val cookie: String = "",
    val updatedAt: Long = 0L,
) {
    val isLoggedIn get() = cookie.isNotBlank()
}

object DriveLogin {
    data class Provider(
        val key: String,
        val label: String,
        val loginUrl: String,
        val domain: String,
        val authCookies: List<String>,
        val requiredCookies: List<String> = emptyList(),
        val token: Boolean = false,
    )

    /** 与上游 driveProviderNames / driveWebLoginProviders 对齐。 */
    val providers = listOf(
        Provider("quark", "夸克网盘", "https://pan.quark.cn/login", "pan.quark.cn",
            listOf("__puus", "__pus", "__puuk", "__pusd")),
        Provider("uc", "UC 网盘", "https://drive.uc.cn/", "drive.uc.cn",
            listOf("PUVID", "__puus", "__pus", "drive_uc")),
        Provider("baidu", "百度网盘", "https://passport.baidu.com/v2/?login&tpl=netdisk&u=https%3A%2F%2Fpan.baidu.com%2Fdisk%2Fhome",
            "pan.baidu.com", listOf("BDUSS")),
        Provider("115", "115 网盘", "https://115.com/", "115.com",
            listOf("UID", "CID", "SEID"), listOf("UID", "CID", "SEID")),
        Provider("bili", "哔哩哔哩", "https://passport.bilibili.com/login", "bilibili.com",
            listOf("SESSDATA")),
        Provider("thunder", "迅雷云盘", "https://pan.xunlei.com/", "pan.xunlei.com",
            emptyList(), token = true),
        Provider("guangya", "光鸭云盘", "https://www.guangyapan.com/", "guangyapan.com",
            emptyList(), token = true),
        Provider("pan189", "天翼云盘", "https://cloud.189.cn/", "cloud.189.cn", listOf("SessionID")),
        Provider("pan123", "123 云盘", "https://www.123pan.com/", "www.123pan.com", listOf("token")),
        Provider("pan139", "移动云盘", "https://yun.139.com/", "yun.139.com", listOf("Cookie")),
        Provider("pan1me", "一号盘", "https://www.1me.com/", "www.1me.com", listOf("token")),
        Provider("panlian", "盘链", "", "", listOf("token")),
        Provider("guanying", "挂载直链", "", "", listOf("token")),
        Provider("woniu", "蜗牛 4K", "", "", listOf("token")),
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val accountFile: File get() = File(DesktopPaths.root(), "drive_accounts.json")

    fun provider(key: String): Provider? = providers.firstOrNull { it.key == key }

    fun load(): List<DriveAccount> = runCatching {
        if (!accountFile.exists()) return emptyList()
        val text = accountFile.readText().trim()
        if (text.isEmpty()) return emptyList()
        json.decodeFromString<List<DriveAccount>>(text)
    }.getOrDefault(emptyList())

    fun save(list: List<DriveAccount>) {
        runCatching {
            accountFile.writeText(json.encodeToString(kotlinx.serialization.serializer<List<DriveAccount>>(), list))
        }.onFailure { DesktopLog.warn("DriveLogin", "保存失败: ${it.message}") }
    }

    /** cURL / Cookie: 请求头 / 每行一对 / Set-Cookie 统一清洗成 a=b; c=d。 */
    fun normalize(raw: String): String {
        var text = raw.trim()
        if (text.isEmpty()) return ""
        val prefix = text.lowercase().indexOf("cookie:")
        if (prefix >= 0) text = text.substring(prefix + 7)
        val quote = text.indexOfFirst { it == '\'' || it == '"' }
        if (quote >= 0) text = text.substring(0, quote)
        val attrs = setOf("path", "domain", "expires", "max-age", "secure", "httponly", "samesite", "priority", "partitioned")
        val jar = LinkedHashMap<String, String>()
        text.replace("\\r\\n", " ").replace("\\n", " ")
            .replace('\r', '\n').split(';', '\n').forEach { part ->
                val seg = part.trim()
                val eq = seg.indexOf('=')
                if (eq <= 0) return@forEach
                val name = seg.substring(0, eq).trim()
                val value = seg.substring(eq + 1).trim()
                if (name.isEmpty() || value.isEmpty()) return@forEach
                if (attrs.contains(name.lowercase())) return@forEach
                jar[name] = value
            }
        return jar.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    /** 返回 null 表示合法；否则返回给用户看的错误提示。 */
    fun validate(key: String, raw: String): String? {
        val p = provider(key) ?: return "未知网盘"
        var value = raw.trim()
        if ((value.startsWith("\"") && value.endsWith("\"")) ||
            (value.startsWith("'") && value.endsWith("'")) && value.length >= 2) {
            value = value.substring(1, value.length - 1).trim()
        }
        if (value.lowercase().startsWith("bearer ")) value = value.substring(7).trim()
        if (value.isEmpty()) return "Cookie / Token 不能为空"
        if (p.token) return null
        val value2 = normalize(value)
        if (value2.isEmpty()) return "没有解析出有效的 Cookie 键值对"
        val names = value2.split(';').map { it.substringBefore('=').trim() }.toSet()
        val required = p.requiredCookies.ifEmpty { p.authCookies }
        if (required.isNotEmpty() && required.none { names.contains(it) }) {
            return "没有找到登录态字段（${required.joinToString(" / ")}），请复制已登录状态下的完整 Cookie"
        }
        if (p.requiredCookies.size > 1 && !p.requiredCookies.all { names.contains(it) }) {
            return "Cookie 不完整，需要同时包含 ${p.requiredCookies.joinToString(" / ")}"
        }
        return null
    }

    fun openLoginPage(key: String) {
        val url = provider(key)?.loginUrl?.takeIf { it.isNotBlank() } ?: return
        runCatching {
            if (java.awt.Desktop.isDesktopSupported() &&
                java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)
            ) {
                java.awt.Desktop.getDesktop().browse(URI(url))
            } else {
                DesktopLog.warn("DriveLogin", "系统不支持打开浏览器，请手动访问 $url")
            }
        }.onFailure { DesktopLog.warn("DriveLogin", "打开登录页失败: ${it.message}") }
    }

    /** 把 provider → 凭据同步到蜘蛛实际读取的全部通道。 */
    fun sync(accounts: List<DriveAccount>, ext: String = "") {
        val cookies = LinkedHashMap<String, String>()
        accounts.forEach { a ->
            val v = if (provider(a.provider)?.token == true) normalizeToken(a.cookie) else normalize(a.cookie)
            if (a.provider.isNotBlank() && v.isNotBlank()) cookies[a.provider.lowercase()] = v
        }
        guard("wex") { syncWexFiles(cookies) }
        guard("aowu") { syncAowuFiles(cookies) }
        guard("prefs") { syncPrefs(cookies) }
        guard("pizazz") { syncPizazz(cookies) }
        guard("site") { syncSiteCookieFiles(cookies) }
        guard("clouddrive") { syncCloudDrive(cookies, ext) }
        DesktopLog.log("DriveLogin", "凭据已同步 ${cookies.keys.joinToString(",").ifBlank { "（空）" }}")
    }

    private inline fun guard(tag: String, block: () -> Unit) {
        runCatching(block).onFailure { DesktopLog.warn("DriveLogin", "$tag 通道失败: ${it.message}") }
    }

    private val wexFiles = mapOf(
        "quark" to listOf(".quarkcookie", "quark_cookie.txt"),
        "uc" to listOf(".ucpancookie", "uc_cookie.txt"),
        "baidu" to listOf(".baiducookie", "baidu_cookie.txt", "baidu.txt"),
        "115" to listOf(".115cookie", "115_cookie.txt"),
        "thunder" to listOf(".xunleitoken", ".xunleicookie", ".thundertoken", "xunlei_token.txt", "xunlei_cookie.txt", "thunder_token.txt", "xunlei.txt"),
        "guangya" to listOf(".guangyatoken", ".guangyacookie", "guangya_token.txt", "guangya_cookie.txt", "guangya.txt"),
    )

    private val prefsKeys = mapOf(
        "quark" to listOf("Wex_quark_cookie"),
        "uc" to listOf("Wex_ucpan_cookie"),
        "baidu" to listOf("Wex_baidu_cookie"),
        "115" to listOf("Wex_pan115_cookie", "Wex_115_cookie"),
        "thunder" to listOf("thunderCfg", "Wex_thunder_token"),
        "guangya" to listOf("Wex_GuangYa_Cache", "Wex_guangya_token"),
        "pan189" to listOf("Wex_pan189_cookie"),
        "pan123" to listOf("Wex_123_Login"),
        "bili" to listOf("Wex_bili_cookie"),
        "pan139" to listOf("Wex_139_cookie"),
        "pan1me" to listOf("Wex_pan1me_cookie"),
        "panlian" to listOf("Wex_panlian_account"),
        "guanying" to listOf("Wex_guanying_cookie"),
        "woniu" to listOf("Wex_WoNiu4K_Cookie"),
    )
    private const val prefsName = "NewWexFnw_preferences"

    private fun syncWexFiles(cookies: Map<String, String>) {
        val dir = File(DesktopPaths.spiderCacheDir(), "files/TV")
        wexFiles.forEach { (provider, names) ->
            val value = cookies[provider].orEmpty()
            names.forEach { name ->
                val f = File(dir, name)
                if (value.isEmpty()) { if (f.exists()) f.delete(); return@forEach }
                dir.mkdirs()
                f.writeText(value)
            }
        }
    }

    private fun syncAowuFiles(cookies: Map<String, String>) {
        val dir = File(DesktopPaths.spiderCacheDir(), "files/aowu")
        wexFiles.forEach { (provider, names) ->
            val value = cookies[provider].orEmpty()
            if (value.isEmpty()) return@forEach
            dir.mkdirs()
            names.forEach { File(dir, it).writeText(value) }
            File(dir, "$provider.auth").writeText("{\"cookie\":${q(value)},\"value\":${q(value)}}")
        }
    }

    private fun syncPrefs(cookies: Map<String, String>) {
        val lines = mutableListOf<String>()
        prefsKeys.forEach { (provider, keys) ->
            val value = cookies[provider].orEmpty()
            if (value.isEmpty()) return@forEach
            keys.forEach { key ->
                val formatted = when (key) {
                    "Wex_GuangYa_Cache" -> "{\"token_type\":\"Bearer\",\"access_token\":\"\",\"refresh_token\":${q(value)}}"
                    "thunderCfg" -> q(value)
                    else -> value
                }
                lines += "$prefsName\t$key\t${clean(formatted)}"
            }
        }
        // 桌面没有 Go 代理（ARM32 + root 场景），强制 Java 多线程取流。
        lines += "$prefsName\tpan.thread_proxy_mode\tjava"
        val file = File(DesktopPaths.spiderCacheDir(), "shared_prefs/seed.txt")
        file.parentFile.mkdirs()
        file.writeText(lines.joinToString("\n", postfix = "\n"))
    }

    private fun syncPizazz(cookies: Map<String, String>) {
        val dir = File(System.getProperty("java.io.tmpdir"), "tvbox-ext/TVBox")
        val simple = mapOf(
            "quark" to "quark_cookie.txt", "uc" to "uc_cookie.txt",
            "baidu" to "baidu.txt", "aliyun" to "aliyun.txt",
        )
        simple.forEach { (key, name) ->
            val value = cookies[key].orEmpty()
            val f = File(dir, name)
            if (value.isEmpty()) { if (f.exists()) f.delete(); return@forEach }
            var nickname = "MisaTV"
            var memberType = "1"
            var userId = ""
            var username = ""
            runCatching {
                val old = f.readText()
                val m = Regex("\"nickname\"\\s*:\\s*\"([^\"]+)\"").find(old)?.groupValues?.get(1)
                val t = Regex("\"member_type\"\\s*:\\s*\"([^\"]+)\"").find(old)?.groupValues?.get(1)
                val u = Regex("\"userId\"\\s*:\\s*\"([^\"]+)\"").find(old)?.groupValues?.get(1)
                val un = Regex("\"username\"\\s*:\\s*\"([^\"]+)\"").find(old)?.groupValues?.get(1)
                if (!m.isNullOrBlank()) nickname = m
                if (!t.isNullOrBlank()) memberType = t
                if (!u.isNullOrBlank()) userId = u
                if (!un.isNullOrBlank()) username = un
            }
            val body = StringBuilder("{\"cookie\":${q(value)}}")
            if (key == "quark" || key == "uc") {
                body.append(",\"nickname\":${q(nickname)},\"member_type\":${q(memberType)}")
            }
            if (userId.isNotBlank()) body.append(",\"userId\":${q(userId)}")
            if (username.isNotBlank()) body.append(",\"username\":${q(username)}")
            dir.mkdirs()
            f.writeText(body.append('}').toString())
        }
        mapOf("thunder" to "xunlei.txt", "guangya" to "guangya.txt").forEach { (key, name) ->
            val value = cookies[key].orEmpty()
            val f = File(dir, name)
            if (value.isEmpty()) { if (f.exists()) f.delete(); return@forEach }
            val seed = ("MisaTV:$key:$value").toByteArray()
            val bytes = ByteArray(16)
            seed.forEachIndexed { i, b -> bytes[i % 16] = ((bytes[i % 16].toInt() * 31 + b.toInt() + i) and 0xff).toByte() }
            val deviceId = bytes.joinToString("") { "%02x".format(it) }
            val end = System.currentTimeMillis() + 7200_000L
            val body = "{\"token_resp\":{\"token_type\":\"Bearer\",\"access_token\":${q(value)}," +
                "\"refresh_token\":\"\",\"sub\":\"\",\"expires_in\":7200,\"expires_end\":$end}," +
                "\"deviceid\":${q(deviceId)},\"username\":\"MisaTV\"}"
            dir.mkdirs()
            f.writeText(body)
        }
    }

    private fun syncSiteCookieFiles(cookies: Map<String, String>) {
        val dir = File(DesktopPaths.root(), "TVBox")
        dir.mkdirs()
        mapOf("bili" to "bili_cookie.txt", "115" to "115.txt",
            "thunder" to "xunlei_token.txt", "guangya" to "guangya_token.txt")
            .forEach { (key, name) -> File(dir, name).writeText(cookies[key].orEmpty()) }
    }

    private fun syncCloudDrive(cookies: Map<String, String>, ext: String) {
        val targets = mutableSetOf(File(DesktopPaths.root(), "tvfan/Cloud-drive.txt"))
        runCatching {
            val obj = json.parseToJsonElement(ext) as? JsonObject
            val rel = (obj?.get("Cloud-drive") as? JsonPrimitive)?.content.orEmpty()
            if (rel.isNotBlank() && !Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(rel)) {
                targets += File(DesktopPaths.root(), rel.replace(Regex("^\\.{0,2}/+"), ""))
            }
        }
        val keys = setOf("quarkCookie", "ucCookie", "baiduCookie", "115Cookie", "biliCookie",
            "xunleiToken", "xunleiCookie", "thunderCookie", "guangyaToken", "guangyaCookie")
        targets.forEach { file ->
            val obj = LinkedHashMap<String, String>()
            runCatching {
                if (file.exists()) {
                    json.parseToJsonElement(file.readText()).jsonObject.forEach { (k, v) ->
                        if (v is JsonPrimitive && !keys.contains(k)) obj[k] = v.content
                    }
                }
            }
            cookies.forEach { (k, v) ->
                when (k) {
                    "quark" -> obj["quarkCookie"] = v
                    "uc" -> obj["ucCookie"] = v
                    "baidu" -> obj["baiduCookie"] = v
                    "115" -> obj["115Cookie"] = v
                    "bili" -> obj["biliCookie"] = v
                    "thunder" -> { obj["xunleiToken"] = v; obj["xunleiCookie"] = v; obj["thunderCookie"] = v }
                    "guangya" -> { obj["guangyaToken"] = v; obj["guangyaCookie"] = v }
                }
            }
            file.parentFile.mkdirs()
            file.writeText("{" + obj.entries.joinToString(",") { "${q(it.key)}:${q(it.value)}" } + "}")
        }
    }

    private fun normalizeToken(raw: String): String {
        var v = raw.trim().trim('"', '\'')
        if (v.startsWith("{")) {
            runCatching {
                val o = json.parseToJsonElement(v).jsonObject
                v = listOf("refresh_token", "refreshToken", "access_token", "accessToken", "token")
                    .firstNotNullOfOrNull { key ->
                        (o[key] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
                    } ?: v
            }
        }
        return v.removePrefix("Bearer ").trim()
    }

    private fun clean(v: String) = v.replace(Regex("[\\r\\n\\t]"), "").trim()
    private fun q(v: String): String = "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"")
        .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\""
}
