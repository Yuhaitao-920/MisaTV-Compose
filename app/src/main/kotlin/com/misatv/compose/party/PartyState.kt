package com.misatv.compose.party

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 一起看全局会话（对齐上游 WatchPartyService 的职责）：持有 SyncplayClient，
 * 桥接播放器与房间进度。用单例让播放器页与功能页都能访问，避免层层传参。
 */
object PartyState {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    var client: SyncplayClient? = null
        private set

    @Volatile var active = false
    @Volatile var username: String = ""
    @Volatile var room: String = ""
    @Volatile var endpoint: String = "syncplay.pl:8996"
    @Volatile var paused: Boolean = true
    @Volatile var selfSeeking: Boolean = false // 自己拖动：短暂忽略远端回拽

    val roster = androidx.compose.runtime.mutableStateListOf<String>()
    val messages = androidx.compose.runtime.mutableStateListOf<Pair<String, String>>()
    @Volatile var lastError: String = ""
    @Volatile var fileAnnounced: Boolean = false

    // v129 上游 watch_party.dart(348cf7a5)：手动同步进度 + 房主解散提示。
    /** 房主解散/离开房间时置位，供 UI 提示并自动断开。 */
    @Volatile var roomClosedReason: String = ""
    /** 最近一次全房间强制对齐的进度（秒）与序号；seq 变化即让播放器强制 seek。 */
    @Volatile var syncPositionSec: Double = 0.0
    @Volatile var syncSeq: Int = 0
    private var lastSyncAt: Long = 0L
    private val syncCooldownMs = 10_000L
    /** 播放器监听 syncSeq：把当前进度强制对齐到 syncPositionSec。 */
    var onForceSync: ((positionMs: Long) -> Unit)? = null
    /** 房间解散回调（UI 可提示后关闭页面）。 */
    var onRoomClosed: ((reason: String) -> Unit)? = null
    /** 本房主昵称：用于识别房主离开事件（成员侧）。 */
    @Volatile var hostName: String = ""
    /** 本机是否房主（本机声明过片源）。 */
    @Volatile var isHost: Boolean = false

    /** 播放器收到远端进度：交给播放器 seek。由播放器页设置。 */
    var onRemoteSeek: ((positionMs: Long, paused: Boolean, doSeek: Boolean) -> Unit)? = null
    /** 播放器当前进度：供保活/上报读取。由播放器页设置。 */
    var currentPositionMs: (() -> Long)? = null
    var currentPaused: (() -> Boolean)? = null

    // v128 上游 party_media：房主把「本集可播地址」随房间分发给没有订阅的观众。
    /** 播放器提供的当前片源；null 表示无可分发地址（如直播/网盘直链不外发）。 */
    var currentMedia: (() -> PartyMedia?)? = null
    /** 观众收到房主分发的片源：由播放器页设置，直接起播并对齐进度。 */
    var onRemoteMedia: ((PartyMedia) -> Unit)? = null
    private val mediaAssembler = PartyMediaAssembler()

