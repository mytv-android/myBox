package com.github.mytv.box.ui.records

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import coil3.compose.AsyncImage
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.data.db.VodCollect
import com.github.mytv.box.ui.components.AmbientScaffold
import com.github.mytv.box.ui.components.GlassIconButton
import com.github.mytv.box.ui.mine.GlassChip
import com.github.mytv.box.ui.mine.GlassSearchField
import com.github.mytv.box.ui.navigation.DetailRoute
import com.github.mytv.box.ui.navigation.HomeRoute
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.SectionTitleStyle
import com.github.mytv.box.ui.theme.glass
import com.github.mytv.box.ui.vod.ChangeSourceSheet
import com.github.mytv.box.ui.vod.EmptyState
import com.github.mytv.box.ui.vod.PosterGridSkeleton
import com.github.mytv.box.ui.vod.WidthClass
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.ui.vod.widthClass
import com.github.mytv.box.vod.Pinyin
import com.github.mytv.box.vod.RecordGroups
import com.github.mytv.box.vod.SourceCandidate
import com.github.mytv.box.vod.follow.FollowCheck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

enum class CollectSort(val label: String) { Recent("最近收藏"), Name("片名"), Site("站点") }

/** 收藏类型页签（设计稿 S14）：按详情里的 typeName 分类。 */
enum class CollectKind(val label: String) { All("全部"), Movie("电影"), Series("剧集"), Anime("动漫") }

/** typeName 里有就用它；没有时按角标 / 集数猜，宁可归入「全部」也不乱贴标签。 */
fun collectKind(typeName: String?, remarks: String?, episodeCount: Int): CollectKind {
    val t = typeName.orEmpty()
    return when {
        listOf("动画", "动漫", "番剧", "番", "OVA", "国漫", "日漫").any { t.contains(it) } -> CollectKind.Anime
        listOf("电影", "影片").any { t.contains(it) } -> CollectKind.Movie
        listOf("剧", "电视", "连续", "短剧", "综艺", "纪录").any { t.contains(it) } -> CollectKind.Series
        listOf("更新", "连载", "集").any { remarks.orEmpty().contains(it) } || episodeCount > 1 -> CollectKind.Series
        else -> CollectKind.All
    }
}

data class CollectRow(val collect: VodCollect, val newEpisodes: Int, val exists: Boolean)

