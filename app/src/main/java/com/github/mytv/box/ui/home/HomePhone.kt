package com.github.mytv.box.ui.home

import com.github.mytv.box.ui.components.LocalBottomBarInset
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.navigation3.runtime.NavKey
import coil3.compose.AsyncImage
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.CatalogChannelDef
import com.github.mytv.box.data.ColorSource
import com.github.mytv.box.data.DiscoverProvider
import com.github.mytv.box.data.DiscoverSections
import com.github.mytv.box.data.HomeChannels
import com.github.mytv.box.data.HomeRec
import com.github.mytv.box.data.db.VodCollect
import com.github.mytv.box.data.db.VodRecord
import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.tvbox.VodClass
import com.github.mytv.box.tvbox.VodItem
import com.github.mytv.box.ui.components.SectionTitle
import com.github.mytv.box.ui.discover.AiringRow
import com.github.mytv.box.ui.discover.BoardState
import com.github.mytv.box.ui.discover.CatalogPosterCard
import com.github.mytv.box.ui.discover.CatalogRowHead
import com.github.mytv.box.ui.discover.DiscoverFooter
import com.github.mytv.box.ui.discover.DiscoverUiState
import com.github.mytv.box.ui.discover.DiscoverViewModel
import com.github.mytv.box.ui.discover.GenreRow
import com.github.mytv.box.ui.discover.LandscapeRow
import com.github.mytv.box.ui.discover.PosterRow
import com.github.mytv.box.ui.discover.RowSourceTag
import com.github.mytv.box.ui.navigation.DetailRoute
import com.github.mytv.box.ui.navigation.HistoryRoute
import com.github.mytv.box.ui.navigation.SearchQueryRoute
import com.github.mytv.box.ui.navigation.VodPlayerRoute
import com.github.mytv.box.ui.theme.CoverColor
import com.github.mytv.box.ui.theme.FilmTitleXlStyle
import com.github.mytv.box.ui.theme.FrostLevel
import com.github.mytv.box.ui.theme.GlassLevel
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.theme.frosted
import com.github.mytv.box.ui.theme.glassOver
import com.github.mytv.box.ui.vod.CategoryPane
import com.github.mytv.box.ui.vod.EmptyState
import com.github.mytv.box.ui.vod.FilterCountBadge
import com.github.mytv.box.ui.vod.HomeSkeleton
import com.github.mytv.box.ui.vod.InlineError
import com.github.mytv.box.ui.vod.OfflineBanner
import com.github.mytv.box.ui.vod.SiteAvatar
import com.github.mytv.box.ui.vod.Tone
import com.github.mytv.box.ui.vod.VodCard
import com.github.mytv.box.ui.vod.WidthClass
import com.github.mytv.box.ui.vod.changedFilterCount
import com.github.mytv.box.ui.vod.filterDefaults
import com.github.mytv.box.ui.vod.latencyText
import com.github.mytv.box.ui.vod.remarksLabel
import com.github.mytv.box.ui.vod.scoreOf
import com.github.mytv.box.ui.vod.styleOf
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.ui.vod.widthClass
import com.github.mytv.box.vod.SiteEntry
import com.github.mytv.box.vod.catalog.CatalogItem
import com.github.mytv.box.vod.catalog.CatalogLayout
import com.github.mytv.box.vod.catalog.CatalogSection
import com.github.mytv.box.vod.catalog.boardId
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 频道条高度（设计稿 S03 `.chan-strip`：48 dp，贴在 Hero 底边）。 */
internal val StripHeight = 48.dp

// ------------------------------------------------------------------------------------- 共用：推荐页的目录内容

/**
 * 推荐页里的目录内容区（设计稿 S03「每一行标明内容来自站点还是目录」）：按「推荐页内容」里的顺序与显隐，
 * 去掉已经当作 Hero 的今日精选；豆瓣热榜换成推荐页上固定的热门电影 / 热门剧集 / 综艺 / 动漫四行；
 * 本周播出没有内容也保留（显示空态），其余没内容的不显示。
 */
internal fun recCatalogRows(d: DiscoverUiState, heroIsCatalog: Boolean): List<CatalogSection> {
    if (!d.prefs.enabled) return emptyList()
    val sections = d.snapshot?.sections.orEmpty().associateBy { it.id }
    return d.prefs.layout.visibleOrder.mapNotNull { sections[it] }
        .filterNot { heroIsCatalog && it.id == DiscoverSections.Featured.id }
        .filterNot { it.id == DiscoverSections.Douban.id }
        .filter { it.hasContent || it.layout == CatalogLayout.Airing }
}

/** 目录行的来源标签文字（`.row-from`）。 */
internal fun sectionSource(sectionId: String): String =
    if (sectionId == DiscoverSections.Douban.id) DiscoverProvider.Douban.label else DiscoverProvider.Tmdb.label

/**
 * 推荐页上的豆瓣榜单行（设计稿 S03 热门电影 / 热门剧集 / 综艺 / 动漫）：标题、来源标签、二级标签 Chip、
 * 海报横排。没有内容时整行不出现；「更多」打开这个标签的完整榜单弹层。
 */
@Composable
internal fun DoubanBoardRow(
    def: CatalogChannelDef,
    tag: String,
    board: BoardState?,
    tv: Boolean,
    onTag: (String) -> Unit,
    onItem: (CatalogItem) -> Unit,
    onMore: (CatalogSection) -> Unit,
) {
    val section = board?.section ?: return
    if (section.items.isEmpty()) return
    val row = section.copy(title = def.title)
    val pad = PaddingValues(horizontal = if (tv) 0.dp else Space.Page)
    Column {
        CatalogRowHead(def.title, "更多", { onMore(row) }, tv, tag = { RowSourceTag(def.sourceLabel, catalog = true) })
        if (def.tags.size > 1) {
            LazyRow(
                contentPadding = pad,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 10.dp),
            ) {
                items(def.tags, key = { it }) { t -> BoardTagChip(t, t == tag) { onTag(t) } }
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(if (tv) 18.dp else 14.dp), contentPadding = pad) {
            items(section.items, key = { it.id }) { item ->
                CatalogPosterCard(item, width = if (tv) 138.dp else 108.dp) { onItem(item) }
            }
        }
    }
}

