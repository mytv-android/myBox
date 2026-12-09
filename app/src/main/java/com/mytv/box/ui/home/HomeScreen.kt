package com.mytv.box.ui.home

import androidx.compose.material3.Button
import com.mytv.box.ui.navigation.DiscoverRoute
import com.mytv.box.ui.navigation.SearchQueryRoute
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import coil3.compose.AsyncImage
import com.mytv.box.AppContainer
import com.mytv.box.data.ColorSource
import com.mytv.box.data.ConfigPreview
import com.mytv.box.data.ConfigState
import com.mytv.box.data.HomeRec
import com.mytv.box.data.Subscription
import com.mytv.box.data.db.VodCollect
import com.mytv.box.data.db.VodRecord
import com.mytv.box.tvbox.Site
import com.mytv.box.tvbox.VodClass
import com.mytv.box.tvbox.VodItem
import com.mytv.box.ui.navigation.AddSourceRoute
import com.mytv.box.ui.scan.QrScanRoute
import com.mytv.box.ui.navigation.DetailRoute
import com.mytv.box.ui.navigation.HistoryRoute
import com.mytv.box.ui.navigation.LibraryRoute
import com.mytv.box.ui.navigation.LiveRoute
import com.mytv.box.ui.navigation.LocalDataRoute
import com.mytv.box.ui.navigation.SearchRoute
import com.mytv.box.ui.navigation.SourcesRoute
import com.mytv.box.ui.sources.EditDialog
import com.mytv.box.ui.navigation.VodPlayerRoute
import com.mytv.box.ui.remote.ConfigKind
import com.mytv.box.ui.remote.Incoming
import com.mytv.box.ui.remote.NearbyTvsRoute
import com.mytv.box.ui.theme.CoverColor
import com.mytv.box.ui.theme.LocalIsTv
import com.mytv.box.ui.theme.frosted
import com.mytv.box.ui.theme.frostedTopProgressive
import com.mytv.box.ui.vod.CardStyle
import com.mytv.box.ui.vod.CategoryPane
import com.mytv.box.ui.vod.Crumb
import com.mytv.box.ui.vod.EmptyState
import com.mytv.box.ui.vod.FilterCountBadge
import com.mytv.box.ui.vod.FolderRoute
import com.mytv.box.ui.vod.HomeSkeleton
import com.mytv.box.ui.vod.InlineError
import com.mytv.box.ui.vod.NoticeCard
import com.mytv.box.ui.vod.OfflineBanner
import com.mytv.box.ui.vod.SiteAvatar
import com.mytv.box.ui.vod.SourceSwitchPanel
import com.mytv.box.ui.vod.Tone
import com.mytv.box.ui.vod.VodCard
import com.mytv.box.ui.vod.WidthClass
import com.mytv.box.ui.vod.changedFilterCount
import com.mytv.box.ui.vod.filterDefaults
import com.mytv.box.ui.vod.gridCellsFor
import com.mytv.box.ui.vod.remarksLabel
import com.mytv.box.ui.vod.scoreOf
import com.mytv.box.ui.vod.styleOf
import com.mytv.box.ui.vod.tvFocus
import com.mytv.box.ui.vod.widthClass
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** 首页入口（设计稿 S01–S03）：按配置状态显示闪屏、欢迎页、加载过程、错误页或站点首页。 */
@Composable
fun HomeScreen(container: AppContainer, open: (NavKey) -> Unit) {
    val context = LocalContext.current
    val vm: HomeViewModel = viewModel { HomeViewModel(container, context.applicationContext) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val discoverEnabled by remember { container.settings.settings.map { it.discover.enabled }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(true)
    var panel by rememberSaveable { mutableStateOf(false) }
    var panelSpeed by remember { mutableStateOf(false) }
    var push by rememberSaveable { mutableStateOf(false) }
    val apiHistory by container.vodPrefs.apiHistory.collectAsState(emptyList())
    val scope = rememberCoroutineScope()
    val openPanel: (Boolean) -> Unit = { speed -> panelSpeed = speed; panel = true }
    // 设计稿 S02：电视欢迎页收到推送时，左侧换成预检结果（只在还没有任何仓库时做）
    val pending by container.remote.pending.collectAsState(emptyList())
    val pushed = remember(pending) {
        pending.filterIsInstance<Incoming.Confirm>().firstOrNull { it.change.kind == ConfigKind.Vod }
    }
    var pushedPreview by remember { mutableStateOf<ConfigPreview?>(null) }
    var previewedUrl by remember { mutableStateOf<String?>(null) }
    // S20：配置加载失败时就地改地址（复用源中心的编辑对话框）
    var editingConfig by remember { mutableStateOf<Subscription?>(null) }
    LaunchedEffect(pushed?.id, ui.subscriptions.isEmpty()) {
        val p = pushed
        when {
            p == null || ui.subscriptions.isNotEmpty() -> { pushedPreview = null; previewedUrl = null }
            p.change.url != previewedUrl -> {
                previewedUrl = p.change.url
                pushedPreview = null
                pushedPreview = container.sources.preview(p.change.url)
            }
        }
    }

    when (val cfg = ui.config) {
        is ConfigState.Ready -> HomeReady(container, ui, vm, open, openPanel, discoverEnabled)
        else -> when {
            !ui.restored -> SplashScreen()
            cfg is ConfigState.Loading -> ConfigLoadingScreen(
                ui.progress, ui.subscription?.name ?: cfg.url,
                onHistory = { open(HistoryRoute) }, onSwitch = { openPanel(false) },
            )
            cfg is ConfigState.Failed -> {
                val meta = ui.metas[cfg.url]
                val lines = container.sources.decodeLines(meta?.linesJson ?: "[]")
                val currentLine = meta?.activeLine ?: cfg.url
                ConfigErrorScreen(
                    failure = ui.failure, url = cfg.url, fallbackMessage = cfg.message, meta = meta, hasCache = ui.hasCache,
                    onUseCache = vm::useCache, onRetry = vm::reloadConfig,
                    onSwitch = { if (ui.subscriptions.size > 1) openPanel(false) else open(SourcesRoute) },
                    onEditKey = { open(AddSourceRoute(cfg.url.substringBefore(";pk;") + ";pk;")) },
                    onKey = { key ->
                        val sub = ui.subscription
                        if (sub != null) {
                            val base = sub.url.substringBefore(";pk;")
                            scope.launch { container.sources.updateSubscription(sub, sub.name, base + ";pk;" + key) }
                        } else {
                            open(AddSourceRoute(cfg.url.substringBefore(";pk;") + ";pk;" + key))
                        }
                    },
                    nextLine = lines.firstOrNull { it.url != currentLine },
                    onNextLine = { lines.firstOrNull { it.url != currentLine }?.let(vm::selectLine) },
                    onEditUrl = ui.subscription?.let { sub -> { editingConfig = sub } },
                    online = !ui.offline,
                    retries = ui.configRetries,
                )
            }
            ui.subscriptions.isEmpty() -> if (ui.hasLibrary) {
                // 只添加了媒体服务器 / 网盘、没有点播配置：首页以媒体库为主（设计稿 S02「跳过」）
                LibraryHome(ui, open) { open(AddSourceRoute()) }
            } else WelcomeScreen(
                onInput = { open(AddSourceRoute()) }, onScan = { open(QrScanRoute) }, onPush = { push = true }, onLibrary = { open(LibraryRoute) },
                onRestore = { open(LocalDataRoute) }, history = apiHistory,
                onAdd = { url -> scope.launch { container.sources.addSubscription("", url) } },
                push = pushed, preview = pushedPreview,
                onConfirmPush = { pushed?.let { container.remote.accept(it) } },
            )
            else -> EmptyState(
                Icons.Rounded.Inventory2, "选一个仓库开始",
                "已经添加了 ${ui.subscriptions.size} 个配置，选一个加载。",
                shape = MaterialShapes.Cookie9Sided,
                primary = "选择仓库" to { openPanel(false) }, secondary = "添加配置" to { open(AddSourceRoute()) },
            )
        }
    }

    if (panel) {
        SourceSwitchPanel(
            container, onDismiss = { panel = false; panelSpeed = false },
            onSite = { vm.selectSite(it) }, onManage = { open(SourcesRoute) }, onAdd = { open(AddSourceRoute()) },
            speedTestOnOpen = panelSpeed,
            // 设计稿 S04：同一个面板的「直播」页签；选中直播源后直接进直播页
            onLive = { index -> container.live.rememberLiveIndex(index); open(LiveRoute) },
            onScan = { open(QrScanRoute) },
        )
    }
    if (push) PushDialog { push = false }
    editingConfig?.let { sub ->
        EditDialog(sub, onDismiss = { editingConfig = null }) { name, url ->
            editingConfig = null
            scope.launch { container.sources.updateSubscription(sub, name, url) }
        }
    }
}

/** 片子卡片点击：文件夹进下一级、带 action 的交给站点、其余进详情。 */
private fun openItem(vm: HomeViewModel, open: (NavKey) -> Unit, site: Site, item: VodItem, cls: VodClass?) {
    vm.recRoute(item)?.let { open(it); return }
    when {
        item.isFolder -> open(FolderRoute(site.key, listOfNotNull(cls?.let { Crumb(it.typeId, it.typeName) }, Crumb(item.vodId, item.vodName))))
        !item.action.isNullOrBlank() -> vm.runAction(site.key, item.action!!)
        else -> open(DetailRoute(site.key, item.vodId, item.vodName, item.vodPic))
    }
}

private fun resume(open: (NavKey) -> Unit, r: VodRecord) =
    open(VodPlayerRoute(r.sourceKey, r.vodId, r.vodName, r.vodPic, r.flag, r.episodeIndex))

@Composable
private fun HomeReady(
    container: AppContainer,
    ui: HomeUiState,
    vm: HomeViewModel,
    open: (NavKey) -> Unit,
    openPanel: (Boolean) -> Unit,
    showDiscover: Boolean,
) {
    val snackbar = remember { SnackbarHostState() }
    val tv = LocalIsTv.current
    LaunchedEffect(vm) {
        vm.events.collect { e ->
            when (e) {
                is HomeEvent.Message -> snackbar.showSnackbar(e.text, withDismissAction = true)
                is HomeEvent.SiteSwitched -> {
                    val r = snackbar.showSnackbar("已切换到「${e.name}」", actionLabel = "撤销", duration = SnackbarDuration.Short)
                    if (r == SnackbarResult.ActionPerformed) vm.selectSite(e.previousKey, announce = false)
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        if (vm.consumeSourceTip()) {
            snackbar.showSnackbar(
                if (tv) "按遥控器的菜单键随时切换站点与仓库" else "点源胶囊切换站点；左右滑动在最近用过的站点间切换",
                withDismissAction = true, duration = SnackbarDuration.Long,
            )
        }
    }
    val site = ui.site
    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyUp) return@onPreviewKeyEvent false
            when (e.key) {
                Key.Menu -> { openPanel(false); true }
                Key.ChannelUp -> { vm.cycleSite(false); true }
                Key.ChannelDown -> { vm.cycleSite(true); true }
                else -> false
            }
        },
    ) {
        if (site == null) {
            if (ui.hasLibrary) {
                // 设计稿 S02「跳过」：只添加了媒体服务器或网盘时，首页以媒体库为主，不显示点播分类入口
                LibraryHome(ui, open)
            } else {
                EmptyState(
                    Icons.Rounded.SearchOff, "没有可用的站点",
                    "这份配置里的站点当前版本都不支持，或者都被隐藏了。换一个仓库，或在源中心里打开隐藏的站点。",
                    tone = Tone.Neutral, primary = "切换仓库" to { openPanel(false) }, secondary = "源中心" to { open(SourcesRoute) },
                )
            }
        } else if (tv) {
            TvHome(container, ui, vm, site, open, openPanel)
        } else {
            PhoneHome(container, ui, vm, site, open, openPanel, showDiscover)
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 8.dp))
    }
}

/**
 * 只有媒体服务器 / 网盘时的首页（设计稿 S02「跳过」）：以媒体库为主，点播分类入口隐藏。
 * 不依赖任何点播站点，点卡片直接进入媒体库。
 */
@Composable
private fun LibraryHome(ui: HomeUiState, open: (NavKey) -> Unit, onAddSource: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = if (LocalIsTv.current) 64.dp else 24.dp, vertical = if (LocalIsTv.current) 40.dp else 32.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("媒体库", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "这份配置里没有点播站点。已经连接的服务器和网盘可以直接播放，不需要再添加片源。",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp, bottom = 24.dp).widthIn(max = 560.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            LibraryEntry(Icons.Rounded.Dns, "Emby / Jellyfin", "${ui.embyCount} 个服务器", Modifier.weight(1f)) { open(LibraryRoute) }
            LibraryEntry(Icons.Rounded.Cloud, "NAS 与网盘", "${ui.driveCount} 个位置", Modifier.weight(1f)) { open(LibraryRoute) }
        }
        if (onAddSource != null) {
            TextButton(onClick = onAddSource, modifier = Modifier.padding(top = 16.dp).tvFocus(RoundedCornerShape(50))) {
                Text("添加点播配置")
            }
        }
    }
}

