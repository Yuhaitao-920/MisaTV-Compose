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
 * 迅雷云盘官方 API 登录 —— 逐字对齐上游 yagami-hue/MisaTV
 * `lib/services/torrent/xunlei_cloud.dart`。
 *
 * 关键结论：迅雷网页版在 Android WebView 里必被降级成「打开APP」，
 * 靠伪装 Client Hints / viewport / 会话都无效；上游根本不用网页扫码，
 * 而是走官方 API：账号密码(v3/login) → sessionID 换 token，
 * 触发安全验证时走 sendsms → smslogin，或直接用 refresh_token 换 token。
 *
 * 只保存 access/refresh token 与设备指纹，不保存账号密码。
 */
object XunleiApi {
    private const val USER_BASE = "https://xluser-ssl.xunlei.com/v1"
    private const val CORE_LOGIN_URL = "https://xluser-ssl.xunlei.com/xluser.core.login/v3/login"
    private const val SEND_SMS_URL = "https://xluser-ssl.xunlei.com/xluser.core.login/v3/sendsms"
    private const val SMS_LOGIN_URL = "https://xluser-ssl.xunlei.com/xluser.core.login/v3/smslogin"

    private const val CLIENT_ID = "Xp6vsxz_7IYVw2BB"
    private const val CLIENT_SECRET = "Xp6vsy4tN9toTVdMSpomVdXpRmES"
    private const val APP_ID = "40"
    private const val APP_KEY = "34a062aaa22f906fca4fefe9fb3a3021"
    private const val PACKAGE_NAME = "com.xunlei.downloadprovider"

    // 账号密码登录 v3/login 的新版 App 身份
    private const val LOGIN_CLIENT_VERSION = "25.0.5.25"
    private const val LOGIN_SDK_VERSION = "513006"
    private const val LOGIN_UA = "android-ok-http-client/xl-acc-sdk/version-5.1.3.513006"

    // 短信接口身份
    private const val SMS_CLIENT_VERSION = "8.31.0.9726"
    private const val SMS_SDK_VERSION = "231500"
    private const val SMS_UA = "android-ok-http-client/xl-acc-sdk/version-5.0.12.512000"

    // 基础 API 身份（token 兑换 / 验证码盾 / 刷新）
    private const val CLIENT_VERSION = "8.31.0.9726"
    private const val API_UA =
        "ANDROID-com.xunlei.downloadprovider/8.31.0.9726 netWorkType/5G " +
            "appid/40 deviceName/Xiaomi_M2004j7ac deviceModel/M2004J7AC " +
            "OSVersion/12 protocolVersion/301 platformVersion/10 sdkVersion/512000 " +
            "Oauth2Client/0.9 (Linux 4_14_186-perf-gddfs8vbb238b) (JAVA 0)"

    // 验证码盾签名链（10 段固定盐，顺序不可变）
    private val CAPTCHA_ALGORITHMS = listOf(
        "9uJNVj/wLmdwKrJaVj/omlQ",
        "Oz64Lp0GigmChHMf/6TNfxx7O9PyopcczMsnf",
        "Eb+L7Ce+Ej48u",
        "jKY0",
        "ASr0zCl6v8W4aidjPK5KHd1Lq3t+vBFf41dqv5+fnOd",
        "wQlozdg6r1qxh0eRmt3QgNXOvSZO6q/GXK",
        "gmirk+ciAvIgA/cxUUCema47jr/YToixTT+Q6O",
        "5IiCoM9B1/788ntB",
        "P07JH0h6qoM6TSUAK2aL9T5s2QBVeY9JWvalf",
        "+oK0AN",
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private fun md5(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private fun randomHex32(): String = UUID.randomUUID().toString().replace("-", "")

    /** `div101.<deviceId><md5(sha1(deviceId+packageName+appid+appKey))>` */
    private fun deviceSign(deviceId: String): String {
        val base = "$deviceId$PACKAGE_NAME$APP_ID$APP_KEY"
        return "div101.$deviceId${md5(sha1(base))}"
    }

    /** 验证码 token 签名：timestamp 毫秒 + 10 轮 md5 链。 */
    private fun captchaSign(deviceId: String): Pair<String, String> {
        val timestamp = System.currentTimeMillis().toString()
        var text = "$CLIENT_ID$CLIENT_VERSION$PACKAGE_NAME$deviceId$timestamp"
        for (salt in CAPTCHA_ALGORITHMS) text = md5(text + salt)
        return timestamp to "1.$text"
    }

    /** 登录请求公共体（对齐官方抓包字段）。 */
    private fun loginBody(
        deviceId: String,
        peerId: String,
        clientVersion: String,
        sdkVersion: String,
        creditKey: String = "",
    ): JSONObject = JSONObject().apply {
        put("protocolVersion", "301")
        put("sequenceNo", (10000000 + (Math.random() * 90000000).toInt()).toString())
        put("platformVersion", "10")
        put("isCompressed", "0")
        put("appid", APP_ID)
        put("clientVersion", clientVersion)
        put("peerID", peerId)
        put("appName", "ANDROID-$PACKAGE_NAME")
        put("sdkVersion", sdkVersion)
        put("devicesign", deviceSign(deviceId))
        put("netWorkType", "WIFI")
        put("providerName", "NONE")
        put("deviceModel", "M2004J7AC")
        put("deviceName", "Xiaomi_M2004j7ac")
        put("OSVersion", "12")
        put("creditkey", creditKey)
        put("hl", "zh-CN")
    }

    private fun baseHeaders(deviceId: String): Map<String, String> = mapOf(
        "User-Agent" to API_UA,
        "Accept" to "application/json;charset=UTF-8",
        "X-Device-Id" to deviceId,
        "X-Client-Id" to CLIENT_ID,
        "X-Client-Version" to CLIENT_VERSION,
    )

    private fun post(url: String, headers: Map<String, String>, body: JSONObject): String {
        val req = Request.Builder().url(url).post(body.toString().toRequestBody(jsonMedia))
        headers.forEach { (k, v) -> req.header(k, v) }
        return client.newCall(req.build()).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) error("HTTP ${r.code}: ${text.take(140)}")
            text
        }
    }