class FavoritesViewModel(private val c: AppContainer) : ViewModel() {
    val rows: StateFlow<List<CollectRow>?> = combine(
        c.favorites.observe(),
        c.vodExtras.vodPrefs().observeAll(),
        c.sources.state.map { s -> (s as? ConfigState.Ready)?.config?.sites?.map { it.key }?.toSet() },
    ) { list, prefs, keys ->
        val seen = prefs.associate { RecordGroups.key(it.sourceKey, it.vodId) to it.seenEpisodes }
        list.map { col ->
            CollectRow(
                col, FollowCheck.newEpisodes(col, seen[RecordGroups.key(col.sourceKey, col.vodId)] ?: -1),
                exists = keys == null || col.sourceKey in keys || RecordGroups.isLibrary(col.sourceKey),
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 收藏 → typeName 的补充查询（收藏表里没有 type_name；只在该类型页签被选中时后台补）。 */
    private val typeNames = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val _typeMap = MutableStateFlow<Map<String, String>>(emptyMap())
    val typeMap: StateFlow<Map<String, String>> = _typeMap
    private val typeRequests: MutableSet<String> =
        java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    private val typeGate = Semaphore(3)

    fun ensureTypes(rows: List<CollectRow>) {
        rows.forEach { row ->
            val key = RecordGroups.key(row.collect.sourceKey, row.collect.vodId)
            if (typeNames.containsKey(key) || !typeRequests.add(key)) return@forEach
            viewModelScope.launch {
                val name = typeGate.withPermit {
                    try {
                        withTimeoutOrNull(8_000) { c.vod.detail(row.collect.sourceKey, row.collect.vodId) }?.typeName.orEmpty()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        ""
                    }
                }
                typeNames[key] = name
                _typeMap.value = HashMap(typeNames)
            }
        }
    }

    val checking = c.follow.checking

    fun checkNow() = c.follow.checkNow()
    fun markAllSeen() = viewModelScope.launch { c.follow.markAllSeen() }
    fun setFollow(col: VodCollect, on: Boolean) = viewModelScope.launch { c.follow.setFollow(col, on) }
    fun remove(col: VodCollect) = viewModelScope.launch { c.favorites.remove(col.sourceKey, col.vodId) }
    fun restore(col: VodCollect) = viewModelScope.launch { c.favorites.add(col) }

    /** 失效收藏换到新站点：写回这条收藏（保留追更状态）。 */
    fun rebind(col: VodCollect, cand: SourceCandidate) = viewModelScope.launch {
        c.favorites.remove(col.sourceKey, col.vodId)
        c.favorites.add(
            col.copy(
                id = 0, sourceKey = cand.site.key, vodId = cand.item.vodId, siteName = cand.site.name,
                pic = cand.item.vodPic ?: col.pic, remarks = cand.item.vodRemarks ?: col.remarks,
                episodeCount = cand.detail?.let(FollowCheck::episodeCount) ?: col.episodeCount, hasUpdate = false,
            ),
        )
    }
}

/**
 * 收藏与追更（设计稿 S14 v0.7「手机：收藏」）：氛围底取自有更新的那部（没有就用最近收藏），大标题「收藏」/「追更」；
 * 有更新的追更以「新 N 集」海报行置顶；站点没了的收藏变灰并标「站点已移除 / 找其他站点」，点它进入同名换源，
 * 换到的站点写回收藏。电视保持原来的不透明列表与海报。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FavoritesScreen(container: AppContainer, followOnly: Boolean, open: (NavKey) -> Unit, back: () -> Unit) {
    val vm: FavoritesViewModel = viewModel { FavoritesViewModel(container) }
    val rows by vm.rows.collectAsStateWithLifecycle()
    val checking by vm.checking.collectAsStateWithLifecycle(false)
    val typeMap by vm.typeMap.collectAsStateWithLifecycle(emptyMap())
    val tv = LocalIsTv.current
    val width = widthClass()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var onlyFollow by rememberSaveable { mutableStateOf(followOnly) }
    var kind by rememberSaveable { mutableStateOf(CollectKind.All) }
    var sort by rememberSaveable { mutableStateOf(CollectSort.Recent) }
    var sortMenu by remember { mutableStateOf(false) }
    var headerSortMenu by remember { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var rebind by remember { mutableStateOf<VodCollect?>(null) }

    val all = rows.orEmpty()
    fun kindOf(r: CollectRow): CollectKind =
        collectKind(typeMap[RecordGroups.key(r.collect.sourceKey, r.collect.vodId)], r.collect.remarks, r.collect.episodeCount)
    // 选中类型页签时才去补 typeName（收藏表里没有），避免每次打开收藏都请求一遍
    LaunchedEffect(kind, all) {
        if (kind != CollectKind.All) vm.ensureTypes(all)
    }
    val updates = all.filter { it.collect.follow && it.collect.hasUpdate && (kind == CollectKind.All || kindOf(it) == kind) }
    val list = remember(all, onlyFollow, kind, typeMap, sort, query) {
        all.filter { (!onlyFollow || it.collect.follow) && (kind == CollectKind.All || kindOf(it) == kind) && (query.isBlank() || Pinyin.matches(it.collect.name, query.trim())) }
            .filterNot { it.collect.follow && it.collect.hasUpdate && query.isBlank() }
            .let { l ->
                when (sort) {
                    CollectSort.Recent -> l.sortedByDescending { it.collect.updateTime }
                    CollectSort.Name -> l.sortedBy { it.collect.name }
                    CollectSort.Site -> l.sortedWith(compareBy({ it.collect.siteName }, { -it.collect.updateTime }))
                }
            }
    }

    fun openRow(r: CollectRow) {
        if (r.exists) open(DetailRoute(r.collect.sourceKey, r.collect.vodId, r.collect.name, r.collect.pic)) else rebind = r.collect
    }
    fun remove(col: VodCollect) {
        vm.remove(col)
        scope.launch {
            if (snackbar.showSnackbar("已取消收藏《${col.name}》", actionLabel = "撤销") == SnackbarResult.ActionPerformed) vm.restore(col)
        }
    }

    AmbientScaffold(
        title = if (onlyFollow) "追更" else "收藏",
        subtitle = "跨站点汇总，点开直接回到原站点",
        back = back,
        ambient = updates.firstOrNull { !it.collect.pic.isNullOrBlank() }?.collect?.pic
            ?: all.firstOrNull { !it.collect.pic.isNullOrBlank() }?.collect?.pic,
        actions = {
            Row(Modifier.padding(end = if (tv) 0.dp else 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassIconButton(
                    if (searching) Icons.Rounded.Close else Icons.Rounded.Search, if (searching) "关闭搜索" else "搜索收藏",
                    onClick = { searching = !searching; if (!searching) query = "" },
                )
                if (checking) {
                    Box(Modifier.size(44.dp).glass(CircleShape), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(28.dp)) }
                } else {
                    GlassIconButton(Icons.Rounded.Refresh, "立即检查更新", onClick = vm::checkNow)
                }
                Box {
                    GlassIconButton(Icons.AutoMirrored.Rounded.Sort, "排序", onClick = { sortMenu = true })
                    SortMenu(sortMenu, sort, onPick = { sort = it }, onDismiss = { sortMenu = false })
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val columns = when {
            tv -> GridCells.Adaptive(150.dp)
            width == WidthClass.Compact -> GridCells.Fixed(3)
            else -> GridCells.Adaptive(140.dp)
        }
        when {
            rows == null -> PosterGridSkeleton(Modifier.padding(padding), columns = if (tv) 6 else 3)
            all.isEmpty() -> Box(Modifier.fillMaxSize().padding(padding)) {
                EmptyState(
                    Icons.Rounded.Bookmarks, "还没有收藏", "在详情页点「收藏」，想追的剧再点「追更」，有新集时这里会置顶提醒。",
                    shape = MaterialShapes.Heart,
                    primary = "去首页看看" to { open(HomeRoute) },
                )
            }
            else -> LazyVerticalGrid(
                columns, Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp,
                    top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 32.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (searching) item(span = { GridItemSpan(maxLineSpan) }, key = "search") {
                    val focus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                    GlassSearchField(query, { query = it }, "片名或拼音首字母", Modifier.padding(top = 4.dp).focusRequester(focus))
                }
                item(span = { GridItemSpan(maxLineSpan) }, key = "chips") {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 4.dp).horizontalScroll(rememberScrollState()),
                    ) {
                        GlassChip(kind == CollectKind.All && !onlyFollow, { kind = CollectKind.All; onlyFollow = false }, "全部 ${all.size}")
                        GlassChip(onlyFollow, { onlyFollow = true; kind = CollectKind.All }, "追更 ${all.count { it.collect.follow }}")
                        listOf(CollectKind.Movie, CollectKind.Series, CollectKind.Anime).forEach { k ->
                            GlassChip(kind == k, { kind = k; onlyFollow = false }, k.label)
                        }
                    }
                }
                if (updates.isNotEmpty() && query.isBlank()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "updatesHead") {
                        GridHeader("有更新") {
                            TextButton(onClick = { vm.markAllSeen() }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                                Icon(Icons.Rounded.DoneAll, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("标为已读")
                            }
                        }
                    }
                    if (tv) {
                        items(updates, key = { "u#${it.collect.id}" }, span = { GridItemSpan(maxLineSpan) }) { r ->
                            UpdateRow(r, onClick = { openRow(r) })
                        }
                    } else {
                        // 设计稿 `.shelf`：有更新的追剧排成一行海报，「新 N 集」红标
                        item(span = { GridItemSpan(maxLineSpan) }, key = "updatesShelf") {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(updates, key = { "u#${it.collect.id}" }) { r -> UpdatePoster(r, onClick = { openRow(r) }) }
                            }
                        }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }, key = "allHead") {
                        GridHeader(if (onlyFollow) "全部追更" else "全部收藏") {
                            Box {
                                TextButton(onClick = { headerSortMenu = true }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                                    Text(sort.label); Icon(Icons.Rounded.ExpandMore, null, Modifier.size(18.dp))
                                }
                                SortMenu(headerSortMenu, sort, onPick = { sort = it }, onDismiss = { headerSortMenu = false })
                            }
                        }
                    }
                }
                if (list.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        if (query.isNotBlank()) "没有找到「$query」。"
                        else if (onlyFollow) "还没有追更的剧。在详情页点「追更」即可。"
                        else if (kind != CollectKind.All) "没有${kind.label}类的收藏。"
                        else "没有其他收藏。",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
                items(list, key = { it.collect.id }) { r ->
                    CollectCard(r, onClick = { openRow(r) }, onRemove = { remove(r.collect) }, onFollow = { vm.setFollow(r.collect, !r.collect.follow) }, onRebind = { rebind = r.collect })
                }
            }
        }
    }

    rebind?.let { col ->
        ChangeSourceSheet(
            container, name = col.name, year = null, siteKey = col.sourceKey, vodId = col.vodId, current = null, record = null,
            onPlay = { cand -> rebind = null; vm.rebind(col, cand); open(DetailRoute(cand.site.key, cand.item.vodId, cand.item.vodName, cand.item.vodPic ?: col.pic)) },
            onDetail = { cand -> rebind = null; vm.rebind(col, cand); open(DetailRoute(cand.site.key, cand.item.vodId, cand.item.vodName, cand.item.vodPic ?: col.pic)) },
            onDismiss = { rebind = null },
        )
    }
}

@Composable
private fun SortMenu(expanded: Boolean, sort: CollectSort, onPick: (CollectSort) -> Unit, onDismiss: () -> Unit) {
    DropdownMenu(expanded, onDismissRequest = onDismiss) {
        CollectSort.entries.forEach { s ->
            DropdownMenuItem(
                text = { Text(s.label) },
                trailingIcon = if (s == sort) ({ Icon(Icons.Rounded.Check, "当前排序") }) else null,
                onClick = { onPick(s); onDismiss() },
            )
        }
    }
}

/** 网格里的分区标题（设计稿 `.row-head`）：粗体标题，右边放动作。 */
@Composable
private fun GridHeader(title: String, trailing: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = SectionTitleStyle, modifier = Modifier.weight(1f), maxLines = 1)
        trailing()
    }
}

/** 有更新的追剧海报（设计稿 `.shelf .card`）：左上「新 N 集」红标，底部角标是最新进度，下面片名与「站点，时间」。 */
@Composable
private fun UpdatePoster(r: CollectRow, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.width(112.dp).tvFocus(shape).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(shape).background(c.surfaceContainerHigh)) {
            if (!r.collect.pic.isNullOrBlank()) AsyncImage(r.collect.pic, r.collect.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(Icons.Rounded.Movie, null, Modifier.align(Alignment.Center), tint = c.onSurfaceVariant)
            Surface(color = c.error, shape = RoundedCornerShape(6.dp), modifier = Modifier.align(Alignment.TopStart).padding(6.dp)) {
                Text(
                    "新 ${r.newEpisodes.coerceAtLeast(1)} 集", color = c.onError, style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
            PosterRemark(r.collect.remarks?.takeIf(String::isNotBlank) ?: "共 ${r.collect.episodeCount} 集", Modifier.align(Alignment.BottomCenter))
        }
        Text(r.collect.name, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        val sub = listOfNotNull(
            r.collect.siteName.takeIf(String::isNotBlank),
            r.collect.lastCheck.takeIf { it > 0 }?.let { RecordGroups.timeLabel(it, System.currentTimeMillis()) },
        ).joinToString("，")
        if (sub.isNotEmpty()) {
            Text(sub, style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp), color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 海报底部的角标文字（设计稿 `.poster .remark`）：黑色渐隐上的白字。 */
@Composable
private fun PosterRemark(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .65f))))) {
        Text(
            text, color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 16.dp, bottom = 6.dp),
        )
    }
}

