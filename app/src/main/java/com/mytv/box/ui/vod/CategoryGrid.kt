package com.mytv.box.ui.vod

import androidx.compose.animation.Crossfade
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mytv.box.tvbox.VodFilter
import com.mytv.box.tvbox.VodItem
import com.mytv.box.ui.home.CategoryState
import com.mytv.box.ui.home.isSort
import com.mytv.box.ui.theme.LocalIsTv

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

/** 一页条目里声明的 style（站点级 style 由爬虫带在条目上）。 */
fun styleOf(items: List<VodItem>): CardStyle = CardStyle.of(items.firstOrNull { it.style != null }?.style)

/**
 * 分类页（设计稿 S06）：已选筛选 Chip + 排序 + 筛选面板 + 自适应网格 + 预取分页。
 * 平板与折叠屏展开时筛选改为左侧常驻栏；电视上每组一个下拉 Chip。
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
) {
    val tv = LocalIsTv.current
    val wide = widthClass() == WidthClass.Expanded
    val showFilters = filterable && groups.isNotEmpty()
    var sheet by rememberSaveable { mutableStateOf(false) }
    val selected = state.filters
    val defaults = remember(groups) { groups.associate { g -> g.key to (g.init?.takeIf { i -> g.values.any { it.value == i } } ?: g.values.firstOrNull()?.value.orEmpty()) } }

    Row(modifier.fillMaxSize()) {
        if (showFilters && wide && !tv) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.width(300.dp).fillMaxHeight().padding(top = contentPadding.calculateTopPadding())) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
                    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("筛选", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = onReset) { Text("重置") }
                    }
                    FilterGroups(groups, selected, defaults, onFilter, wrap = true)
                }
            }
        }
        Column(Modifier.weight(1f)) {
            val sortGroup = groups.firstOrNull { it.isSort }
            val style = styleOf(state.items)
            val list = forceList ?: style.isList
            val cells = gridCellsFor(style, list)
            val nearEnd by remember(gridState) {
                derivedStateOf {
                    val info = gridState.layoutInfo
                    val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
                    info.totalItemsCount > 0 && last >= info.totalItemsCount - 8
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
                        start = 16.dp, end = 16.dp,
                        top = contentPadding.calculateTopPadding() + 4.dp,
                        bottom = contentPadding.calculateBottomPadding() + 24.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(if (tv) 20.dp else 12.dp),
                    verticalArrangement = Arrangement.spacedBy(if (list) 4.dp else 16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    header?.invoke(this)
                    if (showFilters && (!wide || tv)) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "#filters") {
                            if (tv) {
                                TvFilterRow(groups, selected, onFilter)
                            } else {
                                SelectedFilterRow(groups, selected, defaults, sortGroup, onFilter, onOpen = { sheet = true })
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
                            itemsIndexed(state.items, key = { i, it -> "${it.vodId}#$i" }) { _, item ->
                                VodCard(item, onClick = { onItem(item) }, style = if (list) CardStyle("list", 16f / 9f) else style)
                            }
                            item(span = { GridItemSpan(maxLineSpan) }, key = "#footer") {
                                PagingFooter(state, onLoadMore)
                            }
                        }
                    }
                }
            }
        }
    }

    if (sheet && showFilters) {
        FilterSheet(groups, selected, defaults, onFilter, onReset, onDismiss = { sheet = false }, refreshing = state.loading)
    }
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

/** 已选筛选（只显示偏离默认值的项）+ 排序 + 打开筛选面板。 */
@Composable
private fun SelectedFilterRow(
    groups: List<VodFilter>,
    selected: Map<String, String>,
    defaults: Map<String, String>,
    sortGroup: VodFilter?,
    onFilter: (String, String) -> Unit,
    onOpen: () -> Unit,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        val changed = groups.filter { !it.isSort && selected[it.key] != null && selected[it.key] != defaults[it.key] }
        items(changed, key = { it.key }) { g ->
            val v = g.values.firstOrNull { it.value == selected[g.key] }
            InputChip(
                selected = true,
                onClick = { onFilter(g.key, defaults[g.key].orEmpty()) },
                label = { Text(v?.name ?: selected[g.key].orEmpty()) },
                trailingIcon = { Icon(Icons.Rounded.Close, "撤掉", Modifier.size(16.dp)) },
            )
        }
        if (sortGroup != null) item(key = "#sort") {
            var open by remember { mutableStateOf(false) }
            Box {
                val current = sortGroup.values.firstOrNull { it.value == (selected[sortGroup.key] ?: defaults[sortGroup.key]) }
                AssistChip(
                    onClick = { open = true },
                    label = { Text(current?.name ?: sortGroup.name) },
                    leadingIcon = { Icon(Icons.Rounded.SwapVert, null, Modifier.size(18.dp)) },
                )
                DropdownMenu(open, onDismissRequest = { open = false }) {
                    sortGroup.values.forEach { v ->
                        DropdownMenuItem(text = { Text(v.name) }, onClick = { open = false; onFilter(sortGroup.key, v.value) })
                    }
                }
            }
        }
        item(key = "#tune") {
            AssistChip(
                onClick = onOpen,
                label = { Text(if (changed.isEmpty()) "筛选" else "筛选 · ${changed.size}") },
                leadingIcon = { Icon(Icons.Rounded.Tune, null, Modifier.size(18.dp)) },
            )
        }
    }
}

