package com.github.mytv.box.ui.live

import android.content.Intent
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.github.mytv.box.data.LocalFileAccess
import com.github.mytv.box.data.LivePrefs
import com.github.mytv.box.data.RenderMode
import com.github.mytv.box.diag.AppLog
import com.github.mytv.box.tvbox.SniffPage
import com.github.mytv.box.tvbox.LocalFiles
import com.github.mytv.box.tvbox.live.EpgProgramme
import com.github.mytv.box.tvbox.live.LiveChannel
import com.github.mytv.box.tvbox.sniff.Sniffer
import com.github.mytv.box.ui.feedback.copyToClipboard
import com.github.mytv.box.ui.player.FsPlayerEngine
import com.github.mytv.box.ui.player.KernelListener
import com.github.mytv.box.ui.player.KernelPlayer
import com.github.mytv.box.ui.player.PlayerSurface
import com.github.mytv.box.ui.player.WebSniffer
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.vod.LocalPathStatus
import com.github.mytv.box.ui.vod.tvFocus
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.TextField
import androidx.compose.material3.ProgressIndicatorDefaults
import com.github.mytv.box.ui.components.GlassAlertDialog
import com.github.mytv.box.ui.components.GlassFieldShape
import com.github.mytv.box.ui.components.glassFieldColors
import com.github.mytv.box.ui.components.tvDpadExit
import com.github.mytv.box.ui.player.VideoTint
import com.github.mytv.box.ui.player.videoGlass
import com.github.mytv.box.ui.player.onVideoAccent

// ---------------------------------------------------------------------------------------------
// 直播页和直播播放页共用的零件：播放（含连接超时自动换线、网页线路嗅探）、台标、频道行、节目单列表、PIN 键盘、信息条。
// ---------------------------------------------------------------------------------------------

private val Hm = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

fun hm(ms: Long, zone: ZoneId): String = Hm.format(java.time.Instant.ofEpochMilli(ms).atZone(zone))

/**
 * 直播画面：打开 [LiveViewModel] 当前频道的当前线路；[LivePrefs.connectTimeoutSec] 内没出画面或出错就换下一条线路，
 * 全部失败停在最后一条（设计稿 S12「超时与换线」）。线路是网页（parse=1）时先嗅探。
 */
