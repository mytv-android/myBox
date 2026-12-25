package com.github.mytv.box

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.util.Log
import com.github.mytv.box.component.ComponentManager
import com.github.mytv.box.component.ComponentNodeEngine
import com.github.mytv.box.component.ComponentPythonEngine
import com.github.mytv.box.component.RuntimeComponent
import com.github.mytv.box.conflux.ConfluxRepository
import com.github.mytv.box.conflux.ConfluxVodSourceProvider
import com.github.mytv.box.data.AppNetwork
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.data.FavoriteRepository
import com.github.mytv.box.data.HistoryRepository
import com.github.mytv.box.data.LiveApiRepository
import com.github.mytv.box.data.LiveRepository
import com.github.mytv.box.data.LocalFileAccess
import com.github.mytv.box.data.MediaExtras
import com.github.mytv.box.data.MediaHttp
import com.github.mytv.box.data.ParseStats
import com.github.mytv.box.data.PlayResolver
import com.github.mytv.box.data.PlayerSettingsRepository
import com.github.mytv.box.data.SearchHistoryRepository
import com.github.mytv.box.data.SettingsRepository
import com.github.mytv.box.data.SourceRepository
import com.github.mytv.box.data.UserLiveSources
import com.github.mytv.box.data.VideoTagRepository
import com.github.mytv.box.data.VodProviders
import com.github.mytv.box.data.VodRepository
import com.github.mytv.box.data.db.AppDatabase
import com.github.mytv.box.diag.AppLog
import com.github.mytv.box.harness.HarnessManager
import com.github.mytv.box.library.MediaLibrary
import com.github.mytv.box.media.smb.SmbStreamRoute
import com.github.mytv.box.media.stream.HttpRelayRoute
import com.github.mytv.box.netdisk.NetdiskAuth
import com.github.mytv.box.netdisk.NetdiskMirror
import com.github.mytv.box.netdisk.NetdiskStore
import com.github.mytv.box.server.LocalHttpServer
import com.github.mytv.box.share.ShareInbox
import com.github.mytv.box.share.SharedSubtitle
import com.github.mytv.box.spider.SpiderVodSourceProvider
import com.github.mytv.box.sync.SyncRepository
import com.github.mytv.box.torrent.TorrentEngine
import com.github.mytv.box.torrent.TorrentStreamRoute
import com.github.mytv.box.ui.remote.RemoteHub
import com.github.mytv.box.update.UpdateController
import com.github.mytv.box.update.UpdateRepository
import com.github.mytv.box.vod.AutoChange
import com.github.mytv.box.vod.ChangeSourceRepository
import com.github.mytv.box.vod.NetworkMonitor
import com.github.mytv.box.vod.NodeSourceLoader
import com.github.mytv.box.vod.NodeSourceUrl
import com.github.mytv.box.vod.PlaybackPresence
import com.github.mytv.box.vod.SiteDirectory
import com.github.mytv.box.vod.SiteDirectoryState
import com.github.mytv.box.vod.VodPrefs
import com.github.mytv.box.vod.backup.BackupManager
import com.github.mytv.box.vod.db.VodExtrasDatabase
import com.github.mytv.box.vod.download.DownloadRepository
import com.github.mytv.box.vod.download.DownloadRoute
import com.github.mytv.box.vod.follow.FollowRepository
import com.whl.quickjs.android.QuickJSLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.TimeUnit

