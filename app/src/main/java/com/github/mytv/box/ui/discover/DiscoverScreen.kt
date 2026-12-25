package com.github.mytv.box.ui.discover

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items as rowItems
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import coil3.compose.AsyncImage
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.ColorSource
import com.github.mytv.box.data.DiscoverProvider
import com.github.mytv.box.data.DiscoverSections
import com.github.mytv.box.ui.components.GlassBottomSheet
import com.github.mytv.box.ui.components.ListTypes
import com.github.mytv.box.ui.components.ListWindows
import com.github.mytv.box.ui.components.MessageBox
import com.github.mytv.box.ui.components.WarmTexts
import com.github.mytv.box.ui.components.rememberShelfState
import com.github.mytv.box.ui.library.LibrarySettingsRoute
import com.github.mytv.box.ui.navigation.CatalogDetailRoute
import com.github.mytv.box.ui.navigation.SearchQueryRoute
import com.github.mytv.box.ui.navigation.SettingsRoute
import com.github.mytv.box.ui.theme.CoverColor
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.SectionTitleStyle
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.vod.CornerBadge
import com.github.mytv.box.ui.vod.openable
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.vod.catalog.CatalogGenreCard
import com.github.mytv.box.vod.catalog.CatalogItem
import com.github.mytv.box.vod.catalog.CatalogLayout
import com.github.mytv.box.vod.catalog.CatalogSection
import com.github.mytv.box.vod.catalog.airDateLabel
import com.github.mytv.box.vod.catalog.snapshotAgeLabel
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 发现（S24）：独立的元数据目录，不依赖当前站点。手机是 Hero + 横向内容架；电视是背景跟随精选、
 * 下方可聚焦内容架。目录里的条目只负责种草，点「在已有源中查找」才进入 S07 聚合搜索。
 */