@Composable
fun LiveVideo(
    vm: LiveViewModel,
    ui: LiveUi,
    player: KernelPlayer,
    fs: FsPlayerEngine?,
    prefs: LivePrefs,
    render: RenderMode,
    sniffer: Sniffer,
    modifier: Modifier = Modifier,
) {
    val playing = ui.playing
    val context = LocalContext.current
    var tried by remember(playing?.channel?.name, playing?.catchup) { mutableIntStateOf(1) }
    var ready by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(false) }
    var openedAt by remember { mutableLongStateOf(0L) }
    val currentPlaying by rememberUpdatedState(playing)
    val media = playing?.let(vm::mediaOf)

    DisposableEffect(player) {
        val listener = object : KernelListener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) {
                    if (!ready && openedAt > 0) {
                        val p = currentPlaying
                        AppLog.i("Live", "出画面：${p?.channel?.name.orEmpty()} 线路 ${(p?.line ?: 0) + 1}/${p?.lineCount ?: 1}，用时 ${System.currentTimeMillis() - openedAt} ms")
                    }
                    ready = true
                }
            }

            override fun onError(message: String, behindLiveWindow: Boolean) {
                if (behindLiveWindow) {
                    AppLog.i("Live", "直播落后于窗口，重新准备：${currentPlaying?.channel?.name.orEmpty()}")
                    player.seekToDefaultPosition()
                    player.prepare()
                    return
                }
                val p = currentPlaying ?: return
                val url = p.catchup?.url ?: p.sniffed?.first ?: p.source?.url.orEmpty()
                AppLog.e("Live", "播放出错：${p.channel.name} 线路 ${p.line + 1}/${p.lineCount} · ${liveUrlLabel(url)} · $message")
                tried += 1
                vm.onLineFailed(message.substringBefore("，"), tried - 1)
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(player, media, playing?.attempt) {
        ready = false
        openedAt = 0
        if (media == null) {
            player.stop()
            return@LaunchedEffect
        }
        val p = playing
        val timeout = prefs.connectTimeoutSec.coerceIn(3, 60)
        AppLog.i(
            "Live",
            "打开直播：${p?.channel?.name.orEmpty()} 线路 ${(p?.line ?: 0) + 1}/${p?.lineCount ?: 1} · " +
                "${liveUrlLabel(media.url)} · ${media.format ?: "未知格式"}${if (media.live) "" else " · 回看"} · 超时 ${timeout}s",
        )
        openedAt = System.currentTimeMillis()
        player.open(media)
        // 连接超时：一段时间没出画面就换线（回看不自动换）
        delay(timeout * 1000L)
        if (!ready && media.live) {
            AppLog.w("Live", "连接超时：${p?.channel?.name.orEmpty()} 线路 ${(p?.line ?: 0) + 1}/${p?.lineCount ?: 1} · ${timeout}s 内没出画面")
            tried += 1
            vm.onLineFailed("连接超时", tried - 1)
        }
    }

    Box(modifier.background(Color.Black)) {
        PlayerSurface(player, fs, prefs.aspect, render, 1f)
        val source = playing?.source
        if (playing != null && source != null && source.parse && playing.sniffed == null && playing.catchup == null) {
            // 网页线路：后台嗅探（卡片放在画面角上）
            WebSniffer(
                listOf(SniffPage(source.url, source.headers, source.click, "网页线路")), 0, false, sniffer, source.click,
                onHit = vm::onSniffed, onPageFailed = { _, reason -> tried += 1; vm.onLineFailed(reason, tried - 1) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp).width(320.dp).graphicsLayer { alpha = 0.92f },
            )
        }
        if (playing?.failed == true) {
            Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(playing.message ?: "这个频道暂时无法播放", color = Color.White, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ tried = 1; vm.retry() }) { Text("重新连接", color = MaterialTheme.colorScheme.inversePrimary) }
                    TextButton({ copyToClipboard(context, "myBox 直播诊断", liveDiagnostics(vm, playing), "已复制诊断信息") }) {
                        Text("复制诊断", color = Color.White)
                    }
                }
            }
        } else if (buffering || (media != null && !ready)) {
            LoadingIndicator(Modifier.align(Alignment.Center).size(56.dp), color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** 失败画面上「复制诊断」的内容：频道、各线路的协议与主机、失败原因和运行日志。 */
private fun liveDiagnostics(vm: LiveViewModel, p: PlayingChannel): String = buildString {
    appendLine("myBox 直播诊断")
    appendLine("直播源：${vm.ui.value.live?.name.orEmpty()}")
    appendLine("频道：${p.channel.name} · 分组 ${p.group} · 线路 ${p.line + 1}/${p.lineCount}")
    p.channel.sources.forEachIndexed { i, s ->
        appendLine("线路 ${i + 1}：${liveUrlLabel(s.url)}${if (s.parse) "（网页）" else ""}${s.format?.let { " · $it" } ?: ""}")
    }
    appendLine("提示：${p.message.orEmpty()}")
    appendLine()
    appendLine("运行日志（最近 ${AppLog.size} 条）：")
    append(AppLog.exportText())
}

/**
 * 台标：加载中或加载失败时显示频道名前几个字。
 * 台标大多是透明 PNG（常见为白字），浅色页面用深色底板，图片出来后再收起占位文字，免得两层叠在一起。
 */
@Composable
fun ChannelLogo(url: String?, name: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val light = scheme.surface.luminance() > 0.5f
    val tile = if (light) scheme.inverseSurface else scheme.surfaceContainerLowest
    val placeholder = if (light) scheme.inverseOnSurface else scheme.onSurface
    var state by remember(url) { mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty) }
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(tile), contentAlignment = Alignment.Center) {
        if (url.isNullOrBlank() || state !is AsyncImagePainter.State.Success) {
            Text(
                name.replace(Regex("[-_ ]"), "").take(4), color = placeholder.copy(alpha = .8f), fontSize = 11.sp,
                fontWeight = FontWeight.Bold, maxLines = 1,
            )
        }
        if (!url.isNullOrBlank()) {
            AsyncImage(url, null, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit, onState = { state = it })
        }
    }
}

/**
 * 焦点反白的配色：深色底（播放器浮层、深色主题，判断依据是当前内容色够亮）用白底黑字；
 * 浅色页面用 inverseSurface，免得白底落在浅色背景上看不出来。
 */
