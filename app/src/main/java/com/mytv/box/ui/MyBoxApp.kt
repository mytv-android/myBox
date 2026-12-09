package com.mytv.box.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.Scene
import androidx.navigation3.ui.NavDisplay
import androidx.navigation3.ui.defaultPopTransitionSpec
import androidx.navigation3.ui.defaultPredictivePopTransitionSpec
import androidx.navigation3.ui.defaultTransitionSpec
import com.mytv.box.AppContainer
import com.mytv.box.data.ColorSource
import com.mytv.box.data.TvNavDestination
import com.mytv.box.data.TvNavItem
import com.mytv.box.data.TvNavLayout
import com.mytv.box.diag.CrashContext
import com.mytv.box.share.DeepLinkTarget
import com.mytv.box.share.DeepLinks
import com.mytv.box.share.Incoming
import com.mytv.box.ui.feedback.CrashPrompt
import com.mytv.box.ui.feedback.crashActivityLabel
import com.mytv.box.ui.feedback.feedbackEntries
import com.mytv.box.ui.home.vodEntries
import com.mytv.box.ui.library.libraryEntries
import com.mytv.box.ui.live.liveEntries
import com.mytv.box.ui.mine.mineEntries
import com.mytv.box.data.ConfigState
import com.mytv.box.ui.navigation.AddSourceRoute
import com.mytv.box.ui.navigation.DetailRoute
import com.mytv.box.ui.navigation.DiscoverRoute
import com.mytv.box.ui.navigation.HomeRoute
import com.mytv.box.ui.navigation.LibraryRoute
import com.mytv.box.ui.navigation.LivePlayerRoute
import com.mytv.box.ui.navigation.LiveRoute
import com.mytv.box.ui.navigation.MineRoute
import com.mytv.box.ui.navigation.Navigator
import com.mytv.box.ui.navigation.SearchQueryRoute
import com.mytv.box.ui.navigation.SearchRoute
import com.mytv.box.ui.navigation.SourcesRoute
import com.mytv.box.ui.navigation.UrlPlayerRoute
import com.mytv.box.ui.navigation.VodPlayerRoute
import com.mytv.box.ui.player.playerEntries
import com.mytv.box.ui.remote.RemoteOverlay
import com.mytv.box.ui.remote.remoteEntries
import com.mytv.box.ui.scan.scanEntries
import com.mytv.box.ui.settings.ComponentDownloadBanner
import com.mytv.box.ui.settings.UnavailableScreen
import com.mytv.box.ui.settings.settingsEntries
import com.mytv.box.ui.share.ShareSheet
import com.mytv.box.ui.sync.syncEntries
import com.mytv.box.ui.theme.CoverColor
import com.mytv.box.ui.theme.LocalIsTv
import com.mytv.box.ui.theme.LocalReduceMotion
import com.mytv.box.ui.vod.LocalVodSharedTransitionScope
import com.mytv.box.ui.vod.SiteAvatar
import com.mytv.box.ui.vod.SourceSwitchPanel
import com.mytv.box.ui.vod.tvFocus
import com.mytv.box.update.UpdateHost
import com.mytv.box.update.UpdateUiState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private data class TopLevel(val destination: TvNavDestination, val key: NavKey, val icon: ImageVector, val selectedIcon: ImageVector)

private val TOP_LEVEL = listOf(
    TopLevel(TvNavDestination.Home, HomeRoute, Icons.Outlined.Home, Icons.Rounded.Home),
    TopLevel(TvNavDestination.Live, LiveRoute, Icons.Outlined.LiveTv, Icons.Rounded.LiveTv),
    TopLevel(TvNavDestination.Search, SearchRoute, Icons.Outlined.Search, Icons.Rounded.Search),
    TopLevel(TvNavDestination.Library, LibraryRoute, Icons.Outlined.VideoLibrary, Icons.Rounded.VideoLibrary),
    TopLevel(TvNavDestination.Mine, MineRoute, Icons.Outlined.Person, Icons.Rounded.Person),
)

