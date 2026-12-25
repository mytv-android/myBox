package com.github.mytv.box.ui

import android.os.SystemClock
import android.widget.Toast
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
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
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import com.github.mytv.box.ui.components.ShaderWarmup
import com.github.mytv.box.ui.theme.FrostLevel
import com.github.mytv.box.ui.theme.blurSource
import com.github.mytv.box.ui.theme.frosted
import dev.chrisbanes.haze.rememberHazeState
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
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
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.ColorSource
import com.github.mytv.box.data.TvNavDestination
import com.github.mytv.box.data.TvNavItem
import com.github.mytv.box.data.TvNavLayout
import com.github.mytv.box.diag.CrashContext
import com.github.mytv.box.share.DeepLinkTarget
import com.github.mytv.box.share.DeepLinks
import com.github.mytv.box.share.ImportSource
import com.github.mytv.box.share.Incoming
import com.github.mytv.box.ui.feedback.CrashPrompt
import com.github.mytv.box.ui.harness.HarnessOverlayHost
import com.github.mytv.box.ui.feedback.crashActivityLabel
import com.github.mytv.box.ui.feedback.feedbackEntries
import com.github.mytv.box.ui.home.tvSourceLongPress
import com.github.mytv.box.ui.home.vodEntries
import com.github.mytv.box.ui.library.libraryEntries
import com.github.mytv.box.ui.live.liveEntries
import com.github.mytv.box.ui.extensions.confluxEntries
import com.github.mytv.box.ui.mine.mineEntries
import com.github.mytv.box.ui.mine.pendingNotices
import com.github.mytv.box.ui.navigation.AddSourceRoute
import com.github.mytv.box.ui.navigation.CatalogDetailRoute
import com.github.mytv.box.ui.navigation.DetailRoute
import com.github.mytv.box.ui.navigation.HarnessRoute
import com.github.mytv.box.ui.navigation.HomeRoute
import com.github.mytv.box.ui.navigation.LibraryRoute
import com.github.mytv.box.ui.navigation.LivePlayerRoute
import com.github.mytv.box.ui.navigation.LiveRoute
import com.github.mytv.box.ui.navigation.MineRoute
import com.github.mytv.box.ui.navigation.Navigator
import com.github.mytv.box.ui.navigation.SearchQueryRoute
import com.github.mytv.box.ui.navigation.SearchRoute
import com.github.mytv.box.ui.navigation.SourcesRoute
import com.github.mytv.box.ui.navigation.UrlPlayerRoute
import com.github.mytv.box.ui.navigation.VodPlayerRoute
import com.github.mytv.box.ui.navigation.rememberSteadyPages
import com.github.mytv.box.ui.player.playerEntries
import com.github.mytv.box.ui.remote.RemoteOverlay
import com.github.mytv.box.ui.remote.remoteEntries
import com.github.mytv.box.ui.scan.scanEntries
import com.github.mytv.box.ui.settings.ComponentDownloadBanner
import com.github.mytv.box.ui.settings.UnavailableScreen
import com.github.mytv.box.ui.settings.settingsEntries
import com.github.mytv.box.ui.share.ImportSheet
import com.github.mytv.box.ui.share.ShareSheet
import com.github.mytv.box.ui.sync.syncEntries
import com.github.mytv.box.ui.theme.CoverColor
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.LocalReduceMotion
import com.github.mytv.box.ui.theme.ThemedBlock
import com.github.mytv.box.ui.vod.LocalVodSharedTransitionScope
import com.github.mytv.box.ui.vod.SourceSwitchPanel
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.update.UpdateHost
import com.github.mytv.box.update.UpdateUiState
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

private val TopLevelKeys = TOP_LEVEL.map { it.key }

/** 手机上贴着屏幕底边的导航栏（其余是平板的导航轨）。 */
private val NavigationSuiteType.isBottomBar: Boolean
    get() = this == NavigationSuiteType.NavigationBar ||
        this == NavigationSuiteType.ShortNavigationBarCompact ||
        this == NavigationSuiteType.ShortNavigationBarMedium

