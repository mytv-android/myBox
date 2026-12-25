package com.github.mytv.box.ui.home

import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import com.github.mytv.box.ui.components.ListTypes
import com.github.mytv.box.ui.components.ListWindows
import com.github.mytv.box.ui.components.LocalBottomBarInset
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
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
import com.github.mytv.box.ui.components.RowReveal
import com.github.mytv.box.ui.components.SectionTitle
import com.github.mytv.box.ui.components.rememberRowReveal
import com.github.mytv.box.ui.components.rememberShelfState
import com.github.mytv.box.ui.components.rememberStage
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
import com.github.mytv.box.ui.discover.WarmPosterTexts
import com.github.mytv.box.ui.navigation.DetailRoute
import com.github.mytv.box.ui.navigation.HistoryRoute
import com.github.mytv.box.ui.navigation.SearchQueryRoute
import com.github.mytv.box.ui.navigation.VodPlayerRoute
import com.github.mytv.box.ui.theme.CoverColor
import com.github.mytv.box.ui.theme.FilmTitleXlStyle
import com.github.mytv.box.ui.theme.FrostLevel
import com.github.mytv.box.ui.theme.GlassLevel
import com.github.mytv.box.ui.theme.LocalWindowSurface
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.theme.ThemedBlock
import com.github.mytv.box.ui.theme.blurSource
import com.github.mytv.box.ui.theme.frosted
import com.github.mytv.box.ui.theme.glassOver
import com.github.mytv.box.ui.theme.themedItem
import com.github.mytv.box.ui.theme.windowSurfaceBrush
import com.github.mytv.box.ui.vod.CategoryPane
import com.github.mytv.box.ui.vod.EmptyState
import com.github.mytv.box.ui.vod.HomeSkeleton
import com.github.mytv.box.ui.vod.InlineError
import com.github.mytv.box.ui.vod.OfflineBanner
import com.github.mytv.box.ui.vod.SiteAvatar
import com.github.mytv.box.ui.vod.Tone
import com.github.mytv.box.ui.vod.VodCard
import com.github.mytv.box.ui.vod.WarmVodTexts
import com.github.mytv.box.ui.vod.WidthClass
import com.github.mytv.box.ui.vod.remarksLabel
import com.github.mytv.box.ui.vod.returningFromDetail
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
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 频道条高度（设计稿 S03 `.chan-strip`：48 dp，贴在 Hero 底边）。 */
internal val StripHeight = 48.dp

/** 每个站点 / 频道的滚动位置。打开详情、搜索时首页会整个拆掉，只用 remember 的话回来就跳回最上面。 */
internal val ListPositions = Saver<HashMap<String, LazyListState>, HashMap<String, IntArray>>(
    save = { states -> states.mapValuesTo(HashMap()) { (_, s) -> intArrayOf(s.firstVisibleItemIndex, s.firstVisibleItemScrollOffset) } },
    restore = { saved -> saved.mapValuesTo(HashMap()) { (_, p) -> LazyListState(p[0], p[1]) } },
)

/** 同 [ListPositions]，给分类网格用。 */
internal val GridPositions = Saver<HashMap<String, LazyGridState>, HashMap<String, IntArray>>(
    save = { states -> states.mapValuesTo(HashMap()) { (_, s) -> intArrayOf(s.firstVisibleItemIndex, s.firstVisibleItemScrollOffset) } },
    restore = { saved -> saved.mapValuesTo(HashMap()) { (_, p) -> LazyGridState(p[0], p[1]) } },
)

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
    // 换标签时新榜单要现取，取到之前留着上一个标签的内容：整行先消失再弹回来的话页面会跳，遥控器的焦点也会丢
    val held = remember(def.id) { HeldBoard() }
    val fresh = board?.section?.takeIf { it.items.isNotEmpty() }
    val section = fresh ?: held.section ?: return
    val failed = fresh == null && board != null && !board.loading
    val pad = PaddingValues(horizontal = if (tv) 0.dp else Space.Page)
    val shelf = rememberShelfState(if (tv) 156.dp else 122.dp, tv)
    SideEffect {
        if (fresh == null) return@SideEffect
        if (held.section != null && held.tag != tag) shelf.requestScrollToItem(0)
        held.tag = tag
        held.section = fresh
    }
    WarmPosterTexts(section.items)
    Column {
        CatalogRowHead(def.title, "更多", { onMore(section.copy(title = def.title)) }, tv, tag = { RowSourceTag(def.sourceLabel, catalog = true) })
        if (def.tags.size > 1) {
            LazyRow(
                state = rememberShelfState(ChipStep, tv),
                contentPadding = pad,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 10.dp),
            ) {
                items(def.tags, key = { it }, contentType = { ListTypes.Chip }) { t -> BoardTagChip(t, t == tag) { onTag(t) } }
            }
        }
        if (failed) {
            Text(
                "「$tag」没取到内容，换个标签试试", color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(pad).padding(vertical = 12.dp),
            )
            return@Column
        }
        LazyRow(state = shelf, horizontalArrangement = Arrangement.spacedBy(if (tv) 18.dp else 14.dp), contentPadding = pad) {
            items(section.items, key = { it.id }, contentType = { ListTypes.PosterCard }) { item ->
                CatalogPosterCard(item, width = if (tv) 138.dp else 108.dp) { onItem(item) }
            }
        }
    }
}

