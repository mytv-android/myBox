package com.github.mytv.box.ui.vod

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.box.tvbox.VodFilter
import com.github.mytv.box.tvbox.VodItem
import com.github.mytv.box.ui.components.ListTypes
import com.github.mytv.box.ui.components.ListWindows
import com.github.mytv.box.ui.components.firstItems
import com.github.mytv.box.ui.components.rememberReveal
import com.github.mytv.box.ui.components.rememberStagedCount
import com.github.mytv.box.ui.home.CategoryState
import com.github.mytv.box.ui.home.KeyHint
import com.github.mytv.box.ui.home.isSort
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.PanelShape
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.theme.glass
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.delay

/** 网格的列宽：按卡片形态和比例决定每行几列（设计稿 S06「ratio 直接决定比例和每行列数」）。 */
@Composable
fun gridCellsFor(style: CardStyle, list: Boolean = style.isList): GridCells {
    val tv = LocalIsTv.current
    val wide = widthClass() != WidthClass.Compact
    return when {
        list -> if (wide) GridCells.Adaptive(360.dp) else GridCells.Fixed(1)
        style.isOval -> GridCells.Adaptive(if (tv) 120.dp else 92.dp)
        style.ratio >= 1.2f -> GridCells.Adaptive(if (tv) 240.dp else 168.dp)
        style.ratio >= 0.9f -> GridCells.Adaptive(if (tv) 170.dp else 120.dp)
        else -> GridCells.Adaptive(if (tv) 150.dp else if (wide) 128.dp else 104.dp)
    }
}

private val ListCardStyle = CardStyle("list", 16f / 9f)

/** 一页条目里声明的 style（站点级 style 由爬虫带在条目上）。 */
fun styleOf(items: List<VodItem>): CardStyle = CardStyle.of(items.firstOrNull { it.style != null }?.style)

/**
 * 分类页（设计稿 S06）：常驻筛选入口 + 自适应网格 + 预取分页。
 * 手机在分类下常驻「分类筛选」摘要入口，展开后选项直接在页面内出现；
 * 电视是常驻可聚焦的摘要行 + 内联三组选项；平板与折叠屏展开时改为左侧常驻栏。
 */
