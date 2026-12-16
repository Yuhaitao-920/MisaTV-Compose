package com.misatv.desktop

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.awt.image.BufferedImage
import java.util.UUID
import javax.imageio.ImageIO
import java.io.ByteArrayOutputStream

/**
 * 夸克网盘网页扫码登录（移植 AList drivers/quark_uc/qr_login.go 的 CAS 流程，实测可用）。
 *
 * 流程：
 *  1. 打开 pan.quark.cn 拿 ctoken（cas 会话）；
 *  2. getTokenForQrcodeLogin 拿二维码 token → 拼出扫码 URL；
 *  3. 把扫码 URL 编码成二维码 PNG 交给 UI 显示；
 *  4. 轮询 getServiceTicketByQrcodeToken，用户手机确认后拿到一次性 service_ticket；
 *  5. 用 ticket 请求 /account/info，把响应的 Set-Cookie（__pus/__puus/…）换成登录 Cookie。
 *
 * 产物是一个标准 Cookie 串（__puus=…; __pus=…; …），交给 DriveLogin.save 同步到蜘蛛。
 */
object QuarkQrLogin {
    private const val HOME = "https://pan.quark.cn/"
    private const val TOKEN_URL = "https://uop.quark.cn/cas/ajax/getTokenForQrcodeLogin"
    private const val TICKET_URL = "https://uop.quark.cn/cas/ajax/getServiceTicketByQrcodeToken"
    private const val EXCHANGE_URL = "https://pan.quark.cn/account/info"
    private const val CLIENT_ID = "532"
    private val AUTH_COOKIES = listOf("__pus", "__puus", "__kp", "__kps", "__ktd", "__uid")