/** 榜单行上一次显示的内容和它的标签，见 [DoubanBoardRow]。 */
private class HeldBoard {
    var tag = ""
    var section: CatalogSection? = null
}

/**
 * 推荐页上要占一项的豆瓣榜单：取到内容才加进列表，加进去之后换标签、重新加载也不拿掉（否则列表会跳到下一行）。
 *
 * 不能先放空项等内容来了再长出来：屏幕外的行只在列表项数变化时重新提前组合和测量，空着量过的那次不会再量，
 * 等滚到它才现做，一行 30–40 ms，正好卡在甩动里。
 */
@Composable
internal fun rememberShownBoards(discover: DiscoverUiState, tags: Map<String, String>): List<CatalogChannelDef> {
    val shown = remember { mutableSetOf<String>() }
    return HomeChannels.recBoards.filter { def ->
        val loaded = !discover.boards[boardId(def.type, tags.tagOf(def))]?.section?.items.isNullOrEmpty()
        if (loaded) shown += def.id
        def.id in shown
    }
}

/** 榜单标签平均占的宽度（含间距），只用来估一屏能看到几个。 */
private val ChipStep = 80.dp

/**
 * 榜单标签：样子和 M3 的 FilterChip 一样。一行有十来个、每行榜单都有，FilterChip 的插槽、状态色和动画
 * 每个要 12 ms，比一张海报还贵，遥控器快按时后面的海报就来不及提前备好，所以直接画。
 */
@Composable
private fun BoardTagChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Box(
        Modifier.tvFocus(BoardTagShape, 1.05f).minimumInteractiveComponentSize()
            .then(if (selected) Modifier.background(c.secondaryContainer, BoardTagShape) else Modifier.border(1.dp, c.outlineVariant, BoardTagShape))
            .clip(BoardTagShape).selectable(selected, role = Role.Checkbox, onClick = onClick)
            .height(32.dp).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text, color = if (selected) c.onSecondaryContainer else c.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp), maxLines = 1,
        )
    }
}

