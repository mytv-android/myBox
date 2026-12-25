package com.github.mytv.box.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.NavKey
import coil3.compose.AsyncImage
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.CatalogChannelDef
import com.github.mytv.box.data.DiscoverProvider
import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.tvbox.VodClass
import com.github.mytv.box.ui.components.ListTypes
import com.github.mytv.box.ui.components.ListWindows
import com.github.mytv.box.ui.components.rememberShelfState
import com.github.mytv.box.ui.components.rememberTextWarmer
import com.github.mytv.box.ui.theme.ThemedBlock
import com.github.mytv.box.ui.theme.themedItem
import com.github.mytv.box.ui.discover.AiringRow
import com.github.mytv.box.ui.discover.DiscoverFooter
import com.github.mytv.box.ui.discover.DiscoverUiState
import com.github.mytv.box.ui.discover.GenreRow
import com.github.mytv.box.ui.discover.LandscapeRow
import com.github.mytv.box.ui.discover.PosterRow
import com.github.mytv.box.ui.discover.RowSourceTag
import com.github.mytv.box.ui.navigation.DetailRoute
import com.github.mytv.box.ui.vod.CardStyle
import com.github.mytv.box.ui.vod.CategoryPane
import com.github.mytv.box.ui.vod.EmptyState
import com.github.mytv.box.ui.vod.HomeSkeleton
import com.github.mytv.box.ui.vod.InlineError
import com.github.mytv.box.ui.vod.OfflineBanner
import com.github.mytv.box.ui.vod.Tone
import com.github.mytv.box.ui.vod.VodCard
import com.github.mytv.box.ui.vod.WarmVodTexts
import com.github.mytv.box.ui.vod.styleOf
import com.github.mytv.box.vod.catalog.CatalogItem
import com.github.mytv.box.vod.catalog.CatalogLayout
import com.github.mytv.box.vod.catalog.boardId
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** 焦点所在条目：背景大图与左上的片名信息跟着它走。 */
private data class TvFocus(val title: String, val pic: String?, val meta: String, val extra: String?, val desc: String? = null)

private fun CatalogItem.tvFocus(): TvFocus =
    TvFocus(title, backdrop ?: poster, listOfNotNull(metaLine, scoreLabel?.let { "${ratingSource.orEmpty()} $it".trim() }).joinToString(" · "), null, overview)

/**
 * 电视首页（设计稿 S03 电视 / tv.html）：推荐频道从上到下是焦点条目的大字信息、频道行、内容行；
 * 分类频道把 Hero 收起，频道行到最上面。背景大图跟随焦点（停留 300 ms 才换），不再显示时钟。
 * 菜单键呼出切源面板，频道 ± 在最近站点间切换（在 HomeReady 里处理）。保持不透明，不铺氛围底与玻璃。
 */
