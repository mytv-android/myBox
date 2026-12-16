package com.github.mytv.box.ui.player

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.os.Build
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import com.github.mytv.box.AppContainer
import java.util.UUID

// ---------------------------------------------------------------------------------------------
// 播放页和系统打交道的部分：沉浸、常亮、横屏、亮度音量、画中画、媒体会话、折叠屏姿态、播放器生命周期。
// 直播页（ui/live）也用这些。
// ---------------------------------------------------------------------------------------------

fun Context.findActivity(): ComponentActivity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is ComponentActivity) return c
        c = c.baseContext
    }
    return null
}

/** 创建播放器并在离开时释放；[options] 变了（解码 / 音频直通）就重建。 */
@Composable
fun rememberPlayerEngine(container: AppContainer, options: EngineOptions): PlayerEngine {
    val context = LocalContext.current.applicationContext
    val engine = remember(options) { PlayerEngine(context, container.mediaHttp.client(), options) }
    DisposableEffect(engine) { onDispose { engine.release() } }
    return engine
}

/** FSPlayer 内核；libfsplayer.so 是运行组件，第一次起播时由 [FsPlayerEngine] 下载。 */
@Composable
fun rememberFsPlayerEngine(container: AppContainer, options: EngineOptions): FsPlayerEngine {
    val context = LocalContext.current.applicationContext
    val engine = remember(options) { FsPlayerEngine(context, container.components, container.mediaHttp.client(), options.decoder) }
    DisposableEffect(engine) { onDispose { engine.release() } }
    return engine
}

/** 隐藏状态栏和导航栏，从边缘滑动可临时呼出；[enabled] 为 false 或离开时恢复。 */
@Composable
fun ImmersiveMode(enabled: Boolean = true) {
    val view = LocalView.current
    DisposableEffect(view, enabled) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (enabled) {
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/** 播放时屏幕常亮（暂停时不保持，交给系统熄屏）。 */
@Composable
fun KeepScreenOn(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, enabled) {
        view.keepScreenOn = enabled
        onDispose { view.keepScreenOn = false }
    }
}

/**
 * 手机看横向视频时锁横屏（两个横向都可以，跟着传感器转）；[landscape] 为 null 时交给系统。
 * 离开播放页恢复。平板、电视、折叠屏展开态不锁（调用方传 null）。
 */
@Composable
fun OrientationLock(landscape: Boolean?) {
    val context = LocalContext.current
    DisposableEffect(landscape) {
        val activity = context.findActivity()
        activity?.requestedOrientation = when (landscape) {
            true -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            false -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            null -> com.github.mytv.box.ui.theme.LayoutOrientation.base
        }
        // 恢复到「布局模式」要求的方向（自动时就是不限）
        onDispose { activity?.requestedOrientation = com.github.mytv.box.ui.theme.LayoutOrientation.base }
    }
}

/** 窗口亮度（0..1）；离开播放页恢复系统亮度。手势调节只影响这个窗口。 */
class WindowBrightness(private val activity: ComponentActivity?) {
    var value: Float
        get() {
            val v = activity?.window?.attributes?.screenBrightness ?: -1f
            return if (v < 0f) 0.5f else v
        }
        set(v) {
            val window = activity?.window ?: return
            window.attributes = window.attributes.apply { screenBrightness = v.coerceIn(0.01f, 1f) }
        }

    fun reset() {
        val window = activity?.window ?: return
        window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
    }
}

/** 媒体音量（0..1）。 */
class MediaVolume(context: Context) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    var value: Float
        get() = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
        set(v) = audio.setStreamVolume(AudioManager.STREAM_MUSIC, (v.coerceIn(0f, 1f) * max).toInt(), 0)
}

@Composable
fun rememberWindowBrightness(): WindowBrightness {
    val context = LocalContext.current
    val b = remember { WindowBrightness(context.findActivity()) }
    DisposableEffect(b) { onDispose { b.reset() } }
    return b
}

// ------------------------------------------------------------------------------------ 画中画

