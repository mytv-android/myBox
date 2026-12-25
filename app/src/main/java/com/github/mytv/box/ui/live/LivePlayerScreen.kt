package com.github.mytv.box.ui.live

import android.view.KeyEvent as AndroidKeyEvent
import android.widget.Toast
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.C
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.AspectMode
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.data.DecoderMode
import com.github.mytv.box.data.LiveChannelKey
import com.github.mytv.box.data.LiveKernel
import com.github.mytv.box.data.PlaybackKernel
import com.github.mytv.box.data.PlayerSettings
import com.github.mytv.box.tvbox.live.EpgProgramme
import com.github.mytv.box.tvbox.live.LiveChannel
import com.github.mytv.box.tvbox.sniff.Sniffer
import com.github.mytv.box.ui.navigation.LivePlayerRoute
import com.github.mytv.box.ui.player.ChoiceChips
import com.github.mytv.box.ui.player.EngineOptions
import com.github.mytv.box.ui.player.ImmersiveMode
import com.github.mytv.box.ui.player.KernelPlayer
import com.github.mytv.box.ui.player.KeepScreenOn
import com.github.mytv.box.ui.player.KeyHints
import com.github.mytv.box.ui.player.BackgroundListenEffect
import com.github.mytv.box.ui.player.MediaSessionEffect
import com.github.mytv.box.ui.player.PlaybackMeta
import com.github.mytv.box.ui.player.OrientationLock
import com.github.mytv.box.ui.player.MediaInfoContent
import com.github.mytv.box.ui.player.PipController
import com.github.mytv.box.ui.player.SectionTitle
import com.github.mytv.box.ui.player.SeekBar
import com.github.mytv.box.ui.player.SidePanel
import com.github.mytv.box.ui.player.StepperRow
import com.github.mytv.box.ui.player.SwitchRow
import com.github.mytv.box.ui.player.TrackRow
import com.github.mytv.box.ui.player.TrackSwitchers
import com.github.mytv.box.ui.player.YieldToPlayback
import com.github.mytv.box.ui.player.formatBehind
import com.github.mytv.box.ui.player.formatTime
import com.github.mytv.box.ui.player.rememberFsPlayerEngine
import com.github.mytv.box.ui.player.rememberPipMode
import com.github.mytv.box.ui.player.rememberPlaybackState
import com.github.mytv.box.ui.player.rememberPlayerEngine
import com.github.mytv.box.ui.theme.LocalIsTv
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.FilterChipDefaults
import com.github.mytv.box.ui.player.ControlScrims
import com.github.mytv.box.ui.player.VideoGlassButton
import com.github.mytv.box.ui.player.PlayerTitleStyle
import com.github.mytv.box.ui.player.VideoTint
import com.github.mytv.box.ui.player.videoGlass
import com.github.mytv.box.ui.player.onVideoAccent

private enum class LiveOverlay { Channels, Epg, Settings }

/**
 * 直播全屏播放（设计稿 S12 / S13）：上下键换台、左右键换线路、确认键呼出频道表、菜单键直播设置、数字键选台；
 * 换台后信息条停留 4 秒；回看时常驻回看条，一键回到直播。
 */
@Composable
fun LivePlayerScreen(container: AppContainer, route: LivePlayerRoute, back: () -> Unit, open: (NavKey) -> Unit) {
    val vm: LiveViewModel = viewModel { LiveViewModel(container, LiveChannelKey("", route.group, route.channel), route.liveIndex, route.catchupStartMs) }
    YieldToPlayback(container.playback)
    val ui by vm.ui.collectAsStateWithLifecycle()
    val settingsFlow = remember { container.playerSettings.settings }
    val settings = settingsFlow.collectAsStateWithLifecycle(initialValue = null).value
    if (settings == null) {
        Box(Modifier.fillMaxSize().background(Color.Black))
        return
    }
    LivePlayerContent(container, vm, ui, settings, back)
}