@Composable
private fun LibraryEntry(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    Surface(onClick = onClick, shape = shape, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = modifier.tvFocus(shape, 1.03f)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ------------------------------------------------------------------------------------- 手机 / 平板

@Composable
private fun PhoneHome(
    container: AppContainer,
    ui: HomeUiState,
    vm: HomeViewModel,
    site: Site,
    open: (NavKey) -> Unit,
    openPanel: (Boolean) -> Unit,
    showDiscover: Boolean,
) {
    val haze = rememberHazeState()
    val density = LocalDensity.current
    var topHeight by remember { mutableIntStateOf(0) }
    val topDp = with(density) { topHeight.toDp() }
    // 每个站点 / 每个分类各自保留滚动位置（设计稿 S04 撤销切换、S06 分类左右滑动）
    val feedStates = remember { HashMap<String, LazyGridState>() }
    val feedState = feedStates.getOrPut(site.key) { LazyGridState() }
    val gridStates = remember { HashMap<String, LazyGridState>() }
    val scrolled by remember(feedState) { derivedStateOf { feedState.firstVisibleItemIndex > 0 || feedState.firstVisibleItemScrollOffset > 200 } }
    val showHero = ui.tab == 0
    // 分类筛选面板：首次进入分类时展开，收起后本次会话记住（设计稿 S06）
    var filtersOpen by rememberSaveable { mutableStateOf(true) }

    Box(Modifier.fillMaxSize()) {
        PullToRefreshBox(isRefreshing = ui.refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().hazeSource(haze)) {
                when {
                    ui.tab == 0 -> RecommendFeed(container, ui, vm, site, open, { openPanel(false) }, feedState, topDp)
                    else -> CategoryPager(
                        ui = ui, vm = vm, site = site, open = open, openPanel = openPanel,
                        states = gridStates, topDp = topDp,
                        filtersOpen = filtersOpen, onFiltersToggle = { filtersOpen = !filtersOpen },
                    )
                }
            }
        }
        // 顶栏：源胶囊 + 投屏/头像 + 玻璃分类 chips；推荐页顶部压在 Hero 上（渐进模糊），滚动后换成磨砂
        val onImage = showHero && !scrolled && ui.homeItems.isNotEmpty()
        Column(
            Modifier.fillMaxWidth()
                .then(
                    when {
                        !showHero || scrolled -> Modifier.frosted(haze)
                        onImage -> Modifier.frostedTopProgressive(haze)
                        else -> Modifier.background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.surface.copy(alpha = .7f), Color.Transparent)))
                    },
                )
                .onSizeChanged { topHeight = it.height },
        ) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            OfflineBanner(ui.offline)
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                SourceCapsule(ui, onImage, onClick = { openPanel(false) }, onLongClick = { openPanel(true) }, onSwipe = vm::cycleSite, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.weight(1f))
                val iconTint = if (onImage) Color.White else MaterialTheme.colorScheme.onSurface
                // 发现（S24）：手机顶栏入口；不增加第六个底部导航，搜索仍保留原来的一级入口。
                if (showDiscover) {
                    IconButton(onClick = { open(DiscoverRoute()) }) {
                        Icon(Icons.Rounded.Explore, "发现", tint = iconTint)
                    }
                }
                if (showHero) {
                    // 设计稿 S03：顶栏右侧是投屏；搜索和「我的」在底部导航
                    IconButton(onClick = { open(NearbyTvsRoute()) }) {
                        Icon(Icons.Rounded.Cast, "投屏到电视", tint = iconTint)
                    }
                } else {
                    IconButton(onClick = { open(SearchRoute) }) {
                        Icon(Icons.Rounded.Search, "搜索", tint = iconTint)
                    }
                }
            }
            if (ui.classes.isNotEmpty()) {
                val chipState = rememberLazyListState()
                LaunchedEffect(ui.tab, ui.classes.size) { chipState.animateScrollToItem(ui.tab.coerceIn(0, ui.classes.size)) }
                LazyRow(
                    state = chipState,
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp),
                ) {
                    item(key = "#rec") { HomeChip(onImage = onImage, selected = ui.tab == 0, onClick = { vm.selectTab(0) }) { Text("推荐") } }
                    itemsIndexed(ui.classes, key = { _, c -> c.typeId }) { i, cls ->
                        val active = ui.tab == i + 1
                        val groups = ui.filters[cls.typeId].orEmpty()
                        val st = ui.category(cls.typeId)
                        val changed = if (st.filters.isEmpty()) 0 else changedFilterCount(groups, st.filters, filterDefaults(groups))
                        val canFilter = groups.isNotEmpty()
                        HomeChip(
                            onImage = onImage, selected = active,
                            // 已选中的分类再点一次展开 / 收起筛选（设计稿 S06「点入口或当前分类标签均可展开」）
                            onClick = { if (active && canFilter) filtersOpen = !filtersOpen else vm.selectTab(i + 1) },
                        ) {
                            if (cls.folder) Icon(Icons.Rounded.Folder, null, Modifier.size(16.dp))
                            Text(cls.typeName)
                            if (canFilter && (active || changed > 0)) Icon(Icons.Rounded.Tune, null, Modifier.size(14.dp))
                            if (changed > 0) FilterCountBadge(changed)
                            if (active && canFilter) Icon(if (filtersOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, Modifier.size(16.dp))
                        }
                    }
                }
            } else {
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

/**
 * 分类页（设计稿 S06）：手机 / 平板在分类之间左右滑动切换，每个分类保留自己的筛选与滚动位置。
 * 分类 Tab 与 pager 双向同步：点上面 Chip 会滚动到对应页，滑到某一页也会选中对应 Chip。
 */
@Composable
private fun CategoryPager(
    ui: HomeUiState,
    vm: HomeViewModel,
    site: Site,
    open: (NavKey) -> Unit,
    openPanel: (Boolean) -> Unit,
    states: HashMap<String, LazyGridState>,
    topDp: androidx.compose.ui.unit.Dp,
    filtersOpen: Boolean,
    onFiltersToggle: () -> Unit,
) {
    val classes = ui.classes
    if (classes.isEmpty()) return
    val initial = (ui.tab - 1).coerceIn(0, classes.lastIndex)
    val pager = rememberPagerState(initialPage = initial) { classes.size }
    // Chip → pager
    LaunchedEffect(ui.tab, classes.size) {
        val target = (ui.tab - 1).coerceIn(0, classes.lastIndex)
        if (pager.currentPage != target) pager.animateScrollToPage(target)
    }
    // pager → Chip
    LaunchedEffect(pager.settledPage, classes.size) {
        val target = pager.settledPage + 1
        if (ui.tab != target) vm.selectTab(target)
    }
    HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
        val cls = classes[page]
        val state = states.getOrPut("${site.key}|${cls.typeId}") { LazyGridState() }
        val groups = ui.filters[cls.typeId].orEmpty()
        CategoryPane(
            state = ui.category(cls.typeId),
            groups = groups,
            // 以源实际返回的 filters 为准：配置里的 filterable 常被爬虫站点写成 0，
            // 但 homeContent 仍带完整筛选（如豆瓣类爬虫）
            filterable = groups.isNotEmpty(),
            onFilter = { k, v -> vm.setFilter(cls.typeId, k, v) },
            onReset = { vm.resetFilters(cls.typeId) },
            onLoadMore = { vm.loadMore(cls.typeId) },
            onRetry = { vm.loadCategory(cls.typeId, reset = true) },
            onItem = { openItem(vm, open, site, it, cls) },
            contentPadding = PaddingValues(top = topDp, bottom = 16.dp),
            gridState = state,
            forceList = if (cls.folder) true else null,
            onOtherSites = { openPanel(false) },
            filtersExpanded = filtersOpen,
            onFiltersToggle = onFiltersToggle,
            title = cls.typeName,
            siteName = site.name,
            viewToggle = true,
        )
    }
}

