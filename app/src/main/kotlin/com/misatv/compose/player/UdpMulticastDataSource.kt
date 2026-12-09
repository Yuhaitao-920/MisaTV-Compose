package com.misatv.compose.player

import android.net.InetAddresses
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataReader
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.misatv.compose.RuntimeLog
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.URI
import java.util.Collections

/**
 * UDP 组播直播 DataSource（框架实现，待真机源验证）。
 *
 * 支持 `udp://239.x.x.x:port` 组播地址：加入组播组后把收到的 UDP 包（TS over UDP）
 * 作为连续字节流提供给 ExoPlayer。上游没有该能力（直播只支持 http/m3u8），
 * 这里按用户要求先搭框架 + 入口，不接真实源实测。
 *
 * 注意：ExoPlayer 需要明确的 MIME（TS），在 PlayerHub 里对 udp:// 显式指定
 * MimeTypes.APPLICATION_MPEGTS（或让 HLS/TS 嗅探处理）。
 */
@OptIn(UnstableApi::class)
internal class UdpMulticastDataSource : BaseDataSource(true) {

    private var socket: MulticastSocket? = null
    private var group: InetAddress? = null
    private var uri: android.net.Uri = android.net.Uri.EMPTY
    private var buffer = ByteArray(0)
    private var bufLen = 0
    private var bufPos = 0
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        val scheme = uri.scheme?.lowercase()
        if (scheme != "udp") throw IllegalArgumentException("UdpMulticastDataSource 仅支持 udp:// 地址：$uri")
        val host = uri.host ?: throw IllegalArgumentException("UDP 地址缺少组播主机：$uri")
        val port = if (uri.port > 0) uri.port else 1234

        val addr = parseAddress(host)
        if (!addr.isMulticastAddress) {
            RuntimeLog.warn("UdpLive", "非组播地址 $host，按单播 UDP 处理")
        }

        transferStarted(dataSpec)
        try {
            val s = MulticastSocket(port)
            s.reuseAddress = true
            s.soTimeout = 15_000
            // 选一个可用网络接口加入组播（Wi-Fi/以太网），避免默认接口选错收不到包。
            joinGroupBestInterface(s, addr)
            socket = s
            group = addr
            buffer = ByteArray(65535)
            bufLen = 0
            bufPos = 0
            opened = true
            RuntimeLog.log("UdpLive", "加入组播 ${addr.hostAddress}:$port")
            return C_LENGTH_UNDEFINED
        } catch (e: Throwable) {
            runCatching { socket?.close() }
            socket = null
            opened = false
            throw androidx.media3.datasource.DataSourceException("加入 UDP 组播失败：${e.message}", e)
        }
    }

    private fun joinGroupBestInterface(s: MulticastSocket, addr: InetAddress) {
        // 优先用已连接且支持组播的接口；失败则回退默认接口。
        val candidates = Collections.list(NetworkInterface.getNetworkInterfaces())
            .filter { runCatching { it.isUp && !it.isLoopback && it.supportsMulticast() }.getOrDefault(false) }
        for (nic in candidates) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) s.joinGroup(InetSocketAddress(addr, s.localPort), nic)
                else @Suppress("DEPRECATION") s.joinGroup(addr, nic)
                RuntimeLog.log("UdpLive", "组播接口 ${nic.name}")
                return
            } catch (_: Throwable) { /* 换下一个接口 */ }
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) s.joinGroup(InetSocketAddress(addr, s.localPort))
            else @Suppress("DEPRECATION") s.joinGroup(addr)
        } catch (e: Throwable) {
            throw e
        }
    }

    private fun parseAddress(host: String): InetAddress {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            InetAddresses.parseNumericAddress(host)
        } else {
            InetAddress.getByName(host)
        }
    }

    override fun read(target: ByteArray, offset: Int, length: Int): Int {
        if (!opened || socket == null) return -1
        if (bufPos >= bufLen) {
            val packet = DatagramPacket(buffer, buffer.size)
            try {
                socket!!.receive(packet)
            } catch (e: java.net.SocketTimeoutException) {
                RuntimeLog.warn("UdpLive", "组播收包超时（无数据或接口不对）")
                return -1
            } catch (_: Throwable) {
                return -1
            }
            bufLen = packet.length
            bufPos = packet.offset
            if (bufLen <= 0) return 0
        }
        val n = minOf(length, bufLen - bufPos)
        System.arraycopy(buffer, bufPos, target, offset, n)
        bufPos += n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): android.net.Uri = uri

    override fun close() {
        opened = false
        val s = socket
        socket = null
        if (s != null) {
            try {
                val addr = group
                if (addr != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        s.leaveGroup(InetSocketAddress(addr, s.localPort))
                    } else @Suppress("DEPRECATION") {
                        s.leaveGroup(addr)
                    }
                }
            } catch (_: Throwable) {}
            runCatching { s.close() }
            transferEnded()
        }
        group = null
    }

    companion object {
        const val C_LENGTH_UNDEFINED: Long = androidx.media3.common.C.LENGTH_UNSET

        /** 识别 udp:// 组播地址。 */
        fun isUdpUrl(url: String): Boolean = url.trim().startsWith("udp://", ignoreCase = true)

        /** 组播地址合法性粗检（239/224-239 段）。 */
        fun looksLikeMulticast(url: String): Boolean {
            val host = runCatching { URI(url).host }.getOrNull() ?: return false
            val first = host.substringBefore('.').toIntOrNull() ?: return false
            return first in 224..239
        }
    }

    /** DataSource.Factory（udp:// 专用）。 */
    @OptIn(UnstableApi::class)
    class Factory : androidx.media3.datasource.DataSource.Factory {
        private var listener: TransferListener? = null
        override fun createDataSource(): androidx.media3.datasource.DataSource =
            UdpMulticastDataSource().apply { listener?.let { addTransferListener(it) } }
        override fun setTransferListener(listener: TransferListener?) { this.listener = listener }
    }
}
