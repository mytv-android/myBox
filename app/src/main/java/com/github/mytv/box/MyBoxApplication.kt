package com.github.mytv.box

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Environment
import android.util.Log
import androidx.core.content.res.ResourcesCompat
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.bitmapFactoryMaxParallelism
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.github.mytv.box.diag.AppLog
import com.github.mytv.box.diag.CrashReporter
import com.github.mytv.box.tvbox.LocalFiles
import com.github.mytv.box.tvbox.net.ImageUrlHeadersInterceptor
import kotlin.concurrent.thread

class MyBoxApplication : Application(), SingletonImageLoader.Factory, Configuration.Provider {
    lateinit var container: AppContainer
        private set

    /** WorkManager 按需初始化（清单里去掉了自动初始化）：不占冷启动的主线程，[AppContainer] 在后台线程上第一次取用。 */
    override val workManagerConfiguration: Configuration = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        // 正文字体首帧就要用：趁主线程在建容器，先在后台解析好放进系统缓存
        thread(name = "font-preload") { runCatching { ResourcesCompat.getFont(this, R.font.roboto_flex) } }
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
        // clan://localhost/…、file://TVBoxOSC/… 都从共享存储根目录算起
        LocalFiles.sharedRoot = Environment.getExternalStorageDirectory()?.absolutePath
        container = AppContainer(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                ForegroundActivity.set(activity)
                container.onForeground()
            }
            override fun onActivityPaused(activity: Activity) = ForegroundActivity.clear(activity)
            override fun onActivityCreated(activity: Activity, savedInstanceState: android.os.Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: android.os.Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    // 海报和直播台标都走同一个 OkHttp：共用连接池和 DNS 缓存
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { imageHttp }))
                add(CoverImageInterceptor)
            }
            .crossfade(true)
            // 海报解码放一半的核：四核盒子上同时解四张会把主线程和渲染线程挤掉，滚动就掉帧
            .bitmapFactoryMaxParallelism((Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4))
            .build()

    /** 海报地址可能带 `@Referer=…` 防盗链后缀（规范 §8.6），图片客户端负责剥掉后缀并补上请求头。 */
    private val imageHttp by lazy {
        container.okHttp.newBuilder().addInterceptor(ImageUrlHeadersInterceptor()).build()
    }
}

val Context.appContainer: AppContainer
    get() = (applicationContext as MyBoxApplication).container