@Composable
fun DiscoverScreen(container: AppContainer, open: (NavKey) -> Unit, back: () -> Unit, initialQuery: String? = null) {
    val context = LocalContext.current
    val vm: DiscoverViewModel = viewModel { DiscoverViewModel(container, context) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    // 从搜索无结果的「去发现页找找」进来：直接打开目录搜索并搜这个词
    LaunchedEffect(initialQuery) {
        if (!initialQuery.isNullOrBlank() && !ui.search.open) {
            vm.openSearch()
            vm.setSearchQuery(initialQuery)
            vm.runSearch()
        }
    }
    val tv = LocalIsTv.current
    var editor by rememberSaveable { mutableStateOf(false) }
    var detail by remember { mutableStateOf<CatalogItem?>(null) }
    var genre by remember { mutableStateOf<CatalogGenreCard?>(null) }
    var listSection by remember { mutableStateOf<CatalogSection?>(null) }
    var calendar by remember { mutableStateOf<CatalogSection?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val showCatalogDetail: (CatalogItem) -> Unit = { item ->
        if (tv) open(CatalogDetailRoute(item)) else detail = item
    }

    val searchInSources: (CatalogItem) -> Unit = remember(container, open) {
        { item ->
            if (container.vod.searchableSites().isEmpty()) {
                scope.launch { snackbar.showSnackbar("还没有可搜索的站点，先在源中心添加配置") }
            } else {
                open(SearchQueryRoute(item.title))
            }
        }
    }

    // 主题色跟随当前精选（停留 300ms 再算，快速轮换时不闪）
    val colorSource by remember { container.settings.settings.map { it.colorSource }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(ColorSource.Cover)
    var heroPoster by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(heroPoster, colorSource) {
        val poster = heroPoster
        if (colorSource != ColorSource.Cover || poster.isNullOrBlank()) return@LaunchedEffect
        delay(300)
        CoverColor.load(context, poster)?.let(container.settings::setCoverSeed)
    }

    Box(Modifier.fillMaxSize()) {
        when {
            !ui.prefs.enabled -> DiscoverDisabled(onSettings = { open(SettingsRoute("sources")) })
            tv -> TvDiscover(
                ui = ui, vm = vm, onBack = back, onSearch = vm::openSearch, onEdit = { editor = true },
                onDetail = showCatalogDetail, onSearchItem = searchInSources,
                onGenre = { genre = it }, onMore = { listSection = it }, onHero = { heroPoster = it.poster; vm.loadHeroIntro(it) },
                onCalendar = { calendar = it },
                onTmdbKey = { open(LibrarySettingsRoute) },
            )
            else -> PhoneDiscover(
                ui = ui, vm = vm, onBack = back, onSearch = vm::openSearch, onEdit = { editor = true },
                onDetail = showCatalogDetail, onSearchItem = searchInSources,
                onGenre = { genre = it }, onMore = { listSection = it }, onHero = { heroPoster = it.poster; vm.loadHeroIntro(it) },
                onCalendar = { calendar = it },
                onTmdbKey = { open(LibrarySettingsRoute) },
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp))
    }

    if (editor) {
        DiscoverEditorSheet(ui = ui, vm = vm, onDismiss = { editor = false })
    }
    detail?.let { item ->
        CatalogDetailSheet(
            item = item,
            onDismiss = { detail = null },
            onSearch = { searchInSources(item); detail = null },
        )
    }
    genre?.let { card ->
        GenreSheet(
            card = card, onDismiss = { genre = null },
            onDetail = { genre = null; showCatalogDetail(it) }, onSearchItem = searchInSources,
        )
    }
    listSection?.let { section ->
        CatalogListSheet(
            section = section, onDismiss = { listSection = null },
            onDetail = { listSection = null; showCatalogDetail(it) },
            onGenre = { listSection = null; genre = it },
        )
    }
    calendar?.let { section ->
        AiringCalendarSheet(
            section = section, onDismiss = { calendar = null },
            onDetail = { calendar = null; showCatalogDetail(it) },
        )
    }
    if (ui.search.open) {
        CatalogSearchSheet(
            state = ui.search, vm = vm,
            onDismiss = vm::closeSearch,
            onOpenItem = { vm.closeSearch(); showCatalogDetail(it) },
        )
    }
}

// ---------------------------------------------------------------------------------------------
// 手机
// ---------------------------------------------------------------------------------------------

@Composable
private fun PhoneDiscover(
    ui: DiscoverUiState,
    vm: DiscoverViewModel,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onEdit: () -> Unit,
    onDetail: (CatalogItem) -> Unit,
    onSearchItem: (CatalogItem) -> Unit,
    onGenre: (CatalogGenreCard) -> Unit,
    onMore: (CatalogSection) -> Unit,
    onHero: (CatalogItem) -> Unit,
    onCalendar: (CatalogSection) -> Unit,
    onTmdbKey: () -> Unit,
) {
    val sections = ui.snapshot?.sections.orEmpty().associateBy { it.id }
    val order = ui.prefs.layout.visibleOrder
    val featured = sections["featured"]?.takeIf { it.hasContent }
    val listState = rememberLazyListState()
    val scrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 24 }
    }
    val age = ui.snapshot?.savedAt?.let { snapshotAgeLabel(it) }

    Box(Modifier.fillMaxSize()) {
        when {
            ui.loading && ui.snapshot == null -> DiscoverLoading()
            ui.snapshot == null || sections.values.none { it.hasContent } -> DiscoverEmpty(
                error = ui.error,
                onRetry = vm::refresh,
                onSettings = { onEdit() },
                onTmdb = { onTmdbKey() },
            )
            else -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 28.dp),
                cacheWindow = ListWindows.shelves(tv = false),
            ) {
                if (featured != null && featured.items.isNotEmpty()) {
                    item("hero", ListTypes.Hero) {
                        PhoneHero(
                            featured, intro = ui.heroIntro, onDetail = onDetail, onSearchItem = onSearchItem, onHero = onHero,
                            active = { listState.firstVisibleItemIndex == 0 && !listState.isScrollInProgress },
                        )
                    }
                }
                order.filterNot { it == "featured" }.forEach { id ->
                    val section = sections[id] ?: return@forEach
                    // 本周播出没有内容也保留整行：显示「本周没有追更 / 这一周没有日期」的空态（S24）。
                    if (!section.hasContent && section.layout != CatalogLayout.Airing) return@forEach
                    item(id, section.layout) {
                        when (section.layout) {
                            CatalogLayout.Airing -> AiringRow(section, tv = false, onDetail = onDetail, onCalendar = { onCalendar(section) })
                            CatalogLayout.Genre -> GenreRow(section, tv = false, onGenre = onGenre, onMore = { onMore(section) })
                            CatalogLayout.Landscape -> LandscapeRow(section, tv = false, onDetail = onDetail, onMore = { onMore(section) })
                            else -> PosterRow(section, tv = false, onDetail = onDetail, onMore = { onMore(section) })
                        }
                    }
                }
                item("footer") {
                    DiscoverFooter(
                        showTmdb = ui.prefs.providerEnabled(DiscoverProvider.Tmdb),
                        onEdit = onEdit,
                    )
                }
            }
        }

        DiscoverTopBar(
            title = "发现", onBack = onBack, onSearch = onSearch, onEdit = onEdit,
            solid = scrolled || featured == null, onImage = !scrolled && featured != null,
        )
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 52.dp)) {
            if (age != null && !ui.refreshing) {
                AgeBanner(age, onRefresh = vm::refresh)
            }
            if (ui.error != null) {
                ErrorBanner(ui.error, onRetry = vm::refresh, onDismiss = vm::dismissError)
            }
        }
        if (ui.refreshing && ui.snapshot != null) {
            CircularProgressIndicator(Modifier.align(Alignment.TopCenter).padding(top = 108.dp).size(22.dp), strokeWidth = 2.dp)
        }
    }
}