private const val PIP_ACTION = "com.github.mytv.box.PIP_ACTION"
private const val PIP_EXTRA = "action"
private const val PIP_REWIND = 1
private const val PIP_TOGGLE = 2
private const val PIP_FORWARD = 3

/** 当前是否在画中画里。 */
@Composable
fun rememberPipMode(): State<Boolean> {
    val activity = LocalContext.current.findActivity()
    val state = remember { mutableStateOf(activity?.isInPictureInPictureMode == true) }
    DisposableEffect(activity) {
        val listener = Consumer<PictureInPictureModeChangedInfo> { state.value = it.isInPictureInPictureMode }
        activity?.addOnPictureInPictureModeChangedListener(listener)
        onDispose { activity?.removeOnPictureInPictureModeChangedListener(listener) }
    }
    return state
}

fun Context.supportsPip(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        packageManager.hasSystemFeature("android.software.picture_in_picture")

/** 进入画中画；[aspect] 是视频宽高比（会被限制在系统允许的 1:2.39 – 2.39:1 之间）。 */
fun ComponentActivity.enterPip(aspect: Float, playing: Boolean): Boolean {
    if (!supportsPip()) return false
    return runCatching { enterPictureInPictureMode(pipParams(this, aspect, playing)) }.getOrDefault(false)
}

private fun pipParams(context: Context, aspect: Float, playing: Boolean): PictureInPictureParams {
    val ratio = aspect.takeIf { it.isFinite() && it > 0f }?.coerceIn(0.42f, 2.39f) ?: (16f / 9f)
    val builder = PictureInPictureParams.Builder()
        .setAspectRatio(Rational((ratio * 1000).toInt(), 1000))
        .setActions(
            listOf(
                pipAction(context, PIP_REWIND, android.R.drawable.ic_media_rew, "快退"),
                if (playing) pipAction(context, PIP_TOGGLE, android.R.drawable.ic_media_pause, "暂停")
                else pipAction(context, PIP_TOGGLE, android.R.drawable.ic_media_play, "播放"),
                pipAction(context, PIP_FORWARD, android.R.drawable.ic_media_ff, "快进"),
            ),
        )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setSeamlessResizeEnabled(true)
    return builder.build()
}

private fun pipAction(context: Context, code: Int, icon: Int, title: String): RemoteAction {
    val intent = Intent(PIP_ACTION).setPackage(context.packageName).putExtra(PIP_EXTRA, code)
    val pending = PendingIntent.getBroadcast(context, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    return RemoteAction(Icon.createWithResource(context, icon), title, title, pending)
}

/**
 * 画中画：离开应用（按 Home、切到别的应用）时自动进入（设计稿 S10「后台与画中画」）；
 * 画中画窗口上的快退 / 播放暂停 / 快进按钮直接控制 [player]。
 */
@Composable
fun PipController(player: KernelPlayer, enabled: Boolean, aspect: () -> Float, stepMs: Long) {
    val context = LocalContext.current
    val activity = context.findActivity() ?: return
    if (!context.supportsPip()) return
    val currentEnabled by rememberUpdatedState(enabled)
    val currentAspect by rememberUpdatedState(aspect)
    DisposableEffect(activity, player) {
        val leave = Runnable {
            if (currentEnabled && player.isPlaying) activity.enterPip(currentAspect(), true)
        }
        activity.addOnUserLeaveHintListener(leave)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                when (intent.getIntExtra(PIP_EXTRA, 0)) {
                    PIP_REWIND -> player.seekTo((player.currentPosition - stepMs).coerceAtLeast(0))
                    PIP_TOGGLE -> if (player.isPlaying) player.pause() else player.play()
                    PIP_FORWARD -> player.seekTo(player.currentPosition + stepMs)
                }
            }
        }
        ContextCompat.registerReceiver(activity, receiver, IntentFilter(PIP_ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
        val listener = object : KernelListener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (activity.isInPictureInPictureMode) {
                    runCatching { activity.setPictureInPictureParams(pipParams(activity, currentAspect(), isPlaying)) }
                }
            }
        }
        player.addListener(listener)
        onDispose {
            activity.removeOnUserLeaveHintListener(leave)
            runCatching { activity.unregisterReceiver(receiver) }
            player.removeListener(listener)
        }
    }
}