/**
 * 源胶囊（设计稿 S03 / S04）：显示「仓库 + 线路」和「站点」两级。点按打开切源面板；
 * 左右滑动在最近 3 个站点间切换；长按直接测速。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SourceCapsule(ui: HomeUiState, onImage: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, onSwipe: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    var drag by remember { mutableStateOf(0f) }
    var flash by remember { mutableStateOf(false) }
    val border by animateFloatAsState(if (flash) 1f else 0f, label = "capsuleFlash")
    LaunchedEffect(ui.site?.key) { if (ui.site != null) { flash = true; delay(700); flash = false } }
    val threshold = with(density) { 48.dp.toPx() }
    val shape = RoundedCornerShape(50)
    val entry = ui.siteEntry
    Surface(
        shape = shape,
        color = if (onImage) Color.Black.copy(alpha = .35f) else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (onImage) Color.White else MaterialTheme.colorScheme.onSurface,
        modifier = modifier
            .border(BorderStroke(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = border)), shape)
            .clip(shape)
            .pointerInputSwipe(threshold, onDrag = { drag = it }, onSwipe = onSwipe)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(Modifier.padding(start = 6.dp, end = 12.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            // 设计稿 S04：头像按站点类型形变（仓库 / 媒体服务器 / 网盘 / 直播用不同形状）
            SiteAvatar(
                name = ui.site?.name ?: "?", key = ui.site?.key ?: "", size = 34.dp,
                health = when {
                    entry?.latencyMs != null -> true
                    entry?.failed == true -> false
                    else -> null
                },
                kind = entry?.kind,
            )
            Spacer(Modifier.width(8.dp))
            Column(Modifier.widthIn(max = 220.dp)) {
                val repo = listOfNotNull(ui.subscription?.name, ui.lineName).joinToString(" ")
                if (repo.isNotEmpty()) Text(repo, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = LocalContentColorAlpha())
                Text(ui.site?.name ?: "选择站点", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Rounded.UnfoldMore, null, Modifier.size(18.dp))
            // 最近 3 个站点的位置圆点（设计稿 S03 sp-swipe）
            if (ui.recentSites.size > 1) {
                Spacer(Modifier.width(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                    val current = ui.recentSites.indexOfFirst { it.key == ui.site?.key }
                    ui.recentSites.forEachIndexed { i, _ ->
                        val on = i == current
                        Box(
                            Modifier.height(4.dp).width(if (on) 12.dp else 4.dp).clip(RoundedCornerShape(2.dp))
                                .background(if (on) MaterialTheme.colorScheme.primary else if (onImage) Color.White.copy(alpha = .45f) else MaterialTheme.colorScheme.outline),
                        )
                    }
                }
            }
        }
    }
    // 滑动中提示前后站点
    if (abs(drag) > threshold / 2 && ui.recentSites.size > 1) {
        val list = ui.recentSites
        val i = list.indexOfFirst { it.key == ui.site?.key }.coerceAtLeast(0)
        val next = list[(i + if (drag < 0) 1 else list.size - 1) % list.size]
        Text("→ ${next.site.name}", style = MaterialTheme.typography.labelSmall, color = if (onImage) Color.White else MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun LocalContentColorAlpha(): Color = androidx.compose.material3.LocalContentColor.current.copy(alpha = .75f)

/** 分类 chip（设计稿 S03）：32dp 高、圆角 8；Hero 上是玻璃质感，选中纯白底黑字，非 Hero 用描边 / secondaryContainer。 */
@Composable
private fun HomeChip(onImage: Boolean, selected: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Surface(
        onClick = onClick, shape = shape,
        color = when {
            selected && onImage -> Color.White
            selected -> MaterialTheme.colorScheme.secondaryContainer
            onImage -> Color.White.copy(alpha = .12f)
            else -> Color.Transparent
        },
        contentColor = when {
            selected && onImage -> Color(0xFF111111)
            selected -> MaterialTheme.colorScheme.onSecondaryContainer
            onImage -> Color.White
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        border = if (!selected && !onImage) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
    ) {
        Row(Modifier.height(32.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium)) {
                content()
            }
        }
    }
}