@Composable
private fun BoardTagChip(text: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick,
        label = { Text(text, style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp)) },
        shape = RoundedCornerShape(50),
        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.tvFocus(RoundedCornerShape(50), 1.05f),
    )
}

/** 榜单重试 / 下拉刷新：强制重取当前标签的榜单。 */
internal fun reloadBoard(dvm: DiscoverViewModel, def: CatalogChannelDef, tag: String) {
    dvm.loadBoard(def.type, tag.ifEmpty { def.tags.first() }, force = true)
}

/** 封面即主题（设计稿 2.1）：取色来源是「封面」时，用这张图算主题种子色。 */
internal suspend fun applyCoverSeed(container: AppContainer, context: Context, picture: String?) {
    val pic = picture?.takeIf(String::isNotBlank) ?: return
    if (container.settings.settings.first().colorSource != ColorSource.Cover) return
    CoverColor.load(context, pic)?.let { container.settings.setCoverSeed(it) }
}

// ------------------------------------------------------------------------------------- 手机 / 平板首页

/** 推荐页的 Hero：站点 homeVideoContent 前 5 条，或者目录的今日精选。 */
private sealed interface RecHero {
    data class Site(val items: List<VodItem>) : RecHero
    data class Catalog(val section: CatalogSection) : RecHero
}

/**
 * Hero 取站点推荐的前 5 条（推荐超过 5 条、且不是列表样式，其余进下面的「热播推荐」）；
 * 站点推荐不够时退到目录的今日精选（设计稿 S03）。站点首页还在加载时不急着退，免得 Hero 闪一下又换掉。
 */
private fun recHeroOf(ui: HomeUiState, d: DiscoverUiState): RecHero? {
    if (ui.homeItems.size > 5 && !styleOf(ui.homeItems).isList) return RecHero.Site(ui.homeItems.take(5))
    if (ui.homeLoading && ui.homeItems.isEmpty()) return null
    if (!d.prefs.enabled || DiscoverSections.Featured.id !in d.prefs.layout.visibleOrder) return null
    return d.snapshot?.section(DiscoverSections.Featured.id)?.takeIf { it.items.isNotEmpty() }
        ?.let { RecHero.Catalog(it.copy(items = it.items.take(5))) }
}