/** 手写的依赖容器：应用规模还小，不引入 DI 框架。所有单例都挂在 [MyBoxApplication] 上。 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    /** 进程级协程作用域：配置加载、更新下载这类不该随界面销毁而取消的任务。 */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 应用级网络开关（设置 › 网络）：DoH、hosts、代理、默认 UA，改了立即生效。 */
    val appNetwork = AppNetwork()

    val okHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followSslRedirects(true)
        .cache(Cache(File(appContext.cacheDir, "http"), 64L * 1024 * 1024))
        .dns(appNetwork.dns)
        .proxySelector(appNetwork.proxySelector)
        .proxyAuthenticator(appNetwork.proxyAuthenticator)
        .addInterceptor(appNetwork.userAgentInterceptor)
        .addInterceptor(appNetwork.logInterceptor)
        .build()

    val settings = SettingsRepository(appContext)
    val db: AppDatabase = AppDatabase.create(appContext)
    val history = HistoryRepository(db, settings)
    val favorites = FavoriteRepository(db)
    val searchHistory = SearchHistoryRepository(db)

    /** 运行组件（Python 运行时、BT 引擎、JS 引擎、Node 运行时、FSPlayer 播放内核）：不在安装包里，第一次用到时从 GitHub Releases 下载。 */
    val components = ComponentManager(appContext, okHttp, appScope)

    /** CatVodOpen Node 源（`index.js.md5`）：下载/校验 JS，启动本机 Node，再把它的 /config 当普通配置加载。 */
    val nodeSources = NodeSourceLoader(appContext, okHttp) { ComponentNodeEngine(appContext, components) }

    /** Conflux 扩展（docs.conflux.one）：每个扩展包接成一个虚拟站点，接进首页切源与聚合搜索。 */
    val conflux = ConfluxRepository(appContext, okHttp)

    /** 站点实现注册表：爬虫模块在 [MyBoxApplication] 里注册到这里。 */
    val providers = VodProviders()
    val sources = SourceRepository(
        appContext, okHttp, appScope, providers::isSupported, nodeSources,
        virtualSites = { conflux.sites() },
        virtualSiteChanges = conflux.changes,
    )
    val vod = VodRepository(okHttp, sources, providers)
    /** 播放、解析、嗅探、直播用的 OkHttp（配置的 hosts / 请求头 / 代理 / 广告拦截，不写磁盘缓存）。 */
    val mediaHttp = MediaHttp(okHttp, sources) { appNetwork.options }
    val live = LiveRepository(appContext, mediaHttp)

    /** 用户自己加的直播源（设置、分享进来的频道列表），排在配置的 `lives[]` 后面。 */
    val userLives = UserLiveSources(appContext)

    /** 单独设置的直播地址（手机推送、管理网页「设为直播源」）：设了就替换配置里的直播源。 */
    val liveApi = LiveApiRepository(appContext, okHttp)
    val playerSettings = PlayerSettingsRepository(appContext)
    /** 视频标签目录（badges-noframe.json）：磁盘缓存 + 后台刷新；设置页和播放器共用。 */
    val videoTags = VideoTagRepository(appContext, okHttp, appScope)
    val parseStats = ParseStats(appContext)
    val playResolver = PlayResolver(vod, mediaHttp, parseStats)
    val mediaExtras = MediaExtras(appContext.cacheDir, mediaHttp)

    /** SMB 文件经本地服务变成可 Range 读取的 http 地址（`/smb/<令牌>/<文件名>`），地址里不含账号密码。 */
    val smbStream = SmbStreamRoute()

    /** 需要 Digest 认证的 WebDAV 文件经本地服务转发（`/relay/<令牌>/<文件名>`）。 */
    val httpRelay = HttpRelayRoute()

    /** type 3（jar / JS / drpy2 / Python）爬虫与 type 4 接口；构造时只初始化运行时，爬虫按站点懒加载。 */
    val spiders = SpiderVodSourceProvider(appContext, okHttp, pythonEngine = ComponentPythonEngine(appContext, components))

    /** 磁力 / 种子 / 迅雷链接：边下边播，播放器经本地服务 `/torrent/...` 读数据；会话在第一次播放时才启动。 */
    val torrent = TorrentEngine(
        File(appContext.cacheDir, "torrent"), okHttp,
        logger = { message, error -> Log.w("Torrent", message, error) },
        nativeLibrary = { components.libraryBlocking(RuntimeComponent.Torrent, "libtorrent4j.so") },
    )
    val updates = UpdateController(appContext, UpdateRepository(appContext, settings, okHttp), settings, appScope)

    /**
     * 本地 HTTP 服务：爬虫 `/proxy`、远程管理、SMB 播放转发共用；端口从 LocalEndpoint.DEFAULT_PORT
     * 起找空闲的（不固定，避免和其它应用抢端口）。各功能模块在 [MyBoxApplication] 里向它注册路由；
     * 进程起来就启动，播放器、爬虫随时可能要用。
     */
    val server = LocalHttpServer(
        tempDir = File(appContext.cacheDir, "upload").apply { mkdirs() },
        logger = { message, error -> Log.w("LocalServer", message, error) },
    )

    /** 媒体库：Emby / Jellyfin、NAS 与网盘、本机文件、刮削（S15 / S16 / S21），数据在单独的 media.db。 */
    val media = MediaLibrary(appContext, okHttp, sources, history, smbStream, httpRelay, appScope)

    /** 网盘账号中心：夸克、UC、百度、阿里云盘等 10 个网盘的扫码 / Cookie 登录，凭据加密在本机。 */
    val netdisk = NetdiskStore(appContext, media.cipher, NetdiskMirror(appContext))
    val netdiskAuth = NetdiskAuth(okHttp)

    @Volatile
    private var sharedCredentialsFilled = false

    /** 回到前台：可能刚从系统设置授予存储权限回来，把之前写不进共享存储的网盘凭据补上（每次启动只补一次）。 */
    fun onForeground() {
        if (sharedCredentialsFilled || !LocalFileAccess.canWriteShared(appContext)) return
        sharedCredentialsFilled = true
        appScope.launch { netdisk.fillShared() }
    }

    init {
        // QuickJS 的原生库也是运行组件：JS 站点、自己调用 QuickJSLoader.init() 的 jar 都从这里拿
        QuickJSLoader.libraryProvider = Callable {
            components.libraryBlocking(RuntimeComponent.QuickJs, "libquickjs-android-wrapper.so").path
        }
        providers.register(spiders)
        providers.register(ConfluxVodSourceProvider(conflux))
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
            .onEach { url ->
                vod.closeAll()
                spiders.destroyAll()
                live.clearCache()
                // 换到普通配置时把本机的 Node 源停掉（Node 进程留给下一条 Node 源）
                if (url == null || !NodeSourceUrl.isSource(url)) nodeSources.unload()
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

    // ---- 点播：首页、切源、源中心、搜索、详情、换源、历史收藏追更、下载与备份（设计稿 S01–S09、S14、S20）----

    /** 点播侧的小块状态（最近配置地址、最近站点、搜索视图、多仓线路选择……）。 */
    val vodPrefs = VodPrefs(appContext)

    /** 点播附加数据（`vod_extras.db`）：站点设置、测速、下载任务、选集倒序、追更已读、配置加载记录。 */
    val vodExtras: VodExtrasDatabase = VodExtrasDatabase.get(appContext)

    /** 当前配置的站点目录：配置顺序 + 用户的隐藏 / 搜索开关 / 置顶 / 排序 + 测速结果。 */
    val siteDirectory = SiteDirectory(sources, vod, vodExtras.sitePrefs(), vodExtras.health(), vodPrefs)
    val sites: StateFlow<SiteDirectoryState> = siteDirectory.state.stateIn(appScope, SharingStarted.Eagerly, SiteDirectoryState())

    /** 同名换源（S09）：详情页、播放失败自动换源共用，结果缓存 10 分钟。 */
    val changeSource = ChangeSourceRepository(vod) { sites.value }

    /** 播放页开着时，后台搜站让路。 */
    val playback = PlaybackPresence()

    /** 点播缓存：WorkManager 前台任务下载，本地服务 `/download/<id>/<文件>` 播放。 */
    val downloads = DownloadRepository(appContext, okHttp, vod, sources, vodExtras.downloads(), appScope)

    /** 追更：每天后台检查一次，有更新时置角标并发通知。 */
    val follow = FollowRepository(appContext, favorites, vod, sources, vodExtras.vodPrefs())

    /** 备份与恢复（myBox JSON；也能导入 FongMi 备份与 TVBox OSC 数据库）。 */
    val backup = BackupManager(appContext, db, sources)

    /** 外部进来的链接、文件和深链接（设计稿 S23）：MainActivity 放进来，MyBoxApp 取走处理。 */
    val inbox = ShareInbox()

    /** 播放失败自动换源：播放页收到后换过去（同一部片子试过的站点记在 [autoChangeTried]，不会来回换）。 */
    val autoChange = MutableSharedFlow<AutoChange>(extraBufferCapacity = 1)
    val autoChangeTried = java.util.concurrent.ConcurrentHashMap<String, MutableSet<String>>()

    /** 分享进来的字幕，交给正在播放的页面。 */
    val subtitleInbox = MutableSharedFlow<SharedSubtitle>(extraBufferCapacity = 1)

    /** 断网横幅（S20）。 */
    val network = NetworkMonitor(appContext)

    /** 系统入口（S23）：桌面「继续观看」小组件、长按图标的快捷方式、电视主屏的 Watch Next 行。 */
    val systemEntries = com.github.mytv.box.system.SystemEntries(appContext, history, vodExtras.vodPrefs().observeHidden(), appScope)

    init {
        server.register(DownloadRoute { downloads.root })
        appScope.launch { follow.schedule() } // WorkManager 第一次取实例要建库，不放在主线程

        // 设置 › 网络：设置或配置（doh / hosts / proxy）一变就换掉 DNS、代理和 UA
        combine(settings.settings.map { it.network }.distinctUntilChanged(), sources.state.map { (it as? ConfigState.Ready)?.config }.distinctUntilChanged()) { n, c -> n to c }
            .onEach { (n, c) -> appNetwork.apply(n, c) }
            .launchIn(appScope)
        // 运行日志开关
        settings.settings.map { it.internalLog }.distinctUntilChanged()
            .onEach { AppLog.enabled = it }
            .launchIn(appScope)
        // 设置 › 直播 › 节目单地址：覆盖直播源自带的 epg
        playerSettings.settings.map { it.live.epgUrl }.distinctUntilChanged()
            .onEach { live.epgOverride = it }
            .launchIn(appScope)
        // 桌面小组件、长按图标、电视「继续观看」行（S23 系统入口）
        systemEntries.start()
    }

    /** 同步（S23）：收藏、进度、配置和设置存到用户自己的 WebDAV / Gist / Gitee；电视扫码设置挂在本地服务上。 */
    val sync = SyncRepository(appContext, appScope, okHttp, settings, playerSettings, sources, userLives, db, history, media)

    init {
        server.register(sync.setupRoute)
    }

    // ---- 投屏与远程管理（设计稿 S17 / S19）----

    /**
     * 管理网页、`/action` 推送、`/device`、文件管理、DLNA 渲染端、遥控按键与当前播放器登记处（[RemoteHub.bridge]），
     * 以及发送端的投屏与推送（[RemoteHub.cast]）。
     */
    val remote = RemoteHub(appContext, appScope, okHttp, server, sources, liveApi, playerSettings, media.localStream, httpRelay, media.drives)

    init {
        remote.start()
    }

    /** myHarness：用户自带的模型服务、工具网关与共享会话；首次进入或悬浮层出现时创建。 */
    val harness: HarnessManager by lazy { HarnessManager(appContext, this) }
}
