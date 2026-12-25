package com.github.mytv.box.ui.library.emby

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SyncAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.MaterialTheme

import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.github.mytv.box.AppContainer
import com.github.mytv.box.library.emby.EmbyAccount
import com.github.mytv.box.library.emby.EmbyPlayChoice
import com.github.mytv.box.library.emby.EmbyPlayer
import com.github.mytv.box.media.emby.EmbyClient
import com.github.mytv.box.media.emby.EmbyImageType
import com.github.mytv.box.media.emby.EmbyItem
import com.github.mytv.box.media.emby.EmbyItemQuery
import com.github.mytv.box.media.emby.EmbyItemTypes
import com.github.mytv.box.media.emby.EmbyPlaybackInfo
import com.github.mytv.box.media.emby.EmbySortBy
import com.github.mytv.box.media.emby.ItemFilter
import com.github.mytv.box.media.emby.PlayMethod
import com.github.mytv.box.media.emby.SortOrder
import com.github.mytv.box.ui.components.GlassAction
import com.github.mytv.box.ui.components.GlassActionRow
import com.github.mytv.box.ui.components.GlassAlertDialog
import com.github.mytv.box.ui.components.GlassBottomSheet
import com.github.mytv.box.ui.components.GlassIconButton
import com.github.mytv.box.ui.components.MessageBox
import com.github.mytv.box.ui.components.PageAction
import com.github.mytv.box.ui.library.common.HeroImage
import com.github.mytv.box.ui.library.common.LibDivider
import com.github.mytv.box.ui.library.common.LibGroupItem
import com.github.mytv.box.ui.library.common.LibPanel
import com.github.mytv.box.ui.library.common.LibTextField
import com.github.mytv.box.ui.library.common.glassChipBorder
import com.github.mytv.box.ui.library.common.glassChipColors
import com.github.mytv.box.ui.library.common.heroTitleStyle
import com.github.mytv.box.ui.library.common.phoneDp
import com.github.mytv.box.ui.theme.AmbientBackdrop
import com.github.mytv.box.ui.theme.AmbientShade
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.library.EmbyItemRoute
import com.github.mytv.box.ui.library.EmbyLibraryRoute
import com.github.mytv.box.ui.library.EmbyLiveRoute
import com.github.mytv.box.ui.library.EmbySearchRoute
import com.github.mytv.box.ui.library.common.Fmt
import com.github.mytv.box.ui.library.common.FocusListRow
import com.github.mytv.box.ui.library.common.LetterAvatar
import com.github.mytv.box.ui.library.common.LibraryPage
import com.github.mytv.box.ui.library.common.ListDetailPanes
import com.github.mytv.box.ui.library.common.MediaPosterCard
import com.github.mytv.box.ui.library.common.SectionTitle
import com.github.mytv.box.ui.library.common.horizontalGutter
import com.github.mytv.box.ui.library.common.posterMinWidth
import com.github.mytv.box.ui.navigation.Navigator
import com.github.mytv.box.ui.theme.LocalIsTv
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 账号 + 客户端（每个 Emby 页面都要）。 */
@Composable
private fun rememberSession(container: AppContainer, accountId: String): Load<Pair<EmbyAccount, EmbyClient>> {
    val state by produceState<Load<Pair<EmbyAccount, EmbyClient>>>(Load.Loading, accountId) {
        value = try {
            val account = container.media.emby.account(accountId) ?: throw IllegalStateException("这个账号已经删除")
            Load.Ready(account to container.media.emby.client(accountId))
        } catch (e: Exception) {
            Load.failed(e)
        }
    }
    return state
}

@Composable
private fun SessionGate(container: AppContainer, nav: Navigator, accountId: String, title: String, content: @Composable (EmbyAccount, EmbyClient) -> Unit) {
    when (val s = rememberSession(container, accountId)) {
        Load.Loading -> LibraryPage(title, nav::back) { Box(Modifier.fillMaxSize().padding(it), contentAlignment = Alignment.Center) { LoadingIndicator() } }
        is Load.Failed -> LibraryPage(title, nav::back) { MessageBox(Icons.Rounded.LiveTv, "打不开", s.message, Modifier.padding(it)) }
        is Load.Ready -> content(s.value.first, s.value.second)
    }
}

/** 起播：失败时把原因交给 [onError]。 */
private suspend fun startPlayback(container: AppContainer, nav: Navigator, account: EmbyAccount, item: EmbyItem, choice: EmbyPlayChoice, onError: (String) -> Unit) {
    runCatching { container.media.embyPlayer.prepare(account, item, choice) }
        .onSuccess { nav.open(it) }
        .onFailure { onError(it.message ?: "无法播放") }
}

private fun isBrowsableFolder(item: EmbyItem) = item.isFolder && item.type !in setOf(EmbyItemTypes.SERIES, EmbyItemTypes.SEASON)

// ============================================================================================ 海报墙

internal enum class EmbySort(val label: String, val field: String, val order: SortOrder) {
    Name("名称", EmbySortBy.SORT_NAME, SortOrder.Ascending),
    Added("加入日期", EmbySortBy.DATE_CREATED, SortOrder.Descending),
    Premiere("上映日期", EmbySortBy.PREMIERE_DATE, SortOrder.Descending),
    Year("年份", EmbySortBy.PRODUCTION_YEAR, SortOrder.Descending),
    Rating("评分", EmbySortBy.COMMUNITY_RATING, SortOrder.Descending),
}

