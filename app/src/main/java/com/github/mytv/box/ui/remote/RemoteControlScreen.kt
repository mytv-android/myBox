package com.github.mytv.box.ui.remote

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.graphics.Color
import com.github.mytv.box.ui.components.GlassIconButton
import com.github.mytv.box.ui.library.common.GlassSegmented
import com.github.mytv.box.ui.library.common.heroTitleStyle
import com.github.mytv.box.ui.theme.AmbientBackdrop
import com.github.mytv.box.ui.theme.AmbientShade
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.theme.glass
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import coil3.compose.AsyncImage
import com.github.mytv.box.AppContainer
import com.github.mytv.box.remote.control.NowPlaying
import com.github.mytv.box.remote.control.RemoteCommands
import com.github.mytv.box.remote.control.RemoteDevice
import com.github.mytv.box.remote.control.RemoteKey
import com.github.mytv.box.ui.player.formatTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 手机遥控电视（设计稿 S17 推送给 myBox 之后的页面）：
 * - 遥控：正在播放（进度波浪条，点一下跳过去）、上一集 / 后退 10 秒 / 播放暂停 / 前进 10 秒 / 下一集、圆形方向盘与 OK、
 *   返回与主页、音量；选集、换源、字幕、停止。方向盘只对 myBox 有用（TVBox 类应用不支持按键）；
 * - 推送：搜索词、剪贴板、配置 / 直播源 / 弹幕源 / 链接、最近推送。
 */
@Composable
fun RemoteControlScreen(container: AppContainer, route: RemoteControlRoute, open: (NavKey) -> Unit, back: () -> Unit) {
    val hub = container.remote
    val client = hub.client
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var device by remember { mutableStateOf(RemoteDevice(route.host, route.port)) }
    var probed by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(route.tab) }
    var now by remember { mutableStateOf<NowPlaying?>(null) }
    var menu by remember { mutableStateOf(false) }
    val name = device.info?.name?.takeIf { it.isNotBlank() } ?: route.name ?: device.host

    LaunchedEffect(route.host, route.port) {
        client.device(route.host, route.port)?.let { info ->
            device = RemoteDevice(route.host, route.port, info)
            hub.cast.remember(device)
        }
        probed = true
    }
    // 遥控页每秒问一次「正在播放」（只有 myBox 回答）
    LaunchedEffect(device.isMyBox, tab) {
        if (!device.isMyBox || tab != 0) return@LaunchedEffect
        while (true) {
            now = runCatching { client.status(device) }.getOrNull()?.takeIf { it.title.isNotBlank() }
            delay(1_000)
        }
    }

    fun message(text: String) {
        scope.launch { snackbar.showSnackbar(text) }
    }

    fun key(k: RemoteKey) {
        scope.launch {
            val r = client.key(device, k)
            if (!r.ok) message(r.message())
        }
    }

    fun control(command: String, value: Long? = null) {
        scope.launch {
            val r = client.control(device, command, value)
            if (!r.ok) message(r.message()) else now = runCatching { client.status(device) }.getOrNull()?.takeIf { it.title.isNotBlank() }
        }
    }

    val tv = LocalIsTv.current
    val moreMenu: @Composable () -> Unit = {
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(
                text = { Text("在浏览器里管理文件") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) },
                onClick = {
                    menu = false
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("http://${device.address}/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        .onFailure { message("没有可用的浏览器") }
                },
            )
            DropdownMenuItem(
                text = { Text("换一台电视") }, leadingIcon = { Icon(Icons.Rounded.SwapHoriz, null) },
                onClick = { menu = false; open(NearbyTvsRoute()) },
            )
        }
    }
    val topBar: @Composable () -> Unit = {
        if (tv) {
            TopAppBar(
                navigationIcon = { IconButton(back) { Icon(Icons.Rounded.KeyboardArrowDown, "收起") } },
                title = {
                    SingleChoiceSegmentedButtonRow(Modifier.width(220.dp)) {
                        listOf("遥控", "推送").forEachIndexed { i, label ->
                            SegmentedButton(tab == i, { tab = i }, SegmentedButtonDefaults.itemShape(i, 2), label = { Text(label) })
                        }
                    }
                },
                actions = {
                    Box {
                        IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "更多") }
                        moreMenu()
                    }
                },
            )
        } else {
            // 手机（设计稿 S17 遥控页）：左边收起、中间「遥控 / 推送」玻璃分段、右边更多，都是压在氛围底上的玻璃件
            Box(Modifier.fillMaxWidth().statusBarsPadding().height(64.dp).padding(horizontal = 12.dp)) {
                GlassIconButton(Icons.Rounded.KeyboardArrowDown, "收起", onClick = back, modifier = Modifier.align(Alignment.CenterStart))
                GlassSegmented(listOf("遥控", "推送"), tab, { tab = it }, Modifier.align(Alignment.Center))
                Box(Modifier.align(Alignment.CenterEnd)) {
                    GlassIconButton(Icons.Rounded.MoreVert, "更多", onClick = { menu = true })
                    moreMenu()
                }
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
    // 手机：电视上正在放的那部的封面铺成氛围底
    if (!tv) AmbientBackdrop(now?.pic, Modifier.fillMaxSize(), AmbientShade.Deep)
    Scaffold(
        topBar = topBar,
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = if (tv) MaterialTheme.colorScheme.background else Color.Transparent,
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = if (tv) 16.dp else Space.Page, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (tab == 0) {
                if (probed && !device.isMyBox) {
                    RemoteCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("「$name」是 TVBox 类应用", style = MaterialTheme.typography.titleMedium)
                            Text("它只能接收推送（搜索词、配置、播放链接），不能用方向键遥控。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Button({ tab = 1 }) { Text("去推送") }
                        }
                    }
                } else {
                    NowPlayingCard(name, now, onSeek = { control(RemoteCommands.SEEK, it) })
                    Transport(now?.playing == true, onCommand = ::control)
                    DPadArea(::key)
                    QuickActions(::control)
                }
            } else {
                RemoteCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (tv) {
                            Icon(Icons.Rounded.Tv, null, tint = MaterialTheme.colorScheme.primary)
                        } else {
                            Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = .14f), CircleShape), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Tv, null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (device.isMyBox) "myBox，${device.address}" else "TVBox 类应用，${device.address}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton({ open(NearbyTvsRoute()) }) { Text("更换") }
                    }
                }
                PushPanel(container, device, onResult = ::message)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    }
}

