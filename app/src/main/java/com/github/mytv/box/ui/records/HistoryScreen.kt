package com.github.mytv.box.ui.records

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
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
import com.github.mytv.box.data.db.VodRecord
import com.github.mytv.box.ui.components.AmbientScaffold
import com.github.mytv.box.ui.components.GlassAlertDialog
import com.github.mytv.box.ui.components.GlassIconButton
import com.github.mytv.box.ui.mine.DateHeader
import com.github.mytv.box.ui.mine.GlassChip
import com.github.mytv.box.ui.navigation.DetailRoute
import com.github.mytv.box.ui.navigation.DownloadsRoute
import com.github.mytv.box.ui.navigation.LibraryRoute
import com.github.mytv.box.ui.navigation.LocalDataRoute
import com.github.mytv.box.ui.navigation.SearchQueryRoute
import com.github.mytv.box.ui.navigation.VodPlayerRoute
import com.github.mytv.box.ui.theme.GlassLevel
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.glass
import com.github.mytv.box.ui.theme.glassPrimary
import com.github.mytv.box.ui.theme.glassSegment
import com.github.mytv.box.ui.vod.EmptyState
import com.github.mytv.box.ui.vod.ListSkeleton
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.vod.RecordGroups
import com.github.mytv.box.vod.db.VodPref
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 历史筛选：全部 / 未看完 / 某个站点。 */
sealed interface HistoryFilter {
    data object All : HistoryFilter
    data object Unfinished : HistoryFilter
    data class Site(val key: String, val name: String) : HistoryFilter
}

/** 历史行展开后的一集进度（设计稿 S14：同一部剧只留最近一条，展开看各集）。 */
data class EpisodeProgress(val index: Int, val name: String, val positionMs: Long)

class HistoryViewModel(private val c: AppContainer) : ViewModel() {
    /** 正在等待撤销的删除：5 秒后真正删除。 */
    private val pending = MutableStateFlow<Set<Long>>(emptySet())

