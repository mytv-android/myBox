package com.github.mytv.box.ui.home

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import com.github.mytv.box.ui.discover.AiringRow
import com.github.mytv.box.ui.discover.DiscoverFooter
import com.github.mytv.box.ui.discover.DiscoverUiState
import com.github.mytv.box.ui.discover.DiscoverViewModel
import com.github.mytv.box.ui.discover.GenreRow
import com.github.mytv.box.ui.discover.LandscapeRow
import com.github.mytv.box.ui.discover.PosterRow
import com.github.mytv.box.ui.discover.RowSourceTag
import com.github.mytv.box.ui.navigation.DetailRoute
import com.github.mytv.box.ui.vod.CardStyle
import com.github.mytv.box.ui.vod.CategoryPane
import com.github.mytv.box.ui.vod.EmptyState
import com.github.mytv.box.ui.vod.FilterCountBadge
import com.github.mytv.box.ui.vod.HomeSkeleton
import com.github.mytv.box.ui.vod.InlineError
import com.github.mytv.box.ui.vod.OfflineBanner
import com.github.mytv.box.ui.vod.SiteAvatar
import com.github.mytv.box.ui.vod.Tone
import com.github.mytv.box.ui.vod.VodCard
import com.github.mytv.box.ui.vod.changedFilterCount
import com.github.mytv.box.ui.vod.filterDefaults
import com.github.mytv.box.ui.vod.styleOf
import com.github.mytv.box.vod.SiteEntry
import com.github.mytv.box.vod.catalog.CatalogItem
import com.github.mytv.box.vod.catalog.CatalogLayout
import com.github.mytv.box.vod.catalog.updatedAgoLabel
import kotlinx.coroutines.delay

/** 焦点所在条目：背景大图与左上的片名信息跟着它走。 */
private data class TvFocus(val title: String, val pic: String?, val meta: String, val extra: String?, val desc: String? = null)

private fun CatalogItem.tvFocus(): TvFocus =
    TvFocus(title, backdrop ?: poster, listOfNotNull(metaLine, scoreLabel?.let { "${ratingSource.orEmpty()} $it".trim() }).joinToString(" · "), null, overview)

