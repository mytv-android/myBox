package com.github.mytv.box.ui.player

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.view.KeyEvent as AndroidKeyEvent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.core.content.ContextCompat
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Hd
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Textsms
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.data.DecoderMode
import com.github.mytv.box.data.MediaFacts
import com.github.mytv.box.data.VideoTag
import com.github.mytv.box.data.VideoTagEngine
import com.github.mytv.box.data.VideoTagSize
import com.github.mytv.box.data.VideoTagStyle
import com.github.mytv.box.data.db.VodRecord
import com.github.mytv.box.data.ExternalPlayer
import com.github.mytv.box.data.PlaybackKernel
import com.github.mytv.box.data.PlayerSettings
import com.github.mytv.box.diag.AppLog
import com.github.mytv.box.vod.CandidateOrder
import com.github.mytv.box.vod.CandidateSort
import com.github.mytv.box.vod.PlaybackPresence
import com.github.mytv.box.vod.TitleMatcher
import com.github.mytv.box.playback.PlaybackControl
import com.github.mytv.box.playback.PlaybackInfo
import com.github.mytv.box.playback.PlaybackPanel
import com.github.mytv.box.tvbox.sniff.Sniffer
import com.github.mytv.box.ui.cast.CastMiniBar
import com.github.mytv.box.ui.cast.CastPanelContent
import com.github.mytv.box.ui.feedback.PlayerDebugOverlay
import com.github.mytv.box.ui.navigation.DetailRoute
import com.github.mytv.box.ui.navigation.SearchQueryRoute
import com.github.mytv.box.ui.navigation.UrlPlayerRoute
import com.github.mytv.box.ui.navigation.VodPlayerRoute
import com.github.mytv.box.ui.player.danmaku.DanmakuOverlay
import com.github.mytv.box.ui.remote.CastControlRoute
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.LocalReduceMotion
import com.github.mytv.box.ui.vod.ChangeSourceSheet
import com.github.mytv.box.ui.vod.VodCard
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.TextField
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.sp
import com.github.mytv.box.ui.components.GlassBottomSheet
import com.github.mytv.box.ui.components.GlassDialogShape
import com.github.mytv.box.ui.components.GlassFieldShape
import com.github.mytv.box.ui.components.glassDialogColor
import com.github.mytv.box.ui.components.glassFieldColors
import com.github.mytv.box.ui.theme.AmbientBackdrop
import com.github.mytv.box.ui.theme.AmbientShade
import com.github.mytv.box.ui.theme.SectionTitleStyle
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.theme.glass

/** 这一页开着时后台搜站让路（见 [PlaybackPresence]）。 */
@Composable
internal fun YieldToPlayback(presence: PlaybackPresence) {
    DisposableEffect(presence) {
        presence.enter()
        onDispose { presence.leave() }
    }
}

/**
 * 点播 / 直链播放页（设计稿 S10、S11）。[route] 是 [VodPlayerRoute] 或 [com.github.mytv.box.ui.navigation.UrlPlayerRoute]。
 * 直播见 [com.github.mytv.box.ui.live.LivePlayerScreen]。
 */
@Composable
fun PlayerScreen(
    container: AppContainer,
    route: NavKey,
    back: () -> Unit,
    open: (NavKey) -> Unit,
    /** 换源等「替换当前播放页」的跳转；没有时退回 [open]。 */
    replace: ((NavKey) -> Unit)? = null,
) {
    val vm: PlayerViewModel = viewModel { PlayerViewModel(container, route) }
    YieldToPlayback(container.playback)
    val settingsFlow = remember { container.playerSettings.settings }
    val settings = settingsFlow.collectAsStateWithLifecycle(initialValue = null).value
    if (settings == null) {
        Box(Modifier.fillMaxSize().background(Color.Black))
        return
    }
    PlayerContent(container, vm, route, settings, back, open, replace ?: open)
}

private fun now() = System.currentTimeMillis()