@Composable
private fun LivePlayerContent(container: AppContainer, vm: LiveViewModel, ui: LiveUi, settings: PlayerSettings, back: () -> Unit) {
    val tv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    val config = (container.sources.state.collectAsStateWithLifecycle().value as? ConfigState.Ready)?.config
    val sniffer = remember(config) { Sniffer.from(config) }
    val prefs = settings.live
    // 直播内核独立设置（S12 live_play_type）：跟随点播 / 固定 Media3 / 固定 FSPlayer
    val kernel = when (prefs.kernel) {
        LiveKernel.Media3 -> PlaybackKernel.Exo
        LiveKernel.FsPlayer -> PlaybackKernel.FsPlayer
        LiveKernel.FollowVod -> settings.kernel.takeIf { it.available } ?: PlaybackKernel.Exo
    }
    val engineOptions = remember(settings.decoder, settings.audioPassthrough, kernel) {
        EngineOptions(
            decoder = if (kernel == PlaybackKernel.System) DecoderMode.Hardware else settings.decoder,
            audioPassthrough = settings.audioPassthrough,
            platformOnly = kernel == PlaybackKernel.System,
        )
    }
    val engine = rememberPlayerEngine(container, engineOptions)
    val fsEngine = rememberFsPlayerEngine(container, engineOptions)
    val player: KernelPlayer = if (kernel == PlaybackKernel.FsPlayer) fsEngine else engine.kernel
    val pb = rememberPlaybackState(player)
    val pip by rememberPipMode()
    val zone = vm.zone()
    val context = LocalContext.current
    // 预约状态存在 SharedPreferences 里，不是 Compose 状态；改完手动递增让它刷新
    var reminderTick by remember { mutableStateOf(0) }

    fun toggleReminder(channel: LiveChannel, p: EpgProgramme) {
        val set = LiveReminders.isSet(context, channel.name, p.startMs)
        if (set) LiveReminders.cancel(context, channel.name, p.startMs)
        else LiveReminders.schedule(context, channel.name, p.title, p.startMs)
        Toast.makeText(context, if (set) "已取消提醒" else "已预约「${p.title}」", Toast.LENGTH_SHORT).show()
        reminderTick++
    }

    var overlay by remember { mutableStateOf<LiveOverlay?>(null) }
    var controls by remember { mutableStateOf(false) }
    var poked by remember { mutableLongStateOf(0L) }
    var infoUntil by remember { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var speed by remember { mutableLongStateOf(0L) }
    val numberInput = remember { ChannelNumberInput() }
    var numberText by remember { mutableStateOf("") }
    var pinFor by remember { mutableStateOf<Int?>(null) }
    val rootFocus = remember { FocusRequester() }

    ImmersiveMode()
    KeepScreenOn(true)
    OrientationLock(if (!tv) true else null)
    MediaSessionEffect(
        player,
        meta = ui.playing?.channel?.let { PlaybackMeta(it.name, "直播", it.logo) },
        backgroundListen = settings.backgroundListen,
    )
    BackgroundListenEffect(player, settings.backgroundListen)
    // 系统媒体通知需要 Android 13 的通知权限
    val notifyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(ui.playing != null) {
        if (ui.playing != null && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    PipController(player, settings.pip && !settings.backgroundListen, { pb.aspect }, 10_000)

    // 换台 / 换线后信息条停留 4 秒
    val playing = ui.playing
    LaunchedEffect(playing?.channel?.name, playing?.line, playing?.message) {
        if (playing != null) infoUntil = System.currentTimeMillis() + 4_000
    }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            // 网速只有 Media3 内核能测；FSPlayer 时显示 0，不伪造数据
            if (prefs.showNetSpeed) speed = if (kernel == PlaybackKernel.FsPlayer) 0L else engine.traffic.sample(now)
            delay(1_000)
        }
    }
    LaunchedEffect(controls, poked) {
        if (controls) {
            delay(4_000)
            controls = false
        }
    }
    LaunchedEffect(numberText) {
        if (numberText.isEmpty()) return@LaunchedEffect
        delay(numberInput.remaining(System.currentTimeMillis()))
        val n = numberInput.commit() ?: return@LaunchedEffect
        numberText = ""
        if (!vm.playNumber(n)) infoUntil = 0
    }
    LaunchedEffect(overlay) { if (overlay == null) runCatching { rootFocus.requestFocus() } }

    BackHandler(enabled = overlay != null) { overlay = null }
    BackHandler(enabled = overlay == null && playing?.catchup != null) { vm.backToLive() }
    BackHandler(enabled = overlay == null && playing?.catchup == null && numberText.isNotEmpty()) {
        numberInput.clear()
        numberText = ""
    }

    fun step(delta: Int) {
        vm.step(delta, prefs.reverse, prefs.crossGroup)
    }

    val keyHandler: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = handler@{ e ->
        val code = e.nativeKeyEvent.keyCode
        val down = e.type == KeyEventType.KeyDown
        val up = e.type == KeyEventType.KeyUp
        if (overlay != null) {
            if ((code == AndroidKeyEvent.KEYCODE_MENU || code == AndroidKeyEvent.KEYCODE_GUIDE) && up) overlay = null
            return@handler code == AndroidKeyEvent.KEYCODE_MENU || code == AndroidKeyEvent.KEYCODE_GUIDE
        }
        val digit = digitOf(code)
        if (digit >= 0) {
            if (down) numberText = numberInput.input(digit, System.currentTimeMillis())
            return@handler true
        }
        val catchup = playing?.catchup != null
        when (code) {
            // 上键上一个频道、下键下一个（live_channel_reverse 反转）；频道 +/- 键按频道号增减
            AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_CHANNEL_DOWN -> {
                if (down && e.nativeKeyEvent.repeatCount % 4 == 0) step(-1)
                true
            }
            AndroidKeyEvent.KEYCODE_DPAD_DOWN, AndroidKeyEvent.KEYCODE_CHANNEL_UP -> {
                if (down && e.nativeKeyEvent.repeatCount % 4 == 0) step(1)
                true
            }
            AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                val dir = if (code == AndroidKeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                if (down) {
                    if (catchup) player.seekTo((player.currentPosition + dir * 10_000L).coerceAtLeast(0)) else if (e.nativeKeyEvent.repeatCount == 0) vm.switchLine(dir)
                    infoUntil = System.currentTimeMillis() + 4_000
                }
                true
            }
            AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (up) {
                    if (numberText.isNotEmpty()) {
                        val n = numberInput.commit()
                        numberText = ""
                        if (n != null) vm.playNumber(n)
                    } else {
                        overlay = LiveOverlay.Channels
                    }
                }
                true
            }
            AndroidKeyEvent.KEYCODE_MENU, AndroidKeyEvent.KEYCODE_SETTINGS -> { if (up) overlay = LiveOverlay.Settings; true }
            AndroidKeyEvent.KEYCODE_GUIDE, AndroidKeyEvent.KEYCODE_PROG_BLUE, AndroidKeyEvent.KEYCODE_TV_DATA_SERVICE -> { if (up) overlay = LiveOverlay.Epg; true }
            AndroidKeyEvent.KEYCODE_INFO -> { if (up) infoUntil = System.currentTimeMillis() + 4_000; true }
            AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, AndroidKeyEvent.KEYCODE_SPACE -> { if (up) { if (player.isPlaying) player.pause() else player.play() }; true }
            else -> false
        }
    }

    val numbers = remember(ui.playlist) {
        val map = HashMap<String, String>()
        ui.playlist?.channels?.forEachIndexed { i, ch -> map[ch.group + "|" + ch.name] = ChannelNavigator.displayNumber(ch, i) }
        map
    }
    fun numberOf(ch: LiveChannel) = numbers[ch.group + "|" + ch.name] ?: ChannelNavigator.displayNumber(ch, 0)
    val quality = player.videoFormat?.let { f ->
        val h = minOf(f.width, f.height)
        when {
            h >= 2000 -> "4K"
            h >= 1000 -> "1080P"
            h >= 700 -> "720P"
            h > 0 -> "${h}P"
            else -> null
        }
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color.Black)
            .focusRequester(rootFocus).onPreviewKeyEvent(keyHandler).focusable(),
    ) {
        val width = constraints.maxWidth.toFloat()
        Box(
            Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { o ->
                        if (o.x > size.width - 48.dp.toPx() && !tv) overlay = LiveOverlay.Channels
                        else {
                            controls = !controls
                            poked = System.currentTimeMillis()
                        }
                    })
                }
                .pointerInput(Unit) {
                    // 上下滑换台；手机横屏从右边缘向左滑打开频道抽屉（设计稿 S12）
                    var origin = Offset.Zero
                    var total = Offset.Zero
                    detectDragGestures(
                        onDragStart = { o -> origin = o; total = Offset.Zero },
                        onDrag = { change, amount -> change.consume(); total += amount },
                        onDragEnd = {
                            val slop = 80.dp.toPx()
                            if (!tv && origin.x > size.width - 64.dp.toPx() && total.x < -slop && kotlin.math.abs(total.x) > kotlin.math.abs(total.y)) {
                                overlay = LiveOverlay.Channels
                            } else if (kotlin.math.abs(total.y) > slop) {
                                step(if (total.y < 0) 1 else -1)
                            }
                        },
                        onDragCancel = {},
                    )
                },
        ) {
            LiveVideo(vm, ui, player, fsEngine.takeIf { kernel == PlaybackKernel.FsPlayer }, prefs, settings.render, sniffer, Modifier.fillMaxSize())
        }
        if (pip) return@BoxWithConstraints

        val touchControls = controls && !tv && overlay == null

        // 右上角：频道号输入 / 时间与网速（触摸控制栏出现时让开，免得压住右上角的按钮）
        Column(Modifier.align(Alignment.TopEnd).padding(if (tv) 40.dp else 16.dp).safeDrawingPadding(), horizontalAlignment = Alignment.End) {
            if (numberText.isNotEmpty()) {
                Text(numberText, color = Color.White, fontSize = 56.sp, fontWeight = FontWeight.Bold)
            }
            if ((prefs.showTime || prefs.showNetSpeed) && !touchControls && (tv || overlay == null)) {
                Row(
                    Modifier.then(
                        if (tv) Modifier.background(Color.Black.copy(alpha = .4f), RoundedCornerShape(10.dp))
                        else Modifier.videoGlass(RoundedCornerShape(16.dp), VideoTint.Thin),
                    ).padding(horizontal = if (tv) 10.dp else 12.dp, vertical = if (tv) 4.dp else 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (prefs.showTime) Text(SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(now)), color = Color.White, style = MaterialTheme.typography.titleMedium)
                    if (prefs.showNetSpeed) {
                        Icon(Icons.Rounded.Speed, null, Modifier.padding(start = 10.dp).size(16.dp), tint = Color.White.copy(alpha = .8f))
                        Text(formatNetSpeed(speed), Modifier.padding(start = 4.dp), color = Color.White.copy(alpha = .8f), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        // 触摸控制层
        AnimatedVisibility(touchControls, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
            // 手机全屏（设计稿 S12 横屏）：上下渐变压暗，顶栏是玻璃圆钮 + 一枚工具胶囊，底部是整块 ultrathin 玻璃控制条
            Box(Modifier.fillMaxSize()) {
                ControlScrims()
                Row(
                    Modifier.fillMaxWidth().safeDrawingPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    VideoGlassButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", back)
                    Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
                        Text(
                            playing?.channel?.name.orEmpty(), color = Color.White, maxLines = 1,
                            style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, shadow = PlayerTitleStyle.shadow), fontWeight = FontWeight.Bold,
                        )
                        // 回看时显示正在回看的节目，直播时显示当前节目
                        val replay = playing?.catchup?.programme
                        val subtitle = if (replay != null) {
                            "回看 ${replay.title}，${hmRange(replay.startMs, replay.endMs, zone)}"
                        } else {
                            playing?.channel?.name?.let { ui.nowNext[it] }?.now?.let { "${it.title}，${hmRange(it.startMs, it.endMs, zone)}" }
                        }
                        subtitle?.let { Text(it, color = Color.White.copy(alpha = .7f), style = MaterialTheme.typography.bodySmall, maxLines = 1) }
                    }
                    Row(
                        Modifier.heightIn(min = 48.dp).videoGlass(RoundedCornerShape(24.dp), VideoTint.UltraThin).padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton({ vm.retry() }) { Icon(Icons.Rounded.Refresh, "刷新", tint = Color.White) }
                        if ((playing?.lineCount ?: 1) > 1) {
                            Surface(onClick = { vm.switchLine(1) }, shape = RoundedCornerShape(18.dp), color = Color.White.copy(alpha = .14f), contentColor = Color.White) {
                                Text("线路 ${(playing?.line ?: 0) + 1} / ${playing?.lineCount}", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        IconButton({ overlay = LiveOverlay.Epg }) { Icon(Icons.AutoMirrored.Rounded.EventNote, "节目单", tint = Color.White) }
                        IconButton({ overlay = LiveOverlay.Channels }) { Icon(Icons.AutoMirrored.Rounded.List, "频道", tint = Color.White) }
                        IconButton({ overlay = LiveOverlay.Settings }) { Icon(Icons.Rounded.Settings, "直播设置", tint = Color.White) }
                    }
                }
                if (playing?.catchup == null) {
                    Row(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().safeDrawingPadding().padding(start = 20.dp, end = 20.dp, bottom = 14.dp)
                            .videoGlass(RoundedCornerShape(30.dp), VideoTint.UltraThin).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton({ if (player.isPlaying) player.pause() else player.play() }) {
                            Icon(if (pb.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Color.White)
                        }
                        Text(
                            "直播", color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(end = 10.dp).background(Color(0xFFE53935), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 2.dp),
                        )
                        val nn = playing?.channel?.name?.let { ui.nowNext[it] }?.now
                        val days = playing?.channel?.let { vm.catchupDays(it) } ?: 0
                        if (nn != null) {
                            Text(hmRange(nn.startMs, nn.endMs, zone), color = Color.White, style = MaterialTheme.typography.labelLarge)
                            if (days > 0) {
                                // 进度条拖拽时移（S13）：整条时间轴是「可回看窗口 → 现在」，拖到左边就回看
                                val window = days.coerceAtMost(7) * 86_400_000L
                                SeekBar(
                                    window, window, 0, emptyList(), onSeekPreview = {},
                                    onSeek = { position ->
                                        val target = (now - window + position).coerceAtMost(now)
                                        // 拖到最右 = 回到直播
                                        if (target >= now - 5_000) {
                                            if (playing?.catchup != null) vm.backToLive()
                                        } else if (!vm.timeshiftTo(target)) {
                                            Toast.makeText(context, "这个频道暂时不支持时移", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                                    livePointMs = window,
                                )
                            } else {
                                LinearProgressIndicator(
                                    progress = { nn.progress(now) }, modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                                    color = onVideoAccent(), trackColor = Color.White.copy(alpha = .24f),
                                )
                            }
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // 换台信息条
        val showInfo = playing != null && overlay == null && now < infoUntil && playing.catchup == null
        AnimatedVisibility(showInfo, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            val p = playing ?: return@AnimatedVisibility
            val nn = ui.nowNext[p.channel.name]
            // 手机：触摸控制条出现时信息条抬到玻璃控制条上方，两层玻璃不叠在一起
            Row(
                Modifier.padding(horizontal = if (tv) 48.dp else 16.dp).padding(top = if (tv) 27.dp else 16.dp, bottom = if (tv) 27.dp else if (touchControls) 92.dp else 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (p.lineCount > 1) Icon(Icons.Rounded.ChevronLeft, null, tint = Color.White.copy(alpha = .7f))
                ChannelInfoBar(
                    p.channel, numberOf(p.channel), ui.live?.let { container.live.logo(it, ui.playlist, p.channel) }, quality,
                    p.line, p.lineCount, p.message, vm.catchupDays(p.channel, p.line), nn?.now, nn?.next, zone,
                    Modifier.weight(1f, fill = false).width(760.dp),
                )
                if (p.lineCount > 1) Icon(Icons.Rounded.ChevronRight, null, tint = Color.White.copy(alpha = .7f))
            }
        }

        // 回看条
        playing?.catchup?.let { cu ->
            // 手机：第三色的半透明玻璃条，圆角 30（设计稿 S13 回看条）；电视保持实心
            Surface(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(if (tv) 40.dp else 12.dp).safeDrawingPadding()
                    .then(if (tv) Modifier else Modifier.padding(horizontal = 8.dp)),
                shape = RoundedCornerShape(if (tv) 20.dp else 30.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = if (tv) 1f else .82f),
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                border = if (tv) null else BorderStroke(1.dp, Color.White.copy(alpha = .12f)),
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.History, null)
                        Text(
                            "回看中 ${formatBehind(now - (cu.programme.startMs + pb.position))}", Modifier.padding(start = 8.dp),
                            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                        )
                        Text(" · ${cu.programme.title}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Surface(onClick = vm::backToLive, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.tertiary, contentColor = MaterialTheme.colorScheme.onTertiary) {
                            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.LiveTv, null, Modifier.size(18.dp))
                                Text(" 回到直播", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                    val programmeLength = cu.programme.endMs - cu.programme.startMs
                    val duration = pb.duration.takeIf { it > 0 } ?: programmeLength
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formatTime(pb.position), style = MaterialTheme.typography.labelMedium)
                        SeekBar(
                            pb.position, duration, pb.buffered, emptyList(), onSeekPreview = {},
                            onSeek = { pos ->
                                // 时移是按 URL 时刻取流，拖动后要用新时刻重新生成地址；节目回看直接 seek
                                if (cu.programme.title == TIMESHIFT_TITLE) {
                                    // 拖到最右 = 回到直播
                                    if (pos >= duration - 5_000) vm.backToLive()
                                    else if (!vm.timeshiftTo(cu.programme.startMs + pos)) Toast.makeText(context, "时移到不了这个位置", Toast.LENGTH_SHORT).show()
                                } else player.seekTo(pos)
                            },
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                            livePointMs = (now - cu.programme.startMs).takeIf { cu.programme.endMs > now },
                        )
                        Text(formatTime(duration), style = MaterialTheme.typography.labelMedium)
                    }
                    if (tv) Text("◀ ▶ 快退快进　返回 回到直播", style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        // 频道表 / 节目单 / 设置
        AnimatedVisibility(overlay == LiveOverlay.Channels, Modifier.align(if (tv) Alignment.CenterStart else Alignment.CenterEnd), enter = slideInHorizontally { if (tv) -it else it }, exit = slideOutHorizontally { if (tv) -it else it }) {
            ChannelTable(
                container, vm, ui, now, numbers = ::numberOf,
                onPlay = { ch -> vm.play(ch.group, ch); overlay = null },
                onLocked = { pinFor = it },
                onCatchup = { ch, p -> if (vm.catchup(ch, ch.group, p)) overlay = null },
            )
        }
        AnimatedVisibility(overlay == LiveOverlay.Epg, Modifier.align(Alignment.CenterEnd), enter = slideInHorizontally { it }, exit = slideOutHorizontally { it }) {
            val ch = playing?.channel
            if (tv && ch != null && playing != null) {
                // 电视：左日期列、右节目列表，左右键在日期与节目之间移动（设计稿 S13）
                TvEpgPanel(
                    vm, ui, ch, playing, zone, now, reminderTick,
                    onRemind = { p -> toggleReminder(ch, p) },
                    onCatchup = { p -> vm.catchup(ch, playing.group, p); overlay = null },
                    onClose = { overlay = null },
                )
            } else {
                SidePanel("节目单", listOfNotNull(ch?.name, ch?.let { c -> vm.catchupDays(c).takeIf { it > 0 }?.let { "可回看 $it 天" } }).joinToString("，"), onClose = { overlay = null }) {
                    if (ch != null) {
                        LaunchedEffect(ch.name) { if (ui.epgChannel?.name != ch.name) vm.loadProgrammes(ch, vm.today()) }
                        EpgDayChips(vm, ui, ch)
                        val list = ui.programmes
                        if (list.isEmpty()) Text(if (ui.epgLoading) "正在加载节目单…" else "暂无节目信息", color = Color.White.copy(alpha = .7f))
                        list.forEach { p ->
                            val can = vm.canCatchup(ch, p)
                            val replaying = playing?.catchup?.programme?.startMs == p.startMs
                            val set = remember(ch.name, p.startMs, reminderTick) { LiveReminders.isSet(context, ch.name, p.startMs) }
                            ProgrammeRow(
                                p, zone, now, can, replaying,
                                onClick = {
                                    if (can && !p.isFuture(System.currentTimeMillis())) {
                                        vm.catchup(ch, playing?.group ?: ch.group, p)
                                        overlay = null
                                    }
                                },
                                anchor = replaying || playing?.catchup == null && p.contains(now), focusOnAnchor = tv,
                                reminderSet = set,
                                onRemind = if (p.isFuture(now)) ({ toggleReminder(ch, p) }) else null,
                            )
                        }
                    }
                }
            }
        }
        AnimatedVisibility(overlay == LiveOverlay.Settings, Modifier.align(Alignment.CenterEnd), enter = slideInHorizontally { it }, exit = slideOutHorizontally { it }) {
            SidePanel("直播设置", ui.live?.name.orEmpty(), onClose = { overlay = null }) {
                // 设计稿 S12：直播内核单独可选（live_play_type）
                SectionTitle("内核")
                ChoiceChips(LiveKernel.entries.toList(), prefs.kernel, { it.label }, { k ->
                    scope.launch { container.playerSettings.setLive { it.copy(kernel = k) } }
                })
                playing?.let { p ->
                    SwitchRow("收藏这个频道", p.channel.name, vm.isFavourite(p.channel)) { vm.toggleFavourite(p.channel) }
                    if (p.lineCount > 1) {
                        SectionTitle("线路")
                        p.channel.sources.forEachIndexed { i, s ->
                            TrackRow("线路 ${i + 1}", s.name.ifBlank { s.url.substringAfter("://").substringBefore('/') }, i == p.line) { vm.chooseLine(i) }
                        }
                    }
                }
                TrackSwitchers(pb.tracks, pb.trackSelection, player, showEmptySubtitle = false)
                MediaInfoContent(pb.tracks, pb.videoFormat, pb.audioFormat, pb.videoSize)
                SectionTitle("画面比例")
                ChoiceChips(AspectMode.entries, prefs.aspect, { it.label }, { a -> scope.launch { container.playerSettings.setLive { it.copy(aspect = a) } } })
                StepperRow(
                    "连接超时", "${prefs.connectTimeoutSec} 秒",
                    { scope.launch { container.playerSettings.setLive { it.copy(connectTimeoutSec = (it.connectTimeoutSec - 5).coerceAtLeast(5)) } } },
                    { scope.launch { container.playerSettings.setLive { it.copy(connectTimeoutSec = (it.connectTimeoutSec + 5).coerceAtMost(60)) } } },
                    detail = "超过这个时间没出画面就换下一条线路",
                )
                SwitchRow("换台方向反转", "上键换到下一个频道", prefs.reverse) { v -> scope.launch { container.playerSettings.setLive { it.copy(reverse = v) } } }
                SwitchRow("跨分组换台", "到组尾继续进入下一组", prefs.crossGroup) { v -> scope.launch { container.playerSettings.setLive { it.copy(crossGroup = v) } } }
                SwitchRow("显示时间", null, prefs.showTime) { v -> scope.launch { container.playerSettings.setLive { it.copy(showTime = v) } } }
                SwitchRow("显示网速", "播放器最近 1 秒的下载速度", prefs.showNetSpeed) { v -> scope.launch { container.playerSettings.setLive { it.copy(showNetSpeed = v) } } }
                if (ui.lives.size > 1) {
                    SectionTitle("直播源")
                    ui.lives.forEach { item -> TrackRow(item.live.name.ifBlank { "直播 ${item.index + 1}" }, "", item.index == ui.liveIndex) { vm.selectLive(item.index); overlay = null } }
                }
            }
        }

        if (tv && overlay == null && controls) {
            KeyHints(listOf("▲ ▼" to "换台", "◀ ▶" to "换线路", "OK" to "频道表", "菜单" to "直播设置"), Modifier.align(Alignment.BottomStart).padding(48.dp))
        }
    }

    pinFor?.let { gi ->
        PinPadDialog(ui.groups.getOrNull(gi)?.name.orEmpty(), onSubmit = { pin, remember ->
            val ok = vm.unlock(gi, pin, remember)
            if (ok) {
                vm.selectGroup(gi)
                pinFor = null
            }
            ok
        }, onDismiss = { pinFor = null })
    }
}

fun hmRange(start: Long, end: Long, zone: java.time.ZoneId) = "${hm(start, zone)}–${hm(end, zone)}"

/**
 * 电视节目单面板（设计稿 S13）：左侧日期列、右侧节目列表；左右键在日期与节目之间移动，
 * 已结束且可回看的节目确认回看，未开播的节目可以预约提醒。
 */
@Composable
private fun TvEpgPanel(
    vm: LiveViewModel,
    ui: LiveUi,
    ch: LiveChannel,
    playing: PlayingChannel,
    zone: java.time.ZoneId,
    now: Long,
    reminderTick: Int,
    onRemind: (EpgProgramme) -> Unit,
    onCatchup: (EpgProgramme) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val today = vm.today()
    val days = vm.catchupDays(ch)
    val dates = epgDates(today, days)
    Surface(Modifier.fillMaxHeight().width(720.dp), color = Color(0xF0141518), contentColor = Color.White) {
        Column(Modifier.fillMaxSize().padding(start = 40.dp, top = 27.dp, bottom = 20.dp, end = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("节目单", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        listOf(ch.name, if (days > 0) "可回看 $days 天" else "不可回看").joinToString("，"),
                        style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .7f),
                    )
                }
                IconButton(onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "收起", tint = Color.White) }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.weight(1f)) {
                // 左：日期列
                Column(Modifier.width(150.dp)) {
                    dates.forEach { d ->
                        val selected = d == ui.epgDate
                        Surface(
                            onClick = { vm.loadProgrammes(ch, d) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                            contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else Color.White,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        ) {
                            Text(dateLabel(d, today), Modifier.padding(horizontal = 12.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                Spacer(Modifier.width(16.dp))
                // 右：节目列表
                Column(Modifier.weight(1f)) {
                    if (ui.programmes.isEmpty()) {
                        Text(if (ui.epgLoading) "正在加载节目单…" else "暂无节目信息", color = Color.White.copy(alpha = .7f))
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            items(ui.programmes, key = { it.startMs }) { p ->
                                val can = vm.canCatchup(ch, p)
                                val replaying = playing.catchup?.programme?.startMs == p.startMs
                                val set = remember(ch.name, p.startMs, reminderTick) { LiveReminders.isSet(context, ch.name, p.startMs) }
                                ProgrammeRow(
                                    p, zone, now, can, replaying,
                                    onClick = { if (can && !p.isFuture(now)) onCatchup(p) },
                                    anchor = replaying || playing.catchup == null && p.contains(now), focusOnAnchor = true,
                                    reminderSet = set,
                                    onRemind = if (p.isFuture(now)) ({ onRemind(p) }) else null,
                                )
                            }
                        }
                    }
                }
            }
            KeyHints(listOf("▲ ▼" to "选择", "◀ ▶" to "日期 / 节目", "OK" to "回看", "返回" to "收起"), Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun EpgDayChips(vm: LiveViewModel, ui: LiveUi, ch: LiveChannel) {
    val today = vm.today()
    EpgDateRow(epgDates(today, vm.catchupDays(ch)), today, ui.epgDate, { vm.loadProgrammes(ch, it) })
}

/**
 * 频道表（设计稿 S12 电视三栏）：分组、频道、节目单；焦点落在正在播的频道上，右栏节目单跟着焦点预览，画面不停。
 * 手机横屏是从右边缘滑出的抽屉：分组用 Chip 横排。
 */
@Composable
private fun ChannelTable(
    container: AppContainer,
    vm: LiveViewModel,
    ui: LiveUi,
    now: Long,
    numbers: (LiveChannel) -> String,
    onPlay: (LiveChannel) -> Unit,
    onLocked: (Int) -> Unit,
    onCatchup: (LiveChannel, com.github.mytv.box.tvbox.live.EpgProgramme) -> Unit,
) {
    val tv = LocalIsTv.current
    val zone = vm.zone()
    val playingGroup = ui.groups.indexOfFirst { !it.virtual && it.name == ui.playing?.group }
    LaunchedEffect(Unit) { if (playingGroup >= 0) vm.selectGroup(playingGroup) }
    val group = ui.groups.getOrNull(ui.groupIndex)
    val channels = if (group != null && (!group.locked || group.name in ui.unlocked)) group.channels else emptyList()
    val currentFocus = remember { FocusRequester() }
    val playingIndex = channels.indexOfFirst { it.name == ui.playing?.channel?.name }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (playingIndex - 3).coerceAtLeast(0))
    LaunchedEffect(Unit) {
        delay(50)
        runCatching { currentFocus.requestFocus() }
    }
    var focused by remember { mutableStateOf(ui.playing?.channel) }
    val context = LocalContext.current
    var reminderTick by remember { mutableStateOf(0) }
    // 设计稿 S12：电视频道表里未开播的节目也能预约提醒
    fun toggleReminder(channel: LiveChannel, p: com.github.mytv.box.tvbox.live.EpgProgramme) {
        val set = LiveReminders.isSet(context, channel.name, p.startMs)
        if (set) LiveReminders.cancel(context, channel.name, p.startMs)
        else LiveReminders.schedule(context, channel.name, p.title, p.startMs)
        Toast.makeText(context, if (set) "已取消提醒" else "已预约「${p.title}」", Toast.LENGTH_SHORT).show()
        reminderTick++
    }

    val channelColumn: @Composable (Modifier) -> Unit = { m ->
        LazyColumn(m, state = listState, contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            itemsIndexed(channels, key = { _, ch -> ch.group + "|" + ch.name + "|" + ch.number }) { i, ch ->
                LaunchedEffect(ch.name) { vm.loadNowNext(ch) }
                ChannelRow(
                    ch, numbers(ch), ui.live?.let { container.live.logo(it, ui.playlist, ch) }, ui.nowNext[ch.name]?.now?.title,
                    ui.playing?.channel?.name == ch.name, vm.isFavourite(ch), onClick = { onPlay(ch) },
                    onFocused = { focused = ch; if (tv) vm.loadProgrammes(ch, vm.today()) },
                    focusRequester = if (i == playingIndex.coerceAtLeast(0)) currentFocus else null,
                )
            }
        }
    }

    if (!tv) {
        // 手机：四边留出画面的 regular 玻璃抽屉（设计稿 S12 横屏频道抽屉，圆角 32）
        Box(Modifier.fillMaxHeight().safeDrawingPadding().padding(12.dp).width(360.dp).videoGlass(RoundedCornerShape(32.dp), VideoTint.Regular)) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                Column(Modifier.padding(top = 16.dp)) {
                    Text("频道", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp), fontWeight = FontWeight.Bold)
                    LazyRow(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        itemsIndexed(ui.groups) { i, g ->
                            if (g.virtual && g.channels.isEmpty()) return@itemsIndexed
                            val sel = i == ui.groupIndex
                            FilterChip(
                                sel, { if (g.locked && g.name !in ui.unlocked) onLocked(i) else vm.selectGroup(i) },
                                label = { Text(g.name + if (g.locked && g.name !in ui.unlocked) " 🔒" else "", fontWeight = if (sel) FontWeight.Bold else null) },
                                shape = RoundedCornerShape(50), border = null,
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = Color.White.copy(alpha = .12f), labelColor = Color.White.copy(alpha = .9f),
                                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ),
                            )
                        }
                    }
                    channelColumn(Modifier.weight(1f))
                }
            }
        }
        return
    }

    Surface(Modifier.fillMaxHeight().fillMaxWidth(0.86f), color = Color(0xF2101114), contentColor = Color.White) {
        Column(Modifier.padding(start = 40.dp, top = 27.dp, bottom = 20.dp)) {
            Row(Modifier.weight(1f)) {
                Column(Modifier.width(220.dp)) {
                    Text(ui.live?.name.orEmpty(), Modifier.padding(start = 12.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = .7f))
                    LazyColumn(contentPadding = PaddingValues(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        itemsIndexed(ui.groups) { i, g ->
                            if (g.virtual && g.channels.isEmpty()) return@itemsIndexed
                            GroupRow(
                                g, i == ui.groupIndex, g.name in ui.unlocked,
                                onClick = { if (g.locked && g.name !in ui.unlocked) onLocked(i) else vm.selectGroup(i) },
                                onFocused = { if (!g.locked || g.name in ui.unlocked) vm.selectGroup(i) },
                            )
                        }
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text("${group?.name.orEmpty()}  ${channels.size} 个频道", Modifier.padding(start = 12.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = .7f))
                    channelColumn(Modifier.fillMaxSize())
                }
                val ch = focused ?: ui.epgChannel
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    if (ch != null) {
                        Text(ch.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        EpgDayChips(vm, ui, ch)
                        Spacer(Modifier.height(6.dp))
                        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (ui.programmes.isEmpty()) Text(if (ui.epgLoading) "正在加载节目单…" else "暂无节目信息", color = Color.White.copy(alpha = .6f))
                            ui.programmes.forEach { p ->
                                val can = vm.canCatchup(ch, p)
                                val replaying = ui.playing?.catchup?.programme?.startMs == p.startMs
                                val set = remember(ch.name, p.startMs, reminderTick) { LiveReminders.isSet(context, ch.name, p.startMs) }
                                ProgrammeRow(
                                    p, zone, now, can, replaying,
                                    onClick = { if (can && !p.isFuture(System.currentTimeMillis())) onCatchup(ch, p) },
                                    anchor = replaying || ui.playing?.catchup == null && p.contains(now),
                                    reminderSet = set,
                                    onRemind = if (p.isFuture(now)) ({ toggleReminder(ch, p) }) else null,
                                )
                            }
                        }
                    }
                }
            }
            KeyHints(listOf("▲ ▼" to "选择", "◀ ▶" to "切换栏", "OK" to "播放", "菜单" to "直播设置", "返回" to "收起"), Modifier.padding(top = 8.dp))
        }
    }
}