private fun Modifier.pointerInputSwipe(threshold: Float, onDrag: (Float) -> Unit, onSwipe: (Boolean) -> Unit): Modifier =
    this.pointerInput(Unit) {
        var total = 0f
        detectHorizontalDragGestures(
            onDragStart = { total = 0f },
            onDragEnd = {
                if (abs(total) > threshold) onSwipe(total < 0)
                total = 0f
                onDrag(0f)
            },
            onDragCancel = { total = 0f; onDrag(0f) },
        ) { change, amount ->
            change.consume()
            total += amount
            onDrag(total)
        }
    }

/** 推荐页：Hero 轮播 + 公告 + 继续观看 + 站点推荐网格。 */
@Composable
private fun RecommendFeed(
    container: AppContainer,
    ui: HomeUiState,
    vm: HomeViewModel,
    site: Site,
    open: (NavKey) -> Unit,
    openPanel: () -> Unit,
    state: LazyGridState,
    topDp: androidx.compose.ui.unit.Dp,
) {
    val width = widthClass()
    val continueList = remember(ui.history, ui.ready, ui.hidden) { ui.history.continueWatching(vm::hasSite, ui.hidden) }
    val style = styleOf(ui.homeItems)
    // Hero 取前 5 条；推荐不足 6 条时全部放进下面的网格，不单独做 Hero
    val hero = if (ui.homeItems.size > 5 && !style.isList) ui.homeItems.take(5) else emptyList()
    val restItems = ui.homeItems.drop(hero.size)
    // 设计稿 S05：关掉壁纸、又没有 Hero 时，用当前封面算出的主题色铺渐变背景
    val context = LocalContext.current
    LaunchedEffect(hero.isEmpty(), ui.wallpaper, ui.homeItems.firstOrNull()?.vodPic) {
        if (!hero.isEmpty() || ui.wallpaper != null) return@LaunchedEffect
        val pic = ui.homeItems.firstOrNull()?.vodPic?.takeIf(String::isNotBlank) ?: return@LaunchedEffect
        if (container.settings.settings.first().colorSource != ColorSource.Cover) return@LaunchedEffect
        CoverColor.load(context, pic)?.let { container.settings.setCoverSeed(it) }
    }
    if (ui.homeLoading && ui.homeItems.isEmpty()) {
        Column(Modifier.fillMaxSize()) {
            HomeSkeleton(heroHeight = if (width == WidthClass.Compact) 420 else 320)
        }
        return
    }
    // 整页都拿不到内容时用整页错误（设计稿 S20），不再只剩一条行内错误；默认动作是换个站点。
    if (ui.homeError != null && ui.homeItems.isEmpty() && ui.homeLoaded) {
        EmptyState(
            Icons.Rounded.CloudOff, "「${site.name}」首页没加载出来", ui.homeError,
            tone = Tone.Error,
            primary = "重试" to vm::retryHome,
            secondary = "换个站点" to openPanel,
        )
        return
    }
    if (hero.isEmpty()) {
        val c = MaterialTheme.colorScheme
        Box(Modifier.fillMaxSize()) {
            if (ui.wallpaper != null) {
                AsyncImage(ui.wallpaper, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(topDp + 280.dp), alpha = .55f)
            } else if (!ui.homeLoading) {
                // 设计稿 S05：关掉配置壁纸后不再铺纯表面色，用封面取色的渐变（主题色由当前海报的种子色驱动）
                Box(
                    Modifier.fillMaxWidth().height(topDp + 320.dp).background(
                        Brush.verticalGradient(
                            0f to c.primaryContainer.copy(alpha = .55f),
                            0.55f to c.tertiaryContainer.copy(alpha = .28f),
                            1f to c.surface,
                        ),
                    ),
                )
            }
            Box(Modifier.fillMaxWidth().height(topDp + 280.dp).background(Brush.verticalGradient(0f to Color.Transparent, 1f to c.surface)))
        }
    }
    LazyVerticalGrid(
        state = state,
        columns = gridCellsFor(style),
        contentPadding = PaddingValues(bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "#hero") {
            if (hero.isNotEmpty() && !style.isList) {
                HeroPager(container, hero, site, ui.history, width, topDp, open, vm::recRoute)
            } else {
                Spacer(Modifier.height(topDp + 8.dp))
            }
        }
        if (ui.homeError != null) item(span = { GridItemSpan(maxLineSpan) }, key = "#error") {
            Box(Modifier.padding(horizontal = 16.dp)) {
                InlineError("「${site.name}」首页没加载出来", ui.homeError, vm::retryHome)
            }
        }
        if (ui.notices.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }, key = "#notice") {
            NoticeCard(
                ui.subscription?.name?.let { "$it 的公告" } ?: "配置公告", ui.notices,
                onNever = { vm.dismissNotice(true) }, onClose = { vm.dismissNotice(false) },
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        if (continueList.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "#continue") {
                Column {
                    SectionHeader("继续观看", "全部") { open(HistoryRoute) }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                        items(continueList, key = { it.id }) { r ->
                            ContinueCard(r, Modifier.width(if (width == WidthClass.Compact) 220.dp else 260.dp), onClick = { resume(open, r) }, onLongClick = {
                                open(DetailRoute(r.sourceKey, r.vodId, r.vodName, r.vodPic))
                            })
                        }
                    }
                }
            }
        }
        if (restItems.isNotEmpty()) {
            // 「更多」：站点推荐进分类浏览全部；观看历史进记录页；豆瓣热榜没有下一级，不给入口
            val more: (() -> Unit)? = when {
                ui.recSource == HomeRec.History -> ({ open(HistoryRoute) })
                ui.recSource == HomeRec.Source && ui.classes.isNotEmpty() -> ({ vm.selectTab(1) })
                else -> null
            }
            item(span = { GridItemSpan(maxLineSpan) }, key = "#recHeader") {
                SectionHeader(ui.recHeader(), if (more != null) "更多" else null, more)
            }
            if (style.isList) {
                itemsIndexed(restItems, key = { i, it -> "rec#${it.vodId}#$i" }) { _, item ->
                    VodCard(item, onClick = { openItem(vm, open, site, item, null) }, style = style, modifier = Modifier.padding(horizontal = gridHorizontal))
                }
            } else {
                // 设计稿 S03：站点推荐是横排卡片行（shelf），卡片形状由 style 决定
                item(span = { GridItemSpan(maxLineSpan) }, key = "#recShelf") {
                    val cardWidth = when {
                        style.ratio >= 1.2f -> 200.dp
                        style.isOval -> 96.dp
                        width == WidthClass.Compact -> 112.dp
                        else -> 132.dp
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = gridHorizontal)) {
                        itemsIndexed(restItems, key = { i, it -> "rec#${it.vodId}#$i" }) { _, item ->
                            VodCard(item, onClick = { openItem(vm, open, site, item, null) }, style = style, modifier = Modifier.width(cardWidth))
                        }
                    }
                }
            }
        } else if (!ui.homeLoading && ui.homeError == null && ui.homeLoaded && hero.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "#noRec") {
                Box(Modifier.fillMaxWidth().height(360.dp)) {
                    EmptyState(
                        Icons.Rounded.SearchOff, "这个站点没有推荐", if (ui.classes.isNotEmpty()) "点上面的分类浏览。" else "站点首页没有返回分类和推荐。",
                        tone = Tone.Neutral, shape = MaterialShapes.Puffy,
                        primary = if (ui.classes.isNotEmpty()) "打开「${ui.classes.first().typeName}」" to { vm.selectTab(1) } else null,
                    )
                }
            }
        }
    }
}

