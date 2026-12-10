package com.github.mytv.box.ui.remote

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import com.github.mytv.box.playback.PlaybackBridge
import com.github.mytv.box.playback.PlaybackInfo
import com.github.mytv.box.remote.dlna.DidlItem
import com.github.mytv.box.remote.dlna.DlnaRenderer
import com.github.mytv.box.remote.dlna.RendererCallback
import com.github.mytv.box.remote.dlna.TransportState
import com.github.mytv.box.server.LocalHttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** DLNA 渲染端回报给控制端的状态（纯逻辑，单元测试覆盖）。 */
object DlnaStates {
    fun of(info: PlaybackInfo): TransportState = when {
        info.ended -> TransportState.STOPPED
        info.playing -> TransportState.PLAYING
        info.buffering || !info.ready -> TransportState.TRANSITIONING
        else -> TransportState.PAUSED_PLAYBACK
    }

    /** 这次播放是不是 DLNA 投过来的那一个地址。 */
    fun isCast(info: PlaybackInfo, expectedUrl: String?): Boolean =
        expectedUrl != null && (info.sourceUrl == expectedUrl || info.url == expectedUrl)
}

/**
 * 本机作为 DLNA 渲染器（设计稿 S17「作为 DLNA 渲染器，让其它应用也能投屏到这里」，规范 §5.13.4）。
 *
 * - 开关打开且允许局域网访问时：把 `/dlna` 路由挂到本地服务、拿 `MulticastLock`、开始 SSDP 公告；
 * - SetAVTransportURI → [onCast] 打开直链播放页（请求头从 DIDL 的 dc:description 读回）；
 * - Play / Pause / Seek / Stop → 通过 [PlaybackBridge] 控制当前播放器；音量直接调媒体音量；
 * - 每秒把播放器状态写回渲染器（GetPositionInfo / LastChange 用）。本机换去播别的了就清掉 DLNA 媒体。
 */
class DlnaHost(
    private val context: Context,
    private val okHttp: OkHttpClient,
    private val server: LocalHttpServer,
    private val bridge: PlaybackBridge,
    private val keys: KeyInjector,
    private val scope: CoroutineScope,
    private val onCast: (item: DidlItem, controller: String?) -> Unit,
) {
    private var renderer: DlnaRenderer? = null
    private var lock: WifiManager.MulticastLock? = null
    @Volatile private var expectedUrl: String? = null
    @Volatile private var castSession: Long = -1
    @Volatile private var hasMedia = false

    /** 回报状态与 Stop 之间互斥：Stop 之后不能再被每秒的回报写回「暂停」。 */
    private val stateLock = Any()

    val isRunning: Boolean get() = renderer?.isRunning == true

    private val callback = object : RendererCallback {
        override fun onSetUri(item: DidlItem, controller: String?) {
            expectedUrl = item.url
            castSession = -1
            hasMedia = true
            renderer?.update(TransportState.TRANSITIONING, 0, item.durationMs ?: 0)
            onCast(item, controller)
        }

        override fun onPlay() {
            if (isCastActive()) bridge.call { it.play(); true }
        }

        override fun onPause() {
            if (isCastActive()) bridge.call { it.pause(); true }
        }

        override fun onStop() {
            val active = isCastActive()
            synchronized(stateLock) {
                expectedUrl = null
                castSession = -1
                hasMedia = false
                renderer?.update(TransportState.STOPPED, 0, 0)
            }
            if (active) bridge.call { it.stop(); true }
        }

        override fun onSeek(positionMs: Long) {
            if (isCastActive()) bridge.call { it.seekTo(positionMs); true }
        }

        override fun onSetVolume(volume: Int) {
            keys.setVolumePercent(volume)
            val (v, m) = keys.volumePercent()
            renderer?.updateVolume(v, m)
        }

        override fun onSetMute(mute: Boolean) {
            keys.setMute(mute)
            val (v, m) = keys.volumePercent()
            renderer?.updateVolume(v, m)
        }
    }

    private fun isCastActive(): Boolean {
        val s = bridge.session.value ?: return false
        return s.id == castSession || DlnaStates.isCast(s.info.value, expectedUrl)
    }

    init {
        // 播放器状态 → 渲染器
        scope.launch {
            bridge.session.collectLatest { s ->
                val r = renderer
                if (s == null) {
                    if (castSession >= 0) r?.update(TransportState.STOPPED, 0, 0)
                    castSession = -1
                    return@collectLatest
                }
                if (!DlnaStates.isCast(s.info.value, expectedUrl)) {
                    // 本机自己播别的去了：告诉控制端这边已经没有它投的东西
                    if (hasMedia) {
                        r?.clearMedia()
                        hasMedia = false
                        expectedUrl = null
                    }
                    return@collectLatest
                }
                castSession = s.id
                while (true) {
                    val info = s.info.value
                    val (v, m) = keys.volumePercent()
                    synchronized(stateLock) {
                        // 控制端发了 Stop、或者又投了新地址：这一次播放不再回报
                        if (castSession != s.id) return@collectLatest
                        renderer?.update(DlnaStates.of(info), info.positionMs, info.durationMs)
                        renderer?.updateVolume(v, m)
                    }
                    delay(1_000)
                }
            }
        }
    }

    /** 按设置开关；在 IO 线程调。[udn] 首次生成后不变，[name] 改了就更新设备描述里的名字。 */
    @Synchronized
    fun apply(enabled: Boolean, udn: String, name: String) {
        if (!enabled || udn.isBlank()) {
            stop()
            return
        }
        val r = renderer?.takeIf { it.udn == udn } ?: run {
            stop()
            DlnaRenderer(okHttp, udn, name, logger = { msg, e -> Log.w("DlnaRenderer", msg, e) }).also {
                it.callback = callback
                renderer = it
            }
        }
        r.friendlyName = name
        server.register(r)
        if (!r.isRunning) {
            acquireLock()
            runCatching { r.start() }.onFailure { Log.w("DlnaRenderer", "start failed", it) }
        }
    }

    /** 换了 Wi-Fi：重新加入组播并公告新地址。 */
    fun restart() {
        scope.launch(Dispatchers.IO) { synchronized(this@DlnaHost) { renderer?.takeIf { it.isRunning }?.restart() } }
    }

    @Synchronized
    private fun stop() {
        renderer?.let {
            runCatching { it.stop() }
            server.unregister(it)
        }
        renderer = null
        releaseLock()
    }

    private fun acquireLock() {
        if (lock?.isHeld == true) return
        lock = runCatching {
            context.applicationContext.getSystemService(WifiManager::class.java)?.createMulticastLock("myBox-dlna-renderer")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
    }

    private fun releaseLock() {
        runCatching { lock?.takeIf { it.isHeld }?.release() }
        lock = null
    }
}
