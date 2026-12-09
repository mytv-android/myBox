package com.mytv.box.ui.live

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.C
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.data.AspectMode
import com.mytv.box.data.ConfigState
import com.mytv.box.data.LiveChannelKey
import com.mytv.box.data.PlayerSettings
import com.mytv.box.tvbox.live.LiveChannel
import com.mytv.box.tvbox.sniff.Sniffer
import com.mytv.box.ui.navigation.LivePlayerRoute
import com.mytv.box.ui.player.ChoiceChips
import com.mytv.box.ui.player.EngineOptions
import com.mytv.box.ui.player.ImmersiveMode
import com.mytv.box.ui.player.KeepScreenOn
import com.mytv.box.ui.player.KeyHints
import com.mytv.box.ui.player.MediaSessionEffect
import com.mytv.box.ui.player.OrientationLock
import com.mytv.box.ui.player.PipController
import com.mytv.box.ui.player.SectionTitle
import com.mytv.box.ui.player.SeekBar
import com.mytv.box.ui.player.SidePanel
import com.mytv.box.ui.player.StepperRow
import com.mytv.box.ui.player.SwitchRow
import com.mytv.box.ui.player.TrackRow
import com.mytv.box.ui.player.TrackSwitchers
import com.mytv.box.ui.player.formatBehind
import com.mytv.box.ui.player.formatTime
import com.mytv.box.ui.player.rememberPipMode
import com.mytv.box.ui.player.rememberPlaybackState
import com.mytv.box.ui.player.rememberPlayerEngine
import com.mytv.box.ui.theme.LocalIsTv
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class LiveOverlay { Channels, Epg, Settings }

/**
 * 直播全屏播放（设计稿 S12 / S13）：上下键换台、左右键换线路、确认键呼出频道表、菜单键直播设置、数字键选台；
 * 换台后信息条停留 4 秒；回看时常驻回看条，一键回到直播。
 */
