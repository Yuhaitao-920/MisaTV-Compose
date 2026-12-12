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
            roster.clear(); roster.addAll(users)
        }
        c.onChat = { u, m ->
            if (m.isNotBlank()) {
                // 上游地址分片：先尝试还原片源，成功则交给播放器；未收齐/非协议则按普通聊天显示。
                val media = mediaAssembler.accept(m)
                if (media != null) {
                    onRemoteMedia?.invoke(media)
                    appendSystem("收到房主分享的片源：${media.title.ifBlank { media.episodeName }}")
                } else if (!m.startsWith(PartyMedia.CHAT_PREFIX)) {
                    messages.add(u.ifBlank { "成员" } to m)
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

    /** 房主声明当前片名（地址可编码进 name），全房间同步。 */
    fun announceFile(name: String, durationSec: Double) {
        val c = client ?: return
        fileAnnounced = true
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
        client?.disconnect()
        client = null
        active = false
        fileAnnounced = false
        mediaAssembler.reset()
        roster.clear()
        messages.clear()
    }

    private fun appendSystem(text: String) {
        messages.add("系统" to text)
    }
}