/**
 * 手机 / 平板首页（设计稿 S03 v0.6 + v0.7）：没有顶栏，推荐页的 Hero 从状态栏开始；
 * 频道条贴在 Hero 底边，上滑过 Hero 后吸顶在状态栏下，状态栏与吸顶的频道条共用一层 thin 磨砂。
 * 其余频道（目录、片库、站点分类）一进来频道条就是吸顶的。左右滑动切换频道，每个频道各自保留滚动位置。
 * 切站点在「片库」频道的片源行、菜单键与「我的 › 片源」。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PhoneHome(
    container: AppContainer,
    ui: HomeUiState,
    vm: HomeViewModel,
    site: Site,
    open: (NavKey) -> Unit,
    openPanel: (Boolean) -> Unit,
    discover: DiscoverUiState,
    dvm: DiscoverViewModel,
    channels: List<HomeChannel>,
    channelId: String,
    onChannel: (String) -> Unit,
    tags: Map<String, String>,
    onTag: (CatalogChannelDef, String) -> Unit,
    onRefreshRec: () -> Unit,
    actions: CatalogActions,
) {
    val density = LocalDensity.current
    val haze = rememberHazeState()
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // 频道条整块（断网横幅 + 频道条）的高度，量出来后决定吸顶区高度
    var blockPx by remember { mutableIntStateOf(with(density) { StripHeight.roundToPx() }) }
    val dockDp = statusTop + with(density) { blockPx.toDp() }
    // 每个站点 / 每个频道各自保留滚动位置（设计稿 S03「每个频道保留各自的滚动位置」、S04 撤销切换）
    val listStates = remember { HashMap<String, LazyListState>() }
    val gridStates = remember { HashMap<String, LazyGridState>() }
    // 分类筛选面板：首次进入分类时展开，收起后本次会话记住（设计稿 S06）
    var filtersOpen by rememberSaveable { mutableStateOf(true) }
    val recState = listStates.getOrPut("${site.key}|rec") { LazyListState() }

    val ids = channels.map { it.id }
    val pager = rememberPagerState(initialPage = ids.indexOf(channelId).coerceAtLeast(0)) { channels.size }
    val latestIds = rememberUpdatedState(ids)
    val latestChannel = rememberUpdatedState(channelId)
    val latestOnChannel = rememberUpdatedState(onChannel)
    var lastIds by remember { mutableStateOf(ids) }
    // 点频道条 → 翻到那一页；频道增删后按 id 直接跳过去，不播动画
    LaunchedEffect(channelId, ids) {
        val target = ids.indexOf(channelId)
        val jump = ids != lastIds
        lastIds = ids
        if (target < 0 || target == pager.currentPage) return@LaunchedEffect
        if (jump) pager.scrollToPage(target) else pager.animateScrollToPage(target)
    }
    // 左右滑动停下 → 选中那个频道
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { page ->
            val id = latestIds.value.getOrNull(page) ?: return@collect
            if (id != latestChannel.value) latestOnChannel.value(id)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = widthClass() == WidthClass.Compact
        // 设计稿 S03：412 × 892 的屏上 Hero 544 dp（宽 × 1.32）；平板是左文右图，矮一些
        val heroHeight = if (compact) {
            (maxWidth * 1.32f).coerceIn(440.dp, 600.dp).coerceAtMost(maxHeight * .82f)
        } else {
            420.dp.coerceAtMost(maxHeight * .72f)
        }
        val hero = recHeroOf(ui, discover)
        val continueList = remember(ui.history, ui.ready, ui.hidden) { ui.history.continueWatching(vm::hasSite, ui.hidden) }
        val catalogRows = recCatalogRows(discover, hero is RecHero.Catalog)
        val skeleton = ui.homeLoading && ui.homeItems.isEmpty()
        // 整页都拿不到内容时才用整页错误（设计稿 S20）；还有继续观看或目录内容时只补一行错误；重试中先显示骨架
        val fullError = !skeleton && ui.homeError != null && ui.homeItems.isEmpty() && ui.homeLoaded && hero == null &&
            continueList.isEmpty() && catalogRows.none { it.hasContent }
        val heroShown = skeleton || hero != null

        val statusPx = with(density) { statusTop.toPx() }
        val heroPx = with(density) { heroHeight.toPx() }
        val fadePx = with(density) { StripHeight.toPx() }

        // 频道条的位置：推荐页跟着 Hero 底边走，到状态栏下吸住；其余频道一直吸顶；左右滑动时在两者之间过渡
        fun stripTop(): Float {
            val recTop = if (!heroShown) {
                statusPx
            } else {
                val bottom = if (recState.firstVisibleItemIndex == 0) heroPx - recState.firstVisibleItemScrollOffset else Float.NEGATIVE_INFINITY
                maxOf(statusPx, bottom - blockPx)
            }
            // 推荐固定在第一页
            val t = (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, 1f)
            return recTop + (statusPx - recTop) * t
        }

        // 吸顶程度：频道条最后 48 dp 的行程里磨砂层淡入
        fun docked(): Float = ((statusPx + fadePx - stripTop()) / fadePx).coerceIn(0f, 1f)

        val docking by remember(heroShown, statusPx, heroPx, recState, pager) { derivedStateOf { docked() > 0f } }
        val lightIcons by remember(compact, heroShown, statusPx, heroPx, recState, pager) {
            derivedStateOf { compact && heroShown && docked() < .5f }
        }
        StatusBarIcons(light = lightIcons)

        val current = channels.firstOrNull { it.id == channelId } ?: HomeChannel.Rec
        val libClass = ui.currentClass ?: ui.classes.firstOrNull()
        val refreshing = when (current) {
            HomeChannel.Rec -> ui.refreshing || discover.refreshing
            HomeChannel.Lib -> libClass?.let { ui.category(it.typeId) }?.let { it.loading && it.items.isNotEmpty() } == true
            is HomeChannel.SiteClass -> ui.category(current.cls.typeId).let { it.loading && it.items.isNotEmpty() }
        }
        val onRefresh: () -> Unit = {
            when (current) {
                HomeChannel.Rec -> onRefreshRec()
                HomeChannel.Lib -> libClass?.let { vm.loadCategory(it.typeId, reset = true) }
                is HomeChannel.SiteClass -> vm.loadCategory(current.cls.typeId, reset = true)
            }
        }

        val ptr = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = onRefresh,
            state = ptr,
            modifier = Modifier.fillMaxSize(),
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = ptr, isRefreshing = refreshing,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = dockDp),
                )
            },
        ) {
            Box(Modifier.fillMaxSize().hazeSource(haze)) {
                HorizontalPager(
                    state = pager,
                    key = { latestIds.value.getOrElse(it) { "#$it" } },
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    when (val ch = channels.getOrNull(page) ?: return@HorizontalPager) {
                        HomeChannel.Rec -> RecPage(
                            container, ui, vm, site, open, openPanel, discover,
                            hero = hero, heroHeight = heroHeight, compact = compact, skeleton = skeleton, fullError = fullError,
                            continueList = continueList, catalogRows = catalogRows, dockDp = dockDp, state = recState,
                            channelIds = ids, onChannel = onChannel, tags = tags, onTag = onTag, actions = actions,
                        )
                        HomeChannel.Lib -> LibPage(
                            ui, vm, site, open, openPanel, dockDp, gridStates,
                            current = pager.settledPage == page,
                            filtersOpen = filtersOpen, onFiltersToggle = { filtersOpen = !filtersOpen },
                        )
                        is HomeChannel.SiteClass -> ClassPage(
                            ui, vm, site, ch.cls, open, openPanel, dockDp, gridStates,
                            filtersOpen = filtersOpen, onFiltersToggle = { filtersOpen = !filtersOpen },
                        )
                    }
                }
            }
        }

        // 吸顶：状态栏 + 频道条共用一层 thin 磨砂，频道条贴到状态栏下的最后 48 dp 里淡入
        if (docking) {
            Box(
                Modifier.fillMaxWidth().height(dockDp)
                    .graphicsLayer { alpha = docked() }
                    .frosted(haze, FrostLevel.Thin),
            ) {
                HorizontalDivider(Modifier.align(Alignment.BottomStart), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .4f))
            }
        }
        Column(
            Modifier.fillMaxWidth()
                .offset { IntOffset(0, stripTop().roundToInt()) }
                .onSizeChanged { blockPx = it.height },
        ) {
            OfflineBanner(ui.offline)
            ChannelStrip(channels, channelId, site, ui.siteEntry, onSelect = onChannel, onManage = { actions.onManage(0) })
        }
    }
}

/** Hero 上状态栏图标用浅色（大图顶部压了一层暗色）；吸顶后与离开首页时还原成跟随主题。 */
@Composable
private fun StatusBarIcons(light: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    val dark = MaterialTheme.colorScheme.surface.luminance() < .5f
    DisposableEffect(light, dark) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.isAppearanceLightStatusBars = !light && !dark
        onDispose { controller?.isAppearanceLightStatusBars = !dark }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

// ------------------------------------------------------------------------------------- 频道条

/**
 * 频道条（设计稿 S03 `.chan-strip`）：文字页签，不是胶囊。未选中 15 sp 中等字重，选中 19 sp 特粗、
 * 下面一条 18 × 4 dp 的主色短条；右侧 28 dp 渐隐，最右是「频道管理」。片库频道带当前站点的头像。
 */
@Composable
private fun ChannelStrip(
    channels: List<HomeChannel>,
    selected: String,
    site: Site,
    entry: SiteEntry?,
    onSelect: (String) -> Unit,
    onManage: () -> Unit,
) {
    val rowState = rememberLazyListState()
    val index = channels.indexOfFirst { it.id == selected }
    LaunchedEffect(index) { if (index >= 0) rowState.animateScrollToItem((index - 1).coerceAtLeast(0)) }
    Row(Modifier.fillMaxWidth().height(StripHeight), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(
            state = rowState,
            modifier = Modifier.weight(1f).fillMaxHeight().fadeEnd(28.dp),
            contentPadding = PaddingValues(start = 20.dp, end = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(channels, key = { it.id }) { ch ->
                StripTab(ch, ch.id == selected, site, entry) { onSelect(ch.id) }
            }
        }
        IconButton(onClick = onManage, modifier = Modifier.width(52.dp).fillMaxHeight()) {
            Icon(Icons.Rounded.GridView, "频道管理", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun StripTab(channel: HomeChannel, selected: Boolean, site: Site, entry: SiteEntry?, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxHeight().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (channel == HomeChannel.Lib) {
                SiteAvatar(site.name, site.key, size = 18.dp, kind = entry?.kind)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                channel.title,
                color = if (selected) c.onSurface else c.onSurfaceVariant,
                fontSize = if (selected) 19.sp else 15.sp,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier.size(18.dp, 4.dp).clip(RoundedCornerShape(2.dp))
                .background(if (selected) c.primary else Color.Transparent),
        )
    }
}

/** 右侧渐隐（设计稿 `.chan-track` 的 mask）：最后 [width] 从不透明过渡到透明。 */
private fun Modifier.fadeEnd(width: Dp): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val w = width.toPx()
        if (size.width > w) {
            drawRect(
                Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - w, endX = size.width),
                blendMode = BlendMode.DstIn,
            )
        }
    }

// ------------------------------------------------------------------------------------- 推荐

/**
 * 推荐频道（设计稿 S03）：Hero 轮播 → 继续观看 → 本周播出 → 热播推荐（站点内容，标站点头像与名字）
 * → 目录内容行（标「豆瓣」「TMDB」）→ 按题材逛逛 → 页脚。Hero 以下是表面色，不铺氛围底（v0.7）。
 */
@Composable
private fun RecPage(
    container: AppContainer,
    ui: HomeUiState,
    vm: HomeViewModel,
    site: Site,
    open: (NavKey) -> Unit,
    openPanel: (Boolean) -> Unit,
    discover: DiscoverUiState,
    hero: RecHero?,
    heroHeight: Dp,
    compact: Boolean,
    skeleton: Boolean,
    fullError: Boolean,
    continueList: List<VodRecord>,
    catalogRows: List<CatalogSection>,
    dockDp: Dp,
    state: LazyListState,
    channelIds: List<String>,
    onChannel: (String) -> Unit,
    tags: Map<String, String>,
    onTag: (CatalogChannelDef, String) -> Unit,
    actions: CatalogActions,
) {
    val width = widthClass()
    val style = styleOf(ui.homeItems)
    val siteHero = hero as? RecHero.Site
    val rest = ui.homeItems.drop(siteHero?.items?.size ?: 0)
    // 设计稿 S05：没有 Hero、又关掉了壁纸时，用推荐第一张封面取色，让渐变背景有主题
    val context = LocalContext.current
    LaunchedEffect(hero == null, ui.wallpaper, ui.homeItems.firstOrNull()?.vodPic) {
        if (hero != null || ui.wallpaper != null) return@LaunchedEffect
        applyCoverSeed(container, context, ui.homeItems.firstOrNull()?.vodPic)
    }
    if (fullError) {
        Box(Modifier.fillMaxSize().padding(top = dockDp)) {
            EmptyState(
                Icons.Rounded.CloudOff, "「${site.name}」首页没加载出来", ui.homeError,
                tone = Tone.Error,
                primary = "重试" to vm::retryHome,
                secondary = "换个站点" to { openPanel(false) },
            )
        }
        return
    }
    Box(Modifier.fillMaxSize()) {
        if (hero == null && !skeleton) NoHeroBackdrop(ui.wallpaper, dockDp)
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = if (skeleton || hero != null) 0.dp else dockDp + 4.dp, bottom = 24.dp + LocalBottomBarInset.current),
        ) {
            if (skeleton) {
                item("skeleton") { HomeSkeleton(heroHeight = heroHeight.value.roundToInt()) }
                return@LazyColumn
            }
            when (hero) {
                is RecHero.Site -> item("hero") {
                    val kicker = listOfNotNull(ui.recTitle ?: "今日精选", site.name.takeIf { ui.recSource == HomeRec.Source }).joinToString(" · ")
                    SiteHeroCarousel(container, hero.items, site, ui.history, heroHeight, compact, kicker, open, vm::recRoute)
                }
                is RecHero.Catalog -> item("hero") {
                    CatalogHeroCarousel(container, hero.section, discover, heroHeight, compact, actions)
                }
                null -> Unit
            }
            if (ui.homeError != null) item("error") {
                Box(Modifier.padding(horizontal = Space.Page, vertical = 8.dp)) {
                    InlineError("「${site.name}」首页没加载出来", ui.homeError, vm::retryHome)
                }
            }
            if (continueList.isNotEmpty()) item("continue") {
                Column {
                    SectionTitle("继续观看", action = "全部", onAction = { open(HistoryRoute) })
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = Space.Page)) {
                        items(continueList, key = { it.id }) { r ->
                            ContinueCard(
                                r, Modifier.width(if (width == WidthClass.Compact) 220.dp else 260.dp),
                                onClick = { resume(open, r) },
                                onLongClick = { open(DetailRoute(r.sourceKey, r.vodId, r.vodName, r.vodPic)) },
                            )
                        }
                    }
                }
            }
            catalogRows.firstOrNull { it.layout == CatalogLayout.Airing }?.let { section ->
                item("airing") { AiringRow(section, tv = false, onDetail = actions.onDetail, onCalendar = { actions.onCalendar(section) }) }
            }
            if (rest.isNotEmpty()) {
                item("recHead") {
                    val more = recMore(ui, channelIds, onChannel, open)
                    CatalogRowHead(ui.recTitle ?: "热播推荐", more?.first, more?.second, tv = false, tag = recTag(ui, site))
                }
                if (style.isList) {
                    itemsIndexed(rest, key = { i, it -> "rec#${it.vodId}#$i" }) { _, item ->
                        VodCard(
                            item, onClick = { openItem(vm, open, site, item, null) }, style = style,
                            modifier = Modifier.padding(horizontal = Space.Page, vertical = 4.dp),
                        )
                    }
                } else {
                    // 设计稿 S03：站点推荐是横排卡片架，卡片形状由站点 style 决定
                    item("recShelf") {
                        val cardWidth = when {
                            style.ratio >= 1.2f -> 200.dp
                            style.isOval -> 96.dp
                            width == WidthClass.Compact -> 112.dp
                            else -> 132.dp
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = Space.Page)) {
                            itemsIndexed(rest, key = { i, it -> "rec#${it.vodId}#$i" }) { _, item ->
                                VodCard(item, onClick = { openItem(vm, open, site, item, null) }, style = style, modifier = Modifier.width(cardWidth))
                            }
                        }
                    }
                }
            }
            HomeChannels.recBoards.forEach { def ->
                item("board:${def.id}") {
                    DoubanBoardRow(
                        def = def, tag = tags.tagOf(def), board = discover.boards[boardId(def.type, tags.tagOf(def))],
                        tv = false, onTag = { onTag(def, it) }, onItem = actions.onDetail, onMore = actions.onList,
                    )
                }
            }
            catalogRows.filter { it.hasContent && it.layout != CatalogLayout.Airing && it.layout != CatalogLayout.Genre }.forEach { section ->
                item("cat:${section.id}") {
                    val onMore = { actions.onList(section) }
                    val tag: @Composable () -> Unit = { RowSourceTag(sectionSource(section.id), catalog = true) }
                    if (section.layout == CatalogLayout.Landscape) {
                        LandscapeRow(section, tv = false, onDetail = actions.onDetail, onMore = onMore, tag = tag)
                    } else {
                        PosterRow(section, tv = false, onDetail = actions.onDetail, onMore = onMore, tag = tag)
                    }
                }
            }
            catalogRows.firstOrNull { it.layout == CatalogLayout.Genre && it.hasContent }?.let { section ->
                item("genres") { GenreRow(section, tv = false, onGenre = actions.onGenre, onMore = { actions.onList(section) }) }
            }
            if (rest.isEmpty() && hero == null && continueList.isEmpty() && catalogRows.none { it.hasContent } &&
                !ui.homeLoading && ui.homeError == null && ui.homeLoaded
            ) {
                item("noRec") {
                    Box(Modifier.fillMaxWidth().height(360.dp)) {
                        val canBrowse = ui.classes.isNotEmpty() && HomeChannels.LIB in channelIds
                        EmptyState(
                            Icons.Rounded.SearchOff, "这个站点没有推荐",
                            if (canBrowse) "到「片库」频道按分类浏览。" else "站点首页没有返回分类和推荐。",
                            tone = Tone.Neutral, shape = MaterialShapes.Puffy,
                            primary = if (canBrowse) "打开片库" to { onChannel(HomeChannels.LIB) } else null,
                        )
                    }
                }
            }
            if (discover.prefs.enabled) item("footer") {
                DiscoverFooter(
                    showTmdb = discover.prefs.providerEnabled(DiscoverProvider.Tmdb),
                    onEdit = { actions.onManage(1) },
                    editLabel = "编辑推荐页",
                )
            }
        }
    }
}

