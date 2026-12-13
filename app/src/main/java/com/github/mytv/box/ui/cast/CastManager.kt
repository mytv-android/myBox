package com.github.mytv.box.ui.cast

import android.content.Context
import android.net.wifi.WifiManager
import com.github.mytv.box.playback.PlaybackInfo
import com.github.mytv.box.remote.control.PushResult
import com.github.mytv.box.remote.control.RemoteClient
import com.github.mytv.box.remote.control.RemoteDevice
import com.github.mytv.box.remote.dlna.DidlItem
import com.github.mytv.box.remote.dlna.DlnaController
import com.github.mytv.box.remote.dlna.DlnaDevice
import com.github.mytv.box.remote.dlna.SsdpAdvertiser
import com.github.mytv.box.remote.dlna.SsdpSearcher
import com.github.mytv.box.tvbox.LocalEndpoint
import com.github.mytv.box.ui.remote.KnownDevice
import com.github.mytv.box.ui.remote.RemoteSettings
import com.github.mytv.box.ui.remote.RemoteTargets
import com.github.mytv.box.ui.remote.SentPush
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json

/** 投屏面板 / 附近的电视里的发现结果。 */
data class CastDiscovery(
    /** 本机局域网地址；null = 没连 Wi-Fi。 */
    val lanIp: String? = null,
    val boxes: List<RemoteDevice> = emptyList(),
    val dlna: List<DlnaDevice> = emptyList(),
    /** DLNA 设备能不能跳进度（udn → 支持）。 */
    val seek: Map<String, Boolean> = emptyMap(),
    val known: List<KnownDevice> = emptyList(),
    val searching: Boolean = true,
    val checked: Int = 0,
    val total: Int = 0,
) {
    /** 以前连过、这次没扫到的。 */
    val missing: List<KnownDevice> get() = known.filter { k -> boxes.none { it.address == k.address } }

    /** DLNA 组里去掉已经在 myBox 组里的同一台（myBox 自己也是渲染器）。 */
    val dlnaOnly: List<DlnaDevice> get() = dlna.filterNot { d -> d.isMyBox && boxes.any { it.host == d.host } }
}

/** 正在 DLNA 投放的状态（迷你控制条、投屏控制页）。 */
data class DlnaCast(
    val device: DlnaDevice,
    val title: String,
    val pic: String?,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    /** `PLAYING` / `PAUSED_PLAYBACK` / `STOPPED` / `TRANSITIONING` / `NO_MEDIA_PRESENT`。 */
    val state: String? = null,
    val volume: Int? = null,
    val canSeek: Boolean = true,
    /** 投放时跳到了续播位置没有（没有时提示「从头播放」）。 */
    val resumed: Boolean = true,
    val error: String? = null,
) {
    val playing: Boolean get() = state == "PLAYING" || state == "TRANSITIONING"
    val stopped: Boolean get() = state == "STOPPED" || state == "NO_MEDIA_PRESENT"
}

/**
 * 发送端（设计稿 S17「投屏」、S19「附近的电视」）：发现 myBox / TVBox 与 DLNA 渲染器，
 * 把正在看的交给它们，DLNA 投放后轮询进度供迷你控制条用。
 */