    fun connect(endPoint: String, roomName: String, user: String, onResult: (Boolean, String) -> Unit) {
        disconnect()
        val ep = PartyInvite.parseEndpoint(endPoint)
        if (ep == null) { onResult(false, "服务器地址格式应为 host:port"); return }
        endpoint = endPoint.trim()
        room = roomName.trim()
        username = user.trim().ifBlank { "观众" }
        fileAnnounced = false
        roomClosedReason = ""
        hostName = ""
        isHost = false
        syncPositionSec = 0.0
        syncSeq = 0
        lastSyncAt = 0L
        val c = SyncplayClient(ep.first, ep.second)
        client = c
        c.onJoined = { joinedRoom, assigned ->
            active = true
            room = joinedRoom
            username = assigned.ifBlank { username }
            appendSystem("已加入房间「$joinedRoom」，昵称 $username")
            onResult(true, "已加入房间「$joinedRoom」")
        }
        c.onRoster = { users ->
            val previousHostGone = hostName.isNotBlank() && hostName !in users && active
            roster.clear(); roster.addAll(users)
            // 上游 348cf7a5：房主离开房间 → 房主已解散，成员收到提示并自动退出。
            if (previousHostGone && roomClosedReason.isBlank()) {
                onRoomClosedLocked("房主已离开房间")
            }
        }
        c.onChat = { u, m ->
            if (m.isNotBlank()) {
                // 上游地址分片：先尝试还原片源，成功则交给播放器；未收齐/非协议则按普通聊天显示。
                val media = mediaAssembler.accept(m)
                when {
                    media != null -> {
                        onRemoteMedia?.invoke(media)
                        appendSystem("收到房主分享的片源：${media.title.ifBlank { media.episodeName }}")
                    }
                    m.startsWith(PartyMedia.CHAT_PREFIX) -> handleControlMessage(u, m)
                    else -> messages.add(u.ifBlank { "成员" } to m)
                }
            }
        }
        c.onRemoteState = { pos, pausedRemote, doSeek, _ ->
            if (active && !selfSeeking) {
                paused = pausedRemote
                val ms = (pos * 1000).toLong().coerceAtLeast(0)
                onRemoteSeek?.invoke(ms, pausedRemote, doSeek)
            }
        }
        c.onError = { msg -> lastError = msg; appendSystem("错误：$msg") }
        c.onDisconnected = { msg ->
            active = false
            appendSystem("已断开：$msg")
        }
        scope.launch {
            try {
                c.connect(enableTls = true)
                c.joinRoom(room, username)
            } catch (e: Throwable) {
                active = false
                lastError = e.message ?: "连接失败"
                onResult(false, "连接失败：${lastError}")
            }
        }
    }

    /**
     * 处理 `@misa:` 控制消息（对齐上游 watch_party._handleCommand）：
     * sync:<秒> 手动对齐全房间进度、close 房主解散、kick:<昵称> 房主移出成员。
     */
    private fun handleControlMessage(sender: String, message: String) {
        val rest = message.substring(PartyMedia.CHAT_PREFIX.length)
        when {
            rest == "close" -> {
                // 只认房主发来的解散指令；无房主信息时忽略，避免任何人都能解散。
                if (hostName.isNotBlank() && sender == hostName && roomClosedReason.isBlank()) {
                    onRoomClosedLocked("房主已解散房间")
                }
            }
            rest.startsWith("host:") -> {
                // 房主声明自己（观众据此识别房主，校验 close/kick 来源）。
                val declared = rest.substringAfter("host:").trim()
                if (!isHost && declared.isNotBlank() && hostName.isBlank()) hostName = declared
            }
            rest.startsWith("sync:") -> {
                if (sender == username) return // 自己的回显
                val pos = rest.substringAfter("sync:").trim().toDoubleOrNull() ?: return
                if (!pos.isFinite() || !canSync) return // 10 秒限频，收/发共用
                lastSyncAt = System.currentTimeMillis()
                syncPositionSec = pos.coerceAtLeast(0.0)
                syncSeq++
                onForceSync?.invoke((syncPositionSec * 1000).toLong())
                appendSystem("已同步到房间进度 ${syncPositionSec.toInt()}s（来自 ${sender.ifBlank { "成员" }}）")
            }
            rest.startsWith("kick:") -> {
                val target = rest.substringAfter("kick:").trim()
                if (hostName.isNotBlank() && sender == hostName && target == username && roomClosedReason.isBlank()) {
                    onRoomClosedLocked("你已被房主移出房间")
                }
            }
        }
    }

    /** 当前是否可以发起手动同步（10 秒限频）。 */
    val canSync: Boolean
        get() = lastSyncAt == 0L || System.currentTimeMillis() - lastSyncAt >= syncCooldownMs