/** 「热播推荐」行尾：站点推荐去片库频道浏览全部；观看历史去记录页；豆瓣热播没有下一级。 */
private fun recMore(ui: HomeUiState, channelIds: List<String>, onChannel: (String) -> Unit, open: (NavKey) -> Unit): Pair<String, () -> Unit>? = when {
    ui.recSource == HomeRec.History -> "全部" to { open(HistoryRoute) }
    ui.recSource == HomeRec.Source && HomeChannels.LIB in channelIds -> "片库" to { onChannel(HomeChannels.LIB) }
    ui.recSource == HomeRec.Source -> channelIds.firstOrNull { it != HomeChannels.REC && it != HomeChannels.LIB }
        ?.let { id -> "更多" to { onChannel(id) } }
    else -> null
}

/** 「热播推荐」的来源标签（`.row-from`）：站点内容是头像 + 站点名，豆瓣热播标「豆瓣」。 */
private fun recTag(ui: HomeUiState, site: Site): (@Composable () -> Unit)? = when (ui.recSource) {
    HomeRec.Source -> ({ RowSourceTag(site.name, catalog = false) { SiteAvatar(site.name, site.key, size = 14.dp, kind = ui.siteEntry?.kind) } })
    HomeRec.Douban -> ({ RowSourceTag(DiscoverProvider.Douban.label, catalog = true) })
    HomeRec.History -> null
}

