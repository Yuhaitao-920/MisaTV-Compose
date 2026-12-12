package com.misatv.compose.spider

import android.os.Looper
import com.misatv.compose.data.Net
import okhttp3.Request
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference

/** Downloads spider artifacts with a bounded timeout. Network only, no code execution. */
class SpiderDownloader {
    // Shared client applies subscription headers, ads blocking and DoH.
    private val client = Net.client

    fun download(url: String, destDir: File): File {
        // Pigeon HostApi methods run on the platform (main) thread. OkHttp's
        // execute() there throws NetworkOnMainThreadException, so hop to a
        // background thread when needed and block until the result arrives.
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return downloadOffMain(url, destDir)
        }
        return downloadOnCurrentThread(url, destDir)
    }

    private fun downloadOffMain(url: String, destDir: File): File {
        val result = AtomicReference<File>()
        val error = AtomicReference<Throwable>()
        val latch = CountDownLatch(1)
        Thread {
            try {
                result.set(downloadOnCurrentThread(url, destDir))
            } catch (t: Throwable) {
                error.set(t)
            } finally {
                latch.countDown()
            }
        }.apply { isDaemon = true; name = "spider-download" }.start()
        latch.await()
        error.get()?.let { throw it }
        return result.get() ?: throw SpiderLoadException("下载失败: 无结果")
    }

    private fun downloadOnCurrentThread(url: String, destDir: File): File {
        // v128 上游 github_proxy：GitHub 蜘蛛/资源先走 gh-proxy 加速，失败直连兜底。
        val candidates = com.misatv.compose.data.NetReliability.ghProxyCandidates(url)
        var lastError: Throwable = IllegalStateException("下载失败: 无候选地址")
        for (candidate in candidates) {
            val dest = File(destDir, "download_${System.currentTimeMillis()}.tmp")
            try {
                val request = Request.Builder().url(candidate).get().build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw SpiderLoadException("下载失败: HTTP ${response.code}")
                    }
                    val body = response.body ?: throw SpiderLoadException("下载失败: 空响应")
                    body.byteStream().use { input ->
                        dest.outputStream().use { output -> input.copyTo(output) }
                    }
                }
                return dest
            } catch (t: Throwable) {
                lastError = t
                dest.delete()
                com.misatv.compose.RuntimeLog.log("SpiderDownloader", "线路失败换下一个: ${candidate.substringBefore("?")} ${t.message ?: ""}")
            }
        }
        throw SpiderLoadException("下载失败: ${lastError.message ?: lastError}")
    }
}