private class FocusColors(val base: Color, val focusBg: Color, val focusFg: Color, val border: Color)

@Composable
private fun focusColors(): FocusColors {
    val base = LocalContentColor.current
    return if (base.luminance() > 0.5f) {
        FocusColors(base, Color.White, Color.Black, Color.White)
    } else {
        val scheme = MaterialTheme.colorScheme
        FocusColors(base, scheme.inverseSurface, scheme.inverseOnSurface, scheme.primary)
    }
}

/** 电视焦点三件套：放大 1.08、白色描边、反白（设计稿 tv.html）。未选中的行沿用外层内容色。 */
@Composable
fun FocusSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    shape: RoundedCornerShape = RoundedCornerShape(12.dp),
    focusRequester: FocusRequester? = null,
    onFocused: (() -> Unit)? = null,
    /** 手机上选中后的形状（设计稿 2.3：选中项变得更圆）；电视忽略。 */
    selectedShape: RoundedCornerShape? = null,
    /** 手机上选中项的底色与字色（默认主色容器）；电视忽略。 */
    selectedColors: Pair<Color, Color>? = null,
    content: @Composable (Color) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focusedCallback by rememberUpdatedState(onFocused)
    LaunchedEffect(focused) { if (focused) focusedCallback?.invoke() }
    val scale by animateFloatAsState(if (focused) 1.04f else 1f, label = "focus")
    val colors = focusColors()
    val tv = LocalIsTv.current
    val pick = selectedColors.takeIf { !tv }
    val bg = when {
        focused -> colors.focusBg
        selected -> pick?.first ?: MaterialTheme.colorScheme.primaryContainer
        else -> Color.Transparent
    }
    val fg = when {
        focused -> colors.focusFg
        selected -> pick?.second ?: MaterialTheme.colorScheme.onPrimaryContainer
        else -> colors.base
    }
    @Suppress("NAME_SHADOWING")
    val shape = if (!tv && selected && selectedShape != null) selectedShape else shape
    Surface(
        onClick = onClick,
        modifier = modifier.scale(scale).then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .then(if (focused) Modifier.border(2.dp, colors.border, shape) else Modifier),
        shape = shape, color = bg, contentColor = fg, interactionSource = interaction,
    ) { content(fg) }
}

/** 分组栏的一项：「收藏」「最近」带图标；加锁分组只显示锁，不显示频道数。 */
@Composable
fun GroupRow(group: GroupItem, selected: Boolean, unlocked: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, onFocused: (() -> Unit)? = null, focusRequester: FocusRequester? = null) {
    // 手机：46 dp 的胶囊行，选中是 secondaryContainer（设计稿 S12 `.b7-lvgrp`）
    val tv = LocalIsTv.current
    val c = MaterialTheme.colorScheme
    FocusSurface(
        onClick, modifier.fillMaxWidth().then(if (tv) Modifier else Modifier.heightIn(min = 46.dp)), selected,
        shape = if (tv) RoundedCornerShape(12.dp) else RoundedCornerShape(23.dp),
        onFocused = onFocused, focusRequester = focusRequester,
        selectedColors = c.secondaryContainer to c.onSecondaryContainer,
    ) { fg ->
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                group.virtual && group.name == "收藏" -> Icon(Icons.Rounded.Star, null, Modifier.size(18.dp).padding(end = 2.dp), tint = fg)
                group.virtual -> Icon(Icons.Rounded.History, null, Modifier.size(18.dp).padding(end = 2.dp), tint = fg)
                else -> Unit
            }
            Text(
                group.name, Modifier.weight(1f).padding(start = if (group.virtual) 6.dp else 0.dp), style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (!tv && selected) FontWeight.Bold else null, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (group.locked && !unlocked) Icon(Icons.Rounded.Lock, "加锁", Modifier.size(16.dp), tint = fg)
            else Text("${group.channels.size}", style = MaterialTheme.typography.labelMedium, color = fg.copy(alpha = .6f))
        }
    }
}

