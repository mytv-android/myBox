package com.github.mytv.box.ui.home

import com.github.mytv.box.ui.components.LocalBottomBarInset
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import coil3.compose.AsyncImage
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.CatalogChannelDef
import com.github.mytv.box.data.ConfigPreview
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.data.HomeChannels
import com.github.mytv.box.data.LocalFileAccess
import com.github.mytv.box.data.Subscription
import com.github.mytv.box.data.db.VodRecord
import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.tvbox.VodClass
import com.github.mytv.box.tvbox.VodItem
import com.github.mytv.box.ui.discover.AiringCalendarSheet
import com.github.mytv.box.ui.discover.CatalogDetailSheet
import com.github.mytv.box.ui.discover.CatalogListSheet
import com.github.mytv.box.ui.discover.DiscoverViewModel
import com.github.mytv.box.ui.discover.GenreSheet
import com.github.mytv.box.ui.navigation.AddSourceRoute
import com.github.mytv.box.ui.navigation.CatalogDetailRoute
import com.github.mytv.box.ui.navigation.DetailRoute
import com.github.mytv.box.ui.navigation.HistoryRoute
import com.github.mytv.box.ui.navigation.LibraryRoute
import com.github.mytv.box.ui.navigation.LiveRoute
import com.github.mytv.box.ui.navigation.LocalDataRoute
import com.github.mytv.box.ui.navigation.SearchQueryRoute
import com.github.mytv.box.ui.navigation.SourcesRoute
import com.github.mytv.box.ui.navigation.VodPlayerRoute
import com.github.mytv.box.ui.remote.ConfigKind
import com.github.mytv.box.ui.remote.Incoming
import com.github.mytv.box.ui.scan.QrScanRoute
import com.github.mytv.box.ui.sources.EditDialog
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.vod.Crumb
import com.github.mytv.box.ui.vod.EmptyState
import com.github.mytv.box.ui.vod.FolderRoute
import com.github.mytv.box.ui.vod.SourceSwitchPanel
import com.github.mytv.box.ui.vod.StorageAccessPrompt
import com.github.mytv.box.ui.vod.Tone
import com.github.mytv.box.ui.vod.openable
import com.github.mytv.box.ui.vod.rememberStorageAccess
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.vod.catalog.CatalogGenreCard
import com.github.mytv.box.vod.catalog.CatalogItem
import com.github.mytv.box.vod.catalog.CatalogSection
import com.github.mytv.box.vod.catalog.boardId
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** 首页入口（设计稿 S01–S03）：按配置状态显示闪屏、欢迎页、加载过程、错误页或站点首页。 */
@Composable
fun HomeScreen(container: AppContainer, open: (NavKey) -> Unit) {
    val context = LocalContext.current
    val vm: HomeViewModel = viewModel { HomeViewModel(container, context.applicationContext) }
    val ui by vm.ui.collectAsStateWithLifecycle()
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
        is ConfigState.Ready -> HomeReady(container, ui, vm, open, openPanel)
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
internal fun openItem(vm: HomeViewModel, open: (NavKey) -> Unit, site: Site, item: VodItem, cls: VodClass?) {
    vm.recRoute(item)?.let { open(it); return }
    when {
        item.isFolder -> open(FolderRoute(site.key, listOfNotNull(cls?.let { Crumb(it.typeId, it.typeName) }, Crumb(item.vodId, item.vodName))))
        !item.action.isNullOrBlank() -> vm.runAction(site.key, item.action!!)
        else -> open(DetailRoute(site.key, item.vodId, item.vodName, item.vodPic))
    }
}

internal fun resume(open: (NavKey) -> Unit, r: VodRecord) =
    open(VodPlayerRoute(r.sourceKey, r.vodId, r.vodName, r.vodPic, r.flag, r.episodeIndex))

/** 各榜单选中的标签（榜单 id → 标签）。打开详情、搜索时首页会整个拆掉，不存的话回来就变回第一个标签。 */
private val TagChoices = Saver<SnapshotStateMap<String, String>, HashMap<String, String>>(
    save = { HashMap(it) },
    restore = { saved -> mutableStateMapOf<String, String>().apply { putAll(saved) } },
)

/**
 * 站点首页（设计稿 S03）：频道 = 推荐 + 当前片源的分类（按站点返回的顺序自动生成），
 * 推荐页在「频道管理」里调内容区。目录内容与发现页同一套数据（[DiscoverViewModel]），
 * 点开是目录详情，在已有源中按片名查找。菜单键呼出切源面板，频道 ± 在最近站点间切换。
 */
@Composable
private fun HomeReady(
    container: AppContainer,
    ui: HomeUiState,
    vm: HomeViewModel,
    open: (NavKey) -> Unit,
    openPanel: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val tv = LocalIsTv.current
    val dvm: DiscoverViewModel = viewModel(key = "home-catalog") { DiscoverViewModel(container, context.applicationContext) }
    val discover by dvm.ui.collectAsStateWithLifecycle()
    val saved by remember { container.settings.settings.map { it.homeChannels }.distinctUntilChanged() }
        .collectAsStateWithLifecycle<List<String>?>(null)
    val channels = remember(saved, ui.classes) { buildChannels(saved, ui.classes) }
    val ids = remember(channels) { channels.map { it.id } }
    var channelId by rememberSaveable { mutableStateOf(HomeChannels.REC) }
    // 当前频道被删掉、或换了站点后没有这个分类：回到推荐
    LaunchedEffect(ids) { if (channelId !in ids) channelId = HomeChannels.REC }
    // 推荐页每个豆瓣榜单当前选中的标签
    val tags = rememberSaveable(saver = TagChoices) { mutableStateMapOf() }

    // 推荐页上的四个豆瓣榜单：先等发现页快照落地，再取榜单（热门电影 / 剧集的默认榜单随快照一起取回）
    val wanted = HomeChannels.recBoards.map { it.type to tags.tagOf(it) }
    LaunchedEffect(wanted, discover.loading, discover.refreshing, discover.prefs.enabled) {
        if (!discover.prefs.enabled || discover.loading || discover.refreshing) return@LaunchedEffect
        wanted.forEach { (type, tag) -> dvm.loadBoard(type, tag) }
    }
    val onTag: (CatalogChannelDef, String) -> Unit = { def, tag ->
        tags[def.id] = tag
        dvm.loadBoard(def.type, tag)
    }
    // 推荐页下拉刷新：站点首页、发现页快照一起刷新；之前取不到而空着的榜单也重试一次
    val refreshRec: () -> Unit = {
        vm.refresh()
        if (discover.prefs.enabled) {
            dvm.refresh()
            HomeChannels.recBoards.forEach { def ->
                val tag = tags.tagOf(def)
                if (discover.boards[boardId(def.type, tag)]?.dead == true) reloadBoard(dvm, def, tag)
            }
        }
    }

    var detail by remember { mutableStateOf<CatalogItem?>(null) }
    var genre by remember { mutableStateOf<CatalogGenreCard?>(null) }
    var listSection by remember { mutableStateOf<CatalogSection?>(null) }
    var calendar by remember { mutableStateOf<CatalogSection?>(null) }
    var manager by rememberSaveable { mutableStateOf<Int?>(null) }
    // 目录条目没有播放地址：在已有站点里按片名搜（设计稿 S24「在已有源中查找」）
    val searchInSources: (CatalogItem) -> Unit = { item ->
        if (container.vod.searchableSites().isEmpty()) {
            scope.launch { snackbar.showSnackbar("还没有可搜索的站点，先在源中心添加配置") }
        } else {
            open(SearchQueryRoute(item.title))
        }
    }
    val showCatalogDetail: (CatalogItem) -> Unit = { item ->
        if (tv) open(CatalogDetailRoute(item)) else detail = item
    }
    // 同一个实例一直用：它传给首页每一行，每次重组都新建的话所有行都跳不过
    val actions = remember(showCatalogDetail, searchInSources, dvm) {
        CatalogActions(
            onDetail = showCatalogDetail,
            onGenre = { genre = it },
            onList = { listSection = it },
            onCalendar = { calendar = it },
            onSearch = searchInSources,
            onHero = { dvm.loadHeroIntro(it) },
            onManage = { tab -> manager = tab },
        )
    }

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
    // 配置里有爬虫站点而存储权限没给全：提示一次。网盘登录信息、本机 jar / py 都在共享存储里，没有权限只会表现成
    // 「没有选集」「加载失败」，用户很难想到是权限
    val usesSpiders = (ui.config as? ConfigState.Ready)?.config?.sites?.any { it.type == 3 } == true
    val promptShown by container.vodPrefs.storagePromptShown.collectAsStateWithLifecycle(true)
    val storage = rememberStorageAccess(onGranted = refreshRec)
    if (usesSpiders && !promptShown && !storage.complete && storage.grant !is LocalFileAccess.StorageGrant.PickerOnly) {
        StorageAccessPrompt(storage) { scope.launch { container.vodPrefs.markStoragePromptShown() } }
    }
    LaunchedEffect(Unit) {
        if (vm.consumeSourceTip()) {
            snackbar.showSnackbar(
                if (tv) "按遥控器的菜单键随时切换站点与仓库" else "在「我的 › 片源」里切换站点；左右滑动切换频道",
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
            TvHome(
                container, ui, vm, site, open, openPanel, discover,
                channels = channels, channelId = channelId, onChannel = { channelId = it },
                tags = tags, onTag = onTag, actions = actions,
            )
        } else {
            PhoneHome(
                container, ui, vm, site, open, openPanel, discover, dvm,
                channels = channels, channelId = channelId, onChannel = { channelId = it },
                tags = tags, onTag = onTag, onRefreshRec = refreshRec, actions = actions,
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 8.dp + LocalBottomBarInset.current))
    }

    detail?.let { item ->
        CatalogDetailSheet(item = item, onDismiss = { detail = null }, onSearch = { searchInSources(item); detail = null })
    }
    genre?.let { card ->
        GenreSheet(card = card, onDismiss = { genre = null }, onDetail = { genre = null; showCatalogDetail(it) }, onSearchItem = searchInSources)
    }
    listSection?.let { section ->
        CatalogListSheet(
            section = section, onDismiss = { listSection = null },
            onDetail = { listSection = null; showCatalogDetail(it) },
            onGenre = { listSection = null; genre = it },
        )
    }
    calendar?.let { section ->
        AiringCalendarSheet(section = section, onDismiss = { calendar = null }, onDetail = { calendar = null; showCatalogDetail(it) })
    }
    manager?.let { tab ->
        ChannelManagerSheet(
            saved = saved, discover = discover, dvm = dvm,
            classes = ui.classes,
            siteName = site?.name, initialTab = tab,
            onSave = { scope.launch { container.settings.setHomeChannels(it) } },
            onReset = { scope.launch { container.settings.resetHomeChannels() } },
            onDismiss = { manager = null },
        )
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

// ------------------------------------------------------------------------------------- 继续观看

/**
 * 继续观看卡片（设计稿 S03）。手机：16:9 图 + 图下波浪进度条 + 「片名 第 N 集 / 剩 X 分」；
 * 电视：图内底部进度条，非焦点 85% 不透明，焦点时图下显示「片名 第 N 集」。
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ContinueCard(r: VodRecord, modifier: Modifier = Modifier, onClick: () -> Unit, onLongClick: (() -> Unit)? = null, focusRequester: FocusRequester? = null, onFocus: (() -> Unit)? = null) {
    val tv = LocalIsTv.current
    var focused by remember { mutableStateOf(false) }
    // v0.7：手机上继续观看卡片 20 dp 圆角；电视保持 14 dp
    val shape = RoundedCornerShape(if (tv) 14.dp else 20.dp)
    val ep = r.episodeName.takeIf(String::isNotBlank) ?: "第 ${r.episodeIndex + 1} 集"
    Column(modifier) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .onFocusChanged { focused = it.hasFocus; if (it.hasFocus) onFocus?.invoke() }
                .tvFocus(shape).clip(shape)
                .then(if (tv) Modifier.alpha(if (focused) 1f else .85f) else Modifier)
                .openable(onLongClick, onClick)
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
                // 波浪不流动：这是观看进度，不是正在进行的任务；一直流动的话首页静止时也要以 60 帧重画
                LinearWavyProgressIndicator(
                    progress = { r.progressFraction }, waveSpeed = 0.dp,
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
