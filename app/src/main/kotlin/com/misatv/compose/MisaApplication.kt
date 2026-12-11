package com.misatv.compose

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import com.misatv.compose.data.Repository
import com.misatv.compose.spider.ImageRelay
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Coil 2.6.0 全局 ImageLoader：给豆瓣图片 CDN 请求补 Referer + 桌面 UA。
 *
 * 背景：img*.doubanio.com 有防盗链，无 Referer / 非浏览器 UA 一律返回 418，
 * 导致首页、详情、追片、搜索等所有海报加载成灰块。v70b 只在 PosterCard
 * 单个组件用 ImageRequest.addHeader 兜底，其它入口（详情页背景/海报、
 * 追片页、沉浸页）仍会失败。这里在全局 OkHttp 层统一拦截，一次覆盖所有
 * AsyncImage 调用点。
 *
 * 编译要点：Coil 2.6.0 的全局工厂接口是 coil.ImageLoaderFactory（不是 1.x
 * 的 SingletonImageLoaderFactory），由 coil-compose -> coil 2.6.0 传递依赖提供，
 * 无需新增 gradle 依赖。v70a 用错接口名导致 Unresolved reference。
 */
class MisaApplication : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        // v97：全局未捕获异常兜底——Java/协程漏出的异常写进运行日志（appendText 立即落盘），
        // 避免「闪退了但日志没有任何堆栈」无法定位。然后交回系统默认 handler 保证正常崩溃流程。
        // 注意：native SIGSEGV 不经过 Java handler（进程直接死），但至少能排除 Java 层原因。
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                RuntimeLog.error("Crash", "未捕获异常 thread=${thread.name}", throwable)
            } catch (_: Throwable) {
            }
            if (prev != null) prev.uncaughtException(thread, throwable)
            else {
                android.os.Process.killProcess(android.os.Process.myPid())
                kotlin.system.exitProcess(1)
            }
        }
        Repository.get(this)
        // 上游口径：豆瓣图床走本机 /img 中继补 Referer，独立于 Coil header，
        // 应用一启动就监听固定端口，保证普通 http 站点的豆瓣图也能显示。
        ImageRelay.start()
    }

    override fun newImageLoader(): ImageLoader {
        // 豆瓣图片防盗链：img*.doubanio.com 需要 douban Referer + 浏览器 UA，否则 418。
        val refererInterceptor = Interceptor { chain ->
            val req = chain.request()
            val host = req.url.host
            if (host.contains("doubanio.com", ignoreCase = true) ||
                host.equals("douban.com", ignoreCase = true) ||
                host.endsWith(".douban.com", ignoreCase = true)
            ) {
                chain.proceed(
                    req.newBuilder()
                        .header("Referer", "https://www.douban.com/")
                        .header(
                            "User-Agent",
                            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36",
                        )
                        .build(),
                )
            } else {
                chain.proceed(req)
            }
        }
        val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .addInterceptor(refererInterceptor)
            .build()
        // v101 对齐上游：上游 local_relay 有 256MB 图片磁盘缓存 + cacheWidth=320 降采样，
        // 所以重启后图秒显。Coil 2.6 默认只有内存缓存，冷启动所有海报重新回源 → 灰块慢。
        // 这里补 256MB 磁盘缓存（对齐上游 _imgCacheLimitBytes），覆盖豆瓣中继图与普通直连图。
        val imageDiskCache = DiskCache.Builder()
            .directory(cacheDir.resolve("coil_images"))
            .maxSizeBytes(256L * 1024 * 1024)
            .build()
        return ImageLoader.Builder(this)
            .okHttpClient(client)
            .diskCache { imageDiskCache }
            // v102：部分图床返回 Cache-Control: no-store/short max-age，Coil 默认尊重它→
            // 磁盘缓存形同虚设、每次冷启动重新回源（花卷海报灰块慢）。禁用后强制复用磁盘缓存，
            // 对齐上游 local_relay「重启图片秒显」。
            .respectCacheHeaders(false)
            .build()
    }
}