/** 频道行：频道号、台标、频道名、当前节目；正在播放的用主色容器和音浪图标标出。 */
@Composable
fun ChannelRow(
    channel: LiveChannel,
    number: String?,
    logo: String?,
    nowTitle: String?,
    playing: Boolean,
    favourite: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
) {
    // 手机：58 dp 起的行、圆角 18，正在播的变成 29 dp 的胶囊（设计稿 S12 `.b7-lvch`）
    val tv = LocalIsTv.current
    FocusSurface(
        onClick, modifier.fillMaxWidth().then(if (tv) Modifier else Modifier.heightIn(min = 58.dp)), playing,
        shape = if (tv) RoundedCornerShape(12.dp) else RoundedCornerShape(18.dp),
        onFocused = onFocused, focusRequester = focusRequester,
        selectedShape = RoundedCornerShape(29.dp),
    ) { fg ->
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (number != null) Text(number, Modifier.width(40.dp), style = MaterialTheme.typography.labelLarge, color = fg.copy(alpha = .7f))
            ChannelLogo(logo, channel.name, Modifier.size(width = 52.dp, height = 36.dp))
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(channel.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (favourite) Icon(Icons.Rounded.Star, "已收藏", Modifier.padding(start = 4.dp).size(14.dp), tint = Color(0xFFFFC107))
                }
                Text(nowTitle ?: " ", style = MaterialTheme.typography.bodySmall, color = fg.copy(alpha = .65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (playing) Icon(Icons.Rounded.GraphicEq, "正在播放", Modifier.size(18.dp), tint = fg)
        }
    }
}

/** 日期栏：往前到可回看的天数（没有回看就只有今天和明天），往后一天（设计稿 S13）。 */
fun epgDates(today: LocalDate, catchupDays: Int): List<LocalDate> {
    val past = catchupDays.coerceIn(0, 7)
    return (-past..1).map { today.plusDays(it.toLong()) }
}

/** 未选中的 Chip 文字跟外层内容色走：播放器深色浮层里是白字，浅色页面里是深色字。 */
@Composable
fun contentChipColors(): SelectableChipColors {
    val base = LocalContentColor.current
    return FilterChipDefaults.filterChipColors(labelColor = base.copy(alpha = .85f), iconColor = base.copy(alpha = .85f))
}

/** 节目单的日期 Chip 横排：「今天」排在靠后的位置，进来时和换日期后把选中的那天滚进视野。 */
@Composable
fun EpgDateRow(
    dates: List<LocalDate>,
    today: LocalDate,
    selected: LocalDate,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val index = dates.indexOf(selected).takeIf { it >= 0 } ?: dates.indexOf(today).coerceAtLeast(0)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (index - 1).coerceAtLeast(0))
    LaunchedEffect(index, dates.size) {
        val info = state.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == index }
        if (item == null || item.offset < 0 || item.offset + item.size > info.viewportEndOffset) state.animateScrollToItem((index - 1).coerceAtLeast(0))
    }
    LazyRow(modifier, state = state, contentPadding = contentPadding, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(dates) { d ->
            if (LocalIsTv.current) {
                FilterChip(d == selected, { onSelect(d) }, label = { Text(dateLabel(d, today)) }, colors = contentChipColors())
            } else {
                // 手机：没有描边的胶囊，未选中是一层随内容色走的淡底（画面上是白、页面上是深色）
                val base = LocalContentColor.current
                FilterChip(
                    d == selected, { onSelect(d) }, label = { Text(dateLabel(d, today), fontWeight = if (d == selected) FontWeight.Bold else null) },
                    shape = RoundedCornerShape(50), border = null,
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = base.copy(alpha = .1f), labelColor = base.copy(alpha = .85f),
                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                )
            }
        }
    }
}

fun dateLabel(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "今天"
    today.minusDays(1) -> "昨天"
    today.plusDays(1) -> "明天"
    else -> "周" + "一二三四五六日"[date.dayOfWeek.value - 1] + " ${date.dayOfMonth} 日"
}

/**
 * 节目单列表：已结束且可回看的带回看图标（确认直接回看）；正在播的标「从头看」；未开播的可预约（只显示铃铛）。
 * [catchupPlaying] 是正在回看的节目（第三色）。[anchor] 的那一条（正在播或正在回看）出现时滚进视野，
 * [focusOnAnchor] 时顺便拿焦点（电视上打开节目单，确认键直接落在当前节目上）。
 */