/** 没有 Hero 时推荐页顶部的底色（设计稿 S05）：有配置壁纸铺壁纸，否则用封面取色的渐变，不铺纯表面色。 */
@Composable
private fun NoHeroBackdrop(wallpaper: String?, top: Dp) {
    val c = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth()) {
        if (wallpaper != null) {
            AsyncImage(wallpaper, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(top + 280.dp), alpha = .55f)
        } else {
            Box(
                Modifier.fillMaxWidth().height(top + 320.dp).background(
                    Brush.verticalGradient(
                        0f to c.primaryContainer.copy(alpha = .55f),
                        0.55f to c.tertiaryContainer.copy(alpha = .28f),
                        1f to c.surface,
                    ),
                ),
            )
        }
        Box(Modifier.fillMaxWidth().height(top + 280.dp).background(Brush.verticalGradient(0f to Color.Transparent, 1f to c.surface)))
    }
}

// ------------------------------------------------------------------------------------- Hero

/**
 * Hero 轮播（设计稿 S03）：6 秒自动轮换，手指按住暂停，停下的那一页决定主题色。
 * 每一页的大图各自是一个 Haze 源，页上的圆钮是压在大图上的玻璃（[glassOver]）。
 */
@Composable
private fun <T> HeroCarousel(
    items: List<T>,
    height: Dp,
    onImage: Boolean,
    onSettled: suspend (T) -> Unit,
    page: @Composable BoxScope.(item: T, haze: HazeState, dots: @Composable () -> Unit) -> Unit,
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
    LaunchedEffect(pager.settledPage, items) { items.getOrNull(pager.settledPage)?.let { onSettled(it) } }
    HorizontalPager(
        state = pager,
        modifier = Modifier.fillMaxWidth().height(height).pointerInput(Unit) {
            detectTapGestures(onPress = { paused = true; tryAwaitRelease(); paused = false })
        },
    ) { index ->
        val item = items.getOrNull(index) ?: return@HorizontalPager
        val heroHaze = rememberHazeState()
        Box(Modifier.fillMaxSize()) {
            page(item, heroHaze) { HeroDots(items.size, pager.currentPage, onImage) }
        }
    }
}

