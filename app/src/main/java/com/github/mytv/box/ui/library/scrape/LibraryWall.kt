package com.github.mytv.box.ui.library.scrape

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.automirrored.rounded.Help
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon

import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.db.VodRecord
import com.github.mytv.box.library.db.LibraryCard
import com.github.mytv.box.library.db.LibraryRootEntity
import com.github.mytv.box.library.db.RoomLibraryStore
import com.github.mytv.box.library.drive.Drive
import com.github.mytv.box.media.MediaFileRef
import com.github.mytv.box.media.MediaPaths
import com.github.mytv.box.ui.library.DriveBrowseRoute
import com.github.mytv.box.ui.library.LibraryItemRoute
import com.github.mytv.box.ui.library.LibraryNfoRoute
import com.github.mytv.box.ui.library.LibraryScanRoute
import com.github.mytv.box.ui.library.LibrarySettingsRoute
import com.github.mytv.box.ui.library.LibraryUnmatchedRoute
import com.github.mytv.box.ui.components.PageAction
import com.github.mytv.box.ui.library.common.EmptyHint
import com.github.mytv.box.ui.library.common.glassAssistChipBorder
import com.github.mytv.box.ui.library.common.glassAssistChipColors
import com.github.mytv.box.ui.library.common.glassChipBorder
import com.github.mytv.box.ui.library.common.glassChipColors
import com.github.mytv.box.ui.library.common.phoneGlass
import com.github.mytv.box.ui.library.common.tvOr
import com.github.mytv.box.ui.library.common.LibraryPage
import com.github.mytv.box.ui.library.common.ListDetailPanes
import com.github.mytv.box.ui.library.common.MediaPosterCard
import com.github.mytv.box.ui.library.common.horizontalGutter
import com.github.mytv.box.ui.library.common.isTwoPane
import com.github.mytv.box.ui.library.common.posterMinWidth
import com.github.mytv.box.ui.navigation.Navigator
import com.github.mytv.box.ui.theme.LocalIsTv
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 海报墙上的一张卡：条目 + 它的文件 + 最近一次播放。 */
data class WallCard(val card: LibraryCard, val files: List<MediaFileRef>, val record: VodRecord?, val anyPlayed: Boolean) {
    val resumable: Boolean get() = record != null && !record.finished && record.positionMs > 0
}

enum class WallCategory(val label: String) { Movies("电影"), Shows("剧集"), Animation("动画"), Other("其他") }

private val ANIMATION_WORDS = listOf("动画", "动漫", "anime", "animation")

/** 海报墙分类：动画优先于电影 / 剧集；没认出片名、没有年份的归「其他」。 */
private fun LibraryCard.isAnimation(): Boolean = ANIMATION_WORDS.any { genres.contains(it, ignoreCase = true) }

private fun LibraryCard.isOther(): Boolean =
    source == com.github.mytv.box.media.scrape.MetadataSource.FileName.name && year == null && genres.isBlank()

private fun LibraryCard.category(): WallCategory = when {
    isAnimation() -> WallCategory.Animation
    isOther() -> WallCategory.Other
    kind == RoomLibraryStore.KIND_MOVIE -> WallCategory.Movies
    else -> WallCategory.Shows
}

data class WallCounts(val movies: Int, val shows: Int, val animation: Int, val other: Int, val unmatched: Int)

enum class WallFilter(val label: String) { All("全部"), Unplayed("没看过"), Resumable("看了一半"), Hdr("4K / HDR"), Chinese("有中文字幕") }

enum class WallSort(val label: String) { Added("最近添加"), Title("片名"), Year("年份"), Rating("评分") }

class LibraryWallModel(private val container: AppContainer, private val rootId: String?) : ViewModel() {
    private val store = container.media.store
    val category = MutableStateFlow(WallCategory.Movies)
    val filter = MutableStateFlow(WallFilter.All)
    val sort = MutableStateFlow(WallSort.Added)

    /** 有中文字幕的条目（选了这个筛选时才去读完整条目）。 */
    private val chinese = MutableStateFlow<Set<String>?>(null)