/** 直播页直接用 Media3 Player；包一层复用同一套画中画控制。 */
@Composable
fun PipController(player: Player, enabled: Boolean, aspect: () -> Float, stepMs: Long) =
    PipController(remember(player) { Media3KernelPlayer(null, player) }, enabled, aspect, stepMs)

/**
 * 系统媒体会话（设计稿 S10）：通知栏 / 锁屏 / 画中画 / 蓝牙耳机按键都能控制播放，显示片名与集数。
 * 会话和前台服务都在 [PlaybackService] 里，这里只负责在播放页进出时交接播放器。
 */
@Composable
fun MediaSessionEffect(player: KernelPlayer?, meta: PlaybackMeta? = null, backgroundListen: Boolean = false) {
    val context = LocalContext.current
    val latestMeta by rememberUpdatedState(meta)
    DisposableEffect(player) {
        if (player != null) PlaybackService.bind(context, player, latestMeta, backgroundListen)
        onDispose { PlaybackService.unbind() }
    }
    LaunchedEffect(player, meta, backgroundListen) {
        if (player != null) PlaybackService.update(latestMeta, backgroundListen)
    }
}

/**
 * 后台听：开启后离开应用或熄屏时切到纯音频解码，由 [PlaybackService] 持唤醒锁并通过媒体控制继续输出声音；
 * 回到前台恢复画面。画中画与后台听二选一，由调用方决定是否进入画中画。
 */
@Composable
fun BackgroundListenEffect(player: KernelPlayer, enabled: Boolean) {
    val owner = LocalLifecycleOwner.current
    val latestEnabled by rememberUpdatedState(enabled)
    DisposableEffect(owner, player, enabled) {
        var background = false
        fun applyBackground(on: Boolean) {
            background = on
            player.setAudioOnly(on)
            PlaybackService.setBackgroundActive(on)
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> if (latestEnabled) applyBackground(true)
                Lifecycle.Event.ON_START -> if (background) applyBackground(false)
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        if (latestEnabled && !owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) applyBackground(true)
        onDispose {
            if (background) applyBackground(false)
            owner.lifecycle.removeObserver(observer)
        }
    }
}

// ------------------------------------------------------------------------------------ 折叠屏

/** 折叠屏半折（桌面姿态）时的折痕位置：[hingeTopPx] 是折痕在窗口里的纵坐标。 */
data class TabletopPosture(val hingeTopPx: Int, val hingeBottomPx: Int)

/** 折叠屏半折且折痕水平（桌面姿态，设计稿 S10）时返回折痕位置，否则 null。 */
@Composable
fun rememberTabletopPosture(): TabletopPosture? {
    val context = LocalContext.current
    val activity = context.findActivity() ?: return null
    val state = produceState<TabletopPosture?>(null, activity) {
        runCatching {
            WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).collect { info ->
                val fold = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
                value = if (fold != null && fold.state == FoldingFeature.State.HALF_OPENED && fold.orientation == FoldingFeature.Orientation.HORIZONTAL) {
                    TabletopPosture(fold.bounds.top, fold.bounds.bottom)
                } else {
                    null
                }
            }
        }
    }
    return state.value
}

/** 定时关闭：到点暂停（「本集结束」由调用方在播完时处理）。 */
@Composable
fun SleepTimerEffect(deadlineMs: Long?, onFire: () -> Unit) {
    val fire by rememberUpdatedState(onFire)
    LaunchedEffect(deadlineMs) {
        val d = deadlineMs ?: return@LaunchedEffect
        val wait = d - System.currentTimeMillis()
        if (wait > 0) kotlinx.coroutines.delay(wait)
        fire()
    }
}
