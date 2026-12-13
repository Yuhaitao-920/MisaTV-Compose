package com.misatv.compose.player

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.misatv.compose.RuntimeLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI
import java.util.Locale

/** Single Media3 player shared by the Compose page and the background session. */
object PlayerHub {
    @Volatile
    private var instance: ExoPlayer? = null

    /** 普通播放的 HTTP DataSource 工厂：持有它以便按播放源动态切换请求头（游客直链需要特定 UA / 不带 Referer）。 */
    @Volatile
    private var httpFactory: DefaultHttpDataSource.Factory? = null

    private const val DEFAULT_UA = "okhttp/3.12.0"

    /** v139②：当前 ExoPlayer 实例应用的缓冲参数（毫秒），用于设置变化时换集重建。 */
    @Volatile
    private var appliedBufferMinMs = -1
    @Volatile
    private var appliedBufferMaxMs = -1

    /** 读取当前缓冲设置（毫秒），min/max 保证 max >= min+500。 */
    private fun bufferSettingsMs(context: Context): Pair<Int, Int> {
        val prefs = com.misatv.compose.data.Prefs(context.applicationContext)
        val minMs = (prefs.bufferMinSec * 1000f).toInt().coerceIn(200, 30_000)
        val rawMaxMs = (prefs.bufferMaxSec * 1000f).toInt().coerceIn(1_000, 120_000)
        val maxMs = rawMaxMs.coerceAtLeast(minMs + 500).coerceAtMost(120_000)
        return minMs to maxMs
    }

    /**
     * v139②：按当前缓冲设置重建播放器实例（换集 / 冷启动调用，避免打断正在播放的实例）。
     * 参数未变则直接复用；变化则释放旧实例、下次 get 时用新 DefaultLoadControl 构建。
     */
    fun ensureBufferSettings(context: Context) {
        val (minMs, maxMs) = bufferSettingsMs(context)
        if (minMs == appliedBufferMinMs && maxMs == appliedBufferMaxMs && instance != null) return
        synchronized(this) {
            if (minMs == appliedBufferMinMs && maxMs == appliedBufferMaxMs && instance != null) return
            runCatching { instance?.release() }
            instance = null
            appliedBufferMinMs = minMs
            appliedBufferMaxMs = maxMs
        }
    }

