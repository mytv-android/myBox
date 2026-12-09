package com.mytv.box.ui.search

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import coil3.compose.AsyncImage
import com.mytv.box.AppContainer
import com.mytv.box.tvbox.VodItem
import com.mytv.box.ui.home.KeyHint
import com.mytv.box.ui.navigation.DetailRoute
import com.mytv.box.ui.navigation.DiscoverRoute
import com.mytv.box.ui.theme.LocalIsTv
import com.mytv.box.ui.theme.LocalReduceMotion
import com.mytv.box.ui.vod.CardStyle
import com.mytv.box.ui.vod.EmptyState
import com.mytv.box.ui.vod.RemoteKeyboard
import com.mytv.box.ui.vod.SiteAvatar
import com.mytv.box.ui.vod.Tone
import com.mytv.box.ui.vod.VodCard
import com.mytv.box.ui.vod.tvFocus
import com.mytv.box.ui.vod.widthClass
import com.mytv.box.ui.vod.WidthClass
import com.mytv.box.vod.MergedVod
import com.mytv.box.vod.SearchGrouping
import com.mytv.box.vod.SearchHit
import kotlin.coroutines.cancellation.CancellationException

/**
 * 聚合搜索（设计稿 S07）。手机：搜索框 + 范围 / 快速模式 + 最近搜索与热搜；结果流式到达，按影片合并或按站点查看。
 * 电视：左首字母键盘、中联想、右结果，焦点从左往右走。
 */
@Composable
fun SearchScreen(container: AppContainer, open: (NavKey) -> Unit, initialKeyword: String? = null, back: (() -> Unit)? = null) {
    val vm: SearchViewModel = viewModel(key = "search:" + (initialKeyword ?: "")) { SearchViewModel(container) }
    LaunchedEffect(initialKeyword) { if (!initialKeyword.isNullOrBlank() && vm.ui.value.keyword == null) vm.search(initialKeyword) }
    if (LocalIsTv.current) TvSearch(vm, open) else PhoneSearch(vm, open, back)
}