    private const val UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) " +
        "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    sealed class Result {
        data class Progress(val message: String) : Result()
        data class LoggedIn(val cookie: String) : Result()
        data class Expired(val message: String) : Result()
        data class Failed(val message: String) : Result()
    }

    /** 独立的 cookie jar，隔离 Login CAS 会话与业务会话。 */
    class MemoryCookieJar : CookieJar {
        private val store = mutableMapOf<String, MutableList<okhttp3.Cookie>>()
        @Synchronized
        override fun saveFromResponse(url: HttpUrl, cookies: List<okhttp3.Cookie>) {
            val list = store.getOrPut(url.host) { mutableListOf() }
            cookies.forEach { c ->
                list.removeAll { it.name == c.name }
                list.add(c)
            }
        }
        @Synchronized
        override fun loadForRequest(url: HttpUrl): List<okhttp3.Cookie> =
            store[url.host]?.filter { it.expiresAt > System.currentTimeMillis() && it.matches(url) } ?: emptyList()

        @Synchronized
        fun all(): List<okhttp3.Cookie> = store.values.flatten()
    }

    private fun newClient(): Pair<OkHttpClient, MemoryCookieJar> {
        val jar = MemoryCookieJar()
        val client = OkHttpClient.Builder()
            .cookieJar(jar)
            .followRedirects(false)   // CAS 用 302 传递 token，不能自动跟随
            .followSslRedirects(false)
            .build()
        return client to jar
    }

    /** 生成二维码 PNG（zxing，白底黑码，320px）。 */
    private fun qrPng(text: String): ByteArray {
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 1,
            EncodeHintType.CHARACTER_SET to "UTF-8",
        )
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 320, 320, hints)
        val img = BufferedImage(matrix.width, matrix.height, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            img.setRGB(x, y, if (matrix[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
        }
        val out = ByteArrayOutputStream()
        ImageIO.write(img, "PNG", out)
        return out.toByteArray()
    }

    private fun baseRequest(url: HttpUrl, ctoken: String? = null): Request.Builder {
        val b = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Origin", "https://pan.quark.cn")
            .header("Referer", HOME)
            .header("Accept-Language", "zh-CN,zh;q=0.9")
        if (!ctoken.isNullOrBlank()) b.header("X-CSRF-Token", ctoken)
        return b
    }

    private fun JsonObject.int(key: String, default: Int = -1): Int =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: default
    private fun JsonObject.str(key: String): String =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun parse(body: String): JsonObject? =
        runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()

    /**
     * 启动扫码会话：拿到二维码。返回的 Session 需传给 [poll]。
     */
    suspend fun start(): StartResult = withContext(Dispatchers.IO) {
        val (client, jar) = newClient()
        // 1. 打开首页建立 CAS 会话（拿 ctoken 到 jar）
        runCatching {
            client.newCall(baseRequest(HOME.toHttpUrl()).get().build()).execute().use { it.close() }
        }
        val ctoken = jar.all().firstOrNull { it.name.equals("ctoken", true) }?.value.orEmpty()
        // 2. 申请二维码 token
        val url = TOKEN_URL.toHttpUrl().newBuilder()
            .addQueryParameter("client_id", CLIENT_ID)
            .addQueryParameter("v", "1.2")
            .addQueryParameter("request_id", UUID.randomUUID().toString())
            .addQueryParameter("uc_param_str", "")
            .build()
        val resp = try {
            client.newCall(baseRequest(url, ctoken).get().build()).execute()
        } catch (e: Exception) {
            return@withContext StartResult.Fail("连接夸克失败：${e.message?.take(60)}")
        }
        val body = resp.use { it.body?.string().orEmpty() }
        val root = parse(body)
        val status = root?.int("status") ?: -1
        val token = root?.obj("data")?.obj("members")?.str("token").orEmpty()
        if (status != 2000000 || token.isBlank()) {
            client.dispatcher.executorService.shutdown()
            return@withContext StartResult.Fail("申请二维码失败（status=$status）${body.take(60)}")
        }
        // 3. 拼扫码 URL → 二维码
        val scanUrl = "https://su.quark.cn/4_eMHBJ".toHttpUrl().newBuilder()
            .addQueryParameter("token", token)
            .addQueryParameter("client_id", CLIENT_ID)
            .addQueryParameter("ssb", "weblogin")
            .addQueryParameter("uc_param_str", "")
            .addQueryParameter("uc_biz_str", "S:custom|OPT:SAREA@0|OPT:IMMERSIVE@1|OPT:BACK_BTN_STYLE@0")
            .build().toString()
        StartResult.Ok(Session(client, jar, token, ctoken), qrPng(scanUrl), scanUrl)
    }

    sealed class StartResult {
        data class Ok(val session: Session, val png: ByteArray, val url: String) : StartResult()
        data class Fail(val message: String) : StartResult()
    }

    class Session internal constructor(
        val client: OkHttpClient,
        val jar: MemoryCookieJar,
        var token: String,
        val ctoken: String,
    ) {
        fun close() { runCatching { client.dispatcher.executorService.shutdown() } }
    }

    /** 轮询一次扫码状态。UI 每 2 秒调用一次。 */
    suspend fun poll(session: Session): Result = withContext(Dispatchers.IO) {
        if (session.token.isBlank()) return@withContext Result.Expired("二维码已过期，请刷新")

        val url = TICKET_URL.toHttpUrl().newBuilder()
            .addQueryParameter("client_id", CLIENT_ID)
            .addQueryParameter("v", "1.2")
            .addQueryParameter("request_id", UUID.randomUUID().toString())
            .addQueryParameter("token", session.token)
            .build()
        val resp = try {
            session.client.newCall(baseRequest(url, session.ctoken).get().build()).execute()
        } catch (e: Exception) {
            return@withContext Result.Progress("等待扫码…")
        }
        val body = resp.use { it.body?.string().orEmpty() }
        val root = parse(body) ?: return@withContext Result.Progress("等待扫码…")
        when (val status = root.int("status")) {
            50004001 -> Result.Progress("等待扫码…")              // 未扫描
            50004002 -> { session.token = ""; Result.Expired("二维码已过期，请刷新") }
            2000000 -> {
                val ticket = root.obj("data")?.obj("members")?.str("service_ticket").orEmpty()
                if (ticket.isBlank()) return@withContext Result.Failed("未获取到登录票据，请刷新二维码")
                session.token = "" // 票据一次性，立即停止轮询
                exchange(session, ticket)
            }
            else -> Result.Progress("等待扫码…（status=$status）")
        }
    }

    /** 用一次性 ticket 换取登录 Cookie。 */
    private fun exchange(session: Session, ticket: String): Result {
        val url = EXCHANGE_URL.toHttpUrl().newBuilder()
            .addQueryParameter("st", ticket)
            .addQueryParameter("lw", "scan")
            .build()
        val resp = try {
            session.client.newCall(baseRequest(url, session.ctoken).get().build()).execute()
        } catch (e: Exception) {
            return Result.Failed("换取登录凭证失败：${e.message?.take(60)}")
        }
        val body = resp.use { it.body?.string().orEmpty() }
        val root = parse(body)
        val success = root?.str("success")?.equals("true", true) == true ||
            (root != null && (root["success"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "true")
        if (!success) {
            return Result.Failed("夸克拒绝签发凭证：${root?.str("code") ?: body.take(60)}")
        }
        // 从 cookie jar 收集登录态字段
        val auth = LinkedHashMap<String, String>()
        session.jar.all().forEach { c ->
            if (c.name in AUTH_COOKIES && c.value.isNotBlank()) auth[c.name] = "${c.name}=${c.value}"
        }
        var cookie = AUTH_COOKIES.mapNotNull { auth[it] }.joinToString("; ")
        if (!cookie.contains("__puus") && !cookie.contains("__pus")) {
            return Result.Failed("扫码已确认但未拿到登录 Cookie，请重试")
        }
        // 只有 __pus 时，调 /config 补发 __puus
        if (!cookie.contains("__puus")) {
            cookie = trySupplementPuUS(session, cookie) ?: cookie
        }
        DesktopLog.log("QuarkQrLogin", "扫码登录成功，Cookie 字段：${AUTH_COOKIES.filter { cookie.contains(it) }}")
        return Result.LoggedIn(cookie)
    }

    /** Web 票据有时只发 __pus，用 __pus 调 /config 让服务端补 __puus。 */
    private fun trySupplementPuUS(session: Session, cookie: String): String? {
        val url = "https://drive.quark.cn/1/clouddrive/config".toHttpUrl().newBuilder()
            .addQueryParameter("pr", "ucpro").addQueryParameter("fr", "pc").build()
        val req = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Referer", HOME)
            .header("Cookie", cookie).get().build()
        val resp = try { session.client.newCall(req).execute() } catch (e: Exception) { return null }
        resp.use { r ->
            val added = LinkedHashMap<String, String>()
            r.headers("Set-Cookie").forEach { line ->
                val pair = line.substringBefore(';')
                val name = pair.substringBefore('=').trim()
                if (name in AUTH_COOKIES) added[name] = pair
            }
            if (added.isEmpty()) return null
            val merged = LinkedHashMap<String, String>()
            cookie.split(';').forEach { seg ->
                val name = seg.substringBefore('=').trim()
                if (name.isNotBlank()) merged[name] = seg.trim()
            }
            added.forEach { (k, v) -> merged[k] = v }
            return merged.values.joinToString("; ")
        }
    }
}

/** 扫码登录弹窗的 UI 状态。 */
data class QrLoginUiState(
    val message: String = "正在获取二维码…",
    val qrPng: ByteArray? = null,
    val loggedIn: Boolean = false,
    val expired: Boolean = false,
)