@Composable
fun CategoryPane(
    state: CategoryState,
    groups: List<VodFilter>,
    filterable: Boolean,
    onFilter: (String, String) -> Unit,
    onReset: () -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onItem: (VodItem) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    forceList: Boolean? = null,
    gridState: LazyGridState = rememberLazyGridState(),
    onOtherSites: (() -> Unit)? = null,
    header: (LazyGridScope.() -> Unit)? = null,
    filtersExpanded: Boolean? = null,
    onFiltersToggle: (() -> Unit)? = null,
    /** 分类标题（设计稿 S06 顶栏）：手机 / 平板上显示「分类名 + 站点，共 N 部 / 第 x 页」。 */
    title: String? = null,
    siteName: String? = null,
    /** 分类页网格 / 列表切换（设计稿 S06 顶栏的 view_agenda 按钮）。 */
    viewToggle: Boolean = false,
) {
    val tv = LocalIsTv.current
    val wide = widthClass() == WidthClass.Expanded
    val showFilters = filterable && groups.isNotEmpty()
    var localExpanded by rememberSaveable { mutableStateOf(false) }
    val expanded = filtersExpanded ?: localExpanded
    val toggleFilters: () -> Unit = onFiltersToggle ?: { localExpanded = !localExpanded }
    val selected = state.filters
    val defaults = remember(groups) { filterDefaults(groups) }
    // 排序组放到面板最后一组（设计稿 S06）
    val ordered = remember(groups) { groups.filterNot { it.isSort } + groups.filter { it.isSort } }
    val style = remember(state.items) { styleOf(state.items) }
    // 0 = 跟随站点 style，1 = 网格，2 = 列表；每个分类页各自记住（设计稿 S06「网格 / 列表切换」）
    var viewMode by rememberSaveable { mutableStateOf(0) }
    val autoList = forceList ?: style.isList
    val list = when (viewMode) {
        1 -> false
        2 -> true
        else -> autoList
    }
    // 电视：返回键先收起面板，再次返回才离开页面（设计稿 S06 电视）
    BackHandler(enabled = tv && showFilters && expanded, onBack = toggleFilters)

    Row(modifier.fillMaxSize()) {
        if (showFilters && wide && !tv) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.width(300.dp).fillMaxHeight().padding(top = contentPadding.calculateTopPadding())) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
                    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("筛选", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = onReset) { Text("重置") }
                    }
                    FilterGroups(groups, selected, defaults, onFilter)
                }
            }
        }
        Column(Modifier.weight(1f)) {
            val cells = gridCellsFor(style, list)
            // 电视上各分类共用这一个面板，换分类就是换 gridState；那一格滚动过就一次放完，条目少了位置会丢
            val shown = rememberStagedCount(state.items.size, key = gridState, scrolled = { gridState.firstVisibleItemIndex > 0 })
            val reveal = rememberReveal(gridState, whole = tv || state.items.isEmpty())
            WarmVodTexts(state.items)
            val itemCount by rememberUpdatedState(state.items.size)
            val nearEnd by remember(gridState) {
                derivedStateOf {
                    val info = gridState.layoutInfo
                    val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
                    // 卡片还没铺满（[rememberStagedCount]）时条目数是假的，不能当成快到底了
                    info.totalItemsCount > 0 && info.totalItemsCount >= itemCount && last >= info.totalItemsCount - 8
                }
            }
            LaunchedEffect(nearEnd, state.items.size, state.page) {
                if (nearEnd && state.hasMore && !state.loading && !state.loadingMore && state.moreError == null && state.loaded) onLoadMore()
            }
            Crossfade(targetState = when {
                state.loading && state.items.isEmpty() -> 0
                state.error != null && state.items.isEmpty() -> 1
                state.loaded && state.items.isEmpty() -> 2
                else -> 3
            }, label = "category") { mode ->
                LazyVerticalGrid(
                    state = gridState,
                    columns = cells,
                    contentPadding = PaddingValues(
                        // v0.7：手机海报网格放宽到 24 dp 页边（设计稿 S06）；电视由外层缩进
                        start = if (tv) 16.dp else Space.Page, end = if (tv) 16.dp else Space.Page,
                        top = contentPadding.calculateTopPadding() + 4.dp,
                        bottom = contentPadding.calculateBottomPadding() + 24.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(if (tv) 20.dp else 12.dp),
                    verticalArrangement = Arrangement.spacedBy(if (list) 4.dp else 16.dp),
                    modifier = Modifier.fillMaxSize(),
                    cacheWindow = ListWindows.Grid,
                ) {
                    // 页头（文件夹页的面包屑等）排在分类标题前面
                    header?.invoke(this)
                    // 设计稿 S06：分类标题 + 精确总数（只有全部加载完才知道准确总数）+ 网格 / 列表切换
                    if (!tv && title != null) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "#title") {
                            CategoryHeader(
                                title = title, siteName = siteName, state = state, list = list,
                                changed = changedFilterCount(ordered, selected, defaults),
                                showToggle = viewToggle,
                                onToggleView = { viewMode = if (list) 1 else 2 },
                            )
                        }
                    }
                    if (showFilters && (!wide || tv)) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "#filters") {
                            if (tv) {
                                TvFilterBar(ordered, selected, defaults, expanded, state, onToggle = toggleFilters, onFilter = onFilter, onReset = onReset)
                            } else if (expanded) {
                                InlineFilterPanel(ordered, selected, defaults, onFilter, onReset, onClose = toggleFilters, refreshing = state.loading)
                            } else {
                                FilterEntry(filterSummary(ordered, selected, defaults), changedFilterCount(ordered, selected, defaults), onOpen = toggleFilters)
                            }
                        }
                    }
                    when (mode) {
                        0 -> item(span = { GridItemSpan(maxLineSpan) }, key = "#skeleton") {
                            if (list) ListSkeleton(rows = 6) else PosterGridSkeleton(columns = if (tv) 6 else 3, rows = 3)
                        }
                        1 -> item(span = { GridItemSpan(maxLineSpan) }, key = "#error") {
                            Box(Modifier.fillMaxWidth().height(460.dp)) {
                                EmptyState(
                                    Icons.Rounded.CloudOff, "这个分类没加载出来", state.error, tone = Tone.Error, shape = MaterialShapes.Cookie6Sided,
                                    primary = "重试" to onRetry, secondary = onOtherSites?.let { "试试其他站点" to it },
                                )
                            }
                        }
                        2 -> item(span = { GridItemSpan(maxLineSpan) }, key = "#empty") {
                            Box(Modifier.fillMaxWidth().height(460.dp)) {
                                EmptyState(
                                    Icons.Rounded.SearchOff, "这里什么都没有",
                                    if (selected != defaults && selected.isNotEmpty()) "换个筛选条件看看。" else "站点在这个分类下没有返回内容。",
                                    tone = Tone.Neutral, shape = MaterialShapes.Puffy,
                                    primary = if (selected != defaults && selected.isNotEmpty()) "清除筛选" to onReset else null,
                                )
                            }
                        }
                        else -> {
                            // 已有内容时刷新失败只补一行错误，不清空列表（设计稿 S03 / S20 分级错误）
                            if (state.error != null) item(span = { GridItemSpan(maxLineSpan) }, key = "#refreshError") {
                                InlineError("这个分类没刷新出来", state.error, onRetry)
                            }
                            itemsIndexed(state.items.firstItems(shown), key = { i, it -> "${it.vodId}#$i" }, contentType = { _, _ -> if (list) "vodList" else ListTypes.VodCard }) { i, item ->
                                val cardStyle = if (list) ListCardStyle else style
                                if (reveal.shows(i) || isOpenedPoster(item.vodId)) {
                                    VodCard(item, onClick = { onItem(item) }, style = cardStyle)
                                } else {
                                    VodCardPlaceholder(cardStyle)
                                }
                            }
                            if (shown >= state.items.size) item(span = { GridItemSpan(maxLineSpan) }, key = "#footer") {
                                PagingFooter(state, onLoadMore)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 分类标题行（设计稿 S06）：分类名 + 「站点，共 N 部 / 第 x / y 页」，右侧是网格 / 列表切换。
 * 精确总数只在所有页都加载完后显示；站点只给了页数时显示页数。
 */
@Composable
private fun CategoryHeader(
    title: String,
    siteName: String?,
    state: CategoryState,
    list: Boolean,
    changed: Int,
    showToggle: Boolean,
    onToggleView: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val count = categoryCountText(state, changed)
            val sub = listOfNotNull(siteName?.takeIf(String::isNotBlank), count.takeIf(String::isNotEmpty)).joinToString("，")
            if (sub.isNotEmpty()) {
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (showToggle) {
            val shape = RoundedCornerShape(50)
            IconButton(onClick = onToggleView, modifier = Modifier.tvFocus(shape)) {
                Icon(if (list) Icons.Rounded.GridView else Icons.Rounded.ViewAgenda, if (list) "网格" else "列表")
            }
        }
    }
}

/** 分类标题下的副标题：加载中 / 精确总数（全部页加载完）/ 页数。 */
private fun categoryCountText(state: CategoryState, changed: Int): String = when {
    state.loading && state.items.isEmpty() -> "正在加载…"
    state.loaded && !state.hasMore -> if (changed > 0) "筛选出 ${state.items.size} 部" else "共 ${state.items.size} 部"
    state.page > 0 -> "第 ${state.page} / ${state.pageCount} 页"
    else -> ""
}

/** 列表末尾：加载中、翻页失败、已到最后一页。 */
@Composable
fun PagingFooter(state: CategoryState, onLoadMore: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        when {
            state.moreError != null -> InlineError("第 ${state.page + 1} 页没加载出来", state.moreError, onLoadMore)
            state.loadingMore -> Row(verticalAlignment = Alignment.CenterVertically) {
                LoadingIndicator(Modifier.size(36.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (state.pageCount > state.page) "正在加载第 ${state.page + 1} 页，共 ${state.pageCount} 页" else "正在加载第 ${state.page + 1} 页",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            state.loaded && !state.hasMore && state.items.isNotEmpty() ->
                Text("已到最后一页", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            state.hasMore && state.loaded -> TextButton(onClick = onLoadMore, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("加载更多") }
        }
    }
}

/** 每组默认选中的值：`init` 有效时用它，否则第一项（设计稿 S06「默认值」）。 */
fun filterDefaults(groups: List<VodFilter>): Map<String, String> =
    groups.mapNotNull { g ->
        val v = g.init?.takeIf { i -> g.values.any { it.value == i } } ?: g.values.firstOrNull()?.value
        v?.let { g.key to it }
    }.toMap()

/** 摘要行：各筛选组当前值的名字，如「动作冒险 · 2025 · 中国大陆」；排序组不参与。 */
fun filterSummary(groups: List<VodFilter>, selected: Map<String, String>, defaults: Map<String, String>): String =
    groups.filterNot { it.isSort }.mapNotNull { g ->
        val v = selected[g.key] ?: defaults[g.key]
        g.values.firstOrNull { it.value == v }?.name?.takeIf(String::isNotBlank) ?: v?.takeIf(String::isNotBlank)
    }.joinToString(" · ")

/** 偏离默认值的筛选组数（排序不算）：分类标签角标与入口共用。 */
fun changedFilterCount(groups: List<VodFilter>, selected: Map<String, String>, defaults: Map<String, String>): Int =
    groups.count { !it.isSort && selected[it.key] != null && selected[it.key] != defaults[it.key] }

/** 非默认筛选数量的小角标。 */
@Composable
fun FilterCountBadge(count: Int, modifier: Modifier = Modifier) {
    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primary, modifier = modifier) {
        Text(
            "$count", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
        )
    }
}

/** 手机：常驻的筛选入口（设计稿 S06「筛选入口常驻」，v0.7 是一条玻璃条），收起时也显示当前条件。 */
@Composable
private fun FilterEntry(summary: String, changed: Int, onOpen: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Surface(
        onClick = onOpen, shape = shape,
        color = Color.Transparent,
        modifier = Modifier.padding(bottom = 4.dp).fillMaxWidth().tvFocus(shape).glass(shape),
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(36.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Tune, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("分类筛选", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    summary.ifEmpty { "展开查看分类、年份、地区" },
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (changed > 0) { FilterCountBadge(changed); Spacer(Modifier.width(6.dp)) }
            Text("展开", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Icon(Icons.Rounded.ExpandMore, null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

/** 手机：在分类下直接展开的筛选面板（设计稿 S06「页面内直接展开」）。 */
@Composable
private fun InlineFilterPanel(
    groups: List<VodFilter>,
    selected: Map<String, String>,
    defaults: Map<String, String>,
    onFilter: (String, String) -> Unit,
    onReset: () -> Unit,
    onClose: () -> Unit,
    refreshing: Boolean,
) {
    // v0.7：整块是一张玻璃面板（设计稿 S06「页面内直接展开」）
    Surface(shape = PanelShape, color = Color.Transparent, modifier = Modifier.padding(bottom = 4.dp).fillMaxWidth().glass(PanelShape)) {
        Column {
            Row(Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("分类筛选", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = onReset) { Text("重置") }
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "收起筛选", Modifier.size(20.dp)) }
            }
            groups.forEach { g ->
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(g.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(38.dp), maxLines = 1)
                    FilterChipRow(g, selected[g.key] ?: defaults[g.key], onFilter, tv = false, modifier = Modifier.weight(1f))
                }
            }
            Row(Modifier.padding(start = 14.dp, end = 8.dp, top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val changed = changedFilterCount(groups, selected, defaults)
                val summary = filterSummary(groups, selected, defaults)
                Text(
                    if (refreshing) "正在按新条件刷新…" else if (changed == 0) "点选即生效" else "已按「$summary」刷新",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(8.dp))
                Surface(onClick = onClose, shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primary) {
                    Text("完成", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
                }
            }
        }
    }
}

/** 一组筛选的选项：单选、横向滚动不折行；电视上每个选项可聚焦。 */
@Composable
private fun FilterChipRow(
    g: VodFilter,
    current: String?,
    onFilter: (String, String) -> Unit,
    tv: Boolean,
    modifier: Modifier = Modifier,
) {
    // 打开筛选面板时滚到当前选中项（设计稿 S06）；focusGroup 让电视每组记住上次焦点列
    val rowState = rememberLazyListState()
    LaunchedEffect(current, g.values) {
        val index = g.values.indexOfFirst { it.value == current }
        if (index >= 0) rowState.animateScrollToItem((index - 1).coerceAtLeast(0))
    }
    LazyRow(modifier.focusGroup(), state = rowState, horizontalArrangement = Arrangement.spacedBy(if (tv) 8.dp else 6.dp)) {
        items(g.values, key = { it.value + "#" + it.name }) { v ->
            val sel = v.value == current
            FilterChip(
                selected = sel,
                onClick = { onFilter(g.key, v.value) },
                label = { Text(v.name, maxLines = 1) },
                leadingIcon = if (sel) {
                    { Icon(Icons.Rounded.Check, null, Modifier.size(16.dp)) }
                } else null,
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = if (tv) Modifier.tvFocus(RoundedCornerShape(8.dp), scale = 1.04f) else Modifier,
            )
        }
    }
}

/** 电视：常驻可聚焦的筛选摘要行 + 页面内展开的三组选项（设计稿 S06 电视）。 */
@Composable
private fun TvFilterBar(
    groups: List<VodFilter>,
    selected: Map<String, String>,
    defaults: Map<String, String>,
    expanded: Boolean,
    state: CategoryState,
    onToggle: () -> Unit,
    onFilter: (String, String) -> Unit,
    onReset: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    val shape = RoundedCornerShape(14.dp)
    LaunchedEffect(expanded) {
        if (!expanded) {
            delay(60)
            // 面板收起后焦点回到摘要行（设计稿 S06 电视）
            try { focus.requestFocus() } catch (_: IllegalStateException) {}
        }
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Surface(
            onClick = onToggle, shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth().focusRequester(focus).tvFocus(shape),
        ) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(32.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Tune, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                Spacer(Modifier.width(10.dp))
                Text("分类筛选", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(14.dp))
                Text(
                    filterSummary(groups, selected, defaults).ifEmpty { "按分类、年份、地区筛选" },
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                KeyHint("OK", if (expanded) "收起" else "展开")
            }
        }
        if (expanded) {
            Surface(
                shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            ) {
                Column(Modifier.padding(vertical = 6.dp)) {
                    groups.forEach { g ->
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(g.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(48.dp), maxLines = 1)
                            FilterChipRow(g, selected[g.key] ?: defaults[g.key], onFilter, tv = true, modifier = Modifier.weight(1f))
                        }
                    }
                    Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        KeyHint("OK", "选择并刷新")
                        Spacer(Modifier.width(10.dp))
                        KeyHint("下", "进入海报")
                        Spacer(Modifier.width(10.dp))
                        KeyHint("返回", "收起")
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = onReset) { Text("重置") }
                        val info = when {
                            state.loading -> "正在按新条件刷新…"
                            state.loaded && !state.hasMore -> "${state.items.size} 部"
                            state.loaded -> "第 ${state.page} / ${state.pageCount} 页"
                            else -> ""
                        }
                        if (info.isNotEmpty()) Text(info, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** 筛选组：每组单选、竖排折行（平板左侧常驻栏）。 */
@Composable
private fun FilterGroups(
    groups: List<VodFilter>,
    selected: Map<String, String>,
    defaults: Map<String, String>,
    onFilter: (String, String) -> Unit,
) {
    groups.forEach { g ->
        Text(g.name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp))
        val current = selected[g.key] ?: defaults[g.key]
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 16.dp),
        ) {
            g.values.forEach { v ->
                FilterChip(selected = v.value == current, onClick = { onFilter(g.key, v.value) }, label = { Text(v.name) })
            }
        }
    }
}

/** 列表里两张卡片之间的距离（手机 / 电视）。 */
val rowGap: Dp @Composable get() = if (LocalIsTv.current) 20.dp else 12.dp