/** 网格的左右边距：LazyVerticalGrid 本身不留边，推荐区的卡片用这个补。 */
private val gridHorizontal = 16.dp

@Composable
private fun SectionHeader(title: String, action: String?, onAction: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(start = gridHorizontal, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (action != null && onAction != null) {
            TextButton(onClick = onAction, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                Text(action)
                Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp))
            }
        }
    }
}

/**
 * 继续观看卡片（设计稿 S03）。手机：16:9 图 + 图下波浪进度条 + 「片名 第 N 集 / 剩 X 分」；
 * 电视：图内底部进度条，非焦点 85% 不透明，焦点时图下显示「片名 第 N 集」。
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ContinueCard(r: VodRecord, modifier: Modifier = Modifier, onClick: () -> Unit, onLongClick: (() -> Unit)? = null, focusRequester: FocusRequester? = null, onFocus: (() -> Unit)? = null) {
    val tv = LocalIsTv.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val ep = r.episodeName.takeIf(String::isNotBlank) ?: "第 ${r.episodeIndex + 1} 集"
    Column(modifier) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .onFocusChanged { focused = it.hasFocus; if (it.hasFocus) onFocus?.invoke() }
                .tvFocus(shape).clip(shape)
                .then(if (tv) Modifier.alpha(if (focused) 1f else .85f) else Modifier)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            if (!r.vodPic.isNullOrBlank()) AsyncImage(r.vodPic, r.vodName, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (tv && r.durationMs > 0) {
                Box(
                    Modifier.align(Alignment.BottomCenter).padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
                        .fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = .3f)),
                ) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(r.progressFraction).background(MaterialTheme.colorScheme.primary))
                }
            }
        }
        if (!tv) {
            if (r.durationMs > 0) {
                LinearWavyProgressIndicator(
                    progress = { r.progressFraction },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(10.dp),
                    color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.secondaryContainer,
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${r.vodName} $ep", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                val remain = recordLine(r).removePrefix(ep).trim()
                if (remain.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Text(remain, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
        } else if (focused) {
            Text("${r.vodName} $ep", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

/** 「第 3 集 剩 31 分」。 */
fun recordLine(r: VodRecord): String {
    val ep = r.episodeName.takeIf(String::isNotBlank) ?: "第 ${r.episodeIndex + 1} 集"
    val remain = if (r.durationMs > 0) {
        val min = (r.remainingMs / 60_000).toInt()
        if (min <= 0) "快看完了" else "剩 $min 分"
    } else ""
    return listOf(ep, remain).filter(String::isNotEmpty).joinToString(" ")
}