@Composable
private fun PhoneHero(
    section: CatalogSection,
    intro: String?,
    onDetail: (CatalogItem) -> Unit,
    onSearchItem: (CatalogItem) -> Unit,
    onHero: (CatalogItem) -> Unit,
    active: () -> Boolean,
) {
    val items = section.items
    val pager = rememberPagerState(pageCount = { items.size })
    val scope = rememberCoroutineScope()
    val current = items.getOrNull(pager.currentPage) ?: items.first()
    val isActive by rememberUpdatedState(active)

    LaunchedEffect(pager.currentPage) {
        items.getOrNull(pager.currentPage)?.let(onHero)
    }
    LaunchedEffect(items.size) {
        if (items.size <= 1) return@LaunchedEffect
        while (true) {
            delay(6_000)
            // 滚出屏幕、列表正在滚动时不轮换
            if (isActive() && !pager.isScrollInProgress) pager.animateScrollToPage((pager.currentPage + 1) % items.size)
        }
    }

    Box(Modifier.fillMaxWidth().height(494.dp)) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
            val item = items[page]
            Box(Modifier.fillMaxSize()) {
                AsyncImage(
                    model = item.backdrop ?: item.poster, contentDescription = item.title,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            .38f to Color.Black.copy(alpha = .22f),
                            .72f to Color.Black.copy(alpha = .62f),
                            1f to MaterialTheme.colorScheme.surface,
                        ),
                    ),
                )
            }
        }
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HeroKicker(section.subtitle ?: "本周精选")
            Text(
                current.title, style = MaterialTheme.typography.displaySmall,
                color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            HeroMeta(current)
            (current.overview ?: intro)?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it, style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = .82f), maxLines = 3, overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = { onDetail(current) }) {
                    Icon(Icons.Rounded.Info, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("查看详情")
                }
                OutlinedButton(
                    onClick = { onSearchItem(current) },
                    border = BorderStroke(1.dp, Color.White.copy(alpha = .55f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                ) {
                    Icon(Icons.Rounded.Search, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("在已有源中查找")
                }
            }
            HeroDots(items.size, pager.currentPage) { scope.launch { pager.animateScrollToPage(it) } }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 电视
// ---------------------------------------------------------------------------------------------

@Composable
private fun TvDiscover(
    ui: DiscoverUiState,
    vm: DiscoverViewModel,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onEdit: () -> Unit,
    onDetail: (CatalogItem) -> Unit,
    onSearchItem: (CatalogItem) -> Unit,
    onGenre: (CatalogGenreCard) -> Unit,
    onMore: (CatalogSection) -> Unit,
    onHero: (CatalogItem) -> Unit,
    onCalendar: (CatalogSection) -> Unit,
    onTmdbKey: () -> Unit,
) {
    val sections = ui.snapshot?.sections.orEmpty().associateBy { it.id }
    val order = ui.prefs.layout.visibleOrder
    val featured = sections["featured"]?.takeIf { it.hasContent }
    val heroItems = featured?.items.orEmpty()
    var heroPage by remember { mutableStateOf(0) }
    val hero = heroItems.getOrNull(heroPage) ?: heroItems.firstOrNull()
    LaunchedEffect(hero?.id) { hero?.let(onHero) }

    Box(Modifier.fillMaxSize()) {
        if (hero != null) {
            AsyncImage(
                model = hero.backdrop ?: hero.poster, contentDescription = hero.title,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(
                        0f to MaterialTheme.colorScheme.surface.copy(alpha = .96f),
                        .42f to MaterialTheme.colorScheme.surface.copy(alpha = .62f),
                        .78f to Color.Transparent,
                    ),
                ),
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        .55f to MaterialTheme.colorScheme.surface.copy(alpha = .55f),
                        1f to MaterialTheme.colorScheme.surface,
                    ),
                ),
            )
        }

        if (ui.loading && ui.snapshot == null) {
            DiscoverLoading()
        } else if (ui.snapshot == null || sections.values.none { it.hasContent }) {
            DiscoverEmpty(ui.error, onRetry = vm::refresh, onSettings = onEdit, onTmdb = onTmdbKey)
        } else {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 88.dp, end = 36.dp, top = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Explore, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("发现", style = MaterialTheme.typography.titleMedium)
                }

                if (hero != null) {
                    Column(
                        Modifier.width(480.dp).padding(start = 88.dp, top = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HeroKicker(featured?.subtitle ?: "今日精选")
                        Text(
                            hero.title, style = MaterialTheme.typography.displaySmall,
                            color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        HeroMeta(hero)
                        (hero.overview ?: ui.heroIntro)?.takeIf { it.isNotBlank() }?.let {
                            Text(
                                it, style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = .8f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Button(
                                onClick = { onDetail(hero) },
                                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                            ) {
                                Icon(Icons.Rounded.Info, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("查看详情")
                            }
                            OutlinedButton(
                                onClick = { onSearchItem(hero) },
                                border = BorderStroke(1.dp, Color.White.copy(alpha = .55f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                            ) {
                                Icon(Icons.Rounded.Search, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("在已有源中查找")
                            }
                        }
                        TvHeroDots(heroItems.size, heroPage) { heroPage = it }
                    }
                }

                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(start = 88.dp, end = 40.dp, top = 18.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    cacheWindow = ListWindows.shelves(tv = true),
                ) {
                    order.filterNot { it == "featured" }.forEach { id ->
                        val section = sections[id] ?: return@forEach
                        // 本周播出没有内容也保留整行：显示「本周没有追更 / 这一周没有日期」的空态（S24）。
                    if (!section.hasContent && section.layout != CatalogLayout.Airing) return@forEach
                        item(id, section.layout) {
                            when (section.layout) {
                                CatalogLayout.Airing -> AiringRow(section, tv = true, onDetail = onDetail, onCalendar = { onCalendar(section) })
                                CatalogLayout.Genre -> GenreRow(section, tv = true, onGenre = onGenre, onMore = { onMore(section) })
                                CatalogLayout.Landscape -> LandscapeRow(section, tv = true, onDetail = onDetail, onMore = { onMore(section) })
                                else -> PosterRow(section, tv = true, onDetail = onDetail, onMore = { onMore(section) })
                            }
                        }
                    }
                    item("footer") {
                        DiscoverFooter(ui.prefs.providerEnabled(DiscoverProvider.Tmdb), onEdit = onEdit)
                    }
                }
            }
        }

        Column(Modifier.fillMaxWidth().padding(start = 88.dp, top = 58.dp, end = 40.dp)) {
            ui.snapshot?.savedAt?.let { snapshotAgeLabel(it) }?.takeIf { !ui.refreshing }?.let { AgeBanner(it, vm::refresh) }
            ui.error?.let { ErrorBanner(it, onRetry = vm::refresh, onDismiss = vm::dismissError) }
        }
    }
}

@Composable
private fun TvHeroDots(count: Int, selected: Int, onSelect: (Int) -> Unit) {
    if (count <= 1) return
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { index ->
            val shape = CircleShape
            Surface(
                onClick = { onSelect(index) },
                shape = shape,
                color = if (index == selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = .38f),
                modifier = Modifier.size(28.dp).tvFocus(shape, 1.15f),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(if (index == selected) 9.dp else 6.dp)
                            .clip(CircleShape)
                            .background(if (index == selected) MaterialTheme.colorScheme.onPrimary else Color.White),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 内容行
// ---------------------------------------------------------------------------------------------

@Composable
internal fun AiringRow(section: CatalogSection, tv: Boolean, onDetail: (CatalogItem) -> Unit, onCalendar: () -> Unit) {
    val pad = rowPadding(tv)
    Column {
        CatalogRowHead(section.title, "播出日历", onCalendar, tv)
        if (section.items.isEmpty()) {
            Text(
                "本周没有追更",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = pad, vertical = 6.dp),
            )
            section.error?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .7f),
                    modifier = Modifier.padding(horizontal = pad),
                )
            }
        } else {
            LazyRow(
                state = rememberShelfState((if (tv) 178.dp else 100.dp) + rowGap(tv), tv),
                horizontalArrangement = Arrangement.spacedBy(rowGap(tv)),
                contentPadding = PaddingValues(horizontal = pad),
            ) {
                rowItems(section.items, key = { it.id }, contentType = { ListTypes.PosterCard }) { item ->
                    AiringCard(item, tv = tv, onClick = { onDetail(item) })
                }
            }
        }
    }
}

private val CatalogCardShape = RoundedCornerShape(14.dp)
private val AiringBadgeShape = RoundedCornerShape(topStart = 10.dp)
private val ScoreBadgeShape = RoundedCornerShape(bottomStart = 8.dp)

@Composable
private fun AiringCard(item: CatalogItem, tv: Boolean, onClick: () -> Unit) {
    val shape = CatalogCardShape
    val width = if (tv) 178.dp else 100.dp
    Column(Modifier.width(width).tvFocus(shape).openable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(if (tv) 16f / 9f else 2f / 3f)
                .clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            AsyncImage(
                model = item.backdrop ?: item.poster, contentDescription = item.title,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
            CornerBadge(
                remember(item.airDate) { airDateLabel(item.airDate) } ?: "本周",
                MaterialTheme.colorScheme.primary.copy(alpha = .92f), MaterialTheme.colorScheme.onPrimary,
                AiringBadgeShape, Modifier.align(Alignment.TopStart),
            )
        }
        Text(
            item.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp),
        )
        Text(
            item.episodeLabel ?: item.metaLine,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun PosterRow(
    section: CatalogSection,
    tv: Boolean,
    onDetail: (CatalogItem) -> Unit,
    onMore: () -> Unit,
    title: String = section.title,
    action: String = "更多",
    tag: (@Composable () -> Unit)? = null,
) {
    WarmPosterTexts(section.items)
    Column {
        CatalogRowHead(title, action, onMore, tv, tag)
        LazyRow(
            state = rememberShelfState((if (tv) 138.dp else 108.dp) + rowGap(tv), tv),
            horizontalArrangement = Arrangement.spacedBy(rowGap(tv)),
            contentPadding = PaddingValues(horizontal = rowPadding(tv)),
        ) {
            rowItems(section.items, key = { it.id }, contentType = { ListTypes.PosterCard }) { item ->
                CatalogPosterCard(item, width = if (tv) 138.dp else 108.dp, onClick = { onDetail(item) })
            }
        }
    }
}

@Composable
internal fun LandscapeRow(
    section: CatalogSection,
    tv: Boolean,
    onDetail: (CatalogItem) -> Unit,
    onMore: () -> Unit,
    tag: (@Composable () -> Unit)? = null,
) {
    WarmPosterTexts(section.items)
    Column {
        CatalogRowHead(section.title, "更多", onMore, tv, tag)
        LazyRow(
            state = rememberShelfState((if (tv) 238.dp else 176.dp) + rowGap(tv), tv),
            horizontalArrangement = Arrangement.spacedBy(rowGap(tv)),
            contentPadding = PaddingValues(horizontal = rowPadding(tv)),
        ) {
            rowItems(section.items, key = { it.id }, contentType = { ListTypes.LandscapeCard }) { item ->
                CatalogLandscapeCard(item, width = if (tv) 238.dp else 176.dp, onClick = { onDetail(item) })
            }
        }
    }
}

@Composable
internal fun GenreRow(section: CatalogSection, tv: Boolean, onGenre: (CatalogGenreCard) -> Unit, onMore: () -> Unit) {
    Column {
        CatalogRowHead(section.title, "全部题材", onMore, tv)
        LazyRow(
            state = rememberShelfState(176.dp + rowGap(tv), tv),
            horizontalArrangement = Arrangement.spacedBy(rowGap(tv)),
            contentPadding = PaddingValues(horizontal = rowPadding(tv)),
        ) {
            rowItems(section.genres, key = { it.id }, contentType = { "genre" }) { card ->
                GenreCard(card, onClick = { onGenre(card) })
            }
        }
    }
}

/** 内容行左右留白：手机按 v0.7 页边距 24 dp；电视由外层列表统一缩进。 */
private fun rowPadding(tv: Boolean): Dp = if (tv) 0.dp else Space.Page

/** 卡片间距：v0.7 内容架 14 dp，电视 18 dp。 */
private fun rowGap(tv: Boolean): Dp = if (tv) 18.dp else 14.dp

/**
 * 内容行标题（设计稿 v0.7 `.row-head`）：手机是 21 sp 粗体分区标题、页边 24 dp，标题后可跟来源标签 [tag]
 * （`.row-from`），右侧「更多 ›」；电视保持原来的 titleLarge。
 */
@Composable
internal fun CatalogRowHead(title: String, action: String?, onAction: (() -> Unit)?, tv: Boolean, tag: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(
            start = if (tv) 20.dp else Space.Page, end = if (tv) 16.dp else 12.dp,
            top = if (tv) 10.dp else 22.dp, bottom = 8.dp,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                title, style = if (tv) MaterialTheme.typography.titleLarge else SectionTitleStyle,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            if (tag != null) {
                Spacer(Modifier.width(8.dp))
                tag()
            }
        }
        if (action != null && onAction != null) {
            TextButton(onClick = onAction, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                Text(action, style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp))
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp))
            }
        }
    }
}

/**
 * 行标题旁的来源标签（设计稿 S03 `.row-from`）：站点内容是头像 + 站点名、表面色底；
 * 目录内容（[catalog]）是第三色小字，写明评分与榜单来自哪里，不与站点内容混排。
 */
@Composable
internal fun RowSourceTag(text: String, catalog: Boolean, leading: (@Composable () -> Unit)? = null) {
    val c = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = if (catalog) c.tertiary.copy(alpha = .16f) else c.surfaceContainerHigh,
        contentColor = if (catalog) c.tertiary else c.onSurfaceVariant,
    ) {
        Row(
            Modifier.height(20.dp).padding(start = if (leading != null) 4.dp else 7.dp, end = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            leading?.invoke()
            Text(text, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp), fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

/** 竖版海报下面那行小字：评分来源、年份、类型。 */
private val CatalogItem.posterMeta: String get() = ratingSource?.let { "$it · $metaLine" } ?: metaLine

/** 目录卡片（[CatalogPosterCard]、[CatalogLandscapeCard]）上的文字先在后台排好，见 [WarmTexts]。 */
@Composable
internal fun WarmPosterTexts(items: List<CatalogItem>) {
    val type = MaterialTheme.typography
    WarmTexts(items) { item, add ->
        add(item.title, type.bodyMedium)
        add(item.posterMeta, type.bodySmall)
        add(item.scoreLabel, type.labelSmall)
    }
}

@Composable
internal fun CatalogPosterCard(item: CatalogItem, width: Dp, onClick: () -> Unit) {
    val shape = CatalogCardShape
    Column(Modifier.width(width).tvFocus(shape).openable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            AsyncImage(
                model = item.poster, contentDescription = item.title,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
            item.scoreLabel?.let { score ->
                CornerBadge(
                    score,
                    MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = .94f), MaterialTheme.colorScheme.onTertiaryContainer,
                    ScoreBadgeShape, Modifier.align(Alignment.TopEnd),
                )
            }
        }
        Text(
            item.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
        )
        Text(
            item.posterMeta,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 2.dp, end = 2.dp),
        )
    }
}

@Composable
internal fun CatalogLandscapeCard(item: CatalogItem, width: Dp, onClick: () -> Unit) {
    val shape = CatalogCardShape
    Column(Modifier.width(width).tvFocus(shape).openable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            AsyncImage(
                model = item.backdrop ?: item.poster, contentDescription = item.title,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
            item.scoreLabel?.let { score ->
                CornerBadge(
                    score,
                    MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = .94f), MaterialTheme.colorScheme.onTertiaryContainer,
                    ScoreBadgeShape, Modifier.align(Alignment.TopEnd),
                )
            }
        }
        Text(
            item.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp, start = 2.dp),
        )
        Text(
            item.metaLine, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            modifier = Modifier.padding(start = 2.dp),
        )
    }
}

@Composable
internal fun GenreCard(card: CatalogGenreCard, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.width(176.dp).height(86.dp).clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .tvFocus(shape).clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GenreFan(card.posters)
        Column {
            Text(card.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Text(
                card.countLabel, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun GenreFan(posters: List<String>) {
    val density = LocalDensity.current
    Box(Modifier.size(70.dp, 64.dp)) {
        posters.take(3).forEachIndexed { index, url ->
            AsyncImage(
                model = url, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(40.dp, 60.dp).align(Alignment.Center)
                    .graphicsLayer {
                        translationX = with(density) { (if (index == 0) (-10).dp else if (index == 1) 10.dp else 0.dp).toPx() }
                        translationY = with(density) { (if (index == 2) (-2).dp else 0.dp).toPx() }
                        rotationZ = if (index == 0) -10f else if (index == 1) 10f else 0f
                    }
                    .clip(RoundedCornerShape(7.dp)),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 顶栏与小部件
// ---------------------------------------------------------------------------------------------

@Composable
private fun DiscoverTopBar(
    title: String,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onEdit: () -> Unit,
    solid: Boolean,
    onImage: Boolean,
) {
    val tint = if (onImage) Color.White else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().statusBarsPadding()
            .background(
                if (solid) {
                    Brush.verticalGradient(listOf(MaterialTheme.colorScheme.surface.copy(alpha = .94f), MaterialTheme.colorScheme.surface.copy(alpha = .94f)))
                } else if (onImage) {
                    Brush.verticalGradient(listOf(Color.Black.copy(alpha = .38f), Color.Transparent))
                } else {
                    Brush.verticalGradient(listOf(MaterialTheme.colorScheme.surface.copy(alpha = .72f), Color.Transparent))
                },
            )
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = tint)
        }
        Text(title, style = MaterialTheme.typography.titleLarge, color = tint)
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onSearch) {
            Icon(Icons.Rounded.Search, "搜索目录", tint = tint)
        }
        IconButton(onClick = onEdit) {
            Icon(Icons.Rounded.Tune, "编辑发现页", tint = tint)
        }
    }
}

@Composable
internal fun HeroKicker(text: String) {
    Surface(color = Color.White.copy(alpha = .16f), contentColor = Color.White, shape = RoundedCornerShape(9.dp)) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(14.dp))
            Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun HeroMeta(item: CatalogItem) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val muted = Color.White.copy(alpha = .85f)
        item.year?.let { Text(it.toString(), color = muted, style = MaterialTheme.typography.bodyMedium) }
        if (item.year != null) Text("·", color = muted)
        Text(item.typeLabel, color = muted, style = MaterialTheme.typography.bodyMedium)
        if (item.genres.isNotEmpty()) {
            Text("·", color = muted)
            Text(item.genres.take(3).joinToString(" "), color = muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        }
        if (item.scoreLabel != null) {
            Text("·", color = muted)
            Text(
                "${item.ratingSource.orEmpty()} ${item.scoreLabel}".trim(),
                color = MaterialTheme.colorScheme.tertiary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun HeroDots(count: Int, selected: Int, onSelect: (Int) -> Unit) {
    if (count <= 1) return
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { index ->
            Box(Modifier.size(22.dp).clickable { onSelect(index) }, contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(if (index == selected) 8.dp else 6.dp)
                        .clip(CircleShape)
                        .background(if (index == selected) Color.White else Color.White.copy(alpha = .38f)),
                )
            }
        }
    }
}

@Composable
private fun AgeBanner(text: String, onRefresh: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Schedule, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onRefresh) { Text("刷新") }
        }
    }
}

@Composable
private fun ErrorBanner(text: String, onRetry: () -> Unit, onDismiss: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.WifiOff, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = onRetry) { Text("重试") }
            IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "关闭", Modifier.size(18.dp)) }
        }
    }
}