@Composable
internal fun TvHome(
    container: AppContainer,
    ui: HomeUiState,
    vm: HomeViewModel,
    site: Site,
    open: (NavKey) -> Unit,
    openPanel: (Boolean) -> Unit,
    discover: DiscoverUiState,
    channels: List<HomeChannel>,
    channelId: String,
    onChannel: (String) -> Unit,
    tags: Map<String, String>,
    onTag: (CatalogChannelDef, String) -> Unit,
    actions: CatalogActions,
) {
    val current = channels.firstOrNull { it.id == channelId } ?: HomeChannel.Rec
    // 焦点条目不放进组合状态：每按一下方向键都会变，读它的整页就要跟着重组。换频道、换站点时背景回到第一张
    val focused = remember(site.key, current.id) { MutableStateFlow<TvFocus?>(null) }
    val backdrop = remember(site.key, current.id) { mutableStateOf<TvFocus?>(null) }
    // 每个站点 / 频道各自保留滚动位置（设计稿 S04 撤销切换时回到原位置、S06 分类之间保留各自的滚动位置）
    val listStates = rememberSaveable(saver = ListPositions) { HashMap() }
    val gridStates = rememberSaveable(saver = GridPositions) { HashMap() }
    // 分类筛选面板：默认收起，展开状态本次会话记住（设计稿 S06 电视）
    var filtersOpen by rememberSaveable { mutableStateOf(false) }
    val warmer = rememberTextWarmer()
    val type = MaterialTheme.typography
    LaunchedEffect(focused, warmer) {
        focused.collectLatest {
            // 大字信息 300 ms 后才换，趁这段时间在后台把字排好
            if (it != null) launch { warmer.warm(listOf(it)) { f, add -> f.heroTexts(type, add) } }
            delay(300)
            backdrop.value = it
        }
    }
    val context = LocalContext.current
    // 设计稿 S03 电视：焦点停留 300 ms、背景换图后，按当前海报换主题色（真正换色还要等按键停下来，见 MyBoxTheme）
    LaunchedEffect(backdrop) { snapshotFlow { backdrop.value?.pic }.collectLatest { applyCoverSeed(container, context, it) } }
    val firstFocus = remember { FocusRequester() }
    val rec = current == HomeChannel.Rec
    // 首次进入（每个站点一次）把焦点放到第一张卡片上；之后在频道行里来回切不再抢焦点，返回时停在分类频道的也一样
    var firstFocusDone by remember(site.key) { mutableStateOf(!rec) }
    val cardsFocused = remember { booleanArrayOf(false) }
    val continueList = remember(ui.history, ui.ready, ui.hidden) { ui.history.continueWatching(vm::hasSite, ui.hidden) }
    // 只有背景大图和大字信息读它（[TvHeroBackground]、[TvHeroInfo]）：每次焦点停稳都会变，在这里读的话整页都要跟着重组
    val shown = remember(rec, ui.homeItems, ui.wallpaper, backdrop) {
        val first = ui.homeItems.firstOrNull()?.let { TvFocus(it.vodName, it.vodPic, listOfNotNull(it.vodRemarks, it.vodYear).joinToString(" · "), null, it.vodContent) }
        derivedStateOf {
            if (!rec) return@derivedStateOf null
            val item = backdrop.value ?: first ?: return@derivedStateOf ui.wallpaper?.let { TvFocus("", it, "", null) }
            if (item.pic.isNullOrBlank() && ui.wallpaper != null) item.copy(pic = ui.wallpaper) else item
        }
    }
    // 没有 Hero 也没有壁纸时同样用封面取色（优先继续观看的封面），让渐变背景有主题
    val continuePic = continueList.firstOrNull()?.vodPic
    LaunchedEffect(shown, continuePic) {
        if (!rec || ui.wallpaper != null) return@LaunchedEffect
        snapshotFlow { shown.value?.pic == null }.collectLatest { bare -> if (bare) applyCoverSeed(container, context, continuePic) }
    }

    Box(Modifier.fillMaxSize()) {
        if (rec) TvHeroBackground(shown)
        Column(Modifier.fillMaxSize().padding(start = 24.dp, end = 48.dp, top = 27.dp)) {
            // 推荐：焦点条目的大字信息在最上面，频道行在它下面。频道行只能有这一处：分支里各写一份的话，
            // 从推荐切到别的频道时整行重建，焦点跟着丢到侧边导航上
            if (rec) TvHeroInfo(shown, Modifier.height(176.dp))
            ThemedBlock { TvChannelRow(channels, current.id, onSelect = onChannel, onManage = { actions.onManage(0) }) }
            OfflineBanner(ui.offline)
            when (current) {
                HomeChannel.Rec -> TvRecContent(
                    ui, vm, site, open, openPanel, discover, continueList,
                    listState = listStates.getOrPut("${site.key}|rec") { LazyListState() },
                    firstFocus = firstFocus,
                    tags = tags,
                    onTag = onTag,
                    actions = actions,
                    onFocusItem = { focused.value = it },
                    modifier = Modifier.onFocusChanged { cardsFocused[0] = it.hasFocus },
                )
                is HomeChannel.SiteClass -> TvClassPane(
                    ui, vm, site, current.cls, open, openPanel, gridStates, filtersOpen,
                    onFiltersToggle = { filtersOpen = !filtersOpen },
                )
            }
        }
        if (rec) {
            LaunchedEffect(ui.homeLoaded, continueList.isNotEmpty()) {
                if (!firstFocusDone && (ui.homeLoaded || continueList.isNotEmpty())) {
                    delay(150)
                    // 从详情、搜索返回时焦点已经还给刚才点开的那张，不抢
                    if (cardsFocused[0] || runCatching { firstFocus.requestFocus() }.isSuccess) firstFocusDone = true
                }
            }
        }
    }
}