class CastManager(
    private val context: Context,
    private val scope: CoroutineScope,
    val client: RemoteClient,
    val controller: DlnaController,
    private val settings: RemoteSettings,
    /** 本机渲染器的 UDN（搜 DLNA 时排除自己）。 */
    private val selfUdn: () -> String,
    /** 本机的设备 id（扫局域网时排除自己：多网卡时自己会以另一个 IP 出现）。 */
    private val selfId: () -> String,
    /** 本机地址 → 局域网地址（null = 转不了）。 */
    private val lanUrl: (url: String, headers: Map<String, String>, forDlna: Boolean) -> String?,
    /** 当前点播配置地址（myBox 之间推整部片时带上）。 */
    private val configUrl: () -> String?,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

    private val _dlna = MutableStateFlow<DlnaCast?>(null)
    val dlna: StateFlow<DlnaCast?> = _dlna.asStateFlow()
    private var pollJob: Job? = null

    /** 「停止投放」后交回手机的进度：播放页回来时按片名认领，接着播。 */
    private data class Handback(val title: String, val positionMs: Long, val at: Long = System.currentTimeMillis())
    @Volatile private var handback: Handback? = null

    /** 播放页（[title] 是它的完整片名）认领交回来的进度；两分钟内有效，只能领一次。 */
    fun takeHandback(title: String): Long? {
        val h = handback ?: return null
        if (h.title != title || System.currentTimeMillis() - h.at > 120_000) return null
        handback = null
        return h.positionMs
    }

    // ------------------------------------------------------------------------------------ 发现

    /**
     * 同时扫描 C 段的默认端口（myBox / TVBox，以前连过的先按它记住的端口试）和 SSDP（DLNA），找到一台出一台。
     * [boxes] / [dlna] 控制扫哪一类；全部结束或超时（[timeoutMs]）后 searching = false。
     */
    fun discover(boxes: Boolean = true, dlna: Boolean = true, timeoutMs: Long = 15_000): Flow<CastDiscovery> = channelFlow {
        val lan = LocalEndpoint.lanHost
        val known = settings.knownDevices.first()
        val mutex = Mutex()
        var state = CastDiscovery(lanIp = lan, known = known, searching = lan != null)
        suspend fun update(transform: (CastDiscovery) -> CastDiscovery) = mutex.withLock {
            state = transform(state)
            send(state)
        }
        send(state)
        if (lan == null) return@channelFlow
        val jobs = mutableListOf<Job>()
        if (boxes) jobs += launch {
            withTimeoutOrNull(timeoutMs) {
                client.scan(lan, preferred = known.map { it.address }).collect { e ->
                    when (e) {
                        is RemoteClient.ScanEvent.Progress -> update { it.copy(checked = e.checked, total = e.total) }
                        is RemoteClient.ScanEvent.Found -> {
                            if (isSelf(e.device)) return@collect
                            update { s -> s.copy(boxes = (s.boxes.filterNot { it.address == e.device.address } + e.device).sortedByDescending { it.isMyBox }) }
                            if (known.any { it.address == e.device.address }) remember(e.device)
                        }
                    }
                }
            }
        }
        if (dlna) jobs += launch {
            val lock = multicastLock("myBox-cast-search")
            try {
                val searcher = SsdpSearcher(SsdpAdvertiser.lanInterfaceAddress(lan))
                withTimeoutOrNull(minOf(timeoutMs, 10_000)) {
                    controller.discover(searcher, minOf(timeoutMs, 10_000)).collect { d ->
                        if (d.udn.equals(selfUdn(), ignoreCase = true)) return@collect
                        update { s -> s.copy(dlna = s.dlna.filterNot { it.udn == d.udn } + d) }
                        launch {
                            val seek = runCatching { controller.supportsSeek(d) }.getOrDefault(true)
                            update { s -> s.copy(seek = s.seek + (d.udn to seek)) }
                        }
                    }
                }
            } finally {
                runCatching { lock?.takeIf { it.isHeld }?.release() }
            }
        }
        jobs.forEach { it.join() }
        update { it.copy(searching = false) }
    }

    private fun multicastLock(tag: String): WifiManager.MulticastLock? = runCatching {
        context.applicationContext.getSystemService(WifiManager::class.java)?.createMulticastLock(tag)?.apply {
            setReferenceCounted(false)
            acquire()
        }
    }.getOrNull()

    /** 扫到 / 连上的是不是本机。 */
    fun isSelf(device: RemoteDevice): Boolean = device.info?.id?.takeIf { it.isNotBlank() }?.let { it == selfId() } == true

    /** 手动输入 IP 连接：连上的设备，或者连不上 / 输的是本机时的提示。 */
    suspend fun connect(input: String): Result<RemoteDevice> {
        val device = client.connect(input)
            ?: return Result.failure(IllegalStateException("连不上 $input：确认电视上的 myBox / TVBox 开着，并且和手机在同一个 Wi-Fi"))
        if (isSelf(device)) return Result.failure(IllegalArgumentException("$input 是这台设备自己，输入电视的 IP"))
        remember(device)
        return Result.success(device)
    }

    suspend fun remember(device: RemoteDevice) {
        settings.remember(KnownDevice.of(device))
    }

    // ------------------------------------------------------------------------------------ myBox / TVBox

    /**
     * 把正在看的推给 myBox（整部片：站点、集、进度）；对方是原版 TVBox 时退回推地址。
     * 返回推送结果；成功时记住这台设备，写进「最近推送」。
     */
    suspend fun castToBox(device: RemoteDevice, info: PlaybackInfo): PushResult {
        val source = RemoteTargets.shareableSource(info) ?: info.url?.let { lanUrl(it, info.headers, false) }
        val isVod = !info.siteKey.isNullOrBlank() && !info.vodId.isNullOrBlank()
        if (source == null && !(isVod && device.isMyBox)) return PushResult.Failed(noLanMessage())
        val push = RemoteTargets.vodPush(info, source, configUrl())
        val result = client.vod(device, push)
        if (result.ok) {
            remember(device)
            settings.putSent(SentPush("vod", json.encodeToString(com.github.mytv.box.remote.control.VodPush.serializer(), push), info.fullTitle))
        }
        return result
    }

    /** 推一个地址（推送页「推送一个链接」、剪贴板「推过去播」）。 */
    suspend fun pushUrl(device: RemoteDevice, url: String, headers: Map<String, String>, label: String? = null): PushResult {
        val target = lanUrl(url, headers, false) ?: return PushResult.Failed(noLanMessage())
        val result = client.push(device, target, headers)
        if (result.ok) {
            remember(device)
            settings.putSent(SentPush("push", com.github.mytv.box.remote.control.PushUrl.format(target, headers), label ?: RemoteTargets.titleOf(url)))
        }
        return result
    }

    suspend fun search(device: RemoteDevice, word: String): PushResult {
        val result = client.search(device, word)
        if (result.ok) {
            remember(device)
            settings.putSent(SentPush("search", word, word))
        }
        return result
    }

    /** 推配置：[kind] 是 `api` / `liveApi` / `danmuApi`。 */
    suspend fun pushConfig(device: RemoteDevice, kind: String, url: String, label: String): PushResult {
        val target = lanUrl(url, emptyMap(), false) ?: return PushResult.Failed(noLanMessage())
        val result = when (kind) {
            "api" -> client.api(device, target)
            "liveApi" -> client.liveApi(device, target)
            else -> client.danmuApi(device, target)
        }
        if (result.ok) {
            remember(device)
            settings.putSent(SentPush(kind, target, label))
        }
        return result
    }

    /** 「最近推送」里再推一次。 */
    suspend fun resend(device: RemoteDevice, sent: SentPush): PushResult = when (sent.kind) {
        "search" -> search(device, sent.value)
        "push" -> com.github.mytv.box.remote.control.PushUrl.parse(sent.value).let { (u, h) -> pushUrl(device, u, h, sent.label) }
        "vod" -> runCatching { json.decodeFromString(com.github.mytv.box.remote.control.VodPush.serializer(), sent.value) }.getOrNull()
            ?.let { push -> client.vod(device, push).also { if (it.ok) settings.putSent(sent.copy(time = System.currentTimeMillis())) } }
            ?: PushResult.Failed("记录损坏，推不了")
        else -> pushConfig(device, sent.kind, sent.value, sent.label)
    }

    private fun noLanMessage() = if (LocalEndpoint.lanHost == null) "手机没有连 Wi-Fi，电视打不开手机上的地址" else "这个地址只有手机自己能打开"

    // ------------------------------------------------------------------------------------ DLNA

    /** DLNA 投放当前地址（只投这一集，换集要回手机上操作）。返回 null 表示成功，否则是失败原因。 */
    suspend fun castToDlna(device: DlnaDevice, info: PlaybackInfo): String? {
        val local = info.url ?: return "还没有拿到播放地址"
        val url = lanUrl(local, info.headers, !device.isMyBox) ?: return noLanMessage()
        val item = DidlItem(
            title = info.fullTitle.ifBlank { RemoteTargets.titleOf(url) },
            url = url,
            headers = info.headers,
            mimeType = mimeOf(url),
            albumArt = info.pic?.takeIf { it.startsWith("http", ignoreCase = true) },
            durationMs = info.durationMs.takeIf { it > 0 },
        )
        val canSeek = runCatching { controller.supportsSeek(device) }.getOrDefault(true)
        val start = if (info.live) 0 else info.positionMs
        val resumed = try {
            controller.cast(device, item, start)
        } catch (e: Exception) {
            return "投放失败：${e.message ?: e.javaClass.simpleName}"
        }
        _dlna.value = DlnaCast(device, item.title, info.pic, positionMs = start, durationMs = info.durationMs, state = "TRANSITIONING", canSeek = canSeek, resumed = start <= 0 || resumed)
        startPolling()
        return null
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            var tick = 0
            var failures = 0
            while (isActive) {
                val cast = _dlna.value ?: break
                val d = cast.device
                val ok = runCatching {
                    val pos = controller.position(d)
                    val state = controller.transportState(d)
                    val volume = if (tick % 3 == 0) runCatching { controller.volume(d) }.getOrNull() else cast.volume
                    _dlna.update { c ->
                        c?.takeIf { it.device.udn == d.udn }?.copy(
                            positionMs = pos.positionMs ?: c.positionMs,
                            durationMs = pos.durationMs?.takeIf { it > 0 } ?: c.durationMs,
                            state = state ?: c.state,
                            volume = volume ?: c.volume,
                            error = null,
                        )
                    }
                }.isSuccess
                failures = if (ok) 0 else failures + 1
                if (failures >= 5) _dlna.update { it?.copy(error = "电视没有响应") }
                tick++
                delay(1_000)
            }
        }
    }

    suspend fun dlnaToggle() {
        val c = _dlna.value ?: return
        runCatching { if (c.playing) controller.pause(c.device) else controller.play(c.device) }
            .onSuccess { _dlna.update { it?.copy(state = if (c.playing) "PAUSED_PLAYBACK" else "PLAYING") } }
            .onFailure { e -> _dlna.update { it?.copy(error = "操作失败：${e.message}") } }
    }

    suspend fun dlnaSeek(positionMs: Long) {
        val c = _dlna.value ?: return
        runCatching { controller.seek(c.device, positionMs.coerceAtLeast(0)) }
            .onSuccess { _dlna.update { it?.copy(positionMs = positionMs) } }
            .onFailure { _dlna.update { it?.copy(error = "这台设备不支持跳转") } }
    }

    suspend fun dlnaVolume(volume: Int) {
        val c = _dlna.value ?: return
        val v = volume.coerceIn(0, 100)
        runCatching { controller.setVolume(c.device, v) }
            .onSuccess { _dlna.update { it?.copy(volume = v) } }
            .onFailure { _dlna.update { it?.copy(error = "这台设备不支持调音量") } }
    }

    /** 停止投放；返回电视上最后的进度（手机接着播）。 */
    suspend fun dlnaStop(): Long? {
        val c = _dlna.value ?: return null
        pollJob?.cancel()
        _dlna.value = null
        runCatching { controller.stop(c.device) }
        return c.positionMs.takeIf { it > 0 }?.also { handback = Handback(c.title, it) }
    }

    /** 不发 Stop，只是手机这边不再控制（电视继续播）。 */
    fun dlnaDetach() {
        pollJob?.cancel()
        _dlna.value = null
    }

    companion object {
        fun mimeOf(url: String): String? {
            val path = url.substringBefore('?').substringBefore('#').lowercase()
            return when {
                path.endsWith(".m3u8") -> "application/x-mpegURL"
                path.endsWith(".mp4") || path.endsWith(".m4v") -> "video/mp4"
                path.endsWith(".mkv") -> "video/x-matroska"
                path.endsWith(".flv") -> "video/x-flv"
                path.endsWith(".ts") -> "video/mp2t"
                path.endsWith(".webm") -> "video/webm"
                path.endsWith(".avi") -> "video/x-msvideo"
                path.endsWith(".mov") -> "video/quicktime"
                else -> null
            }
        }
    }
}
