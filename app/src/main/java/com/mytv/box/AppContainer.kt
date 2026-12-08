package com.mytv.box

import android.content.Context
import com.mytv.box.data.LiveRepository
import com.mytv.box.data.SettingsRepository
import com.mytv.box.data.SourceRepository
import com.mytv.box.data.VodRepository
import com.mytv.box.update.UpdateController
import com.mytv.box.update.UpdateRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** 手写的依赖容器：应用规模还小，不引入 DI 框架。所有单例都挂在 [MyBoxApplication] 上。 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    /** 进程级协程作用域：配置加载、更新下载这类不该随界面销毁而取消的任务。 */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val okHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followSslRedirects(true)
        .cache(Cache(File(appContext.cacheDir, "http"), 64L * 1024 * 1024))
        .build()

    val settings = SettingsRepository(appContext)
    val sources = SourceRepository(appContext, okHttp, appScope)
    val vod = VodRepository(okHttp, sources)
    val live = LiveRepository(okHttp)
    val updates = UpdateController(appContext, UpdateRepository(appContext, okHttp), settings, appScope)
}