private fun openHit(open: (NavKey) -> Unit, hit: SearchHit) =
    open(DetailRoute(hit.siteKey, hit.item.vodId, hit.item.vodName, hit.item.vodPic))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhoneSearch(vm: SearchViewModel, open: (NavKey) -> Unit, back: (() -> Unit)?) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val history by vm.history.collectAsState(emptyList())
    val fast by vm.fastSearch.collectAsState(false)
    val grouping by vm.grouping.collectAsState(SearchGrouping.ByVod)
    val grid by vm.grid.collectAsState(true)
    val dir by vm.sites.collectAsState()
    var scopeSheet by rememberSaveable { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (ui.keyword == null) runCatching { focus.requestFocus() } }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val reduceMotion = LocalReduceMotion.current
    var editing by remember { mutableStateOf(false) }
    var backProgress by remember { mutableFloatStateOf(0f) }
    // 设计稿 2.7：搜索输入被返回手势关掉时，输入区跟手变淡上移；松手收起键盘和联想，已有结果保留
    PredictiveBackHandler(enabled = editing) { events ->
        try {
            events.collect { backProgress = it.progress }
            focusManager.clearFocus()
            keyboard?.hide()
        } catch (e: CancellationException) {
            throw e
        } finally {
            backProgress = 0f
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (back != null || ui.keyword != null) {
                IconButton(onClick = { if (ui.keyword != null && back == null) vm.clear() else back?.invoke() ?: vm.clear() }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回")
                }
            }
            TextField(
                value = ui.query, onValueChange = vm::onQuery,
                placeholder = { Text("片名、演员或导演") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = { if (ui.query.isNotEmpty()) IconButton(onClick = vm::clear) { Icon(Icons.Rounded.Close, "清空") } },
                singleLine = true,
                shape = RoundedCornerShape(50),
                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    vm.search()
                    focusManager.clearFocus()
                    keyboard?.hide()
                }),
                modifier = Modifier.weight(1f).focusRequester(focus)
                    .onFocusChanged { editing = it.isFocused }
                    .graphicsLayer {
                        if (!reduceMotion) {
                            alpha = 1f - backProgress * 0.7f
                            translationY = -16.dp.toPx() * backProgress
                        }
                    },
            )
        }
        when {
            ui.keyword != null && ui.keyword == ui.query.trim() || ui.keyword != null && ui.query.isBlank() ->
                Results(ui, vm, grouping, grid, dir.searchable.size, fast, open, onScope = { scopeSheet = true }, history = history.map { it.keyword })
            ui.query.isNotBlank() -> Suggestions(ui, history.map { it.keyword }, vm, open)
            else -> SearchHome(ui, history.map { it.keyword }, dir.searchable.size, fast, vm, onScope = { scopeSheet = true })
        }
    }
    if (scopeSheet) ScopeSheet(vm, onDismiss = { scopeSheet = false })
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchHome(ui: SearchUiState, history: List<String>, scopeCount: Int, fast: Boolean, vm: SearchViewModel, onScope: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip(onClick = onScope, label = { Text("$scopeCount 个站点参与") }, leadingIcon = { Icon(Icons.Rounded.Tune, null, Modifier.size(18.dp)) })
            FilterChip(selected = fast, onClick = { vm.setFast(!fast) }, label = { Text("快速模式") }, leadingIcon = { Icon(Icons.Rounded.Bolt, null, Modifier.size(18.dp)) })
        }
        if (history.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("最近搜索", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = { vm.clearHistory() }) { Icon(Icons.Rounded.DeleteSweep, "清空最近搜索") }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                history.take(20).forEach { k ->
                    var confirm by remember { mutableStateOf(false) }
                    Surface(
                        shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.clip(RoundedCornerShape(50)).combinedClickable(onClick = { vm.search(k) }, onLongClick = { confirm = true }),
                    ) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(k, style = MaterialTheme.typography.bodyMedium)
                            if (confirm) {
                                Spacer(Modifier.width(6.dp))
                                Icon(Icons.Rounded.Close, "删除", Modifier.size(16.dp).clip(CircleShape).combinedClickable(onClick = { vm.removeHistory(k) }))
                            }
                        }
                    }
                }
            }
        }
        if (ui.hot.isNotEmpty()) {
            Row(Modifier.padding(top = 20.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
                Text("热搜", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.width(8.dp))
                Text(ui.hotSource, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ui.hot.forEachIndexed { i, word ->
                Surface(onClick = { vm.search(word) }, shape = RoundedCornerShape(12.dp), color = Color.Transparent, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(vertical = 10.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${i + 1}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                            color = if (i < 3) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(32.dp),
                        )
                        Text(word, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (i < 3) Icon(Icons.AutoMirrored.Rounded.TrendingUp, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        if (history.isEmpty() && ui.hot.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(420.dp)) {
                EmptyState(Icons.Rounded.Search, "搜一部想看的", "一次输入，同时问 $scopeCount 个站点。结果按站点返回的先后陆续出现。", shape = MaterialShapes.Sunny)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** 打字中：本地联想 + 快速搜索结果 + 「搜索全部」。 */
@Composable
private fun Suggestions(ui: SearchUiState, history: List<String>, vm: SearchViewModel, open: (NavKey) -> Unit) {
    val q = ui.query.trim()
    val local = (history + ui.hot).distinct().filter { it.contains(q, ignoreCase = true) && it != q }.take(4)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        items(local) { word ->
            Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (word in history) Icons.Rounded.History else Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { vm.search(word) }, modifier = Modifier.weight(1f)) { Text(word, modifier = Modifier.fillMaxWidth()) }
                IconButton(onClick = { vm.onQuery(word) }) { Icon(Icons.Rounded.NorthWest, "填入") }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bolt, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    if (ui.suggesting) "快速搜索 ${ui.suggestSites} 个站点…" else "快速搜索 ${ui.suggestSites} 个站点，%.1f s".format(ui.suggestMs / 1000.0),
                    style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f),
                )
                if (ui.suggesting) LoadingIndicator(Modifier.size(24.dp))
            }
        }
        items(ui.suggest, key = { it.key }) { m -> MergedRow(m, open) }
        item {
            Button(onClick = { vm.search() }, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Icon(Icons.Rounded.Search, null); Spacer(Modifier.width(8.dp)); Text("搜索全部")
            }
        }
    }
}

@Composable
private fun ProgressCells(ui: SearchUiState) {
    val c = MaterialTheme.colorScheme
    FlowRow(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(horizontal = 16.dp)) {
        ui.cells.forEach { cell ->
            Box(
                Modifier.size(width = 10.dp, height = 6.dp).clip(RoundedCornerShape(2.dp)).background(
                    when (cell.state) {
                        CellState.Found -> c.primary
                        CellState.Empty -> c.primaryContainer
                        CellState.Failed -> c.error
                        CellState.Waiting -> c.surfaceContainerHighest
                    },
                ),
            )
        }
    }
}

/**
 * 左栏站点分组（设计稿 S07 + 第 3 章「中等 / 展开：左按站点分组，右结果网格」）。
 * 点站点即切到「按站点」并只看这一站；「全部」回到所有结果。
 */
@Composable
private fun SiteRail(ui: SearchUiState, vm: SearchViewModel, modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(16.dp), modifier = modifier) {
        Column {
            Text("站点", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 6.dp))
            LazyColumn(Modifier.fillMaxHeight(), contentPadding = PaddingValues(bottom = 8.dp)) {
                item {
                    SiteRailRow("全部", "${ui.hits.size}", null, ui.siteTab == null, false) {
                        vm.selectSiteTab(null)
                        vm.setGrouping(SearchGrouping.BySite)
                    }
                }
                items(ui.cells, key = { it.site.key }) { cell ->
                    SiteRailRow(
                        cell.site.name,
                        when (cell.state) {
                            CellState.Found -> "${cell.count}"
                            CellState.Empty -> "0"
                            CellState.Failed -> cell.error?.take(6) ?: "失败"
                            CellState.Waiting -> "…"
                        },
                        cell,
                        cell.site.key == ui.siteTab,
                        cell.state == CellState.Failed,
                    ) {
                        vm.selectSiteTab(cell.site.key)
                        vm.setGrouping(SearchGrouping.BySite)
                    }
                }
            }
        }
    }
}

@Composable
private fun SiteRailRow(
    name: String,
    trail: String,
    cell: SiteCell?,
    selected: Boolean,
    failed: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        onClick = onClick, shape = shape,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 1.dp),
    ) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            if (cell == null) Icon(Icons.Rounded.Dns, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            else SiteAvatar(cell.site.name, cell.site.key, 22.dp)
            Spacer(Modifier.width(8.dp))
            Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(
                trail, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 搜索结果（设计稿 S07 + 第 3 章自适应）：紧凑宽度单列；中等 / 展开宽度左侧常驻站点分组、右侧结果网格。
 */
@Composable
private fun Results(
    ui: SearchUiState,
    vm: SearchViewModel,
    grouping: SearchGrouping,
    grid: Boolean,
    scopeCount: Int,
    fast: Boolean,
    open: (NavKey) -> Unit,
    onScope: () -> Unit,
    history: List<String> = emptyList(),
) {
    val split = widthClass() != WidthClass.Compact
    if (split) {
        Row(Modifier.fillMaxSize()) {
            SiteRail(ui, vm, Modifier.width(210.dp).fillMaxHeight().padding(start = 8.dp, top = 4.dp, bottom = 8.dp))
            ResultsBody(ui, vm, grouping, grid, scopeCount, fast, open, onScope, history, Modifier.weight(1f), showSiteTabs = false)
        }
    } else {
        ResultsBody(ui, vm, grouping, grid, scopeCount, fast, open, onScope, history)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ResultsBody(
    ui: SearchUiState,
    vm: SearchViewModel,
    grouping: SearchGrouping,
    grid: Boolean,
    scopeCount: Int,
    fast: Boolean,
    open: (NavKey) -> Unit,
    onScope: () -> Unit,
    history: List<String> = emptyList(),
    modifier: Modifier = Modifier,
    /** 宽屏时站点分组在左栏，顶部站点 Tab 不再重复显示。 */
    showSiteTabs: Boolean = true,
) {
    val c = MaterialTheme.colorScheme
    val withResults = ui.cells.count { it.state == CellState.Found }
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (ui.running) LoadingIndicator(Modifier.size(22.dp)) else Icon(Icons.Rounded.CheckCircle, null, Modifier.size(18.dp), tint = c.primary)
            Spacer(Modifier.width(8.dp))
            Text(
                if (ui.running) "已搜 ${ui.done} / ${ui.cells.size} 个站点，找到 ${ui.merged.size} 部"
                else "搜索完成，$withResults 个站点有结果" + if (ui.failed.isNotEmpty()) "，${ui.failed.size} 个失败" else "",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        ProgressCells(ui)
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                SegmentedButton(grouping == SearchGrouping.ByVod, { vm.setGrouping(SearchGrouping.ByVod) }, SegmentedButtonDefaults.itemShape(0, 2), icon = { Icon(Icons.Rounded.Movie, null, Modifier.size(18.dp)) }) { Text("按影片") }
                SegmentedButton(grouping == SearchGrouping.BySite, { vm.setGrouping(SearchGrouping.BySite) }, SegmentedButtonDefaults.itemShape(1, 2), icon = { Icon(Icons.Rounded.Dns, null, Modifier.size(18.dp)) }) { Text("按站点") }
            }
            IconButton(onClick = { vm.setGrid(!grid) }) { Icon(if (grid) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView, if (grid) "列表" else "缩略图") }
        }
        if (grouping == SearchGrouping.BySite && showSiteTabs) {
            val tabs = ui.cells.filter { it.state == CellState.Found }.sortedBy { it.order }
            if (tabs.isNotEmpty()) {
                val selected = tabs.indexOfFirst { it.site.key == ui.siteTab } + 1
                PrimaryScrollableTabRow(selectedTabIndex = selected, edgePadding = 12.dp) {
                    Tab(selected == 0, { vm.selectSiteTab(null) }, text = { Text("全部 ${ui.hits.size}") })
                    tabs.forEach { t -> Tab(ui.siteTab == t.site.key, { vm.selectSiteTab(t.site.key) }, text = { Text("${t.site.name} ${t.count}") }) }
                }
            }
        }
        val done = !ui.running
        if (done && ui.hits.isEmpty()) {
            val keyword = ui.keyword.orEmpty()
            // 设计稿 S20 的下一步：最接近的结果 → 其它搜索去处 → 只重试超时的站点
            val candidates = (history + ui.hot).distinct()
                .filter { it != keyword && it.isNotBlank() && (it.contains(keyword, true) || keyword.contains(it, true)) }
                .take(3)
            val closest = candidates.firstOrNull()
            val desc = buildString {
                append("换个关键词或少写几个字；也可以检查搜索范围（$scopeCount 个站点）")
                if (fast) append("，或关掉快速模式再搜一次")
                if (ui.timeouts.isNotEmpty()) append("。${ui.timeouts.size} 个站点超时没有返回")
                append("。")
            }
            Box(Modifier.weight(1f)) {
                EmptyState(
                    Icons.Rounded.SearchOff, "没找到「${ui.keyword}」", desc,
                    shape = MaterialShapes.Sunny,
                    primary = when {
                        closest != null -> "试试「$closest」" to { vm.search(closest) }
                        fast -> "关掉快速模式再搜" to { vm.setFast(false); vm.search(keyword) }
                        else -> "调整搜索范围" to onScope
                    },
                    secondary = when {
                        ui.timeouts.isNotEmpty() -> "只重试超时的 ${ui.timeouts.size} 个" to vm::retryTimeouts
                        ui.failed.isNotEmpty() -> "重试失败的 ${ui.failed.size} 个" to vm::retryAll
                        else -> null
                    },
                    extra = {
                        if (candidates.isNotEmpty()) {
                            Text("你是不是要找", style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                            candidates.forEach { word ->
                                Surface(
                                    onClick = { vm.search(word) },
                                    shape = RoundedCornerShape(12.dp),
                                    color = c.surfaceContainerHigh,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                ) {
                                    Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.Search, null, Modifier.size(18.dp), tint = c.onSurfaceVariant)
                                        Spacer(Modifier.width(8.dp))
                                        Text(word, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = c.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        TextButton(onClick = { open(DiscoverRoute(keyword)) }) {
                            Icon(Icons.Rounded.TravelExplore, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("去发现页找找")
                        }
                    },
                )
            }
            return
        }
        LazyVerticalGrid(
            columns = if (grid) GridCells.Adaptive(108.dp) else GridCells.Adaptive(340.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(if (grid) 16.dp else 6.dp),
            modifier = Modifier.weight(1f),
        ) {
            if (grouping == SearchGrouping.ByVod) {
                items(ui.merged, key = { it.key }) { m ->
                    if (grid) {
                        VodCard(
                            VodItem(m.primary.item.vodId, m.title, m.pic, m.primary.item.vodRemarks, m.year?.toString()),
                            onClick = { openHit(open, m.primary) },
                            subtitle = if (m.hits.size > 1) "${m.hits.size} 个站点" else m.primary.siteName,
                            style = CardStyle.Default,
                        )
                    } else {
                        MergedRow(m, open)
                    }
                }
            } else {
                val hits = ui.hits.filter { ui.siteTab == null || it.siteKey == ui.siteTab }
                items(hits, key = { "${it.siteKey}#${it.item.vodId}" }) { h ->
                    VodCard(h.item, onClick = { openHit(open, h) }, style = if (grid) CardStyle.Default else CardStyle("list", 16f / 9f), subtitle = if (grid) h.siteName else null)
                }
            }
            if (ui.running && ui.waiting > 0) item(span = { GridItemSpan(maxLineSpan) }) {
                val slowest = ui.cells.filter { it.state == CellState.Waiting }.maxOfOrNull { (it.site.timeout ?: 15).coerceIn(5, 60) } ?: 15
                val left = (slowest - (System.currentTimeMillis() - ui.startedAt) / 1000).coerceAtLeast(1)
                Text(
                    "还在等 ${ui.waiting} 个站点，最慢的会在 $left 秒后放弃",
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp),
                )
            }
            if (ui.failed.isNotEmpty() && done) item(span = { GridItemSpan(maxLineSpan) }) {
                FailedSites(ui, vm)
            }
        }
    }
}

/** 合并后的一条（列表样式）：封面、片名年份、最新进度，来源 Chip 按站点顺序排列，点 Chip 直接进那个站点的详情。 */
@Composable
private fun MergedRow(m: MergedVod, open: (NavKey) -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Surface(onClick = { openHit(open, m.primary) }, shape = shape, color = Color.Transparent, modifier = Modifier.fillMaxWidth().tvFocus(shape, 1.02f)) {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(64.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                if (m.pic != null) AsyncImage(m.pic, m.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Icon(Icons.Rounded.Movie, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(m.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val meta = listOfNotNull(m.year?.toString(), m.primary.item.vodRemarks?.takeIf(String::isNotBlank)?.let { "最新：$it" }).joinToString("，")
                if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                if (m.pic == null) Text("站点没有提供封面", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    m.hits.take(3).forEach { h ->
                        Surface(onClick = { openHit(open, h) }, shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.secondaryContainer) {
                            Row(Modifier.padding(start = 2.dp, end = 8.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                SiteAvatar(h.siteName, h.siteKey, 18.dp)
                                Spacer(Modifier.width(4.dp))
                                Text(h.item.vodRemarks?.takeIf(String::isNotBlank)?.take(8) ?: h.siteName.take(4), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                    }
                    if (m.hits.size > 3) Text("+${m.hits.size - 3}", style = MaterialTheme.typography.labelMedium, modifier = Modifier.align(Alignment.CenterVertically))
                }
            }
        }
    }
}

@Composable
private fun FailedSites(ui: SearchUiState, vm: SearchViewModel) {
    val c = MaterialTheme.colorScheme
    Surface(color = c.errorContainer.copy(alpha = .4f), shape = RoundedCornerShape(16.dp), modifier = Modifier.padding(top = 12.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Error, null, tint = c.error)
                Spacer(Modifier.width(8.dp))
                Text("${ui.failed.size} 个站点没有返回", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = vm::retryAll) { Text("全部重试") }
            }
            ui.failed.forEach { f ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(f.site.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(110.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(f.error ?: "失败", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = { vm.retry(f.site.key) }) { Text("重试") }
                    TextButton(onClick = { vm.exclude(f.site.key) }) { Text("排除") }
                }
            }
        }
    }
}

/** 搜索范围（设计稿 S07）：按站点勾选，一键「只搜当前站点」。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScopeSheet(vm: SearchViewModel, onDismiss: () -> Unit) {
    val dir by vm.sites.collectAsState()
    val subs by vm.subscriptions.collectAsState(emptyList())
    val activeSub by vm.activeSubscription.collectAsState(null)
    val candidates = dir.entries.filter { it.site.searchable != 0 && it.supported && it.site.hide != 1 }
    val kinds = remember(candidates) { candidates.groupBy { it.kind } }
    var enabled by remember(dir.configKey) { mutableStateOf(candidates.filter { it.searchable }.map { it.key }.toSet()) }
    ModalBottomSheet(onDismissRequest = { vm.saveScope(enabled); onDismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("搜索范围", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = { enabled = if (enabled.size == candidates.size) emptySet() else candidates.map { it.key }.toSet() }) {
                Text(if (enabled.size == candidates.size) "全不选" else "全选")
            }
        }
        // 设计稿 S07：按仓库、类型勾选。多仓时切到目标仓库后再勾选（只有当前仓库的站点能参与）
        if (subs.size > 1) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp)) {
                items(subs, key = { it.url }) { sub ->
                    val on = sub.url == activeSub
                    FilterChip(
                        selected = on,
                        onClick = {
                            if (on) enabled = candidates.map { it.key }.toSet()
                            else { vm.selectRepository(sub.url); onDismiss() }
                        },
                        label = { Text(sub.name) },
                    )
                }
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp)) {
            items(kinds.entries.toList(), key = { it.key.name }) { (kind, list) ->
                val allOn = list.all { it.key in enabled }
                FilterChip(
                    selected = allOn,
                    onClick = {
                        val keys = list.map { it.key }.toSet()
                        enabled = if (allOn) enabled - keys else enabled + keys
                    },
                    label = { Text("${kind.label} ${list.size}") },
                )
            }
        }
        Text("${enabled.size} / ${candidates.size} 个站点参与聚合搜索", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
        LazyColumn(Modifier.fillMaxHeight(0.7f)) {
            items(candidates, key = { it.key }) { e ->
                Row(
                    Modifier.fillMaxWidth().clickable2 { enabled = if (e.key in enabled) enabled - e.key else enabled + e.key }.padding(horizontal = 12.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(e.key in enabled, { on -> enabled = if (on) enabled + e.key else enabled - e.key })
                    SiteAvatar(e.site.name, e.key, 28.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(e.site.name, modifier = Modifier.weight(1f))
                    Text(e.kind.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (e.quickSearch) Icon(Icons.Rounded.Bolt, "快速搜索", Modifier.padding(start = 6.dp).size(16.dp), tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                vm.saveScope(enabled)
                onDismiss()
                vm.currentSiteKey()?.let { vm.search(onlySite = it) }
            }, modifier = Modifier.weight(1f)) { Text("只搜当前站点") }
            Button(onClick = { vm.saveScope(enabled); onDismiss() }, modifier = Modifier.weight(1f)) { Text("完成") }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.clickable2(onClick: () -> Unit): Modifier = this.combinedClickable(onClick = onClick)

// ------------------------------------------------------------------------------------- 电视

/** 电视：首字母键盘 + 联想 + 结果三栏，结果同样边到边显示（设计稿 S07 电视）。 */
@Composable
private fun TvSearch(vm: SearchViewModel, open: (NavKey) -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val history by vm.history.collectAsState(emptyList())
    var words by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(ui.query) { words = vm.localSuggestions(ui.query) }
    Row(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 27.dp)) {
        Column(Modifier.width(340.dp)) {
            RemoteKeyboard(
                value = ui.query, onValueChange = vm::onQuery, onSubmit = { vm.search() },
                snippets = emptyList(), submitLabel = "搜索", url = false,
            )
            Text("输入片名拼音首字母，如「长夜将尽」输入 CYJJ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
            Spacer(Modifier.weight(1f))
            KeyHint("右", "选联想词或结果")
            KeyHint("返回", "删一个字母")
        }
        Spacer(Modifier.width(24.dp))
        LazyColumn(Modifier.width(260.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (words.isNotEmpty()) {
                item { Text("联想", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(bottom = 4.dp)) }
                items(words) { w -> TvWord(w, Icons.Rounded.Search) { vm.search(w) } }
            }
            if (history.isNotEmpty()) {
                item { Text("最近搜索", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)) }
                items(history.take(8)) { h -> TvWord(h.keyword, Icons.Rounded.History) { vm.search(h.keyword) } }
            }
            if (ui.hot.isNotEmpty() && words.isEmpty()) {
                item { Text("热搜", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)) }
                itemsIndexed(ui.hot) { i, h -> TvWord("${i + 1}  $h", Icons.AutoMirrored.Rounded.TrendingUp) { vm.search(h) } }
            }
        }
        Spacer(Modifier.width(24.dp))
        Column(Modifier.weight(1f).fillMaxHeight()) {
            if (ui.keyword != null) {
                Text(
                    "${ui.keyword}" + if (ui.running) " 已搜 ${ui.done} / ${ui.cells.size}" else "，${ui.merged.size} 部",
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(6.dp))
                ProgressCells(ui)
                Spacer(Modifier.height(10.dp))
                if (!ui.running && ui.merged.isEmpty()) {
                    EmptyState(
                        Icons.Rounded.SearchOff, "没找到「${ui.keyword}」", "换个关键词试试，或去发现页的目录里找找。",
                        tone = Tone.Neutral,
                        primary = "去发现页找找" to { open(DiscoverRoute(ui.keyword)) },
                        secondary = if (ui.timeouts.isNotEmpty()) "只重试超时的 ${ui.timeouts.size} 个" to vm::retryTimeouts else null,
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(140.dp),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        contentPadding = PaddingValues(8.dp),
                    ) {
                        items(ui.merged, key = { it.key }) { m ->
                            VodCard(
                                VodItem(m.primary.item.vodId, m.title, m.pic, m.primary.item.vodRemarks, m.year?.toString()),
                                onClick = { openHit(open, m.primary) },
                                subtitle = if (m.hits.size > 1) "${m.hits.size} 个站点" else m.primary.siteName,
                                style = CardStyle.Default,
                            )
                        }
                    }
                }
            } else {
                EmptyState(Icons.Rounded.Search, "用遥控器输入", "选中联想词才发起搜索；也可以用手机打开管理页把搜索词推过来。", shape = MaterialShapes.Sunny)
            }
        }
    }
}

@Composable
private fun TvWord(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Surface(onClick = onClick, shape = shape, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth().tvFocus(shape, 1.04f)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(10.dp))
            Text(text, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