@Composable
fun ProgrammeRow(
    p: EpgProgramme,
    zone: ZoneId,
    now: Long,
    canCatchup: Boolean,
    catchupPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    anchor: Boolean = false,
    focusOnAnchor: Boolean = false,
    /** 已预约提醒（实心铃铛）。 */
    reminderSet: Boolean = false,
    /** 未开播节目的「提醒我」；null 时只显示铃铛图标。 */
    onRemind: (() -> Unit)? = null,
) {
    val live = p.contains(now)
    val tv = LocalIsTv.current
    val bring = remember { BringIntoViewRequester() }
    val requester = focusRequester ?: remember { FocusRequester() }
    LaunchedEffect(anchor, p.startMs, p.title) {
        if (!anchor) return@LaunchedEffect
        if (focusOnAnchor) runCatching { requester.requestFocus() }
        bring.bringIntoView()
    }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val colors = focusColors()
    val bg = when {
        focused -> colors.focusBg
        catchupPlaying -> MaterialTheme.colorScheme.tertiaryContainer
        live -> MaterialTheme.colorScheme.primaryContainer
        else -> Color.Transparent
    }
    val fg = when {
        focused -> colors.focusFg
        catchupPlaying -> MaterialTheme.colorScheme.onTertiaryContainer
        live -> MaterialTheme.colorScheme.onPrimaryContainer
        p.isEnded(now) && !canCatchup -> colors.base.copy(alpha = .5f)
        else -> colors.base
    }
    Surface(
        onClick = onClick, modifier = modifier.fillMaxWidth().bringIntoViewRequester(bring).focusRequester(requester),
        shape = RoundedCornerShape(if (tv) 10.dp else if (live || catchupPlaying) 22.dp else 16.dp), color = bg, contentColor = fg, interactionSource = interaction,
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 时间轴标签：开始时间和结束时间（设计稿 S13）
                Column(Modifier.width(56.dp)) {
                    Text(hm(p.startMs, zone), style = MaterialTheme.typography.labelLarge)
                    Text(hm(p.endMs, zone), style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = .6f))
                }
                Text(p.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                when {
                    catchupPlaying -> Text("回看中", style = MaterialTheme.typography.labelMedium)
                    focused && tv && canCatchup -> Text(if (live) "确认 从头看" else "确认 回看", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    live -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.GraphicEq, null, Modifier.size(16.dp))
                        Text(" 剩 ${((p.endMs - now) / 60_000).coerceAtLeast(0)} 分", style = MaterialTheme.typography.labelMedium)
                    }
                    p.isEnded(now) && canCatchup -> Icon(Icons.Rounded.History, "可回看", Modifier.size(18.dp))
                    p.isFuture(now) && onRemind != null -> IconButton(onClick = onRemind, modifier = Modifier.size(32.dp)) {
                        Icon(
                            if (reminderSet) Icons.Rounded.Notifications else Icons.Rounded.NotificationsNone,
                            if (reminderSet) "取消提醒" else "提醒我",
                            Modifier.size(18.dp),
                        )
                    }
                    p.isFuture(now) -> Icon(Icons.Rounded.NotificationsNone, "未开播", Modifier.size(18.dp))
                }
            }
            if (live) {
                LinearProgressIndicator(
                    progress = { p.progress(now) }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp, start = 56.dp).height(3.dp),
                    color = fg, trackColor = fg.copy(alpha = .2f),
                )
            }
        }
    }
}