    val records: StateFlow<List<VodRecord>?> = combine(c.history.observe(), pending) { list, p -> list.filter { it.id !in p } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val siteKeys: StateFlow<Set<String>?> = c.sources.state.map { s -> (s as? ConfigState.Ready)?.config?.sites?.map { it.key }?.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 展开的历史行 → 该剧各集已保存的进度。 */
    private val _episodes = MutableStateFlow<Map<Long, List<EpisodeProgress>>>(emptyMap())
    val episodes: StateFlow<Map<Long, List<EpisodeProgress>>> = _episodes
    private val requested: MutableSet<Long> =
        java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Long, Boolean>())

    /** 读取同一部剧各集的播放进度（cache 表按 flag + 集序号分别保存）。 */
    fun loadEpisodes(r: VodRecord) {
        if (_episodes.value.containsKey(r.id) || !requested.add(r.id)) return
        viewModelScope.launch {
            val detail = try {
                withTimeoutOrNull(10_000) { c.vod.detail(r.sourceKey, r.vodId) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            val list = detail?.let { d ->
                val line = d.lines.firstOrNull { it.flag == r.flag } ?: d.lines.firstOrNull { r.flag.isBlank() } ?: d.lines.firstOrNull()
                line?.let { playLine ->
                    val saved = c.history.positions(r.sourceKey, r.vodId, playLine.flag, playLine.episodes.size)
                    playLine.episodes.mapIndexedNotNull { i, ep ->
                        val ms = if (i == r.episodeIndex) r.positionMs else saved[i] ?: 0
                        if (ms > 0 || i == r.episodeIndex) {
                            EpisodeProgress(i, ep.name.ifBlank { "第 ${i + 1} 集" }, ms)
                        } else {
                            null
                        }
                    }
                }
            }.orEmpty()
            _episodes.update { it + (r.id to list) }
        }
    }

    private val prefs = c.vodExtras.vodPrefs()

    fun stage(ids: Set<Long>) = pending.update { it + ids }
    fun undo(ids: Set<Long>) = pending.update { it - ids }

    /** 删除连同这一集的播放进度一起清掉。 */
    fun commit(records: List<VodRecord>) {
        viewModelScope.launch {
            records.forEach { c.history.clearPosition(it.sourceKey, it.vodId, it.flag, it.episodeIndex) }
            c.history.delete(records.map { it.id })
            pending.update { it - records.map { r -> r.id }.toSet() }
        }
    }

    /** 「移出继续观看」只隐藏卡片、保留进度。 */
    fun hide(records: List<VodRecord>) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            records.forEach { r ->
                val p = prefs.get(r.sourceKey, r.vodId) ?: VodPref(r.sourceKey, r.vodId)
                prefs.upsert(p.copy(hiddenAt = now))
            }
        }
    }

    fun unhide(records: List<VodRecord>) {
        viewModelScope.launch {
            records.forEach { r -> prefs.get(r.sourceKey, r.vodId)?.let { prefs.upsert(it.copy(hiddenAt = 0)) } }
        }
    }

    fun clearAll(withProgress: Boolean) = viewModelScope.launch { c.backup.clearHistory(withProgress) }
}

/**
 * 观看历史（设计稿 S14 v0.7「手机：观看历史，多选」）：氛围底取自最近一条记录的封面，大标题「观看历史」；
 * 按日期分组，每组一张玻璃面板；长按进入多选，顶栏换成主色玻璃的选择态，底部是厚玻璃操作条；
 * 删除 5 秒内可撤销；电视上按菜单键弹出「删除 / 移出继续观看」，保持原来的不透明列表。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistoryScreen(container: AppContainer, open: (NavKey) -> Unit, back: () -> Unit) {
    val vm: HistoryViewModel = viewModel { HistoryViewModel(container) }
    val records by vm.records.collectAsStateWithLifecycle()
    val siteKeys by vm.siteKeys.collectAsStateWithLifecycle()
    val episodeMap by vm.episodes.collectAsStateWithLifecycle()
    val tv = LocalIsTv.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var filter by remember { mutableStateOf<HistoryFilter>(HistoryFilter.All) }
    var selection by rememberSaveable { mutableStateOf(emptySet<Long>()) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(emptySet<Long>()) }
    var confirmClear by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    val all = records.orEmpty()
    val sites = remember(all) { all.groupBy { it.sourceKey }.map { (k, v) -> HistoryFilter.Site(k, v.first().siteName.ifBlank { k }) }.take(8) }
    val shown = remember(all, filter) {
        when (val f = filter) {
            HistoryFilter.All -> all
            HistoryFilter.Unfinished -> all.filter { !it.finished }
            is HistoryFilter.Site -> all.filter { it.sourceKey == f.key }
        }
    }
    val now = remember(all) { System.currentTimeMillis() }
    val groups = remember(shown, now) { RecordGroups.group(shown, now) }

    fun exists(r: VodRecord) = siteKeys == null || r.sourceKey in siteKeys.orEmpty()
    fun openRecord(r: VodRecord) = when {
        RecordGroups.isDownload(r.sourceKey) -> open(DownloadsRoute)
        RecordGroups.isLibrary(r.sourceKey) -> open(LibraryRoute)
        !exists(r) -> open(SearchQueryRoute(r.vodName))
        else -> open(DetailRoute(r.sourceKey, r.vodId, r.vodName, r.vodPic))
    }
    fun resume(r: VodRecord) = when {
        RecordGroups.isDownload(r.sourceKey) -> open(DownloadsRoute)
        RecordGroups.isLibrary(r.sourceKey) -> open(LibraryRoute)
        !exists(r) -> open(SearchQueryRoute(r.vodName))
        else -> open(VodPlayerRoute(r.sourceKey, r.vodId, r.vodName, r.vodPic, r.flag, r.episodeIndex))
    }
    fun exitSelection() {
        selecting = false
        selection = emptySet()
    }
    fun delete(list: List<VodRecord>) {
        if (list.isEmpty()) return
        val ids = list.map { it.id }.toSet()
        vm.stage(ids)
        exitSelection()
        scope.launch {
            val result = withTimeoutOrNull(5_000) {
                snackbar.showSnackbar("已删除 ${list.size} 条，连同播放进度", actionLabel = "撤销", duration = SnackbarDuration.Indefinite)
            }
            if (result == SnackbarResult.ActionPerformed) vm.undo(ids) else {
                snackbar.currentSnackbarData?.dismiss()
                vm.commit(list)
            }
        }
    }
    fun hide(list: List<VodRecord>) {
        if (list.isEmpty()) return
        vm.hide(list)
        exitSelection()
        scope.launch {
            val r = snackbar.showSnackbar("已移出继续观看 ${list.size} 部，进度保留", actionLabel = "撤销", duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) vm.unhide(list)
        }
    }

    // 多选时返回键先退出选择态
    BackHandler(enabled = selecting) { exitSelection() }

    val selectionBar: (@Composable () -> Unit)? = if (selecting) {
        {
            SelectionBar(
                count = selection.size,
                onClose = ::exitSelection,
                onSelectAll = {
                    val ids = shown.map { it.id }.toSet()
                    selection = if (selection.containsAll(ids)) emptySet() else ids
                },
            )
        }
    } else {
        null
    }

    AmbientScaffold(
        title = "观看历史",
        subtitle = if (all.isEmpty()) null else "${all.size} 条，记录只保存在这台设备",
        back = back,
        ambient = all.firstOrNull { !it.vodPic.isNullOrBlank() }?.vodPic,
        actions = {
            Box(Modifier.padding(end = if (tv) 0.dp else 12.dp)) {
                GlassIconButton(Icons.Rounded.MoreVert, "更多", onClick = { menu = true })
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    if (!tv) DropdownMenuItem(text = { Text("多选") }, leadingIcon = { Icon(Icons.Rounded.Check, null) }, onClick = { menu = false; selecting = true })
                    DropdownMenuItem(text = { Text("清空历史") }, leadingIcon = { Icon(Icons.Rounded.DeleteSweep, null) }, onClick = { menu = false; confirmClear = true })
                    DropdownMenuItem(text = { Text("本机数据与备份") }, leadingIcon = { Icon(Icons.Rounded.Storage, null) }, onClick = { menu = false; open(LocalDataRoute) })
                }
            }
        },
        topBar = selectionBar,
        bottomBar = {
            if (selecting) {
                SelectionActions(
                    count = selection.size,
                    onHide = { hide(all.filter { it.id in selection }) },
                    onDelete = { delete(all.filter { it.id in selection }) },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        when {
            records == null -> Box(Modifier.fillMaxSize().padding(padding)) { ListSkeleton(rows = 8) }
            all.isEmpty() -> Box(Modifier.fillMaxSize().padding(padding)) {
                EmptyState(
                    Icons.Rounded.History, "还没有观看记录", "看过的片子会按日期出现在这里，记录只保存在这台设备。",
                    shape = MaterialShapes.Clover4Leaf,
                )
            }
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
            ) {
                item(key = "chips") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                        item { GlassChip(filter == HistoryFilter.All, { filter = HistoryFilter.All }, "全部 ${all.size}") }
                        item { GlassChip(filter == HistoryFilter.Unfinished, { filter = HistoryFilter.Unfinished }, "未看完") }
                        items(sites, key = { it.key }) { s ->
                            GlassChip(filter == s, { filter = if (filter == s) HistoryFilter.All else s }, s.name)
                        }
                    }
                }
                if (shown.isEmpty()) item(key = "none") {
                    Text("这个筛选下没有记录。", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
                }
                groups.forEach { (group, list) ->
                    item(key = "h#${group.name}") { DateHeader(group.label, Modifier.padding(horizontal = 16.dp)) }
                    itemsIndexed(list, key = { _, r -> r.id }) { i, r ->
                        HistoryRow(
                            r, now, exists = exists(r) || RecordGroups.isLibrary(r.sourceKey) || RecordGroups.isDownload(r.sourceKey),
                            selecting = selecting, selected = r.id in selection,
                            expanded = r.id in expanded,
                            episodes = episodeMap[r.id],
                            onClick = {
                                if (selecting) selection = if (r.id in selection) selection - r.id else selection + r.id
                                else openRecord(r)
                            },
                            onLongClick = if (tv) null else ({ selecting = true; selection = selection + r.id }),
                            onPlay = { resume(r) },
                            onToggleExpand = {
                                expanded = if (r.id in expanded) expanded - r.id else expanded + r.id
                                if (r.id in expanded) vm.loadEpisodes(r)
                            },
                            onDelete = { delete(listOf(r)) },
                            onHide = { hide(listOf(r)) },
                            // 每个日期分组拼成一张玻璃面板；电视保持原来的透明行
                            modifier = Modifier.padding(horizontal = if (tv) 8.dp else 16.dp)
                                .then(if (tv) Modifier else Modifier.glassSegment(i, list.size)),
                        )
                    }
                }
                if (tv) item {
                    Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        com.github.mytv.box.ui.home.KeyHint("OK", "打开详情")
                        com.github.mytv.box.ui.home.KeyHint("菜单", "删除 / 移出继续观看")
                    }
                }
            }
        }
    }

    if (confirmClear) {
        var withProgress by remember { mutableStateOf(true) }
        GlassAlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空观看历史？") },
            text = {
                Column {
                    Text("共 ${all.size} 条。收藏和追更不受影响。")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(withProgress, { withProgress = it })
                        Text("同时清除播放进度")
                    }
                }
            },
            confirmButton = { TextButton(onClick = { confirmClear = false; vm.clearAll(withProgress) }) { Text("清空") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } },
        )
    }
}

/** 多选顶栏（设计稿 `.b7-selbar.glass.pri`）：主色玻璃胶囊，关闭、「已选 N 项」、全选当前筛选。 */
@Composable
private fun SelectionBar(count: Int, onClose: () -> Unit, onSelectAll: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().windowInsetsPadding(TopAppBarDefaults.windowInsets)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .height(60.dp).glassPrimary(CircleShape).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "退出多选", tint = c.onPrimaryContainer) }
        Text(
            "已选 $count 项", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            color = c.onPrimaryContainer, modifier = Modifier.weight(1f).padding(start = 4.dp),
        )
        IconButton(onClick = onSelectAll) { Icon(Icons.Rounded.SelectAll, "全选当前筛选", tint = c.onPrimaryContainer) }
    }
}