private val BoardTagShape = RoundedCornerShape(50)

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
 * 其余频道（站点分类）一进来频道条就是吸顶的。左右滑动切换频道，每个频道各自保留滚动位置。
 * Hero 完全离开且列表停止滚动后显示悬浮「片源」按钮，点击打开切源面板；片库不额外添加入口。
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
    val listStates = rememberSaveable(saver = ListPositions) { HashMap() }
    val gridStates = rememberSaveable(saver = GridPositions) { HashMap() }
    // 分类筛选面板：默认收起，展开状态本次会话记住（设计稿 S06）
    var filtersOpen by rememberSaveable { mutableStateOf(false) }
    val recState = listStates.getOrPut("${site.key}|rec") { LazyListState() }

    val ids = remember(channels) { channels.map { it.id } }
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
        val hero = remember(ui.homeItems, ui.homeLoading, discover.prefs, discover.snapshot) { recHeroOf(ui, discover) }
        val continueList = remember(ui.history, ui.ready, ui.hidden) { ui.history.continueWatching(vm::hasSite, ui.hidden) }
        val catalogRows = remember(discover.prefs, discover.snapshot, hero is RecHero.Catalog) { recCatalogRows(discover, hero is RecHero.Catalog) }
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
        val showSourceFab by remember(current, site.key, gridStates, recState, pager, heroShown, statusPx, heroPx) {
            derivedStateOf {
                val contentScrolling = when (current) {
                    HomeChannel.Rec -> recState.isScrollInProgress
                    is HomeChannel.SiteClass -> gridStates["${site.key}|cls|${current.cls.typeId}"]?.isScrollInProgress == true
                }
                sourceFabVisible(docked(), contentScrolling, pager.isScrollInProgress)
            }
        }
        val refreshing = when (current) {
            HomeChannel.Rec -> ui.refreshing || discover.refreshing
            is HomeChannel.SiteClass -> ui.category(current.cls.typeId).let { it.loading && it.items.isNotEmpty() }
        }
        val onRefresh: () -> Unit = {
            when (current) {
                HomeChannel.Rec -> onRefreshRec()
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
            Box(Modifier.fillMaxSize().blurSource(haze)) {
                HorizontalPager(
                    state = pager,
                    key = { latestIds.value.getOrElse(it) { "#$it" } },
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    when (val ch = channels.getOrNull(page) ?: return@HorizontalPager) {
                        HomeChannel.Rec -> ThemedBlock {
                            RecPage(
                                container, ui, vm, site, open, openPanel, discover,
                                hero = hero, heroHeight = heroHeight, compact = compact, skeleton = skeleton, fullError = fullError,
                                continueList = continueList, catalogRows = catalogRows, dockDp = dockDp, state = recState,
                                channelIds = ids, onChannel = onChannel, tags = tags, onTag = onTag, actions = actions,
                                // Hero 看得见、列表和频道都停着的时候才轮播、才换主题色
                                heroActive = {
                                    recState.firstVisibleItemIndex == 0 && !recState.isScrollInProgress &&
                                        pager.currentPage == 0 && !pager.isScrollInProgress
                                },
                                staged = { !returningFromDetail() },
                            )
                        }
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
            ThemedBlock { ChannelStrip(channels, channelId, onSelect = onChannel, onManage = { actions.onManage(0) }) }
        }
        AnimatedVisibility(
            visible = showSourceFab,
            modifier = Modifier.align(Alignment.BottomEnd)
                .padding(end = Space.Page, bottom = LocalBottomBarInset.current + 16.dp),
            enter = fadeIn() + scaleIn(initialScale = .85f),
            exit = fadeOut() + scaleOut(targetScale = .85f),
        ) {
            ExtendedFloatingActionButton(
                onClick = { openPanel(false) },
                shape = RoundedCornerShape(18.dp),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Icon(Icons.Rounded.SwapHoriz, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("片源")
            }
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
 * 下面一条 18 × 4 dp 的主色短条；右侧 28 dp 渐隐，最右是「频道管理」。
 */
@Composable
private fun ChannelStrip(
    channels: List<HomeChannel>,
    selected: String,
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
            items(channels, key = { it.id }, contentType = { ListTypes.Chip }) { ch ->
                StripTab(ch, ch.id == selected) { onSelect(ch.id) }
            }
        }
        IconButton(onClick = onManage, modifier = Modifier.width(52.dp).fillMaxHeight()) {
            Icon(Icons.Rounded.GridView, "频道管理", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun StripTab(channel: HomeChannel, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxHeight().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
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
    heroActive: () -> Boolean,
    staged: () -> Boolean,
) {
    val width = widthClass()
    val scrolled = { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0 }
    // 从别的标签切回来、从别的频道滑回来时数据都在，一屏的大图和卡片挤在一帧里要 50 ms 以上，分几帧搭。
    // 已经往下滚过的，条目得一次放齐（少了位置会丢），改成一行一行地补内容
    val stage = rememberStage(whole = { skeleton || !staged() || scrolled() })
    val rows = rememberRowReveal(staged = { !skeleton && staged() && scrolled() })
    val style = remember(ui.homeItems) { styleOf(ui.homeItems) }
    val siteHero = hero as? RecHero.Site
    val rest = remember(ui.homeItems, siteHero) { ui.homeItems.drop(siteHero?.items?.size ?: 0) }
    val boards = rememberShownBoards(discover, tags)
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
            contentPadding = PaddingValues(top = if (skeleton || hero != null) 0.dp else dockDp + 4.dp, bottom = 24.dp + LocalBottomBarInset.current + SourceFabClearanceDp.dp),
            cacheWindow = ListWindows.shelves(tv = false),
        ) {
            if (skeleton) {
                item("skeleton") { HomeSkeleton(heroHeight = heroHeight.value.roundToInt()) }
                return@LazyColumn
            }
            when (hero) {
                is RecHero.Site -> themedItem("hero", ListTypes.Hero) {
                    val kicker = listOfNotNull(ui.recTitle ?: "今日精选", site.name.takeIf { ui.recSource == HomeRec.Source }).joinToString(" · ")
                    SiteHeroCarousel(container, hero.items, site, ui.history, heroHeight, compact, kicker, open, vm::recRoute, heroActive)
                }
                is RecHero.Catalog -> themedItem("hero", ListTypes.Hero) {
                    CatalogHeroCarousel(container, hero.section, discover, heroHeight, compact, actions, heroActive)
                }
                null -> Unit
            }
            val stage = stage.intValue
            if (stage < 2) return@LazyColumn
            if (ui.homeError != null) themedItem("error") {
                Box(Modifier.padding(horizontal = Space.Page, vertical = 8.dp)) {
                    InlineError("「${site.name}」首页没加载出来", ui.homeError, vm::retryHome)
                }
            }
            if (continueList.isNotEmpty()) contentRow(rows, "continue", ListTypes.LandscapeCard) {
                Column {
                    SectionTitle("继续观看", action = "全部", onAction = { open(HistoryRoute) })
                    val cardWidth = if (width == WidthClass.Compact) 220.dp else 260.dp
                    LazyRow(state = rememberShelfState(cardWidth + 14.dp, false), horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = Space.Page)) {
                        items(continueList, key = { it.id }, contentType = { ListTypes.LandscapeCard }) { r ->
                            ContinueCard(
                                r, Modifier.width(cardWidth),
                                onClick = { resume(open, r) },
                                onLongClick = { open(DetailRoute(r.sourceKey, r.vodId, r.vodName, r.vodPic)) },
                            )
                        }
                    }
                }
            }
            catalogRows.firstOrNull { it.layout == CatalogLayout.Airing }?.let { section ->
                contentRow(rows, "airing", "airing") { AiringRow(section, tv = false, onDetail = actions.onDetail, onCalendar = { actions.onCalendar(section) }) }
            }
            if (stage < 3) return@LazyColumn
            if (rest.isNotEmpty()) {
                themedItem("recHead", "head") {
                    val more = recMore(ui, channelIds, onChannel, open)
                    CatalogRowHead(ui.recTitle ?: "热播推荐", more?.first, more?.second, tv = false, tag = recTag(ui, site))
                }
                if (style.isList) {
                    itemsIndexed(rest, key = { i, it -> "rec#${it.vodId}#$i" }, contentType = { _, _ -> ListTypes.VodCard }) { _, item ->
                        VodCard(
                            item, onClick = { openItem(vm, open, site, item, null) }, style = style,
                            modifier = Modifier.padding(horizontal = Space.Page, vertical = 4.dp),
                        )
                    }
                } else {
                    // 设计稿 S03：站点推荐是横排卡片架，卡片形状由站点 style 决定
                    contentRow(rows, "recShelf", "vodRow") {
                        val cardWidth = when {
                            style.ratio >= 1.2f -> 200.dp
                            style.isOval -> 96.dp
                            width == WidthClass.Compact -> 112.dp
                            else -> 132.dp
                        }
                        WarmVodTexts(rest)
                        LazyRow(state = rememberShelfState(cardWidth + 14.dp, false), horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = Space.Page)) {
                            itemsIndexed(rest, key = { i, it -> "rec#${it.vodId}#$i" }, contentType = { _, _ -> ListTypes.VodCard }) { _, item ->
                                VodCard(item, onClick = { openItem(vm, open, site, item, null) }, style = style, modifier = Modifier.width(cardWidth))
                            }
                        }
                    }
                }
            }
            if (stage < 4) return@LazyColumn
            boards.forEach { def ->
                contentRow(rows, "board:${def.id}", "board") {
                    DoubanBoardRow(
                        def = def, tag = tags.tagOf(def), board = discover.boards[boardId(def.type, tags.tagOf(def))],
                        tv = false, onTag = { onTag(def, it) }, onItem = actions.onDetail, onMore = actions.onList,
                    )
                }
            }
            catalogRows.filter { it.hasContent && it.layout != CatalogLayout.Airing && it.layout != CatalogLayout.Genre }.forEach { section ->
                contentRow(rows, "cat:${section.id}", section.layout) {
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
                contentRow(rows, "genres", CatalogLayout.Genre) { GenreRow(section, tv = false, onGenre = actions.onGenre, onMore = { actions.onList(section) }) }
            }
            if (rest.isEmpty() && hero == null && continueList.isEmpty() && catalogRows.none { it.hasContent } &&
                !ui.homeLoading && ui.homeError == null && ui.homeLoaded
            ) {
                themedItem("noRec") {
                    Box(Modifier.fillMaxWidth().height(360.dp)) {
                        val firstClass = channelIds.firstOrNull { it.startsWith(HomeChannels.CLASS_PREFIX) }
                        EmptyState(
                            Icons.Rounded.SearchOff, "这个站点没有推荐",
                            if (firstClass != null) "到频道条上的分类频道浏览。" else "站点首页没有返回分类和推荐。",
                            tone = Tone.Neutral, shape = MaterialShapes.Puffy,
                            primary = if (firstClass != null) "打开分类" to { onChannel(firstClass) } else null,
                        )
                    }
                }
            }
            if (discover.prefs.enabled) themedItem("footer", "footer") {
                DiscoverFooter(
                    showTmdb = discover.prefs.providerEnabled(DiscoverProvider.Tmdb),
                    onEdit = { actions.onManage(1) },
                    editLabel = "编辑推荐页",
                )
            }
        }
    }
}

/** 推荐页的一行内容：单独换色（[themedItem]），回到这一页时一行一行地补（[RowReveal]）。 */
private fun LazyListScope.contentRow(rows: RowReveal, key: String, contentType: Any?, content: @Composable () -> Unit) =
    themedItem(key, contentType) { rows.Row(key, content) }

/** 「热播推荐」行尾：站点推荐去第一个分类频道浏览全部；观看历史去记录页；豆瓣热播没有下一级。 */
private fun recMore(ui: HomeUiState, channelIds: List<String>, onChannel: (String) -> Unit, open: (NavKey) -> Unit): Pair<String, () -> Unit>? = when {
    ui.recSource == HomeRec.History -> "全部" to { open(HistoryRoute) }
    ui.recSource == HomeRec.Source -> channelIds.firstOrNull { it.startsWith(HomeChannels.CLASS_PREFIX) }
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
    val surface = LocalWindowSurface.current
    Box(Modifier.fillMaxWidth()) {
        if (wallpaper != null) {
            AsyncImage(wallpaper, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(top + 280.dp), alpha = .55f)
        } else {
            Box(
                Modifier.fillMaxWidth().height(top + 320.dp).windowSurfaceBrush(surface) {
                    Brush.verticalGradient(
                        0f to c.primaryContainer.copy(alpha = .55f),
                        0.55f to c.tertiaryContainer.copy(alpha = .28f),
                        1f to it,
                    )
                },
            )
        }
        Box(Modifier.fillMaxWidth().height(top + 280.dp).windowSurfaceBrush(surface) { Brush.verticalGradient(0f to Color.Transparent, 1f to it) })
    }
}

// ------------------------------------------------------------------------------------- Hero

/**
 * Hero 轮播（设计稿 S03）：6 秒自动轮换，手指按住暂停，停下的那一页决定主题色。
 * [active] 为假（滚出屏幕、列表正在滚动、停在别的频道）时不轮换也不取色：看不见的动画和整树换色只会让滚动掉帧。
 * 每一页的大图各自是一个 Haze 源，页上的圆钮是压在大图上的玻璃（[glassOver]）。
 */
@Composable
private fun <T> HeroCarousel(
    items: List<T>,
    height: Dp,
    onImage: Boolean,
    active: () -> Boolean,
    onSettled: suspend (T) -> Unit,
    page: @Composable BoxScope.(item: T, haze: HazeState, dots: @Composable () -> Unit) -> Unit,
) {
    val pager = rememberPagerState { items.size }
    var paused by remember { mutableStateOf(false) }
    // 正在垫画的那一页，见下；-1 是没有
    var primed by remember { mutableIntStateOf(-1) }
    val isActive by rememberUpdatedState(active)
    val settled by rememberUpdatedState(onSettled)
    LaunchedEffect(pager, paused, items.size) {
        if (paused || items.size < 2) return@LaunchedEffect
        while (true) {
            delay(6000)
            if (!isActive() || pager.isScrollInProgress) continue
            val next = (pager.currentPage + 1) % items.size
            // 下一页的大图和片名第一次画要传进显存，占掉一帧半，落在滑动的第一帧里就是一顿。先挪 1 像素让它进屏幕，
            // 以看不见的透明度在原地画过，再开始滑
            primed = next
            try {
                pager.scrollBy(1f)
                repeat(2) { withFrameNanos {} }
            } finally {
                primed = -1
            }
            pager.animateScrollToPage(next)
        }
    }
    LaunchedEffect(pager, items) {
        snapshotFlow { if (isActive()) pager.settledPage else -1 }.collectLatest { page -> items.getOrNull(page)?.let { settled(it) } }
    }
    HorizontalPager(
        state = pager,
        modifier = Modifier.fillMaxWidth().height(height).pointerInput(Unit) {
            detectTapGestures(onPress = { paused = true; tryAwaitRelease(); paused = false })
        },
    ) { index ->
        val item = items.getOrNull(index) ?: return@HorizontalPager
        val heroHaze = rememberHazeState()
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                if (primed != index) return@graphicsLayer
                translationX = 1f - size.width
                alpha = 1f / 255
                compositingStrategy = CompositingStrategy.ModulateAlpha
            },
        ) {
            page(item, heroHaze) { HeroDots(items.size, { pager.currentPage }, onImage) }
        }
    }
}

/**
 * Hero 大图：手机整屏是图，顶部压一层暗色给状态栏、底部沉进表面色；平板左文右图，背后是 35% 的同一张图。
 * 大图是 [haze] 的模糊源，圆钮在它上面取玻璃。
 */
@Composable
private fun BoxScope.HeroBackdrop(picture: String?, title: String, compact: Boolean, haze: HazeState) {
    val surface = LocalWindowSurface.current
    Box(Modifier.matchParentSize().blurSource(haze)) {
        if (!picture.isNullOrBlank()) {
            if (compact) {
                AsyncImage(picture, title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                AsyncImage(picture, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().drawBehind { drawRect(surface.value) }, alpha = .35f)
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
        // 上面 42% 是全透明，不画
        Box(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().fillMaxHeight(.58f).windowSurfaceBrush(surface) {
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    (.8f - .42f) / .58f to if (compact) Color.Black.copy(alpha = .45f) else Color.Transparent,
                    1f to it,
                )
            },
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

/** 轮播指示点（设计稿 hero-dots：在动作按钮下面）：当前页 18 dp 长条，其余 6 dp 圆点，换页只重画。 */
@Composable
private fun HeroDots(count: Int, index: () -> Int, onImage: Boolean) {
    if (count < 2) return
    val base = if (onImage) Color.White else MaterialTheme.colorScheme.onSurface
    Spacer(
        Modifier.padding(top = 2.dp).size(width = (18 + (count - 1) * 12).dp, height = 6.dp).drawBehind {
            val dot = 6.dp.toPx()
            val current = index()
            var x = 0f
            repeat(count) { i ->
                val active = i == current
                val width = if (active) dot * 3 else dot
                drawRoundRect(base.copy(alpha = if (active) .95f else .4f), Offset(x, 0f), Size(width, dot), CornerRadius(dot / 2))
                x += width + dot
            }
        },
    )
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
    active: () -> Boolean,
) {
    val context = LocalContext.current
    HeroCarousel(
        items = items, height = height, onImage = compact, active = active,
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
    active: () -> Boolean,
) {
    val context = LocalContext.current
    HeroCarousel(
        items = section.items, height = height, onImage = compact, active = active,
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

// ------------------------------------------------------------------------------------- 站点分类

/** 站点分类频道：频道条上按站点返回的顺序自动生成，直接是这个分类的网格。 */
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
        contentPadding = PaddingValues(top = dockDp, bottom = 16.dp + LocalBottomBarInset.current + SourceFabClearanceDp.dp),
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