internal enum class EmbyFilter(val label: String, val filter: ItemFilter?) {
    All("全部", null), Unplayed("没看过", ItemFilter.IsUnplayed), Resumable("看了一半", ItemFilter.IsResumable), Favorite("收藏", ItemFilter.IsFavorite)
}

internal class EmbyGridModel(private val client: EmbyClient, private val route: EmbyLibraryRoute) : ViewModel() {
    data class State(val items: List<EmbyItem> = emptyList(), val total: Int = 0, val loading: Boolean = true, val error: String? = null)

    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()
    var sort = EmbySort.Name
        private set
    var filter = EmbyFilter.All
        private set

    init {
        if (route.collectionType == "tvshows" || route.collectionType == "movies") sort = EmbySort.Added
        reload()
    }

    fun set(sort: EmbySort = this.sort, filter: EmbyFilter = this.filter) {
        this.sort = sort
        this.filter = filter
        reload()
    }

    private fun query(start: Int): EmbyItemQuery {
        val types = when (route.collectionType) {
            "movies" -> listOf(EmbyItemTypes.MOVIE)
            "tvshows" -> listOf(EmbyItemTypes.SERIES)
            "boxsets" -> listOf(EmbyItemTypes.BOX_SET)
            "musicvideos" -> listOf(EmbyItemTypes.MUSIC_VIDEO)
            else -> emptyList()
        }
        return EmbyItemQuery(
            parentId = route.parentId,
            includeItemTypes = types,
            recursive = types.isNotEmpty() || route.special == "favorites",
            sortBy = listOf(sort.field, EmbySortBy.SORT_NAME),
            sortOrder = sort.order,
            startIndex = start,
            limit = PAGE,
            filters = listOfNotNull(filter.filter) + if (route.special == "favorites") listOf(ItemFilter.IsFavorite) else emptyList(),
        )
    }

    fun reload() {
        _state.value = State()
        viewModelScope.launch { load(0) }
    }

    fun more() {
        val s = _state.value
        if (s.loading || s.items.size >= s.total || route.special != null) return
        _state.value = s.copy(loading = true)
        viewModelScope.launch { load(s.items.size) }
    }

    private suspend fun load(start: Int) {
        runCatching {
            when (route.special) {
                "resume" -> client.resume(limit = 100).let { it to it.size }
                "nextup" -> client.nextUp(limit = 100).let { it to it.size }
                else -> client.items(query(start)).let { it.items to it.totalRecordCount }
            }
        }.onSuccess { (items, total) ->
            val prev = if (start == 0) emptyList() else _state.value.items
            _state.value = State(prev + items, total, loading = false)
        }.onFailure { _state.value = _state.value.copy(loading = false, error = it.message ?: "加载失败") }
    }

    companion object {
        private const val PAGE = 60
    }
}

/** 一个媒体库的海报墙（S15「点开进入该库的海报墙，筛选与排序复用 S06」）。 */
@Composable
fun EmbyLibraryScreen(container: AppContainer, nav: Navigator, route: EmbyLibraryRoute) {
    SessionGate(container, nav, route.accountId, route.title) { account, client ->
        val model: EmbyGridModel = viewModel(key = route.toString()) { EmbyGridModel(client, route) }
        val state by model.state.collectAsState()
        var sortOpen by remember { mutableStateOf(false) }
        LibraryPage(
            route.title, nav::back,
            subtitle = if (state.total > 0 && route.special == null) "${state.total} 项" else null,
            actions = {
                PageAction(Icons.Rounded.Search, "搜索", onClick = { nav.open(EmbySearchRoute(account.id)) })
                if (route.special == null) {
                    Box {
                        PageAction(Icons.AutoMirrored.Rounded.Sort, "排序", onClick = { sortOpen = true })
                        DropdownMenu(sortOpen, { sortOpen = false }) {
                            EmbySort.entries.forEach { s ->
                                DropdownMenuItem(text = { Text(s.label) }, trailingIcon = { if (model.sort == s) Icon(Icons.Rounded.Check, null) }, onClick = { sortOpen = false; model.set(sort = s) })
                            }
                        }
                    }
                }
            },
        ) { padding ->
            val gutter = horizontalGutter()
            val grid = rememberLazyGridState()
            val nearEnd by remember { derivedStateOf { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= state.items.size - 12 } == true } }
            LaunchedEffect(nearEnd) { if (nearEnd) model.more() }
            Column(Modifier.fillMaxSize().padding(padding)) {
                if (route.special == null) {
                    Row(Modifier.padding(horizontal = gutter), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EmbyFilter.entries.forEach { f ->
                            FilterChip(
                                model.filter == f, { model.set(filter = f) }, label = { Text(f.label) },
                                leadingIcon = if (model.filter == f) ({ Icon(Icons.Rounded.Check, null, Modifier.size(18.dp)) }) else null,
                                colors = glassChipColors(), border = glassChipBorder(model.filter == f),
                            )
                        }
                    }
                }
                when {
                    state.items.isEmpty() && state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
                    state.items.isEmpty() && state.error != null -> MessageBox(Icons.Rounded.LiveTv, "加载失败", state.error, primary = "重试" to { model.reload() })
                    state.items.isEmpty() -> MessageBox(Icons.Rounded.LiveTv, "这里没有内容", if (model.filter != EmbyFilter.All) "换个筛选条件试试" else null)
                    else -> LazyVerticalGrid(
                        GridCells.Adaptive(posterMinWidth()),
                        state = grid,
                        contentPadding = PaddingValues(gutter),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(state.items, key = { it.id }) { item -> EmbyGridCard(item, client) { openItem(nav, account, item) } }
                    }
                }
            }
        }
    }
}

