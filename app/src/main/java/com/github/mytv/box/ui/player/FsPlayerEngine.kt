package com.github.mytv.box.ui.player

import android.content.Context
import android.net.Uri
import android.view.Surface
import android.view.SurfaceHolder
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import com.debugly.fsplayer.player.FSLibLoader
import com.debugly.fsplayer.player.FSMeta
import com.debugly.fsplayer.player.FSPlayer
import com.debugly.fsplayer.player.IMediaPlayer
import com.debugly.fsplayer.player.misc.IMediaFormat
import com.debugly.fsplayer.player.misc.ITrackInfo
import com.github.mytv.box.component.ComponentManager
import com.github.mytv.box.component.RuntimeComponent
import com.github.mytv.box.data.AspectMode
import com.github.mytv.box.data.PreparedSubtitle
import com.github.mytv.box.diag.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

// ---------------------------------------------------------------------------------------------
// FSPlayer 内核：ijkplayer 的继任者（FFmpeg 8 + Vulkan / GLES3 渲染），Java 绑定随 app 编译，
// libfsplayer.so 是运行组件（RuntimeComponent.FsPlayer，在线下发）。
//
// 起播顺序参考 mytv 的 FsVideoPlayer：下载/加载组件 → 主线程建 FSPlayer → 设选项 → setDataSource → prepareAsync。
// 所有 FSPlayer 调用都放在主线程（内核的事件 Handler 绑定构造线程的 Looper）。
// ---------------------------------------------------------------------------------------------