/** 分组密码：数字键盘 + 4 位 PIN 格；输满自动校验，输错清空（设计稿 S12）。电视上用遥控器数字键直接输入。 */
@Composable
fun PinPadDialog(groupName: String, onSubmit: (String, Boolean) -> Boolean, onDismiss: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var rememberIt by remember { mutableStateOf(true) }
    var wrong by remember { mutableIntStateOf(0) }
    val shake by animateFloatAsState(if (wrong % 2 == 1) 1f else 0f, label = "shake")
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    fun press(d: String) {
        if (pin.length >= 8) return
        pin += d
        if (pin.length >= 4) {
            if (onSubmit(pin, rememberIt)) return
            if (pin.length >= 4) {
                wrong++
                pin = ""
            }
        }
    }
    val tv = LocalIsTv.current
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Lock, null) },
        title = { Text(groupName, fontWeight = if (tv) null else FontWeight.Bold) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text("输入密码后显示这个分组的频道", style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.padding(vertical = 12.dp).graphicsLayer { translationX = shake * 12.dp.toPx() * if (wrong % 4 == 1) 1 else -1 }, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(4) { i ->
                        // 手机：PIN 格是圆（设计稿 S12 `.b7-pin`）
                        val cell = if (tv) RoundedCornerShape(10.dp) else CircleShape
                        Box(
                            Modifier.size(if (tv) 40.dp else 48.dp)
                                .then(if (tv) Modifier else Modifier.background(MaterialTheme.colorScheme.onSurface.copy(alpha = .06f), cell))
                                .border(2.dp, if (i == pin.length) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = if (tv) 1f else .5f), cell),
                            contentAlignment = Alignment.Center,
                        ) { if (i < pin.length) Box(Modifier.size(12.dp).background(MaterialTheme.colorScheme.onSurface, CircleShape)) }
                    }
                }
                if (wrong > 0) Text("密码不对，再试一次", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "⌫")
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    keys.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { k ->
                                if (k.isEmpty()) Spacer(Modifier.size(64.dp, 48.dp)) else {
                                    Surface(
                                        onClick = { if (k == "⌫") pin = pin.dropLast(1) else press(k) },
                                        modifier = Modifier.size(64.dp, 48.dp).then(if (k == "1") Modifier.focusRequester(first) else Modifier),
                                        shape = RoundedCornerShape(if (tv) 12.dp else 24.dp),
                                        color = if (tv) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.onSurface.copy(alpha = .08f),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            if (k == "⌫") Icon(Icons.AutoMirrored.Rounded.Backspace, "删除") else Text(k, style = MaterialTheme.typography.titleLarge)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    Checkbox(rememberIt, { rememberIt = it })
                    Text("记住密码，以后不再询问", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onDismiss) { Text("取消") } },
        modifier = Modifier.onDigitKeys { d -> press(d.toString()) },
    )
}

/** 遥控器数字键（PIN 输入）。 */
fun Modifier.onDigitKeys(onDigit: (Int) -> Unit): Modifier = onPreviewKeyEvent { e ->
    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
    val d = digitOf(e.nativeKeyEvent.keyCode)
    if (d >= 0) {
        onDigit(d)
        true
    } else {
        false
    }
}

/** 数字键 → 0..9；不是数字键返回 -1。 */
fun digitOf(code: Int): Int = when (code) {
    in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9 -> code - android.view.KeyEvent.KEYCODE_0
    in android.view.KeyEvent.KEYCODE_NUMPAD_0..android.view.KeyEvent.KEYCODE_NUMPAD_9 -> code - android.view.KeyEvent.KEYCODE_NUMPAD_0
    else -> -1
}

