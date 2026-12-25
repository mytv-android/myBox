package com.github.mytv.box.ui.search

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.automirrored.rounded.ViewList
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
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import coil3.compose.AsyncImage
import com.github.mytv.box.AppContainer
import com.github.mytv.box.tvbox.VodItem
import com.github.mytv.box.ui.components.GlassBottomSheet
import com.github.mytv.box.ui.components.GlassIconButton
import com.github.mytv.box.ui.components.GlassPanel
import com.github.mytv.box.ui.components.ListTypes
import com.github.mytv.box.ui.components.ListWindows
import com.github.mytv.box.ui.components.LocalBottomBarInset
import com.github.mytv.box.ui.components.PanelDivider
import com.github.mytv.box.ui.components.SectionTitle
import com.github.mytv.box.ui.components.firstItems
import com.github.mytv.box.ui.components.rememberStage
import com.github.mytv.box.ui.components.rememberReveal
import com.github.mytv.box.ui.components.rememberStagedCount
import com.github.mytv.box.ui.home.KeyHint
import com.github.mytv.box.ui.navigation.DetailRoute
import com.github.mytv.box.ui.navigation.DiscoverRoute
import com.github.mytv.box.ui.theme.AmbientBackdrop
import com.github.mytv.box.ui.theme.AppSansFont
import com.github.mytv.box.ui.theme.FilmTitleFont
import com.github.mytv.box.ui.theme.GlassLevel
import com.github.mytv.box.ui.theme.LargeTitleStyle
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.LocalOnAmbient
import com.github.mytv.box.ui.theme.LocalReduceMotion
import com.github.mytv.box.ui.theme.PanelShape
import com.github.mytv.box.ui.theme.SectionTitleStyle
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.theme.glass
import com.github.mytv.box.ui.vod.CardStyle
import com.github.mytv.box.ui.vod.EmptyState
import com.github.mytv.box.ui.vod.RemoteKeyboard
import com.github.mytv.box.ui.vod.SiteAvatar
import com.github.mytv.box.ui.vod.Tone
import com.github.mytv.box.ui.vod.VodCard
import com.github.mytv.box.ui.vod.VodCardPlaceholder
import com.github.mytv.box.ui.vod.WidthClass
import com.github.mytv.box.ui.vod.isOpenedPoster
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.ui.vod.widthClass
import com.github.mytv.box.vod.MergedVod
import com.github.mytv.box.vod.SearchGrouping
import com.github.mytv.box.vod.SearchHit
import kotlin.coroutines.cancellation.CancellationException

/**
 * 聚合搜索（设计稿 S07）。手机：大标题「搜索」+ 玻璃搜索框 + 范围 / 快速模式 + 最近搜索与热搜；
 * 结果流式到达，按影片合并成玻璃卡片，或按站点查看。电视：左首字母键盘、中联想、右结果，焦点从左往右走。
 */
@Composable
fun SearchScreen(container: AppContainer, open: (NavKey) -> Unit, initialKeyword: String? = null, back: (() -> Unit)? = null) {
    val vm: SearchViewModel = viewModel(key = "search:" + (initialKeyword ?: "")) { SearchViewModel(container) }
    LaunchedEffect(initialKeyword) { if (!initialKeyword.isNullOrBlank() && vm.ui.value.keyword == null) vm.search(initialKeyword) }
    if (LocalIsTv.current) TvSearch(vm, open) else PhoneSearch(vm, open, back)
}

private fun openHit(open: (NavKey) -> Unit, hit: SearchHit) =
    open(DetailRoute(hit.siteKey, hit.item.vodId, hit.item.vodName, hit.item.vodPic))

/** 手机搜索的三种状态（设计稿 S07）：首页（最近搜索 + 热搜）、打字中的联想、结果。 */
private enum class SearchMode { Home, Suggest, Results }

/** 搜索框文字（设计稿 `.b7-sbar .sb-text`：17 sp）。 */
private val FieldTextStyle = TextStyle(fontFamily = AppSansFont, fontSize = 17.sp, lineHeight = 24.sp)

/** 结果统计大字（设计稿 `.b7-stat`：700 / 22 sp）。 */
private val StatStyle = TextStyle(fontFamily = AppSansFont, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 30.sp, letterSpacing = (-0.2).sp)

/** 注脚（设计稿 `.a7-note`：13 / 19 sp）。 */
private val NoteStyle = TextStyle(fontFamily = AppSansFont, fontSize = 13.sp, lineHeight = 19.sp)

/** 正文（设计稿 `.a7-body`：15 / 23 sp）。 */
private val BodyStyle = TextStyle(fontFamily = AppSansFont, fontSize = 15.sp, lineHeight = 23.sp)

/** 热搜来源这类说明（设计稿 `.b7-cap`：500 / 13 sp）。 */
private val CaptionStyle = TextStyle(fontFamily = AppSansFont, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp)

/** 玻璃 Chip 文字（设计稿 `.chip.v7`：14 sp）。 */
private val ChipTextStyle = TextStyle(fontFamily = AppSansFont, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp)

/** 分组小标题（设计稿 `.a7-h`：600 / 14 sp，主色）。 */
private val GroupLabelStyle = TextStyle(fontFamily = AppSansFont, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = .3.sp)