private fun openItem(nav: Navigator, account: EmbyAccount, item: EmbyItem) {
    if (isBrowsableFolder(item)) nav.open(EmbyLibraryRoute(account.id, item.id, item.name, item.collectionType))
    else nav.open(EmbyItemRoute(account.id, item.id, item.name))
}

@Composable
private fun EmbyGridCard(item: EmbyItem, client: EmbyClient, onClick: () -> Unit) {
    val episode = item.type == EmbyItemTypes.EPISODE
    MediaPosterCard(
        title = if (episode) item.seriesName ?: item.name else item.name,
        subtitle = when {
            episode -> listOfNotNull(item.episodeLabel, item.name).joinToString(" ")
            else -> item.productionYear?.toString()
        },
        image = client.imageFor(item, EmbyImageType.Primary, maxWidth = 360, withToken = true),
        badge = item.userData?.unplayedItemCount?.takeIf { it > 0 }?.toString(),
        played = item.isPlayed,
        progress = item.playedPercent?.let { (it / 100).toFloat() },
        aspect = if (episode) 16f / 9f else 2f / 3f,
        onClick = onClick,
    )
}

// ============================================================================================ 详情

class EmbyDetailModel(private val client: EmbyClient, private val itemId: String) : ViewModel() {
    data class Data(
        val item: EmbyItem,
        /** 剧集：系列本身（打开的是某一集 / 某一季时，item 是那一集，series 是剧）。 */
        val series: EmbyItem?,
        val seasons: List<EmbyItem> = emptyList(),
        val nextUp: EmbyItem? = null,
        val similar: List<EmbyItem> = emptyList(),
    )

    val state = MutableStateFlow<Load<Data>>(Load.Loading)
    val episodes = MutableStateFlow<Map<String, List<EmbyItem>>>(emptyMap())
    val selectedSeason = MutableStateFlow<String?>(null)

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            state.value = try {
                val item = client.item(itemId)
                val seriesId = when (item.type) {
                    EmbyItemTypes.SERIES -> item.id
                    EmbyItemTypes.SEASON, EmbyItemTypes.EPISODE -> item.seriesId
                    else -> null
                }
                if (seriesId != null) {
                    val series = if (seriesId == item.id) item else client.item(seriesId)
                    val seasons = client.seasons(seriesId)
                    val next = runCatching { client.nextUp(limit = 1, seriesId = seriesId).firstOrNull() }.getOrNull()
                    val target = when (item.type) {
                        EmbyItemTypes.SEASON -> item.id
                        EmbyItemTypes.EPISODE -> item.seasonId
                        else -> next?.seasonId
                    } ?: seasons.firstOrNull { (it.indexNumber ?: 0) > 0 }?.id ?: seasons.firstOrNull()?.id
                    if (selectedSeason.value == null) selectedSeason.value = target
                    target?.let { loadEpisodes(seriesId, it) }
                    val similar = runCatching { client.similar(seriesId) }.getOrDefault(emptyList())
                    Load.Ready(Data(item, series, seasons, next, similar))
                } else {
                    Load.Ready(Data(item, null, similar = runCatching { client.similar(item.id) }.getOrDefault(emptyList())))
                }
            } catch (e: Exception) {
                Load.failed(e)
            }
        }
    }

    fun selectSeason(seriesId: String, seasonId: String) {
        selectedSeason.value = seasonId
        viewModelScope.launch { loadEpisodes(seriesId, seasonId) }
    }

    private suspend fun loadEpisodes(seriesId: String, seasonId: String) {
        runCatching { client.episodes(seriesId, seasonId) }.onSuccess { list -> episodes.value = episodes.value + (seasonId to list) }
    }

    /** 已看 / 收藏：界面先改，失败再回滚（S15）。 */
    fun toggle(item: EmbyItem, played: Boolean? = null, favorite: Boolean? = null, onError: (String) -> Unit) {
        val old = state.value
        val oldEpisodes = episodes.value
        fun patch(i: EmbyItem): EmbyItem {
            if (i.id != item.id) return i
            val ud = i.userData ?: com.github.mytv.box.media.emby.EmbyUserData()
            return i.copy(userData = ud.copy(played = played ?: ud.played, isFavorite = favorite ?: ud.isFavorite, playbackPositionTicks = if (played == true) 0 else ud.playbackPositionTicks))
        }
        (old as? Load.Ready)?.let { r -> state.value = Load.Ready(r.value.copy(item = patch(r.value.item), series = r.value.series?.let(::patch))) }
        episodes.value = oldEpisodes.mapValues { (_, list) -> list.map(::patch) }
        viewModelScope.launch {
            runCatching {
                if (played != null) client.setPlayed(item.id, played)
                if (favorite != null) client.setFavorite(item.id, favorite)
            }.onFailure {
                state.value = old
                episodes.value = oldEpisodes
                onError(it.message ?: "操作失败")
            }
        }
    }
}