/** 当前页对应的海报地址（详情、点播播放、媒体库播放）。 */
private fun coverPicOf(key: NavKey?): String? = when (key) {
    is DetailRoute -> key.pic
    is VodPlayerRoute -> key.vodPic
    is UrlPlayerRoute -> key.pic
    else -> null
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun MyBoxApp(container: AppContainer, startInLive: Boolean = false) {
    val backStack = rememberNavBackStack(HomeRoute)
    val nav = remember(backStack) { Navigator(backStack) }
    // 开机直接进入直播（设置 › 直播，规范 DEFAULT_LOAD_LIVE）：只在冷启动的第一帧做一次
    var startHandled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!startHandled) {
            startHandled = true
            if (startInLive && backStack.size == 1) nav.switchTo(LiveRoute)
        }
    }
    val top = backStack.lastOrNull()
    val currentTop = backStack.lastOrNull { k -> TOP_LEVEL.any { it.key == k } } ?: HomeRoute
    val update by container.updates.state.collectAsStateWithLifecycle()
    // 设计稿 S14：追更只在打开 App 时用角标提示，不发系统通知
    val followUpdates by container.follow.updates.collectAsStateWithLifecycle(emptyList())
    val hasUpdate = update is UpdateUiState.Available || update is UpdateUiState.ReadyToInstall || followUpdates.isNotEmpty()
    val isTv = LocalIsTv.current
    val tvNavigation by remember { container.settings.settings.map { it.tvNavigation }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(TvNavLayout.defaults())
    val discoverEnabled by remember { container.settings.settings.map { it.discover.enabled }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(true)

    // 电视用 64dp 自定义图标栏；手机和平板仍由 NavigationSuiteScaffold 选择底部栏或导航轨。
    // 发现页不是五个一级页面之一，但电视在发现页仍保留侧栏（设计稿 S24）。
    val showTvNavigation = isTv && (TOP_LEVEL.any { it.key == top } || top is DiscoverRoute)
    val layoutType = when {
        TOP_LEVEL.none { it.key == top } -> NavigationSuiteType.None
        isTv -> NavigationSuiteType.None
        else -> NavigationSuiteScaffoldDefaults.navigationSuiteType(currentWindowAdaptiveInfo())
    }

    // 封面取色：打开详情或播放时，用那部片子的海报算主题种子色（设计稿 S18「封面取色 · 跟随正在看的影片」）
    val context = LocalContext.current
    val colorSource by remember { container.settings.settings.map { it.colorSource }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(ColorSource.Cover)
    val coverPic = coverPicOf(top)
    LaunchedEffect(coverPic, colorSource) {
        if (coverPic.isNullOrBlank() || colorSource != ColorSource.Cover) return@LaunchedEffect
        CoverColor.load(context, coverPic)?.let { container.settings.setCoverSeed(it) }
    }

    // 外部进来的事（设计稿 S23）：深链接直接跳转；文字当搜索；链接和文件弹「收到一个链接」
    val incoming by container.inbox.pending.collectAsStateWithLifecycle()
    var sharing by remember { mutableStateOf<Incoming?>(null) }
    LaunchedEffect(incoming) {
        val item = incoming ?: return@LaunchedEffect
        container.inbox.consume(item)
        when (item) {
            is Incoming.DeepLink -> when (val target = DeepLinks.parse(item.uri.toString(), tv = isTv)) {
                is DeepLinkTarget.SwitchTo -> nav.switchTo(target.key)
                is DeepLinkTarget.Stack -> {
                    backStack.clear()
                    backStack.add(HomeRoute)
                    backStack.addAll(target.stack)
                }
                null -> Unit
            }
            is Incoming.Text -> nav.open(SearchQueryRoute(item.text))
            is Incoming.Link, is Incoming.File -> sharing = item
        }
    }
    sharing?.let { item ->
        ShareSheet(
            container, item,
            playerOpen = top is VodPlayerRoute || top is UrlPlayerRoute || top is LivePlayerRoute,
            open = nav::open, switchTo = nav::switchTo,
        ) { sharing = null }
    }

    // 崩溃报告（设计稿 S23）：记下「当时在做什么」写进报告；上次崩溃了，这次启动先提示
    LaunchedEffect(top) { top?.let { CrashContext.current = crashActivityLabel(it) } }
    CrashPrompt(container, nav::open)

    // 退出播放页时马上刷新桌面小组件、长按图标和电视「继续观看」行（不等 15 分钟的节流）
    var wasPlaying by remember { mutableStateOf(false) }
    LaunchedEffect(top) {
        val playing = top is VodPlayerRoute || top is UrlPlayerRoute
        if (wasPlaying && !playing) container.systemEntries.refreshNow()
        wasPlaying = playing
    }

    // 电视侧栏最上面的「当前源」：点头像呼出与首页相同的切源面板（设计稿 S03 标注 10）
    var tvSourcePanel by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    NavigationSuiteScaffold(
        layoutType = layoutType,
        navigationSuiteItems = {
            TOP_LEVEL.forEach { t ->
                val selected = t.key == currentTop
                item(
                    selected = selected,
                    onClick = { nav.switchTo(t.key) },
                    icon = {
                        if (t.key == MineRoute && hasUpdate) {
                            BadgedBox(badge = { Badge() }) { Icon(if (selected) t.selectedIcon else t.icon, null) }
                        } else {
                            Icon(if (selected) t.selectedIcon else t.icon, null)
                        }
                    },
                    label = { Text(t.destination.label) },
                )
            }
        },
    ) {        Row(Modifier.fillMaxSize()) {
            if (showTvNavigation) {
                TvNavigationRail(
                    tvNavigation, currentTop, hasUpdate, nav::switchTo, container,
                    onSource = { tvSourcePanel = true },
                    discoverEnabled = discoverEnabled,
                    discoverSelected = top is DiscoverRoute,
                    onDiscover = { nav.open(DiscoverRoute()) },
                )
            }
            Box(
                Modifier.weight(1f).fillMaxHeight().onPreviewKeyEvent { e ->
                    // 设计稿 S04：菜单键在任何页面都打开切源面板。首页 / 加载页自己处理（带测速与撤销），
                    // 播放页的菜单键归播放器控件，不在这里拦截。
                    val isPlayer = top is VodPlayerRoute || top is UrlPlayerRoute || top is LivePlayerRoute
                    val homeHandled = top == HomeRoute
                    if (isTv && !isPlayer && !homeHandled && e.type == KeyEventType.KeyUp && e.key == Key.Menu) {
                        tvSourcePanel = true
                        true
                    } else {
                        false
                    }
                },
            ) {
                // 设置 › 外观 › 减少动态效果：页面切换只淡入淡出，不滑动
                val reduceMotion = LocalReduceMotion.current
                val fade: AnimatedContentTransitionScope<Scene<NavKey>>.() -> ContentTransform = { fadeIn(tween(120)) togetherWith fadeOut(tween(120)) }
                // 设计稿 2.5：把 NavDisplay 放进 SharedTransitionLayout，卡片与详情封面用 sharedElement 过渡
                SharedTransitionLayout(Modifier.fillMaxSize()) {
                    val sharedScope = this
                    CompositionLocalProvider(LocalVodSharedTransitionScope provides sharedScope) {
                        NavDisplay(
                            sharedTransitionScope = sharedScope,
                            backStack = backStack,
                            onBack = nav::back,
                            transitionSpec = if (reduceMotion) fade else defaultTransitionSpec(),
                            popTransitionSpec = if (reduceMotion) fade else defaultPopTransitionSpec(),
                            predictivePopTransitionSpec = if (reduceMotion) { _ -> fade() } else defaultPredictivePopTransitionSpec(),
                            entryDecorators = listOf(
                                rememberSaveableStateHolderNavEntryDecorator(),
                                rememberViewModelStoreNavEntryDecorator(),
                            ),
                            // 每个功能在自己的包里登记页面（xxxEntries），这里只负责串起来
                            entryProvider = entryProvider(
                                // 万一有页面忘了登记：给一个说明页，不让跳转崩溃
                                fallback = { key -> NavEntry(key) { UnavailableScreen("这个页面", nav::back) } },
                            ) {
                                vodEntries(container, nav)
                                liveEntries(container, nav)
                                playerEntries(container, nav)
                                libraryEntries(container, nav)
                                mineEntries(container, nav)
                                remoteEntries(container, nav)
                                settingsEntries(container, nav)
                                feedbackEntries(container, nav)
                                syncEntries(container, nav)
                                scanEntries(container, nav)
                            },
                        )
                    }
                }
                // 推送卡片、换配置确认、剪贴板提示、推送要求的跳转（设计稿 S17）
                RemoteOverlay(container, nav)
                // 运行组件（Python / BT / JS 引擎）按需下载时的进度
                ComponentDownloadBanner(container.components, Modifier.align(Alignment.TopCenter))
                // 应用内更新：启动时的新版本对话框 + 浮动更新条（设计稿 S22）
                UpdateHost(
                    container,
                    Modifier.align(if (isTv) Alignment.BottomEnd else Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = if (isTv) 24.dp else 12.dp),
                )
            }
        }
    }

    if (tvSourcePanel) {
        SourceSwitchPanel(
            container, onDismiss = { tvSourcePanel = false },
            onSite = { scope.launch { container.sources.setActiveSite(it) } },
            onManage = { tvSourcePanel = false; nav.open(SourcesRoute) },
            onAdd = { tvSourcePanel = false; nav.open(AddSourceRoute()) },
            // 设计稿 S04：电视同理，直播页签选中后直接切到直播页
            onLive = { index -> container.live.rememberLiveIndex(index); nav.switchTo(LiveRoute) },
        )
    }
}

/** 电视一级页面的 64dp 图标栏；最上面是当前源（曲奇形头像 + 测速点），入口名称保留在无障碍语义里。 */
@Composable
private fun TvNavigationRail(
    items: List<TvNavItem>,
    currentTop: NavKey,
    hasUpdate: Boolean,
    onClick: (NavKey) -> Unit,
    container: AppContainer,
    onSource: () -> Unit,
    discoverEnabled: Boolean,
    discoverSelected: Boolean,
    onDiscover: () -> Unit,
) {
    val sourcesState by container.sources.state.collectAsStateWithLifecycle()
    val activeSiteKey by container.sources.activeSiteKey.collectAsStateWithLifecycle(null)
    val siteDir by container.sites.collectAsStateWithLifecycle()
    val ready = sourcesState as? ConfigState.Ready
    val site = ready?.let { container.sources.pickSite(it.config, activeSiteKey) }
    Column(
        Modifier.width(64.dp).fillMaxHeight()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 6.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (site != null) {
            val entry = siteDir.entries.firstOrNull { it.key == site.key }
            val sourceShape = RoundedCornerShape(16.dp)
            Surface(
                onClick = onSource, shape = sourceShape, color = Color.Transparent,
                modifier = Modifier.size(48.dp).tvFocus(sourceShape, 1.04f)
                    .semantics(mergeDescendants = true) { contentDescription = "当前站点 ${site.name}，打开切源面板" },
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    SiteAvatar(
                        name = site.name, key = site.key, size = 36.dp, image = ready.config.logo,
                        health = entry?.let { if (it.latencyMs != null) true else if (it.failed) false else null },
                        // 设计稿 S04：电视站点头像按类型形变
                        kind = entry?.kind,
                    )
                }
            }
            HorizontalDivider(Modifier.width(32.dp).padding(bottom = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
        }
        items.filterNot { it.hidden }.forEach { navItem ->
            val t = TOP_LEVEL.first { it.destination == navItem.destination }
            val selected = t.key == currentTop && !discoverSelected
            val shape = RoundedCornerShape(16.dp)
            // 设计稿 S14：电视把「我的」并入「历史与收藏」入口；内容仍是历史、收藏、追更、下载与本机数据。
            val isMine = navItem.destination == TvNavDestination.Mine
            val label = if (isMine) "历史与收藏" else t.destination.label
            val idleIcon = if (isMine) Icons.Outlined.History else t.icon
            val activeIcon = if (isMine) Icons.Rounded.History else t.selectedIcon
            Surface(
                onClick = { onClick(t.key) },
                shape = shape,
                color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(48.dp).tvFocus(shape, 1.04f),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val icon: @Composable () -> Unit = {
                        Icon(if (selected) activeIcon else idleIcon, label, Modifier.size(24.dp))
                    }
                    if (t.key == MineRoute && hasUpdate) {
                        BadgedBox(badge = { Badge() }) { icon() }
                    } else {
                        icon()
                    }
                }
            }
            // 发现（S24）：电视侧栏独立入口，位于首页之后；不是五个一级页面，手机上仍从首页顶栏进入。
            if (navItem.destination == TvNavDestination.Home && discoverEnabled) {
                val shape = RoundedCornerShape(16.dp)
                Surface(
                    onClick = onDiscover,
                    shape = shape,
                    color = if (discoverSelected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                    contentColor = if (discoverSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(48.dp).tvFocus(shape, 1.04f)
                        .semantics(mergeDescendants = true) { contentDescription = "发现" },
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            if (discoverSelected) Icons.Rounded.Explore else Icons.Outlined.Explore,
                            "发现", Modifier.size(24.dp),
                        )
                    }
                }
            }
        }
    }
}