/** 当前页对应的海报地址（详情、点播播放、媒体库播放）。 */
private fun coverPicOf(key: NavKey?): String? = when (key) {
    is CatalogDetailRoute -> key.item.poster ?: key.item.backdrop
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
    // 设计稿 S14 v0.7：配置公告从首页挪进「我的」，没处理的公告同样在「我的」上亮红点
    val notices by remember(container) { pendingNotices(container) }.collectAsStateWithLifecycle(emptyList())
    val hasUpdate = update is UpdateUiState.Available || update is UpdateUiState.ReadyToInstall ||
        followUpdates.isNotEmpty() || notices.isNotEmpty()
    val isTv = LocalIsTv.current
    val tvNavigation by remember { container.settings.settings.map { it.tvNavigation }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(TvNavLayout.defaults())

    // 电视用 64dp 自定义图标栏；手机和平板仍由 NavigationSuiteScaffold 选择底部栏或导航轨。
    // v0.7 起电视侧栏只放五个一级入口，发现页（S24）和其它二级页面一样不显示侧栏。
    val showTvNavigation = isTv && TOP_LEVEL.any { it.key == top }
    val windowNavigation = if (isTv) NavigationSuiteType.None else NavigationSuiteScaffoldDefaults.navigationSuiteType(currentWindowAdaptiveInfo())
    val layoutType = if (TOP_LEVEL.none { it.key == top }) NavigationSuiteType.None else windowNavigation
    // 设计稿 2.2「底部导航栏 thin」：手机的底部导航不再占一块不透明的地方，而是浮在内容上的磨砂层，
    // 内容一直画到屏幕底边，滚到下面时透出颜色。平板的导航轨仍交给 NavigationSuiteScaffold。
    val bottomBar = layoutType.isBottomBar
    val navHaze = rememberHazeState()
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    // 封面取色：打开详情或播放时，用那部片子的海报算主题种子色（设计稿 S18「封面取色 · 跟随正在看的影片」）
    val context = LocalContext.current
    val colorSource by remember { container.settings.settings.map { it.colorSource }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(ColorSource.Cover)
    val coverPic = coverPicOf(top)
    LaunchedEffect(coverPic, colorSource) {
        if (coverPic.isNullOrBlank() || colorSource != ColorSource.Cover) return@LaunchedEffect
        CoverColor.load(context, coverPic)?.let(container.settings::setCoverSeed)
    }

    // 外部进来的事（设计稿 S23）：深链接直接跳转；mybox://import 先弹确认；文字当搜索；链接和文件弹「收到一个链接」
    val incoming by container.inbox.pending.collectAsStateWithLifecycle()
    var sharing by remember { mutableStateOf<Incoming?>(null) }
    var pendingImport by remember { mutableStateOf<ImportSource?>(null) }
    fun applyDeepLink(target: DeepLinkTarget) {
        when (target) {
            is DeepLinkTarget.SwitchTo -> nav.switchTo(target.key)
            is DeepLinkTarget.Stack -> {
                backStack.clear()
                backStack.add(HomeRoute)
                backStack.addAll(target.stack)
            }
            is DeepLinkTarget.Import -> pendingImport = target.source
            is DeepLinkTarget.ImportFailed -> Toast.makeText(context, target.message, Toast.LENGTH_SHORT).show()
        }
    }
    LaunchedEffect(incoming) {
        val item = incoming ?: return@LaunchedEffect
        container.inbox.consume(item)
        when (item) {
            is Incoming.DeepLink -> DeepLinks.parse(item.uri.toString(), tv = isTv)?.let(::applyDeepLink)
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
    pendingImport?.let { source ->
        ImportSheet(
            container, source,
            onDismiss = { pendingImport = null },
            onImported = { outcome ->
                pendingImport = null
                applyDeepLink(outcome.destination)
            },
        )
    }

    // 崩溃报告（设计稿 S23）：记下「当时在做什么」写进报告；上次崩溃了，这次启动先提示
    LaunchedEffect(top) {
        top?.let {
            CrashContext.current = crashActivityLabel(it)
            // myHarness 的工具 app.get_context / 页头上下文标签：只要当前页面的一句话说明，不要崩溃上下文里的引号细节
            container.harness.setPageContext(if (it is HarnessRoute) "myHarness" else crashActivityLabel(it).removePrefix("在"))
        }
    }
    CrashPrompt(container, nav::open)

    // 退出播放页时马上刷新桌面小组件、长按图标和电视「继续观看」行（不等 15 分钟的节流）
    var wasPlaying by remember { mutableStateOf(false) }
    LaunchedEffect(top) {
        val playing = top is VodPlayerRoute || top is UrlPlayerRoute
        if (wasPlaying && !playing) container.systemEntries.refreshNow()
        wasPlaying = playing
    }

    // 电视菜单键在非首页、非播放页呼出与首页相同的切源面板（设计稿 S04）；侧栏不再放当前站点头像（S14 v0.7）
    var tvSourcePanel by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    NavigationSuiteScaffold(
        layoutType = if (bottomBar) NavigationSuiteType.None else layoutType,
        // 窗口底色一直等于当前主题的 surface（MainActivity），这里再铺一层只会让 GPU 每帧把全屏多填一遍
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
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
    ) {
        Row(Modifier.fillMaxSize()) {
            if (showTvNavigation) {
                ThemedBlock { TvNavigationRail(tvNavigation, currentTop, hasUpdate, nav::switchTo) { tvSourcePanel = true } }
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
                val steadyPages = rememberSteadyPages(backStack, if (windowNavigation.isBottomBar) BottomBarHeight + navInset else 0.dp, TopLevelKeys)
                SharedTransitionLayout(Modifier.fillMaxSize().blurSource(navHaze)) {
                    val sharedScope = this
                    CompositionLocalProvider(LocalVodSharedTransitionScope provides sharedScope) {
                        ThemedBlock {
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
                                    steadyPages,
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
                                    confluxEntries(container, nav)
                                    remoteEntries(container, nav)
                                    settingsEntries(container, nav)
                                    feedbackEntries(container, nav)
                                    syncEntries(container, nav)
                                    scanEntries(container, nav)
                                },
                            )
                        }
                    }
                }
                // 进出二级页面时导航栏向下滑出 / 滑回
                val barShift by animateFloatAsState(if (bottomBar) 0f else 1f, label = "bottomBar")
                if (bottomBar || barShift < 1f) {
                    val barModifier = Modifier.align(Alignment.BottomCenter).graphicsLayer { translationY = size.height * barShift }
                    ThemedBlock { GlassNavigationBar(navHaze, currentTop, hasUpdate, nav::switchTo, barModifier) }
                }
                // 正在播放时不预热：编译会占住渲染线程，弹幕要跟着卡
                if (top !is VodPlayerRoute && top !is UrlPlayerRoute && top !is LivePlayerRoute && top !is LiveRoute) {
                    ShaderWarmup(Modifier.align(Alignment.Center))
                }
                // 推送卡片、换配置确认、剪贴板提示、推送要求的跳转（设计稿 S17）
                ThemedBlock { RemoteOverlay(container, nav) }
                // 运行组件（Python / BT / JS 引擎）按需下载时的进度
                ComponentDownloadBanner(container.components, Modifier.align(Alignment.TopCenter))
                // 应用内更新：启动时的新版本对话框 + 浮动更新条（设计稿 S22）
                UpdateHost(
                    container,
                    Modifier.align(if (isTv) Alignment.BottomEnd else Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = if (isTv) 24.dp else 12.dp)
                        .padding(bottom = if (bottomBar) BottomBarHeight + navInset else 0.dp),
                )
                // myHarness 全局呼出入口：手机 / 平板可拖拽悬浮按钮 + 迷你面板；电视不显示，从「我的 › myHarness」进入
                ThemedBlock {
                    HarnessOverlayHost(
                        container = container,
                        open = nav::open,
                        top = top,
                        bottomInset = if (bottomBar) BottomBarHeight + navInset else 0.dp,
                    )
                }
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

/** 手机底部导航栏的高度（M3 NavigationBar 80 dp，不含系统导航条）。 */
private val BottomBarHeight = 80.dp

/**
 * 手机底部导航（设计稿 2.2 / S03 `.navbar.haze-thin`）：M3 NavigationBar 本身透明，底下是 thin 磨砂，
 * 模糊源是整个页面区域；上沿一条 5% 的白色细线把它和内容分开。不能实时模糊时 [frosted] 退成 65% 着色层。
 */
@Composable
private fun GlassNavigationBar(
    haze: dev.chrisbanes.haze.HazeState,
    currentTop: NavKey,
    hasUpdate: Boolean,
    onClick: (NavKey) -> Unit,
    modifier: Modifier = Modifier,
) {
    val edge = Color.White.copy(alpha = .05f)
    NavigationBar(
        modifier = modifier.fillMaxWidth().frosted(haze, FrostLevel.Thin).drawBehind {
            drawLine(edge, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx())
        },
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
    ) {
        TOP_LEVEL.forEach { t ->
            val selected = t.key == currentTop
            NavigationBarItem(
                selected = selected,
                onClick = { onClick(t.key) },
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
    }
}

/**
 * 电视一级页面的 64dp 图标栏（设计稿 S14 v0.7）：只放五个一级入口，「我的」是独立一级入口（人像图标）。
 * 当前站点头像与「发现」入口都从侧栏拿掉了：切源在「我的」第一项、菜单键和当前页图标的长按 OK，发现从首页进入。
 * 长按只挂在当前页图标上，内容卡片与播放器的长按行为不经过这里。入口名称保留在无障碍语义里。
 */
@Composable
private fun TvNavigationRail(
    items: List<TvNavItem>,
    currentTop: NavKey,
    hasUpdate: Boolean,
    onClick: (NavKey) -> Unit,
    onLongClick: () -> Unit,
) {
    Column(
        Modifier.width(64.dp).fillMaxHeight()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 6.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.filterNot { it.hidden }.forEach { navItem ->
            val t = TOP_LEVEL.first { it.destination == navItem.destination }
            val selected = t.key == currentTop
            val shape = RoundedCornerShape(16.dp)
            val label = t.destination.label
            Surface(
                onClick = { onClick(t.key) },
                shape = shape,
                color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(48.dp)
                    .tvConfirmAction(selected, onClick = { onClick(t.key) }, onLongClick = onLongClick)
                    .tvFocus(shape, 1.04f),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val icon: @Composable () -> Unit = {
                        Icon(if (selected) t.selectedIcon else t.icon, label, Modifier.size(24.dp))
                    }
                    if (t.key == MineRoute && hasUpdate) {
                        BadgedBox(badge = { Badge() }) { icon() }
                    } else {
                        icon()
                    }
                }
            }
        }
    }
}

/** 遥控器短按在抬起时导航；当前页图标按住 600 ms 只切源一次，抬起时不再触发导航。 */
@Composable
private fun Modifier.tvConfirmAction(
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
): Modifier {
    var downAt by remember { mutableLongStateOf(-1L) }
    var longHandled by remember { mutableStateOf(false) }
    return onPreviewKeyEvent { event ->
        if (event.key != Key.DirectionCenter && event.key != Key.Enter) return@onPreviewKeyEvent false
        when (event.type) {
            KeyEventType.KeyDown -> {
                val now = SystemClock.uptimeMillis()
                if (event.nativeKeyEvent.repeatCount == 0 || downAt < 0L) {
                    downAt = now
                    longHandled = false
                }
                if (!longHandled && tvSourceLongPress(selected, now - downAt)) {
                    longHandled = true
                    onLongClick()
                }
                true
            }
            KeyEventType.KeyUp -> {
                if (downAt < 0L) return@onPreviewKeyEvent false
                val shouldOpen = !longHandled && tvSourceLongPress(selected, SystemClock.uptimeMillis() - downAt)
                when {
                    shouldOpen -> onLongClick()
                    !longHandled -> onClick()
                }
                downAt = -1L
                longHandled = false
                true
            }
            else -> false
        }
    }
}