@Composable
fun LivePlayerScreen(container: AppContainer, route: LivePlayerRoute, back: () -> Unit, open: (NavKey) -> Unit) {
    val vm: LiveViewModel = viewModel { LiveViewModel(container, LiveChannelKey("", route.group, route.channel), route.liveIndex, route.catchupStartMs) }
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
    val engine = rememberPlayerEngine(container, EngineOptions(settings.decoder, settings.audioPassthrough))
    val player = engine.player
    val pb = rememberPlaybackState(player)
    val prefs = settings.live
    val pip by rememberPipMode()
    val zone = vm.zone()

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
    MediaSessionEffect(player)
    PipController(player, settings.pip, { pb.aspect }, 10_000)

    // 换台 / 换线后信息条停留 4 秒
    val playing = ui.playing
    LaunchedEffect(playing?.channel?.name, playing?.line, playing?.message) {
        if (playing != null) infoUntil = System.currentTimeMillis() + 4_000
    }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            if (prefs.showNetSpeed) speed = engine.traffic.sample(now)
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
    val quality = engine.player.videoFormat?.let { f ->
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
                    var total = 0f
                    detectVerticalDragGestures(
                        onDragStart = { total = 0f },
                        onVerticalDrag = { change, amount -> change.consume(); total += amount },
                        onDragEnd = { if (kotlin.math.abs(total) > 80.dp.toPx()) step(if (total < 0) 1 else -1) },
                    )
                },
        ) {
            LiveVideo(vm, ui, engine, prefs, settings.render, sniffer, Modifier.fillMaxSize())
        }
        if (pip) return@BoxWithConstraints

        val touchControls = controls && !tv && overlay == null

        // 右上角：频道号输入 / 时间与网速（触摸控制栏出现时让开，免得压住右上角的按钮）
        Column(Modifier.align(Alignment.TopEnd).padding(if (tv) 40.dp else 16.dp).safeDrawingPadding(), horizontalAlignment = Alignment.End) {
            if (numberText.isNotEmpty()) {
                Text(numberText, color = Color.White, fontSize = 56.sp, fontWeight = FontWeight.Bold)
            }
            if ((prefs.showTime || prefs.showNetSpeed) && !touchControls) {
                Row(
                    Modifier.background(Color.Black.copy(alpha = .4f), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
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
            Box(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .45f)).safeDrawingPadding().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = Color.White) }
                    Column(Modifier.weight(1f)) {
                        Text(playing?.channel?.name.orEmpty(), color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        // 回看时显示正在回看的节目，直播时显示当前节目
                        val replay = playing?.catchup?.programme
                        val subtitle = if (replay != null) {
                            "回看 ${replay.title}，${hmRange(replay.startMs, replay.endMs, zone)}"
                        } else {
                            playing?.channel?.name?.let { ui.nowNext[it] }?.now?.let { "${it.title}，${hmRange(it.startMs, it.endMs, zone)}" }
                        }
                        subtitle?.let { Text(it, color = Color.White.copy(alpha = .7f), style = MaterialTheme.typography.bodySmall, maxLines = 1) }
                    }
                    IconButton({ vm.retry() }) { Icon(Icons.Rounded.Refresh, "刷新", tint = Color.White) }
                    if ((playing?.lineCount ?: 1) > 1) {
                        Surface(onClick = { vm.switchLine(1) }, shape = RoundedCornerShape(10.dp), color = Color.White.copy(alpha = .12f), contentColor = Color.White) {
                            Text("线路 ${(playing?.line ?: 0) + 1} / ${playing?.lineCount}", Modifier.padding(horizontal = 10.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    IconButton({ overlay = LiveOverlay.Epg }) { Icon(Icons.AutoMirrored.Rounded.EventNote, "节目单", tint = Color.White) }
                    IconButton({ overlay = LiveOverlay.Channels }) { Icon(Icons.AutoMirrored.Rounded.List, "频道", tint = Color.White) }
                    IconButton({ overlay = LiveOverlay.Settings }) { Icon(Icons.Rounded.Settings, "直播设置", tint = Color.White) }
                }
                if (playing?.catchup == null) {
                    Row(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = .45f)).safeDrawingPadding().padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton({ if (player.isPlaying) player.pause() else player.play() }) {
                            Icon(if (pb.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Color.White)
                        }
                        val nn = playing?.channel?.name?.let { ui.nowNext[it] }?.now
                        if (nn != null) {
                            Text(hmRange(nn.startMs, nn.endMs, zone), color = Color.White, style = MaterialTheme.typography.labelLarge)
                            LinearProgressIndicator(progress = { nn.progress(now) }, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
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
            Row(Modifier.padding(horizontal = if (tv) 48.dp else 16.dp, vertical = if (tv) 27.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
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
            Surface(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(if (tv) 40.dp else 12.dp).safeDrawingPadding(),
                shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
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
                            pb.position, duration, pb.buffered, emptyList(), onSeekPreview = {}, onSeek = { player.seekTo(it) },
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
            SidePanel("节目单", listOfNotNull(ch?.name, ch?.let { c -> vm.catchupDays(c).takeIf { it > 0 }?.let { "可回看 $it 天" } }).joinToString("，"), onClose = { overlay = null }) {
                if (ch != null) {
                    LaunchedEffect(ch.name) { if (ui.epgChannel?.name != ch.name) vm.loadProgrammes(ch, vm.today()) }
                    EpgDayChips(vm, ui, ch)
                    val list = ui.programmes
                    if (list.isEmpty()) Text(if (ui.epgLoading) "正在加载节目单…" else "暂无节目信息", color = Color.White.copy(alpha = .7f))
                    list.forEach { p ->
                        val can = vm.canCatchup(ch, p)
                        val replaying = playing.catchup?.programme?.startMs == p.startMs
                        ProgrammeRow(
                            p, zone, now, can, replaying,
                            onClick = { if (can && !p.isFuture(System.currentTimeMillis())) { vm.catchup(ch, playing.group, p); overlay = null } },
                            anchor = replaying || playing.catchup == null && p.contains(now), focusOnAnchor = tv,
                        )
                    }
                }
            }
        }
        AnimatedVisibility(overlay == LiveOverlay.Settings, Modifier.align(Alignment.CenterEnd), enter = slideInHorizontally { it }, exit = slideOutHorizontally { it }) {
            SidePanel("直播设置", ui.live?.name.orEmpty(), onClose = { overlay = null }) {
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
    onCatchup: (LiveChannel, com.mytv.box.tvbox.live.EpgProgramme) -> Unit,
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
        Surface(Modifier.fillMaxHeight().width(380.dp), color = Color(0xF0141518), contentColor = Color.White) {
            Column(Modifier.safeDrawingPadding().padding(top = 8.dp)) {
                Text("频道", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleLarge)
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(ui.groups) { i, g ->
                        if (g.virtual && g.channels.isEmpty()) return@itemsIndexed
                        FilterChip(i == ui.groupIndex, { if (g.locked && g.name !in ui.unlocked) onLocked(i) else vm.selectGroup(i) }, label = {
                            Text(g.name + if (g.locked && g.name !in ui.unlocked) " 🔒" else "")
                        }, colors = contentChipColors())
                    }
                }
                channelColumn(Modifier.weight(1f))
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
                                ProgrammeRow(
                                    p, zone, now, can, replaying,
                                    onClick = { if (can && !p.isFuture(System.currentTimeMillis())) onCatchup(ch, p) },
                                    anchor = replaying || ui.playing?.catchup == null && p.contains(now),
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