    private fun obj(raw: String): JSONObject =
        runCatching { JSONObject(raw) }.getOrNull() ?: error("响应异常：${raw.take(140)}")

    private fun jwtSub(token: String): String = try {
        val part = token.split(".")[1]
        val decoded = String(
            java.util.Base64.getUrlDecoder().decode(part + "=".repeat((4 - part.length % 4) % 4)),
            Charsets.UTF_8,
        )
        JSONObject(decoded).optString("sub", "")
    } catch (_: Exception) { "" }

    // ── 设备指纹持久化（固定复用，避免触发迅雷风控）────────────────────
    private data class Device(val deviceId: String, val peerId: String)

    private fun ensureDevice(): Device {
        val repo = com.misatv.compose.data.Repository.get(com.misatv.compose.data.Repository.appContext())
        val saved = repo.xunleiDevice()
        if (saved != null && saved.first.isNotBlank() && saved.second.isNotBlank()) {
            return Device(saved.first, saved.second)
        }
        val d = Device(randomHex32(), randomHex32())
        repo.saveXunleiDevice(d.deviceId, d.peerId)
        RuntimeLog.log("XunleiApi", "生成并固定迅雷设备指纹")
        return d
    }

    // ── 登录中间结果 ───────────────────────────────────────────────────
    data class LoginStep(
        val needSms: Boolean = false,
        val creditKey: String = "",
        val smsToken: String = "",
        val reviewUrl: String = "",
        val sessionId: String = "",
        val nickName: String = "",
        val userId: String = "",
        val message: String = "",
        val credential: String = "", // 非空 = 登录成功，加固壳期望的 JSON
    ) {
        val success: Boolean get() = credential.isNotBlank()
    }

    /** 解析 v3/login / v3/smslogin 响应。 */
    private fun parseLogin(json: JSONObject): LoginStep {
        val error = json.optString("error", "")
        val code = json.optString("errorCode", json.optString("error_code", ""))
        val verifyType = json.optString("verifyType", "")
        if (error == "success" || code == "0") {
            return LoginStep(
                sessionId = json.optString("sessionID", json.optString("sessionId", "")),
                nickName = json.optString("nickName", ""),
                userId = json.optString("userID", json.optString("user_id", "")),
                message = "登录成功",
            )
        }
        val reviewUrl = json.optString("reviewurl", json.optString("reviewUrl", ""))
        val params = parseQuery(reviewUrl)
        val needSms = error == "review_panel" || code == "1007" || verifyType.isNotBlank()
        var msg = json.optString("errorDesc", json.optString("error_description", ""))
        if (msg.isBlank()) msg = if (needSms) "账号密码登录需要安全验证" else "登录失败"
        return LoginStep(
            needSms = needSms,
            reviewUrl = reviewUrl,
            creditKey = params["creditkey"] ?: params["creditKey"] ?: "",
            smsToken = params["token"] ?: "",
            userId = json.optString("userID", json.optString("user_id", "")),
            message = msg,
        )
    }