/** 空状态标题（设计稿 `.a7-t2`：700 / 26 sp）。 */
private val EmptyTitleStyle = TextStyle(fontFamily = AppSansFont, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.3).sp)

/** 片名里命中关键字的部分用主色（设计稿 `.sr-t em`）。 */
private fun highlight(text: String, keyword: String?, color: Color): AnnotatedString {
    val k = keyword?.trim().orEmpty()
    if (k.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        var from = 0
        while (from < text.length) {
            val i = text.indexOf(k, from, ignoreCase = true)
            if (i < 0) break
            addStyle(SpanStyle(color = color), i, i + k.length)
            from = i + k.length
        }
    }
}

/**
 * 手机搜索（设计稿 S07 手机三屏）。背后是氛围底：首页没有封面，铺品牌色网格；有结果后换成第一条结果的封面。
 * 搜索框始终是同一个输入框，首页是 64 dp 的大玻璃框，进入联想与结果后缩成 52 dp，前面多一个玻璃返回钮。
 */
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
    val keywords = history.map { it.keyword }
    val mode = when {
        ui.keyword != null && ui.keyword == ui.query.trim() || ui.keyword != null && ui.query.isBlank() -> SearchMode.Results
        ui.query.isNotBlank() -> SearchMode.Suggest
        else -> SearchMode.Home
    }
    // 设计稿 S07：搜索首页是品牌色网格；出结果后氛围底换成第一条结果的封面（600 ms 交叉淡入）
    val ambient = when (mode) {
        SearchMode.Home -> null
        SearchMode.Suggest -> ui.suggest.firstOrNull()?.pic
        SearchMode.Results -> ui.merged.firstOrNull()?.pic
    }
    val home = mode == SearchMode.Home

    Box(Modifier.fillMaxSize()) {
        AmbientBackdrop(ambient, Modifier.fillMaxSize())
        CompositionLocalProvider(LocalOnAmbient provides true, LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                AnimatedVisibility(home) {
                    Text("搜索", style = LargeTitleStyle, maxLines = 1, modifier = Modifier.padding(start = Space.Page, end = Space.Page, top = 20.dp, bottom = 12.dp))
                }
                Row(
                    Modifier.fillMaxWidth().padding(start = if (home) 16.dp else 12.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AnimatedVisibility(back != null || ui.keyword != null) {
                        GlassIconButton(
                            Icons.AutoMirrored.Rounded.ArrowBack, "返回",
                            onClick = { if (ui.keyword != null && back == null) vm.clear() else back?.invoke() ?: vm.clear() },
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                    SearchField(
                        query = ui.query,
                        large = home,
                        bold = mode == SearchMode.Results,
                        onQuery = vm::onQuery,
                        onClear = vm::clear,
                        onSearch = {
                            vm.search()
                            focusManager.clearFocus()
                            keyboard?.hide()
                        },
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
                when (mode) {
                    SearchMode.Results -> Results(ui, vm, grouping, grid, dir.searchable.size, fast, open, onScope = { scopeSheet = true }, history = keywords)
                    SearchMode.Suggest -> Suggestions(ui, keywords, vm, open)
                    SearchMode.Home -> SearchHome(ui, keywords, dir.searchable.size, fast, vm, onScope = { scopeSheet = true })
                }
            }
        }
    }
    if (scopeSheet) ScopeSheet(vm, onDismiss = { scopeSheet = false })
}

/**
 * 玻璃搜索框（设计稿 `.searchbar.glass.b7-sbar`）：首页 64 dp、前面一个放大镜；联想与结果里缩成 52 dp。
 * 没有语音输入，所以不放设计稿里的麦克风。
 */
@Composable
private fun SearchField(
    query: String,
    large: Boolean,
    bold: Boolean,
    onQuery: (String) -> Unit,
    onClear: () -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    val height by animateDpAsState(if (large) 64.dp else 52.dp, label = "searchField")
    BasicTextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        textStyle = FieldTextStyle.copy(color = c.onSurface, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal),
        cursorBrush = SolidColor(c.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        modifier = modifier.height(height).glass(RoundedCornerShape(50)),
        decorationBox = { inner ->
            Row(Modifier.fillMaxSize().padding(start = 22.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (large) {
                    Icon(Icons.Rounded.Search, null, tint = c.onSurfaceVariant)
                    Spacer(Modifier.width(14.dp))
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text("片名、演员或导演", style = FieldTextStyle, color = c.onSurfaceVariant, maxLines = 1)
                    inner()
                }
                if (query.isNotEmpty()) {
                    IconButton(onClick = onClear) { Icon(Icons.Rounded.Close, "清空", tint = c.onSurfaceVariant) }
                }
            }
        },
    )
}

/**
 * 玻璃 Chip（设计稿 `.chip.v7.gl`）：36 dp 胶囊，选中换成 secondaryContainer 实心。
 * [onLongClick] 给最近搜索用（长按出现删除叉），[trailing] 是那个叉。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GlassChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(50)
    Row(
        modifier.height(36.dp).tvFocus(shape)
            .then(if (selected) Modifier.clip(shape).background(c.secondaryContainer) else Modifier.glass(shape))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = if (icon != null) 12.dp else 16.dp, end = if (trailing != null) 10.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides if (selected) c.onSecondaryContainer else c.onSurface) {
            if (icon != null) {
                Icon(icon, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(label, style = ChipTextStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            trailing?.invoke()
        }
    }
}

/** 搜索首页（设计稿 S07 手机第一屏）：范围与快速模式、最近搜索玻璃 Chip、热搜玻璃面板。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchHome(ui: SearchUiState, history: List<String>, scopeCount: Int, fast: Boolean, vm: SearchViewModel, onScope: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    val stage = rememberStage(ready = ui.hot.isNotEmpty(), whole = { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 })
    LazyColumn(Modifier.fillMaxSize(), listState, contentPadding = PaddingValues(bottom = 32.dp + LocalBottomBarInset.current)) {
        item(key = "scope") {
            // 设计稿 S07 标注 1：参与站点数（点开调范围）与快速模式
            Row(Modifier.padding(start = Space.Page, end = 16.dp, top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassChip("$scopeCount 个站点参与", onClick = onScope, icon = Icons.Rounded.Tune)
                GlassChip("快速模式", onClick = { vm.setFast(!fast) }, icon = Icons.Rounded.Bolt, selected = fast)
            }
        }
        if (history.isNotEmpty()) {
            item(key = "history-title") {
                SectionTitle("最近搜索", modifier = Modifier.padding(top = 6.dp), trailing = {
                    IconButton(onClick = { vm.clearHistory() }, modifier = Modifier.tvFocus(CircleShape)) {
                        Icon(Icons.Rounded.DeleteSweep, "清空最近搜索", tint = c.onSurfaceVariant)
                    }
                })
            }
            item(key = "history") {
                FlowRow(Modifier.padding(horizontal = Space.Page), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    history.take(20).forEach { k ->
                        key(k) {
                            var confirm by remember { mutableStateOf(false) }
                            GlassChip(
                                k, onClick = { vm.search(k) }, onLongClick = { confirm = true },
                                trailing = if (confirm) {
                                    {
                                        Spacer(Modifier.width(6.dp))
                                        Icon(Icons.Rounded.Close, "删除", Modifier.size(18.dp).clip(CircleShape).combinedClickable(onClick = { vm.removeHistory(k) }))
                                    }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                }
            }
        }
        if (ui.hot.isNotEmpty() && stage.intValue >= 2) {
            // 二十来行，每帧多放几行
            val rows = (stage.intValue - 1L) * 5
            item(key = "hot") { HotPanel(if (rows < ui.hot.size) ui.hot.take(rows.toInt()) else ui.hot, ui.hotSource, onWord = { vm.search(it) }, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 28.dp)) }
        }
        if (history.isEmpty() && ui.hot.isEmpty()) {
            item(key = "empty") {
                Box(Modifier.fillMaxWidth().height(420.dp)) {
                    EmptyState(Icons.Rounded.Search, "搜一部想看的", "一次输入，同时问 $scopeCount 个站点。结果按站点返回的先后陆续出现。", shape = MaterialShapes.Sunny)
                }
            }
        }
    }
}

/**
 * 热搜（设计稿 S07 标注 3）：一整块 32 dp 圆角玻璃，前三名 26 sp 主色大号排名 + 上升箭头，其余收成 50 dp 一行。
 * 热搜只给词、不给封面，所以前三名不带设计稿里的小海报。
 */
@Composable
private fun HotPanel(hot: List<String>, source: String, onWord: (String) -> Unit, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().glass(RoundedCornerShape(32.dp)).padding(start = 12.dp, end = 12.dp, top = 20.dp, bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("热搜", style = SectionTitleStyle, modifier = Modifier.weight(1f))
            if (source.isNotBlank()) Text(source, style = CaptionStyle, color = c.onSurfaceVariant, maxLines = 1)
        }
        hot.forEachIndexed { i, word ->
            val top = i < 3
            val shape = RoundedCornerShape(20.dp)
            Row(
                Modifier.fillMaxWidth().heightIn(min = if (top) 60.dp else 50.dp).tvFocus(shape, 1.02f).clip(shape)
                    .clickable { onWord(word) }.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    "${i + 1}",
                    style = TextStyle(fontFamily = AppSansFont, fontWeight = FontWeight.ExtraBold, fontSize = if (top) 26.sp else 18.sp, lineHeight = if (top) 28.sp else 20.sp),
                    color = if (top) c.primary else c.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(min = 26.dp),
                )
                Text(
                    word, style = TextStyle(fontFamily = AppSansFont, fontSize = 16.sp, lineHeight = 22.sp),
                    fontWeight = if (top) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                if (top) Icon(Icons.AutoMirrored.Rounded.TrendingUp, null, Modifier.size(20.dp), tint = c.primary)
            }
        }
    }
}

/** 打字中：本地联想（玻璃分组）+ 快速搜索结果（小号玻璃卡）+「搜索全部」。 */
@Composable
private fun Suggestions(ui: SearchUiState, history: List<String>, vm: SearchViewModel, open: (NavKey) -> Unit) {
    val c = MaterialTheme.colorScheme
    val q = ui.query.trim()
    val local = (history + ui.hot).distinct().filter { it.contains(q, ignoreCase = true) && it != q }.take(4)
    // 一站的结果一到就是好几张卡，一帧放一张
    val shown = rememberStagedCount(ui.suggest.size, step = 1)
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 32.dp + LocalBottomBarInset.current),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (local.isNotEmpty()) {
            item(key = "local") {
                GlassPanel {
                    local.forEachIndexed { i, word ->
                        if (i > 0) PanelDivider()
                        val shape = RoundedCornerShape(20.dp)
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp).tvFocus(shape, 1.02f).clickable { vm.search(word) }
                                .padding(start = 20.dp, end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(if (word in history) Icons.Rounded.History else Icons.Rounded.Search, null, tint = c.onSurfaceVariant)
                            Spacer(Modifier.width(18.dp))
                            Text(highlight(word, q, c.primary), style = BodyStyle.copy(fontSize = 16.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            IconButton(onClick = { vm.onQuery(word) }) { Icon(Icons.Rounded.NorthWest, "填入", tint = c.onSurfaceVariant) }
                        }
                    }
                }
            }
        }
        item(key = "quick") {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bolt, null, tint = c.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (ui.suggesting) "快速搜索 ${ui.suggestSites} 个站点…" else "快速搜索 ${ui.suggestSites} 个站点，%.1f s".format(ui.suggestMs / 1000.0),
                    style = GroupLabelStyle, color = c.onSurfaceVariant, modifier = Modifier.weight(1f),
                )
                if (ui.suggesting) LoadingIndicator(Modifier.size(24.dp))
            }
        }
        items(ui.suggest.firstItems(shown), key = { it.key }, contentType = { "merged" }) { m -> MergedCard(m, q, open, compact = true) }
        item(key = "all") {
            Button(onClick = { vm.search() }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(52.dp).tvFocus(RoundedCornerShape(50))) {
                Icon(Icons.Rounded.Search, null); Spacer(Modifier.width(8.dp)); Text("搜索全部")
            }
        }
    }
}

