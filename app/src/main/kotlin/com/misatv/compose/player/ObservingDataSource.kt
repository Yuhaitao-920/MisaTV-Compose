package com.misatv.compose.player

import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/**
 * v136：可观测的 HTTP DataSource 包装（对齐上游中继的 Range 记录 + 字节计量）。
 *
 * 委托给 DefaultHttpDataSource，在 open 时把本次 Range 起始位与响应里的
 * Content-Range 总长喂给 [PlaySeekProbe]，在 read 时把实际字节数累加到
 * [PlaySpeedMeter]。这样播放器无需中继也能识别「纯顺序读打不开 mkv」的病态
 * 模式，并得到真实下行速率。
 */
class ObservingDataSource(private val delegate: DataSource) : DataSource {

    override fun open(dataSpec: DataSpec): Long {
        // 请求起始偏移：dataSpec.position，或从 Range 头解析。
        var requestStart = dataSpec.position
        val rangeHeader = dataSpec.httpHeaders["Range"]
        if (!rangeHeader.isNullOrBlank()) {
            val m = Regex("bytes=(\\d+)-").find(rangeHeader)
            if (m != null) requestStart = m.groupValues[1].toLongOrNull() ?: requestStart
        }
        pendingStart = requestStart
        playSpeedMeter.reset()
        playSeekProbe.reset()
        return delegate.open(dataSpec)
    }

    private var pendingStart: Long = 0L
    private var resolvedTotal: Long = 0L

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val read = delegate.read(buffer, offset, length)
        if (read > 0) {
            playSpeedMeter.add(read.toLong())
            // 首次读到数据时记一条 Range 样本：总长取响应的 Content-Length/Content-Range。
            if (resolvedTotal <= 0L) {
                val respLen = delegate.getResponseHeader("Content-Range")
                val total = parseContentRangeTotal(respLen)
                    ?: delegate.contentLength().takeIf { it > 0 }
                    ?: 0L
                if (total > 0L) {
                    resolvedTotal = total
                    playSeekProbe.noteRange(pendingStart, total)
                }
            }
        }
        return read
    }

    override fun getUri(): Uri? = delegate.uri
    override fun close() = delegate.close()
    override fun addTransferListener(transferListener: TransferListener) = delegate.addTransferListener(transferListener)
    override fun getResponseHeaders(): Map<String, List<String>> = delegate.responseHeaders

    companion object {
        /** 解析 `bytes 0-8388607/6422075667` 里的总长。 */
        fun parseContentRangeTotal(header: String?): Long? {
            if (header.isNullOrBlank()) return null
            val slash = header.lastIndexOf('/')
            if (slash < 0 || slash == header.length - 1) return null
            val total = header.substring(slash + 1).trim()
            return if (total == "*") null else total.toLongOrNull()
        }

        /** 供播放器轮询：是否命中「纯顺序读」病态模式。 */
        fun looksSequentialOnly(): Boolean = playSeekProbe.looksSequentialOnly()
    }

    /** 包装工厂，供 DefaultMediaSourceFactory 使用。 */
    class Factory(private val delegate: DataSource.Factory) : DataSource.Factory {
        override fun createDataSource(): DataSource = ObservingDataSource(delegate.createDataSource())
    }
}
