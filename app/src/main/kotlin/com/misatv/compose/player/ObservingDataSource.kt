package com.misatv.compose.player

import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/**
 * v136：可观测的 DataSource 包装（对齐上游中继的 Range 记录 + 字节计量）。
 *
 * 委托给底层 DataSource，在 open 时把 dataSpec.position（本次请求起始偏移）与
 * open 返回的内容长度喂给 [PlaySeekProbe]，在 read 时把实际字节数累加到
 * [PlaySpeedMeter]。播放器无需中继即可识别「纯顺序读打不开 mkv」的病态模式，
 * 并得到真实下行速率。
 */
class ObservingDataSource(private val delegate: DataSource) : DataSource {

    private var pendingStart: Long = 0L

    override fun open(dataSpec: DataSpec): Long {
        pendingStart = kotlin.math.max(0L, dataSpec.position)
        playSpeedMeter.reset()
        playSeekProbe.reset()
        val length = delegate.open(dataSpec)
        // open 返回本次内容长度（Content-Length）；C.LENGTH_UNSET 表示未知。
        if (length != C_LENGTH_UNSET && length > 0L) {
            playSeekProbe.noteRange(pendingStart, length)
        }
        return length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val read = delegate.read(buffer, offset, length)
        if (read > 0) playSpeedMeter.add(read.toLong())
        return read
    }

    override fun getUri(): Uri? = delegate.uri
    override fun close() = delegate.close()
    override fun addTransferListener(transferListener: TransferListener) = delegate.addTransferListener(transferListener)

    companion object {
        private const val C_LENGTH_UNSET = -1L

        /** 供播放器轮询：是否命中「纯顺序读」病态模式。 */
        fun looksSequentialOnly(): Boolean = playSeekProbe.looksSequentialOnly()
    }
}

/** 包装工厂，供 DefaultMediaSourceFactory 使用（顶层类，避免 companion 内命名解析歧义）。 */
class ObservingDataSourceFactory(private val delegate: DataSource.Factory) : DataSource.Factory {
    override fun createDataSource(): DataSource = ObservingDataSource(delegate.createDataSource())
}
