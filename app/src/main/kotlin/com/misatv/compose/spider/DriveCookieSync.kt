package com.misatv.compose.spider

import android.content.Context
import com.misatv.compose.RuntimeLog
import org.json.JSONObject
import java.io.File

/**
 * 把网盘登录凭据写进加固壳真正会读的位置。
 *
 * 移植自上游 MisaTV `SpiderHostPlugin.syncDriveInternal`：WexGuard 系加固壳在
 * `init(Context, ext)` 时通过 `Init.context().getSharedPreferences(...)` 与
 * getFilesDir()/getDir("TV") 读 Cookie。只存进本 App 的普通 prefs 是没用的。
 *
 * 三个通道（与上游一致，任何一个失败都不影响其它）：
 *  1. SharedPreferences `NewWexFnw_preferences`（Wex_quark_cookie 等）
 *  2. 裸 Cookie 文件（多个根目录 × 多种文件名都写一遍）
 *  3. Pizazz/太太太硬了 家族的 JSON 三字段文件
 */
object DriveCookieSync {

    private val prefKeys = mapOf(
        "quark" to listOf("Wex_quark_cookie"),
        "uc" to listOf("Wex_ucpan_cookie"),
        "baidu" to listOf("Wex_baidu_cookie"),
        "115" to listOf("Wex_pan115_cookie", "Wex_115_cookie", "115_cookie", "cookie_115", "pan115_cookie"),
        "thunder" to listOf("thunderCfg", "Wex_thunder_token"),
        "guangya" to listOf("Wex_GuangYa_Cache", "Wex_guangya_token"),
    )

    private val fileNames = mapOf(
        "quark" to listOf(".quarkcookie", "quark_cookie.txt"),
        "uc" to listOf(".ucpancookie", "uc_cookie.txt"),
        "baidu" to listOf(".baiducookie", "baidu_cookie.txt", "baidu.txt"),
        "115" to listOf(".115cookie", "115_cookie.txt", "115.txt"),
        "thunder" to listOf(".xunleitoken", ".xunleicookie", "xunlei_token.txt", "xunlei_cookie.txt", "xunlei.txt", ".thundertoken", "thunder_token.txt"),
        "guangya" to listOf(".guangyatoken", ".guangyacookie", "guangya_token.txt", "guangya_cookie.txt", "guangya.txt", ".guangya", "guangyapan_token.txt"),
        "bili" to listOf("bili_cookie.txt", ".bilicookie"),
    )

    /**
     * @param cookies provider -> Cookie 文本；值为空表示清除该 provider。
     * @param seed 额外种子键（UC TV token、百度 user id 等）。
     */
    fun sync(context: Context, cookies: Map<String, String>, seed: Map<String, String> = emptyMap()) {
        val ctx = context.applicationContext
        runCatching { System.setProperty("java.io.tmpdir", ctx.cacheDir.absolutePath) }

        // ── 通道 1：SharedPreferences ───────────────────────────────
        runCatching {
            val edit = ctx.getSharedPreferences("NewWexFnw_preferences", Context.MODE_PRIVATE).edit()
            for ((provider, keys) in prefKeys) {
                val raw = cookies[provider].orEmpty()
                    .ifEmpty { if (provider == "aliyun") cookies["ali"].orEmpty() else "" }
                    .trim()
                for (key in keys) {
                    if (raw.isEmpty()) edit.remove(key)
                    else edit.putString(key, formatWexPrefValue(key, raw))
                }
            }
            edit.putString("pan.thread_proxy_mode", "java")
            for ((k, v) in seed) if (k.isNotEmpty() && v.isNotEmpty()) edit.putString(k, v)
            edit.apply()
        }.onFailure { RuntimeLog.warn("Drive", "写 SharedPreferences 失败: ${it.message}") }

        // ── 通道 2：裸 Cookie 文件（多根目录） ──────────────────────
        val roots = mutableSetOf<File>()
        runCatching {
            ctx.filesDir?.let { f ->
                roots.add(File(f, "TV")); roots.add(File(f, "files/TV")); roots.add(File(f, "TVBox"))
            }
            roots.add(ctx.getDir("TV", Context.MODE_PRIVATE))
            roots.add(File(ctx.dataDir, "files/TV"))
            roots.add(File(ctx.cacheDir, "TVBox"))
            roots.add(File(ctx.cacheDir, "files/TV"))
            ctx.getExternalFilesDir(null)?.let { roots.add(File(it, "TVBox")); roots.add(File(it, "TV")) }
        }
        for ((provider, names) in fileNames) {
            val value = cookies[provider].orEmpty().trim()
            for (root in roots) {
                for (name in names) {
                    runCatching {
                        val file = File(root, name)
                        if (value.isEmpty()) {
                            if (file.exists()) file.delete()
                        } else {
                            root.mkdirs()
                            file.writeText(value)
                        }
                    }
                }
            }
        }

        // ── 通道 3：Pizazz 家族 JSON 三字段 ────────────────────────
        val jsonDirs = mutableListOf<File>()
        runCatching { jsonDirs.add(File(ctx.cacheDir, "tvbox-ext/TVBox").apply { mkdirs() }) }
        runCatching { jsonDirs.add(File(android.os.Environment.getExternalStorageDirectory(), "TVBox").apply { mkdirs() }) }
        val jsonNames = mapOf(
            "quark" to "quark_cookie.txt", "uc" to "uc_cookie.txt", "baidu" to "baidu.txt",
            "aliyun" to "aliyun.txt", "thunder" to "xunlei_cookie.txt", "guangya" to "guangya_token.txt", "115" to "115.txt",
        )
        for (dir in jsonDirs) {
            for ((provider, name) in jsonNames) {
                runCatching {
                    val value = cookies[provider].orEmpty().trim()
                    val file = File(dir, name)
                    if (value.isEmpty()) {
                        if (file.exists()) file.delete()
                        return@runCatching
                    }
                    val obj = if (file.exists()) runCatching { JSONObject(file.readText()) }.getOrElse { JSONObject() } else JSONObject()
                    obj.put("cookie", value)
                    if (obj.optString("nickname").isEmpty()) obj.put("nickname", "MisaTV")
                    if (obj.optString("member_type").isEmpty()) obj.put("member_type", "1")
                    if (provider == "baidu" && seed["baidu_user_id"].orEmpty().isNotEmpty()) obj.put("userId", seed["baidu_user_id"])
                    file.writeText(obj.toString())
                }
            }
        }
        RuntimeLog.log("Drive", "凭据已注入加固壳 provider=${cookies.filterValues { it.isNotBlank() }.keys.toList()}")
    }