/** 播放器报错 → 人话。 */
fun playbackErrorMessage(error: PlaybackException): String = when (error.errorCode) {
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> {
        val code = (error.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode
        "服务器拒绝了请求" + (code?.let { "（HTTP $it）" } ?: "")
    }
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "连不上视频服务器"
    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "视频文件不存在"
    PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED -> "系统不允许明文 HTTP"
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
    -> "格式不支持或地址返回的不是视频"
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODING_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
    -> "解码失败，可以在「更多」里换成软解再试"
    PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED, PlaybackException.ERROR_CODE_DRM_PROVISIONING_FAILED,
    PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED, PlaybackException.ERROR_CODE_DRM_CONTENT_ERROR,
    PlaybackException.ERROR_CODE_DRM_DISALLOWED_OPERATION, PlaybackException.ERROR_CODE_DRM_SYSTEM_ERROR,
    -> "DRM 授权失败"
    else -> "播放失败（${error.errorCodeName}）"
}

fun copyText(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
}

private enum class DragMode { None, Undecided, Seek, Brightness, Volume }

@OptIn(UnstableApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayerContent(
    container: AppContainer,
    vm: PlayerViewModel,
    route: NavKey,
    settings: PlayerSettings,
    back: () -> Unit,
    open: (NavKey) -> Unit,
    replace: (NavKey) -> Unit,
) {
    val context = LocalContext.current
    val isTv = LocalIsTv.current
    val reduceMotion = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val stats by remember { container.parseStats.stats }.collectAsStateWithLifecycle(emptyMap())
    val config = (container.sources.state.collectAsStateWithLifecycle().value as? ConfigState.Ready)?.config
    val sniffer = remember(config) { Sniffer.from(config) }

    // 站点 `playerType`：0 系统、1 IJK、2 Exo；没写（-1）或没有对应实现时跟随全局设置。
    val siteKernel = remember(config, route) {
        val key = (route as? VodPlayerRoute)?.siteKey ?: return@remember null
        when (config?.sites?.firstOrNull { it.key == key }?.playerType) {
            0 -> PlaybackKernel.System
            1 -> PlaybackKernel.Ijk
            2 -> PlaybackKernel.Exo
            else -> null
        }
    }
    // 「更多」里的内核、解码选项只影响这一部片（设计稿 S10）
    var kernel by rememberSaveable { mutableStateOf(siteKernel?.takeIf { it.available } ?: settings.kernel) }
    var decoder by rememberSaveable { mutableStateOf(settings.decoder) }
    var render by rememberSaveable { mutableStateOf(settings.render) }
    var speed by rememberSaveable { mutableFloatStateOf(settings.speed) }
    var resumeAt by remember { mutableLongStateOf(-1L) }
    var playAfterOpen by remember { mutableStateOf(true) }
    // 「系统」内核 = Media3 平台解码：强制平台解码器、不加载 FFmpeg 扩展渲染器
    val engineOptions = remember(decoder, settings.audioPassthrough, kernel) {
        EngineOptions(
            decoder = if (kernel == PlaybackKernel.System) DecoderMode.Hardware else decoder,
            audioPassthrough = settings.audioPassthrough,
            platformOnly = kernel == PlaybackKernel.System,
        )
    }
    val exoEngine = rememberPlayerEngine(container, engineOptions)
    val fsEngine = rememberFsPlayerEngine(container, engineOptions)
    val player: KernelPlayer = if (kernel == PlaybackKernel.FsPlayer) fsEngine else exoEngine.kernel
    val pb = rememberPlaybackState(player)
    // 画面截图（设计稿 S10 的相机按钮）
    val capture = remember { PlayerCapture() }
    LaunchedEffect(player, settings.subtitleDelayMs) { player.setSubtitleDelayMs(settings.subtitleDelayMs) }

    // 播放中切内核：记住当前位置，停掉旧内核，新内核从这一秒接着播
    fun switchKernel(target: PlaybackKernel) {
        if (target == kernel || !target.available) return
        val position = player.currentPosition
        playAfterOpen = player.isPlaying
        player.pause()
        player.stop()
        resumeAt = position.coerceAtLeast(0)
        kernel = target
        scope.launch { container.playerSettings.setKernel(target) }
    }

    // 进度条拖动预览缩略图（S10）：小型内存缓存，取不到时界面退回文字
    val thumbnailLoader = remember { ThumbnailLoader() }
    DisposableEffect(thumbnailLoader) { onDispose { thumbnailLoader.release() } }

    val media = (ui.phase as? PlayerPhase.Ready)?.media
    var lastMedia by remember { mutableStateOf<PlayableMedia?>(null) }
    LaunchedEffect(player, media) {
        val m = media ?: return@LaunchedEffect
        lastMedia = m
        AppLog.i("Player", "打开 ${m.url}（${kernel.label}）")
        if (resumeAt >= 0) {
            player.open(m.copy(startPositionMs = resumeAt))
            resumeAt = -1
        } else {
            player.open(m, keepPosition = m.startPositionMs < 0)
        }
        if (!playAfterOpen) player.pause()
        playAfterOpen = true
    }
    LaunchedEffect(media == null) { if (media == null) player.stop() }

    // 视频标签：目录先亮缓存再后台更新；实际参数来自播放内核，片名和地址用配置里的正则补来源 / 片源 / 语言
    val tagState by remember { container.videoTags.state }.collectAsStateWithLifecycle()
    LaunchedEffect(settings.videoTags.configUrl) { container.videoTags.ensureLoaded(settings.videoTags.configUrl) }
    val tagTexts = remember(ui.title, ui.subtitle, ui.episodeName, media?.url) {
        VideoTagEngine.matchTexts(ui.title, ui.subtitle, ui.episodeName, media?.url)
    }
    val tagFacts = MediaFacts(
        width = maxOf(pb.videoFormat?.width ?: 0, pb.videoSize.width),
        height = maxOf(pb.videoFormat?.height ?: 0, pb.videoSize.height),
        videoMime = pb.videoFormat?.sampleMimeType,
        audioMime = pb.audioFormat?.sampleMimeType,
        colorTransfer = pb.videoFormat?.colorInfo?.colorTransfer ?: 0,
        frameRate = pb.videoFormat?.frameRate ?: 0f,
        audioChannels = pb.audioFormat?.channelCount ?: 0,
        hardwareDecode = decoder == DecoderMode.Hardware,
    )
    val videoTags by produceState(emptyList<VideoTag>(), tagState.matcher, tagTexts, tagFacts, settings.videoTags.enabled, settings.videoTags.disabledGroups) {
        val prefs = settings.videoTags
        value = if (!prefs.enabled) emptyList() else withContext(Dispatchers.Default) {
            VideoTagEngine.tags(tagState.catalog, tagState.matcher, tagTexts, tagFacts, prefs.disabledGroups)
        }
    }
    var longPressing by remember { mutableStateOf(false) }
    LaunchedEffect(player, speed, longPressing) { player.setPlaybackSpeed(if (longPressing) settings.longPressSpeed else speed) }

    // ------------------------------------------------------------------ 控制层状态
    var controls by remember { mutableStateOf(true) }
    var poked by remember { mutableLongStateOf(now()) }
    var panel by remember { mutableStateOf<PlayerPanel?>(null) }
    // 同名换源面板（S09）：电视 / 平板右侧面板，手机底部面板
    var changeSource by remember { mutableStateOf(false) }
    // 手机横屏的弹幕输入框（S10）
    var danmakuInput by remember { mutableStateOf(false) }
    var locked by rememberSaveable { mutableStateOf(false) }
    var tvRow by remember { mutableStateOf(false) }
    var seekPreview by remember { mutableStateOf<Long?>(null) }
    var seekCommitAt by remember { mutableLongStateOf(0L) }
    // 拖动进度时的预览帧：手机竖屏、横屏与电视共用（取不到为 null，界面退回文字）
    val seekThumbnail = rememberSeekThumbnail(thumbnailLoader, lastMedia, seekPreview)
    var toast by remember { mutableStateOf<Pair<String, (() -> Unit)?>?>(null) }
    var toastAt by remember { mutableLongStateOf(0L) }
    var sleep by remember { mutableStateOf<Int?>(null) }
    var sleepDeadline by remember { mutableStateOf<Long?>(null) }
    var gestureLevel by remember { mutableStateOf<Pair<Boolean, Float>?>(null) }
    var fullscreen by rememberSaveable { mutableStateOf(settings.autoRotate) }
    var fullscreenByUser by rememberSaveable { mutableStateOf(false) }
    val rootFocus = remember { FocusRequester() }
    val rowFocus = remember { FocusRequester() }
    val pipMode by rememberPipMode()
    val brightness = rememberWindowBrightness()
    val volume = remember { MediaVolume(context) }
    val stepMs = settings.timeStepSec * 1000L

    fun poke() {
        controls = true
        poked = now()
    }

    fun showToast(text: String, undo: (() -> Unit)? = null) {
        toast = text to undo
        toastAt = now()
    }

    fun captureFrame() {
        scope.launch {
            val bitmap = capture.grab()
            if (bitmap == null) {
                showToast("这一帧截不下来，换 TextureView 渲染再试")
            } else {
                val saved = withContext(Dispatchers.IO) { savePlayerCapture(context, bitmap) }
                showToast(if (saved) "已保存到相册 Pictures/myBox" else "保存截图失败")
            }
        }
    }

    fun duration() = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L

    fun saveNow() {
        val m = lastMedia ?: return
        if (m.live) return
        val pos = player.currentPosition
        val dur = duration()
        if (pos > 0) container.appScope.launch { vm.saveProgress(pos, dur) }
    }

    fun togglePlay() {
        if (player.isPlaying) {
            player.pause()
            saveNow()
        } else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.play()
        }
    }

    fun seekBy(delta: Long) {
        val dur = duration()
        player.seekTo(SeekAccel.clamp(player.currentPosition + delta, dur))
        showToast(if (delta >= 0) "快进 ${delta / 1000} 秒" else "快退 ${-delta / 1000} 秒")
    }

    fun playEpisode(index: Int) {
        saveNow()
        panel = null
        vm.playEpisode(index)
    }

    /** 打开同名换源面板（S09）；只对点播路由有效。 */
    fun openChangeSource() {
        if (route !is VodPlayerRoute) return
        poke()
        changeSource = true
    }

    // ------------------------------------------------------------------ 远程遥控、DLNA 渲染端、投屏（设计稿 S17）
    // 把自己登记到应用级的 PlaybackBridge：手机遥控、其它应用 DLNA 投过来的控制、投屏面板都从这里拿状态、发命令
    var castSheet by remember { mutableStateOf(false) }
    val bridgeInfo = remember { MutableStateFlow(PlaybackInfo(title = "")) }
    fun playbackInfo(): PlaybackInfo {
        val u = ui
        val m = lastMedia
        val vodRoute = route as? VodPlayerRoute
        val state = player.playbackState
        return PlaybackInfo(
            title = u.title, episodeName = u.episodeName.takeIf { u.isVod && it.isNotBlank() }, siteName = u.siteName.ifBlank { null }, pic = u.pic,
            positionMs = player.currentPosition.coerceAtLeast(0), durationMs = duration(), playing = player.isPlaying,
            buffering = state == Player.STATE_BUFFERING, ended = state == Player.STATE_ENDED, ready = u.phase is PlayerPhase.Ready,
            siteKey = vodRoute?.siteKey, vodId = vodRoute?.vodId, flag = u.lineFlag.ifBlank { null },
            episodeIndex = u.episodeIndex, episodeCount = u.episodes.size,
            url = m?.url, headers = m?.headers.orEmpty(),
            sourceUrl = (route as? UrlPlayerRoute)?.urls?.getOrNull(u.urlIndex),
            subtitles = m?.subtitles?.map { it.uri }.orEmpty(), live = m?.live == true,
        )
    }
    val seekRelative: (Long) -> Unit = { seekBy(it) }
    LaunchedEffect(player) {
        while (true) {
            bridgeInfo.value = playbackInfo()
            delay(500)
        }
    }
    DisposableEffect(player) {
        bridgeInfo.value = playbackInfo()
        val control = object : PlaybackControl {
            override fun play() {
                if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                player.play()
                poke()
            }

            override fun pause() {
                player.pause()
                saveNow()
                poke()
            }

            override fun stop() {
                saveNow()
                back()
            }

            override fun seekTo(positionMs: Long) {
                player.seekTo(SeekAccel.clamp(positionMs, duration()))
                poke()
            }

            override fun seekBy(deltaMs: Long) {
                seekRelative(deltaMs)
                poke()
            }

            override fun next(): Boolean {
                if (!ui.hasNext) return false
                playEpisode(ui.episodeIndex + 1)
                return true
            }

            override fun previous(): Boolean {
                if (!ui.hasPrevious) return false
                playEpisode(ui.episodeIndex - 1)
                return true
            }

            override fun showPanel(which: PlaybackPanel): Boolean {
                poke()
                when (which) {
                    PlaybackPanel.Episodes -> if (ui.isVod) panel = PlayerPanel.Episodes else return false
                    PlaybackPanel.Sources -> when {
                        // 点播走 S09 同名换源面板；直链播放没有可换的源，退回线路面板
                        route is VodPlayerRoute -> changeSource = true
                        ui.lines.size > 1 || ui.parseReason != null -> panel = PlayerPanel.Lines
                        else -> return false
                    }
                    PlaybackPanel.Subtitles -> panel = PlayerPanel.Subtitle
                }
                return true
            }
        }
        val session = container.remote.bridge.attach(control, bridgeInfo)
        onDispose {
            runCatching { bridgeInfo.value = playbackInfo() }
            container.remote.bridge.detach(session)
        }
    }
    // DLNA 投出去以后的迷你控制条；在控制页点了「停止投放」回来时接着电视上的进度播
    val dlnaCast by container.remote.cast.dlna.collectAsStateWithLifecycle()
    LaunchedEffect(media) {
        if (media == null) return@LaunchedEffect
        delay(300)
        container.remote.cast.takeHandback(playbackInfo().fullTitle)?.let { pos ->
            player.seekTo(pos)
            player.play()
        }
    }
    fun stopCasting() {
        scope.launch {
            val pos = container.remote.cast.dlnaStop()
            container.remote.cast.takeHandback(playbackInfo().fullTitle)
            if (pos != null) player.seekTo(pos)
            player.play()
        }
    }
    fun castToast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(controls, poked, pb.isPlaying, panel, tvRow, seekPreview) {
        if (controls && pb.isPlaying && panel == null && seekPreview == null) {
            delay(if (isTv) 4_000 else 3_000)
            controls = false
            tvRow = false
        }
    }
    LaunchedEffect(toastAt) {
        if (toast != null) {
            delay(if (toast?.second != null) 5_000 else 1_500)
            toast = null
        }
    }
    LaunchedEffect(seekCommitAt) {
        if (seekCommitAt <= 0) return@LaunchedEffect
        delay((seekCommitAt - now()).coerceAtLeast(0))
        seekPreview?.let { player.seekTo(it) }
        seekPreview = null
        seekCommitAt = 0
    }
    // 焦点：没有面板时回到根（电视遥控器的按键都从这里分发）
    LaunchedEffect(panel, tvRow) {
        if (panel == null && !tvRow) runCatching { rootFocus.requestFocus() }
        if (panel == null && tvRow) runCatching { rowFocus.requestFocus() }
    }

    // ------------------------------------------------------------------ 播放器事件
    val currentSettings by rememberUpdatedState(settings)
    val currentUi by rememberUpdatedState(ui)
    val currentSleep by rememberUpdatedState(sleep)
    DisposableEffect(player) {
        val listener = object : KernelListener {
            override fun onError(message: String, behindLiveWindow: Boolean) {
                if (behindLiveWindow) {
                    player.seekToDefaultPosition()
                    player.prepare()
                    return
                }
                saveNow()
                AppLog.e("Player", "播放出错：${lastMedia?.url.orEmpty()} $message")
                vm.onError(message, player.currentPosition)
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state != Player.STATE_ENDED) return
                if (currentSleep == 0) {
                    sleep = null
                    showToast("定时关闭：本集已结束")
                    return
                }
                if (currentSettings.autoNext && currentUi.hasNext) vm.onEnded() else {
                    container.appScope.launch { vm.saveProgress(0, 0, finishedEpisode = true) }
                    poke()
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying && player.playbackState == Player.STATE_READY) saveNow()
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            val m = lastMedia
            val pos = player.currentPosition
            val dur = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
            if (m != null && !m.live && pos > 0) container.appScope.launch { vm.saveProgress(pos, dur) }
        }
    }
    // 每 5 秒记一次进度
    LaunchedEffect(player) {
        while (true) {
            delay(5_000)
            if (player.isPlaying) saveNow()
        }
    }

    // 连续卡顿检测（S09）：缓冲中且播放位置一直不动满 15 秒，当作这条线路播不了，走换源提示
    LaunchedEffect(player, media) {
        var lastPos = -1L
        var stalledSince = 0L
        var reported = false
        while (true) {
            delay(1_000)
            if (media == null) {
                lastPos = -1L
                stalledSince = 0L
                reported = false
                continue
            }
            val pos = player.currentPosition
            if (!player.playWhenReady || player.playbackState != Player.STATE_BUFFERING || pos != lastPos) {
                lastPos = pos
                stalledSince = 0L
                reported = false
                continue
            }
            if (stalledSince == 0L) stalledSince = now()
            if (!reported && now() - stalledSince >= 15_000 && currentUi.phase is PlayerPhase.Ready) {
                reported = true
                AppLog.e("Player", "连续卡顿超过 15 秒：$pos")
                vm.onError("连续卡顿超过 15 秒，这条线路可能已经断了", pos)
            }
        }
    }

    // 片尾前 2 分钟预解析下一集（S11）；每集只触发一次
    var prefetchedEpisode by remember(ui.episodeIndex, ui.lineFlag) { mutableStateOf(false) }
    LaunchedEffect(pb.position, pb.duration, ui.hasNext, ui.episodeIndex, ui.lineFlag) {
        if (prefetchedEpisode || !ui.hasNext || pb.duration <= 0) return@LaunchedEffect
        if (pb.duration - pb.position <= 120_000) {
            prefetchedEpisode = true
            vm.prefetchNextEpisode()
        }
    }

    // ------------------------------------------------------------------ 片头片尾、自动连播
    val plan = SkipLogic.plan(ui.siteSkips, ui.userSkips, pb.duration)
    var undone by remember(ui.episodeIndex, ui.lineFlag) { mutableStateOf(setOf<Long>()) }
    var autoNextLeft by remember(ui.episodeIndex) { mutableIntStateOf(-1) }
    var autoNextDismissed by remember(ui.episodeIndex) { mutableStateOf(false) }
    LaunchedEffect(plan, settings.autoSkip, undone, media) {
        if (media == null) return@LaunchedEffect
        while (true) {
            delay(500)
            if (!player.isPlaying) continue
            val pos = player.currentPosition
            if (settings.autoSkip) {
                val target = SkipLogic.skipTarget(plan, pos)
                if (target != null && target !in undone) {
                    val from = pos
                    player.seekTo(target)
                    val what = if (plan.opening != null && target == plan.opening.last + 1) "片头" else "广告段"
                    showToast("已跳过$what ${formatTime(target)}") {
                        undone = undone + target
                        player.seekTo(from)
                    }
                }
            }
            if (settings.autoNext && ui.hasNext && !autoNextDismissed && autoNextLeft < 0 && SkipLogic.inEnding(plan, pos, duration())) {
                autoNextLeft = 10
            }
        }
    }
    LaunchedEffect(autoNextLeft >= 0) {
        if (autoNextLeft < 0) return@LaunchedEffect
        while (autoNextLeft > 0) {
            delay(1_000)
            if (player.isPlaying) autoNextLeft -= 1
        }
        autoNextLeft = -1
        if (currentUi.hasNext) playEpisode(currentUi.episodeIndex + 1)
    }

    SleepTimerEffect(sleepDeadline) {
        if (sleepDeadline != null) {
            player.pause()
            sleep = null
            sleepDeadline = null
            showToast("定时关闭：已暂停")
        }
    }

    // ------------------------------------------------------------------ 系统
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val phone = !isTv && minOf(maxWidth, maxHeight) < 600.dp
        val tabletop = rememberTabletopPosture()
        val portraitLayout = phone && maxHeight > maxWidth && !fullscreen && !pipMode
        val videoPortrait = pb.videoSize.width in 1 until pb.videoSize.height
        OrientationLock(if (!phone) null else if (fullscreen) (if (videoPortrait) null else true) else false)
        ImmersiveMode(!portraitLayout)
        KeepScreenOn(pb.isPlaying || pb.buffering)
        MediaSessionEffect(
            player,
            meta = PlaybackMeta(ui.title, ui.episodeName.takeIf { ui.isVod && it.isNotBlank() }, ui.pic),
            backgroundListen = settings.backgroundListen,
        )
        BackgroundListenEffect(player, settings.backgroundListen)
        // 系统媒体通知需要 Android 13 的通知权限；起播时问一次，拒绝也不影响播放
        val notifyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
        LaunchedEffect(media != null) {
            if (media != null && Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        PipController(player, settings.pip && !settings.backgroundListen && media != null, { pb.aspect }, stepMs)

        // 返回：每次只关最上面一层（面板 › 锁 › 控制层 › 全屏 › 页面）
        var backProgress by remember { mutableFloatStateOf(0f) }
        PredictiveBackHandler(enabled = panel != null) { events ->
            try {
                events.collect { backProgress = it.progress }
                panel = null
            } catch (e: CancellationException) {
                throw e
            } finally {
                backProgress = 0f
            }
        }
        BackHandler(enabled = panel == null && (locked || (isTv && controls && media != null) || tvRow)) {
            when {
                locked -> poke()
                else -> {
                    controls = false
                    tvRow = false
                }
            }
        }
        BackHandler(enabled = panel == null && !locked && phone && fullscreen && fullscreenByUser && !(isTv && controls)) {
            fullscreen = false
            fullscreenByUser = false
        }

        val localSubtitle = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null) scope.launch {
                val loaded = withContext(Dispatchers.IO) {
                    runCatching {
                        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                            if (c.moveToFirst()) c.getString(0) else null
                        } ?: uri.lastPathSegment.orEmpty()
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                        name to bytes
                    }.getOrNull()
                }
                if (loaded != null && loaded.second.isNotEmpty() && loaded.second.size <= 8 * 1024 * 1024) vm.addLocalSubtitle(loaded.second, loaded.first)
                else Toast.makeText(context, "读不了这个字幕文件", Toast.LENGTH_SHORT).show()
            }
        }
        fun openLocalSubtitle() {
            try {
                localSubtitle.launch(arrayOf("*/*"))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, "这台设备没有文件选择器", Toast.LENGTH_SHORT).show()
            }
        }

        fun openExternal(p: ExternalPlayer?) {
            val m = lastMedia ?: return
            player.pause()
            saveNow()
            if (!ExternalPlayers.open(context, p, m.url, m.headers, m.title)) Toast.makeText(context, "没有找到能播放的应用", Toast.LENGTH_SHORT).show()
        }

        // ------------------------------------------------------------------ 遥控器
        val keyHandler: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = handler@{ event ->
            val native = event.nativeKeyEvent
            val down = event.type == KeyEventType.KeyDown
            val up = event.type == KeyEventType.KeyUp
            val code = native.keyCode
            if (panel != null) {
                if (code == AndroidKeyEvent.KEYCODE_MENU && up) panel = null
                return@handler code == AndroidKeyEvent.KEYCODE_MENU
            }
            if (media == null) return@handler false
            if (locked) {
                if (down) poke()
                return@handler code != AndroidKeyEvent.KEYCODE_BACK
            }
            if (tvRow) {
                if (code == AndroidKeyEvent.KEYCODE_DPAD_UP) {
                    if (down) {
                        tvRow = false
                        poke()
                    }
                    return@handler true
                }
                if (code == AndroidKeyEvent.KEYCODE_MENU) {
                    if (up) panel = PlayerPanel.More
                    return@handler true
                }
                if (down) poke()
                return@handler false
            }
            when (code) {
                AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT, AndroidKeyEvent.KEYCODE_MEDIA_REWIND, AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    if (pb.isLive) return@handler false
                    if (down) {
                        val dir = if (code == AndroidKeyEvent.KEYCODE_DPAD_LEFT || code == AndroidKeyEvent.KEYCODE_MEDIA_REWIND) -1 else 1
                        val base = seekPreview ?: player.currentPosition
                        seekPreview = SeekAccel.clamp(base + dir * SeekAccel.stepMs(stepMs, native.repeatCount), duration())
                        seekCommitAt = 0
                        poke()
                    } else if (up) {
                        seekCommitAt = now() + 1_000
                    }
                    true
                }
                AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (up) {
                        seekPreview?.let { player.seekTo(it); seekPreview = null; seekCommitAt = 0 }
                        if (ConfirmKey.toggles(controls, player.isPlaying)) togglePlay()
                        poke()
                    }
                    true
                }
                AndroidKeyEvent.KEYCODE_SPACE, AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    if (up) {
                        seekPreview?.let { player.seekTo(it); seekPreview = null; seekCommitAt = 0 }
                        togglePlay()
                        poke()
                    }
                    true
                }
                AndroidKeyEvent.KEYCODE_MEDIA_PLAY -> { if (up) player.play(); true }
                AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> { if (up) player.pause(); true }
                AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                    if (up) panel = PlayerPanel.Lines
                    true
                }
                AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (up) {
                        if (controls) {
                            tvRow = true
                            poke()
                        } else {
                            panel = if (ui.isVod) PlayerPanel.Episodes else PlayerPanel.Quality
                        }
                    }
                    true
                }
                AndroidKeyEvent.KEYCODE_MENU, AndroidKeyEvent.KEYCODE_SETTINGS -> {
                    if (up) panel = PlayerPanel.More
                    true
                }
                AndroidKeyEvent.KEYCODE_CHANNEL_UP, AndroidKeyEvent.KEYCODE_PAGE_UP, AndroidKeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                    if (up && ui.hasPrevious) playEpisode(ui.episodeIndex - 1)
                    true
                }
                AndroidKeyEvent.KEYCODE_CHANNEL_DOWN, AndroidKeyEvent.KEYCODE_PAGE_DOWN, AndroidKeyEvent.KEYCODE_MEDIA_NEXT -> {
                    if (up && ui.hasNext) playEpisode(ui.episodeIndex + 1)
                    true
                }
                else -> false
            }
        }

        // ------------------------------------------------------------------ 画面 + 手势
        val danmakuPrefs = settings.danmaku
        val subtitleScale = settings.subtitleSize / 100f
        val density = LocalDensity.current
        val video: @Composable (Modifier, Boolean) -> Unit = { modifier, interactive ->
            Box(modifier.background(Color.Black)) {
                PlayerSurface(player, if (kernel == PlaybackKernel.FsPlayer) fsEngine else null, settings.aspect, render, subtitleScale, capture = capture)
                // 画中画、解析中和出错时不画弹幕（出错时画面停在最后一帧，弹幕也会定在那里）
                if (!pipMode && ui.phase is PlayerPhase.Ready) {
                    DanmakuOverlay(
                        ui.danmaku.items, position = { player.currentPosition }, playing = pb.isPlaying, prefs = danmakuPrefs,
                        topPaddingPx = with(density) { 8.dp.toPx() },
                    )
                }
                if (pb.buffering && media != null) LoadingIndicator(Modifier.align(Alignment.Center).size(56.dp), color = MaterialTheme.colorScheme.primary)
                // 设置 › 问题反馈 › 播放器调试信息（设计稿 S23）
                if (!pipMode) player.exoPlayer?.let { PlayerDebugOverlay(container, it, Modifier.align(Alignment.TopStart)) }
                if (interactive && !isTv) {
                    GestureLayer(
                        locked = locked,
                        onTap = { if (controls && !locked) { controls = false } else poke() },
                        onDoubleTap = { x, w ->
                            when {
                                x < w * 0.3f -> seekBy(-stepMs)
                                x > w * 0.7f -> seekBy(stepMs)
                                else -> togglePlay()
                            }
                        },
                        onLongPress = { if (player.isPlaying) longPressing = true },
                        onRelease = { longPressing = false },
                        onDragStart = { mode ->
                            when (mode) {
                                DragMode.Seek -> player.currentPosition.toFloat()
                                DragMode.Brightness -> brightness.value
                                DragMode.Volume -> volume.value
                                else -> 0f
                            }
                        },
                        onDrag = { mode, start, fraction ->
                            when (mode) {
                                DragMode.Seek -> if (duration() > 0) seekPreview = SeekAccel.clamp((start + fraction * 120_000f).toLong(), duration())
                                DragMode.Brightness -> { val v = (start - fraction).coerceIn(0f, 1f); brightness.value = v; gestureLevel = true to v }
                                DragMode.Volume -> { val v = (start - fraction).coerceIn(0f, 1f); volume.value = v; gestureLevel = false to v }
                                else -> Unit
                            }
                        },
                        onDragEnd = { mode ->
                            if (mode == DragMode.Seek) {
                                seekPreview?.let { player.seekTo(it) }
                                seekPreview = null
                            }
                            gestureLevel = null
                        },
                    )
                }
                // 手势与临时提示
                gestureLevel?.let { (isBrightness, v) ->
                    LevelIndicator(if (isBrightness) Icons.Rounded.BrightnessMedium else Icons.AutoMirrored.Rounded.VolumeUp, v, Modifier.align(Alignment.TopCenter).padding(top = 48.dp))
                }
                seekPreview?.let { target ->
                    SeekPreview(
                        target, pb.duration, target - pb.position,
                        seekThumbnail, Modifier.align(Alignment.Center),
                    )
                }
                if (longPressing) Pill("长按 ${formatSpeed(settings.longPressSpeed)} 快进中", Modifier.align(Alignment.TopCenter).padding(top = 56.dp), icon = Icons.Rounded.FastForward)
            }
        }

        val sourceLine = listOf(ui.siteName, ui.lineFlag).filter(String::isNotBlank).joinToString(" / ")
        val panelSubtitle = listOf(ui.title, ui.episodeName.takeIf { ui.episodes.size > 1 }).filterNotNull().filter(String::isNotBlank).joinToString("，")
        val skipInfo = when {
            ui.userSkips.openingEndMs > 0 || ui.userSkips.endingLengthMs > 0 ->
                "你为这部剧设的：" + listOfNotNull(
                    ui.userSkips.openingEndMs.takeIf { it > 0 }?.let { "片头到 ${formatTime(it)}" },
                    ui.userSkips.endingLengthMs.takeIf { it > 0 }?.let { "片尾最后 ${formatTime(it)}" },
                ).joinToString("，")
            plan.opening != null || plan.endingStartMs != null ->
                "站点提供：" + listOfNotNull(
                    plan.opening?.let { "片头 ${formatTime(it.first)}–${formatTime(it.last + 1)}" },
                    plan.endingStartMs?.let { if (pb.duration > 0) "片尾最后 ${formatTime(pb.duration - it)}" else "片尾从 ${formatTime(it)}" },
                ).joinToString("，")
            else -> "这部剧没有片头片尾信息，可以用下面的按钮自己设"
        }

        val panelContent: @Composable androidx.compose.foundation.layout.ColumnScope.(PlayerPanel) -> Unit = { p ->
            when (p) {
                PlayerPanel.Episodes -> EpisodesContent(
                    lines = ui.lines, lineFlag = ui.lineFlag, episodes = ui.episodes, current = ui.episodeIndex,
                    onEpisode = ::playEpisode, onLine = { saveNow(); vm.switchLine(it) },
                    skipInfo = skipInfo, autoSkip = settings.autoSkip,
                    onAutoSkip = { v -> scope.launch { container.playerSettings.setAutoSkip(v) } },
                    autoNext = settings.autoNext, onAutoNext = { v -> scope.launch { container.playerSettings.setAutoNext(v) } },
                    onSetOpening = { vm.setOpeningEnd(player.currentPosition); showToast("片头结束设为 ${formatTime(player.currentPosition)}") },
                    onSetEnding = { vm.setEndingStart(player.currentPosition, duration()); showToast("片尾开始设为 ${formatTime(player.currentPosition)}") },
                    onClearSkips = { vm.clearSkips() },
                )
                PlayerPanel.Lines -> LinesContent(
                    lines = ui.lines, lineFlag = ui.lineFlag, onLine = { saveNow(); panel = null; vm.switchLine(it) },
                    urlIndex = ui.urlIndex, urlCount = ui.urlCount, onUrl = null,
                    parseReason = ui.parseReason, parses = ui.parses, chosenParse = ui.chosenParse, stats = stats,
                    onParse = { saveNow(); panel = null; vm.chooseParse(it) },
                )
                PlayerPanel.Quality -> QualityContent(
                    qualities = ui.qualities, qualityIndex = ui.qualityIndex, onQuality = { vm.selectQuality(it) },
                    speed = speed, onSpeed = { speed = it }, longPressSpeed = settings.longPressSpeed,
                    onLongPressSpeed = { v -> scope.launch { container.playerSettings.setLongPressSpeed(v) } },
                    aspect = settings.aspect, onAspect = { a -> scope.launch { container.playerSettings.setAspect(a) } },
                )
                PlayerPanel.Subtitle -> SubtitleContent(
                    tracks = pb.tracks, selection = pb.trackSelection, player = player, onLocalFile = ::openLocalSubtitle,
                    sizePercent = settings.subtitleSize, onSize = { v -> scope.launch { container.playerSettings.setSubtitleSize(v) } },
                    delayMs = settings.subtitleDelayMs, onDelay = { v -> scope.launch { container.playerSettings.setSubtitleDelay(v) } },
                    searchState = ui.subtitleSearch, onSearch = vm::searchSubtitles, onChooseSubtitle = vm::chooseSubtitle,
                    onCloseSearch = vm::closeSubtitleSearch,
                )
                PlayerPanel.Danmaku -> DanmakuContent(
                    state = ui.danmaku, prefs = settings.danmaku,
                    onPrefs = { t -> scope.launch { container.playerSettings.setDanmaku(t) } },
                    onSearch = vm::searchDanmaku, onChoose = vm::chooseDanmaku,
                    onSend = { vm.sendDanmaku(it, player.currentPosition) },
                )
                PlayerPanel.Info -> MediaInfoContent(
                    tracks = pb.tracks, videoFormat = pb.videoFormat, audioFormat = pb.audioFormat, videoSize = pb.videoSize,
                )
                PlayerPanel.More -> MoreContent(
                    kernel = kernel, onKernel = ::switchKernel,
                    decoder = decoder, onDecoder = { if (it != decoder) { resumeAt = player.currentPosition; decoder = it } },
                    render = render, onRender = { render = it },
                    timeStepSec = settings.timeStepSec, onTimeStep = { v -> scope.launch { container.playerSettings.setTimeStep(v) } },
                    passthrough = settings.audioPassthrough,
                    onPassthrough = { v -> resumeAt = player.currentPosition; scope.launch { container.playerSettings.setAudioPassthrough(v) } },
                    sleep = sleep,
                    onSleep = { v ->
                        sleep = v
                        sleepDeadline = if (v != null && v > 0) now() + v * 60_000L else null
                        showToast(if (v == null) "已关闭定时" else if (v == 0) "本集结束后暂停" else "$v 分钟后暂停")
                    },
                    externalPlayers = remember { ExternalPlayers.installed(context) }, onExternal = ::openExternal,
                )
                PlayerPanel.Cast -> CastPanelContent(
                    container, bridgeInfo,
                    onCasted = { message, next ->
                        panel = null
                        castToast(message)
                        next?.let(open)
                    },
                    onExternal = { p -> panel = null; openExternal(p) },
                )
            }
        }
        val panelTitle = { p: PlayerPanel ->
            when (p) {
                PlayerPanel.Episodes -> "选集"
                PlayerPanel.Lines -> "线路与解析"
                PlayerPanel.Quality -> "画质、倍速与画面"
                PlayerPanel.Subtitle -> "字幕、音轨与画面"
                PlayerPanel.Danmaku -> "弹幕"
                PlayerPanel.Info -> "播放信息"
                PlayerPanel.More -> "更多"
                PlayerPanel.Cast -> "投屏"
            }
        }
        val hasLines = ui.lines.size > 1 || ui.parseReason != null
        val functions: List<Triple<String, androidx.compose.ui.graphics.vector.ImageVector?, () -> Unit>> = buildList {
            if (ui.isVod) add(Triple("选集", Icons.AutoMirrored.Rounded.PlaylistPlay, { panel = PlayerPanel.Episodes }))
            if (hasLines) add(Triple("线路", Icons.Rounded.Route, { panel = PlayerPanel.Lines }))
            if (isTv && ui.qualities.size > 1) add(Triple("画质", Icons.Rounded.Hd, { panel = PlayerPanel.Quality }))
            // 设计稿 S10：功能按钮上直接显示当前值（字幕选中的语言、音轨）
            val textLabel = currentTrackLabel(pb.tracks, C.TRACK_TYPE_TEXT, "字幕")
            add(Triple(textLabel, Icons.Rounded.Subtitles, { panel = PlayerPanel.Subtitle }))
            if (isTv && pb.tracks.trackCount(C.TRACK_TYPE_AUDIO) > 1) {
                add(Triple(currentTrackLabel(pb.tracks, C.TRACK_TYPE_AUDIO, "音轨"), Icons.AutoMirrored.Rounded.VolumeUp, { panel = PlayerPanel.Subtitle }))
            }
            add(Triple("弹幕", Icons.Rounded.Textsms, { panel = PlayerPanel.Danmaku }))
            add(Triple(formatSpeed(speed), if (isTv) Icons.Rounded.Speed else null, { panel = PlayerPanel.Quality }))
            if (route is VodPlayerRoute) add(Triple("换源", Icons.Rounded.SwapHoriz, { openChangeSource() }))
            if (isTv && media != null) add(Triple("投屏", Icons.Rounded.Cast, { panel = PlayerPanel.Cast }))
            if (isTv) add(Triple("信息", Icons.Rounded.Info, { panel = PlayerPanel.Info }))
            if (isTv) add(Triple("更多", Icons.Rounded.MoreHoriz, { panel = PlayerPanel.More }))
        }

        // 失败页的下一步（按最可能成功排序）
        val failureActions = buildList {
            if (route is VodPlayerRoute) {
                // 设计稿 S11：「换源」写出哪个站点有这一部、画质和集数（用换源缓存，不发新请求）
                val cached = container.changeSource.cached(ui.title, TitleMatcher.yearOf(vm.currentDetail()?.vodYear))
                val pick = cached?.let {
                    CandidateOrder.recommended(CandidateOrder.sort(it.candidates.filter { c -> !c.isCurrent }, CandidateSort.Fastest), ui.episodes.size)
                }
                val detail = if (pick != null) {
                    val quality = when (pick.quality) {
                        4 -> "4K"; 3 -> "1080P"; 2 -> "720P"; 1 -> "标清"; else -> ""
                    }
                    val extra = listOfNotNull(quality.takeIf(String::isNotBlank), "${pick.episodes} 集".takeIf { pick.episodes > 0 }).joinToString("，")
                    "${pick.site.name}有这一部" + if (extra.isNotBlank()) "，$extra" else ""
                } else {
                    "在其它站点搜「${ui.title}」"
                }
                add(FailureAction(FailureIcons.Source, "换源", detail, primary = true) { openChangeSource() })
            }
            val other = ui.lines.firstOrNull { it.flag != ui.lineFlag }
            if (other != null) add(FailureAction(FailureIcons.Line, "换到「${other.flag}」线路", "同站点，${other.episodes.size} 集") { vm.switchLine(other.flag) })
            ui.pageUrl?.let { url ->
                add(FailureAction(FailureIcons.Browser, "用浏览器打开播放页", "在网页里手动播放") {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        .onFailure { Toast.makeText(context, "没有可用的浏览器", Toast.LENGTH_SHORT).show() }
                })
            }
            if (lastMedia != null) add(FailureAction(FailureIcons.External, "用其它播放器打开", "MX Player、Kodi、VLC、Reex") { openExternal(ExternalPlayer.of(settings.externalPlayer)) })
        }

        val overlayPhase: @Composable (Modifier) -> Unit = { m ->
            when (val p = ui.phase) {
                is PlayerPhase.Loading -> Box(m, contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        LoadingIndicator(Modifier.size(64.dp), color = MaterialTheme.colorScheme.primary)
                        Text(p.label, color = OnVideoDim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
                    }
                }
                is PlayerPhase.Resolving -> ParseProgressView(
                    p.steps, p.current, sniffing = false, onCancel = back, onSkip = vm::skipStep,
                    onSwitchLine = if (hasLines) ({ panel = PlayerPanel.Lines }) else null,
                    onSwitchSource = if (route is VodPlayerRoute) ({ openChangeSource() }) else null,
                    modifier = m.background(Color.Black),
                )
                is PlayerPhase.NeedsSniff -> ParseProgressView(
                    p.steps, p.steps.lastIndex, sniffing = true, onCancel = back, onSkip = vm::skipStep,
                    onSwitchLine = if (hasLines) ({ panel = PlayerPanel.Lines }) else null,
                    onSwitchSource = if (route is VodPlayerRoute) ({ openChangeSource() }) else null,
                    modifier = m.background(Color.Black),
                    sniffer = { sm ->
                        WebSniffer(
                            p.pages, p.pageIndex, p.concurrent, sniffer, p.siteClick,
                            onHit = vm::onSniffed, onPageFailed = vm::onSniffPageFailed, modifier = sm,
                        )
                    },
                )
                is PlayerPhase.Torrent -> TorrentChooserView(
                    p.t, onSelect = vm::selectTorrentFile, onPlay = vm::playTorrentSelection,
                    onCopyLink = { copyText(context, "种子链接", p.t.link) }, onCancel = back,
                    modifier = m.background(Color.Black),
                )
                is PlayerPhase.Failed -> PlaybackFailedView(
                    p, failureActions, onRetry = vm::retry,
                    onCopyDiagnostics = { copyText(context, "myBox 播放诊断", p.diagnostics) }, onBack = back, modifier = m,
                )
                is PlayerPhase.Ready -> Unit
            }
        }

        val rootModifier = Modifier
            .fillMaxSize()
            .focusRequester(rootFocus)
            .onPreviewKeyEvent(keyHandler)
            .focusable()

        if (pipMode) {
            video(Modifier.fillMaxSize(), false)
            return@BoxWithConstraints
        }

        if (castSheet) {
            GlassBottomSheet(onDismissRequest = { castSheet = false }) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
                    CastPanelContent(
                        container, bridgeInfo,
                        onCasted = { message, next ->
                            castSheet = false
                            castToast(message)
                            next?.let(open)
                        },
                        onExternal = { p -> castSheet = false; openExternal(p) },
                    )
                }
            }
        }
        // 手机横屏的弹幕输入框（S10）：输入后立即发一条，界面给出结果说明
        if (danmakuInput) {
            DanmakuInputDialog(
                onDismiss = { danmakuInput = false },
                onSend = { text -> vm.sendDanmaku(text, player.currentPosition); danmakuInput = false },
            )
        }
        // 同名换源（S09）：电视 / 平板右侧面板，手机底部面板
        val changeRoute = route as? VodPlayerRoute
        if (changeSource && changeRoute != null) {
            val d = vm.currentDetail()
            ChangeSourceSheet(
                container, name = ui.title, year = TitleMatcher.yearOf(d?.vodYear),
                siteKey = changeRoute.siteKey, vodId = changeRoute.vodId, current = d,
                // 设计稿 S09：从播放器打开时推荐项要写出「从第 X 集 18:42 接着播」
                record = VodRecord(
                    sourceKey = changeRoute.siteKey, vodId = changeRoute.vodId, updateTime = System.currentTimeMillis(),
                    siteName = ui.siteName, vodName = ui.title, vodPic = ui.pic,
                    flag = ui.lineFlag, episodeIndex = ui.episodeIndex, episodeName = ui.episodeName,
                    positionMs = player.currentPosition, durationMs = player.duration.takeIf { it > 0 } ?: 0,
                ),
                onPlay = { cand ->
                    changeSource = false
                    val ep = ui.episodeIndex
                    val idx = if (cand.episodes > 0) ep.coerceAtMost(cand.episodes - 1) else ep
                    val flag = cand.detail?.lines?.firstOrNull()?.flag.orEmpty()
                    replace(
                        VodPlayerRoute(
                            cand.site.key, cand.item.vodId, cand.item.vodName.ifBlank { ui.title },
                            cand.item.vodPic ?: ui.pic, flag, idx,
                            player.currentPosition.takeIf { it > 0 },
                        ),
                    )
                },
                onDetail = { cand ->
                    changeSource = false
                    // 相近结果先进详情确认；返回还能回到当前播放
                    open(DetailRoute(cand.site.key, cand.item.vodId, cand.item.vodName.ifBlank { ui.title }, cand.item.vodPic ?: ui.pic))
                },
                onDismiss = { changeSource = false },
            )
        }
        val castBar: @Composable (Modifier) -> Unit = { m ->
            dlnaCast?.let { c ->
                CastMiniBar(
                    c, onToggle = { scope.launch { container.remote.cast.dlnaToggle() } }, onStop = ::stopCasting,
                    onExpand = { open(CastControlRoute) }, modifier = m,
                )
            }
        }

        if (portraitLayout) {
            PortraitPlayer(
                modifier = rootModifier,
                ui = ui, pb = pb, video = video, overlayPhase = overlayPhase, controls = controls,
                showBottomProgress = settings.showBottomProgress,
                onBack = back, onToggle = ::togglePlay, onFullscreen = { fullscreen = true; fullscreenByUser = true },
                onSeek = { player.seekTo(it) }, onSeekPreview = { seekPreview = it }, seekPreview = seekPreview,
                seekThumbnail = seekThumbnail,
                markers = plan.markers(pb.duration), panelContent = panelContent, onNext = if (ui.hasNext) ({ playEpisode(ui.episodeIndex + 1) }) else null,
                sourceLine = sourceLine, speed = speed, tags = videoTags,
                tagStyle = settings.videoTags.style, tagSize = settings.videoTags.size,
                onCast = if (media != null) ({ castSheet = true }) else null,
                onPerson = { open(SearchQueryRoute(it)) },
                onOpenItem = { item -> (route as? VodPlayerRoute)?.let { open(DetailRoute(it.siteKey, item.vodId, item.vodName, item.vodPic)) } },
            )
            ui.autoChange?.let { prompt ->
                AutoChangeOverlay(prompt, vm::cancelAutoChange, vm::retryLine, vm::changeNow, Modifier.align(Alignment.Center))
            }
            castBar(Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
            return@BoxWithConstraints
        }

        val wideDock = maxWidth >= 780.dp
        Box(rootModifier) {
            if (tabletop != null && ui.phase is PlayerPhase.Ready) {
                // 桌面姿态：画面在折痕上方，控制条常驻下半屏
                val hingeDp = with(density) { tabletop.hingeTopPx.toDp() }
                Column(Modifier.fillMaxSize()) {
                    video(Modifier.fillMaxWidth().height(hingeDp), true)
                    // 下半屏是常驻的玻璃控制面板（设计稿 S10 折叠屏「控制条常驻下半屏的玻璃面板」）
                    Column(
                        Modifier.fillMaxSize().background(Color(0xFF101114)).navigationBarsPadding().padding(16.dp)
                            .videoGlass(RoundedCornerShape(32.dp), VideoTint.UltraThin).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(ui.title, color = OnVideo, style = PlayerTitleStyle.copy(fontSize = 22.sp, lineHeight = 28.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (ui.subtitle.isNotBlank()) Text(ui.subtitle, color = OnVideoDim, style = MaterialTheme.typography.bodySmall)
                        VideoTagRow(videoTags, settings.videoTags.style, settings.videoTags.size)
                        SeekBar(pb.position.takeIf { seekPreview == null } ?: seekPreview!!, pb.duration, pb.buffered, plan.markers(pb.duration), { seekPreview = it }, { player.seekTo(it) })
                        TimeLine(seekPreview ?: pb.position, pb.duration)
                        CenterControls(
                            pb.isPlaying, ::togglePlay, { seekBy(-stepMs) }, { seekBy(stepMs) },
                            if (ui.hasPrevious) ({ playEpisode(ui.episodeIndex - 1) }) else null, if (ui.hasNext) ({ playEpisode(ui.episodeIndex + 1) }) else null,
                            big = true, modifier = Modifier.align(Alignment.CenterHorizontally),
                        )
                        Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(8.dp)) { functions.forEach { (l, i, a) -> FunctionButton(l, i, a) } }
                    }
                }
            } else {
                video(Modifier.fillMaxSize(), true)
            }

            // 控制层
            val showControls = controls && media != null && tabletop == null
            // 手机：面板是半透明玻璃，打开时控制层先收起，面板后面只留画面（设计稿 S10 面板屏）
            Fading(showControls && !locked && (isTv || panel == null), Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize()) {
                    ControlScrims()
                    PlayerTopBar(
                        title = ui.title, subtitle = ui.subtitle, source = sourceLine, onBack = back,
                        onPip = if (context.supportsPip()) ({ context.findActivity()?.enterPip(pb.aspect, pb.isPlaying) }) else null,
                        onMore = { panel = PlayerPanel.More },
                        onInfo = { panel = PlayerPanel.Info },
                        onCast = { castSheet = true },
                        modifier = Modifier.align(Alignment.TopCenter).then(if (isTv) Modifier.padding(horizontal = 40.dp, vertical = 20.dp) else Modifier.safeDrawingPadding()),
                        clock = if (isTv || fullscreen) SimpleDateFormat("HH:mm", Locale.ROOT).format(Date()) else null,
                    )
                    // 视频标签：顶栏下方、画面左上角；横向可滚，随控制层淡出
                    VideoTagRow(
                        videoTags, settings.videoTags.style, settings.videoTags.size,
                        Modifier.align(Alignment.TopStart).then(
                            if (isTv) Modifier.padding(start = 44.dp, top = 84.dp)
                            else Modifier.safeDrawingPadding().padding(start = 16.dp, top = 68.dp),
                        ),
                    )
                    if (!isTv) {
                        CenterControls(
                            pb.isPlaying, ::togglePlay, { seekBy(-stepMs) }, { seekBy(stepMs) }, null, null,
                            modifier = Modifier.align(Alignment.Center),
                        )
                        // 设计稿 S10：截图与锁定都放在画面侧边的玻璃圆钮上
                        if (!locked) {
                            LockButton(false, { locked = true; poke() }, Modifier.align(Alignment.CenterStart).safeDrawingPadding().padding(start = 20.dp))
                            VideoGlassButton(
                                Icons.Rounded.PhotoCamera, "截图", ::captureFrame,
                                Modifier.align(Alignment.CenterEnd).safeDrawingPadding().padding(end = 20.dp), size = 52.dp,
                            )
                        }
                    }
                    // 手机：底部控制条是一整块 ultrathin 玻璃（设计稿 S10 `.b7-dock`），进度在上、时间与功能在下
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .then(
                                if (isTv) Modifier.padding(horizontal = 48.dp, vertical = 27.dp)
                                else Modifier.safeDrawingPadding().padding(start = 20.dp, end = 20.dp, bottom = 14.dp)
                                    .videoGlass(RoundedCornerShape(30.dp), VideoTint.UltraThin).padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 8.dp),
                            ),
                        verticalArrangement = Arrangement.spacedBy(if (isTv) 6.dp else 2.dp),
                    ) {
                        if (!pb.isLive) {
                            // 设计稿 S10 电视屏：焦点停在进度条上时，上方出现预览缩略图
                            if (isTv && seekPreview != null) {
                                TvSeekPreview(
                                    seekPreview!!, pb.duration,
                                    seekPreview!!.toFloat() / pb.duration.coerceAtLeast(1L).toFloat(),
                                    seekThumbnail,
                                )
                            }
                            if (isTv) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    PlayPauseButton(pb.isPlaying, ::togglePlay, 48.dp)
                                    Spacer(Modifier.width(16.dp))
                                    Text(formatTime(seekPreview ?: pb.position), color = OnVideo, style = MaterialTheme.typography.labelLarge)
                                    SeekBar(
                                        seekPreview ?: pb.position, pb.duration, pb.buffered, plan.markers(pb.duration),
                                        onSeekPreview = { seekPreview = it; poke() }, onSeek = { player.seekTo(it) },
                                        modifier = Modifier.weight(1f).padding(horizontal = 12.dp), focused = !tvRow,
                                    )
                                    Text(formatTime(pb.duration), color = OnVideo, style = MaterialTheme.typography.labelLarge)
                                }
                            } else {
                                SeekBar(
                                    seekPreview ?: pb.position, pb.duration, pb.buffered, plan.markers(pb.duration),
                                    onSeekPreview = { seekPreview = it; poke() }, onSeek = { player.seekTo(it) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (isTv) 8.dp else 4.dp)) {
                            if (!isTv) {
                                IconButton(::togglePlay) { Icon(if (pb.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (pb.isPlaying) "暂停" else "播放", tint = OnVideo) }
                                if (ui.hasNext) IconButton({ playEpisode(ui.episodeIndex + 1) }) { Icon(Icons.Rounded.SkipNext, "下一集", tint = OnVideo) }
                                if (!pb.isLive) DockTime(seekPreview ?: pb.position, pb.duration, Modifier.padding(start = 6.dp, end = 10.dp))
                                if (wideDock) {
                                    DanmakuPill({ danmakuInput = true })
                                } else {
                                    IconButton({ danmakuInput = true }) { Icon(Icons.Rounded.Textsms, "发弹幕", tint = OnVideo) }
                                }
                                Spacer(Modifier.weight(1f))
                            }
                            functions.forEachIndexed { i, (label, icon, action) ->
                                FunctionButton(label, icon, { action(); poke() }, if (i == 0) Modifier.focusRequester(rowFocus) else Modifier)
                            }
                            if (!isTv && phone) {
                                IconButton({ fullscreen = false; fullscreenByUser = false }) { Icon(Icons.Rounded.FullscreenExit, "退出全屏", tint = OnVideo) }
                            }
                        }
                        if (isTv) {
                            KeyHints(
                                listOf("◀ ▶" to "快退快进 ${settings.timeStepSec} 秒，按住加速", "OK" to "暂停", "▼" to "功能行", "▲" to "线路与画质", "菜单" to "更多面板"),
                                Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }
            }
            // 设置开启后，控制条收起时在画面最底部常驻一条细进度线；拖动画面时跟随预览位置。
            if (settings.showBottomProgress && media != null && tabletop == null && panel == null && !pb.isLive && pb.duration > 0) {
                BottomProgress(
                    visible = !controls,
                    positionMs = seekPreview ?: pb.position,
                    durationMs = pb.duration,
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
                )
            }
            // 锁定后只留锁
            if (locked && controls) {
                LockButton(true, { locked = false; poke() }, Modifier.align(Alignment.CenterStart).padding(start = 24.dp))
            }

            toast?.let { (text, undo) ->
                Pill(
                    text, Modifier.align(Alignment.BottomStart).padding(start = 24.dp, bottom = if (controls) 140.dp else 32.dp),
                    action = if (undo != null) "撤销" else null, onAction = undo?.let { u -> { u(); toast = null } },
                )
            }
            if (autoNextLeft >= 0 && ui.hasNext) {
                AutoNextCard(
                    ui.episodes[ui.episodeIndex + 1].name, autoNextLeft,
                    onPlayNow = { autoNextLeft = -1; playEpisode(ui.episodeIndex + 1) },
                    onCancel = { autoNextLeft = -1; autoNextDismissed = true },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(24.dp),
                )
            }

            castBar(Modifier.align(Alignment.TopCenter).padding(top = if (controls && media != null) 64.dp else 8.dp))
            overlayPhase(Modifier.fillMaxSize())
            // 设计稿 S10：面板打开时左上角常驻动态范围角标（关掉面板随顶栏一起收起）
            if (panel != null) {
                videoTags.firstOrNull { it.groupId == "video-tech" }?.let { tag ->
                    Text(
                        tag.label,
                        Modifier.align(Alignment.TopStart).padding(if (isTv) 48.dp else 24.dp)
                            .background(Color.White, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                        color = Color(0xFF111111), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            // 自动换源提示（S09）：3 秒倒计时，不随控制层淡出
            ui.autoChange?.let { prompt ->
                AutoChangeOverlay(prompt, vm::cancelAutoChange, vm::retryLine, vm::changeNow, Modifier.align(Alignment.Center))
            }
            if (ui.phase !is PlayerPhase.Ready && !isTv) {
                VideoGlassButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", back, Modifier.safeDrawingPadding().padding(12.dp))
            }

            // 右侧面板
            AnimatedVisibility(
                panel != null, Modifier.align(Alignment.CenterEnd),
                enter = slideInHorizontally { it },
                // 设计稿 2.7：减少动效时拖动中不动，松手只做 150 ms 淡出
                exit = if (reduceMotion) fadeOut(tween(150)) else slideOutHorizontally { it },
            ) {
                val p = panel ?: PlayerPanel.More
                SidePanel(
                    panelTitle(p), panelSubtitle, onClose = { panel = null },
                    modifier = Modifier.graphicsLayer {
                        if (!reduceMotion) {
                            val progress = backProgress.coerceIn(0f, 1f)
                            // 侧面板朝自己所在的一侧移出 60% 宽度并淡出，拖动中略微缩小
                            translationX = size.width * 0.6f * progress
                            alpha = 1f - progress * 0.85f
                            scaleX = 1f - progress * 0.03f
                            scaleY = 1f - progress * 0.03f
                        }
                    },
                ) { panelContent(p) }
            }
        }
    }
}

/** 触摸手势层（设计稿 S10）：单击显隐控制层、双击暂停 / 两侧快退快进、长按倍速、左右滑拖进度、左半屏亮度、右半屏音量。 */
@Composable
private fun GestureLayer(
    locked: Boolean,
    onTap: () -> Unit,
    onDoubleTap: (Float, Float) -> Unit,
    onLongPress: () -> Unit,
    onRelease: () -> Unit,
    onDragStart: (DragMode) -> Float,
    onDrag: (DragMode, Float, Float) -> Unit,
    onDragEnd: (DragMode) -> Unit,
) {
    val tap by rememberUpdatedState(onTap)
    val doubleTap by rememberUpdatedState(onDoubleTap)
    val longPress by rememberUpdatedState(onLongPress)
    val release by rememberUpdatedState(onRelease)
    val dragStart by rememberUpdatedState(onDragStart)
    val drag by rememberUpdatedState(onDrag)
    val dragEnd by rememberUpdatedState(onDragEnd)
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(locked) {
                detectTapGestures(
                    onTap = { tap() },
                    onDoubleTap = if (locked) null else ({ o: Offset -> doubleTap(o.x, size.width.toFloat()) }),
                    onLongPress = if (locked) null else ({ _: Offset -> longPress() }),
                    onPress = {
                        tryAwaitRelease()
                        release()
                    },
                )
            }
            .pointerInput(locked) {
                if (locked) return@pointerInput
                var mode = DragMode.None
                var origin = Offset.Zero
                var total = Offset.Zero
                var start = 0f
                detectDragGestures(
                    onDragStart = { o ->
                        origin = o
                        total = Offset.Zero
                        mode = DragMode.Undecided
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        total += amount
                        if (mode == DragMode.Undecided) {
                            mode = if (abs(total.x) > abs(total.y)) DragMode.Seek else if (origin.x < size.width / 2f) DragMode.Brightness else DragMode.Volume
                            start = dragStart(mode)
                        }
                        val fraction = if (mode == DragMode.Seek) total.x / size.width else total.y / (size.height * 0.8f)
                        drag(mode, start, fraction)
                    },
                    onDragEnd = {
                        dragEnd(mode)
                        mode = DragMode.None
                    },
                    onDragCancel = {
                        dragEnd(mode)
                        mode = DragMode.None
                    },
                )
            },
    )
}

/** 手机竖屏播放页：画面固定在顶部，下方分段按钮切换选集 / 线路 / 字幕 / 弹幕，以及「接下来」卡片。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PortraitPlayer(
    modifier: Modifier,
    ui: PlayerUiState,
    pb: PlaybackState,
    video: @Composable (Modifier, Boolean) -> Unit,
    overlayPhase: @Composable (Modifier) -> Unit,
    controls: Boolean,
    showBottomProgress: Boolean,
    onBack: () -> Unit,
    onToggle: () -> Unit,
    onFullscreen: () -> Unit,
    onSeek: (Long) -> Unit,
    onSeekPreview: (Long?) -> Unit,
    seekPreview: Long?,
    /** 拖动进度时的预览帧（取不到为 null，退回文字）。 */
    seekThumbnail: android.graphics.Bitmap? = null,
    markers: List<LongRange>,
    panelContent: @Composable androidx.compose.foundation.layout.ColumnScope.(PlayerPanel) -> Unit,
    onNext: (() -> Unit)?,
    sourceLine: String,
    speed: Float,
    tags: List<VideoTag> = emptyList(),
    tagStyle: VideoTagStyle = VideoTagStyle.Badge,
    tagSize: VideoTagSize = VideoTagSize.Large,
    onCast: (() -> Unit)? = null,
    onPerson: ((String) -> Unit)? = null,
    onOpenItem: ((com.github.mytv.box.tvbox.VodItem) -> Unit)? = null,
) {
    val tabs = buildList {
        if (ui.isVod) add(PlayerPanel.Episodes to "选集")
        add(PlayerPanel.Lines to "线路")
        val multiTracks = pb.tracks.trackCount(C.TRACK_TYPE_AUDIO) > 1 || pb.tracks.trackCount(C.TRACK_TYPE_VIDEO) > 1
        add(PlayerPanel.Subtitle to if (multiTracks) "轨道" else "字幕")
        add(PlayerPanel.Danmaku to "弹幕")
        add(PlayerPanel.Quality to formatSpeed(speed))
        add(PlayerPanel.Info to "信息")
    }
    var tab by rememberSaveable { mutableStateOf(tabs.first().first) }
    val c = MaterialTheme.colorScheme
    // 设计稿 S10 竖屏：画面固定在顶部，下方铺着封面取色的氛围底，选集与「接下来」放在玻璃上
    Box(modifier) {
        AmbientBackdrop(ui.pic, Modifier.fillMaxSize(), AmbientShade.Deep)
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().background(Color.Black).statusBarsPadding().aspectRatio(16f / 9f)) {
                video(Modifier.fillMaxSize(), true)
                if (ui.phase is PlayerPhase.Ready) {
                    Fading(controls, Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxSize()) {
                            ControlScrims()
                            VideoGlassButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack, Modifier.align(Alignment.TopStart).padding(10.dp), size = 40.dp, iconSize = 22.dp)
                            onCast?.let { VideoGlassButton(Icons.Rounded.Cast, "投屏", it, Modifier.align(Alignment.TopEnd).padding(10.dp), size = 40.dp, iconSize = 20.dp) }
                            PlayPauseButton(pb.isPlaying, onToggle, 60.dp, Modifier.align(Alignment.Center))
                            VideoTagRow(tags, tagStyle, tagSize, Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 56.dp))
                            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(formatTime(seekPreview ?: pb.position), color = OnVideo, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                SeekBar(seekPreview ?: pb.position, pb.duration, pb.buffered, markers, onSeekPreview, onSeek, Modifier.weight(1f).padding(horizontal = 10.dp))
                                Text(formatTime(pb.duration), color = OnVideoDim, style = MaterialTheme.typography.labelMedium)
                                IconButton(onFullscreen) { Icon(Icons.Rounded.Fullscreen, "全屏", tint = OnVideo) }
                            }
                        }
                    }
                } else {
                    if (ui.phase is PlayerPhase.Loading) overlayPhase(Modifier.fillMaxSize())
                    VideoGlassButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack, Modifier.align(Alignment.TopStart).padding(10.dp), size = 40.dp, iconSize = 22.dp)
                }
                if (showBottomProgress && ui.phase is PlayerPhase.Ready && !pb.isLive && pb.duration > 0) {
                    BottomProgress(
                        visible = !controls,
                        positionMs = seekPreview ?: pb.position,
                        durationMs = pb.duration,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
                seekPreview?.let { target ->
                    SeekPreview(target, pb.duration, target - pb.position, seekThumbnail, Modifier.align(Alignment.Center))
                }
            }
            if (ui.phase !is PlayerPhase.Ready && ui.phase !is PlayerPhase.Loading) {
                overlayPhase(Modifier.fillMaxSize())
                return@Column
            }
            CompositionLocalProvider(LocalPanelInk provides ambientPanelInk(), LocalContentColor provides c.onSurface) {
                Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                    Column(Modifier.padding(start = Space.Page, end = Space.Page, top = 18.dp, bottom = 14.dp)) {
                        Text(
                            ui.title, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = PlayerTitleStyle.copy(fontSize = 28.sp, lineHeight = 34.sp, shadow = null),
                        )
                        val line = listOf(ui.subtitle, sourceLine).filter(String::isNotBlank).joinToString(" · ")
                        if (line.isNotBlank()) Text(line, color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    // 分段改成一排玻璃胶囊（设计稿 S10 `.seg-pill`），选中项是主色实心
                    Row(Modifier.fillMaxWidth().padding(horizontal = Space.Page), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        tabs.forEach { (p, label) ->
                            val selected = tab == p
                            val shape = RoundedCornerShape(20.dp)
                            Surface(
                                onClick = { tab = p }, shape = shape,
                                color = if (selected) c.primary else Color.Transparent,
                                contentColor = if (selected) c.onPrimary else c.onSurface,
                                modifier = Modifier.weight(1f).height(40.dp).then(if (selected) Modifier else Modifier.glass(shape)),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                                }
                            }
                        }
                    }
                    Column(
                        Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp).fadingBottom(32.dp, top = 14.dp).verticalScroll(rememberScrollState())
                            .padding(horizontal = Space.Page, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (onNext != null && ui.hasNext) {
                            val left = (pb.duration - pb.position).coerceAtLeast(0) / 60_000
                            val shape = RoundedCornerShape(24.dp)
                            Surface(onClick = onNext, shape = shape, color = Color.Transparent, contentColor = c.onSurface, modifier = Modifier.glass(shape)) {
                                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    // 设计稿 S10：接下来卡片带封面
                                    if (!ui.pic.isNullOrBlank()) {
                                        AsyncImage(
                                            ui.pic, null, contentScale = ContentScale.Crop,
                                            modifier = Modifier.size(88.dp, 50.dp).clip(RoundedCornerShape(12.dp)),
                                        )
                                        Spacer(Modifier.width(14.dp))
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text("接下来", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                                        Text(ui.episodes[ui.episodeIndex + 1].name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (pb.duration > 0) Text("本集剩 $left 分钟", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                                    }
                                    Box(
                                        Modifier.size(44.dp).background(c.primaryContainer, RoundedCornerShape(16.dp)),
                                        contentAlignment = Alignment.Center,
                                    ) { Icon(Icons.Rounded.SkipNext, "下一集", tint = c.onPrimaryContainer) }
                                }
                            }
                        }
                        // 设计稿 S10 竖屏页：演职员与同类推荐
                        if (ui.people.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("演职员", color = c.onSurface, style = SectionTitleStyle)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ui.people.forEach { person ->
                                        val shape = RoundedCornerShape(50)
                                        Surface(
                                            onClick = { onPerson?.invoke(person) }, shape = shape,
                                            color = Color.Transparent, contentColor = c.onSurface, modifier = Modifier.glass(shape),
                                        ) {
                                            Text(person, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                                        }
                                    }
                                }
                            }
                        }
                        if (ui.recommend.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(ui.recommendTitle, color = c.onSurface, style = SectionTitleStyle)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    items(ui.recommend, key = { it.vodId }) { item ->
                                        VodCard(item, onClick = { onOpenItem?.invoke(item) }, modifier = Modifier.width(104.dp))
                                    }
                                }
                            }
                        }
                        panelContent(tab)
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}

/**
 * 手机横屏的弹幕输入框（设计稿 S10）：输入一条立即发送，发完关闭。
 * 收不到实时弹幕接口时由 [PlayerViewModel.sendDanmaku] 在本机显示并说明原因。
 */
@Composable
private fun DanmakuInputDialog(onDismiss: () -> Unit, onSend: (String) -> Unit) {
    var draft by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = GlassDialogShape, color = glassDialogColor()) {
            Column(Modifier.width(360.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("发弹幕", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                TextField(
                    draft, { draft = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("说点什么…") }, shape = GlassFieldShape, colors = glassFieldColors(),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onDismiss) { Text("取消") }
                    TextButton(enabled = draft.isNotBlank(), onClick = { onSend(draft); onDismiss() }) { Text("发送") }
                }
            }
        }
    }
}