/** 「正在客厅电视上播放 长夜将尽 第 7 集，光年影视 18:58 45:10」，播放时进度条是波浪。 */
@Composable
private fun NowPlayingCard(deviceName: String, now: NowPlaying?, onSeek: (Long) -> Unit) {
    var shown by remember { mutableLongStateOf(0L) }
    LaunchedEffect(now) {
        val n = now ?: return@LaunchedEffect
        val base = n.positionMs
        val start = System.currentTimeMillis()
        shown = base
        while (n.playing) {
            delay(250)
            shown = (base + System.currentTimeMillis() - start).coerceAtMost(n.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE)
        }
    }
    val tv = LocalIsTv.current
    val body: @Composable () -> Unit = {
        Column(Modifier.padding(if (tv) 16.dp else 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 手机（设计稿 S17）：绿点 +「正在客厅电视上播放」
                if (!tv && now != null) {
                    Box(Modifier.size(8.dp).background(Color(0xFF2E9D5B), CircleShape))
                    Spacer(Modifier.width(6.dp))
                }
                Text(if (now != null) "正在${deviceName}上播放" else "$deviceName 现在没有在播放", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (now == null) {
                Text("推一部片过去，或者用下面的方向键在电视上选。", style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!now.pic.isNullOrBlank()) {
                    AsyncImage(now.pic, null, Modifier.width(48.dp).height(68.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    // 手机：片名放大成宋体大标题，直接压在封面氛围底上
                    Text(
                        now.title, style = if (tv) MaterialTheme.typography.titleMedium else heroTitleStyle(),
                        fontWeight = if (tv) FontWeight.SemiBold else null, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    now.subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
            if (now.durationMs > 0) {
                val fraction = (shown.toFloat() / now.durationMs).coerceIn(0f, 1f)
                Box(
                    Modifier.fillMaxWidth().height(28.dp).pointerInput(now.durationMs) {
                        detectTapGestures { o -> onSeek((o.x / size.width * now.durationMs).toLong()) }
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    LinearWavyProgressIndicator(
                        progress = { fraction }, modifier = Modifier.fillMaxWidth(),
                        amplitude = { if (now.playing) 1f else 0f },
                    )
                }
                Row {
                    Text(formatTime(shown), style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.weight(1f))
                    Text(formatTime(now.durationMs), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
    if (tv) {
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) { body() }
    } else {
        Box(Modifier.fillMaxWidth()) { body() }
    }
}

@Composable
private fun Transport(playing: Boolean, onCommand: (String, Long?) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        IconButton({ onCommand(RemoteCommands.PREVIOUS, null) }) { Icon(Icons.Rounded.SkipPrevious, "上一集") }
        IconButton({ onCommand(RemoteCommands.SEEK_BY, -10_000) }) { Icon(Icons.Rounded.Replay10, "后退 10 秒") }
        FilledIconButton({ onCommand(RemoteCommands.TOGGLE, null) }, Modifier.size(64.dp), shape = if (playing) RoundedCornerShape(20.dp) else CircleShape) {
            Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "暂停" else "播放", Modifier.size(32.dp))
        }
        IconButton({ onCommand(RemoteCommands.SEEK_BY, 10_000) }) { Icon(Icons.Rounded.Forward10, "前进 10 秒") }
        IconButton({ onCommand(RemoteCommands.NEXT, null) }) { Icon(Icons.Rounded.SkipNext, "下一集") }
    }
}

/** 方向盘居中，左边返回 / 主页 / 菜单，右边音量。 */
@Composable
private fun DPadArea(onKey: (RemoteKey) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val press: (RemoteKey) -> Unit = { k ->
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onKey(k)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SideKey(Icons.AutoMirrored.Rounded.ArrowBack, "返回") { press(RemoteKey.BACK) }
            SideKey(Icons.Rounded.Home, "主页") { press(RemoteKey.HOME) }
            SideKey(Icons.Rounded.Menu, "菜单") { press(RemoteKey.MENU) }
        }
        DPad(press, 228.dp)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SideKey(Icons.AutoMirrored.Rounded.VolumeUp, "音量加") { press(RemoteKey.VOLUME_UP) }
            SideKey(Icons.AutoMirrored.Rounded.VolumeOff, "静音") { press(RemoteKey.MUTE) }
            SideKey(Icons.AutoMirrored.Rounded.VolumeDown, "音量减") { press(RemoteKey.VOLUME_DOWN) }
        }
    }
}

@Composable
private fun SideKey(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    // 手机：玻璃圆钮
    if (LocalIsTv.current) FilledTonalIconButton(onClick, Modifier.size(52.dp)) { Icon(icon, label) }
    else GlassIconButton(icon, label, onClick = onClick, size = 52.dp)
}

@Composable
private fun DPad(onKey: (RemoteKey) -> Unit, size: Dp) {
    // 手机（设计稿 S17）：方向盘是一整块玻璃圆盘
    Box(Modifier.size(size).clip(CircleShape).then(if (LocalIsTv.current) Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh) else Modifier.glass(CircleShape))) {
        val arrow = Modifier.size(64.dp)
        IconButton({ onKey(RemoteKey.UP) }, arrow.align(Alignment.TopCenter)) { Icon(Icons.Rounded.KeyboardArrowUp, "上", Modifier.size(36.dp)) }
        IconButton({ onKey(RemoteKey.DOWN) }, arrow.align(Alignment.BottomCenter)) { Icon(Icons.Rounded.KeyboardArrowDown, "下", Modifier.size(36.dp)) }
        IconButton({ onKey(RemoteKey.LEFT) }, arrow.align(Alignment.CenterStart)) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "左", Modifier.size(36.dp)) }
        IconButton({ onKey(RemoteKey.RIGHT) }, arrow.align(Alignment.CenterEnd)) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "右", Modifier.size(36.dp)) }
        FilledIconButton(
            { onKey(RemoteKey.OK) }, Modifier.size(size * 0.4f).align(Alignment.Center), shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary),
        ) { Text("OK", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
    }
}

/** 选集、换源、字幕、停止（停止是红色描边）。窄屏上四个并排放不下「图标 + 文字」，图标放在文字上面。 */
@Composable
private fun QuickActions(onCommand: (String, Long?) -> Unit) {
    val tv = LocalIsTv.current
    val padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 10.dp)
    // 手机（设计稿 `.gbtn`）：20 dp 圆角、半透明底的按钮，停止仍是红色描边
    val shape = RoundedCornerShape(if (tv) 16.dp else 20.dp)
    val tonal = if (tv) ButtonDefaults.filledTonalButtonColors() else ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .42f))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton({ onCommand(RemoteCommands.EPISODES, null) }, Modifier.weight(1f), shape = shape, contentPadding = padding, colors = tonal) {
            QuickLabel(Icons.AutoMirrored.Rounded.PlaylistPlay, "选集")
        }
        FilledTonalButton({ onCommand(RemoteCommands.SOURCES, null) }, Modifier.weight(1f), shape = shape, contentPadding = padding, colors = tonal) {
            QuickLabel(Icons.Rounded.SwapHoriz, "换源")
        }
        FilledTonalButton({ onCommand(RemoteCommands.SUBTITLES, null) }, Modifier.weight(1f), shape = shape, contentPadding = padding, colors = tonal) {
            QuickLabel(Icons.Rounded.Subtitles, "字幕")
        }
        OutlinedButton(
            { onCommand(RemoteCommands.STOP, null) }, Modifier.weight(1f), shape = shape, contentPadding = padding,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.error),
        ) {
            QuickLabel(Icons.Rounded.Stop, "停止")
        }
    }
}

@Composable
private fun QuickLabel(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Icon(icon, null, Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
    }
}
