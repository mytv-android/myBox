package com.mytv.box

import android.content.Context
import com.mytv.box.data.ConfigState
import com.mytv.box.data.FavoriteRepository
import com.mytv.box.data.HistoryRepository
import com.mytv.box.data.LiveRepository
import com.mytv.box.data.MediaExtras
import com.mytv.box.data.MediaHttp
import com.mytv.box.data.ParseStats
import com.mytv.box.data.PlayResolver
import com.mytv.box.data.PlayerSettingsRepository
import com.mytv.box.data.SearchHistoryRepository
import com.mytv.box.data.SettingsRepository
import com.mytv.box.data.SourceRepository
import com.mytv.box.data.VodProviders
import com.mytv.box.data.VodRepository
import com.mytv.box.data.db.AppDatabase
import com.mytv.box.update.UpdateController
import com.mytv.box.update.UpdateRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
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
    val db: AppDatabase = AppDatabase.create(appContext)
    val history = HistoryRepository(db, settings)
    val favorites = FavoriteRepository(db)
    val searchHistory = SearchHistoryRepository(db)

    /** 站点实现注册表：爬虫模块在 [MyBoxApplication] 里注册到这里。 */
    val providers = VodProviders()
    val sources = SourceRepository(appContext, okHttp, appScope, providers::isSupported)
    val vod = VodRepository(okHttp, sources, providers)
    /** 播放、解析、嗅探、直播用的 OkHttp（配置的 hosts / 请求头 / 代理 / 广告拦截，不写磁盘缓存）。 */
    val mediaHttp = MediaHttp(okHttp, sources)
    val live = LiveRepository(appContext, mediaHttp)
    val playerSettings = PlayerSettingsRepository(appContext)
    val parseStats = ParseStats(appContext)
    val playResolver = PlayResolver(vod, mediaHttp, parseStats)
    val mediaExtras = MediaExtras(appContext.cacheDir, mediaHttp)
    val updates = UpdateController(appContext, UpdateRepository(appContext, okHttp), settings, appScope)

    init {
        // 换了配置（地址变了）就释放旧配置的站点实例：爬虫里的 JS 引擎、Python 解释器、dex 都要关掉
        sources.state
            .map { (it as? ConfigState.Ready)?.url }
            .distinctUntilChanged()
            .drop(1)
            .onEach {
                vod.closeAll()
                live.clearCache()
            }
            .launchIn(appScope)
    }
}
