package com.github.mytv.box.ui.remote

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.BuildConfig
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.data.LiveApiRepository
import com.github.mytv.box.data.PlayerSettingsRepository
import com.github.mytv.box.data.SourceRepository
import com.github.mytv.box.library.drive.DriveRepository
import com.github.mytv.box.library.drive.LocalStreamRoute
import com.github.mytv.box.media.stream.HttpRelayRoute
import com.github.mytv.box.media.stream.RandomAccessSource
import com.github.mytv.box.playback.PlaybackBridge
import com.github.mytv.box.remote.control.ActionRoute
import com.github.mytv.box.remote.control.DeviceInfo
import com.github.mytv.box.remote.control.DeviceRoute
import com.github.mytv.box.remote.control.LanGate
import com.github.mytv.box.remote.control.PanelRoute
import com.github.mytv.box.remote.control.PushUrl
import com.github.mytv.box.remote.control.RemoteClient
import com.github.mytv.box.remote.control.RemoteKey
import com.github.mytv.box.remote.control.RemoteSender
import com.github.mytv.box.remote.dlna.DidlItem
import com.github.mytv.box.remote.dlna.DlnaController
import com.github.mytv.box.remote.drives.DriveAccountRoutes
import com.github.mytv.box.remote.files.FileRoutes
import com.github.mytv.box.server.LocalHttpServer
import com.github.mytv.box.tvbox.LocalEndpoint
import com.github.mytv.box.ui.cast.CastManager
import com.github.mytv.box.ui.cast.LanUrls
import com.github.mytv.box.ui.theme.isTelevision
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap

/** 推送 / 遥控要界面做的跳转（[RemoteOverlay] 在主线程上执行）。 */
sealed interface NavRequest {
    data class Open(val key: NavKey) : NavRequest
    data object Home : NavRequest
}

/**
 * 投屏与远程管理的总线（设计稿 S17 / S19）：挂在 [com.github.mytv.box.AppContainer.remote]。
 *
 * - 本地服务上的 `/`（管理网页）、`/action`、`/device`、`/file` 等文件管理与 `/drives` 账号编辑路由，
 *   「允许局域网设备管理」关掉时局域网 403；
 * - 推送接收（[MyBoxReceiver]）、DLNA 渲染端（[DlnaHost]）、遥控按键注入（[KeyInjector]）；
 * - 发送端（[CastManager]）：发现电视、投屏、推送；
 * - 当前播放器的登记处 [bridge]：播放页登记进来，遥控和投屏都从这里拿状态、发命令。
 */