@Composable
fun EmbyItemScreen(container: AppContainer, nav: Navigator, route: EmbyItemRoute) {
    SessionGate(container, nav, route.accountId, route.title) { account, client ->
        val model: EmbyDetailModel = viewModel(key = route.toString()) { EmbyDetailModel(client, route.itemId) }
        val state by model.state.collectAsState()
        val snackbar = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        var sheetFor by remember { mutableStateOf<EmbyItem?>(null) }
        val onError: (String) -> Unit = { msg -> scope.launch { snackbar.showSnackbar(msg) } }
        // 播放页返回后刷新进度
        LaunchedEffect(Unit) { container.media.embyReporter.changed.collect { if (it == account.id) model.load() } }

        androidx.compose.material3.Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { outer ->
            when (val s = state) {
                Load.Loading -> LibraryPage(route.title, nav::back) { Box(Modifier.fillMaxSize().padding(it), contentAlignment = Alignment.Center) { LoadingIndicator() } }
                is Load.Failed -> LibraryPage(route.title, nav::back) { MessageBox(Icons.Rounded.LiveTv, "加载失败", s.message, Modifier.padding(it), primary = "重试" to { model.load() }) }
                is Load.Ready -> {
                    val data = s.value
                    if (data.series == null && isBrowsableFolder(data.item)) {
                        LaunchedEffect(Unit) { nav.replace(EmbyLibraryRoute(account.id, data.item.id, data.item.name, data.item.collectionType)) }
                    } else {
                        EmbyDetail(
                            data, model, account, client, nav,
                            play = { item, choice -> scope.launch { startPlayback(container, nav, account, item, choice, onError) } },
                            openSheet = { sheetFor = it },
                            onError = onError,
                            // 手机：氛围底和大图一直铺到状态栏下面，内容自己让开系统栏
                            modifier = if (LocalIsTv.current) Modifier.padding(outer) else Modifier,
                        )
                    }
                }
            }
        }
        sheetFor?.let { item ->
            EmbyPlaySheet(container, account, item, onDismiss = { sheetFor = null }) { choice ->
                sheetFor = null
                scope.launch { startPlayback(container, nav, account, item, choice, onError) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmbyDetail(
    data: EmbyDetailModel.Data,
    model: EmbyDetailModel,
    account: EmbyAccount,
    client: EmbyClient,
    nav: Navigator,
    play: (EmbyItem, EmbyPlayChoice) -> Unit,
    openSheet: (EmbyItem) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tv = LocalIsTv.current
    val head = data.series ?: data.item
    val episodes by model.episodes.collectAsState()
    val seasonId by model.selectedSeason.collectAsState()
    val seasonEpisodes = seasonId?.let { episodes[it] }.orEmpty()
    // 主按钮的目标：电影是它自己；剧集是「未看完的那一集」或下一集，都没有就第 1 季第 1 集
    val target: EmbyItem? = when {
        data.series == null -> data.item
        data.item.type == EmbyItemTypes.EPISODE -> data.item
        else -> data.nextUp ?: seasonEpisodes.firstOrNull { it.isResumable } ?: seasonEpisodes.firstOrNull()
    }
    val resumeMs = target?.userData?.positionMillis?.takeIf { target.isResumable }
    val primaryLabel = when {
        target == null -> "播放"
        data.series != null && resumeMs != null -> "继续 ${target.episodeLabel.orEmpty()}"
        data.series != null -> "播放 ${target.episodeLabel.orEmpty()}"
        resumeMs != null -> "从 ${Fmt.clock(resumeMs)} 继续"
        else -> "播放"
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(target?.id) { if (tv && target != null) runCatching { focus.requestFocus() } }
    // 手机（设计稿 v0.7 详情）：文字对齐页边距 24 dp，列表面板离屏幕边 16 dp
    val gutter = if (tv) horizontalGutter() else Space.Page
    val titleGutter = gutter - phoneDp(8.dp)

    val info: LazyListScope.() -> Unit = {
        item(key = "head") {
            Column(Modifier.padding(horizontal = gutter)) {
                Text(head.name, style = if (tv) MaterialTheme.typography.headlineMedium else heroTitleStyle())
                val meta = listOfNotNull(
                    head.productionYear?.toString(),
                    head.genres.take(3).joinToString(" / ").ifEmpty { null },
                    if (data.series != null) "${data.seasons.count { (it.indexNumber ?: 0) > 0 }.coerceAtLeast(1)} 季" else head.runtimeMillis?.let { Fmt.runtime((it / 60_000).toInt()) },
                    head.communityRating?.let { "%.1f".format(it) },
                    head.officialRating,
                )
                Text(meta.joinToString("  "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                if (data.item.type == EmbyItemTypes.EPISODE) {
                    Text("${data.item.episodeLabel.orEmpty()} ${data.item.name}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                }
                val overview = (if (data.item.type == EmbyItemTypes.EPISODE) data.item.overview else null) ?: head.overview
                if (!overview.isNullOrBlank()) {
                    var expanded by remember { mutableStateOf(false) }
                    Text(
                        overview, style = MaterialTheme.typography.bodyMedium, maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 8.dp).then(if (!tv) Modifier.clickable { expanded = !expanded } else Modifier),
                    )
                }
                if (!tv) {
                    // 手机：主按钮占满一行，次要动作排成一行玻璃按钮（设计稿 `.gbtn-row`）
                    Button(
                        onClick = { target?.let { play(it, EmbyPlayChoice()) } }, enabled = target != null,
                        modifier = Modifier.padding(top = 18.dp).fillMaxWidth().height(56.dp).focusRequester(focus),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null)
                        Spacer(Modifier.width(6.dp))
                        Text(primaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    GlassActionRow(Modifier.padding(top = 12.dp)) {
                        if (resumeMs != null) GlassAction(Icons.Rounded.Replay, "从头播放", onClick = { target?.let { play(it, EmbyPlayChoice(startPositionMs = 0)) } })
                        if (target != null) GlassAction(Icons.Rounded.Tune, "版本与字幕", onClick = { openSheet(target) })
                        GlassAction(
                            Icons.Rounded.DoneAll, if (head.isPlayed) "已看" else "标为已看",
                            onClick = { model.toggle(head, played = !head.isPlayed, onError = onError) }, selected = head.isPlayed,
                        )
                        GlassAction(
                            if (head.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (head.isFavorite) "已收藏" else "收藏",
                            onClick = { model.toggle(head, favorite = !head.isFavorite, onError = onError) }, selected = head.isFavorite,
                        )
                    }
                } else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
                    Button(onClick = { target?.let { play(it, EmbyPlayChoice()) } }, enabled = target != null, modifier = Modifier.focusRequester(focus)) {
                        Icon(Icons.Rounded.PlayArrow, null)
                        Spacer(Modifier.width(6.dp))
                        Text(primaryLabel)
                    }
                    if (resumeMs != null) {
                        FilledTonalButton(onClick = { play(target, EmbyPlayChoice(startPositionMs = 0)) }) {
                            Icon(Icons.Rounded.Replay, null)
                            Spacer(Modifier.width(6.dp))
                            Text("从头播放")
                        }
                    }
                    if (target != null) {
                        FilledTonalButton(onClick = { openSheet(target) }) {
                            Icon(Icons.Rounded.Tune, null)
                            Spacer(Modifier.width(6.dp))
                            Text("版本、音轨与字幕")
                        }
                    }
                    FilledTonalIconToggleButton(checked = head.isPlayed, onCheckedChange = { model.toggle(head, played = it, onError = onError) }) {
                        Icon(Icons.Rounded.DoneAll, if (head.isPlayed) "标为未看" else "标为已看")
                    }
                    FilledTonalIconToggleButton(checked = head.isFavorite, onCheckedChange = { model.toggle(head, favorite = it, onError = onError) }) {
                        Icon(if (head.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (head.isFavorite) "取消收藏" else "收藏")
                    }
                }
            }
        }
        val people = head.people.filter { it.type == "Actor" || it.type == "Director" }.take(20)
        if (people.isNotEmpty()) {
            item(key = "cast-title") { SectionTitle("演职员", Modifier.padding(horizontal = titleGutter)) }
            item(key = "cast") {
                LazyRow(contentPadding = PaddingValues(horizontal = gutter), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(people, key = { it.id + it.role }) { p ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(80.dp)) {
                            LetterAvatar(p.name.take(1), size = 64.dp, image = client.personImageUrl(p, withToken = true))
                            Text(p.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                            Text(if (p.type == "Director") "导演" else p.role.orEmpty(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (data.similar.isNotEmpty()) {
            item(key = "similar-title") { SectionTitle("相似内容", Modifier.padding(horizontal = titleGutter)) }
            item(key = "similar") {
                LazyRow(contentPadding = PaddingValues(horizontal = gutter), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(data.similar, key = { "s" + it.id }) { s ->
                        Box(Modifier.width(if (tv) 140.dp else 108.dp)) { EmbyGridCard(s, client) { nav.open(EmbyItemRoute(account.id, s.id, s.name)) } }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(32.dp)) }
    }

    val episodesList: LazyListScope.() -> Unit = {
        if (data.series != null) {
            item(key = "seasons") {
                LazyRow(contentPadding = PaddingValues(horizontal = gutter, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(data.seasons, key = { "season" + it.id }) { season ->
                        val unplayed = season.userData?.unplayedItemCount ?: 0
                        FilterChip(
                            selected = season.id == seasonId,
                            onClick = { model.selectSeason(data.series.id, season.id) },
                            label = { Text(season.name + if (unplayed > 0) "  $unplayed 集未看" else "") },
                            leadingIcon = if (unplayed == 0 && season.isPlayed) ({ Icon(Icons.Rounded.CheckCircle, null, Modifier.size(18.dp)) }) else null,
                            colors = glassChipColors(), border = glassChipBorder(season.id == seasonId),
                        )
                    }
                }
            }
            if (seasonEpisodes.isEmpty()) item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { LoadingIndicator() } }
            itemsIndexed(seasonEpisodes, key = { _, e -> "ep" + e.id }) { epIndex, ep ->
                val pos = ep.userData?.positionMillis ?: 0
                val runtime = ep.runtimeMillis
                val sub = when {
                    ep.isPlayed -> "已看"
                    ep.isResumable && runtime != null -> "看到 ${Fmt.clock(pos)}，共 ${Fmt.runtime((runtime / 60_000).toInt())}"
                    runtime != null -> Fmt.runtime((runtime / 60_000).toInt())
                    else -> null
                }
                // 手机：一季的集数拼成一张玻璃面板
                LibGroupItem(epIndex, seasonEpisodes.size, Modifier.padding(horizontal = gutter - 8.dp)) {
                Box(Modifier.graphicsLayer { alpha = if (ep.isPlayed) .6f else 1f }) {
                    FocusListRow(
                        title = "${ep.indexNumber ?: ""}. ${ep.name}",
                        subtitle = sub,
                        selected = ep.id == target?.id,
                        leading = {
                            if (ep.isPlayed) Icon(Icons.Rounded.Check, "已看")
                            else AsyncImage(
                                client.imageFor(ep, EmbyImageType.Primary, maxWidth = 200, withToken = true), null, contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.clip(RoundedCornerShape(10.dp))),
                            )
                        },
                        onClick = { play(ep, EmbyPlayChoice()) },
                        onLongClick = { model.toggle(ep, played = !ep.isPlayed, onError = onError) },
                        trailing = { IconButton(onClick = { openSheet(ep) }) { Icon(Icons.Rounded.Tune, "版本、音轨与字幕") } },
                    )
                    // 看到一半的集数：缩略图下沿画进度条（设计稿 S15）
                    val pct = (ep.playedPercent ?: 0.0) / 100.0
                    if (ep.isResumable && pct in 0.001..0.999) {
                        LinearProgressIndicator(
                            progress = { pct.toFloat() },
                            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        )
                    }
                }
                }
            }
        }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val backdrop = client.imageFor(head, EmbyImageType.Backdrop, maxWidth = 1600, withToken = true)
        val wide = maxWidth >= 840.dp
        if (!tv) {
            // 手机（设计稿 S15 / S08 v0.7）：这部的封面铺成氛围底，清晰的大图下缘融进去
            AmbientBackdrop(backdrop ?: client.imageFor(head, EmbyImageType.Primary, maxWidth = 600, withToken = true), Modifier.fillMaxSize(), AmbientShade.Deep)
            if (backdrop != null && !wide) HeroImage(backdrop, Modifier.fillMaxWidth().aspectRatio(16f / 10f))
        } else if (backdrop != null) {
            AsyncImage(
                backdrop, null, contentScale = ContentScale.Crop, alpha = if (wide) .35f else .5f,
                modifier = if (wide) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16f / 9f),
            )
            Box(
                (if (wide) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                    .background(Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.surface))),
            )
        }
        val navBottom = if (tv) 0.dp else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        Column(Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (tv) {
                    com.github.mytv.box.ui.components.BackButton(nav::back)
                } else {
                    GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onClick = nav::back, modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 10.dp))
                }
                Text(account.server.name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (wide && data.series != null) {
                Row(Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.weight(.48f).fillMaxHeight(), contentPadding = PaddingValues(top = 24.dp, bottom = navBottom), content = info)
                    LazyColumn(Modifier.weight(.52f).fillMaxHeight(), contentPadding = PaddingValues(bottom = navBottom), content = episodesList)
                }
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = if (backdrop != null && !wide) (if (tv) 120.dp else 136.dp) else 16.dp, bottom = navBottom)) {
                    info.invoke(this)
                    episodesList.invoke(this)
                }
            }
        }
    }
}


// ============================================================================================ 版本、音轨与字幕

private val BITRATES = listOf(
    null to "自动，不超过 120 Mbps",
    60_000_000L to "60 Mbps",
    40_000_000L to "40 Mbps",
    20_000_000L to "20 Mbps",
    10_000_000L to "10 Mbps",
    4_000_000L to "4 Mbps",
    1_500_000L to "1.5 Mbps",
)

/** S15「版本与播放方式」：每个版本标出播放方式，默认选能直接播的最高画质。 */
@Composable
fun EmbyPlaySheet(container: AppContainer, account: EmbyAccount, item: EmbyItem, onDismiss: () -> Unit, onPlay: (EmbyPlayChoice) -> Unit) {
    var bitrate by remember { mutableStateOf<Long?>(null) }
    val info by produceState<Load<EmbyPlaybackInfo>>(Load.Loading, item.id, bitrate) {
        value = runCatching { container.media.embyPlayer.playbackInfo(account, item, EmbyPlayChoice(maxBitrate = bitrate)) }.fold({ Load.Ready(it) }, { Load.failed(it) })
    }
    var sourceId by remember { mutableStateOf<String?>(null) }
    var audio by remember { mutableStateOf<Int?>(null) }
    var subtitle by remember { mutableStateOf<Int?>(null) }
    val tv = LocalIsTv.current
    GlassBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            // 手机（设计稿 `.sheet-t`）：700 / 24 sp 的面板标题
            Text(item.seriesName ?: item.name, style = if (tv) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold))
            val pos = item.userData?.positionMillis?.takeIf { item.isResumable }
            Text(
                listOfNotNull(item.episodeLabel, item.name.takeIf { item.seriesName != null }, item.runtimeMillis?.let { Fmt.runtime((it / 60_000).toInt()) }, pos?.let { "从 ${Fmt.clock(it)} 继续" }).joinToString("，"),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (val s = info) {
                Load.Loading -> Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                is Load.Failed -> Text(s.message, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 24.dp))
                is Load.Ready -> {
                    val versions = s.value.versions
                    val chosen = versions.firstOrNull { it.source.id == sourceId } ?: s.value.preferred ?: versions.firstOrNull()
                    SectionTitle("版本")
                    versions.forEach { v ->
                        // 手机（设计稿 `.ver-opt`）：每个版本一块 22 dp 圆角的半透明底，选中的换成 secondaryContainer
                        val verShape = RoundedCornerShape(22.dp)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().then(
                                if (tv) Modifier else Modifier.padding(vertical = 3.dp).clip(verShape)
                                    .background(if (v == chosen) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .42f), verShape)
                                    .padding(top = 8.dp, bottom = 8.dp, end = 16.dp),
                            ),
                        ) {
                            RadioButton(selected = v == chosen, onClick = { sourceId = v.source.id; audio = null; subtitle = null }, enabled = v.playMethod != null)
                            Column(Modifier.weight(1f)) {
                                Text(v.label, style = MaterialTheme.typography.bodyLarge)
                                Text(EmbyPlayer.describe(v), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(
                                when (v.playMethod) { PlayMethod.DirectPlay -> Icons.Rounded.Bolt; PlayMethod.DirectStream -> Icons.Rounded.SyncAlt; else -> Icons.Rounded.Memory },
                                null, modifier = Modifier.size(18.dp),
                            )
                            Text(EmbyPlayer.methodLabel(v.playMethod), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 4.dp))
                        }
                    }
                    Text("直接串流只换封装、不重新编码；转码由服务器完成，会多花一点起播时间。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
                    SectionTitle("音轨、字幕与码率")
                    val streams = chosen?.source?.mediaStreams.orEmpty()
                    val audios = streams.filter { it.type == "Audio" }
                    val subs = streams.filter { it.type == "Subtitle" }
                    val audioIndex = audio ?: chosen?.source?.defaultAudioStreamIndex ?: audios.firstOrNull { it.isDefault }?.index
                    val subIndex = subtitle ?: chosen?.source?.defaultSubtitleStreamIndex ?: -1
                    // 手机：三行放进一张玻璃面板
                    LibPanel {
                        Picker("音轨", audios.firstOrNull { it.index == audioIndex }?.displayTitle ?: "默认", audios.map { it.index to (it.displayTitle ?: it.codec ?: "音轨 ${it.index}") }, icon = Icons.Rounded.Audiotrack) { audio = it }
                        LibDivider()
                        Picker(
                            "字幕",
                            subs.firstOrNull { it.index == subIndex }?.let { (it.displayTitle ?: it.language ?: "字幕") + if (it.isExternal) " 外挂" else "" } ?: "不加载",
                            listOf(-1 to "不加载") + subs.map { it.index to ((it.displayTitle ?: it.language ?: "字幕 ${it.index}") + if (it.isExternal) " 外挂" else "") },
                            icon = Icons.Rounded.Subtitles,
                        ) { subtitle = it }
                        LibDivider()
                        Picker("最高码率", BITRATES.first { it.first == bitrate }.second, BITRATES.map { (it.first ?: 0L).toInt() to it.second }, icon = Icons.Rounded.Speed) { v -> bitrate = BITRATES.firstOrNull { (it.first ?: 0L).toInt() == v }?.first }
                    }
                    Button(
                        onClick = { onPlay(EmbyPlayChoice(mediaSourceId = chosen?.source?.id, audioStreamIndex = audio, subtitleStreamIndex = subtitle, maxBitrate = bitrate)) },
                        enabled = chosen?.playMethod != null,
                        modifier = Modifier.fillMaxWidth().padding(top = if (tv) 12.dp else 16.dp).then(if (tv) Modifier else Modifier.height(52.dp)),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null)
                        Spacer(Modifier.width(6.dp))
                        Text("播放")
                    }
                }
            }
        }
    }
}

@Composable
private fun Picker(label: String, value: String, options: List<Pair<Int, String>>, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FocusListRow(
            title = label,
            subtitle = value,
            leading = icon?.let { { Icon(it, null) } },
            onClick = { if (options.isNotEmpty()) open = true },
        )
        DropdownMenu(open, { open = false }) {
            options.forEach { (k, v) -> DropdownMenuItem(text = { Text(v) }, onClick = { open = false; onPick(k) }) }
        }
    }
}

// ============================================================================================ 搜索

@Composable
fun EmbySearchScreen(container: AppContainer, nav: Navigator, route: EmbySearchRoute) {
    SessionGate(container, nav, route.accountId, "搜索") { account, client ->
        var query by rememberSaveable { mutableStateOf("") }
        val results by produceState<Load<List<EmbyItem>>?>(null, query) {
            if (query.isBlank()) {
                value = null
                return@produceState
            }
            delay(400)
            value = Load.Loading
            value = runCatching { client.search(query.trim(), limit = 60) }.fold({ Load.Ready(it) }, { Load.failed(it) })
        }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        LibraryPage("在 ${account.server.name} 里搜索", nav::back) { padding ->
            val gutter = horizontalGutter()
            Column(Modifier.fillMaxSize().padding(padding)) {
                LibTextField(
                    query, { query = it }, singleLine = true, placeholder = { Text("片名、剧名") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = gutter).widthIn(max = 720.dp).focusRequester(focus),
                )
                when (val r = results) {
                    null -> Unit
                    Load.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
                    is Load.Failed -> MessageBox(Icons.Rounded.Search, "搜索失败", r.message)
                    is Load.Ready -> if (r.value.isEmpty()) {
                        MessageBox(Icons.Rounded.Search, "没有找到「$query」")
                    } else {
                        LazyVerticalGrid(
                            GridCells.Adaptive(posterMinWidth()), contentPadding = PaddingValues(gutter),
                            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            items(r.value, key = { it.id }) { item -> EmbyGridCard(item, client) { openItem(nav, account, item) } }
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================================ 电视直播

@Composable
fun EmbyLiveScreen(container: AppContainer, nav: Navigator, route: EmbyLiveRoute) {
    SessionGate(container, nav, route.accountId, "电视直播") { account, client ->
        val channels by produceState<Load<List<EmbyItem>>>(Load.Loading) {
            value = runCatching { client.liveChannels().items }.fold({ Load.Ready(it) }, { Load.failed(it) })
        }
        var selected by remember { mutableStateOf<EmbyItem?>(null) }
        val scope = rememberCoroutineScope()
        var error by remember { mutableStateOf<String?>(null) }
        LibraryPage("电视直播", nav::back, subtitle = account.server.name) { padding ->
            when (val c = channels) {
                Load.Loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { LoadingIndicator() }
                is Load.Failed -> MessageBox(Icons.Rounded.LiveTv, "频道列表加载失败", c.message, Modifier.padding(padding))
                is Load.Ready -> ListDetailPanes(showDetail = false, modifier = Modifier.padding(padding), listFraction = .45f, list = {
                    LazyColumn(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) {
                        if (c.value.isEmpty()) item { com.github.mytv.box.ui.library.common.EmptyHint("服务器上没有频道。") }
                        itemsIndexed(c.value, key = { _, ch -> ch.id }) { i, ch ->
                            LibGroupItem(i, c.value.size, Modifier.padding(horizontal = phoneDp(8.dp))) {
                            FocusListRow(
                                title = listOfNotNull(ch.channelNumber, ch.name).joinToString("  "),
                                subtitle = ch.currentProgram?.name?.let { "正在播：$it" },
                                selected = ch.id == selected?.id,
                                leading = { LetterAvatar(ch.name.take(1), image = client.imageFor(ch, EmbyImageType.Primary, maxWidth = 120, withToken = true)) },
                                onClick = {
                                    selected = ch
                                    scope.launch { startPlayback(container, nav, account, ch, EmbyPlayChoice(startPositionMs = 0)) { error = it } }
                                },
                                trailing = { IconButton(onClick = { selected = ch }) { Icon(Icons.Rounded.Tune, "节目单") } },
                            )
                            }
                        }
                    }
                }, detail = {
                    ProgramGuide(client, selected ?: c.value.firstOrNull())
                })
            }
        }
        error?.let { msg ->
            GlassAlertDialog(onDismissRequest = { error = null }, confirmButton = { TextButton(onClick = { error = null }) { Text("知道了") } }, title = { Text("无法播放") }, text = { Text(msg) })
        }
    }
}

@Composable
private fun ProgramGuide(client: EmbyClient, channel: EmbyItem?) {
    if (channel == null) return
    val now = System.currentTimeMillis()
    val programs by produceState<List<EmbyItem>?>(null, channel.id) {
        value = runCatching { client.programs(listOf(channel.id), minStartMillis = now - 6 * 3_600_000L, maxStartMillis = now + 24 * 3_600_000L, limit = 80).items }.getOrDefault(emptyList())
    }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text(channel.name, style = MaterialTheme.typography.titleLarge)
        Text("节目单", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val list = programs
        if (list == null) {
            LoadingIndicator()
        } else if (list.isEmpty()) {
            com.github.mytv.box.ui.library.common.EmptyHint("没有节目单")
        } else {
            LazyColumn {
                items(list, key = { it.id }) { p ->
                    val start = p.startDate?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }
                    val end = p.endDate?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }
                    val airing = start != null && end != null && now in start..end
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).background(if (airing) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent, RoundedCornerShape(8.dp)).padding(8.dp)) {
                        Text(start?.let { java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(it)) } ?: "--:--", modifier = Modifier.width(56.dp))
                        Column {
                            Text(p.name, style = MaterialTheme.typography.bodyMedium)
                            if (airing) Text("正在播出", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}
