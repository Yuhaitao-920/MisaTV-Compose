package com.misatv.compose.spider

import com.misatv.compose.RuntimeLog
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * 网盘「官方授权协议」登录（对齐上游 yagami-hue/MisaTV）。
 *
 * 背景：UC / 迅雷 / 光鸭的网页版在 Android WebView 里根本不渲染扫码二维码
 * （只给营销页 / 下载 App 空白页），靠 JS 抓网页二维码对其无效。上游的做法是
 * 直接走各家官方授权 API 拿二维码 / 设备码，本文件移植这些协议：
 *  - UC：GET open-api-drive.uc.cn/oauth/authorize → base64 PNG 二维码；轮询 code；兑换 token
 *  - 光鸭：POST account.guangyapan.com/v1/auth/device/code → 授权链接（二维码）；轮询 token
 *  - 迅雷：账号密码 / 短信 / refreshToken 换 token（无二维码，本文件提供 refreshToken 通道）
 */
object DriveAuth {
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun md5(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun get(url: String, headers: Map<String, String>): String {
        val b = Request.Builder().url(url)
        headers.forEach { (k, v) -> b.header(k, v) }
        return client.newCall(b.build()).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) error("HTTP ${r.code}: ${body.take(120)}")
            body
        }
    }

    private fun post(url: String, headers: Map<String, String>, bodyJson: String): String {
        val b = Request.Builder().url(url).post(bodyJson.toRequestBody(jsonMedia))
        headers.forEach { (k, v) -> b.header(k, v) }
        return client.newCall(b.build()).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) error("HTTP ${r.code}: ${body.take(120)}")
            body
        }
    }

    // ─────────────────────────── UC TV 扫码 ───────────────────────────
    private const val UC_SECRET = "&l3srvtd7p42l0d0x1u8d7yc8ye9kki4d"
    private const val UC_CLIENT = "5acf882d27b74502b7040b0c65519aa7"
    private const val UC_UA =
        "Mozilla/5.0 (Linux; U; Android 12; zh-cn; V2238A Build/V417IR) " +
            "AppleWebKit/533.1 (KHTML, like Gecko) Mobile Safari/533.1"

    data class QrSession(
        val reqId: String,
        val queryToken: String,
        val deviceId: String,
        val qrDataUrl: String,
    )

    sealed class PollResult {
        data class Ok(val code: String) : PollResult()
        object Wait : PollResult()
        data class Expired(val hint: String) : PollResult()
        data class Error(val hint: String) : PollResult()
    }

    private fun ucHeaders(method: String, path: String): Map<String, String> {
        val ts = System.currentTimeMillis()
        val sign = sha256("$method&$path&$ts$UC_SECRET")
        return mapOf(
            "User-Agent" to UC_UA,
            "x-pan-tm" to ts.toString(),
            "x-pan-token" to sign,
            "content-type" to "text/plain;charset=UTF-8",
            "x-pan-client-id" to UC_CLIENT,
        )
    }

    private fun ucQuery(extra: Map<String, String>): String {
        val base = linkedMapOf(
            "access_token" to "",
            "app_ver" to "1.6.8",
            "device_brand" to "Xiaomi",
            "platform" to "tv",
            "device_name" to "22081212C",
            "device_model" to "22081212C",
            "build_device" to "star2qltechn",
            "build_product" to "22081212C",
            "device_gpu" to "Adreno (TM) 640",
            "activity_rect" to "{}",
            "channel" to "UCTVOFFICIALWEB",
            "client_id" to UC_CLIENT,
            "scope" to "netdisk",
        )
        base.putAll(extra)
        return base.entries.joinToString("&") { (k, v) ->
            "${java.net.URLEncoder.encode(k, "UTF-8")}=${java.net.URLEncoder.encode(v, "UTF-8")}"
        }
    }

    /** 生成 UC TV 扫码会话，返回可直接显示的 base64 PNG data URL。 */
    fun ucCreate(deviceId: String = md5(System.currentTimeMillis().toString())): QrSession {
        val reqId = UUID.randomUUID().toString()
        val query = ucQuery(
            mapOf(
                "req_id" to reqId,
                "device_id" to deviceId,
                "auth_type" to "code",
                "qrcode" to "1",
                "qr_width" to "460",
                "qr_height" to "460",
            )
        )
        val raw = get("https://open-api-drive.uc.cn/oauth/authorize?$query", ucHeaders("GET", "/oauth/authorize"))
        val j = JSONObject(raw)
        val status = j.optInt("status", -1)
        val qr = j.optString("qr_data", "").replace(Regex("[\\r\\n]"), "")
        val token = j.optString("query_token", "")
        if (status != 0 || qr.isEmpty() || token.isEmpty()) {
            val msg = j.optString("error_info", "响应异常")
            error("UC TV 取码失败：$msg")
        }
        RuntimeLog.log("DriveAuth", "UC TV 二维码获取成功 reqId=${reqId.take(8)}")
        return QrSession(reqId, token, deviceId, "data:image/png;base64,$qr")
    }

    fun ucPoll(s: QrSession): PollResult {
        val query = ucQuery(
            mapOf(
                "req_id" to s.reqId,
                "device_id" to s.deviceId,
                "query_token" to s.queryToken,
            )
        )
        val raw = get("https://open-api-drive.uc.cn/oauth/code?$query", ucHeaders("GET", "/oauth/code"))
        val j = JSONObject(raw)
        val status = j.optInt("status", -1)
        val code = j.optString("code", "")
        if (status == 0 && code.isNotEmpty()) return PollResult.Ok(code)
        val errno = j.optInt("errno", 0)
        val info = j.optString("error_info", "")
        if (errno == 11003 || info.contains("未确认")) return PollResult.Wait
        if (info.contains("过期") || info.contains("失效")) {
            return PollResult.Expired(info.ifEmpty { "二维码已过期，请刷新" })
        }
        return PollResult.Error(info.ifEmpty { "轮询异常（status=$status）" })
    }

    /** 兑换 UC token；返回的 JSON 文本原样交给加固壳。 */
    fun ucExchange(s: QrSession, code: String): String {
        val body = JSONObject().apply {
            put("req_id", s.reqId)
            put("app_ver", "1.6.8")
            put("device_id", s.deviceId)
            put("device_brand", "Xiaomi")
            put("platform", "tv")
            put("device_name", "22081212C")
            put("device_model", "22081212C")
            put("build_device", "star2qltechn")
            put("build_product", "22081212C")
            put("device_gpu", "Adreno (TM) 640")
            put("activity_rect", "%7B%7D")
            put("channel", "UCTVOFFICIALWEB")
            put("code", code)
        }.toString()
        val raw = post(
            "http://api.extscreen.com/ucdrive/token",
            mapOf("User-Agent" to UC_UA, "Content-Type" to "application/json; charset=utf-8"),
            body,
        )
        val j = runCatching { JSONObject(raw) }.getOrNull() ?: error("UC TV 兑换响应异常：${raw.take(100)}")
        val data = j.optJSONObject("data")
        val access = data?.optString("access_token", "").orEmpty()
        if (access.isEmpty()) {
            val info = data?.optString("error_info", "").orEmpty().ifEmpty { j.optString("message", "HTTP 响应") }
            error("UC TV 兑换失败：$info")
        }
        RuntimeLog.log("DriveAuth", "UC TV token 兑换成功")
        return raw
    }

    // ─────────────────────────── 光鸭设备码 ───────────────────────────
    private const val GY_CLIENT = "aMe-8VSlkrbQXpUR"
    private const val GY_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    private const val GY_SCOPE = "https://www.guangyapan.com"

    data class DeviceCode(
        val deviceCode: String,
        val userCode: String,
        val authUrl: String,
    )

    fun guangyaDeviceCode(): DeviceCode {
        val raw = post(
            "https://account.guangyapan.com/v1/auth/device/code",
            mapOf(
                "content-type" to "application/json",
                "referer" to GY_SCOPE,
                "user-agent" to GY_UA,
            ),
            JSONObject().apply {
                put("scope", "user")
                put("client_id", GY_CLIENT)
            }.toString(),
        )
        val j = JSONObject(raw)
        val dc = j.optString("device_code", "")
        val auth = j.optString("verification_uri_complete", "")
            .ifEmpty { j.optString("verification_uri", "") }
        if (dc.isEmpty() || auth.isEmpty()) error("光鸭授权响应缺少 device_code / verification_uri")
        RuntimeLog.log("DriveAuth", "光鸭设备码获取成功")
        return DeviceCode(dc, j.optString("user_code", ""), auth)
    }

    /** 返回 true=授权成功（同时回调 token JSON），false=等待用户确认。 */
    fun guangyaPoll(dc: DeviceCode): String? {
        val raw = post(
            "https://account.guangyapan.com/v1/auth/token",
            mapOf(
                "content-type" to "application/json",
                "referer" to GY_SCOPE,
                "user-agent" to GY_UA,
            ),
            JSONObject().apply {
                put("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                put("device_code", dc.deviceCode)
                put("client_id", GY_CLIENT)
            }.toString(),
        )
        val j = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val access = j.optString("access_token", "")
        if (access.isEmpty()) return null
        // 规整成加固壳期望的三字段 token JSON
        val out = JSONObject().apply {
            put("token_type", j.optString("token_type", "Bearer"))
            put("access_token", access)
            put("refresh_token", j.optString("refresh_token", ""))
            put("sub", j.optString("sub", ""))
        }.toString()
        RuntimeLog.log("DriveAuth", "光鸭 token 获取成功")
        return out
    }

    // ─────────────────────────── 迅雷 refreshToken ───────────────────────────
    private const val XL_CLIENT = "Xp6vsxz_7IYVw2BB"
    private const val XL_SECRET = "Xp6vsy4tN9toTVdMSpomVdXpRmES"
    private const val XL_UA =
        "ANDROID-com.xunlei.downloadprovider/8.31.0.9726 netWorkType/5G " +
            "appid/40 deviceName/Xiaomi_M2004j7ac deviceModel/M2004J7AC " +
            "OSVersion/12 protocolVersion/301 platformVersion/10 sdkVersion/512000 " +
            "Oauth2Client/0.9 (Linux 4_14_186-perf-gddfs8vbb238b) (JAVA 0)"

    /** 用 refreshToken 换 access/refresh token，返回加固壳期望的 JSON。 */
    fun xunleiRefresh(refreshToken: String): String {
        val deviceId = UUID.randomUUID().toString().replace("-", "")
        val body = JSONObject().apply {
            put("grant_type", "refresh_token")
            put("refresh_token", refreshToken)
            put("client_id", XL_CLIENT)
            put("client_secret", XL_SECRET)
        }.toString()
        val raw = post(
            "https://xluser-ssl.xunlei.com/v1/auth/token",
            mapOf(
                "User-Agent" to XL_UA,
                "Accept" to "application/json;charset=UTF-8",
                "X-Device-Id" to deviceId,
                "X-Client-Id" to XL_CLIENT,
                "X-Client-Version" to "8.31.0.9726",
                "Content-Type" to "application/json; charset=utf-8",
            ),
            body,
        )
        val j = runCatching { JSONObject(raw) }.getOrNull() ?: error("响应异常：${raw.take(120)}")
        val access = j.optString("access_token", "").ifEmpty { j.optString("accessToken", "") }
        val newRefresh = j.optString("refresh_token", "").ifEmpty { j.optString("refreshToken", "") }
        if (access.isEmpty() || newRefresh.isEmpty()) error("refreshToken 无效：${j.optString("error_description", j.optString("error_msg", ""))}")
        val out = JSONObject().apply {
            put("accessToken", access)
            put("refreshToken", newRefresh)
            put("tokenType", j.optString("token_type", "Bearer"))
            put("userId", j.optString("sub", ""))
            put("deviceId", deviceId)
            put("expireTime", System.currentTimeMillis() + j.optLong("expires_in", 3600) * 1000L)
            put("authVersion", "downloadprovider-25.0.6.30")
            put("authPackage", "com.xunlei.downloadprovider")
            put("authClientId", XL_CLIENT)
        }.toString()
        RuntimeLog.log("DriveAuth", "迅雷 refreshToken 登录成功")
        return out
    }

    /** 光鸭授权链接生成二维码（与上游一致用 api.qrserver.com）。 */
    fun qrServerUrl(data: String, size: Int = 280): String =
        okhttp3.HttpUrl.Builder()
            .scheme("https").host("api.qrserver.com")
            .addPathSegment("v1").addPathSegment("create-qr-code").addPathSegment("")
            .addQueryParameter("size", "${size}x$size")
            .addQueryParameter("margin", "12")
            .addQueryParameter("data", data)
            .build().toString()
}