/** 电视上的「有更新」行（保持原来的不透明列表）。 */
@Composable
private fun UpdateRow(r: CollectRow, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Surface(onClick = onClick, shape = shape, color = c.surfaceContainerLow, modifier = Modifier.fillMaxWidth().tvFocus(shape, 1.02f)) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(48.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(c.surfaceContainerHigh)) {
                if (!r.collect.pic.isNullOrBlank()) AsyncImage(r.collect.pic, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = c.error, shape = RoundedCornerShape(6.dp)) {
                        Text("新 ${r.newEpisodes} 集", color = c.onError, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(r.collect.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val sub = listOfNotNull(
                    r.collect.remarks?.takeIf(String::isNotBlank) ?: "共 ${r.collect.episodeCount} 集",
                    r.collect.siteName.takeIf(String::isNotBlank),
                    r.collect.lastCheck.takeIf { it > 0 }?.let { RecordGroups.timeLabel(it, System.currentTimeMillis()) },
                ).joinToString("，")
                Text(sub, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Rounded.NotificationsActive, null, tint = c.primary)
        }
    }
}

/**
 * 收藏海报（设计稿 `.b7-grid .card`）：手机左上角是站点标签（`.src-tag`），站点没了时换成「站点已移除」、
 * 底部写「找其他站点」、整张变灰、片名用次要色；追更中的右上角是主色铃铛。电视保持原来的底部站点名。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CollectCard(r: CollectRow, onClick: () -> Unit, onRemove: () -> Unit, onFollow: () -> Unit, onRebind: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val tv = LocalIsTv.current
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val siteName = r.collect.siteName.ifBlank { r.collect.sourceKey }
    Box {
        Column(
            Modifier.onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyUp && e.key == Key.Menu) { menu = true; true } else false },
        ) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(2f / 3f).tvFocus(shape).clip(shape)
                    .combinedClickable(onClick = onClick, onLongClick = { menu = true })
                    .background(c.surfaceContainerHigh),
            ) {
                Box(Modifier.fillMaxSize().alpha(if (r.exists) 1f else .45f)) {
                    if (!r.collect.pic.isNullOrBlank()) AsyncImage(r.collect.pic, r.collect.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    else Icon(Icons.Rounded.Movie, null, tint = c.onSurfaceVariant, modifier = Modifier.align(Alignment.Center))
                }
                if (tv) {
                    PosterRemark(siteName, Modifier.align(Alignment.BottomCenter))
                } else {
                    Surface(
                        color = if (r.exists) Color.Black.copy(alpha = .5f) else c.errorContainer,
                        contentColor = if (r.exists) Color.White else c.onErrorContainer,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
                    ) {
                        Text(
                            if (r.exists) siteName else "站点已移除", style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                    if (!r.exists) PosterRemark("找其他站点", Modifier.align(Alignment.BottomCenter))
                    else r.collect.remarks?.takeIf(String::isNotBlank)?.let { PosterRemark(it, Modifier.align(Alignment.BottomCenter)) }
                }
                if (r.collect.follow) {
                    Icon(
                        Icons.Rounded.NotificationsActive, "追更中", tint = Color.White,
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).background(c.primary, CircleShape).padding(3.dp),
                    )
                }
            }
            if (tv && !r.exists) {
                Text("站点已移除 · 找其他站点", style = MaterialTheme.typography.labelSmall, color = c.error, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
            }
            Text(
                r.collect.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (r.exists) c.onSurface else c.onSurfaceVariant,
                modifier = Modifier.padding(top = if (tv && !r.exists) 0.dp else 6.dp),
            )
        }
        DropdownMenu(menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(if (r.collect.follow) "取消追更" else "追更") },
                leadingIcon = { Icon(if (r.collect.follow) Icons.Rounded.NotificationsNone else Icons.Rounded.NotificationsActive, null) },
                onClick = { menu = false; onFollow() },
            )
            DropdownMenuItem(text = { Text("换个站点") }, leadingIcon = { Icon(Icons.Rounded.SwapHoriz, null) }, onClick = { menu = false; onRebind() })
            DropdownMenuItem(text = { Text("取消收藏") }, leadingIcon = { Icon(Icons.Rounded.BookmarkRemove, null) }, onClick = { menu = false; onRemove() })
        }
    }
}