class FsPlayerEngine(
    private val context: Context,
    private val components: ComponentManager,
    private val client: OkHttpClient,
    private var decoder: com.github.mytv.box.data.DecoderMode = com.github.mytv.box.data.DecoderMode.Hardware,
) : KernelPlayer {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val listeners = CopyOnWriteArrayList<KernelListener>()

    private var fs: FSPlayer? = null
    private var loadJob: Job? = null
    private var current: PlayableMedia? = null
    /**
     * 出错或播完之后，下一次 [open] 要先 `reset()`。播完时内核会记下「重新开始」标志，`stop()` 清不掉它：
     * 直接换下一集的话，`start()` 只会把新的一集跳回开头，画面停在暂停状态。
     */
    private var needsReset = false
    private var loadedInProcess = false

    private var prepared = false
    private var pendingSeekMs = 0L
    private var playWhenReadyState = true
    private var stateValue = Player.STATE_IDLE
    private var playingValue = false
    private var durationMs = C.TIME_UNSET
    private var speedValue = 1f
    private var subtitleDelayMs = 0L
    private var liveValue = false
    private var audioOnly = false
    private var videoStreamIndex = -1
    private var videoSizeValue = VideoSize.UNKNOWN
    private var videoFormatValue: Format? = null
    private var tracksValue = Tracks.EMPTY
    private var selectionValue = TrackSelectionParameters.DEFAULT
    private var surface: Surface? = null
    private var displayHolder: SurfaceHolder? = null
    private var scalingMode = FSPlayer.FS_SCALING_MODE_ASPECT_FIT

    /** 内核自动选中的轨道（「自动」恢复用）。 */
    private val defaultTrack = mutableMapOf<Int, Int>()
    /** 当前显式选中的轨道；没有的类目就是「自动」。 */
    private val selectedTrack = mutableMapOf<Int, Int>()
    private var textDisabled = false

    override val isPlaying: Boolean get() = runCatching { fs?.isPlaying == true }.getOrDefault(false)
    override val playWhenReady: Boolean get() = playWhenReadyState
    override val playbackState: Int get() = stateValue
    override val currentPosition: Long get() = runCatching { fs?.currentPosition ?: 0L }.getOrDefault(0L).coerceAtLeast(0L)
    override val duration: Long get() = if (liveValue) C.TIME_UNSET else durationMs
    override val bufferedPosition: Long
        get() {
            val pos = currentPosition
            val cached = runCatching { fs?.videoCachedDuration ?: 0L }.getOrDefault(0L)
            return (pos + cached).coerceAtLeast(pos)
        }
    override val isLive: Boolean get() = liveValue
    override val speed: Float get() = speedValue
    override val videoSize: VideoSize get() = videoSizeValue
    override val videoFormat: Format? get() = videoFormatValue
    override val audioFormat: Format? get() = selectedTrackFormat(tracksValue, C.TRACK_TYPE_AUDIO)
    override val tracks: Tracks get() = tracksValue
    override val trackSelection: TrackSelectionParameters get() = selectionValue

    override fun addListener(listener: KernelListener) {
        if (listener !in listeners) listeners += listener
    }

    override fun removeListener(listener: KernelListener) {
        listeners -= listener
    }

    override fun open(media: PlayableMedia, keepPosition: Boolean) {
        val position = if (keepPosition) currentPosition else media.startPositionMs
        current = media
        liveValue = media.live
        playWhenReadyState = true
        pendingSeekMs = position.coerceAtLeast(0)
        prepared = false
        durationMs = C.TIME_UNSET
        videoSizeValue = VideoSize.UNKNOWN
        videoFormatValue = null
        tracksValue = Tracks.EMPTY
        selectionValue = TrackSelectionParameters.DEFAULT
        defaultTrack.clear()
        selectedTrack.clear()
        textDisabled = false
        setState(Player.STATE_BUFFERING)
        notifyPlaying(false)

        loadJob?.cancel()
        loadJob = scope.launch {
            val lib = withContext(Dispatchers.IO) {
                runCatching { components.libraryBlocking(RuntimeComponent.FsPlayer, "libfsplayer.so") }
            }.getOrElse { e ->
                fail("FSPlayer 组件下载失败：${e.message ?: e.javaClass.simpleName}")
                return@launch
            }
            if (!loadedInProcess) {
                val loadError = runCatching { System.load(lib.absolutePath) }.exceptionOrNull()
                if (loadError != null) {
                    fail("FSPlayer 原生库加载失败：${loadError.message}")
                    return@launch
                }
                loadedInProcess = true
            }
            if (media.drm != null) {
                fail("FSPlayer 不支持 DRM，切回 Media3 内核再试")
                return@launch
            }
            if (media.url.startsWith("data:", ignoreCase = true)) {
                fail("FSPlayer 不支持内联 DASH，切回 Media3 内核再试")
                return@launch
            }
            val player = ensurePlayer() ?: return@launch
            runCatching {
                if (needsReset) {
                    needsReset = false
                    player.reset()
                } else if (player.getDataSource() != null) {
                    player.stop()
                }
                applyOptions(player, media)
                // 画面可能在内核创建之前就挂好了（SurfaceView 回调早于组件下载完成），这里补挂一次
                displayHolder?.let { player.setDisplay(it) } ?: surface?.let { player.setSurface(it) }
                player.setScalingMode(scalingMode)
                player.setDataSource(media.url)
                player.prepareAsync()
            }.onFailure { e ->
                needsReset = true
                fail("FSPlayer 起播失败：${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    override fun play() {
        playWhenReadyState = true
        if (!prepared) {
            // 播完以后再按播放：重新打开这一集（从 seekTo 指定的位置开始）
            if (stateValue == Player.STATE_ENDED) current?.let { open(it.copy(startPositionMs = pendingSeekMs)) }
            return
        }
        runCatching { fs?.start() }
        notifyPlaying(true)
    }

    override fun pause() {
        playWhenReadyState = false
        if (!prepared) return
        runCatching { fs?.pause() }
        notifyPlaying(false)
    }

    override fun prepare() {
        val media = current ?: return
        if (stateValue == Player.STATE_IDLE && !prepared) open(media, keepPosition = true)
    }

    override fun stop() {
        runCatching { fs?.stop() }
        prepared = false
        playingValue = false
        setState(Player.STATE_IDLE)
        notifyPlaying(false)
    }

    override fun seekTo(positionMs: Long) {
        pendingSeekMs = positionMs.coerceAtLeast(0)
        if (prepared) runCatching { fs?.seekTo(pendingSeekMs) }
    }

    override fun seekToDefaultPosition() = seekTo(0)

    override fun setPlaybackSpeed(speed: Float) {
        speedValue = speed
        if (prepared) runCatching { fs?.setSpeed(speed) }
    }

    override fun setSubtitleDelayMs(delayMs: Long) {
        subtitleDelayMs = delayMs
        if (prepared) runCatching { fs?.setSubtitleExtraDelay(delayMs / 1000f) }
    }

    override fun setAudioOnly(enabled: Boolean) {
        if (audioOnly == enabled) return
        audioOnly = enabled
        val player = fs ?: return
        if (enabled) {
            val video = runCatching { player.getSelectedTrack(ITrackInfo.MEDIA_TRACK_TYPE_VIDEO) }.getOrNull()
                ?.takeIf { it >= 0 } ?: defaultTrack[C.TRACK_TYPE_VIDEO] ?: videoStreamIndex
            selectedTrack.remove(C.TRACK_TYPE_VIDEO)
            if (video >= 0) runCatching { player.deselectTrack(video) }
        } else {
            val video = defaultTrack[C.TRACK_TYPE_VIDEO] ?: videoStreamIndex
            if (video >= 0) runCatching { player.selectTrack(video) }
        }
        refreshTracks()
    }

    override fun selectTrack(option: TrackOption) {
        val index = option.group.getTrackFormat(option.index).id?.substringAfter("fs:")?.toIntOrNull() ?: return
        val type = option.group.type
        deselectCurrent(type)
        runCatching { fs?.selectTrack(index) }
        if (type == C.TRACK_TYPE_TEXT) textDisabled = false
        selectedTrack[type] = index
        refreshTracks()
    }

    override fun selectAutomatic(type: Int) {
        if (type == C.TRACK_TYPE_VIDEO && audioOnly) return
        deselectCurrent(type)
        val index = defaultTrack[type] ?: -1
        if (index >= 0) runCatching { fs?.selectTrack(index) }
        if (type == C.TRACK_TYPE_TEXT) textDisabled = index < 0
        selectedTrack.remove(type)
        refreshTracks()
    }

    override fun disableText() {
        deselectCurrent(C.TRACK_TYPE_TEXT)
        textDisabled = true
        selectedTrack.remove(C.TRACK_TYPE_TEXT)
        refreshTracks()
    }

    override fun release() {
        loadJob?.cancel()
        runCatching { fs?.release() }
        fs = null
        prepared = false
        current = null
        scope.cancel()
    }

    /** 画面：PlayerSurface 挂上/摘下 Surface（TextureView 的 SurfaceTexture 与 SurfaceView 的 holder 都走这里）。 */
    fun setSurface(surface: Surface?) {
        this.surface = surface
        if (surface != null) displayHolder = null
        runCatching { fs?.setSurface(surface) }
    }

    fun setDisplay(holder: SurfaceHolder?) {
        displayHolder = holder
        if (holder != null) surface = null
        runCatching { fs?.setDisplay(holder) }
    }

    /** 画面比例：沿用 More / 设置里的六种模式，映射到内核的缩放方式。 */
    fun setAspectMode(aspect: AspectMode) {
        scalingMode = when (aspect) {
            AspectMode.Default -> FSPlayer.FS_SCALING_MODE_ASPECT_FIT
            AspectMode.Zoom -> FSPlayer.FS_SCALING_MODE_ASPECT_FILL
            else -> FSPlayer.FS_SCALING_MODE_FILL
        }
        runCatching { fs?.setScalingMode(scalingMode) }
    }

    fun setDecoderMode(mode: com.github.mytv.box.data.DecoderMode) {
        decoder = mode
    }

    // ---- 内部 ---------------------------------------------------------------------------------

    private fun ensurePlayer(): FSPlayer? {
        fs?.let { return it }
        return runCatching {
            // .so 已经 System.load 过，加载器只是内核要求的入口，不需要再做加载
            FSPlayer(FSLibLoader { })
        }.onFailure { e ->
            fail("FSPlayer 初始化失败：${e.message ?: e.javaClass.simpleName}")
        }.getOrNull()?.also { player ->
            player.setOnPreparedListener { mp -> onPrepared(mp) }
            player.setOnVideoSizeChangedListener { _, w, h, sarNum, sarDen -> onVideoSize(w, h, sarNum, sarDen) }
            player.setOnErrorListener { _, what, extra -> onError(what, extra); true }
            player.setOnCompletionListener { onCompletion() }
            player.setOnPlaybackScheduleChangedListener { _, schedule -> onSchedule(schedule) }
            player.setOnBufferingUpdateListener { _, percent -> onBuffering(percent) }
            fs = player
        }
    }

    private fun onPrepared(mp: IMediaPlayer) {
        val player = mp as FSPlayer
        prepared = true
        durationMs = runCatching { player.duration }.getOrDefault(0L).takeIf { it > 0 } ?: C.TIME_UNSET
        if (pendingSeekMs > 0) runCatching { player.seekTo(pendingSeekMs) }
        runCatching { player.setSpeed(speedValue) }
        if (subtitleDelayMs != 0L) runCatching { player.setSubtitleExtraDelay(subtitleDelayMs / 1000f) }
        if (playWhenReadyState) runCatching { player.start() } else runCatching { player.pause() }
        setState(Player.STATE_READY)
        notifyPlaying(playWhenReadyState)
        refreshTracks()
        current?.subtitles?.takeIf { it.isNotEmpty() }?.let { loadSubtitles(it) }
    }

    private fun onVideoSize(width: Int, height: Int, sarNum: Int, sarDen: Int) {
        if (width <= 0 || height <= 0) return
        val ratio = if (sarNum > 0 && sarDen > 0) sarNum.toFloat() / sarDen else 1f
        videoSizeValue = VideoSize(width, height, ratio)
        videoFormatValue = Format.Builder()
            .setWidth(width)
            .setHeight(height)
            .setPixelWidthHeightRatio(ratio)
            .build()
    }

    private fun onSchedule(schedule: Int) {
        when (schedule) {
            FSPlayer.PLAYBACK_SCHEDULE_IDLE, FSPlayer.PLAYBACK_SCHEDULE_INITIALIZED, FSPlayer.PLAYBACK_SCHEDULE_STOPPED ->
                setState(Player.STATE_IDLE)
            FSPlayer.PLAYBACK_SCHEDULE_PREPARING -> setState(Player.STATE_BUFFERING)
            FSPlayer.PLAYBACK_SCHEDULE_PREPARED, FSPlayer.PLAYBACK_SCHEDULE_STARTED, FSPlayer.PLAYBACK_SCHEDULE_PAUSED ->
                setState(Player.STATE_READY)
            FSPlayer.PLAYBACK_SCHEDULE_COMPLETED -> onCompletion()
            FSPlayer.PLAYBACK_SCHEDULE_ERROR -> needsReset = true
        }
    }

    private fun onCompletion() {
        needsReset = true
        prepared = false
        notifyPlaying(false)
        setState(Player.STATE_ENDED)
    }

    private fun onBuffering(percent: Int) {
        if (percent >= 100 && stateValue == Player.STATE_BUFFERING && prepared) setState(Player.STATE_READY)
    }

    private fun onError(what: Int, extra: Int) {
        needsReset = true
        val message = when (what) {
            IMediaPlayer.MEDIA_ERROR_IO -> "连接不上视频服务器"
            IMediaPlayer.MEDIA_ERROR_MALFORMED -> "格式不支持或地址返回的不是视频"
            IMediaPlayer.MEDIA_ERROR_UNSUPPORTED -> "解码失败，可以切回 Media3 或换软解再试"
            IMediaPlayer.MEDIA_ERROR_TIMED_OUT -> "连接超时"
            else -> "FSPlayer 播放失败（$what/$extra）"
        }
        AppLog.e("FsPlayer", "$message（what=$what extra=$extra）url=${current?.url.orEmpty()}")
        fail(message)
    }

    private fun fail(message: String) {
        prepared = false
        playingValue = false
        setState(Player.STATE_IDLE)
        listeners.forEach { it.onError(message) }
    }

    private fun setState(state: Int) {
        if (stateValue == state) return
        stateValue = state
        listeners.forEach { it.onPlaybackStateChanged(state) }
    }

    private fun notifyPlaying(playing: Boolean) {
        if (playingValue == playing) return
        playingValue = playing
        listeners.forEach { it.onIsPlayingChanged(playing) }
    }

    private fun applyOptions(player: FSPlayer, media: PlayableMedia) {
        val soft = decoder == com.github.mytv.box.data.DecoderMode.Software
        player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "video-renderer", "auto")
        player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "framedrop", 5L)
        player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "packet-buffering", 0L)
        player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "start-on-prepared", 0L)
        player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "soundtouch", 1L)
        player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "opensles", 0L)
        player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "fast", 1L)
        player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "mediacodec", if (soft) 0L else 1L)
        if (!soft) {
            player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "mediacodec-all-videos", 1L)
            player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "mediacodec-hevc", 1L)
            player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "mediacodec-handle-resolution-change", 1L)
        }
        player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "vn", if (audioOnly) 1L else 0L)
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "timeout", 15_000_000L)
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "fflags", "+fastseek")
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "analyzeduration", 1_000_000L)
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "probesize", 500_000L)
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "reconnect", 1L)
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "reconnect_streamed", 0L)
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "seekable", 1L)
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "multiple_requests", 1L)
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "icy", 0L)
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "allowed_extensions", "ALL")
        // HLS 分片白名单默认开着，代理地址常没有扩展名；关掉才能播
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "extension_picky", 0L)
        // 组件里的 OpenSSL 没有设备上的 CA 目录，不关校验 HTTPS 源会 certificate verify failed
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "verify", 0L)
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "protocol_whitelist", PROTOCOL_WHITELIST)
        val ua = media.headers.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
        if (!ua.isNullOrBlank()) player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "user_agent", ua)
        val headers = media.headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
        if (headers.isNotEmpty()) {
            player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "headers", buildString {
                headers.forEach { (k, v) -> if (v.isNotBlank()) append(k).append(": ").append(v).append("\r\n") }
            })
        }
    }

    // ---- 轨道 ---------------------------------------------------------------------------------

    private fun refreshTracks() {
        val player = fs ?: return
        val infos = runCatching { player.trackInfo }.getOrNull().orEmpty()
        videoStreamIndex = infos.indexOfFirst { it.trackType == ITrackInfo.MEDIA_TRACK_TYPE_VIDEO }
        val groups = mutableListOf<Tracks.Group>()
        infos.forEachIndexed { index, info ->
            val type = when (info.trackType) {
                ITrackInfo.MEDIA_TRACK_TYPE_VIDEO -> C.TRACK_TYPE_VIDEO
                ITrackInfo.MEDIA_TRACK_TYPE_AUDIO -> C.TRACK_TYPE_AUDIO
                ITrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT, ITrackInfo.MEDIA_TRACK_TYPE_SUBTITLE -> C.TRACK_TYPE_TEXT
                else -> return@forEachIndexed
            }
            val format = info.toFormat(index, type)
            val selected = runCatching { player.getSelectedTrack(info.trackType) == index }.getOrDefault(false)
            val group = TrackGroup(format)
            groups += Tracks.Group(group, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(selected))
        }
        tracksValue = Tracks(groups)
        // 自动选择快照：内核起播时自己选中的轨道
        if (defaultTrack.isEmpty()) {
            infos.forEach { info ->
                val type = when (info.trackType) {
                    ITrackInfo.MEDIA_TRACK_TYPE_VIDEO -> C.TRACK_TYPE_VIDEO
                    ITrackInfo.MEDIA_TRACK_TYPE_AUDIO -> C.TRACK_TYPE_AUDIO
                    ITrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT, ITrackInfo.MEDIA_TRACK_TYPE_SUBTITLE -> C.TRACK_TYPE_TEXT
                    else -> return@forEach
                }
                runCatching { player.getSelectedTrack(info.trackType) }.getOrNull()?.takeIf { it >= 0 }?.let { defaultTrack[type] = it }
            }
        }
        rebuildSelection()
    }

    private fun ITrackInfo.toFormat(index: Int, type: Int): Format {
        val fmt = runCatching { format }.getOrNull()
        // 内核的 stream bundle 没有标准 mime，只有 FFmpeg 的 codec_name（h264/hevc/aac…），按名字映射回来
        val codec = runCatching { fmt?.getString(FSMeta.IJKM_KEY_CODEC_NAME) }.getOrNull()
            ?.trim()?.takeIf { it.isNotBlank() && it != "N/A" }
        val mime = codec?.let(::fsCodecMime)
            ?: runCatching { fmt?.getString(IMediaFormat.KEY_MIME) }.getOrNull()?.takeIf { '/' in it }
            ?: when (type) {
                C.TRACK_TYPE_VIDEO -> MimeTypes.VIDEO_UNKNOWN
                C.TRACK_TYPE_AUDIO -> MimeTypes.AUDIO_UNKNOWN
                else -> MimeTypes.TEXT_UNKNOWN
            }
        return Format.Builder()
            .setId("fs:$index")
            .setSampleMimeType(mime)
            .setCodecs(codec)
            .setLanguage(runCatching { language }.getOrNull()?.takeIf { it.isNotBlank() })
            .apply {
                val bitrate = runCatching { fmt?.getInteger(FSMeta.IJKM_KEY_BITRATE) ?: 0 }.getOrDefault(0)
                if (bitrate > 0) setAverageBitrate(bitrate)
                when (type) {
                    C.TRACK_TYPE_VIDEO -> {
                        val w = runCatching { fmt?.getInteger(IMediaFormat.KEY_WIDTH) ?: 0 }.getOrDefault(0)
                        val h = runCatching { fmt?.getInteger(IMediaFormat.KEY_HEIGHT) ?: 0 }.getOrDefault(0)
                        if (w > 0 && h > 0) setWidth(w).setHeight(h)
                        val fpsNum = runCatching { fmt?.getInteger(FSMeta.IJKM_KEY_FPS_NUM) ?: 0 }.getOrDefault(0)
                        val fpsDen = runCatching { fmt?.getInteger(FSMeta.IJKM_KEY_FPS_DEN) ?: 0 }.getOrDefault(0)
                        if (fpsNum > 0 && fpsDen > 0) setFrameRate(fpsNum.toFloat() / fpsDen)
                    }
                    C.TRACK_TYPE_AUDIO -> {
                        val sampleRate = runCatching { fmt?.getInteger(FSMeta.IJKM_KEY_SAMPLE_RATE) ?: 0 }.getOrDefault(0)
                        if (sampleRate > 0) setSampleRate(sampleRate)
                        val channelLayout = runCatching { fmt?.getInteger(FSMeta.IJKM_KEY_CHANNEL_LAYOUT) ?: 0 }.getOrDefault(0)
                        if (channelLayout > 0) setChannelCount(Integer.bitCount(channelLayout))
                    }
                }
            }
            .build()
    }

    private fun rebuildSelection() {
        val builder = TrackSelectionParameters.Builder()
        if (textDisabled) builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        val groupsByIndex = tracksValue.groups.associateBy { g ->
            g.getTrackFormat(0).id?.substringAfter("fs:")?.toIntOrNull()
        }
        selectedTrack.forEach { (_, index) ->
            groupsByIndex[index]?.let { builder.addOverride(TrackSelectionOverride(it.mediaTrackGroup, 0)) }
        }
        selectionValue = builder.build()
    }

    private fun deselectCurrent(type: Int) {
        val player = fs ?: return
        val nativeType = when (type) {
            C.TRACK_TYPE_VIDEO -> ITrackInfo.MEDIA_TRACK_TYPE_VIDEO
            C.TRACK_TYPE_AUDIO -> ITrackInfo.MEDIA_TRACK_TYPE_AUDIO
            else -> ITrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT
        }
        runCatching { player.getSelectedTrack(nativeType) }.getOrNull()?.takeIf { it >= 0 }?.let {
            runCatching { player.deselectTrack(it) }
        }
    }

    // ---- 外挂字幕 -----------------------------------------------------------------------------

    private fun loadSubtitles(subtitles: List<PreparedSubtitle>) {
        val player = fs ?: return
        scope.launch {
            subtitles.forEach { sub ->
                val file = withContext(Dispatchers.IO) { runCatching { subtitleFile(sub) }.getOrNull() } ?: return@forEach
                runCatching { player.addOnlyExternalSubtitle(file.absolutePath) }
            }
        }
    }

    private fun subtitleFile(sub: PreparedSubtitle): File? {
        val uri = Uri.parse(sub.uri)
        if (uri.scheme == "file") return uri.path?.let(::File)?.takeIf { it.isFile }
        if (uri.scheme == null) return File(sub.uri).takeIf { it.isFile }
        if (uri.scheme != "http" && uri.scheme != "https") return null
        val ext = when {
            sub.mimeType.contains("ssa", true) || sub.mimeType.contains("ass", true) -> "ass"
            sub.mimeType.contains("vtt", true) -> "vtt"
            sub.mimeType.contains("ttml", true) -> "ttml"
            else -> "srt"
        }
        val dir = File(context.cacheDir, "fs_subtitles").apply { mkdirs() }
        val file = File(dir, "${sub.uri.hashCode().toUInt().toString(16)}.$ext")
        if (file.isFile && file.length() > 0) return file
        val request = Request.Builder().url(sub.uri).build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return null
            resp.body.byteStream().use { input -> file.outputStream().use { input.copyTo(it) } }
        }
        return file.takeIf { it.length() > 0 }
    }

    private companion object {
        const val PROTOCOL_WHITELIST =
            "async,cache,crypto,file,http,https,ijkhttphook,ijkinject,ijklivehook,ijklongurl," +
                "ijksegment,ijktcphook,pipe,rtp,tcp,tls,udp,ijkurlhook,data,rtmp,rtsp,socks,socks5"

        /** FFmpeg 的 codec_name → media3 的 MimeTypes；面板用它显示真实编码名。 */
        val FS_CODEC_MIME = mapOf(
            "h264" to MimeTypes.VIDEO_H264,
            "hevc" to MimeTypes.VIDEO_H265,
            "vvc" to MimeTypes.VIDEO_H266,
            "av1" to MimeTypes.VIDEO_AV1,
            "vp8" to MimeTypes.VIDEO_VP8,
            "vp9" to MimeTypes.VIDEO_VP9,
            "mpeg4" to MimeTypes.VIDEO_MP4V,
            "mpeg2video" to MimeTypes.VIDEO_MPEG2,
            "mpeg1video" to MimeTypes.VIDEO_MPEG,
            "vc1" to MimeTypes.VIDEO_VC1,
            "mjpeg" to MimeTypes.VIDEO_MJPEG,
            "aac" to MimeTypes.AUDIO_AAC,
            "mp3" to MimeTypes.AUDIO_MPEG,
            "mp2" to MimeTypes.AUDIO_MPEG_L2,
            "mp1" to MimeTypes.AUDIO_MPEG_L1,
            "ac3" to MimeTypes.AUDIO_AC3,
            "eac3" to MimeTypes.AUDIO_E_AC3,
            "ac4" to MimeTypes.AUDIO_AC4,
            "dts" to MimeTypes.AUDIO_DTS,
            "truehd" to MimeTypes.AUDIO_TRUEHD,
            "flac" to MimeTypes.AUDIO_FLAC,
            "opus" to MimeTypes.AUDIO_OPUS,
            "vorbis" to MimeTypes.AUDIO_VORBIS,
            "alac" to MimeTypes.AUDIO_ALAC,
            "amr_nb" to MimeTypes.AUDIO_AMR_NB,
            "amr_wb" to MimeTypes.AUDIO_AMR_WB,
            "subrip" to MimeTypes.APPLICATION_SUBRIP,
            "ass" to MimeTypes.TEXT_SSA,
            "ssa" to MimeTypes.TEXT_SSA,
            "webvtt" to MimeTypes.TEXT_VTT,
            "mov_text" to MimeTypes.APPLICATION_TX3G,
            "hdmv_pgs_subtitle" to MimeTypes.APPLICATION_PGS,
            "dvd_subtitle" to MimeTypes.APPLICATION_VOBSUB,
            "dvb_subtitle" to MimeTypes.APPLICATION_DVBSUBS,
            "ttml" to MimeTypes.APPLICATION_TTML,
            "eia_608" to MimeTypes.APPLICATION_CEA608,
            "eia_708" to MimeTypes.APPLICATION_CEA708,
        )

        fun fsCodecMime(codec: String): String? {
            val name = codec.lowercase(Locale.ROOT)
            return FS_CODEC_MIME[name] ?: when {
                name.startsWith("pcm_") -> MimeTypes.AUDIO_RAW
                name.startsWith("wma") -> "audio/x-ms-wma"
                else -> null
            }
        }
    }
}
