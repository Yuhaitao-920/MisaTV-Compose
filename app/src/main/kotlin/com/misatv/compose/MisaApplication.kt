package com.misatv.compose

import android.app.Application
import coil.ImageLoader
import coil.SingletonImageLoaderFactory
import com.misatv.compose.data.Repository
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class MisaApplication : Application(), SingletonImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        Repository.get(this)
    }

    /**
     * 豆瓣图片（img*.doubanio.com）有防盗链：无 Referer 返回 418，带 douban Referer 返回 200。
     * 全局 ImageLoader 加拦截器，只对 doubanio.com 图片补 Referer/UA，其它站点海报不受影响。
     */
    override fun newImageLoader(): ImageLoader {
        val refererInterceptor = Interceptor { chain ->
            val req = chain.request()
            val host = req.url.host
            if (host.endsWith("doubanio.com", ignoreCase = true)) {
                chain.proceed(
                    req.newBuilder()
                        .header("Referer", "https://www.douban.com/")
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36")
                        .build(),
                )
            } else {
                chain.proceed(req)
            }
        }
        val client = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .addInterceptor(refererInterceptor)
            .build()
        return ImageLoader.Builder(this)
            .okHttpClient(client)
            .build()
    }
}