@Composable
private fun DiscoverLoading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator()
            Text("正在取目录…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DiscoverEmpty(error: String?, onRetry: () -> Unit, onSettings: () -> Unit, onTmdb: () -> Unit) {
    val needsKey = error?.contains("TMDB API Key", ignoreCase = true) == true
    MessageBox(
        Icons.Rounded.Explore, "发现页还取不到数据",
        error ?: "目录来源可能暂时不可用。已缓存的榜单仍会保留，稍后可以重试。",
        primary = "重试" to onRetry,
        secondary = (if (needsKey) "填 TMDB Key" else "编辑数据来源") to if (needsKey) onTmdb else onSettings,
    )
}

@Composable
private fun DiscoverDisabled(onSettings: () -> Unit) {
    MessageBox(
        Icons.Rounded.Explore, "发现页已关闭",
        "在「设置 › 源与配置 › 发现」里重新打开，首页与电视侧栏的入口会一起回来。",
        primary = "去设置" to onSettings,
    )
}

@Composable
internal fun DiscoverFooter(showTmdb: Boolean, onEdit: () -> Unit, editLabel: String = "编辑发现页") {
    Column(Modifier.fillMaxWidth().padding(horizontal = if (LocalIsTv.current) 20.dp else Space.Page, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HorizontalDivider(Modifier.padding(bottom = 8.dp))
        if (showTmdb) {
            Text(
                "This product uses the TMDB API but is not endorsed or certified by TMDB.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            "榜单与评分来自豆瓣；豆瓣没有公开 API，公开榜单可能随时失效。目录只取元数据，不提供播放地址。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onEdit) {
            Icon(Icons.Rounded.Tune, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(editLabel)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 详情 / 榜单 / 题材 / 搜索
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CatalogDetailSheet(item: CatalogItem, onDismiss: () -> Unit, onSearch: () -> Unit) {
    GlassBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 680.dp), contentPadding = PaddingValues(bottom = 28.dp)) {
            item {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                    AsyncImage(
                        model = item.backdrop ?: item.poster, contentDescription = item.title,
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(item.title, style = MaterialTheme.typography.headlineMedium)
                    item.originalTitle?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item.year?.let { Text(it.toString(), style = MaterialTheme.typography.bodyMedium) }
                        Text(item.typeLabel, style = MaterialTheme.typography.bodyMedium)
                        if (item.genres.isNotEmpty()) Text(item.genres.take(4).joinToString(" / "), style = MaterialTheme.typography.bodyMedium)
                        item.scoreLabel?.let {
                            Text(
                                "${item.ratingSource.orEmpty()} $it".trim(),
                                color = MaterialTheme.colorScheme.tertiary,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    item.overview?.let {
                        Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = onSearch) {
                            Icon(Icons.Rounded.Search, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("在已有源中查找")
                        }
                        OutlinedButton(onClick = onDismiss) { Text("关闭") }
                    }
                    Text(
                        "目录数据来自 ${if (item.provider == "douban") "豆瓣" else "TMDB"}；是否可播以站点返回的详情与播放地址为准。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GenreSheet(
    card: CatalogGenreCard,
    onDismiss: () -> Unit,
    onDetail: (CatalogItem) -> Unit,
    onSearchItem: (CatalogItem) -> Unit,
) {
    GlassBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(card.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                Text(card.countLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("按 TMDB 热门度排序；点条目查看详情，再回到自己的站点找片源。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            LazyVerticalGrid(
                columns = GridCells.Adaptive(112.dp),
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                gridItems(card.items, key = { it.id }) { item ->
                    CatalogPosterCard(item, width = 112.dp, onClick = { onDetail(item) })
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CatalogListSheet(
    section: CatalogSection,
    onDismiss: () -> Unit,
    onDetail: (CatalogItem) -> Unit,
    onGenre: (CatalogGenreCard) -> Unit,
) {
    GlassBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).padding(horizontal = 16.dp)) {
            Text(section.title, style = MaterialTheme.typography.titleLarge)
            section.subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Spacer(Modifier.height(10.dp))
            LazyVerticalGrid(
                columns = GridCells.Adaptive(112.dp),
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                gridItems(section.items, key = { it.id }) { item ->
                    CatalogPosterCard(item, width = 112.dp, onClick = { onDetail(item) })
                }
                if (section.genres.isNotEmpty()) {
                    gridItems(section.genres, key = { "genre:${it.id}" }) { card ->
                        GenreCard(card) { onGenre(card) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AiringCalendarSheet(
    section: CatalogSection,
    onDismiss: () -> Unit,
    onDetail: (CatalogItem) -> Unit,
) {
    val today = remember { LocalDate.now() }
    val days = (0..6).map { today.plusDays(it.toLong()) }
    val byDate = remember(section.items) {
        section.items.groupBy { item -> item.airDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } }
    }
    val undated = byDate[null].orEmpty()
    GlassBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().heightIn(max = 660.dp).padding(horizontal = 16.dp)) {
            Text("播出日历", style = MaterialTheme.typography.titleLarge)
            Text(
                "目录只给日期或星期；拿不到具体时刻就不显示钟点。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                var any = false
                days.forEach { day ->
                    val items = byDate[day].orEmpty()
                    if (items.isNotEmpty()) {
                        any = true
                        item(key = "day:$day") { CalendarDayHead(day) }
                        rowItems(items, key = { it.id }) { item ->
                            CalendarRow(item, onClick = { onDetail(item) })
                        }
                    }
                }
                if (undated.isNotEmpty()) {
                    any = true
                    item(key = "day:unknown") { CalendarDayHead(null) }
                    rowItems(undated, key = { "unknown:${it.id}" }) { item ->
                        CalendarRow(item, onClick = { onDetail(item) })
                    }
                }
                if (!any) {
                    item {
                        Text(
                            "这一周没有播出日期；片源站点的更新时间不会拿来猜测。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarDayHead(day: LocalDate?) {
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            day?.let { airDateLabel(it.toString()) } ?: "日期待定",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        if (day != null) {
            Text(
                "${day.monthValue} 月 ${day.dayOfMonth} 日",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CalendarRow(item: CatalogItem, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).tvFocus(shape, 1.02f).clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.width(112.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            AsyncImage(
                model = item.backdrop ?: item.poster, contentDescription = item.title,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(item.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(item.episodeLabel, airDateLabel(item.airDate), item.ratingSource).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CatalogSearchSheet(
    state: CatalogSearchState,
    vm: DiscoverViewModel,
    onDismiss: () -> Unit,
    onOpenItem: (CatalogItem) -> Unit,
) {
    GlassBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().heightIn(max = 660.dp).padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("搜索目录", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "关闭") }
            }
            Text(
                "只搜索发现页的元数据（TMDB）；要搜索自己的站点，请使用聚合搜索。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = vm::setSearchQuery,
                    placeholder = { Text("片名、原名或演员") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { vm.runSearch() }),
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = vm::runSearch) { Text("搜索") }
            }
            state.error?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
            }
            if (state.loading) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else if (state.results.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        if (state.query.isBlank()) "输入片名开始搜索" else "没有结果",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(112.dp),
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    gridItems(state.results, key = { it.id }) { item ->
                        CatalogPosterCard(item, width = 112.dp, onClick = { onOpenItem(item) })
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 编辑发现页
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiscoverEditorSheet(ui: DiscoverUiState, vm: DiscoverViewModel, onDismiss: () -> Unit) {
    GlassBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("编辑发现页", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "上下移动内容区、隐藏不需要的行；隐藏不会删除收藏或追更。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "关闭") }
            }
            Spacer(Modifier.height(6.dp))
            DiscoverEditorContent(ui, vm)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(onClick = vm::resetLayout) { Text("恢复默认") }
                Spacer(Modifier.weight(1f))
                Button(onClick = onDismiss, modifier = Modifier.width(140.dp)) { Text("完成") }
            }
        }
    }
}

/**
 * 「编辑发现页」的主体：数据来源开关 + 内容区排序与显隐。
 * 发现页的编辑弹层与首页「频道管理 › 推荐页内容」（设计稿 S03）共用。
 */
@Composable
internal fun DiscoverEditorContent(ui: DiscoverUiState, vm: DiscoverViewModel) {
    val tv = LocalIsTv.current
    Column(Modifier.fillMaxWidth()) {
            Text("数据来源", style = MaterialTheme.typography.titleSmall)
            DiscoverProvider.entries.forEach { provider ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(provider.label, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            provider.description, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = ui.prefs.providerEnabled(provider), onCheckedChange = { vm.setProvider(provider, it) })
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 10.dp))
            Text("内容区", style = MaterialTheme.typography.titleSmall)
            val layout = ui.prefs.layout.normalized()
            layout.order.forEachIndexed { index, id ->
                val def = DiscoverSections.of(id) ?: return@forEachIndexed
                val section = ui.snapshot?.section(id)
                val unavailable = section != null && section.error != null && !section.hasContent
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    val dragModifier = if (def.fixedOrder || tv) {
                        Modifier
                    } else {
                        Modifier.pointerInput(id, layout.order) {
                            var accumulated = 0f
                            val threshold = 52.dp.toPx()
                            detectDragGestures(
                                onDragEnd = { accumulated = 0f },
                                onDragCancel = { accumulated = 0f },
                            ) { change, drag ->
                                change.consume()
                                accumulated += drag.y
                                if (accumulated > threshold) {
                                    vm.moveSection(id, 1)
                                    accumulated -= threshold
                                } else if (accumulated < -threshold) {
                                    vm.moveSection(id, -1)
                                    accumulated += threshold
                                }
                            }
                        }
                    }
                    Icon(
                        if (def.fixedOrder) Icons.Rounded.PushPin else Icons.Rounded.DragHandle,
                        contentDescription = if (def.fixedOrder) "固定" else "上下拖动排序",
                        modifier = Modifier.size(24.dp).then(dragModifier),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(def.title, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            if (unavailable) "暂时不可用" else def.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (unavailable) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (tv && !def.fixedOrder) {
                        IconButton(onClick = { vm.moveSection(id, -1) }, enabled = index > 1) {
                            Icon(Icons.Rounded.ExpandLess, "上移")
                        }
                        IconButton(onClick = { vm.moveSection(id, 1) }, enabled = index < layout.order.lastIndex) {
                            Icon(Icons.Rounded.ExpandMore, "下移")
                        }
                    }
                    Switch(checked = layout.isVisible(id), onCheckedChange = { vm.setSectionVisible(id, it) })
                }
            }
    }
}
