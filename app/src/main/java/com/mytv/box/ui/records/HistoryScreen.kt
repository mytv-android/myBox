package com.mytv.box.ui.records

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import coil3.compose.AsyncImage
import com.mytv.box.AppContainer
import com.mytv.box.data.ConfigState
import com.mytv.box.data.db.VodRecord
import com.mytv.box.ui.components.BackButton
import com.mytv.box.ui.navigation.DetailRoute
import com.mytv.box.ui.navigation.DownloadsRoute
import com.mytv.box.ui.navigation.LibraryRoute
import com.mytv.box.ui.navigation.LocalDataRoute
import com.mytv.box.ui.navigation.SearchQueryRoute
import com.mytv.box.ui.navigation.VodPlayerRoute
import com.mytv.box.ui.theme.LocalIsTv
import com.mytv.box.ui.vod.EmptyState
import com.mytv.box.ui.vod.ListSkeleton
import com.mytv.box.ui.vod.tvFocus
import com.mytv.box.vod.RecordGroups
import com.mytv.box.vod.db.VodPref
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

class HistoryViewModel(private val c: AppContainer) : ViewModel() {
    /** 正在等待撤销的删除：5 秒后真正删除。 */
    private val pending = MutableStateFlow<Set<Long>>(emptySet())

    val records: StateFlow<List<VodRecord>?> = combine(c.history.observe(), pending) { list, p -> list.filter { it.id !in p } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val siteKeys: StateFlow<Set<String>?> = c.sources.state.map { s -> (s as? ConfigState.Ready)?.config?.sites?.map { it.key }?.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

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

/** 观看历史（设计稿 S14）：按日期分组；长按进入多选；删除 5 秒内可撤销；电视上按菜单键弹出操作。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistoryScreen(container: AppContainer, open: (NavKey) -> Unit, back: () -> Unit) {
    val vm: HistoryViewModel = viewModel { HistoryViewModel(container) }
    val records by vm.records.collectAsStateWithLifecycle()
    val siteKeys by vm.siteKeys.collectAsStateWithLifecycle()
    val tv = LocalIsTv.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var filter by remember { mutableStateOf<HistoryFilter>(HistoryFilter.All) }
    var selection by rememberSaveable { mutableStateOf(emptySet<Long>()) }
    var selecting by rememberSaveable { mutableStateOf(false) }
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
    fun delete(list: List<VodRecord>) {
        if (list.isEmpty()) return
        val ids = list.map { it.id }.toSet()
        vm.stage(ids)
        selecting = false
        selection = emptySet()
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
        selecting = false
        selection = emptySet()
        scope.launch {
            val r = snackbar.showSnackbar("已移出继续观看 ${list.size} 部，进度保留", actionLabel = "撤销", duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) vm.unhide(list)
        }
    }

    Scaffold(
        topBar = {
            if (selecting) {
                TopAppBar(
                    title = { Text("已选 ${selection.size} 项") },
                    navigationIcon = { IconButton(onClick = { selecting = false; selection = emptySet() }) { Icon(Icons.Rounded.Close, "退出多选") } },
                    actions = {
                        IconButton(onClick = {
                            val ids = shown.map { it.id }.toSet()
                            selection = if (selection.containsAll(ids)) emptySet() else ids
                        }) { Icon(Icons.Rounded.SelectAll, "全选当前筛选") }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text("观看历史") },
                    navigationIcon = { BackButton(back) },
                    actions = {
                        Box {
                            IconButton(onClick = { menu = true }, modifier = Modifier.tvFocus(CircleShape)) { Icon(Icons.Rounded.MoreVert, "更多") }
                            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                                if (!tv) DropdownMenuItem(text = { Text("多选") }, leadingIcon = { Icon(Icons.Rounded.Check, null) }, onClick = { menu = false; selecting = true })
                                DropdownMenuItem(text = { Text("清空历史") }, leadingIcon = { Icon(Icons.Rounded.DeleteSweep, null) }, onClick = { menu = false; confirmClear = true })
                                DropdownMenuItem(text = { Text("本机数据与备份") }, leadingIcon = { Icon(Icons.Rounded.Storage, null) }, onClick = { menu = false; open(LocalDataRoute) })
                            }
                        }
                    },
                )
            }
        },
        bottomBar = {
            if (selecting) {
                BottomAppBar {
                    TextButton(onClick = { hide(all.filter { it.id in selection }) }, enabled = selection.isNotEmpty(), modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.PlaylistRemove, null); Spacer(Modifier.width(6.dp)); Text("移出继续观看")
                    }
                    TextButton(onClick = { delete(all.filter { it.id in selection }) }, enabled = selection.isNotEmpty(), modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Delete, null); Spacer(Modifier.width(6.dp)); Text("删除 ${selection.size} 项")
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when {
                records == null -> ListSkeleton(rows = 8)
                all.isEmpty() -> EmptyState(
                    Icons.Rounded.History, "还没有观看记录", "看过的片子会按日期出现在这里，记录只保存在这台设备。",
                    shape = MaterialShapes.Clover4Leaf,
                )
                else -> {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                        item { FilterChip(filter == HistoryFilter.All, { filter = HistoryFilter.All }, { Text("全部 ${all.size}") }, Modifier.tvFocus(RoundedCornerShape(8.dp))) }
                        item { FilterChip(filter == HistoryFilter.Unfinished, { filter = HistoryFilter.Unfinished }, { Text("未看完") }, Modifier.tvFocus(RoundedCornerShape(8.dp))) }
                        items(sites, key = { it.key }) { s ->
                            FilterChip(filter == s, { filter = if (filter == s) HistoryFilter.All else s }, { Text(s.name, maxLines = 1) }, Modifier.tvFocus(RoundedCornerShape(8.dp)))
                        }
                    }
                    if (shown.isEmpty()) {
                        Text("这个筛选下没有记录。", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
                    }
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                        groups.forEach { (group, list) ->
                            item(key = "h#${group.name}") {
                                Text(group.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp))
                            }
                            items(list, key = { it.id }) { r ->
                                HistoryRow(
                                    r, now, exists = exists(r) || RecordGroups.isLibrary(r.sourceKey) || RecordGroups.isDownload(r.sourceKey),
                                    selecting = selecting, selected = r.id in selection,
                                    onClick = {
                                        if (selecting) selection = if (r.id in selection) selection - r.id else selection + r.id
                                        else openRecord(r)
                                    },
                                    onLongClick = if (tv) null else ({ selecting = true; selection = selection + r.id }),
                                    onPlay = { resume(r) },
                                    onDelete = { delete(listOf(r)) },
                                    onHide = { hide(listOf(r)) },
                                )
                            }
                        }
                        if (tv) item {
                            Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                com.mytv.box.ui.home.KeyHint("OK", "打开详情")
                                com.mytv.box.ui.home.KeyHint("菜单", "删除 / 移出继续观看")
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        var withProgress by remember { mutableStateOf(true) }
        AlertDialog(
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryRow(
    r: VodRecord,
    now: Long,
    exists: Boolean,
    selecting: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    onPlay: () -> Unit,
    onDelete: () -> Unit,
    onHide: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Box {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)
                .onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyUp && e.key == Key.Menu) { menu = true; true } else false
                }
                .tvFocus(shape, 1.02f)
                .clip(shape)
                .background(if (selected) c.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick ?: { menu = true })
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .alpha(if (exists) 1f else .55f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selecting) {
                Checkbox(selected, { onClick() })
                Spacer(Modifier.width(4.dp))
            }
            Box(Modifier.width(56.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)).background(c.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                if (!r.vodPic.isNullOrBlank()) AsyncImage(r.vodPic, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Icon(Icons.Rounded.Movie, null, tint = c.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(r.vodName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(RecordGroups.progressLine(r), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!exists) {
                        Surface(color = c.errorContainer, shape = RoundedCornerShape(4.dp)) {
                            Text("站点已移除", style = MaterialTheme.typography.labelSmall, color = c.onErrorContainer, modifier = Modifier.padding(horizontal = 4.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        r.siteName.ifBlank { r.sourceKey } + "  " + RecordGroups.timeLabel(r.updateTime, now),
                        style = MaterialTheme.typography.labelSmall, color = c.outline, maxLines = 1,
                    )
                }
                if (r.durationMs > 0 && !r.finished) {
                    LinearProgressIndicator(
                        progress = { (r.positionMs.toFloat() / r.durationMs).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(.6f).padding(top = 4.dp).height(3.dp), drawStopIndicator = {},
                    )
                }
            }
            if (!selecting) {
                IconButton(onClick = onPlay, modifier = Modifier.tvFocus(CircleShape)) {
                    Icon(Icons.Rounded.PlayArrow, if (exists) "继续播放" else "找其他站点")
                }
            }
        }
        DropdownMenu(menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("移出继续观看") }, leadingIcon = { Icon(Icons.Rounded.PlaylistRemove, null) }, onClick = { menu = false; onHide() })
            DropdownMenuItem(text = { Text("删除") }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = { menu = false; onDelete() })
        }
    }
}
