package com.mytv.box

import android.app.Application
import android.content.Context
import android.util.Log
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.mytv.box.diag.AppLog
import com.mytv.box.diag.CrashReporter
import com.mytv.box.tvbox.net.ImageUrlHeadersInterceptor

class MyBoxApplication : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // 最先装：之后任何初始化崩了也能留下崩溃报告（设计稿 S23）
        CrashReporter.install(this)
        AppLog.sink = { level, tag, message ->
            when (level) {
                'E' -> Log.e(tag, message)
                'W' -> Log.w(tag, message)
                'I' -> Log.i(tag, message)
                else -> Log.d(tag, message)
            }
        }
        container = AppContainer(this)
    }

    // 海报和直播台标都走同一个 OkHttp：共用连接池和 DNS 缓存
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { imageHttp })) }
            .crossfade(true)
            .build()

    /** 海报地址可能带 `@Referer=…` 防盗链后缀（规范 §8.6），图片客户端负责剥掉后缀并补上请求头。 */
    private val imageHttp by lazy {
        container.okHttp.newBuilder().addInterceptor(ImageUrlHeadersInterceptor()).build()
    }
}

val Context.appContainer: AppContainer
    get() = (applicationContext as MyBoxApplication).container