    private fun formatWexPrefValue(key: String, raw: String): String {
        val v = raw.trim()
        return when (key) {
            "Wex_GuangYa_Cache" -> {
                var tokenType = "Bearer"; var access = ""; var refresh = ""
                if (v.startsWith("{")) {
                    runCatching {
                        val o = JSONObject(v)
                        tokenType = o.optString("token_type").ifEmpty { o.optString("tokenType") }.ifEmpty { "Bearer" }
                        access = o.optString("access_token").ifEmpty { o.optString("accessToken") }
                        refresh = o.optString("refresh_token").ifEmpty { o.optString("refreshToken") }
                    }.onFailure { refresh = v }
                } else refresh = v
                JSONObject().put("token_type", tokenType).put("access_token", access).put("refresh_token", refresh).toString()
            }
            "thunderCfg" -> {
                var access = ""; var refresh = ""; var tokenType = "Bearer"; var userId = ""; var deviceId = ""; var peerId = ""; var expire = 0L
                if (v.startsWith("{")) {
                    runCatching {
                        val o = JSONObject(v)
                        val resp = o.optJSONObject("token_resp") ?: o
                        access = resp.optString("accessToken").ifEmpty { resp.optString("access_token") }
                        refresh = resp.optString("refreshToken").ifEmpty { resp.optString("refresh_token") }
                        tokenType = resp.optString("tokenType").ifEmpty { resp.optString("token_type") }.ifEmpty { "Bearer" }
                        userId = resp.optString("userId").ifEmpty { resp.optString("user_id") }.ifEmpty { resp.optString("sub") }
                        deviceId = o.optString("deviceId").ifEmpty { o.optString("device_id") }
                        peerId = o.optString("peerId").ifEmpty { o.optString("peer_id") }
                        val rawExp = resp.optLong("expireTime", 0L).let { if (it > 0L) it else resp.optLong("expires_end", 0L) }
                        if (rawExp > 0L) expire = if (rawExp < 1_000_000_000_000L) rawExp * 1000L else rawExp
                        else { val ein = resp.optLong("expires_in", 0L); if (ein > 0L) expire = System.currentTimeMillis() + ein * 1000L }
                    }.onFailure { refresh = v }
                } else refresh = v
                JSONObject().apply {
                    put("accessToken", access); put("refreshToken", refresh); put("tokenType", tokenType)
                    put("userId", userId); put("expireTime", expire)
                    put("authVersion", "downloadprovider-25.0.6.30")
                    put("authPackage", "com.xunlei.downloadprovider")
                    put("authClientId", "Xp6vsxz_7IYVw2BB")
                    if (deviceId.isNotEmpty()) put("deviceId", deviceId)
                    if (peerId.isNotEmpty()) put("peerId", peerId)
                }.toString()
            }
            else -> v
        }
    }
}