/**
 * Hero 大图：手机整屏是图，顶部压一层暗色给状态栏、底部沉进表面色；平板左文右图，背后是 35% 的同一张图。
 * 大图是 [haze] 的模糊源，圆钮在它上面取玻璃。
 */
@Composable
private fun BoxScope.HeroBackdrop(picture: String?, title: String, compact: Boolean, haze: HazeState) {
    val surface = MaterialTheme.colorScheme.surface
    Box(Modifier.matchParentSize().hazeSource(haze)) {
        if (!picture.isNullOrBlank()) {
            if (compact) {
                AsyncImage(picture, title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                AsyncImage(picture, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().background(surface), alpha = .35f)
                AsyncImage(
                    picture, title, contentScale = ContentScale.Crop,
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 48.dp, top = 40.dp, bottom = StripHeight + 16.dp)
                        .fillMaxHeight().aspectRatio(2f / 3f, matchHeightConstraintsFirst = true).clip(RoundedCornerShape(20.dp)),
                )
            }
        }
        if (compact) {
            Box(Modifier.fillMaxWidth().height(140.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .45f), Color.Transparent))))
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    .42f to Color.Transparent,
                    .8f to if (compact) Color.Black.copy(alpha = .45f) else Color.Transparent,
                    1f to surface,
                ),
            ),
        )
    }
}

/** Hero 文字区：贴在频道条上方（设计稿 hero-body 距底 80 dp）。 */
@Composable
private fun BoxScope.HeroCopy(compact: Boolean, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.align(Alignment.BottomStart)
            .then(if (compact) Modifier.fillMaxWidth() else Modifier.widthIn(max = 500.dp))
            .padding(start = if (compact) Space.Page else 40.dp, end = Space.Page, bottom = StripHeight + 22.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

/** 片名（v0.7 `.film-title-xl`）：宋体 900、42 sp，大图上白字带投影；平板压在表面色上用正文色。 */
@Composable
private fun HeroTitle(text: String, onImage: Boolean) {
    Text(
        text, maxLines = 2, overflow = TextOverflow.Ellipsis,
        style = if (onImage) {
            FilmTitleXlStyle.copy(fontSize = 42.sp, lineHeight = 46.sp)
        } else {
            FilmTitleXlStyle.copy(fontSize = 40.sp, lineHeight = 44.sp, color = MaterialTheme.colorScheme.onSurface, shadow = null)
        },
    )
}

/** 小标签（设计稿 `.hero-kicker`「今日精选 · 豆瓣剧集榜」）。 */
@Composable
private fun HeroKickerChip(text: String, onImage: Boolean) {
    val c = MaterialTheme.colorScheme
    Surface(
        color = if (onImage) Color.White.copy(alpha = .16f) else c.secondaryContainer,
        contentColor = if (onImage) Color.White else c.onSecondaryContainer,
        shape = RoundedCornerShape(9.dp),
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(14.dp))
            Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Hero 的次要动作：48 dp 玻璃圆钮（v0.7 `.icon-btn.gl`），模糊取自下面的大图。 */
@Composable
private fun HeroGlassButton(icon: ImageVector, description: String, haze: HazeState, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(48.dp).glassOver(haze, CircleShape, GlassLevel.Regular),
        colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
    ) { Icon(icon, description) }
}

/** 轮播指示点（设计稿 hero-dots：在动作按钮下面）。 */
@Composable
private fun HeroDots(count: Int, index: Int, onImage: Boolean) {
    if (count < 2) return
    val base = if (onImage) Color.White else MaterialTheme.colorScheme.onSurface
    Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val active = i == index
            Box(Modifier.height(6.dp).width(if (active) 18.dp else 6.dp).clip(RoundedCornerShape(3.dp)).background(base.copy(alpha = if (active) .95f else .4f)))
        }
    }
}

/**
 * 站点 Hero：分体按钮仍是 M3 56 dp——有记录时「继续 第 N 集」，箭头展开「从头播放、选集、换线路」；没有记录时「播放」。
 * 豆瓣热播、观看历史这类没有站点 id 的条目改成「搜索片源」「继续观看」。收藏与详情是玻璃圆钮。
 */