    /** 手解 query：base64 里可能有 +，不能用 Uri.decode（会把 + 变空格）。 */
    private fun parseQuery(url: String): Map<String, String> {
        val out = mutableMapOf<String, String>()
        val q = url.indexOf('?')
        if (q < 0) return out
        var s = url.substring(q + 1)
        val hash = s.indexOf('#')
        if (hash >= 0) s = s.substring(0, hash)
        for (pair in s.split('&')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            val k = if (eq < 0) pair else pair.substring(0, eq)
            val v = if (eq < 0) "" else pair.substring(eq + 1)
            out[java.net.URLDecoder.decode(k, "UTF-8")] = java.net.URLDecoder.decode(v, "UTF-8")
        }
        return out
    }

    /** 登录 meta：手机号 / 邮箱 / 用户名三选一。 */
    private fun loginMeta(username: String): Map<String, String> {
        val v = username.trim()
        return when {
            Regex("^\\w+([-+.]\\w+)*@\\w+([-. ]\\w+)*\\.\\w+([-. ]\\w+)*$").matches(v) -> mapOf("email" to v)
            v.length in 11..18 -> mapOf("phone_number" to v)
            else -> mapOf("username" to v)
        }
    }

    // ── 验证码盾（拿不到 token 不中断登录）─────────────────────────────
    private var captchaToken: String = ""

    private fun initCaptcha(
        username: String,
        device: Device,
        userId: String = "",
        action: String = "POST:/v1/auth/signin/token",
    ): String = try {
        val sign = captchaSign(device.deviceId)
        val meta = JSONObject().apply {
            put("client_version", CLIENT_VERSION)
            put("package_name", PACKAGE_NAME)
            put("timestamp", sign.first)
            put("captcha_sign", sign.second)
            if (username.isNotBlank()) put("username", username.trim())
            if (userId.isNotBlank()) put("user_id", userId.trim())
        }
        val body = JSONObject().apply {
            put("action", action)
            put("captcha_token", captchaToken)
            put("client_id", CLIENT_ID)
            put("device_id", device.deviceId)
            put("meta", meta)
            put("redirect_uri", "xlaccsdk01://xunlei.com/callback?state=harbor")
        }
        val reply = obj(post("$USER_BASE/shield/captcha/init", baseHeaders(device.deviceId), body))
        val token = reply.optString("captcha_token", "")
        if (token.isNotBlank()) captchaToken = token
        token
    } catch (e: Exception) {
        RuntimeLog.log("XunleiApi", "验证码盾初始化失败（继续）：${e.message}")
        ""
    }

    /** 用 sessionID 换取 access/refresh token，产出加固壳期望的凭据 JSON。 */
    private fun finishLogin(step: LoginStep, username: String, device: Device): String {
        val captcha = initCaptcha(username, device, step.userId)
        val headers = baseHeaders(device.deviceId).toMutableMap()
        if (captcha.isNotBlank()) headers["X-Captcha-Token"] = captcha
        val body = JSONObject().apply {
            put("client_id", CLIENT_ID)
            put("client_secret", CLIENT_SECRET)
            put("provider", "access_end_point_token")
            put("signin_token", step.sessionId)
        }
        val reply = obj(post("$USER_BASE/auth/signin/token?client_id=$CLIENT_ID", headers, body))
        return buildCredential(reply, step.nickName, step.userId, device)
    }

    /** 统一产出加固壳凭据 JSON（与 DriveAuth.xunleiRefresh 结构一致）。 */
    private fun buildCredential(
        reply: JSONObject,
        nickName: String,
        userIdFallback: String,
        device: Device,
    ): String {
        val access = reply.optString("access_token", reply.optString("accessToken", ""))
        val refresh = reply.optString("refresh_token", reply.optString("refreshToken", ""))
        if (access.isBlank() || refresh.isBlank()) {
            error("令牌兑换失败：${reply.optString("error_description", reply.optString("error", "未知错误"))}")
        }
        val expires = reply.optLong("expires_in", 3600L)
        var uid = reply.optString("sub", "").ifBlank { userIdFallback }
        if (uid.isBlank()) uid = jwtSub(access)
        return JSONObject().apply {
            put("accessToken", access)
            put("refreshToken", refresh)
            put("tokenType", reply.optString("token_type", "Bearer").ifBlank { "Bearer" })
            put("userId", uid)
            put("nickName", nickName)
            put("deviceId", device.deviceId)
            put("peerId", device.peerId)
            put("expireTime", System.currentTimeMillis() + expires * 1000L)
            put("authVersion", "downloadprovider-25.0.6.30")
            put("authPackage", PACKAGE_NAME)
            put("authClientId", CLIENT_ID)
        }.toString()
    }