/**
 * Hero（设计稿 S03）：homeVideoContent 前 5 条，6 秒自动轮换，手指按住暂停，主题色随轮换切换。
 * 分体按钮：有记录时「继续 第 N 集」，箭头展开「从头播放、选集」；没有记录时「播放」。
 */
@Composable
private fun HeroPager(
    container: AppContainer,
    items: List<VodItem>,
    site: Site,
    history: List<VodRecord>,
    width: WidthClass,
    topDp: androidx.compose.ui.unit.Dp,
    open: (NavKey) -> Unit,
    special: (VodItem) -> NavKey?,
) {
    val pager = rememberPagerState { items.size }
    var paused by remember { mutableStateOf(false) }
    LaunchedEffect(pager, paused, items.size) {
        if (paused || items.size < 2) return@LaunchedEffect
        while (true) {
            delay(6000)
            if (!pager.isScrollInProgress) pager.animateScrollToPage((pager.currentPage + 1) % items.size)
        }
    }
    // 封面即主题（设计稿 S03「主题色随轮换切换」）：用当前页海报算主题种子色
    val context = LocalContext.current
    LaunchedEffect(pager.settledPage, items) {
        val pic = items.getOrNull(pager.settledPage)?.vodPic ?: return@LaunchedEffect
        if (container.settings.settings.first().colorSource != ColorSource.Cover) return@LaunchedEffect
        CoverColor.load(context, pic)?.let { container.settings.setCoverSeed(it) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val height = when (width) {
            WidthClass.Compact -> (maxWidth * 1.36f).coerceIn(420.dp, 560.dp)
            else -> 380.dp
        }
        Box(Modifier.fillMaxWidth().height(height)) {
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                    detectTapGestures(onPress = { paused = true; tryAwaitRelease(); paused = false })
                },
            ) { page ->
                HeroPage(
                    container, items[page], site, history.firstOrNull { it.sourceKey == site.key && it.vodId == items[page].vodId },
                    width, topDp, open, special(items[page]), dotIndex = pager.currentPage, dotCount = items.size,
                )
            }
        }
    }
}