    private val base = combine(store.observeCards(), store.observeFileIndex(), container.media.library.roots, container.history.observe()) { cards, index, roots, history ->
        val root = rootId?.let { id -> roots.firstOrNull { it.id == id } }
        val filesByOwner = index.groupBy { it.ownerKind + ":" + it.ownerId }
        val records = history.filter { it.sourceKey.startsWith(Drive.SOURCE_PREFIX) }.associateBy { it.sourceKey + "|" + it.vodId }
        cards.mapNotNull { c ->
            val files = filesByOwner[c.kind + ":" + c.id].orEmpty().map { MediaFileRef(it.sourceId, it.path) }
            if (root != null && files.none { it.sourceId == root.driveId && MediaPaths.isUnder(it.path, root.path) }) return@mapNotNull null
            val recs = files.mapNotNull { records[Drive.SOURCE_PREFIX + it.sourceId + "|" + MediaPaths.normalize(it.path)] }
            WallCard(c, files, recs.maxByOrNull { it.updateTime }, recs.isNotEmpty())
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val cards = combine(base, category, filter, sort, chinese) { all, cat, f, s, zh ->
        val list = all ?: return@combine null
        list.filter { it.card.category() == cat }
            .filter {
                when (f) {
                    WallFilter.All -> true
                    WallFilter.Unplayed -> !it.anyPlayed
                    WallFilter.Resumable -> it.resumable
                    WallFilter.Hdr -> it.card.quality?.let { q -> "4K" in q || "HDR" in q || "杜比" in q } == true
                    WallFilter.Chinese -> zh?.contains(it.card.kind + ":" + it.card.id) == true
                }
            }
            .let { l ->
                when (s) {
                    WallSort.Added -> l.sortedByDescending { it.card.addedAt }
                    WallSort.Title -> l.sortedBy { it.card.sortTitle }
                    WallSort.Year -> l.sortedByDescending { it.card.year ?: 0 }
                    WallSort.Rating -> l.sortedByDescending { it.card.rating ?: 0.0 }
                }
            }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val counts = combine(base, store.observeUnmatchedCount()) { all, unmatched ->
        val list = all.orEmpty()
        WallCounts(
            movies = list.count { it.card.category() == WallCategory.Movies },
            shows = list.count { it.card.category() == WallCategory.Shows },
            animation = list.count { it.card.category() == WallCategory.Animation },
            other = list.count { it.card.category() == WallCategory.Other },
            unmatched = unmatched,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, WallCounts(0, 0, 0, 0, 0))

    fun setFilter(f: WallFilter) {
        filter.value = f
        if (f == WallFilter.Chinese && chinese.value == null) {
            viewModelScope.launch {
                val all = base.value.orEmpty()
                chinese.value = all.filter { w ->
                    val subs = when (w.card.kind) {
                        RoomLibraryStore.KIND_MOVIE -> store.movie(w.card.id)?.files?.flatMap { it.subtitles }
                        else -> store.show(w.card.id)?.seasons?.flatMap { s -> s.episodes.flatMap { e -> e.files.flatMap { it.subtitles } } }
                    }.orEmpty()
                    subs.any(::isChineseSubtitle)
                }.map { it.card.kind + ":" + it.card.id }.toSet()
            }
        }
    }

    companion object {
        private val CHINESE = listOf("zh", "chs", "cht", "chi", "sc", "tc", "gb", "big5", "简", "繁", "中")

        fun isChineseSubtitle(path: String): Boolean {
            val base = MediaPaths.baseName(MediaPaths.name(path)).lowercase()
            val tags = base.split('.', '_', '-', ' ', '[', ']', '(', ')').filter { it.isNotEmpty() }
            return tags.any { t -> CHINESE.any { t == it || (it.length == 1 && t.contains(it)) } } || base.contains("中文") || base.contains("中字")
        }
    }
}

/**
 * 影视库海报墙（S21 第一屏）：电影 / 剧集分类，筛选，排序，正在刮削的进度条，待确认计数。
 * [rootId] 为空时是全部位置合在一起（媒体库首页的「影视库」分段）。
 */
@Composable
fun LibraryWall(
    container: AppContainer,
    nav: Navigator,
    rootId: String?,
    modifier: Modifier = Modifier,
    onGoDrives: (() -> Unit)? = null,
    topPadding: Dp = 0.dp,
    bottomPadding: Dp = 0.dp,
) {
    val model: LibraryWallModel = viewModel(key = "wall|$rootId") { LibraryWallModel(container, rootId) }
    val cards by model.cards.collectAsState()
    val category by model.category.collectAsState()
    val filter by model.filter.collectAsState()
    val sort by model.sort.collectAsState()
    val counts by model.counts.collectAsState()
    val roots by container.media.library.roots.collectAsState(initial = null)
    val scans by container.media.library.scans.collectAsState()
    val tv = LocalIsTv.current
    val two = isTwoPane()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var focused by remember { mutableStateOf<WallCard?>(null) }
    var sortOpen by remember { mutableStateOf(false) }
    val gutter = horizontalGutter()

    val myRoots = roots?.filter { rootId == null || it.id == rootId }
    if (myRoots != null && myRoots.isEmpty()) {
        Column(modifier.fillMaxSize().padding(top = topPadding, bottom = bottomPadding).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(Icons.Rounded.AutoAwesomeMosaic, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
            Text("把文件夹变成影视库", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp))
            Text(
                "在「NAS、网盘与本地」里打开放电影、剧集的文件夹，右上角菜单里选「整理成影视库」。myBox 从文件名和已有的 NFO 认出影片，填了 TMDB 密钥还能补全海报和简介。",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 520.dp).padding(top = 8.dp),
            )
            if (onGoDrives != null) FilledTonalButton(onClick = onGoDrives, modifier = Modifier.padding(top = 16.dp)) { Text("去选文件夹") }
        }
        return
    }

    val activeScans = scans.values.filter { it.running && (rootId == null || it.rootId == rootId) }
    val header: LazyGridScope.() -> Unit = {
        if (tv) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "hero") { TvHero(container, focused) }
        }
        activeScans.forEach { s ->
            item(span = { GridItemSpan(maxLineSpan) }, key = "scan-" + s.rootId) {
                // 手机（设计稿 `.scr-banner.glass`）：22 dp 圆角的玻璃横幅；电视保持实心色
                Surface(
                    color = tvOr(MaterialTheme.colorScheme.secondaryContainer),
                    shape = RoundedCornerShape(if (tv) 12.dp else 22.dp),
                    modifier = Modifier.fillMaxWidth().phoneGlass(RoundedCornerShape(22.dp)),
                ) {
                    Column(Modifier.padding(horizontal = if (tv) 14.dp else 16.dp, vertical = if (tv) 8.dp else 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (s.total > 0) "正在刮削「${s.title}」，${s.done} / ${s.total}，已认出 ${s.matched} 个" else "正在查找「${s.title}」里的视频…",
                                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                            TextButton(onClick = { nav.open(LibraryScanRoute(s.rootId)) }) { Text("查看") }
                        }
                        LinearProgressIndicator(progress = { if (s.total > 0) s.done.toFloat() / s.total else 0f }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }, key = "tabs") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                items(WallCategory.entries.size) { i ->
                    val c = WallCategory.entries[i]
                    val n = when (c) {
                        WallCategory.Movies -> counts.movies
                        WallCategory.Shows -> counts.shows
                        WallCategory.Animation -> counts.animation
                        WallCategory.Other -> counts.other
                    }
                    FilterChip(category == c, { model.category.value = c; selected = null }, label = { Text("${c.label} $n") }, colors = glassChipColors(), border = glassChipBorder(category == c))
                }
                if (counts.unmatched > 0) {
                    item {
                        AssistChip(
                            onClick = { nav.open(LibraryUnmatchedRoute) },
                            label = { Text("待确认") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Help, null, Modifier.size(18.dp)) },
                            trailingIcon = { Badge { Text(counts.unmatched.toString()) } },
                            colors = glassAssistChipColors(),
                            border = glassAssistChipBorder(),
                        )
                    }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }, key = "filters") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                items(WallFilter.entries.size) { i ->
                    val f = WallFilter.entries[i]
                    FilterChip(
                        filter == f, { model.setFilter(f) }, label = { Text(f.label) },
                        leadingIcon = if (filter == f) ({ Icon(Icons.Rounded.Check, null, Modifier.size(18.dp)) }) else null,
                        colors = glassChipColors(), border = glassChipBorder(filter == f),
                    )
                }
                item {
                    Box {
                        TextButton(onClick = { sortOpen = true }) {
                            Icon(Icons.AutoMirrored.Rounded.Sort, null)
                            Spacer(Modifier.width(4.dp))
                            Text(sort.label)
                        }
                        DropdownMenu(sortOpen, { sortOpen = false }) {
                            WallSort.entries.forEach { s -> DropdownMenuItem(text = { Text(s.label) }, trailingIcon = { if (s == sort) Icon(Icons.Rounded.Check, null) }, onClick = { sortOpen = false; model.sort.value = s }) }
                        }
                    }
                }
            }
        }
    }