/** 推荐频道的背景：焦点条目的大图；没有 Hero、也没有壁纸时（或用户在设置里关掉壁纸）是封面取色的渐变，不铺纯表面色（设计稿 S05）。 */
@Composable
private fun TvHeroBackground(shown: State<TvFocus?>) {
    val c = MaterialTheme.colorScheme
    val pic = shown.value?.pic
    if (pic != null) {
        TvBackdrop(pic, c.surface)
    } else {
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to c.primaryContainer.copy(alpha = .45f),
                    0.5f to c.tertiaryContainer.copy(alpha = .22f),
                    1f to c.surface,
                ),
            ),
        )
    }
}

/**
 * 设计稿 S03 电视：背景大图铺满全屏，左下两层渐变压暗，内容区不压控件。
 * 底色、大图和两层渐变先合成到一张离屏图层：前面的列表滚动、焦点缩放时整屏每帧都要重画，
 * 不合成的话电视盒子的 GPU 每帧要把全屏填四遍，合成后只贴一张图。
 */
@Composable
private fun TvBackdrop(picture: String, surface: Color) {
    val scrim = remember(surface) {
        listOf(
            Brush.horizontalGradient(0f to surface.copy(alpha = .92f), 0.45f to surface.copy(alpha = .4f), 0.75f to Color.Transparent),
            Brush.verticalGradient(0f to Color.Transparent, 0.3f to Color.Transparent, 0.6f to surface.copy(alpha = .8f), 1f to surface),
        )
    }
    AsyncImage(
        picture, null, contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawRect(surface)
                drawContent()
                scrim.forEach { drawRect(it) }
            },
    )
}

