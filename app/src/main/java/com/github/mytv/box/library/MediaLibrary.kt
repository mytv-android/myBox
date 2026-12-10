package com.github.mytv.box.library

import android.content.Context
import com.github.mytv.box.BuildConfig
import com.github.mytv.box.data.HistoryRepository
import com.github.mytv.box.data.SourceRepository
import com.github.mytv.box.library.crypto.SecretCipher
import com.github.mytv.box.library.db.MediaDatabase
import com.github.mytv.box.library.db.RoomLibraryStore
import com.github.mytv.box.library.drive.DrivePlayback
import com.github.mytv.box.library.drive.DriveRepository
import com.github.mytv.box.library.drive.LocalStreamRoute
import com.github.mytv.box.library.drive.SmbDiscovery
import com.github.mytv.box.library.emby.DeviceCapabilities
import com.github.mytv.box.library.emby.EmbyPlayer
import com.github.mytv.box.library.emby.EmbyProgressReporter
import com.github.mytv.box.library.emby.EmbyRepository
import com.github.mytv.box.library.net.LanProxySelector
import com.github.mytv.box.library.scan.LibraryRepository
import com.github.mytv.box.library.scan.LibraryScanWorker
import com.github.mytv.box.media.smb.SmbStreamRoute
import com.github.mytv.box.media.stream.HttpRelayRoute
import com.github.mytv.box.ui.theme.isTelevision
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import okhttp3.OkHttpClient

/**
 * 媒体库的总入口（S15 / S16 / S21），挂在 AppContainer 上。自己的数据库 `media.db`、自己的设置、
 * 自己的本地服务路由（`/local`：本机文件），和点播互不影响。
 */
class MediaLibrary(
    context: Context,
    okHttp: OkHttpClient,
    sources: SourceRepository,
    val history: HistoryRepository,
    smbStream: SmbStreamRoute,
    httpRelay: HttpRelayRoute,
    private val scope: CoroutineScope,
) {
    private val appContext = context.applicationContext

    /** 媒体库自己的 HTTP 客户端：局域网地址（NAS、家里的 Emby）不走系统代理，其余照旧。 */
    private val http: OkHttpClient = okHttp.newBuilder().proxySelector(LanProxySelector()).build()

    val cipher: SecretCipher = SecretCipher.androidKeystore()
    val db: MediaDatabase = MediaDatabase.create(appContext)
    val settings = MediaSettings(appContext, cipher)

    /** 本机文件（SAF / MediaStore）的播放转发：AppContainer 要把它注册到本地服务。 */
    val localStream = LocalStreamRoute()

    val emby = EmbyRepository(db, cipher, settings, http, BuildConfig.VERSION_NAME)
    val embyPlayer = EmbyPlayer(
        emby,
        capabilitiesProvider = { DeviceCapabilities.detect(appContext) },
        relay = { url, name, headers -> httpRelay.urlOf(httpRelay.register(url, name, http, headers, key = url)) },
    )
    val embyReporter = EmbyProgressReporter(history, emby, embyPlayer)

    val drives = DriveRepository(appContext, db, cipher, http, sources, smbStream, httpRelay, localStream, scope)
    val drivePlayback = DrivePlayback(drives, history)
    val smbDiscovery = SmbDiscovery(appContext)

    val store = RoomLibraryStore(db)
    val library = LibraryRepository(db, store, drives, settings, http, scope)

    /** 启动后台部分：进度回写、定期刮削的排期。 */
    fun start() {
        embyReporter.start(scope)
        val tv = appContext.isTelevision()
        settings.prefs
            .map { it.periodicScan to it.periodicScanRequiresCharging }
            .distinctUntilChanged()
            .onEach { (enabled, charging) -> LibraryScanWorker.schedule(appContext, enabled, charging, tv) }
            .launchIn(scope)
    }
}