@Composable
private fun SiteHeroCarousel(
    container: AppContainer,
    items: List<VodItem>,
    site: Site,
    history: List<VodRecord>,
    height: Dp,
    compact: Boolean,
    kicker: String,
    open: (NavKey) -> Unit,
    special: (VodItem) -> NavKey?,
) {
    val context = LocalContext.current
    HeroCarousel(
        items = items, height = height, onImage = compact,
        onSettled = { applyCoverSeed(container, context, it.vodPic) },
    ) { item, haze, dots ->
        HeroBackdrop(item.vodPic, item.vodName, compact, haze)
        SiteHeroCopy(
            container, item, site,
            record = history.firstOrNull { it.sourceKey == site.key && it.vodId == item.vodId },
            special = special(item), kicker = kicker, compact = compact, haze = haze, open = open, dots = dots,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BoxScope.SiteHeroCopy(
    container: AppContainer,
    item: VodItem,
    site: Site,
    record: VodRecord?,
    special: NavKey?,
    kicker: String,
    compact: Boolean,
    haze: HazeState,
    open: (NavKey) -> Unit,
    dots: @Composable () -> Unit,
) {
    val onImage = compact && !item.vodPic.isNullOrBlank()
    val subColor = if (onImage) Color.White.copy(alpha = .85f) else MaterialTheme.colorScheme.onSurfaceVariant
    val collect by remember(site.key, item.vodId) { container.favorites.observe(site.key, item.vodId) }.collectAsState(null)
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    HeroCopy(compact) {
        HeroKickerChip(kicker, onImage)
        HeroTitle(item.vodName, onImage)
        // meta：备注角标 / 年份 / 类型 / 评分（设计稿 hero-meta；评分从 remarks 解析，第三色加粗）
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
        item.vodContent?.takeIf(String::isNotBlank)?.let { desc ->
            Text(desc, color = subColor, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 20.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(2.dp))
        if (special != null) {
            Button(onClick = { open(special) }, modifier = Modifier.height(56.dp)) {
                Icon(if (special is SearchQueryRoute) Icons.Rounded.Search else Icons.Rounded.PlayArrow, null, Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (special is SearchQueryRoute) "搜索片源" else "继续观看")
            }
        } else {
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
                Spacer(Modifier.width(10.dp))
                HeroGlassButton(
                    if (collect != null) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkAdd,
                    if (collect != null) "取消收藏" else "收藏", haze,
                ) {
                    scope.launch {
                        if (collect != null) container.favorites.remove(site.key, item.vodId)
                        else container.favorites.add(VodCollect(sourceKey = site.key, vodId = item.vodId, updateTime = 0, name = item.vodName, pic = item.vodPic, siteName = site.name, remarks = item.vodRemarks))
                    }
                }
                Spacer(Modifier.width(10.dp))
                HeroGlassButton(Icons.Rounded.Info, "详情", haze) { open(DetailRoute(site.key, item.vodId, item.vodName, item.vodPic)) }
            }
        }
        dots()
    }
}

/**
 * 目录 Hero（站点推荐不够时，设计稿 S03「今日精选」）：目录条目没有播放地址，
 * 主按钮是「查找片源」（在已有站点里按片名搜），玻璃圆钮打开目录详情。
 */
@Composable
private fun CatalogHeroCarousel(
    container: AppContainer,
    section: CatalogSection,
    discover: DiscoverUiState,
    height: Dp,
    compact: Boolean,
    actions: CatalogActions,
) {
    val context = LocalContext.current
    HeroCarousel(
        items = section.items, height = height, onImage = compact,
        onSettled = { item ->
            actions.onHero(item)
            applyCoverSeed(container, context, item.poster ?: item.backdrop)
        },
    ) { item, haze, dots ->
        val picture = if (compact) item.poster ?: item.backdrop else item.backdrop ?: item.poster
        HeroBackdrop(picture, item.title, compact, haze)
        val onImage = compact && !picture.isNullOrBlank()
        val subColor = if (onImage) Color.White.copy(alpha = .85f) else MaterialTheme.colorScheme.onSurfaceVariant
        HeroCopy(compact) {
            HeroKickerChip(section.subtitle ?: "今日精选", onImage)
            HeroTitle(item.title, onImage)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val parts = listOfNotNull(item.year?.toString(), item.typeLabel, item.genres.take(2).joinToString(" ").takeIf(String::isNotEmpty))
                Text(parts.joinToString(" / "), color = subColor, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                item.scoreLabel?.let { score ->
                    Text("/", color = subColor, style = MaterialTheme.typography.labelMedium)
                    Text("${item.ratingSource.orEmpty()} $score".trim(), color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
            }
            val intro = item.overview ?: discover.heroIntro.takeIf { discover.heroIntroId == item.id }
            intro?.takeIf(String::isNotBlank)?.let {
                Text(it, color = subColor, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 20.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { actions.onSearch(item) }, modifier = Modifier.height(56.dp)) {
                    Icon(Icons.Rounded.Search, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("查找片源")
                }
                Spacer(Modifier.width(10.dp))
                HeroGlassButton(Icons.Rounded.Info, "详情", haze) { actions.onDetail(item) }
            }
            dots()
        }
    }
}

// ------------------------------------------------------------------------------------- 片库与站点分类

/**
 * 片库频道（设计稿 S03 `.lib-head`）：顶上是当前片源行（头像、站点名、「仓库 · 线路 · 延迟」、更换），
 * 下面是站点分类 Chip，再下面是原来的分类网格（筛选、翻页、网格 / 列表切换都不变）。
 */
@Composable
private fun LibPage(
    ui: HomeUiState,
    vm: HomeViewModel,
    site: Site,
    open: (NavKey) -> Unit,
    openPanel: (Boolean) -> Unit,
    dockDp: Dp,
    gridStates: HashMap<String, LazyGridState>,
    current: Boolean,
    filtersOpen: Boolean,
    onFiltersToggle: () -> Unit,
) {
    // 片库频道默认停在第一个分类
    LaunchedEffect(current, ui.tab, ui.classes.size) {
        if (current && ui.tab == 0 && ui.classes.isNotEmpty()) vm.selectTab(1)
    }
    val cls = ui.currentClass ?: ui.classes.firstOrNull()
    if (cls == null) {
        Column(Modifier.fillMaxSize().padding(top = dockDp)) {
            Box(Modifier.padding(horizontal = Space.Page)) { LibHead(ui, site, openPanel) }
            EmptyState(
                Icons.Rounded.SearchOff, "这个站点没有分类", "站点首页没有返回分类。换一个站点看看。",
                tone = Tone.Neutral, primary = "换个站点" to { openPanel(false) },
            )
        }
        return
    }
    val groups = ui.filters[cls.typeId].orEmpty()
    CategoryPane(
        state = ui.category(cls.typeId),
        groups = groups,
        // 以源实际返回的 filters 为准：配置里的 filterable 常被爬虫站点写成 0，但 homeContent 仍带完整筛选
        filterable = groups.isNotEmpty(),
        onFilter = { k, v -> vm.setFilter(cls.typeId, k, v) },
        onReset = { vm.resetFilters(cls.typeId) },
        onLoadMore = { vm.loadMore(cls.typeId) },
        onRetry = { vm.loadCategory(cls.typeId, reset = true) },
        onItem = { openItem(vm, open, site, it, cls) },
        contentPadding = PaddingValues(top = dockDp, bottom = 16.dp + LocalBottomBarInset.current),
        gridState = gridStates.getOrPut("${site.key}|lib|${cls.typeId}") { LazyGridState() },
        forceList = if (cls.folder) true else null,
        onOtherSites = { openPanel(false) },
        header = {
            item(span = { GridItemSpan(maxLineSpan) }, key = "#libHead") { LibHead(ui, site, openPanel) }
            item(span = { GridItemSpan(maxLineSpan) }, key = "#classes") { ClassChips(ui, vm, filtersOpen, onFiltersToggle) }
        },
        filtersExpanded = filtersOpen,
        onFiltersToggle = onFiltersToggle,
        title = cls.typeName,
        siteName = site.name,
        viewToggle = true,
    )
}

/** 站点分类频道（频道管理里从「当前站点的分类」加进来的）：直接是这个分类的网格。 */
@Composable
private fun ClassPage(
    ui: HomeUiState,
    vm: HomeViewModel,
    site: Site,
    cls: VodClass,
    open: (NavKey) -> Unit,
    openPanel: (Boolean) -> Unit,
    dockDp: Dp,
    gridStates: HashMap<String, LazyGridState>,
    filtersOpen: Boolean,
    onFiltersToggle: () -> Unit,
) {
    LaunchedEffect(cls.typeId) { vm.ensureCategory(cls.typeId) }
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
        contentPadding = PaddingValues(top = dockDp, bottom = 16.dp + LocalBottomBarInset.current),
        gridState = gridStates.getOrPut("${site.key}|cls|${cls.typeId}") { LazyGridState() },
        forceList = if (cls.folder) true else null,
        onOtherSites = { openPanel(false) },
        filtersExpanded = filtersOpen,
        onFiltersToggle = onFiltersToggle,
        title = cls.typeName,
        siteName = site.name,
        viewToggle = true,
    )
}

/**
 * 片源行（设计稿 S03 `.lib-head`）：36 dp 头像（按站点类型形变）、站点名、「仓库 · 线路 · 延迟」，
 * 右侧「更换」打开切源面板；长按直接测速（原来源胶囊的长按）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibHead(ui: HomeUiState, site: Site, openPanel: (Boolean) -> Unit) {
    val c = MaterialTheme.colorScheme
    val entry = ui.siteEntry
    val shape = RoundedCornerShape(20.dp)
    Surface(shape = shape, color = c.surfaceContainer, modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)) {
        Row(
            Modifier.combinedClickable(onClick = { openPanel(false) }, onLongClick = { openPanel(true) })
                .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SiteAvatar(
                name = site.name, key = site.key, size = 36.dp,
                health = when {
                    entry?.latencyMs != null -> true
                    entry?.failed == true -> false
                    else -> null
                },
                kind = entry?.kind,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(site.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val line = listOfNotNull(
                    ui.subscription?.name?.takeIf(String::isNotBlank),
                    ui.lineName?.takeIf(String::isNotBlank),
                    latencyText(entry?.latencyMs, entry?.failed == true).takeIf(String::isNotEmpty),
                ).joinToString(" · ")
                if (line.isNotEmpty()) {
                    Text(line, fontSize = 11.sp, lineHeight = 15.sp, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            FilledTonalButton(onClick = { openPanel(false) }, contentPadding = PaddingValues(horizontal = 14.dp)) {
                Icon(Icons.Rounded.SwapHoriz, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("更换")
            }
        }
    }
}

/** 站点分类 Chip：已选中的分类再点一次展开 / 收起筛选（设计稿 S06「点入口或当前分类标签均可展开」）。 */
@Composable
private fun ClassChips(ui: HomeUiState, vm: HomeViewModel, filtersOpen: Boolean, onToggleFilters: () -> Unit) {
    if (ui.classes.isEmpty()) return
    val state = rememberLazyListState()
    LaunchedEffect(ui.tab, ui.classes.size) {
        if (ui.tab > 0) state.animateScrollToItem((ui.tab - 2).coerceIn(0, ui.classes.lastIndex))
    }
    LazyRow(
        Modifier.bleed(Space.Page).padding(vertical = 4.dp),
        state = state,
        contentPadding = PaddingValues(horizontal = Space.Page),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(ui.classes, key = { _, c -> c.typeId }) { i, cls ->
            val active = ui.tab == i + 1
            val groups = ui.filters[cls.typeId].orEmpty()
            val st = ui.category(cls.typeId)
            val changed = if (st.filters.isEmpty()) 0 else changedFilterCount(groups, st.filters, filterDefaults(groups))
            val canFilter = groups.isNotEmpty()
            ClassChip(selected = active, onClick = { if (active && canFilter) onToggleFilters() else vm.selectTab(i + 1) }) {
                if (cls.folder) Icon(Icons.Rounded.Folder, null, Modifier.size(16.dp))
                Text(cls.typeName)
                if (canFilter && (active || changed > 0)) Icon(Icons.Rounded.Tune, null, Modifier.size(14.dp))
                if (changed > 0) FilterCountBadge(changed)
                if (active && canFilter) Icon(if (filtersOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun ClassChip(selected: Boolean, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Surface(
        onClick = onClick, shape = shape,
        color = if (selected) c.secondaryContainer else Color.Transparent,
        contentColor = if (selected) c.onSecondaryContainer else c.onSurfaceVariant,
        border = if (selected) null else BorderStroke(1.dp, c.outlineVariant),
    ) {
        Row(Modifier.height(34.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium)) {
                content()
            }
        }
    }
}