/** 换台后的信息条（停留 4 秒）：台标、频道号、频道名、清晰度、线路、可回看；当前节目带进度和剩余时间，下一个节目。 */
@Composable
fun ChannelInfoBar(
    channel: LiveChannel,
    number: String,
    logo: String?,
    quality: String?,
    line: Int,
    lineCount: Int,
    lineMessage: String?,
    catchupDays: Int,
    now: EpgProgramme?,
    next: EpgProgramme?,
    zone: ZoneId,
    modifier: Modifier = Modifier,
) {
    var clock by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            clock = System.currentTimeMillis()
        }
    }
    // 手机上是画面上的 regular 玻璃（设计稿 S12 `.b7-lvinfo`）；电视保持原来的深色条
    val tv = LocalIsTv.current
    val barShape = RoundedCornerShape(if (tv) 24.dp else 28.dp)
    Surface(
        if (tv) modifier else modifier.videoGlass(barShape, VideoTint.Regular), shape = barShape,
        color = if (tv) Color(0xE6141518) else Color.Transparent, contentColor = Color.White,
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            ChannelLogo(logo, channel.name, Modifier.size(width = 96.dp, height = 64.dp))
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(number, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = .7f))
                    Text(channel.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    quality?.let { InfoTag(it) }
                    if (lineCount > 1) InfoTag("线路 ${line + 1} / $lineCount")
                    if (catchupDays > 0) InfoTag("可回看 $catchupDays 天")
                }
                lineMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.inversePrimary) }
                Spacer(Modifier.height(6.dp))
                if (now != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("正在播 ", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = .6f))
                        Text("${hm(now.startMs, zone)} ${now.title}", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("剩 ${((now.endMs - clock) / 60_000).coerceAtLeast(0)} 分", style = MaterialTheme.typography.labelMedium)
                    }
                    LinearProgressIndicator(
                        progress = { now.progress(clock) }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        color = if (tv) ProgressIndicatorDefaults.linearColor else onVideoAccent(),
                    )
                } else {
                    Text("暂无节目信息", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = .6f))
                }
                next?.let {
                    Text("接下来 ${hm(it.startMs, zone)} ${it.title}", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = .7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun InfoTag(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelMedium, color = Color.White,
        modifier = Modifier.background(Color.White.copy(alpha = .14f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/**
 * 添加直播地址（直播页空状态与设置「直播地址」共用）：m3u 或 txt（「频道名,地址」）频道列表。
 * 地址可以是网络地址，也可以是本机文件：手填的绝对路径（`/storage/emulated/0/TV/live.m3u`）、`file://`，
 * 或用系统文件选择器选的 `content://`。Android TV 的系统没有文件选择器，手填路径是唯一的本机办法；
 * 按路径读需要「所有文件访问」，所以地址栏下面直接给出授权入口（[LocalPathStatus]）。
 */
@Composable
fun AddLiveAddressDialog(onDismiss: () -> Unit, onAdd: (name: String, url: String) -> Unit) {
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var pickMessage by rememberSaveable { mutableStateOf<String?>(null) }
    val address = url.trim()
    val valid = listOf("http://", "https://").any { address.startsWith(it, ignoreCase = true) } || LocalFiles.isLocal(address)
    val localPath = LocalFiles.pathOf(address) != null
    val pickerAvailable = remember { LocalFileAccess.hasDocumentPicker(context) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val persisted = runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.isSuccess
        if (name.isBlank()) {
            val displayName = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            }.getOrNull()
            if (!displayName.isNullOrBlank()) name = displayName.substringBeforeLast('.')
        }
        url = uri.toString()
        pickMessage = if (persisted) null else "这个文件提供方不能保存长期授权，重启后可能需要重新选择"
    }
    val tv = LocalIsTv.current
    // 电视：从系统设置授权回来，授权按钮一消失，焦点会掉回地址栏、系统键盘跟着弹出来；把焦点直接交给「添加」
    val addFocus = remember { FocusRequester() }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加直播地址") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(if (tv) 8.dp else 10.dp)) {
                Text(
                    if (pickerAvailable) "m3u 或 txt（「频道名,地址」）频道列表，可填网络地址、本机文件路径，或选择本机文件。"
                    else "m3u 或 txt（「频道名,地址」）频道列表，可填网络地址或本机文件路径，例如 /storage/emulated/0/TV/live.m3u。",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (pickerAvailable) {
                    TextButton(
                        onClick = {
                            pickMessage = null
                            runCatching { picker.launch(arrayOf("*/*")) }
                                .onFailure { pickMessage = "设备上没有可用的文件选择器" }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("选择本机 .m3u / .txt 文件")
                    }
                }
                pickMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                if (tv) {
                    OutlinedTextField(
                        url, { url = it }, label = { Text("地址") }, singleLine = true,
                        isError = url.isNotBlank() && !valid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth().tvDpadExit(),
                    )
                } else {
                    // 手机：玻璃输入框（设计稿 S02 `.a7-field.glass`）
                    TextField(
                        url, { url = it }, label = { Text("地址") }, singleLine = true,
                        isError = url.isNotBlank() && !valid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(), shape = GlassFieldShape, colors = glassFieldColors(),
                    )
                }
                if (localPath) LocalPathStatus(address, onReadable = if (tv) ({ runCatching { addFocus.requestFocus() } }) else null)
                if (tv) {
                    OutlinedTextField(name, { name = it }, label = { Text("名字（可不填）") }, singleLine = true, modifier = Modifier.fillMaxWidth().tvDpadExit())
                } else {
                    TextField(
                        name, { name = it }, label = { Text("名字（可不填）") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        shape = GlassFieldShape, colors = glassFieldColors(),
                    )
                }
            }
        },
        confirmButton = {
            // 电视上两个按钮补焦点样式，遥控器看得出落点
            TextButton(
                enabled = valid, onClick = { onAdd(name, url); onDismiss() },
                modifier = if (tv) Modifier.focusRequester(addFocus).tvFocus(RoundedCornerShape(50)) else Modifier,
            ) { Text("添加") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = if (tv) Modifier.tvFocus(RoundedCornerShape(50)) else Modifier) { Text("取消") }
        },
    )
}