class RemoteHub(
    private val context: Context,
    private val scope: CoroutineScope,
    private val okHttp: OkHttpClient,
    private val server: LocalHttpServer,
    private val sources: SourceRepository,
    private val liveApi: LiveApiRepository,
    private val playerSettings: PlayerSettingsRepository,
    private val localStream: LocalStreamRoute,
    private val httpRelay: HttpRelayRoute,
    private val drives: DriveRepository,
) {
    private val main = Handler(Looper.getMainLooper())
    val isTv: Boolean = context.isTelevision()

    /** 当前播放器（命令切到主线程执行）。 */
    val bridge = PlaybackBridge { r -> if (Looper.myLooper() == Looper.getMainLooper()) r.run() else main.post(r) }

    val settings = RemoteSettings(context, ::defaultName, defaultRenderer = isTv)
    val config: StateFlow<RemoteConfig> = settings.config.stateIn(scope, SharingStarted.Eagerly, RemoteConfig())

    val keys = KeyInjector(context)
    val client = RemoteClient(okHttp, { config.value.deviceName.ifBlank { defaultName() } }, { config.value.deviceId })
    val cast = CastManager(
        context, scope, client, DlnaController(okHttp), settings,
        selfUdn = { config.value.dlnaUdn },
        selfId = { config.value.deviceId },
        lanUrl = ::lanUrl,
        configUrl = { (sources.state.value as? ConfigState.Ready)?.url },
    )

    // ---- 界面要处理的推送与跳转 ----
    private val _pending = MutableStateFlow<List<Incoming>>(emptyList())
    val pending: StateFlow<List<Incoming>> = _pending.asStateFlow()
    private val nav = Channel<NavRequest>(capacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val navigation: Flow<NavRequest> = nav.receiveAsFlow()

    // ---- 局域网地址（换 Wi-Fi 会变）----
    private val _lanHost = MutableStateFlow(LocalEndpoint.lanHost)
    val lanHost: StateFlow<String?> = _lanHost.asStateFlow()
    private val _port = MutableStateFlow(LocalEndpoint.port)
    val port: StateFlow<Int> = _port.asStateFlow()

    /** 管理页地址 `http://192.168.1.8:9978/`；没连 Wi-Fi 时 null。 */
    val address: Flow<String?> = kotlinx.coroutines.flow.combine(lanHost, port) { h, p -> h?.let { "http://$it:$p/" } }

    private val logQueue = Channel<ReceivedEntry>(Channel.UNLIMITED)
    private val entries = ConcurrentHashMap<Long, ReceivedEntry>()

    private val host = object : ReceiverHost {
        override val config: RemoteConfig get() = this@RemoteHub.config.value
        override val isTv: Boolean get() = this@RemoteHub.isTv
        override fun siteExists(siteKey: String): Boolean = this@RemoteHub.siteExists(siteKey)
        override fun hasConfig(): Boolean = sources.state.value !is ConfigState.Empty
        override fun now(): Long = System.currentTimeMillis()
        override fun log(entry: ReceivedEntry) = this@RemoteHub.log(entry)
        override fun show(incoming: Incoming) {
            _pending.update { it + incoming }
            bringToFront(
                when (incoming) {
                    is Incoming.Play -> "${incoming.from} 推送了 ${incoming.request.title}"
                    is Incoming.Confirm -> "${incoming.from} 想把${incoming.change.kind.label}换掉，请在电视上确认"
                    is Incoming.FileReceived -> "收到文件 ${incoming.name}"
                },
            )
        }

        override fun navigate(target: NavKey) {
            nav.trySend(NavRequest.Open(target))
            bringToFront("收到推送")
        }

        override fun home() {
            nav.trySend(NavRequest.Home)
        }

        override fun apply(change: ConfigChange) = this@RemoteHub.apply(change)
        override fun key(key: RemoteKey): Boolean = keys.inject(key)
    }

    val receiver = MyBoxReceiver(host, bridge)

    val dlna = DlnaHost(context, okHttp, server, bridge, keys, scope) { item, controller -> onDlnaCast(item, controller) }

    /** 「允许局域网设备管理」：设置还没读到时先拒绝局域网（本机不受影响）。 */
    val gate = LanGate { config.value.loaded && config.value.lanAccess }

    /**
     * 远程管理的文件根目录。
     * - 能管理全部文件时（Android 11+ 授予了「所有文件访问权限」）用外部存储根：网页的面包屑从存储根开始，
     *   打开时会自动进入其中的 `Download`（设计稿 S19）；
     * - 没有全盘权限时用应用自己的外部目录：分区存储下共享目录只能读不能写，上传、新建、删除都会失败。
     *   这时直接落到 `Download` 子目录，保证网页文件管理默认打开的也是 Download，而不是空的应用根目录。
     */
    val fileRoot: File
        get() {
            val shared = Environment.getExternalStorageDirectory()
            val full = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()
            if (full && shared?.isDirectory == true) {
                // 存储根目录通常自带 Download；没有时建一个，保证网页打开后能落到 Download
                File(shared, Environment.DIRECTORY_DOWNLOADS).takeIf { !it.isDirectory }?.mkdirs()
                return shared
            }
            val base = context.getExternalFilesDir(null)?.also { it.mkdirs() } ?: context.filesDir
            return File(base, Environment.DIRECTORY_DOWNLOADS).also { it.mkdirs() }
        }

    fun start() {
        server.register(PanelRoute(gate))
        server.register(ActionRoute({ receiver }, gate))
        server.register(DeviceRoute(::deviceInfo, gate))
        FileRoutes({ fileRoot }, gate, ::onFileReceived).routes.forEach(server::register)
        DriveAccountRoutes(DriveAccountBridge(drives), gate).routes.forEach(server::register)

        scope.launch(Dispatchers.IO) { runCatching { settings.ensureIds() } }
        scope.launch { for (entry in logQueue) runCatching { settings.putReceived(entry) } }
        // DLNA 渲染端随设置开关；名字跟着本机名称
        scope.launch(Dispatchers.IO) {
            config.map { Triple(it.loaded && it.dlnaRenderer && it.lanAccess, it.dlnaUdn, it.deviceName) }
                .distinctUntilChanged()
                .collect { (on, udn, name) -> if (config.value.loaded) dlna.apply(on, udn, name) }
        }
        // 端口和局域网地址：服务启动后、换网络后刷新
        scope.launch {
            while (true) {
                _lanHost.value = LocalEndpoint.lanHost
                _port.value = LocalEndpoint.port
                delay(if (server.isRunning) 5_000 else 500)
            }
        }
        runCatching {
            context.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) = networkChanged()
                    override fun onLost(network: Network) = networkChanged()
                    override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = networkChanged()
                },
            )
        }
    }

    private fun networkChanged() {
        server.refreshLanAddress()
        val old = _lanHost.value
        _lanHost.value = LocalEndpoint.lanHost
        if (old != _lanHost.value) dlna.restart()
    }

    private fun defaultName(): String {
        val system = runCatching { Settings.Global.getString(context.contentResolver, "device_name") }.getOrNull()
            ?: runCatching { Settings.Secure.getString(context.contentResolver, "bluetooth_name") }.getOrNull()
        // 有的系统（模拟器的伪语言、部分厂商）在设备名里带不可见的方向控制符，去掉
        return system?.let(::visibleText)?.takeIf { it.isNotBlank() }
            ?: android.os.Build.MODEL?.let(::visibleText)?.takeIf { it.isNotBlank() }
            ?: if (isTv) "电视" else "手机"
    }

    private fun visibleText(s: String): String =
        s.filterNot { Character.getType(it) == Character.FORMAT.toInt() || it.isISOControl() }.trim()

    val platform: String
        get() = when {
            isTv -> "tv"
            context.resources.configuration.smallestScreenWidthDp >= 600 ||
                (context.resources.configuration.screenLayout and Configuration.SCREENLAYOUT_SIZE_MASK) >= Configuration.SCREENLAYOUT_SIZE_LARGE -> "tablet"
            else -> "phone"
        }

    /** `GET /device` 的内容（myBox 之间互相报名字、版本、能力）。 */
    fun deviceInfo(): DeviceInfo {
        val c = config.value
        return DeviceInfo(
            app = "myBox",
            name = c.deviceName.ifBlank { defaultName() },
            id = c.deviceId,
            version = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE.toLong(),
            platform = platform,
            port = LocalEndpoint.port,
            features = listOf("vod", "key", "control", "status", "files") + if (dlna.isRunning) listOf("dlna") else emptyList(),
        )
    }

    fun siteExists(siteKey: String): Boolean =
        (sources.state.value as? ConfigState.Ready)?.config?.sites?.any { it.key == siteKey } == true

    // ------------------------------------------------------------------------------------ 收到的推送

    fun log(entry: ReceivedEntry) {
        entries[entry.id] = entry
        logQueue.trySend(entry)
    }

    private fun updateLog(id: Long, status: String) {
        entries[id]?.let { log(it.copy(status = status)) }
    }

    /** 点了「立即播放」/「换成这个」/「设为点播配置」，或倒计时到了。 */
    fun accept(incoming: Incoming) {
        _pending.update { list -> list.filterNot { it.id == incoming.id } }
        when (incoming) {
            is Incoming.Play -> {
                nav.trySend(NavRequest.Open(incoming.request.target))
                updateLog(incoming.id, "已开始播放")
            }
            is Incoming.Confirm -> {
                apply(incoming.change)
                updateLog(incoming.id, "已生效")
            }
            is Incoming.FileReceived -> incoming.use?.let {
                apply(it)
                log(ReceivedEntry(receiver.nextId(), it.kind.logKind, incoming.from, RemoteTargets.configName(it.url), "已生效", payload = it.url))
            }
        }
    }

    /** 点了「稍后」/「不换」/关掉。 */
    fun dismiss(incoming: Incoming) {
        _pending.update { list -> list.filterNot { it.id == incoming.id } }
        when (incoming) {
            is Incoming.Play -> updateLog(incoming.id, "稍后再看")
            is Incoming.Confirm -> updateLog(incoming.id, "没有换")
            is Incoming.FileReceived -> Unit
        }
    }

    /** 「最近收到」里点一条：播放 / 搜索再来一次，配置再用一次。 */
    fun replay(entry: ReceivedEntry) {
        MyBoxReceiver.replay(entry, ::siteExists)?.let { nav.trySend(NavRequest.Open(it)); return }
        // 收到的文件用 file:// 地址：点播配置和直播源都直接读本机文件，不依赖本地服务的端口
        MyBoxReceiver.replayConfig(entry)?.let { change ->
            apply(change)
            log(ReceivedEntry(receiver.nextId(), change.kind.logKind, entry.from, RemoteTargets.configName(change.url), "已生效", payload = change.url))
        }
    }

    fun apply(change: ConfigChange) {
        scope.launch {
            runCatching {
                when (change.kind) {
                    ConfigKind.Vod -> sources.addSubscription(SourceRepository.defaultName(change.url), change.url)
                    ConfigKind.Live -> liveApi.set(change.url)
                    ConfigKind.Danmaku -> playerSettings.setDanmaku { it.copy(api = change.url) }
                }
            }.onFailure { Log.w("RemoteHub", "apply ${change.kind} failed", it) }
        }
    }

    private fun onFileReceived(file: File, from: RemoteSender) {
        val use = RemoteTargets.fileUse(file.name, "file://" + file.absolutePath)
        val id = receiver.nextId()
        log(ReceivedEntry(id, ReceivedKind.File, from.label, file.name, time = System.currentTimeMillis(), payload = file.absolutePath))
        if (use != null && isTv) host.show(Incoming.FileReceived(id, from.label, file.name, use))
    }

    private fun onDlnaCast(item: DidlItem, controller: String?) {
        val request = RemoteTargets.forDlna(item)
        val from = controller?.substringAfter("://")?.substringBefore('/')?.substringBefore(':')?.takeIf { it.isNotBlank() } ?: "DLNA 投屏"
        log(ReceivedEntry(receiver.nextId(), ReceivedKind.Dlna, from, request.title, "已开始播放", payload = PushUrl.format(item.url, item.headers)))
        host.navigate(request.target)
    }

    // ------------------------------------------------------------------------------------ 前后台

    /** 界面回到前台（onStart）：登记按键注入、收起「收到推送」通知。 */
    fun onForeground(activity: androidx.activity.ComponentActivity) {
        keys.attach(activity)
        runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID) }
    }

    fun onBackground(activity: androidx.activity.ComponentActivity) = keys.detach(activity)

    /** app 在后台时收到推送：尽量拉到前台（系统可能不允许），同时发一条通知，点开就能看到卡片。 */
    private fun bringToFront(text: String) {
        if (keys.inForeground) return
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT) ?: return
        runCatching { context.startActivity(launch) }
        runCatching {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "推送与投屏", NotificationManager.IMPORTANCE_HIGH))
            }
            val pi = PendingIntent.getActivity(context, 0, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val n = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("myBox 收到推送")
                .setContentText(text)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            nm.notify(NOTIFICATION_ID, n)
        }
    }

    // ------------------------------------------------------------------------------------ 地址转换

    /**
     * 本机地址 → 局域网地址（投屏、推送给别的设备前）。`content://` 与本机文件经 `/local/<令牌>` 提供；
     * [forDlna] 且带请求头时经 `/relay` 转发（普通 DLNA 渲染器带不了请求头；m3u8 的分片转发不了，原样给）。
     */
    fun lanUrl(url: String, headers: Map<String, String>, forDlna: Boolean): String? {
        val lan = LocalEndpoint.lanHost
        val port = LocalEndpoint.port
        val u = url.trim()
        if (u.startsWith("content://", ignoreCase = true)) {
            lan ?: return null
            val uri = Uri.parse(u)
            val name = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "media"
            val path = localStream.register(name, key = "cast:$u") { com.github.mytv.box.library.drive.ContentRandomAccessSource(context.contentResolver, uri) }
            return localStream.urlOf(path, local = false)
        }
        val converted = LanUrls.forRemote(u, lan, port) { path ->
            val f = File(path)
            if (!f.isFile) null
            else localStream.urlOf(localStream.register(f.name, key = "cast:${f.absolutePath}") { FileSource(f) }, local = true)
        } ?: return null
        val ours = lan != null && converted.startsWith("http://$lan:$port/")
        if (forDlna && headers.isNotEmpty() && !ours && converted.startsWith("http", ignoreCase = true) && !converted.substringBefore('?').lowercase().endsWith(".m3u8")) {
            lan ?: return converted
            val name = converted.substringBefore('?').substringAfterLast('/').ifBlank { "media" }
            return httpRelay.urlOf(httpRelay.register(converted, name, okHttp, headers, key = "cast:$converted"), local = false)
        }
        return converted
    }

    private class FileSource(file: File) : RandomAccessSource {
        private val raf = RandomAccessFile(file, "r")
        override val length: Long = raf.length()

        @Synchronized
        override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
            if (position >= this.length) return -1
            raf.seek(position)
            return raf.read(buffer, offset, length)
        }

        override fun close() = raf.close()
    }

    companion object {
        private const val CHANNEL = "remote_push"
        private const val NOTIFICATION_ID = 9978
    }
}