    val list = cards
    ListDetailPanes(
        showDetail = false,
        modifier = modifier,
        listFraction = .6f,
        list = {
            LazyVerticalGrid(
                GridCells.Adaptive(posterMinWidth()),
                contentPadding = PaddingValues(start = gutter, end = gutter, top = 4.dp + topPadding, bottom = 24.dp + bottomPadding),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                // 手机（设计稿 `.c7-wall`）：海报行距放宽到 18 dp
                verticalArrangement = Arrangement.spacedBy(if (tv) 14.dp else 18.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                header()
                when {
                    list == null -> Unit
                    list.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                        EmptyHint(if (filter != WallFilter.All) "没有符合「${filter.label}」的${category.label}" else if (activeScans.isNotEmpty()) "正在刮削，认出来的${category.label}会陆续出现在这里" else "这里还没有${category.label}")
                    }
                    else -> items(list, key = { it.card.kind + it.card.id }) { w ->
                        WallPoster(
                            container, w, selected = two && !tv && selected == w.card.kind + ":" + w.card.id,
                            modifier = Modifier.onFocusChanged { if (it.hasFocus) focused = w },
                            onClick = {
                                val key = w.card.kind + ":" + w.card.id
                                if (two && !tv) selected = key else nav.open(LibraryItemRoute(w.card.kind, w.card.id, w.card.title))
                            },
                        )
                    }
                }
            }
        },
        detail = {
            val sel = selected?.split(':', limit = 2)
            if (sel != null && sel.size == 2) {
                LibraryItemDetail(container, nav, sel[0], sel[1], embedded = true)
            } else {
                EmptyHint("选一部影片，在这里看简介、版本和进度。", Modifier.padding(top = 48.dp))
            }
        },
    )
}

