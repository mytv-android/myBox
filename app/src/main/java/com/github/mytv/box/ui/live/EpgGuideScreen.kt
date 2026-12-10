package com.github.mytv.box.ui.live

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.data.DecoderMode
import com.github.mytv.box.data.LiveKernel
import com.github.mytv.box.data.PlaybackKernel
import com.github.mytv.box.tvbox.live.EpgProgramme
import com.github.mytv.box.tvbox.live.EpgSchedule
import com.github.mytv.box.tvbox.live.LiveChannel
import com.github.mytv.box.tvbox.sniff.Sniffer
import com.github.mytv.box.ui.navigation.LivePlayerRoute
import com.github.mytv.box.ui.player.EngineOptions
import com.github.mytv.box.ui.player.KernelPlayer
import com.github.mytv.box.ui.player.rememberFsPlayerEngine
import com.github.mytv.box.ui.player.rememberPlayerEngine
import kotlinx.serialization.Serializable
import java.time.LocalDate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import androidx.compose.material3.FilterChipDefaults
import com.github.mytv.box.ui.components.GlassIconButton
import com.github.mytv.box.ui.theme.AmbientBackdrop
import com.github.mytv.box.ui.theme.AmbientShade
import com.github.mytv.box.ui.theme.GlassLevel
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.PanelShape
import com.github.mytv.box.ui.theme.glass
import com.github.mytv.box.ui.theme.glassColor
import com.github.mytv.box.ui.theme.glassPrimary

/** 节目单网格（只在直播功能内部用的子页面，设计稿 S13 平板横屏）。 */
@Serializable data class EpgGuideRoute(val liveIndex: Int) : NavKey

/** 每分钟的宽度：30 分钟一格 = 120 dp。 */
private val PerMinute: Dp = 4.dp
private const val DAY_MINUTES = 24 * 60

/**
 * 节目单网格：上半部是直播小窗和选中节目的详情，下半部是频道 × 时间的网格；横向拖动看更早或更晚，
 * 进入时自动滚到「现在」偏左 1/3。能回看的节目点一下看详情，再点「回看这一集」。
 */
