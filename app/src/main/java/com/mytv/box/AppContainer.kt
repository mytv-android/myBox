package com.mytv.box

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.util.Log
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
import com.mytv.box.library.MediaLibrary
import com.mytv.box.media.smb.SmbStreamRoute
import com.mytv.box.media.stream.HttpRelayRoute
import com.mytv.box.server.LocalHttpServer
import com.mytv.box.spider.SpiderVodSourceProvider
import com.mytv.box.spider.py.ChaquopyEngine
import com.mytv.box.torrent.TorrentEngine
import com.mytv.box.torrent.TorrentStreamRoute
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
import kotlinx.coroutines.launch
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

    /** SMB 文件经本地服务变成可 Range 读取的 http 地址（`/smb/<令牌>/<文件名>`），地址里不含账号密码。 */
    val smbStream = SmbStreamRoute()

    /** 需要 Digest 认证的 WebDAV 文件经本地服务转发（`/relay/<令牌>/<文件名>`）。 */
    val httpRelay = HttpRelayRoute()

    /** type 3（jar / JS / drpy2 / Python）爬虫与 type 4 接口；构造时只初始化运行时，爬虫按站点懒加载。 */
    val spiders = SpiderVodSourceProvider(appContext, okHttp, pythonEngine = ChaquopyEngine())

    /** 磁力 / 种子 / 迅雷链接：边下边播，播放器经本地服务 `/torrent/...` 读数据；会话在第一次播放时才启动。 */
    val torrent = TorrentEngine(
        File(appContext.cacheDir, "torrent"), okHttp,
        logger = { message, error -> Log.w("Torrent", message, error) },
    )
    val updates = UpdateController(appContext, UpdateRepository(appContext, okHttp), settings, appScope)

    /**
     * 本地 HTTP 服务（默认 9978）：爬虫 `/proxy`、远程管理、SMB 播放转发共用。各功能模块在
     * [MyBoxApplication] 里向它注册路由；进程起来就启动，播放器、爬虫随时可能要用。
     */
    val server = LocalHttpServer(
        tempDir = File(appContext.cacheDir, "upload").apply { mkdirs() },
        logger = { message, error -> Log.w("LocalServer", message, error) },
    )

    /** 媒体库：Emby / Jellyfin、NAS 与网盘、本机文件、刮削（S15 / S16 / S21），数据在单独的 media.db。 */
    val media = MediaLibrary(appContext, okHttp, sources, history, smbStream, httpRelay, appScope)

    init {
        providers.register(spiders)
        server.register(spiders.proxyRoute)
        server.register(smbStream)
        server.register(httpRelay)
        server.register(TorrentStreamRoute(torrent))
        server.register(media.localStream)
        media.start()

        // 换了配置（地址变了）就释放旧配置的站点实例：爬虫里的 JS 引擎、Python 解释器、dex 都要关掉
        sources.state
            .map { (it as? ConfigState.Ready)?.url }
            .distinctUntilChanged()
            .drop(1)
            .onEach {
                vod.closeAll()
                spiders.destroyAll()
                live.clearCache()
            }
            .launchIn(appScope)

        // 停止播放超过 24 小时的 BT 下载数据（可能很大）
        appScope.launch(Dispatchers.IO) { runCatching { torrent.clearCache() } }
        appScope.launch(Dispatchers.IO) {
            runCatching { server.start() }
                .onSuccess { Log.i("LocalServer", "listening on ${it}") }
                .onFailure { Log.e("LocalServer", "start failed", it) }
        }
        // 换 Wi-Fi / 连上热点后局域网地址会变：推送给其它设备、远程管理二维码都要用新地址
        runCatching {
            appContext.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) = server.refreshLanAddress()
                    override fun onLost(network: Network) = server.refreshLanAddress()
                },
            )
        }
    }
}