/** 多选操作条（设计稿 `.b7-actbar`）：浮在底部的厚玻璃卡片，tonal「移出继续观看」+ 实心「删除 N 项」，下面一行说明可撤销。 */
@Composable
private fun SelectionActions(count: Int, onHide: () -> Unit, onDelete: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars)
            .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
            .glass(RoundedCornerShape(28.dp), GlassLevel.Thick)
            .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = onHide, enabled = count > 0, modifier = Modifier.weight(1f).height(48.dp)) {
                Icon(Icons.Rounded.PlaylistRemove, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("移出继续观看", maxLines = 1)
            }
            Button(onClick = onDelete, enabled = count > 0, modifier = Modifier.weight(1f).height(48.dp)) {
                Icon(Icons.Rounded.Delete, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("删除 $count 项", maxLines = 1)
            }
        }
        Text("删除后 5 秒内可撤销", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * 历史行（设计稿 `.b7-hrow`）：手机是横版缩略图（底部进度条，多选时左上角选中标记、选中描边），
 * 片名、进度说明、站点标签与时间；电视保持原来的竖版小封面与进度条。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryRow(
    r: VodRecord,
    now: Long,
    exists: Boolean,
    selecting: Boolean,
    selected: Boolean,
    expanded: Boolean,
    episodes: List<EpisodeProgress>?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    onPlay: () -> Unit,
    onToggleExpand: () -> Unit,
    onDelete: () -> Unit,
    onHide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    val tv = LocalIsTv.current
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Box(modifier) {
        Column(Modifier.fillMaxWidth().padding(vertical = if (tv) 2.dp else 0.dp)) {
            Row(
                Modifier.fillMaxWidth()
                    .onPreviewKeyEvent { e ->
                        if (e.type == KeyEventType.KeyUp && e.key == Key.Menu) { menu = true; true } else false
                    }
                    .tvFocus(shape, 1.02f)
                    .clip(shape)
                    .background(if (selected && tv) c.secondaryContainer else Color.Transparent)
                    .combinedClickable(onClick = onClick, onLongClick = onLongClick ?: { menu = true })
                    .padding(horizontal = 12.dp, vertical = if (tv) 8.dp else 10.dp)
                    .alpha(if (exists) 1f else .55f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HistoryThumb(r, tv, selecting, selected)
                Spacer(Modifier.width(if (tv) 12.dp else 14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        r.vodName, style = MaterialTheme.typography.titleSmall.copy(fontSize = if (tv) 14.sp else 15.sp),
                        fontWeight = if (tv) null else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(RecordGroups.progressLine(r), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            color = if (!exists) c.errorContainer else c.surfaceContainerHighest.copy(alpha = if (tv) 1f else .6f),
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                if (!exists) "站点已移除" else r.siteName.ifBlank { r.sourceKey },
                                style = MaterialTheme.typography.labelSmall, color = if (!exists) c.onErrorContainer else c.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(RecordGroups.timeLabel(r.updateTime, now), style = MaterialTheme.typography.labelSmall, color = c.outline, maxLines = 1)
                    }
                    if (tv && r.durationMs > 0 && !r.finished) {
                        LinearProgressIndicator(
                            progress = { (r.positionMs.toFloat() / r.durationMs).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(.6f).padding(top = 4.dp).height(3.dp), drawStopIndicator = {},
                        )
                    }
                }
                if (!selecting) {
                    IconButton(onClick = onToggleExpand, modifier = Modifier.tvFocus(CircleShape)) {
                        Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (expanded) "收起各集进度" else "展开各集进度")
                    }
                    IconButton(onClick = onPlay, modifier = Modifier.tvFocus(CircleShape)) {
                        Icon(Icons.Rounded.PlayArrow, if (exists) "继续播放" else "找其他站点")
                    }
                }
            }
            if (expanded) {
                Column(Modifier.fillMaxWidth().padding(start = if (tv) 92.dp else 138.dp, end = 20.dp, bottom = 10.dp)) {
                    if (episodes == null) {
                        Text("正在读取各集进度…", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    } else if (episodes.isEmpty()) {
                        Text("没有其它集的播放进度。", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    } else {
                        episodes.forEach { ep ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(ep.name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    if (ep.positionMs > 0) RecordGroups.clock(ep.positionMs) else "未开始",
                                    style = MaterialTheme.typography.labelSmall, color = if (ep.index == r.episodeIndex) c.primary else c.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
        DropdownMenu(menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("移出继续观看") }, leadingIcon = { Icon(Icons.Rounded.PlaylistRemove, null) }, onClick = { menu = false; onHide() })
            DropdownMenuItem(text = { Text("删除") }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = { menu = false; onDelete() })
        }
    }
}

/** 历史缩略图：手机横版 16:9（设计稿 `.poster.land`），底部一条进度，多选时左上角是选中标记；电视保持竖版小封面。 */
@Composable
private fun HistoryThumb(r: VodRecord, tv: Boolean, selecting: Boolean, selected: Boolean) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(if (tv) 10.dp else 12.dp)
    Box(
        Modifier.width(if (tv) 56.dp else 112.dp).aspectRatio(if (tv) 2f / 3f else 16f / 9f)
            .clip(shape).background(c.surfaceContainerHigh)
            .then(if (selected) Modifier.border(2.dp, c.primary, shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (!r.vodPic.isNullOrBlank()) AsyncImage(r.vodPic, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Icon(Icons.Rounded.Movie, null, tint = c.onSurfaceVariant)
        if (!tv && r.durationMs > 0 && !r.finished) {
            val fraction = (r.positionMs.toFloat() / r.durationMs).coerceIn(0f, 1f)
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.Black.copy(alpha = .35f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(c.primary))
            }
        }
        if (selecting) {
            Box(
                Modifier.align(Alignment.TopStart).padding(6.dp).size(22.dp)
                    .background(if (selected) c.primary else Color.Black.copy(alpha = .3f), CircleShape)
                    .border(1.5.dp, if (selected) c.primary else Color.White.copy(alpha = .85f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) Icon(Icons.Rounded.Check, null, Modifier.size(16.dp), tint = c.onPrimary)
            }
        }
    }
}