@Composable
private fun WallPoster(container: AppContainer, w: WallCard, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = w.card
    val poster = com.github.mytv.box.ui.library.common.rememberRefImage(container, c.posterPath?.let { p -> c.posterSource?.let { MediaFileRef(it, p) } }, c.posterUrl)
    val sub = buildList {
        c.year?.let { add(it.toString()) }
        if (c.kind == RoomLibraryStore.KIND_MOVIE && c.count > 1) add(if (c.count == 2) "两个版本" else "${c.count} 个版本")
        if (c.kind == RoomLibraryStore.KIND_SHOW && c.count > 0) add("${c.count} 集")
        val r = w.record
        if (r != null && w.resumable) add("看到 ${r.positionMs / 60_000} 分")
    }.joinToString("，")
    Box(modifier.then(if (selected) Modifier.background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(14.dp)).padding(4.dp) else Modifier)) {
        MediaPosterCard(
            title = c.title,
            image = poster,
            subtitle = sub.ifEmpty { null },
            topBadge = c.rating?.takeIf { it > 0 }?.let { "%.1f".format(it) },
            badge = c.quality,
            progress = w.record?.takeIf { w.resumable && it.durationMs > 0 }?.let { it.positionMs.toFloat() / it.durationMs },
            played = w.record?.finished == true,
            onClick = onClick,
        )
    }
}