@Composable
private fun HeroPage(
    container: AppContainer,
    item: VodItem,
    site: Site,
    record: VodRecord?,
    width: WidthClass,
    topDp: androidx.compose.ui.unit.Dp,
    open: (NavKey) -> Unit,
    special: NavKey?,
    dotIndex: Int,
    dotCount: Int,
) {
    val surface = MaterialTheme.colorScheme.surface
    val compact = width == WidthClass.Compact
    // 手机上整屏是海报：文字用白色系（设计稿 hero-body）；平板上左文右图，用表面色文字
    val onPoster = compact && !item.vodPic.isNullOrBlank()
    val textColor = if (onPoster) Color.White else MaterialTheme.colorScheme.onSurface
    val subColor = if (onPoster) Color.White.copy(alpha = .85f) else MaterialTheme.colorScheme.onSurfaceVariant
    val collect by remember(site.key, item.vodId) { container.favorites.observe(site.key, item.vodId) }.collectAsState(null)
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        if (!item.vodPic.isNullOrBlank()) {
            if (compact) {
                AsyncImage(item.vodPic, item.vodName, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                // 平板：海报靠右，左侧留给文字
                AsyncImage(item.vodPic, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().background(surface), alpha = .35f)
                AsyncImage(
                    item.vodPic, item.vodName, contentScale = ContentScale.Crop,
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 48.dp, top = topDp).fillMaxHeight(0.78f).aspectRatio(2f / 3f).clip(RoundedCornerShape(20.dp)),
                )
            }
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Transparent, 1f to surface)))
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = 20.dp, end = 20.dp, bottom = 22.dp)
                .then(if (compact) Modifier.fillMaxWidth() else Modifier.widthIn(max = 460.dp)),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 轮播指示点（设计稿 hero-dots：在标题上方）
            if (dotCount > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(dotCount) { i ->
                        val active = i == dotIndex
                        Box(Modifier.height(6.dp).width(if (active) 18.dp else 6.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = if (active) .95f else .4f)))
                    }
                }
            }
            Text(
                item.vodName, maxLines = 2, overflow = TextOverflow.Ellipsis, color = textColor,
                style = if (compact) MaterialTheme.typography.headlineMedium.copy(
                    fontSize = 40.sp, lineHeight = 44.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Black,
                    shadow = Shadow(color = Color.Black.copy(alpha = .35f), offset = Offset(0f, 2f), blurRadius = 24f),
                ) else MaterialTheme.typography.headlineMedium,
                fontWeight = if (compact) null else FontWeight.Bold,
            )
            // meta：备注角标 / 年份 / 类型 / 评分（设计稿 hero-meta；评分从 remarks 解析， tertiary 加粗）
            val score = scoreOf(item.vodRemarks)
            val badge = remarksLabel(item.vodRemarks)
            val year = item.vodYear?.takeIf(String::isNotBlank)
            val type = item.typeName?.takeIf(String::isNotBlank)
            if (badge != null || year != null || type != null || score != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (badge != null) {
                        Surface(shape = RoundedCornerShape(50), color = Color.Transparent, border = BorderStroke(1.dp, subColor)) {
                            Text(badge, color = subColor, style = MaterialTheme.typography.labelMedium, maxLines = 1, modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp))
                        }
                    }
                    val parts = listOfNotNull(year, type)
                    parts.forEachIndexed { i, part ->
                        if (i > 0 || badge != null) Text("/", color = subColor, style = MaterialTheme.typography.labelMedium)
                        Text(part, color = subColor, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    if (score != null) {
                        if (parts.isNotEmpty() || badge != null) Text("/", color = subColor, style = MaterialTheme.typography.labelMedium)
                        Text(score, color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }
            // 简介（设计稿 hero-desc，列表接口给了 vod_content 才有）
            val desc = item.vodContent?.takeIf(String::isNotBlank)
            if (desc != null) {
                Text(desc, color = if (onPoster) Color.White.copy(alpha = .78f) else subColor, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 20.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(2.dp))
            // 豆瓣热播：没有站点 id，按片名搜；观看历史：接着播
            if (special != null) {
                Button(onClick = { open(special) }) {
                    Icon(if (special is SearchQueryRoute) Icons.Rounded.Search else Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (special is SearchQueryRoute) "搜索片源" else "继续观看")
                }
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    SplitButtonLayout(
                        leadingButton = {
                            SplitButtonDefaults.LeadingButton(modifier = Modifier.height(56.dp), onClick = {
                                if (record != null) resume(open, record)
                                else open(VodPlayerRoute(site.key, item.vodId, item.vodName, item.vodPic, flag = "", episodeIndex = 0))
                            }) {
                                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(SplitButtonDefaults.LeadingIconSize))
                                Spacer(Modifier.width(6.dp))
                                Text(if (record != null) "继续 " + (record.episodeName.takeIf(String::isNotBlank) ?: "第 ${record.episodeIndex + 1} 集") else "播放", maxLines = 1)
                            }
                        },
                        trailingButton = {
                            SplitButtonDefaults.TrailingButton(modifier = Modifier.height(56.dp), checked = menu, onCheckedChange = { menu = it }) {
                                Icon(Icons.Rounded.ExpandMore, "更多播放方式", Modifier.size(SplitButtonDefaults.TrailingIconSize))
                            }
                        },
                    )
                    DropdownMenu(menu, onDismissRequest = { menu = false }) {
                        if (record != null) DropdownMenuItem(text = { Text("从头播放") }, onClick = {
                            menu = false
                            open(VodPlayerRoute(site.key, item.vodId, item.vodName, item.vodPic, record.flag, 0, startPositionMs = 0))
                        })
                        DropdownMenuItem(text = { Text("选集") }, onClick = { menu = false; open(DetailRoute(site.key, item.vodId, item.vodName, item.vodPic)) })
                        DropdownMenuItem(text = { Text("换线路") }, onClick = { menu = false; open(DetailRoute(site.key, item.vodId, item.vodName, item.vodPic)) })
                    }
                }
                Spacer(Modifier.width(8.dp))
                // 收藏 / 详情：手机上是 48dp 玻璃圆钮（设计稿 icon-btn glass），平板用 tonal
                val favorite: () -> Unit = {
                    scope.launch {
                        if (collect != null) container.favorites.remove(site.key, item.vodId)
                        else container.favorites.add(VodCollect(sourceKey = site.key, vodId = item.vodId, updateTime = 0, name = item.vodName, pic = item.vodPic, siteName = site.name, remarks = item.vodRemarks))
                    }
                }
                val favIcon: @Composable () -> Unit = {
                    Icon(if (collect != null) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkAdd, if (collect != null) "取消收藏" else "收藏", tint = if (compact) Color.White else Color.Unspecified)
                }
                if (compact) {
                    IconButton(onClick = favorite, modifier = Modifier.size(48.dp).background(Color.Black.copy(alpha = .28f), CircleShape)) { favIcon() }
                    Spacer(Modifier.width(8.dp))
                    IconButton(onClick = { open(DetailRoute(site.key, item.vodId, item.vodName, item.vodPic)) }, modifier = Modifier.size(48.dp).background(Color.Black.copy(alpha = .28f), CircleShape)) {
                        Icon(Icons.Rounded.Info, "详情", tint = Color.White)
                    }
                } else {
                    FilledTonalIconButton(onClick = favorite) { favIcon() }
                    Spacer(Modifier.width(8.dp))
                    FilledTonalIconButton(onClick = { open(DetailRoute(site.key, item.vodId, item.vodName, item.vodPic)) }) { Icon(Icons.Rounded.Info, "详情") }
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------- 电视

/**
 * 电视首页（设计稿 S03 电视 / tv.html）：顶部一行分类，背景大图跟随焦点（停留 300 ms 才换），
 * 内容区右上角只留时钟；菜单键呼出切源面板，频道 ± 在最近站点间切换。
 */
@Composable
private fun TvHome(container: AppContainer, ui: HomeUiState, vm: HomeViewModel, site: Site, open: (NavKey) -> Unit, openPanel: (Boolean) -> Unit) {
    var focused by remember(site.key) { mutableStateOf<TvFocus?>(null) }
    var backdrop by remember(site.key) { mutableStateOf<TvFocus?>(null) }
    // 每个站点各自保留列表滚动位置（设计稿 S04 撤销切换时回到原位置）
    val listStates = remember { HashMap<String, LazyListState>() }
    // 每个站点 / 分类各自保留网格滚动位置（设计稿 S06「分类之间保留各自的滚动位置」）
    val gridStates = remember { HashMap<String, LazyGridState>() }
    // 分类筛选面板：首次进入分类时展开，收起后本次会话记住（设计稿 S06 电视）
    var filtersOpen by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(focused) { delay(300); backdrop = focused }
    val context = LocalContext.current
    // 设计稿 S03 电视：焦点停留 300 ms、背景换图后，按当前海报换主题色
    LaunchedEffect(backdrop?.pic) {
        val pic = backdrop?.pic?.takeIf(String::isNotBlank) ?: return@LaunchedEffect
        if (container.settings.settings.first().colorSource != ColorSource.Cover) return@LaunchedEffect
        CoverColor.load(context, pic)?.let { container.settings.setCoverSeed(it) }
    }
    val firstFocus = remember { FocusRequester() }
    val continueList = remember(ui.history, ui.ready, ui.hidden) { ui.history.continueWatching(vm::hasSite, ui.hidden) }
    val shown = (backdrop ?: ui.homeItems.firstOrNull()?.let { TvFocus(it.vodName, it.vodPic, listOfNotNull(it.vodRemarks, it.vodYear).joinToString(" · "), null, it.vodContent) })
        ?.let { if (it.pic.isNullOrBlank() && ui.wallpaper != null) it.copy(pic = ui.wallpaper) else it }
        ?: ui.wallpaper?.let { TvFocus("", it, "", null) }
    // 没有 Hero 也没有壁纸时同样用封面取色（优先继续观看的封面），让渐变背景有主题
    LaunchedEffect(ui.tab, shown?.pic, continueList.firstOrNull()?.vodPic) {
        if (ui.tab != 0 || shown?.pic != null || ui.wallpaper != null) return@LaunchedEffect
        val pic = continueList.firstOrNull()?.vodPic?.takeIf(String::isNotBlank) ?: return@LaunchedEffect
        if (container.settings.settings.first().colorSource != ColorSource.Cover) return@LaunchedEffect
        CoverColor.load(context, pic)?.let { container.settings.setCoverSeed(it) }
    }
    val surface = MaterialTheme.colorScheme.surface

    Box(Modifier.fillMaxSize().background(surface)) {
        if (ui.tab == 0 && shown?.pic != null) {
            // 设计稿 S03 电视：背景大图铺满全屏，左下两层渐变压暗，内容区不压控件
            AsyncImage(shown.pic, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to surface.copy(alpha = .92f), 0.45f to surface.copy(alpha = .4f), 0.75f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.3f to Color.Transparent, 0.6f to surface.copy(alpha = .8f), 1f to surface)))
        } else if (ui.tab == 0) {
            // 没有 Hero、也没有壁纸时（或用户在设置里关掉壁纸）：用封面取色的渐变，不铺纯表面色（设计稿 S05）
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to MaterialTheme.colorScheme.primaryContainer.copy(alpha = .45f),
                        0.5f to MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = .22f),
                        1f to surface,
                    ),
                ),
            )
        }
        Column(Modifier.fillMaxSize().padding(start = 24.dp, end = 48.dp, top = 27.dp)) {
            // 顶部一行分类 + 时钟（设计稿 S03 电视）；当前源在侧栏最上面，搜索也在侧栏
            Row(verticalAlignment = Alignment.CenterVertically) {
                LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { TvTab("推荐", ui.tab == 0) { vm.selectTab(0) } }
                    itemsIndexed(ui.classes) { i, cls ->
                        val active = ui.tab == i + 1
                        val groups = ui.filters[cls.typeId].orEmpty()
                        val st = ui.category(cls.typeId)
                        val changed = if (st.filters.isEmpty()) 0 else changedFilterCount(groups, st.filters, filterDefaults(groups))
                        val canFilter = groups.isNotEmpty()
                        TvTab(cls.typeName, active, badge = changed, hasFilters = canFilter, expanded = filtersOpen) {
                            // 已选中的分类再按一次 OK 展开 / 收起筛选（设计稿 S06 电视）
                            if (active && canFilter) filtersOpen = !filtersOpen else vm.selectTab(i + 1)
                        }
                    }
                }
                Clock()
            }
            OfflineBanner(ui.offline)
            if (ui.tab == 0) {
                Column(Modifier.padding(top = 24.dp).height(190.dp).widthIn(max = 560.dp)) {
                    if (shown != null) {
                        Text(shown.title, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (shown.meta.isNotBlank()) Text(shown.meta, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!shown.desc.isNullOrBlank()) {
                            Text(shown.desc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                        }
                        shown.extra?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp)) }
                    }
                }
                when {
                    ui.homeLoading && ui.homeItems.isEmpty() -> HomeSkeleton(heroHeight = 0)
                    // 整页都拿不到内容：电视也显示整页错误，而不是只剩一行错误 + 空推荐（设计稿 S03 / S20）
                    ui.homeError != null && ui.homeItems.isEmpty() && continueList.isEmpty() -> Box(Modifier.fillMaxWidth().height(460.dp)) {
                        EmptyState(
                            Icons.Rounded.CloudOff, "「${site.name}」首页没加载出来", ui.homeError,
                            tone = Tone.Error,
                            primary = "重试" to vm::retryHome,
                            secondary = "换个站点" to { openPanel(false) },
                        )
                    }
                    else -> LazyColumn(
                        Modifier.fillMaxSize(),
                        state = listStates.getOrPut(site.key) { LazyListState() },
                        contentPadding = PaddingValues(bottom = 27.dp), verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        if (ui.homeError != null) item { InlineError("「${site.name}」首页没加载出来", ui.homeError, vm::retryHome) }
                        if (ui.notices.isNotEmpty()) item {
                            NoticeCard(
                                ui.subscription?.name?.let { "$it 的公告" } ?: "配置公告", ui.notices,
                                onNever = { vm.dismissNotice(true) }, onClose = { vm.dismissNotice(false) },
                            )
                        }
                        if (continueList.isNotEmpty()) item {
                            Column {
                                Text("继续观看", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 10.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(20.dp), contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp)) {
                                    itemsIndexed(continueList, key = { _, r -> r.id }) { i, r ->
                                        ContinueCard(
                                            r, Modifier.width(260.dp), onClick = { resume(open, r) },
                                            onLongClick = { open(DetailRoute(r.sourceKey, r.vodId, r.vodName, r.vodPic)) },
                                            focusRequester = if (i == 0) firstFocus else null,
                                            onFocus = { focused = TvFocus(r.vodName, r.vodPic, r.siteName, "${recordLine(r)}，继续观看") },
                                        )
                                    }
                                }
                            }
                        }
                        val rows = ui.homeItems.chunked(12)
                        rows.forEachIndexed { ri, row ->
                            item(key = "row#$ri") {
                                Column {
                                    Text(if (ri == 0) ui.recHeader() else "更多推荐", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 10.dp))
                                    val style = styleOf(row).let { if (it.isList) CardStyle.Default else it }
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(20.dp), contentPadding = PaddingValues(vertical = 10.dp, horizontal = 4.dp)) {
                                        itemsIndexed(row, key = { i, it -> "${it.vodId}#$i" }) { i, item ->
                                            val w = if (style.ratio >= 1.2f) 260.dp else if (style.isOval) 130.dp else 150.dp
                                            Box(
                                                Modifier.width(w)
                                                    .then(if (ri == 0 && i == 0 && continueList.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier)
                                                    .onFocusChanged { if (it.hasFocus) focused = TvFocus(item.vodName, item.vodPic, listOfNotNull(item.vodRemarks, item.vodYear).joinToString(" · "), null, item.vodContent) },
                                            ) {
                                                VodCard(item, onClick = { openItem(vm, open, site, item, null) }, style = style)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (ui.homeItems.isEmpty() && ui.homeLoaded && continueList.isEmpty()) item {
                            Box(Modifier.fillMaxWidth().height(300.dp)) {
                                EmptyState(Icons.Rounded.CloudOff, "这个站点没有推荐", "按上键选择分类浏览。", tone = Tone.Neutral)
                            }
                        }
                    }
                }
                LaunchedEffect(ui.homeLoaded, continueList.isNotEmpty()) {
                    if (ui.homeLoaded || continueList.isNotEmpty()) { delay(150); runCatching { firstFocus.requestFocus() } }
                }
            } else {
                val cls = ui.currentClass
                if (cls != null) {
                    val groups = ui.filters[cls.typeId].orEmpty()
                    CategoryPane(
                        state = ui.category(cls.typeId),
                        groups = groups,
                        filterable = groups.isNotEmpty(),
                        onFilter = { k, v -> vm.setFilter(cls.typeId, k, v) },
                        onReset = { vm.resetFilters(cls.typeId) },
                        onLoadMore = { vm.loadMore(cls.typeId) },
                        onRetry = { vm.loadCategory(cls.typeId, reset = true) },
                        onItem = { openItem(vm, open, site, it, cls) },
                        contentPadding = PaddingValues(top = 12.dp, bottom = 27.dp),
                        forceList = if (cls.folder) true else null,
                        gridState = gridStates.getOrPut("${site.key}|${cls.typeId}") { LazyGridState() },
                        onOtherSites = { openPanel(false) },
                        filtersExpanded = filtersOpen,
                        onFiltersToggle = { filtersOpen = !filtersOpen },
                    )
                }
            }
        }
    }
}

private data class TvFocus(val title: String, val pic: String?, val meta: String, val extra: String?, val desc: String? = null)

@Composable
private fun TvTab(text: String, selected: Boolean, badge: Int = 0, hasFilters: Boolean = false, expanded: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick, shape = shape,
        color = when {
            focused -> MaterialTheme.colorScheme.onSurface
            selected -> MaterialTheme.colorScheme.secondaryContainer
            else -> Color.Transparent
        },
        contentColor = when {
            focused -> MaterialTheme.colorScheme.surface
            selected -> MaterialTheme.colorScheme.onSecondaryContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        modifier = Modifier.onFocusChanged {
            focused = it.hasFocus
            // 电视：焦点移到分类上就切换（左右切换分类）
            if (it.hasFocus && !selected) onClick()
        },
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            if (hasFilters) {
                Spacer(Modifier.width(4.dp))
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, Modifier.size(18.dp))
            }
            if (badge > 0) {
                Spacer(Modifier.width(4.dp))
                FilterCountBadge(badge)
            }
        }
    }
}

@Composable
private fun Clock() {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = System.currentTimeMillis() } }
    Text(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(now)), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 16.dp))
}