    /** 距下次可同步剩余秒数（0 = 现在可同步）。 */
    val syncCooldownLeft: Int
        get() {
            if (lastSyncAt == 0L) return 0
            val left = syncCooldownMs - (System.currentTimeMillis() - lastSyncAt)
            return if (left <= 0) 0 else ((left + 999) / 1000).toInt()
        }

    /**
     * 手动同步进度：把「我的当前进度」强制广播给全房间对齐（上游 requestSync）。
     * 房间内任何人可发起；10 秒限频，返回 false 表示被限频/未连接。
     */
    fun requestSync(positionMs: Long): Boolean {
        val c = client ?: return false
        if (!active || !canSync) return false
        lastSyncAt = System.currentTimeMillis()
        val sec = (positionMs / 1000.0).coerceAtLeast(0.0)
        syncPositionSec = sec
        syncSeq++
        val cmd = PartyMedia.CHAT_PREFIX + "sync:" + String.format(java.util.Locale.US, "%.3f", sec)
        scope.launch { runCatching { c.sendChat(cmd) } }
        appendSystem("已发起同步，房间成员正在对齐…")
        return true
    }

    /** 房主解散/离开：置位原因、通知 UI，随后断开。 */
    private fun onRoomClosedLocked(reason: String) {
        roomClosedReason = reason
        appendSystem(reason)
        onRoomClosed?.invoke(reason)
        scope.launch { runCatching { client?.disconnect() } }
        active = false
    }

    /** 房主声明当前片名（地址可编码进 name），全房间同步。 */
    fun announceFile(name: String, durationSec: Double) {
        val c = client ?: return
        fileAnnounced = true
        // 本机声明片源 = 房主；广播 host 声明让观众能校验 close/kick 来源。
        if (!isHost) {
            isHost = true
            hostName = username
            scope.launch { runCatching { c.sendChat(PartyMedia.CHAT_PREFIX + "host:" + username) } }
        }
        scope.launch { runCatching { c.setFile(name, durationSec, force = true) } }
        // v128 上游 party_media：片名声明后，把当前可播地址走聊天分片发给房间。
        broadcastCurrentMedia()
    }

    /**
     * 房主把当前片源分片广播给房间（对齐上游 buildPartyMediaCommands + 聊天分片通道）。
     * 只发可直接请求的原始直链；headers 已经过 [PartyMedia.sanitizeHeaders] 去登录态。
     */
    fun broadcastCurrentMedia() {
        val c = client ?: return
        if (!active) return
        val media = currentMedia?.invoke() ?: return
        if (media.url.isBlank()) return
        val commands = PartyMedia.buildCommands(media)
        if (commands.isEmpty()) return
        scope.launch {
            // 分片间隔少量发送，避免服务器把连续 Chat 合并/截断。
            for (cmd in commands) {
                runCatching { c.sendChat(cmd) }
                delay(60)
            }
        }
    }

    /** 播放器进度上报（保活 + 同步），带 doSeek 表示主动拖动。 */
    fun publish(positionMs: Long, isPaused: Boolean, doSeek: Boolean = false) {
        val c = client ?: return
        if (!active) return
        scope.launch {
            runCatching { c.publish(positionMs / 1000.0, isPaused, doSeek) }
        }
    }

    fun sendChat(text: String) {
        val c = client ?: return
        scope.launch { runCatching { c.sendChat(text) } }
    }

    fun markSelfSeek() {
        selfSeeking = true
        scope.launch {
            kotlinx.coroutines.delay(2500)
            selfSeeking = false
        }
    }

    fun disconnect() {
        val c = client
        // 上游 348cf7a5：房主退出 = 解散房间，断开前先广播 close 让成员跟着退。
        if (isHost && active && c != null) {
            c.sendChatNow(PartyMedia.CHAT_PREFIX + "close")
        }
        c?.disconnect()
        client = null
        active = false
        fileAnnounced = false
        roomClosedReason = ""
        hostName = ""
        isHost = false
        mediaAssembler.reset()
        roster.clear()
        messages.clear()
    }

    private fun appendSystem(text: String) {
        messages.add("系统" to text)
    }
}
