package com.mytv.box.ui.live

import com.mytv.box.ui.components.LocalBottomBarInset
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.data.ConfigState
import com.mytv.box.data.DecoderMode
import com.mytv.box.data.LiveKernel
import com.mytv.box.data.PlaybackKernel
import com.mytv.box.data.PlayerSettings
import com.mytv.box.tvbox.live.LiveChannel
import com.mytv.box.tvbox.sniff.Sniffer
import com.mytv.box.ui.components.LoadingBox
import com.mytv.box.ui.components.MessageBox
import com.mytv.box.ui.navigation.AddSourceRoute
import com.mytv.box.ui.navigation.LivePlayerRoute
import com.mytv.box.ui.navigation.SourcesRoute
import com.mytv.box.ui.vod.SourceSwitchPanel
import com.mytv.box.ui.player.EngineOptions
import com.mytv.box.ui.player.KeyHints
import com.mytv.box.ui.player.KeepScreenOn
import com.mytv.box.ui.player.KernelPlayer
import com.mytv.box.ui.player.formatBehind
import com.mytv.box.ui.player.rememberFsPlayerEngine
import com.mytv.box.ui.player.rememberPlayerEngine
import com.mytv.box.ui.theme.LocalIsTv
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 直播页（设计稿 S12）：手机竖屏画面固定在顶部，下面分组与频道两栏；平板 / 横屏 / 电视三栏并排（分组、频道、画面与节目单）。
 * 点频道在这里播；点全屏（电视上按确认）进入 [LivePlayerScreen]。
 */
