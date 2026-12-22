package com.github.mytv.box.ui.live

import com.github.mytv.box.ui.components.LocalBottomBarInset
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.data.DecoderMode
import com.github.mytv.box.data.LiveKernel
import com.github.mytv.box.data.PlaybackKernel
import com.github.mytv.box.data.PlayerSettings
import com.github.mytv.box.tvbox.live.LiveChannel
import com.github.mytv.box.tvbox.sniff.Sniffer
import com.github.mytv.box.ui.components.LoadingBox
import com.github.mytv.box.ui.components.MessageBox
import com.github.mytv.box.ui.components.RequestTvFocus
import com.github.mytv.box.ui.navigation.AddSourceRoute
import com.github.mytv.box.ui.navigation.LivePlayerRoute
import com.github.mytv.box.ui.navigation.SourcesRoute
import com.github.mytv.box.ui.vod.RetryWhenReadable
import com.github.mytv.box.ui.vod.SourceSwitchPanel
import com.github.mytv.box.ui.vod.rememberStorageAccessRequest
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.ui.player.EngineOptions
import com.github.mytv.box.ui.player.KeyHints
import com.github.mytv.box.ui.player.KeepScreenOn
import com.github.mytv.box.ui.player.KernelPlayer
import com.github.mytv.box.ui.player.formatBehind
import com.github.mytv.box.ui.player.rememberFsPlayerEngine
import com.github.mytv.box.ui.player.rememberPlayerEngine
import com.github.mytv.box.ui.theme.LocalIsTv
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import androidx.compose.material3.TextField
import androidx.compose.material3.LinearProgressIndicator
import com.github.mytv.box.ui.components.GlassIconButton
import com.github.mytv.box.ui.components.GlassFieldShape
import com.github.mytv.box.ui.components.glassFieldColors
import com.github.mytv.box.ui.player.VideoGlassButton
import com.github.mytv.box.ui.theme.AmbientBackdrop
import com.github.mytv.box.ui.theme.AmbientShade
import com.github.mytv.box.ui.theme.PanelShape
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.theme.glass
import androidx.compose.foundation.layout.height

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
        AddLiveAddressDialog(onDismiss = { adding = false }) { name, url ->
            scope.launch {
                val position = container.userLives.add(name, url)
                vm.selectAddedUserLive(position)
            }
        }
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
        if (!tv) {
            // 手机：52 dp 的玻璃胶囊（设计稿 S12 `.b7-lvsrc`），左边是直播源首字的小方块
            val shape = RoundedCornerShape(26.dp)
            val c = MaterialTheme.colorScheme
            Surface(
                onClick = { sourceSheet = true }, shape = shape, color = Color.Transparent, contentColor = c.onSurface,
                modifier = Modifier.heightIn(min = 52.dp).glass(shape),
            ) {
                Row(Modifier.padding(start = 8.dp, end = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(36.dp).background(c.primaryContainer, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                        Text((ui.live?.name ?: "直").take(1), color = c.onPrimaryContainer, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    Column(Modifier.padding(start = 10.dp).widthIn(max = 220.dp)) {
                        Text("直播源", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
                        Text(
                            listOfNotNull(ui.live?.name ?: "直播", ui.playlist?.let { "${it.channels.size} 个频道" }).joinToString(" "),
                            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(Icons.Rounded.UnfoldMore, null, Modifier.padding(start = 6.dp).size(20.dp), tint = c.onSurfaceVariant)
                }
            }
        } else {
        // 电视：胶囊是遥控器能落到的地方，要有焦点样式（否则焦点落在上面时屏幕上什么都看不出来）
        Surface(
            onClick = { sourceSheet = true }, shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.tvFocus(RoundedCornerShape(50)),
        ) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(ui.live?.name ?: "直播", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    ui.playlist?.let { Text("${it.channels.size} 个频道", style = MaterialTheme.typography.labelSmall) }
                }
                Icon(Icons.Rounded.UnfoldMore, null, Modifier.padding(start = 4.dp).size(18.dp))
            }
        }
        }
    }

    val groupList: @Composable (Modifier) -> Unit = { m ->
        LazyColumn(m, contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(if (tv) 2.dp else 4.dp)) {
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
                modifier = Modifier.padding(if (tv) 8.dp else 12.dp)
                    .background(if (ui.playing?.catchup != null) MaterialTheme.colorScheme.tertiary else Color(0xFFE53935), RoundedCornerShape(if (tv) 6.dp else 50.dp))
                    .padding(horizontal = if (tv) 6.dp else 10.dp, vertical = 2.dp),
            )
            if (!tv && ui.playing != null) {
                VideoGlassButton(Icons.Rounded.Fullscreen, "全屏", { fullscreen() }, Modifier.align(Alignment.BottomEnd).padding(10.dp), size = 40.dp, iconSize = 22.dp)
            }
        }
    }

    val nowPlaying: @Composable () -> Unit = {
        val p = ui.playing
        if (p != null && !tv) {
            // 手机（设计稿 S12 竖屏）：大台标、24 sp 频道名、玻璃圆钮，下面一条 6 dp 的节目进度
            val nn = ui.nowNext[p.channel.name]
            val c = MaterialTheme.colorScheme
            Column(Modifier.fillMaxWidth().padding(start = Space.Page, end = 16.dp, top = 14.dp, bottom = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ChannelLogo(ui.live?.let { container.live.logo(it, ui.playlist, p.channel) }, p.channel.name, Modifier.size(60.dp, 42.dp))
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(p.channel.name, style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp, lineHeight = 28.sp), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val cu = p.catchup
                        Text(
                            when {
                                cu != null -> "回看 ${cu.programme.title}"
                                nn?.now != null -> "正在播 ${nn.now!!.title}"
                                else -> "暂无节目信息"
                            },
                            style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (p.catchup != null) TextButton(vm::backToLive) { Text("回到直播") }
                    GlassIconButton(Icons.AutoMirrored.Rounded.EventNote, "节目单", { showEpg = !showEpg; vm.loadProgrammes(p.channel, vm.today()) }, Modifier.padding(start = 6.dp))
                    val fav = vm.isFavourite(p.channel)
                    GlassIconButton(if (fav) Icons.Rounded.Star else Icons.Rounded.StarBorder, "收藏", { vm.toggleFavourite(p.channel) }, Modifier.padding(start = 8.dp))
                }
                val prog = nn?.now
                if (p.catchup == null && prog != null) {
                    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        LinearProgressIndicator(
                            progress = { prog.progress(now) }, modifier = Modifier.weight(1f).height(6.dp),
                            color = c.primary, trackColor = c.onSurface.copy(alpha = .14f), drawStopIndicator = {},
                        )
                        Text("剩 ${((prog.endMs - now) / 60_000).coerceAtLeast(0)} 分", Modifier.padding(start = 12.dp), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                    }
                }
                p.catchup?.let { cu ->
                    val behind = (now - (cu.programme.startMs + player.currentPosition)).coerceAtLeast(0)
                    Text("回看中 ${formatBehind(behind)}", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium, color = c.tertiary)
                }
            }
        } else if (p != null) {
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
        // 出错是因为缺读取授权：用户从系统设置的「所有文件访问」回来、路径读得动了，就自动重新加载；
        // 授权后发现文件其实不在也重新加载一次，把「没有读取权限」换成「文件不存在」
        val deniedPath = ui.live?.url?.takeIf { ui.missingStorageGrant != null }
        if (deniedPath != null) RetryWhenReadable(deniedPath, whenMissing = true) { if (vm.ui.value.error != null) vm.refresh() }
        // 电视：出错时焦点落在「重试」上，按一下下键就是「去授权」。不主动请求的话焦点停在导航栏，
        // 右键只会落到上面的直播源胶囊，再按下键又绕回导航栏，遥控器到不了这两个按钮
        val retryFocus = remember { FocusRequester() }
        RequestTvFocus(retryFocus, ui.error)
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.padding(12.dp)) { sourceChip() }
            // 手填的本机路径被系统拒绝：除了重试，直接给出「去授权」（Android TV 没有文件选择器，授权是唯一的办法）
            val request = rememberStorageAccessRequest { vm.refresh() }
            val grant = ui.missingStorageGrant
            MessageBox(
                Icons.Rounded.CloudOff, "直播列表加载失败", ui.error,
                primary = "重试" to vm::refresh,
                secondary = grant?.takeIf { it.canRequest }?.let { g -> "去授权" to { request(g) } },
                primaryModifier = Modifier.focusRequester(retryFocus),
            )
        }
        return
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // 手机 / 平板铺品牌色氛围底，分组与频道列表落在玻璃上（设计稿 S12）；电视保持原来的纯色底
        if (!tv) AmbientBackdrop(null, Modifier.fillMaxSize(), AmbientShade.Deep)
        val compact = !tv && maxWidth < 600.dp
        if (compact) {
            // 手机竖屏（设计稿 S12）：画面固定在顶部，下面分组与频道两栏；频道表是一块一直延伸到底部的玻璃
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().background(Color.Black).statusBarsPadding()) {
                    video(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                }
                nowPlaying()
                if (showEpg) {
                    epgColumn(Modifier.fillMaxWidth().weight(1f), ui.playing?.channel)
                } else {
                    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (searching) {
                            TextField(
                                query, { query = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("频道名或频道号") },
                                keyboardOptions = KeyboardOptions.Default, shape = GlassFieldShape, colors = glassFieldColors(),
                            )
                        } else {
                            Box(Modifier.weight(1f)) { sourceChip() }
                        }
                        GlassIconButton(Icons.Rounded.Search, "搜索频道", { searching = !searching; if (!searching) query = "" }, Modifier.padding(start = 10.dp))
                    }
                    Row(Modifier.fillMaxWidth().weight(1f)) {
                        if (query.isBlank()) groupList(Modifier.width(112.dp).fillMaxHeight())
                        channelList(
                            Modifier.weight(1f).fillMaxHeight().padding(start = if (query.isBlank()) 0.dp else 16.dp)
                                .glass(RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp)),
                            false,
                        )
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
                        GlassIconButton(Icons.AutoMirrored.Rounded.EventNote, "节目单", { open(EpgGuideRoute(ui.liveIndex)) })
                        GlassIconButton(Icons.Rounded.Search, "搜索频道", { searching = !searching; if (!searching) query = "" }, Modifier.padding(start = 8.dp))
                    }
                }
                if (searching) {
                    if (tv) {
                        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp), singleLine = true, placeholder = { Text("频道名或频道号") })
                    } else {
                        TextField(
                            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp), singleLine = true, placeholder = { Text("频道名或频道号") },
                            shape = GlassFieldShape, colors = glassFieldColors(),
                        )
                    }
                }
                Row(Modifier.fillMaxWidth().weight(1f)) {
                    groupList(Modifier.width(if (tv) 200.dp else 180.dp).fillMaxHeight())
                    channelList(Modifier.weight(1f).fillMaxHeight().then(if (tv) Modifier else Modifier.glass(PanelShape)), true)
                    Column(Modifier.weight(if (tv) 1.1f else 1.2f).fillMaxHeight().padding(8.dp)) {
                        video(
                            Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                                .then(if (tv) Modifier.background(Color.Black, RoundedCornerShape(16.dp)) else Modifier.clip(RoundedCornerShape(24.dp))),
                        )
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