@Composable
private fun ProgressCells(ui: SearchUiState) {
    val c = MaterialTheme.colorScheme
    FlowRow(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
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
 * 手机的流式进度（设计稿 `.stream-prog.b7-sp`）：一行 8 dp，每个站点一格平分宽度。
 * 有结果主色、没结果浅主色、失败错误色、还在等的是 16% 前景色。
 */
@Composable
private fun StreamProgress(ui: SearchUiState, modifier: Modifier = Modifier) {
    val cells = ui.cells
    if (cells.isEmpty()) return
    val c = MaterialTheme.colorScheme
    val empty = lerp(c.surfaceContainerHighest, c.primary, .4f)
    val waiting = c.onSurface.copy(alpha = .16f)
    Spacer(
        modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).drawBehind {
            val step = size.width / cells.size
            val cellSize = Size((step - 2.dp.toPx()).coerceAtLeast(1f), size.height)
            cells.forEachIndexed { i, cell ->
                val color = when (cell.state) {
                    CellState.Found -> c.primary
                    CellState.Empty -> empty
                    CellState.Failed -> c.error
                    CellState.Waiting -> waiting
                }
                drawRect(color, Offset(i * step, 0f), cellSize)
            }
        },
    )
}

/**
 * 左栏站点分组（设计稿 S07 + 第 3 章「中等 / 展开：左按站点分组，右结果网格」），放在一块玻璃面板上。
 * 点站点即切到「按站点」并只看这一站；「全部」回到所有结果。
 */
@Composable
private fun SiteRail(ui: SearchUiState, vm: SearchViewModel, modifier: Modifier = Modifier) {
    Column(modifier.glass(PanelShape)) {
        Text("站点", style = SectionTitleStyle.copy(fontSize = 17.sp, lineHeight = 24.sp), modifier = Modifier.padding(start = 18.dp, top = 16.dp, bottom = 8.dp))
        LazyColumn(Modifier.fillMaxHeight(), contentPadding = PaddingValues(bottom = 10.dp)) {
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

@Composable
private fun SiteRailRow(
    name: String,
    trail: String,
    cell: SiteCell?,
    selected: Boolean,
    failed: Boolean,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Surface(
        onClick = onClick, shape = shape,
        color = if (selected) c.secondaryContainer else Color.Transparent,
        contentColor = if (selected) c.onSecondaryContainer else c.onSurface,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 1.dp).tvFocus(shape, 1.02f),
    ) {
        Row(Modifier.heightIn(min = 44.dp).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (cell == null) Icon(Icons.Rounded.Dns, null, Modifier.size(24.dp), tint = c.onSurfaceVariant)
            else SiteAvatar(cell.site.name, cell.site.key, 24.dp)
            Spacer(Modifier.width(10.dp))
            Text(name, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(
                trail, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                color = if (failed) c.error else c.onSurfaceVariant,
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
            SiteRail(ui, vm, Modifier.width(232.dp).fillMaxHeight().padding(start = 12.dp, top = 8.dp, bottom = 12.dp))
            ResultsBody(ui, vm, grouping, grid, scopeCount, fast, open, onScope, history, Modifier.weight(1f), showSiteTabs = false)
        }
    } else {
        ResultsBody(ui, vm, grouping, grid, scopeCount, fast, open, onScope, history)
    }
}

private val HitListStyle = CardStyle("list", 16f / 9f)

/**
 * 结果主体（设计稿 S07 手机第二、三屏）：统计大字 + 流式进度、按影片 / 按站点连接按钮组、站点玻璃 Chip、
 * 结果网格或玻璃卡片列表；还在等的站点数浮在底部的厚玻璃条上，失败的站点收在列表末尾的玻璃面板里。
 */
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
    /** 宽屏时站点分组在左栏，顶部站点 Chip 不再重复显示。 */
    showSiteTabs: Boolean = true,
) {
    val c = MaterialTheme.colorScheme
    val withResults = ui.cells.count { it.state == CellState.Found }
    Column(modifier.fillMaxSize()) {
        // 设计稿 S07 标注 4：「已搜 23 / 41 个站点」大字，下面一行说明，右侧加载指示或完成勾
        Column(Modifier.fillMaxWidth().padding(start = Space.Page, end = Space.Page, top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (ui.running) "已搜 ${ui.done} / ${ui.cells.size} 个站点" else "搜索完成", style = StatStyle)
                    Text(
                        if (ui.running) "找到 ${ui.merged.size} 部，结果到一批插一批"
                        else "$withResults 个站点有结果" + if (ui.failed.isNotEmpty()) "，${ui.failed.size} 个失败" else "",
                        style = BodyStyle.copy(fontSize = 14.sp, lineHeight = 20.sp), color = c.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                if (ui.running) LoadingIndicator(Modifier.size(36.dp)) else Icon(Icons.Rounded.CheckCircle, null, Modifier.size(28.dp), tint = c.primary)
            }
            StreamProgress(ui)
        }
        // 设计稿 S07 标注 5：连接按钮组切换按影片 / 按站点，右边玻璃圆钮切网格与列表
        Row(Modifier.fillMaxWidth().padding(start = Space.Page, end = 16.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            val colors = ToggleButtonDefaults.colors(
                containerColor = c.surfaceContainerHighest.copy(alpha = .5f),
                contentColor = c.onSurface,
                checkedContainerColor = c.primary,
                checkedContentColor = c.onPrimary,
            )
            ToggleButton(
                checked = grouping == SearchGrouping.ByVod,
                onCheckedChange = { vm.setGrouping(SearchGrouping.ByVod) },
                shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                colors = colors,
                modifier = Modifier.height(44.dp).tvFocus(RoundedCornerShape(50)),
            ) {
                Icon(Icons.Rounded.Movie, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("按影片")
            }
            Spacer(Modifier.width(ButtonGroupDefaults.ConnectedSpaceBetween))
            ToggleButton(
                checked = grouping == SearchGrouping.BySite,
                onCheckedChange = { vm.setGrouping(SearchGrouping.BySite) },
                shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                colors = colors,
                modifier = Modifier.height(44.dp).tvFocus(RoundedCornerShape(50)),
            ) {
                Icon(Icons.Rounded.Dns, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("按站点")
            }
            Spacer(Modifier.weight(1f))
            GlassIconButton(if (grid) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView, if (grid) "列表" else "缩略图", onClick = { vm.setGrid(!grid) })
        }
        if (grouping == SearchGrouping.BySite && showSiteTabs) {
            val tabs = ui.cells.filter { it.state == CellState.Found }.sortedBy { it.order }
            if (tabs.isNotEmpty()) {
                // 设计稿 S07 标注 7：站点玻璃 Chip，带各站结果数
                LazyRow(
                    contentPadding = PaddingValues(horizontal = Space.Page),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 14.dp),
                ) {
                    item(key = "all") { GlassChip("全部 ${ui.hits.size}", onClick = { vm.selectSiteTab(null) }, selected = ui.siteTab == null) }
                    items(tabs, key = { it.site.key }) { t ->
                        GlassChip("${t.site.name} ${t.count}", onClick = { vm.selectSiteTab(t.site.key) }, selected = ui.siteTab == t.site.key)
                    }
                }
            }
        }
        val done = !ui.running
        if (done && ui.hits.isEmpty()) {
            NoResults(ui, history, scopeCount, fast, vm, open, onScope, Modifier.weight(1f))
            return
        }
        val waiting = ui.running && ui.waiting > 0
        val siteHits = remember(ui.hits, ui.siteTab) { if (ui.siteTab == null) ui.hits else ui.hits.filter { it.siteKey == ui.siteTab } }
        val gridState = rememberLazyGridState()
        val byVod = grouping == SearchGrouping.ByVod
        val total = if (byVod) ui.merged.size else siteHits.size
        val step = if (byVod && !grid) 1 else 3
        // 每站的片名几乎都是第一次出现，一张卡片要 4–5 ms，一帧放一行；列表里的合并卡更重，一帧一张
        val shown = rememberStagedCount(
            total = total,
            step = step,
            key = grouping to ui.siteTab,
            scrolled = { gridState.firstVisibleItemIndex > 0 },
        )
        val reveal = rememberReveal(gridState, whole = total == 0, step = step)
        Box(Modifier.weight(1f)) {
            LazyVerticalGrid(
                state = gridState,
                columns = if (grid) GridCells.Adaptive(96.dp) else GridCells.Adaptive(340.dp),
                contentPadding = PaddingValues(
                    start = if (grid) Space.Page else 12.dp, end = if (grid) Space.Page else 12.dp,
                    top = 16.dp, bottom = (if (waiting) 104.dp else 32.dp) + LocalBottomBarInset.current,
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(if (grid) 18.dp else 10.dp),
                modifier = Modifier.fillMaxSize(),
                cacheWindow = ListWindows.Grid,
            ) {
                if (byVod) {
                    itemsIndexed(ui.merged.firstItems(shown), key = { _, m -> m.key }, contentType = { _, _ -> if (grid) ListTypes.VodCard else "merged" }) { i, m ->
                        if (!reveal.shows(i) && !(grid && isOpenedPoster(m.card.vodId))) {
                            if (grid) VodCardPlaceholder(CardStyle.Default, subtitle = true) else Spacer(Modifier.fillMaxWidth().height(MergedCardHeight))
                        } else if (grid) {
                            VodCard(
                                m.card,
                                onClick = { openHit(open, m.primary) },
                                subtitle = if (m.hits.size > 1) "${m.hits.size} 个站点" else m.primary.siteName,
                                style = CardStyle.Default,
                            )
                        } else {
                            MergedCard(m, ui.keyword, open)
                        }
                    }
                } else {
                    itemsIndexed(siteHits.firstItems(shown), key = { _, h -> "${h.siteKey}#${h.item.vodId}" }, contentType = { _, _ -> if (grid) ListTypes.VodCard else "vodList" }) { i, h ->
                        val style = if (grid) CardStyle.Default else HitListStyle
                        if (reveal.shows(i) || isOpenedPoster(h.item.vodId)) {
                            VodCard(h.item, onClick = { openHit(open, h) }, style = style, subtitle = if (grid) h.siteName else null)
                        } else {
                            VodCardPlaceholder(style, subtitle = grid)
                        }
                    }
                }
                if (ui.failed.isNotEmpty() && done) item(span = { GridItemSpan(maxLineSpan) }) {
                    FailedSites(ui, vm)
                }
            }
            if (waiting) {
                // 设计稿 S07 第二屏底部：厚玻璃浮条，写明还在等几个站点、最慢的多久后放弃
                val slowest = ui.cells.filter { it.state == CellState.Waiting }.maxOfOrNull { (it.site.timeout ?: 15).coerceIn(5, 60) } ?: 15
                // 排在后面的站点、播放时停下来等的站点轮到得晚，按开始时间算会走到头，这时只写还剩几个
                val left = slowest - (System.currentTimeMillis() - ui.startedAt) / 1000
                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 20.dp)
                        .glass(RoundedCornerShape(24.dp), GlassLevel.Thick).padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    LoadingIndicator(Modifier.size(24.dp))
                    Text("还在等 ${ui.waiting} 个站点" + if (left > 0) "，最慢的会在 $left 秒后放弃" else "", style = NoteStyle, color = c.onSurfaceVariant)
                }
            }
        }
    }
}

/**
 * 搜索无结果（设计稿 S20「搜索无结果」）：160 dp 的主色容器九角曲奇托住图标，26 sp 标题；
 * 下面依次是「你是不是要找」玻璃行、两个去处（快速模式 / 范围、发现页），最后说明超时的站点并可只重试它们。
 */
@Composable
private fun NoResults(
    ui: SearchUiState,
    history: List<String>,
    scopeCount: Int,
    fast: Boolean,
    vm: SearchViewModel,
    open: (NavKey) -> Unit,
    onScope: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    val keyword = ui.keyword.orEmpty()
    // 设计稿 S20 的下一步：最接近的结果 → 其它搜索去处 → 只重试超时的站点
    val candidates = (history + ui.hot).distinct()
        .filter { it != keyword && it.isNotBlank() && (it.contains(keyword, true) || keyword.contains(it, true)) }
        .take(3)
    val desc = buildString {
        append("换个关键词或少写几个字；也可以检查搜索范围（$scopeCount 个站点）")
        if (fast) append("，或关掉快速模式再搜一次")
        append("。")
    }
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 32.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(140.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(c.primaryContainer),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.SearchOff, null, Modifier.size(56.dp), tint = c.onPrimaryContainer) }
            Spacer(Modifier.height(22.dp))
            Text(
                if (ui.cells.isNotEmpty()) "${ui.cells.size} 个站点都没有找到" else "没找到「$keyword」",
                style = EmptyTitleStyle, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(desc, style = BodyStyle, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(28.dp))
        if (candidates.isNotEmpty()) {
            Text("你是不是要找", style = GroupLabelStyle, color = c.primary, modifier = Modifier.padding(start = 8.dp, bottom = 10.dp))
            candidates.forEach { word ->
                val shape = RoundedCornerShape(24.dp)
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 10.dp).tvFocus(shape, 1.02f).glass(shape).clickable { vm.search(word) }
                        .heightIn(min = 64.dp).padding(start = 12.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Box(
                        Modifier.size(44.dp).clip(MaterialShapes.Cookie4Sided.toShape()).background(c.surfaceContainerHighest.copy(alpha = .6f)),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Search, null, tint = c.onSurfaceVariant) }
                    Text(
                        word, style = TextStyle(fontFamily = FilmTitleFont, fontWeight = FontWeight.Black, fontSize = 20.sp, lineHeight = 26.sp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = c.onSurfaceVariant)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = { if (fast) { vm.setFast(false); vm.search(keyword) } else onScope() },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).tvFocus(RoundedCornerShape(50)),
            ) {
                Icon(if (fast) Icons.Rounded.Bolt else Icons.Rounded.Tune, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (fast) "关掉快速模式再搜" else "调整搜索范围", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            FilledTonalButton(
                onClick = { open(DiscoverRoute(keyword)) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).tvFocus(RoundedCornerShape(50)),
            ) {
                Icon(Icons.Rounded.TravelExplore, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("去发现页找找", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val retry: Pair<String, () -> Unit>? = when {
            ui.timeouts.isNotEmpty() -> "${ui.timeouts.size} 个站点超时没有返回" to vm::retryTimeouts
            ui.failed.isNotEmpty() -> "${ui.failed.size} 个站点没有返回" to vm::retryAll
            else -> null
        }
        if (retry != null) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Schedule, null, Modifier.size(18.dp), tint = c.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Text(retry.first, style = NoteStyle, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
                TextButton(onClick = retry.second, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                    Text(if (ui.timeouts.isNotEmpty()) "只重试这 ${ui.timeouts.size} 个" else "重试这 ${ui.failed.size} 个")
                }
            }
        }
    }
}

/**
 * 合并后的一部片（设计稿 S07 标注 6 `.sr.glass.b7-sr`）：28 dp 圆角玻璃卡，84 dp 海报、片名命中处主色、
 * 「年份 · 类型」「最新：备注」，来源 Chip 按站点到达顺序排列，点 Chip 直接进那个站点的详情。
 * [compact] 是打字时快速搜索的小号卡（52 dp 海报）。
 */
@Composable
private fun MergedCard(m: MergedVod, keyword: String?, open: (NavKey) -> Unit, compact: Boolean = false) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(if (compact) 24.dp else 28.dp)
    Row(
        Modifier.fillMaxWidth().tvFocus(shape, 1.02f).glass(shape).clickable { openHit(open, m.primary) }
            .padding(start = if (compact) 12.dp else 14.dp, end = 16.dp, top = if (compact) 12.dp else 14.dp, bottom = if (compact) 12.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.width(if (compact) 52.dp else 84.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(if (compact) 12.dp else 16.dp))
                .background(c.surfaceContainerHighest.copy(alpha = .55f)),
            contentAlignment = Alignment.Center,
        ) {
            if (m.pic != null) AsyncImage(m.pic, m.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(Icons.Rounded.Movie, null, tint = c.onSurfaceVariant)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                highlight(m.title, keyword, c.primary),
                style = TextStyle(fontFamily = AppSansFont, fontWeight = FontWeight.Bold, fontSize = if (compact) 16.sp else 18.sp, lineHeight = if (compact) 22.sp else 26.sp),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(m.year?.toString(), m.primary.item.typeName?.trim()?.takeIf(String::isNotEmpty)).joinToString(" · ")
            if (meta.isNotEmpty()) Text(meta, style = NoteStyle, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val latest = m.primary.item.vodRemarks?.takeIf(String::isNotBlank)?.let { "最新：$it" }
            if (latest != null) Text(latest, style = NoteStyle, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (m.pic == null) Text("站点没有提供封面", style = NoteStyle, color = c.outline, maxLines = 1)
            Row(Modifier.padding(top = if (compact) 4.dp else 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                m.hits.take(3).forEach { h -> SourceChip(h) { openHit(open, h) } }
                if (m.hits.size > 3) Text("+${m.hits.size - 3}", style = NoteStyle, color = c.onSurfaceVariant)
            }
        }
    }
}

/** 列表里一张 [MergedCard] 的高度（84 dp 宽的 2:3 海报加上下各 14 dp），还没轮到组合时照它占位。 */
private val MergedCardHeight = 154.dp

/**
 * 来源 Chip（设计稿 `.src-chip`）：28 dp，前面 20 dp 的主色站点首字，后面是这一站的更新进度。
 * 一张结果卡片上有三个，所以直接在一行里画底色，不套 Surface（多一层布局、内容色和触摸拦截）。
 */
@Composable
private fun SourceChip(h: SearchHit, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.minimumInteractiveComponentSize().clip(ChipShape).background(c.surfaceContainerHighest.copy(alpha = .55f))
            .clickable(onClick = onClick).height(28.dp).padding(start = 4.dp, end = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(20.dp).background(c.primary, BadgeShape), contentAlignment = Alignment.Center) {
            Text(h.siteName.trim().take(1), color = c.onPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(6.dp))
        Text(h.item.vodRemarks?.takeIf(String::isNotBlank)?.take(8) ?: h.siteName.take(4), style = SourceStyle, color = c.onSurface, maxLines = 1)
    }
}

private val ChipShape = RoundedCornerShape(50)
private val BadgeShape = RoundedCornerShape(7.dp)
private val SourceStyle = TextStyle(fontFamily = AppSansFont, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 16.sp)

/**
 * 没有返回的站点（设计稿 S07 标注 8 `.b7-fail`）：30 dp 圆角，错误容器混进玻璃色、62% 透明；
 * 标题行是错误色圆形图标 +「N 个站点没有返回」+「全部重试」，每个站点一行，可单独重试或从搜索中排除。
 */
@Composable
private fun FailedSites(ui: SearchUiState, vm: SearchViewModel) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(30.dp)
    Column(
        Modifier.fillMaxWidth().padding(top = 12.dp).clip(shape)
            .background(lerp(c.surfaceContainerHigh, c.errorContainer, .45f).copy(alpha = .62f))
            .padding(start = 18.dp, end = 12.dp, top = 14.dp, bottom = 8.dp),
    ) {
        Row(Modifier.padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(c.error), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Error, null, Modifier.size(20.dp), tint = c.onError)
            }
            Spacer(Modifier.width(12.dp))
            Text(
                "${ui.failed.size} 个站点没有返回",
                style = TextStyle(fontFamily = AppSansFont, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = vm::retryAll, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("全部重试") }
        }
        ui.failed.forEachIndexed { i, f ->
            if (i > 0) HorizontalDivider(Modifier.padding(start = 48.dp), color = c.outlineVariant.copy(alpha = .45f))
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(f.site.name, style = BodyStyle.copy(lineHeight = 20.sp), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(f.error ?: "失败", style = NoteStyle, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                FilledTonalButton(
                    onClick = { vm.retry(f.site.key) },
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    modifier = Modifier.height(34.dp).tvFocus(RoundedCornerShape(50)),
                ) { Text("重试") }
                TextButton(onClick = { vm.exclude(f.site.key) }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("排除") }
            }
        }
    }
}

/** 搜索范围（设计稿 S07）：厚玻璃底部面板，按站点勾选，一键「只搜当前站点」。 */
@Composable
private fun ScopeSheet(vm: SearchViewModel, onDismiss: () -> Unit) {
    val dir by vm.sites.collectAsState()
    val subs by vm.subscriptions.collectAsState(emptyList())
    val activeSub by vm.activeSubscription.collectAsState(null)
    val candidates = dir.entries.filter { it.site.searchable != 0 && it.supported && it.site.hide != 1 }
    val kinds = remember(candidates) { candidates.groupBy { it.kind } }
    var enabled by remember(dir.configKey) { mutableStateOf(candidates.filter { it.searchable }.map { it.key }.toSet()) }
    // 开面板那一帧还要新建窗口，站点行往后几帧再放；列表高度是定死的，面板不会跟着变高
    val listState = rememberLazyListState()
    val stage = rememberStage(whole = { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 })
    GlassBottomSheet(
        onDismissRequest = { vm.saveScope(enabled); onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = Space.Page, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("搜索范围", style = EmptyTitleStyle, modifier = Modifier.weight(1f))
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
        Text("${enabled.size} / ${candidates.size} 个站点参与聚合搜索", style = NoteStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = Space.Page, vertical = 4.dp))
        LazyColumn(Modifier.fillMaxHeight(0.7f), state = listState) {
            val rows = (stage.intValue - 1L) * 3
            items(candidates.firstItems(if (rows > OneSheet) Int.MAX_VALUE else rows.toInt()), key = { it.key }) { e ->
                Row(
                    Modifier.fillMaxWidth().clickable2 { enabled = if (e.key in enabled) enabled - e.key else enabled + e.key }
                        .heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 2.dp),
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

/** 搜索范围面板里一屏放得下的站点行数，铺到这里就不必再分帧。 */
private const val OneSheet = 14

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
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 4.dp)) {
        // 键盘与联想限制在可用的窄栏内，剩下的宽度全部留给结果；大屏电视上结果区会更宽。
        val keyboardWidth = (maxWidth * 0.25f).coerceIn(200.dp, 300.dp)
        val suggestWidth = (maxWidth * 0.21f).coerceIn(160.dp, 240.dp)
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.width(keyboardWidth).fillMaxHeight()) {
                RemoteKeyboard(
                    value = ui.query, onValueChange = vm::onQuery, onSubmit = { vm.search() },
                    snippets = emptyList(), submitLabel = "搜索", url = false,
                )
                Text(
                    "输入片名拼音首字母，如「长夜将尽」输入 CYJJ",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Spacer(Modifier.weight(1f))
                KeyHint("右", "选联想词或结果")
                KeyHint("返回", "删一个字母")
            }
            Spacer(Modifier.width(16.dp))
            LazyColumn(Modifier.width(suggestWidth).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
            Spacer(Modifier.width(16.dp))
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
                            columns = GridCells.Adaptive(120.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                            cacheWindow = ListWindows.Grid,
                        ) {
                            items(ui.merged, key = { it.key }, contentType = { ListTypes.VodCard }) { m ->
                                VodCard(
                                    m.card,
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