@Composable
fun LiveScreen(container: AppContainer, open: (NavKey) -> Unit) {
    val vm: LiveViewModel = viewModel { LiveViewModel(container) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val settingsFlow = remember { container.playerSettings.settings }
    val settings = settingsFlow.collectAsStateWithLifecycle(initialValue = null).value ?: return
    val config = (container.sources.state.collectAsStateWithLifecycle().value as? ConfigState.Ready)?.config
    val sniffer = remember(config) { Sniffer.from(config) }

    var adding by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // 手机底部导航浮在内容上（设计稿 2.2）；直播页的频道列表与预览窗还没铺到导航下面，先整体让出这一段
    Box(Modifier.fillMaxSize().padding(bottom = LocalBottomBarInset.current)) {
        when {
            ui.lives.isEmpty() -> MessageBox(
                Icons.Rounded.LiveTv, "没有直播源", "添加一个 m3u / txt 频道列表地址，或换一个带直播（lives）的订阅。",
                primary = "添加直播地址" to { adding = true },
                secondary = "管理订阅" to { open(SourcesRoute) },
            )
            else -> LiveContent(container, vm, ui, settings, sniffer, open, onAddLive = { adding = true })
        }
    }
    if (adding) {
        AddLiveAddressDialog(onDismiss = { adding = false }) { name, url -> scope.launch { container.userLives.add(name, url) } }
    }
}

@Composable
private fun LiveContent(
    container: AppContainer,
    vm: LiveViewModel,
    ui: LiveUi,
    settings: PlayerSettings,
    sniffer: Sniffer,
    open: (NavKey) -> Unit,
    onAddLive: () -> Unit,
) {
    val tv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    // 小窗也用直播内核（S12 live_play_type），与全屏页保持一致
    val prefs = settings.live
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
    var pinFor by remember { mutableStateOf<Int?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var showEpg by rememberSaveable { mutableStateOf(false) }
    // 直播源胶囊打开 S04 风格换源面板（直播 tab）
    var sourceSheet by remember { mutableStateOf(false) }
    KeepScreenOn(ui.playing != null)
    BackHandler(enabled = showEpg || searching) {
        if (showEpg) showEpg = false else {
            searching = false
            query = ""
        }
    }

    fun fullscreen(channel: LiveChannel? = null) {
        val p = ui.playing
        val ch = channel ?: p?.channel ?: return
        // 小窗正在回看这个频道：全屏后接着回看同一个节目
        val replay = p?.catchup?.programme?.startMs?.takeIf { p.channel.name == ch.name } ?: 0L
        open(LivePlayerRoute(ui.liveIndex, ch.group.ifBlank { p?.group.orEmpty() }, ch.name, replay))
    }

    fun selectGroup(i: Int) {
        val g = ui.groups.getOrNull(i) ?: return
        if (g.locked && g.name !in ui.unlocked) pinFor = i else vm.selectGroup(i)
    }

    val group = ui.groups.getOrNull(ui.groupIndex)
    val channels = remember(group, query) {
        val all = if (query.isNotBlank()) ui.groups.filter { !it.virtual && (!it.locked || it.name in ui.unlocked) }.flatMap { it.channels } else group?.channels.orEmpty()
        if (query.isBlank()) all else all.filter { it.name.contains(query, ignoreCase = true) || it.number == query }
    }
    val numbers = remember(ui.playlist) {
        val map = HashMap<String, String>()
        ui.playlist?.channels?.forEachIndexed { i, ch -> map[ch.group + "|" + ch.name] = ChannelNavigator.displayNumber(ch, i) }
        map
    }
    val zone = vm.zone()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }

    val sourceChip: @Composable () -> Unit = {
        Surface(onClick = { sourceSheet = true }, shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.secondaryContainer) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(ui.live?.name ?: "直播", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    ui.playlist?.let { Text("${it.channels.size} 个频道", style = MaterialTheme.typography.labelSmall) }
                }
                Icon(Icons.Rounded.UnfoldMore, null, Modifier.padding(start = 4.dp).size(18.dp))
            }
        }
    }

    val groupList: @Composable (Modifier) -> Unit = { m ->
        LazyColumn(m, contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            itemsIndexed(ui.groups, key = { i, g -> "$i|${g.name}" }) { i, g ->
                if (g.virtual && g.channels.isEmpty() && i != ui.groupIndex) return@itemsIndexed
                GroupRow(g, i == ui.groupIndex && query.isBlank(), g.name in ui.unlocked, { selectGroup(i) }, onFocused = if (tv) ({ if (!g.locked || g.name in ui.unlocked) vm.selectGroup(i) }) else null)
            }
        }
    }

    val channelList: @Composable (Modifier, Boolean) -> Unit = { m, showNumbers ->
        val state = rememberLazyListState()
        if (ui.loading) LoadingBox(m, "正在加载频道") else if (channels.isEmpty()) {
            Box(m, contentAlignment = Alignment.Center) {
                Text(if (group?.locked == true && group.name !in ui.unlocked) "这个分组加了锁" else if (query.isNotBlank()) "没有找到「$query」" else "这个分组没有频道", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(m, state = state, contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(channels, key = { it.group + "|" + it.name + "|" + it.number }) { ch ->
                    LaunchedEffect(ch.name) { vm.loadNowNext(ch) }
                    val nn = ui.nowNext[ch.name]
                    val playing = ui.playing?.channel?.name == ch.name
                    ChannelRow(
                        ch, if (showNumbers) numbers[ch.group + "|" + ch.name] else null, ui.live?.let { container.live.logo(it, ui.playlist, ch) },
                        nn?.now?.title, playing, vm.isFavourite(ch),
                        onClick = { if (tv || (playing && ui.playing.catchup == null)) fullscreen(ch) else vm.play(ch.group, ch) },
                        onFocused = if (tv) ({ vm.loadProgrammes(ch, vm.today()) }) else null,
                    )
                }
            }
        }
    }

    val epgColumn: @Composable (Modifier, LiveChannel?) -> Unit = { m, channel ->
        val ch = channel ?: ui.epgChannel
        Column(m) {
            if (ch != null) {
                val today = vm.today()
                val days = vm.catchupDays(ch)
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(ch.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(if (days > 0) "可回看 $days 天" else "不可回看", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                EpgDateRow(epgDates(today, days), today, ui.epgDate, { vm.loadProgrammes(ch, it) }, contentPadding = PaddingValues(horizontal = 8.dp))
                ProgrammeList(vm, ui, ch, now, Modifier.weight(1f))
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("选一个频道看节目单", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }

    val video: @Composable (Modifier) -> Unit = { m ->
        Box(m.background(Color.Black)) {
            LiveVideo(vm, ui, player, fsEngine.takeIf { kernel == PlaybackKernel.FsPlayer }, prefs, settings.render, sniffer, Modifier.fillMaxSize())
            Text(
                if (ui.playing?.catchup != null) "回看" else "直播", color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(8.dp).background(if (ui.playing?.catchup != null) MaterialTheme.colorScheme.tertiary else Color(0xFFE53935), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
            )
            if (!tv && ui.playing != null) {
                IconButton({ fullscreen() }, Modifier.align(Alignment.BottomEnd)) { Icon(Icons.Rounded.Fullscreen, "全屏", tint = Color.White) }
            }
        }
    }

    val nowPlaying: @Composable () -> Unit = {
        val p = ui.playing
        if (p != null) {
            val nn = ui.nowNext[p.channel.name]
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                ChannelLogo(ui.live?.let { container.live.logo(it, ui.playlist, p.channel) }, p.channel.name, Modifier.size(48.dp, 34.dp))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(p.channel.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    val cu = p.catchup
                    Text(
                        when {
                            cu != null -> "回看 ${cu.programme.title}"
                            nn?.now != null -> "正在播 ${nn.now!!.title}，剩 ${((nn.now!!.endMs - now) / 60_000).coerceAtLeast(0)} 分"
                            else -> "暂无节目信息"
                        },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (p.catchup != null) TextButton(vm::backToLive) { Text("回到直播") }
                IconButton({ showEpg = !showEpg; vm.loadProgrammes(p.channel, vm.today()) }) { Icon(Icons.AutoMirrored.Rounded.EventNote, "节目单") }
                IconButton({ vm.toggleFavourite(p.channel) }) {
                    Icon(if (vm.isFavourite(p.channel)) Icons.Rounded.Star else Icons.Rounded.StarBorder, "收藏", tint = if (vm.isFavourite(p.channel)) Color(0xFFFFC107) else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            p.catchup?.let { cu ->
                // 回看进度 = 节目开始 + 播放位置，暂停 / 拖动后仍准确（设计稿 S13）
                val behind = (now - (cu.programme.startMs + player.currentPosition)).coerceAtLeast(0)
                Text(
                    "回看中 ${formatBehind(behind)}", Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary,
                )
            }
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

    if (ui.error != null && ui.playlist == null) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.padding(12.dp)) { sourceChip() }
            MessageBox(Icons.Rounded.CloudOff, "直播列表加载失败", ui.error, primary = "重试" to vm::refresh)
        }
        return
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = !tv && maxWidth < 600.dp
        if (compact) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                video(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                nowPlaying()
                if (showEpg) {
                    epgColumn(Modifier.fillMaxWidth().weight(1f), ui.playing?.channel)
                } else {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (searching) {
                            OutlinedTextField(
                                query, { query = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("频道名或频道号") },
                                keyboardOptions = KeyboardOptions.Default,
                            )
                        } else {
                            sourceChip()
                            Box(Modifier.weight(1f))
                        }
                        IconButton({ searching = !searching; if (!searching) query = "" }) { Icon(Icons.Rounded.Search, "搜索频道") }
                    }
                    Row(Modifier.fillMaxWidth().weight(1f)) {
                        if (query.isBlank()) groupList(Modifier.width(112.dp).fillMaxHeight())
                        channelList(Modifier.weight(1f).fillMaxHeight(), false)
                    }
                }
            }
        } else {
            val focusFirst = remember { FocusRequester() }
            Column(Modifier.fillMaxSize().then(if (tv) Modifier.padding(start = 8.dp, end = 40.dp, top = 20.dp, bottom = 12.dp) else Modifier.statusBarsPadding())) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    sourceChip()
                    Box(Modifier.weight(1f))
                    if (!tv) {
                        IconButton({ open(EpgGuideRoute(ui.liveIndex)) }) { Icon(Icons.AutoMirrored.Rounded.EventNote, "节目单") }
                        IconButton({ searching = !searching; if (!searching) query = "" }) { Icon(Icons.Rounded.Search, "搜索频道") }
                    }
                }
                if (searching) {
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp), singleLine = true, placeholder = { Text("频道名或频道号") })
                }
                Row(Modifier.fillMaxWidth().weight(1f)) {
                    groupList(Modifier.width(if (tv) 200.dp else 180.dp).fillMaxHeight())
                    channelList(Modifier.weight(1f).fillMaxHeight(), true)
                    Column(Modifier.weight(if (tv) 1.1f else 1.2f).fillMaxHeight().padding(8.dp)) {
                        video(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black, RoundedCornerShape(16.dp)))
                        if (!tv) nowPlaying()
                        epgColumn(Modifier.fillMaxWidth().weight(1f), if (tv) ui.epgChannel else ui.playing?.channel)
                    }
                }
                if (tv) {
                    KeyHints(listOf("▲ ▼" to "选择", "◀ ▶" to "切换栏", "OK" to "全屏播放", "返回" to "侧栏"), Modifier.padding(start = 16.dp, top = 6.dp))
                }
            }
        }
    }

    if (sourceSheet) {
        // 设计稿 S04：点播 / 直播是同一个换源面板的两个页签
        SourceSwitchPanel(
            container,
            onDismiss = { sourceSheet = false },
            onSite = { key -> scope.launch { container.sources.setActiveSite(key) } },
            onManage = { sourceSheet = false; open(SourcesRoute) },
            onAdd = { sourceSheet = false; open(AddSourceRoute()) },
            startLive = true,
            onLive = { index -> sourceSheet = false; vm.selectLive(index) },
            onAddLive = { sourceSheet = false; onAddLive() },
            currentLive = ui.liveIndex,
        )
    }
}

/** 节目单列表（跟随频道与日期），可回看的点一下就回看，正在播的是「从头看」。 */
@Composable
fun ProgrammeList(vm: LiveViewModel, ui: LiveUi, channel: LiveChannel, now: Long, modifier: Modifier = Modifier) {
    val zone = vm.zone()
    val context = LocalContext.current
    var reminderTick by remember { mutableStateOf(0) }
    val state = rememberLazyListState()
    val list = ui.programmes
    LaunchedEffect(list) {
        val i = list.indexOfFirst { it.contains(System.currentTimeMillis()) }
        if (i > 0) state.scrollToItem((i - 1).coerceAtLeast(0))
    }
    when {
        ui.epgLoading && list.isEmpty() -> LoadingBox(modifier, "正在加载节目单")
        list.isEmpty() -> Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("暂无节目信息", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        else -> LazyColumn(modifier, state = state, contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(list, key = { it.startMs }) { p ->
                val can = vm.canCatchup(channel, p)
                val playingThis = ui.playing?.catchup?.programme?.startMs == p.startMs && ui.playing.channel.name == channel.name
                val reminderSet = remember(channel.name, p.startMs, reminderTick) { LiveReminders.isSet(context, channel.name, p.startMs) }
                ProgrammeRow(
                    p, zone, now, can, playingThis, onClick = {
                        if (can && !p.isFuture(System.currentTimeMillis())) vm.catchup(channel, channel.group, p)
                    },
                    reminderSet = reminderSet,
                    onRemind = if (p.isFuture(now)) ({
                        if (reminderSet) LiveReminders.cancel(context, channel.name, p.startMs)
                        else LiveReminders.schedule(context, channel.name, p.title, p.startMs)
                        reminderTick++
                    }) else null,
                )
            }
        }
    }
}