/** 筛选组：每组单选、横向滑动不折行（[wrap] 时竖排，用于平板左侧常驻栏）。 */
@Composable
private fun FilterGroups(
    groups: List<VodFilter>,
    selected: Map<String, String>,
    defaults: Map<String, String>,
    onFilter: (String, String) -> Unit,
    wrap: Boolean = false,
) {
    groups.forEach { g ->
        Text(g.name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp))
        val current = selected[g.key] ?: defaults[g.key]
        if (wrap) {
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                g.values.forEach { v ->
                    FilterChip(selected = v.value == current, onClick = { onFilter(g.key, v.value) }, label = { Text(v.name) })
                }
            }
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                items(g.values, key = { it.value + "#" + it.name }) { v ->
                    FilterChip(
                        selected = v.value == current, onClick = { onFilter(g.key, v.value) }, label = { Text(v.name) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer),
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterSheet(
    groups: List<VodFilter>,
    selected: Map<String, String>,
    defaults: Map<String, String>,
    onFilter: (String, String) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
    refreshing: Boolean,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("筛选", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = onReset) { Text("重置") }
        }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            FilterGroups(groups, selected, defaults, onFilter)
            Spacer(Modifier.height(16.dp))
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bolt, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                val summary = groups.mapNotNull { g ->
                    val v = selected[g.key]
                    if (v == null || v == defaults[g.key]) null else g.values.firstOrNull { it.value == v }?.name
                }.joinToString(" ")
                Text(
                    if (refreshing) "正在按新条件刷新…" else if (summary.isEmpty()) "点选即生效" else "背后的网格已按「$summary」刷新",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                )
                Button(onClick = onDismiss) { Text("完成") }
            }
        }
    }
}

/** 电视筛选行：每组一个下拉 Chip，确认展开选项列表（设计稿 S06 电视）。 */
@Composable
private fun TvFilterRow(groups: List<VodFilter>, selected: Map<String, String>, onFilter: (String, String) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
        items(groups, key = { it.key }) { g ->
            var open by remember { mutableStateOf(false) }
            val current = g.values.firstOrNull { it.value == selected[g.key] } ?: g.values.firstOrNull { it.value == g.init } ?: g.values.firstOrNull()
            Box {
                Surface(
                    onClick = { open = true },
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${g.name}：", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(current?.name.orEmpty(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Icon(Icons.Rounded.ArrowDropDown, null)
                    }
                }
                DropdownMenu(open, onDismissRequest = { open = false }) {
                    g.values.forEach { v ->
                        DropdownMenuItem(text = { Text(v.name) }, onClick = { open = false; onFilter(g.key, v.value) })
                    }
                }
            }
        }
    }
}

/** 列表里两张卡片之间的距离（手机 / 电视）。 */
val rowGap: Dp @Composable get() = if (LocalIsTv.current) 20.dp else 12.dp