    fun get(context: Context): ExoPlayer = instance ?: synchronized(this) {
        instance ?: run {
            // v139②：先确保缓冲参数已同步到实例标记。
            if (appliedBufferMinMs < 0) {
                val (minMs, maxMs) = bufferSettingsMs(context)
                appliedBufferMinMs = minMs
                appliedBufferMaxMs = maxMs
            }
            // 对齐上游直播 UA（okhttp/3.12.0），部分 CDN 只对常见 UA 返回流。
            val http = DefaultHttpDataSource.Factory()
                .setUserAgent(DEFAULT_UA)
                .setConnectTimeoutMs(10_000)
                .setReadTimeoutMs(15_000)
                .setAllowCrossProtocolRedirects(true)
            httpFactory = http
            val baseDataSource = DefaultDataSource.Factory(context.applicationContext, http)
            // v136：包一层可观测 DataSource，记录 Range/字节数供卡死看门狗与速率计量用。
            val dataSource = ObservingDataSourceFactory(baseDataSource)
            val sourceFactory = DefaultMediaSourceFactory(context.applicationContext)
                .setDataSourceFactory(dataSource)
            // v139②：起播预缓冲 / 最大缓冲（对齐上游 _applyBufferRange 的 min/max 语义）。
            // Media3 1.5.1 用 setBufferDurationsMs(min, max, forPlayback, afterRebuffer)：
            // forPlayback=起播预缓冲；min 需 >= forPlayback，故取同一值；max=最大缓冲。
            val loadControl = DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    appliedBufferMinMs,
                    appliedBufferMaxMs,
                    appliedBufferMinMs,
                    appliedBufferMinMs,
                )
                .build()
            ExoPlayer.Builder(context.applicationContext)
                .setMediaSourceFactory(sourceFactory)
                .setLoadControl(loadControl)
                .setHandleAudioBecomingNoisy(true)
                .build()
                .also { instance = it }
        }
    }

    /**
     * 设置本次播放的请求头（对齐网盘游客直链口径）。
     * - headers 含 User-Agent 时用其覆盖默认 okhttp UA（夸克游客必须浏览器 UA、UC 必须客户端 UA）；
     * - 未提供时恢复默认，避免污染后续普通播放；
     * - DefaultHttpDataSource 不主动发 Referer，未传即不带（夸克游客要求）。
     */
    private fun applyRequestHeaders(headers: Map<String, String>) {
        val factory = httpFactory ?: return
        if (headers.isEmpty()) {
            factory.setUserAgent(DEFAULT_UA)
            factory.setDefaultRequestProperties(emptyMap())
            return
        }
        val ua = headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
        factory.setUserAgent(ua ?: DEFAULT_UA)
        val rest = headers.filterKeys { !it.equals("User-Agent", true) }
        factory.setDefaultRequestProperties(rest)
        RuntimeLog.log("Play", "游客直链请求头 UA=${(ua ?: DEFAULT_UA).take(60)} keys=${rest.keys}")
    }

    // UDP 组播用独立播放器实例（DataSource 与普通 http 不同），避免污染全局单例。
    @Volatile
    private var udpPlayer: ExoPlayer? = null

    /** UDP 组播直播（框架实现）：udp://host:port → MulticastSocket 收 TS 流。 */
    fun playUdp(context: Context, url: String, title: String, subtitle: String = "直播") {
        if (url.isBlank()) return
        // 先停掉普通单例，避免两路同时出声。
        instance?.pause()
        RuntimeLog.log("UdpLive", "UDP 组播播放 $url multicast=${UdpMulticastDataSource.looksLikeMulticast(url)}")
        runCatching { udpPlayer?.release() }
        val dsFactory = UdpMulticastDataSource.Factory()
        val sourceFactory = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(context.applicationContext)
            .setDataSourceFactory(dsFactory)
        val player = ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(sourceFactory)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .also { udpPlayer = it }
        val item = MediaItem.Builder()
            .setUri(url)
            .setMimeType("application/mp2t")
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(subtitle).build())
            .build()
        player.setMediaItem(item)
        player.prepare()
        player.playWhenReady = true
    }

    /** 停止 UDP 组播播放（返回主页时调用）。 */
    fun stopUdp() {
        runCatching { udpPlayer?.stop(); udpPlayer?.release() }
        udpPlayer = null
    }

    fun isUdpPlaying(): Boolean = udpPlayer != null

    /** 普通点播播放。headers 用于网盘游客直链（特定 UA / 不带 Referer）。 */
    fun play(
        context: Context,
        url: String,
        title: String,
        subtitle: String = "",
        headers: Map<String, String> = emptyMap(),
    ) {
        if (url.isBlank()) return
        ensureBufferSettings(context) // v139②：缓冲设置变化时换集生效
        val player = get(context)
        applyRequestHeaders(headers)
        val item = MediaItem.Builder()
            .setUri(url)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(subtitle)
                    .setArtworkUri(null)
                    .build()
            )
            .build()
        player.setMediaItem(item)
        player.prepare()
        player.playWhenReady = true
    }

    /** 常见流媒体扩展名；无扩展名的地址（如 live.php?id=x）需要特殊处理。 */
    private val STREAM_EXTS = listOf(
        ".m3u8", ".m3u", ".mpd", ".flv", ".ts", ".mp4", ".mkv",
        ".avi", ".mov", ".m4a", ".mp3", ".aac", ".ism", ".wmv",
    )

    /**
     * 从 URL 里拆出内联请求头（TVBox m3u 常见写法 `地址@Referer=xxx@User-Agent=yyy`），
     * 返回 (纯地址, headers)。没有 @ 时原样返回。
     */
    fun splitUrlHeaders(raw: String): Pair<String, Map<String, String>> {
        val at = raw.indexOf('@')
        if (at <= 0) return raw to emptyMap()
        val url = raw.substring(0, at)
        if (!url.startsWith("http", ignoreCase = true)) return raw to emptyMap()
        val headers = linkedMapOf<String, String>()
        raw.substring(at + 1).split('@').forEach { part ->
            val eq = part.indexOf('=')
            if (eq > 0) headers[part.substring(0, eq).trim()] = part.substring(eq + 1).trim()
        }
        return url to headers
    }

    /**
     * 直播专用：无扩展名的 http(s) 地址（live.php?id=...）通常 302 到真正的 .m3u8。
     * ExoPlayer 按原始 URL 后缀推断容器类型，会把 live.php 当成渐进式文件，
     * 拿到 HLS 清单后立刻报 "Source error"。这里先在 IO 侧跟完 3 跳重定向拿到最终
     * 地址，并对 HLS 显式 setMimeType，确保被识别为 HLS 而不是渐进式文件。
     * 任何异常静默回退原地址，不改变原有播放路径。
     */
    suspend fun playLive(
        context: Context,
        rawUrl: String,
        title: String,
        subtitle: String = "直播",
        extraHeaders: Map<String, String> = emptyMap(),
    ) {
        if (rawUrl.isBlank()) return
        // UDP 组播直播走独立 DataSource（框架：MulticastSocket 收 TS 流）。
        if (UdpMulticastDataSource.isUdpUrl(rawUrl)) {
            playUdp(context, rawUrl.trim(), title, subtitle)
            return
        }
        // v117 TVBus P2P 频道：无本地桥接时给明确错误，不让 ExoPlayer 撞未知 scheme 崩溃。
        if (TvBus.isTvBusUrl(rawUrl)) {
            val resolved = TvBus.resolvePlayableUrl(context, rawUrl.trim())
            if (resolved == null) {
                val hint = "TVBus P2P 频道需要随包 Go 引擎与桥接组件，当前版本仅提供框架，暂不能直接播放。"
                RuntimeLog.warn("TvBus", "无法播放 $title：${TvBus.engineInfo(context)}，且缺少 tvbus P2P 桥接")
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    android.widget.Toast.makeText(context, hint, android.widget.Toast.LENGTH_LONG).show()
                }
                return
            }
        }
        val (raw, inlineHeaders) = splitUrlHeaders(rawUrl.trim())
        val headers = LinkedHashMap<String, String>().apply {
            putAll(inlineHeaders)
            putAll(extraHeaders)
        }
        // 直播也走同一 factory：同步请求头（无内联头时恢复默认），避免上一条游客直链的 UA 残留。
        applyRequestHeaders(headers)
        val url = withContext(Dispatchers.IO) { resolveFinalUrl(raw, headers) }
        // 返回主页时 LaunchedEffect 会被取消；若解析期间页面已退出，不要再启动播放，
        // 否则全局单例播放器会在主页继续出声。
        if (!currentCoroutineContext().isActive) return
        RuntimeLog.log("Live", "播放取址 raw=${raw.take(120)} final=${url.take(160)} headers=${headers.keys}")

        val player = get(context)
        val itemBuilder = MediaItem.Builder()
            .setUri(url)
            .setMediaMetadata(
                MediaMetadata.Builder().setTitle(title).setArtist(subtitle).setArtworkUri(null).build()
            )
        // 显式声明 HLS，避免无扩展名地址被当成渐进式文件导致 Source error。
        val lower = url.substringBefore('?').lowercase(Locale.ROOT)
        if (lower.endsWith(".m3u8") || lower.endsWith(".m3u") || STREAM_EXTS.none { lower.endsWith(it) }) {
            itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        player.setMediaItem(itemBuilder.build())
        player.prepare()
        player.playWhenReady = true
    }

    /** 跟随最多 3 跳 302，把无扩展名地址解析成最终的流地址。 */
    private fun resolveFinalUrl(url: String, headers: Map<String, String>): String {
        val uri = runCatching { URI(url) }.getOrNull() ?: return url
        if (uri.scheme != "http" && uri.scheme != "https") return url
        val path = uri.path.lowercase(Locale.ROOT)
        // 已是已知流媒体后缀，无需跟跳转。
        if (STREAM_EXTS.any { path.endsWith(it) }) return url
        var current = url
        val skip = setOf("host", "connection", "content-length")
        resolveLoop@ for (hop in 0 until 3) {
            val conn = runCatching {
                (URI(current).toURL().openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 5_000
                    readTimeout = 5_000
                    requestMethod = "GET"
                    headers.forEach { (k, v) ->
                        if (k.lowercase(Locale.ROOT) !in skip) runCatching { setRequestProperty(k, v) }
                    }
                }
            }.getOrNull() ?: break@resolveLoop
            try {
                val code = conn.responseCode
                val location = conn.getHeaderField("Location")
                if (code !in 300..399 || location.isNullOrBlank()) break@resolveLoop
                val next = runCatching { URI(location) }.getOrNull()
                val resolved = if (next != null && next.isAbsolute) next.toString()
                    else URI(current).resolve(location).toString()
                if (resolved == current) break@resolveLoop
                current = resolved
                val p = URI(current).path.lowercase(Locale.ROOT)
                if (STREAM_EXTS.any { p.endsWith(it) }) break@resolveLoop
            } catch (_: Throwable) {
                break@resolveLoop
            } finally {
                runCatching { conn.disconnect() }
            }
        }
        return current
    }

    /** 回主屏/切后台时暂停所有播放（含 UDP），但保留播放器实例，回到前台可继续。 */
    fun pauseAll() {
        runCatching { instance?.pause() }
        runCatching { udpPlayer?.pause() }
    }

    fun release() {
        stopUdp()
        instance?.release()
        instance = null
    }
}

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = PlayerHub.get(this) as Player
        session = MediaSession.Builder(this, player)
            .setId("misatv_compose_playback")
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        session?.release()
        session = null
        super.onDestroy()
    }
}