    // ── 对外：账号密码登录 ─────────────────────────────────────────────
    fun loginWithPassword(username: String, password: String): LoginStep {
        val name = username.trim()
        if (name.isBlank() || password.isEmpty()) error("请填写迅雷账号和密码")
        val device = ensureDevice()
        val body = loginBody(device.deviceId, device.peerId, LOGIN_CLIENT_VERSION, LOGIN_SDK_VERSION).apply {
            put("userName", name)
            put("passWord", password)
            put("verifyKey", "")
            put("verifyCode", "")
            put("isMd5Pwd", "0")
        }
        val json = obj(post(
            CORE_LOGIN_URL,
            mapOf("User-Agent" to LOGIN_UA, "Content-Type" to "application/json"),
            body,
        ))
        val step = parseLogin(json)
        if (step.needSms) {
            RuntimeLog.log("XunleiApi", "账号密码登录触发安全验证，转短信流程")
            return step
        }
        if (step.sessionId.isBlank()) {
            error(if (step.message == "登录成功" || step.message.isBlank()) "登录响应缺少 sessionID，请重试一次" else step.message)
        }
        val credential = finishLogin(step, name, device)
        RuntimeLog.log("XunleiApi", "迅雷账号密码登录成功")
        return step.copy(credential = credential)
    }

    // ── 对外：发送短信验证码 ───────────────────────────────────────────
    fun sendSms(mobile: String): LoginStep {
        val phone = mobile.trim()
        if (phone.isBlank()) error("请填写手机号")
        val device = ensureDevice()
        val body = loginBody(device.deviceId, device.peerId, SMS_CLIENT_VERSION, SMS_SDK_VERSION).apply {
            put("mobile", phone)
            put("register", "0")
        }
        val json = obj(post(
            SEND_SMS_URL,
            mapOf("User-Agent" to SMS_UA, "Content-Type" to "application/json"),
            body,
        ))
        val creditKey = json.optString("creditkey", json.optString("creditKey", ""))
        val token = json.optString("token", "")
        if (creditKey.isBlank()) {
            error(json.optString("errorDesc", json.optString("error_description", "短信发送失败，请重试")))
        }
        RuntimeLog.log("XunleiApi", "迅雷短信验证码已发送")
        return LoginStep(needSms = true, creditKey = creditKey, smsToken = token, message = "验证码已发送")
    }

    // ── 对外：短信验证码登录 ───────────────────────────────────────────
    fun loginWithSms(mobile: String, code: String, creditKey: String, smsToken: String): String {
        val phone = mobile.trim()
        val smsCode = code.trim()
        if (phone.isBlank() || smsCode.isBlank()) error("请填写手机号和短信验证码")
        val device = ensureDevice()
        val body = loginBody(device.deviceId, device.peerId, SMS_CLIENT_VERSION, SMS_SDK_VERSION, creditKey).apply {
            put("mobile", phone)
            put("smsCode", smsCode)
            put("token", smsToken)
            put("register", "0")
        }
        val json = obj(post(
            SMS_LOGIN_URL,
            mapOf("User-Agent" to SMS_UA, "Content-Type" to "application/json"),
            body,
        ))
        val step = parseLogin(json)
        if (step.sessionId.isBlank()) {
            error(if (step.message == "登录成功" || step.message.isBlank()) "短信验证码校验失败，请重试" else step.message)
        }
        val credential = finishLogin(step, phone, device)
        RuntimeLog.log("XunleiApi", "迅雷短信登录成功")
        return credential
    }

    // ── 对外：refresh_token 登录 ───────────────────────────────────────
    fun loginWithRefreshToken(refreshToken: String): String {
        val token = refreshToken.trim()
        if (token.isBlank()) error("请填写 refresh_token")
        val device = ensureDevice()
        val body = JSONObject().apply {
            put("grant_type", "refresh_token")
            put("refresh_token", token)
            put("client_id", CLIENT_ID)
            put("client_secret", CLIENT_SECRET)
        }
        val reply = try {
            obj(post("$USER_BASE/auth/token", baseHeaders(device.deviceId), body))
        } catch (e: Exception) {
            error("刷新令牌无效：${e.message}")
        }
        val credential = buildCredential(reply, "", "", device)
        RuntimeLog.log("XunleiApi", "迅雷 refresh_token 登录成功")
        return credential
    }
}