/** 电视：焦点停 300 ms 后，顶部换成这部的信息（S21 电视影视库）。 */
@Composable
private fun TvHero(container: AppContainer, focused: WallCard?) {
    val detail by produceState<Pair<String, String?>?>(null, focused?.card?.id) {
        val c = focused?.card ?: return@produceState
        delay(300)
        val plot = when (c.kind) {
            RoomLibraryStore.KIND_MOVIE -> container.media.store.movie(c.id)?.let { m -> listOfNotNull(m.runtimeMinutes?.let(com.github.mytv.box.ui.library.common.Fmt::runtime)).joinToString() to m.plot }
            else -> container.media.store.show(c.id)?.let { s -> "${s.seasons.size} 季" to s.plot }
        }
        value = plot
    }
    val c = focused?.card
    Column(Modifier.fillMaxWidth().height(170.dp).padding(bottom = 8.dp), verticalArrangement = Arrangement.Bottom) {
        if (c == null) {
            Text("影视库", style = MaterialTheme.typography.headlineMedium)
            return@Column
        }
        Text(c.title, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            listOfNotNull(c.rating?.let { "评分 %.1f".format(it) }, c.year?.toString(), c.genres.split(',', '、', '/').filter { it.isNotBlank() }.take(2).joinToString(" / ").ifEmpty { null }, c.quality, detail?.first?.ifEmpty { null }).joinToString("  "),
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        detail?.second?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 720.dp).padding(top = 6.dp)) }
    }
}

/** 只看某个根目录的海报墙（从文件夹视图切过来，或从首页的根目录菜单）。 */
@Composable
fun LibraryWallScreen(container: AppContainer, nav: Navigator, rootId: String?, title: String) {
    var menu by remember { mutableStateOf(false) }
    val root by produceState<LibraryRootEntity?>(null, rootId) { value = rootId?.let { container.media.library.root(it) } }
    // 手机单栏：海报墙从大标题下面穿过；电视和双栏保持先让出顶栏
    val inset = LocalIsTv.current || isTwoPane()
    LibraryPage(
        root?.name ?: title, nav::back,
        subtitle = root?.lastScanSummary,
        actions = {
            root?.let { r -> PageAction(Icons.Rounded.Folder, "文件夹视图", onClick = { nav.open(DriveBrowseRoute(r.driveId, r.path)) }) }
            Box {
                PageAction(Icons.Rounded.MoreVert, "更多", onClick = { menu = true })
                DropdownMenu(menu, { menu = false }) {
                    LibraryMenuItems(container, nav, root, onDone = { menu = false })
                }
            }
        },
    ) { padding ->
        if (inset) {
            LibraryWall(container, nav, rootId, Modifier.padding(padding))
        } else {
            LibraryWall(container, nav, rootId, topPadding = padding.calculateTopPadding(), bottomPadding = padding.calculateBottomPadding())
        }
    }
}

/** 影视库的「更多」菜单：重新刮削、写到 NAS 上、刮削设置。 */
@Composable
fun LibraryMenuItems(container: AppContainer, nav: Navigator, root: LibraryRootEntity?, onDone: () -> Unit) {
    if (root != null) {
        DropdownMenuItem(text = { Text("检查新文件") }, leadingIcon = { Icon(Icons.Rounded.Refresh, null) }, onClick = { onDone(); container.media.library.scan(root.id); nav.open(LibraryScanRoute(root.id)) })
        DropdownMenuItem(text = { Text("全部重新刮削") }, leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null) }, onClick = { onDone(); container.media.library.scan(root.id, force = true); nav.open(LibraryScanRoute(root.id)) })
        DropdownMenuItem(text = { Text("把信息写到 NAS 上") }, leadingIcon = { Icon(Icons.Rounded.UploadFile, null) }, onClick = { onDone(); nav.open(LibraryNfoRoute(root.id)) })
    } else {
        DropdownMenuItem(text = { Text("检查全部位置的新文件") }, leadingIcon = { Icon(Icons.Rounded.Refresh, null) }, onClick = { onDone(); container.appScope.launch { container.media.library.scanAll(onlyAuto = false) } })
    }
    DropdownMenuItem(text = { Text("刮削设置") }, leadingIcon = { Icon(Icons.Rounded.Settings, null) }, onClick = { onDone(); nav.open(LibrarySettingsRoute) })
}