/** 推荐频道顶部：焦点条目的片名、信息与简介（设计稿 S03 电视 hero-info）。 */
@Composable
private fun TvHeroInfo(state: State<TvFocus?>, modifier: Modifier = Modifier) {
    val shown = state.value
    val type = MaterialTheme.typography
    Column(modifier.padding(top = 8.dp).widthIn(max = 560.dp)) {
        if (shown != null) {
            Text(shown.title, style = type.heroTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (shown.meta.isNotBlank()) Text(shown.meta, style = type.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            if (!shown.desc.isNullOrBlank()) {
                Text(shown.desc, style = type.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
            shown.extra?.let { Text(it, style = type.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp)) }
        }
    }
}

private val Typography.heroTitle: TextStyle get() = displaySmall.copy(fontWeight = FontWeight.Bold)

/** [TvHeroInfo] 里的每段字和样式。简介很长但只露两行，量前面一截就够。 */
private fun TvFocus.heroTexts(type: Typography, add: (String?, TextStyle) -> Unit) {
    add(title, type.heroTitle)
    add(meta, type.titleMedium)
    add(desc?.take(80), type.bodyMedium)
    add(extra, type.titleSmall)
}

/**
 * 频道行（设计稿 S03 电视 `.tv-chan`）：焦点停留 400 ms 才切频道，按左右快速划过时不会一路加载；
 * 选中的频道下面是 20 × 3 dp 主色短条，最后是「频道管理」。
 *
 * 从上下方进来时焦点落在当前频道上，而不是几何上最近的那个：否则从内容行按一下「上」，停 400 ms 整页就被换掉重新加载。
 */
@Composable
private fun TvChannelRow(
    channels: List<HomeChannel>,
    selected: String,
    onSelect: (String) -> Unit,
    onManage: () -> Unit,
) {
    val current = remember { FocusRequester() }
    LazyRow(
        Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .focusProperties {
                onEnter = {
                    val vertical = requestedFocusDirection == FocusDirection.Up || requestedFocusDirection == FocusDirection.Down
                    // 当前频道滚出了屏幕时没有节点可落，保持默认去处
                    if (vertical) runCatching { current.requestFocus() }
                }
            }
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        contentPadding = PaddingValues(horizontal = 4.dp),
    ) {
        items(channels, key = { it.id }, contentType = { ListTypes.Chip }) { ch ->
            val isCurrent = ch.id == selected
            TvChannelTab(ch, isCurrent, if (isCurrent) Modifier.focusRequester(current) else Modifier) { onSelect(ch.id) }
        }
        item(key = "#manage") {
            TvPill(selected = false, onClick = onManage, onFocused = {}) {
                Icon(Icons.Rounded.GridView, "频道管理", Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun TvChannelTab(channel: HomeChannel, selected: Boolean, modifier: Modifier, onSelect: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val isSelected by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    LaunchedEffect(focused) {
        if (focused && !isSelected) {
            delay(400)
            select()
        }
    }
    TvPill(selected = selected, onClick = onSelect, onFocused = { focused = it }, modifier = modifier) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(channel.title, fontSize = 16.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
            }
            Spacer(Modifier.height(3.dp))
            Box(
                Modifier.size(20.dp, 3.dp).clip(RoundedCornerShape(2.dp))
                    .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent),
            )
        }
    }
}

/** 频道行里的一项：焦点时是反色药丸（设计稿 S03 电视）。 */
@Composable
private fun TvPill(
    selected: Boolean,
    onClick: () -> Unit,
    onFocused: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(50)
    var focused by remember { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, shape = shape,
        color = if (focused) c.onSurface else Color.Transparent,
        contentColor = when {
            focused -> c.surface
            selected -> c.onSurface
            else -> c.onSurfaceVariant
        },
        modifier = modifier.onFocusChanged {
            focused = it.hasFocus
            onFocused(it.hasFocus)
        },
    ) {
        Box(Modifier.height(44.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) { content() }
    }
}

/** 推荐频道的内容行：继续观看、站点推荐、豆瓣榜单（热门电影 / 剧集 / 综艺 / 动漫）、目录内容行与页脚。 */
@Composable
private fun TvRecContent(
    ui: HomeUiState,
    vm: HomeViewModel,
    site: Site,
    open: (NavKey) -> Unit,
    openPanel: (Boolean) -> Unit,
    discover: DiscoverUiState,
    continueList: List<com.github.mytv.box.data.db.VodRecord>,
    listState: LazyListState,
    firstFocus: FocusRequester,
    tags: Map<String, String>,
    onTag: (CatalogChannelDef, String) -> Unit,
    actions: CatalogActions,
    onFocusItem: (TvFocus) -> Unit,
    modifier: Modifier = Modifier,
) {
    val catalogRows = remember(discover.prefs, discover.snapshot) { recCatalogRows(discover, heroIsCatalog = false) }
    val rows = remember(ui.homeItems) { ui.homeItems.chunked(12) }
    val boards = rememberShownBoards(discover, tags)
    when {
        ui.homeLoading && ui.homeItems.isEmpty() -> HomeSkeleton(heroHeight = 0)
        // 整页都拿不到内容：电视也显示整页错误，而不是只剩一行错误 + 空推荐（设计稿 S03 / S20）
        ui.homeError != null && ui.homeItems.isEmpty() && continueList.isEmpty() && catalogRows.none { it.hasContent } ->
            Box(Modifier.fillMaxWidth().height(460.dp)) {
                EmptyState(
                    Icons.Rounded.CloudOff, "「${site.name}」首页没加载出来", ui.homeError,
                    tone = Tone.Error,
                    primary = "重试" to vm::retryHome,
                    secondary = "换个站点" to { openPanel(false) },
                )
            }
        else -> LazyColumn(
            modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(top = 12.dp, bottom = 27.dp), verticalArrangement = Arrangement.spacedBy(20.dp),
            cacheWindow = ListWindows.shelves(tv = true),
        ) {
            if (ui.homeError != null) item { InlineError("「${site.name}」首页没加载出来", ui.homeError, vm::retryHome) }
            if (continueList.isNotEmpty()) themedItem(contentType = ListTypes.LandscapeCard) {
                Column {
                    Text("继续观看", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 10.dp))
                    LazyRow(state = rememberShelfState(280.dp, true), horizontalArrangement = Arrangement.spacedBy(20.dp), contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp)) {
                        itemsIndexed(continueList, key = { _, r -> r.id }, contentType = { _, _ -> ListTypes.LandscapeCard }) { i, r ->
                            ContinueCard(
                                r, Modifier.width(260.dp), onClick = { resume(open, r) },
                                onLongClick = { open(DetailRoute(r.sourceKey, r.vodId, r.vodName, r.vodPic)) },
                                focusRequester = if (i == 0) firstFocus else null,
                                onFocus = { onFocusItem(TvFocus(r.vodName, r.vodPic, r.siteName, "${recordLine(r)}，继续观看")) },
                            )
                        }
                    }
                }
            }
            rows.forEachIndexed { ri, row ->
                themedItem(key = "row#$ri", contentType = "vodRow") {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 10.dp)) {
                            Text(if (ri == 0) ui.recTitle ?: "热播推荐" else "更多推荐", style = MaterialTheme.typography.titleMedium)
                            if (ri == 0 && ui.recSource == com.github.mytv.box.data.HomeRec.Source) {
                                Spacer(Modifier.width(8.dp))
                                RowSourceTag(site.name, catalog = false)
                            }
                        }
                        val style = remember(row) { styleOf(row).let { if (it.isList) CardStyle.Default else it } }
                        val w = if (style.ratio >= 1.2f) 260.dp else if (style.isOval) 130.dp else 150.dp
                        WarmVodTexts(row)
                        LazyRow(state = rememberShelfState(w + 20.dp, true), horizontalArrangement = Arrangement.spacedBy(20.dp), contentPadding = PaddingValues(vertical = 10.dp, horizontal = 4.dp)) {
                            itemsIndexed(row, key = { i, it -> "${it.vodId}#$i" }, contentType = { _, _ -> ListTypes.VodCard }) { i, item ->
                                Box(
                                    Modifier.width(w)
                                        .then(if (ri == 0 && i == 0 && continueList.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier)
                                        .onFocusChanged {
                                            if (it.hasFocus) onFocusItem(TvFocus(item.vodName, item.vodPic, listOfNotNull(item.vodRemarks, item.vodYear).joinToString(" · "), null, item.vodContent))
                                        },
                                ) {
                                    VodCard(item, onClick = { openItem(vm, open, site, item, null) }, style = style)
                                }
                            }
                        }
                    }
                }
            }
            boards.forEach { def ->
                themedItem(key = "board:${def.id}", contentType = "board") {
                    DoubanBoardRow(
                        def = def, tag = tags.tagOf(def), board = discover.boards[boardId(def.type, tags.tagOf(def))],
                        tv = true, onTag = { onTag(def, it) }, onItem = actions.onDetail, onMore = actions.onList,
                    )
                }
            }
            catalogRows.forEach { section ->
                themedItem(key = "cat:${section.id}", contentType = section.layout) {
                    val onMore = { actions.onList(section) }
                    val tag: @Composable () -> Unit = { RowSourceTag(sectionSource(section.id), catalog = true) }
                    when (section.layout) {
                        CatalogLayout.Airing -> AiringRow(section, tv = true, onDetail = actions.onDetail, onCalendar = { actions.onCalendar(section) })
                        CatalogLayout.Genre -> GenreRow(section, tv = true, onGenre = actions.onGenre, onMore = { actions.onList(section) })
                        CatalogLayout.Landscape -> LandscapeRow(section, tv = true, onDetail = actions.onDetail, onMore = onMore, tag = tag)
                        else -> PosterRow(section, tv = true, onDetail = actions.onDetail, onMore = onMore, tag = tag)
                    }
                }
            }
            if (ui.homeItems.isEmpty() && ui.homeLoaded && continueList.isEmpty() && catalogRows.none { it.hasContent }) item {
                Box(Modifier.fillMaxWidth().height(300.dp)) {
                    EmptyState(Icons.Rounded.CloudOff, "这个站点没有推荐", "按上键在频道行里选一个分类浏览。", tone = Tone.Neutral)
                }
            }
            if (discover.prefs.enabled) themedItem(key = "footer", contentType = "footer") {
                DiscoverFooter(
                    showTmdb = discover.prefs.providerEnabled(DiscoverProvider.Tmdb),
                    onEdit = { actions.onManage(1) },
                    editLabel = "编辑推荐页",
                )
            }
        }
    }
}

/** 一个分类的网格（电视）：频道条上的站点分类频道。 */
@Composable
private fun TvClassPane(
    ui: HomeUiState,
    vm: HomeViewModel,
    site: Site,
    cls: VodClass,
    open: (NavKey) -> Unit,
    openPanel: (Boolean) -> Unit,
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
        contentPadding = PaddingValues(top = 12.dp, bottom = 27.dp),
        forceList = if (cls.folder) true else null,
        gridState = gridStates.getOrPut("${site.key}|${cls.typeId}") { LazyGridState() },
        onOtherSites = { openPanel(false) },
        filtersExpanded = filtersOpen,
        onFiltersToggle = onFiltersToggle,
    )
}