/**
 * 电视首页（设计稿 S03 电视 / tv.html）：推荐频道从上到下是焦点条目的大字信息、频道行、内容行；
 * 目录与片库频道把 Hero 收起，频道行到最上面。背景大图跟随焦点（停留 300 ms 才换），不再显示时钟。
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
    dvm: DiscoverViewModel,
    channels: List<HomeChannel>,
    channelId: String,
    onChannel: (String) -> Unit,
    tags: Map<String, String>,
    onTag: (CatalogChannelDef, String) -> Unit,
    actions: CatalogActions,
) {
    val current = channels.firstOrNull { it.id == channelId } ?: HomeChannel.Rec
    var focused by remember(site.key) { mutableStateOf<TvFocus?>(null) }
    var backdrop by remember(site.key) { mutableStateOf<TvFocus?>(null) }
    // 换频道时背景回到这个频道的第一张
    LaunchedEffect(current.id) { focused = null; backdrop = null }
    // 每个站点 / 频道各自保留滚动位置（设计稿 S04 撤销切换时回到原位置、S06 分类之间保留各自的滚动位置）
    val listStates = remember { HashMap<String, LazyListState>() }
    val gridStates = remember { HashMap<String, LazyGridState>() }
    // 分类筛选面板：首次进入分类时展开，收起后本次会话记住（设计稿 S06 电视）
    var filtersOpen by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(focused) { delay(300); backdrop = focused }
    val context = LocalContext.current
    // 设计稿 S03 电视：焦点停留 300 ms、背景换图后，按当前海报换主题色
    LaunchedEffect(backdrop?.pic) { applyCoverSeed(container, context, backdrop?.pic) }
    val firstFocus = remember { FocusRequester() }
    // 首次进入（每个站点一次）把焦点放到第一张卡片上；之后在频道行里来回切不再抢焦点
    var firstFocusDone by remember(site.key) { mutableStateOf(false) }
    val continueList = remember(ui.history, ui.ready, ui.hidden) { ui.history.continueWatching(vm::hasSite, ui.hidden) }
    val rec = current == HomeChannel.Rec
    val catalog = current as? HomeChannel.Catalog
    val feed = catalog?.let { catalogFeed(it.def, tags.tagOf(it.def), discover) }
    val shown: TvFocus? = when {
        rec -> (backdrop ?: ui.homeItems.firstOrNull()?.let { TvFocus(it.vodName, it.vodPic, listOfNotNull(it.vodRemarks, it.vodYear).joinToString(" · "), null, it.vodContent) })
            ?.let { if (it.pic.isNullOrBlank() && ui.wallpaper != null) it.copy(pic = ui.wallpaper) else it }
            ?: ui.wallpaper?.let { TvFocus("", it, "", null) }
        feed != null -> backdrop ?: feed.items.firstOrNull()?.tvFocus()
        else -> null
    }
    // 没有 Hero 也没有壁纸时同样用封面取色（优先继续观看的封面），让渐变背景有主题
    LaunchedEffect(rec, shown?.pic, continueList.firstOrNull()?.vodPic) {
        if (!rec || shown?.pic != null || ui.wallpaper != null) return@LaunchedEffect
        applyCoverSeed(container, context, continueList.firstOrNull()?.vodPic)
    }
    val surface = MaterialTheme.colorScheme.surface

    Box(Modifier.fillMaxSize().background(surface)) {
        if (shown?.pic != null) {
            // 设计稿 S03 电视：背景大图铺满全屏，左下两层渐变压暗，内容区不压控件
            AsyncImage(shown.pic, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to surface.copy(alpha = .92f), 0.45f to surface.copy(alpha = .4f), 0.75f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.3f to Color.Transparent, 0.6f to surface.copy(alpha = .8f), 1f to surface)))
        } else if (rec) {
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
            val channelRow: @Composable () -> Unit = {
                TvChannelRow(channels, current.id, site, ui.siteEntry, onSelect = onChannel, onManage = { actions.onManage(0) })
            }
            if (rec) {
                // 推荐：焦点条目的大字信息在最上面，频道行在它下面
                TvHeroInfo(shown, Modifier.height(176.dp))
                channelRow()
            } else {
                channelRow()
            }
            OfflineBanner(ui.offline)
            when (current) {
                HomeChannel.Rec -> TvRecContent(
                    ui, vm, site, open, openPanel, discover, continueList,
                    listState = listStates.getOrPut("${site.key}|rec") { LazyListState() },
                    firstFocus = firstFocus,
                    channelIds = channels.map { it.id },
                    onChannel = onChannel,
                    actions = actions,
                    onFocusItem = { focused = it },
                )
                is HomeChannel.Catalog -> {
                    val def = current.def
                    val tag = tags.tagOf(def)
                    // 目录频道：Hero 收成一段短简介（焦点海报的片名与信息）
                    TvCatalogBlurb(shown, def.title, "${def.sourceLabel} · ${updatedAgoLabel(feed?.fetchedAt ?: 0) ?: "正在更新…"}")
                    CatalogChannelPage(
                        def = def, discover = discover, tag = tag,
                        onTag = { onTag(def, it) },
                        onRetry = { reloadCatalog(dvm, def, tag) },
                        onItem = actions.onDetail,
                        state = gridStates.getOrPut(def.id) { LazyGridState() },
                        contentPadding = PaddingValues(top = 4.dp, bottom = 27.dp),
                        onFocusItem = { focused = it.tvFocus() },
                    )
                }
                HomeChannel.Lib -> TvLibContent(ui, vm, site, open, openPanel, gridStates, filtersOpen) { filtersOpen = !filtersOpen }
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
                    if (runCatching { firstFocus.requestFocus() }.isSuccess) firstFocusDone = true
                }
            }
        }
    }
}

/** 推荐频道顶部：焦点条目的片名、信息与简介（设计稿 S03 电视 hero-info）。 */
@Composable
private fun TvHeroInfo(shown: TvFocus?, modifier: Modifier = Modifier) {
    Column(modifier.padding(top = 8.dp).widthIn(max = 560.dp)) {
        if (shown != null) {
            Text(shown.title, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (shown.meta.isNotBlank()) Text(shown.meta, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            if (!shown.desc.isNullOrBlank()) {
                Text(shown.desc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
            shown.extra?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp)) }
        }
    }
}

/** 目录频道的短简介：焦点海报的片名与信息；还没有焦点时是频道名与更新时间。 */
@Composable
private fun TvCatalogBlurb(shown: TvFocus?, title: String, fallback: String) {
    Column(Modifier.padding(start = 4.dp, top = 10.dp, bottom = 4.dp).height(84.dp).widthIn(max = 640.dp)) {
        Text(shown?.title ?: title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            shown?.meta?.takeIf(String::isNotBlank) ?: fallback,
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
        )
        shown?.desc?.takeIf(String::isNotBlank)?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/**
 * 频道行（设计稿 S03 电视 `.tv-chan`）：焦点停留 400 ms 才切频道，按左右快速划过时不会一路加载；
 * 选中的频道下面是 20 × 3 dp 主色短条，最后是「频道管理」。
 */
@Composable
private fun TvChannelRow(
    channels: List<HomeChannel>,
    selected: String,
    site: Site,
    entry: SiteEntry?,
    onSelect: (String) -> Unit,
    onManage: () -> Unit,
) {
    LazyRow(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        contentPadding = PaddingValues(horizontal = 4.dp),
    ) {
        items(channels, key = { it.id }) { ch -> TvChannelTab(ch, ch.id == selected, site, entry) { onSelect(ch.id) } }
        item(key = "#manage") {
            TvPill(selected = false, onClick = onManage, onFocused = {}) {
                Icon(Icons.Rounded.GridView, "频道管理", Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun TvChannelTab(channel: HomeChannel, selected: Boolean, site: Site, entry: SiteEntry?, onSelect: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val isSelected by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    LaunchedEffect(focused) {
        if (focused && !isSelected) {
            delay(400)
            select()
        }
    }
    TvPill(selected = selected, onClick = onSelect, onFocused = { focused = it }) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (channel == HomeChannel.Lib) {
                    SiteAvatar(site.name, site.key, size = 20.dp, kind = entry?.kind)
                    Spacer(Modifier.width(6.dp))
                }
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
private fun TvPill(selected: Boolean, onClick: () -> Unit, onFocused: (Boolean) -> Unit, content: @Composable () -> Unit) {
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
        modifier = Modifier.onFocusChanged {
            focused = it.hasFocus
            onFocused(it.hasFocus)
        },
    ) {
        Box(Modifier.height(44.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) { content() }
    }
}

/** 推荐频道的内容行：继续观看、站点推荐、目录内容行（标明来源）与页脚。 */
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
    channelIds: List<String>,
    onChannel: (String) -> Unit,
    actions: CatalogActions,
    onFocusItem: (TvFocus) -> Unit,
) {
    val catalogRows = recCatalogRows(discover, heroIsCatalog = false)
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
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(top = 12.dp, bottom = 27.dp), verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            if (ui.homeError != null) item { InlineError("「${site.name}」首页没加载出来", ui.homeError, vm::retryHome) }
            if (continueList.isNotEmpty()) item {
                Column {
                    Text("继续观看", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(20.dp), contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp)) {
                        itemsIndexed(continueList, key = { _, r -> r.id }) { i, r ->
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
            val rows = ui.homeItems.chunked(12)
            rows.forEachIndexed { ri, row ->
                item(key = "row#$ri") {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 10.dp)) {
                            Text(if (ri == 0) ui.recTitle ?: "热播推荐" else "更多推荐", style = MaterialTheme.typography.titleMedium)
                            if (ri == 0 && ui.recSource == com.github.mytv.box.data.HomeRec.Source) {
                                Spacer(Modifier.width(8.dp))
                                RowSourceTag(site.name, catalog = false)
                            }
                        }
                        val style = styleOf(row).let { if (it.isList) CardStyle.Default else it }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(20.dp), contentPadding = PaddingValues(vertical = 10.dp, horizontal = 4.dp)) {
                            itemsIndexed(row, key = { i, it -> "${it.vodId}#$i" }) { i, item ->
                                val w = if (style.ratio >= 1.2f) 260.dp else if (style.isOval) 130.dp else 150.dp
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
            catalogRows.forEach { section ->
                item(key = "cat:${section.id}") {
                    val target = channelForSection(section.id)?.takeIf { it in channelIds }
                    val onMore = { if (target != null) onChannel(target) else actions.onList(section) }
                    val tag: @Composable () -> Unit = { RowSourceTag(sectionSource(section.id), catalog = true) }
                    when (section.layout) {
                        CatalogLayout.Airing -> AiringRow(section, tv = true, onDetail = actions.onDetail, onCalendar = { actions.onCalendar(section) })
                        CatalogLayout.Genre -> GenreRow(section, tv = true, onGenre = actions.onGenre, onMore = { actions.onList(section) })
                        CatalogLayout.Landscape -> LandscapeRow(section, tv = true, onDetail = actions.onDetail, onMore = onMore, tag = tag)
                        else -> PosterRow(section, tv = true, onDetail = actions.onDetail, onMore = onMore, action = if (target != null) "完整榜单" else "更多", tag = tag)
                    }
                }
            }
            if (ui.homeItems.isEmpty() && ui.homeLoaded && continueList.isEmpty() && catalogRows.none { it.hasContent }) item {
                Box(Modifier.fillMaxWidth().height(300.dp)) {
                    EmptyState(Icons.Rounded.CloudOff, "这个站点没有推荐", "按上键在频道行里选「片库」按分类浏览。", tone = Tone.Neutral)
                }
            }
            if (discover.prefs.enabled) item(key = "footer") {
                DiscoverFooter(
                    showTmdb = discover.prefs.providerEnabled(DiscoverProvider.Tmdb),
                    onEdit = { actions.onManage(1) },
                    editLabel = "编辑推荐页",
                )
            }
        }
    }
}

/** 片库频道（电视）：站点分类一行（焦点移上去就切换），下面是分类网格。 */
@Composable
private fun TvLibContent(
    ui: HomeUiState,
    vm: HomeViewModel,
    site: Site,
    open: (NavKey) -> Unit,
    openPanel: (Boolean) -> Unit,
    gridStates: HashMap<String, LazyGridState>,
    filtersOpen: Boolean,
    onFiltersToggle: () -> Unit,
) {
    LaunchedEffect(ui.tab, ui.classes.size) { if (ui.tab == 0 && ui.classes.isNotEmpty()) vm.selectTab(1) }
    if (ui.classes.isEmpty()) {
        Box(Modifier.fillMaxWidth().height(420.dp)) {
            EmptyState(
                Icons.Rounded.SearchOff, "这个站点没有分类", "站点首页没有返回分类。按菜单键换一个站点。",
                tone = Tone.Neutral, primary = "换个站点" to { openPanel(false) },
            )
        }
        return
    }
    LazyRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        itemsIndexed(ui.classes, key = { _, c -> c.typeId }) { i, cls ->
            val active = ui.tab == i + 1
            val groups = ui.filters[cls.typeId].orEmpty()
            val st = ui.category(cls.typeId)
            val changed = if (st.filters.isEmpty()) 0 else changedFilterCount(groups, st.filters, filterDefaults(groups))
            val canFilter = groups.isNotEmpty()
            TvTab(cls.typeName, active, badge = changed, hasFilters = canFilter, expanded = filtersOpen) {
                // 已选中的分类再按一次 OK 展开 / 收起筛选（设计稿 S06 电视）
                if (active && canFilter) onFiltersToggle() else vm.selectTab(i + 1)
            }
        }
    }
    val cls = ui.currentClass ?: return
    TvClassPane(ui, vm, site, cls, open, openPanel, gridStates, filtersOpen, onFiltersToggle, ensure = false)
}

/** 一个分类的网格（电视）：片库频道当前分类，或频道管理里加进来的站点分类频道。 */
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
    ensure: Boolean = true,
) {
    if (ensure) LaunchedEffect(cls.typeId) { vm.ensureCategory(cls.typeId) }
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

/** 片库里的分类页签：焦点移上去就切换（左右切换分类）；有筛选时带展开箭头与改动数。 */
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