@Composable
fun EpgGuideScreen(container: AppContainer, route: EpgGuideRoute, back: () -> Unit, open: (NavKey) -> Unit) {
    val vm: LiveViewModel = viewModel { LiveViewModel(container, null, route.liveIndex) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val settings = remember { container.playerSettings.settings }.collectAsStateWithLifecycle(initialValue = null).value ?: return
    val config = (container.sources.state.collectAsStateWithLifecycle().value as? ConfigState.Ready)?.config
    val sniffer = remember(config) { Sniffer.from(config) }
    val kernel = when (settings.live.kernel) {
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
    val zone = vm.zone()
    val today = vm.today()
    var date by remember { mutableStateOf(today) }
    var selected by remember { mutableStateOf<Pair<LiveChannel, EpgProgramme>?>(null) }
    val context = LocalContext.current
    var reminderTick by remember { mutableStateOf(0) }
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val now = System.currentTimeMillis()
    val dayStart = EpgSchedule.dayStart(date, zone)

    LaunchedEffect(date, scroll.maxValue) {
        if (scroll.maxValue <= 0) return@LaunchedEffect
        val minutes = if (date == today) ((now - dayStart) / 60_000).toInt() else 18 * 60
        val px = with(density) { (PerMinute * minutes).toPx() }.toInt()
        scroll.scrollTo((px - scroll.viewportSize / 3).coerceIn(0, scroll.maxValue))
    }

    val tv = LocalIsTv.current
    // 手机 / 平板（设计稿 S13）：氛围底上的大标题，画面与详情是两块圆角卡片，节目网格放在一整块玻璃里
    Box(Modifier.fillMaxSize()) {
    if (!tv) AmbientBackdrop(null, Modifier.fillMaxSize(), AmbientShade.Deep)
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.padding(horizontal = if (tv) 4.dp else 12.dp, vertical = if (tv) 4.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (tv) {
                IconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") }
                Text("节目单", style = MaterialTheme.typography.titleLarge)
            } else {
                GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", back, Modifier.padding(end = 12.dp))
                Text("节目单", style = MaterialTheme.typography.headlineMedium.copy(fontSize = 26.sp), fontWeight = FontWeight.Bold)
            }
            Text("  ${ui.live?.name.orEmpty()}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // 日期范围跟随当前分组里各频道的可回看天数（S13：不写死 7 天）
            val group = ui.groups.getOrNull(ui.groupIndex)
            val visible = group != null && (!group.locked || group.name in ui.unlocked)
            val maxDays = if (visible) group!!.channels.maxOfOrNull { vm.catchupDays(it) } ?: 0 else 0
            EpgDateRow(epgDates(today, maxDays), today, date, { date = it }, Modifier.weight(1f).padding(start = 12.dp))
        }
        // 上半部：直播小窗 + 节目详情
        Row(Modifier.fillMaxWidth().height(220.dp).padding(horizontal = if (tv) 12.dp else 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(
                Modifier.fillMaxHeight().aspectRatio(16f / 9f)
                    .then(if (tv) Modifier.background(Color.Black, RoundedCornerShape(16.dp)) else Modifier.clip(RoundedCornerShape(28.dp)).background(Color.Black)),
            ) {
                LiveVideo(vm, ui, player, fsEngine.takeIf { kernel == PlaybackKernel.FsPlayer }, settings.live, settings.render, sniffer, Modifier.fillMaxSize())
            }
            Column(
                Modifier.weight(1f).fillMaxHeight().then(if (tv) Modifier else Modifier.glass(PanelShape).padding(horizontal = 20.dp, vertical = 16.dp)),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val sel = selected
                if (sel == null) {
                    val p = ui.playing
                    Text(if (p != null) "直播 ${p.channel.name}" else "点网格里的节目看详情", style = MaterialTheme.typography.titleMedium)
                    p?.let { ui.nowNext[it.channel.name]?.now }?.let { Text(it.title, style = MaterialTheme.typography.headlineSmall) }
                } else {
                    val (ch, prog) = sel
                    val can = vm.canCatchup(ch, prog)
                    val state = when {
                        prog.isEnded(now) -> if (can) "已结束，可回看" else "已结束"
                        prog.contains(now) -> "正在播"
                        else -> "未开播"
                    }
                    Text("$state · ${ch.name}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(prog.title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${dateLabel(EpgSchedule.dateOf(prog.startMs, zone), today)} ${hmRange(prog.startMs, prog.endMs, zone)}，${prog.durationMs / 60_000} 分钟", style = MaterialTheme.typography.bodyMedium)
                    prog.desc?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (can && !prog.isFuture(now)) {
                            FilledTonalButton({ vm.catchup(ch, ch.group, prog) }) {
                                Icon(Icons.Rounded.History, null)
                                Text(if (prog.contains(now)) " 从头看" else " 回看这一集")
                            }
                        }
                        OutlinedButton({ vm.play(ch.group, ch) }) {
                            Icon(Icons.Rounded.LiveTv, null)
                            Text(" 看直播")
                        }
                        if (prog.isFuture(now)) {
                            val reminderSet = remember(ch.name, prog.startMs, reminderTick) { LiveReminders.isSet(context, ch.name, prog.startMs) }
                            OutlinedButton({
                                if (reminderSet) LiveReminders.cancel(context, ch.name, prog.startMs)
                                else LiveReminders.schedule(context, ch.name, prog.title.ifBlank { ch.name }, prog.startMs)
                                reminderTick++
                            }) {
                                Icon(if (reminderSet) Icons.Rounded.Notifications else Icons.Rounded.NotificationsNone, null)
                                Text(if (reminderSet) " 取消提醒" else " 提醒我")
                            }
                        }
                        OutlinedButton({ open(LivePlayerRoute(ui.liveIndex, ch.group, ch.name)) }) { Text("全屏") }
                    }
                }
            }
        }
        // 分组
        LazyRow(contentPadding = PaddingValues(horizontal = if (tv) 12.dp else 16.dp, vertical = if (tv) 6.dp else 10.dp), horizontalArrangement = Arrangement.spacedBy(if (tv) 6.dp else 8.dp)) {
            itemsIndexed(ui.groups) { i, g ->
                if (g.virtual && g.channels.isEmpty() || g.locked && g.name !in ui.unlocked) return@itemsIndexed
                if (tv) {
                    FilterChip(i == ui.groupIndex, { vm.selectGroup(i) }, label = { Text(g.name) })
                } else {
                    val sel = i == ui.groupIndex
                    FilterChip(
                        sel, { vm.selectGroup(i) }, label = { Text(g.name, fontWeight = if (sel) FontWeight.Bold else null) },
                        modifier = Modifier.height(38.dp), shape = RoundedCornerShape(50), border = null,
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = glassColor(GlassLevel.Regular),
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                    )
                }
            }
        }
        val channels = ui.groups.getOrNull(ui.groupIndex)?.takeIf { !it.locked || it.name in ui.unlocked }?.channels.orEmpty()
        // 时间轴 + 网格：手机上是一整块顶部圆角 32 的玻璃
        Column(
            Modifier.weight(1f).fillMaxWidth().then(
                if (tv) Modifier
                else Modifier.padding(horizontal = 8.dp).glass(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)).padding(top = 10.dp),
            ),
        ) {
        Row {
            Box(Modifier.width(150.dp))
            Row(Modifier.horizontalScroll(scroll)) {
                Box(Modifier.width(PerMinute * DAY_MINUTES).height(24.dp)) {
                    for (m in 0 until DAY_MINUTES step 30) {
                        Text(
                            "%02d:%02d".format(m / 60, m % 60), Modifier.offset(x = PerMinute * m).padding(start = 4.dp),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // 设计稿 S13：当前时间的竖线在刻度上带时间标签
                    if (date == today) {
                        val t = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalTime()
                        Text(
                            "现在 %02d:%02d".format(t.hour, t.minute),
                            Modifier.offset(x = (PerMinute * ((now - dayStart) / 60_000f) - 30.dp).coerceAtLeast(0.dp)).padding(top = 4.dp),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
        LazyColumn(Modifier.weight(1f)) {
            items(channels, key = { it.group + "|" + it.name }) { ch ->
                GuideRow(vm, ch, date, dayStart, now, scroll, selected?.second, onSelect = { selected = ch to it })
            }
        }
        }
    }
    }
}

@Composable
private fun GuideRow(
    vm: LiveViewModel,
    ch: LiveChannel,
    date: LocalDate,
    dayStart: Long,
    now: Long,
    scroll: ScrollState,
    selected: EpgProgramme?,
    onSelect: (EpgProgramme) -> Unit,
) {
    val programmes by produceState(emptyList<EpgProgramme>(), ch.name, date) { value = vm.programmesOf(ch, date) }
    val tv = LocalIsTv.current
    val days = vm.catchupDays(ch)
    val dayEnd = dayStart + DAY_MINUTES * 60_000L
    Row(Modifier.height(64.dp).padding(vertical = 2.dp)) {
        Column(Modifier.width(150.dp).fillMaxHeight().padding(horizontal = 12.dp), verticalArrangement = Arrangement.Center) {
            Text(ch.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (days > 0) "回看 $days 天" else "不可回看", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.horizontalScroll(scroll)) {
            Box(Modifier.width(PerMinute * DAY_MINUTES).fillMaxHeight()) {
                if (programmes.isEmpty()) {
                    Box(
                        Modifier.fillMaxSize().padding(2.dp)
                            .then(if (tv) Modifier.background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(10.dp)) else Modifier.glass(RoundedCornerShape(14.dp), GlassLevel.Thin))
                            .clickable { vm.play(ch.group, ch) },
                        contentAlignment = Alignment.CenterStart,
                    ) { Text("  暂无节目信息", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                }
                programmes.forEach { p ->
                    val start = p.startMs.coerceAtLeast(dayStart)
                    val end = p.endMs.coerceAtMost(dayEnd)
                    if (end <= start) return@forEach
                    val x = PerMinute * ((start - dayStart) / 60_000f)
                    val w = PerMinute * ((end - start) / 60_000f)
                    val can = days > 0 && vm.canCatchup(ch, p)
                    val live = p.contains(now)
                    val ended = p.isEnded(now)
                    val isSelected = selected?.startMs == p.startMs && selected.channel == p.channel && selected.title == p.title
                    if (!tv) {
                        // 手机（设计稿 S13 `.b7-egcell`）：正在播是主色玻璃，看过的薄一层，不能回看的只留描边，选中是 secondaryContainer + 主色描边
                        val cell = RoundedCornerShape(14.dp)
                        val c = MaterialTheme.colorScheme
                        Surface(
                            onClick = { onSelect(p) },
                            modifier = Modifier.offset(x = x).width(w).fillMaxHeight().padding(2.dp)
                                .then(
                                    when {
                                        isSelected -> Modifier
                                        live -> Modifier.glassPrimary(cell)
                                        ended && !can -> Modifier.border(1.dp, c.outlineVariant.copy(alpha = .6f), cell)
                                        ended -> Modifier.glass(cell, GlassLevel.Thin)
                                        else -> Modifier.glass(cell)
                                    },
                                )
                                .then(if (isSelected) Modifier.border(2.dp, c.primary, cell) else Modifier),
                            shape = cell,
                            color = if (isSelected) c.secondaryContainer else Color.Transparent,
                            contentColor = when {
                                isSelected -> c.onSecondaryContainer
                                live -> c.onPrimaryContainer
                                ended && !can -> c.onSurfaceVariant
                                else -> c.onSurface
                            },
                        ) {
                            Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (ended && can) Icon(Icons.Rounded.History, "可回看", Modifier.size(16.dp))
                                Text(
                                    p.title, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (live || isSelected) FontWeight.SemiBold else null, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        return@forEach
                    }
                    Surface(
                        onClick = { onSelect(p) },
                        modifier = Modifier.offset(x = x).width(w).fillMaxHeight().padding(2.dp)
                            .then(if (ended && !can) Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)) else Modifier)
                            .then(if (isSelected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp)) else Modifier),
                        shape = RoundedCornerShape(10.dp),
                        color = when {
                            live -> MaterialTheme.colorScheme.primaryContainer
                            ended && !can -> Color.Transparent
                            else -> MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                    ) {
                        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (ended && can) Icon(Icons.Rounded.History, "可回看", Modifier.size(16.dp))
                            Text(p.title, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (now in dayStart until dayEnd) {
                    Box(Modifier.offset(x = PerMinute * ((now - dayStart) / 60_000f)).width(2.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
                }
            }
        }
    }
}
