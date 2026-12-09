package com.mytv.box.ui.vod

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.ui.home.CategoryState
import com.mytv.box.ui.navigation.DetailRoute
import com.mytv.box.vod.SiteKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** 每一级文件夹的滚动位置：返回上一级时恢复（设计稿 S06）。 */
private val folderGridStates = HashMap<String, LazyGridState>()

/** 文件夹的一级：调 category(typeId = 文件夹 id) 分页加载。 */
class FolderViewModel(private val c: AppContainer, private val siteKey: String, private val typeId: String) : ViewModel() {
    private val _state = MutableStateFlow(CategoryState())
    val state: StateFlow<CategoryState> = _state.asStateFlow()
    private var job: Job? = null

    init { load(reset = true) }

    fun load(reset: Boolean) {
        val cur = _state.value
        if (!reset && (cur.loading || cur.loadingMore || !cur.hasMore)) return
        val page = if (reset) 1 else cur.page + 1
        job?.cancel()
        _state.update { if (reset) it.copy(loading = true, error = null, moreError = null) else it.copy(loadingMore = true, moreError = null) }
        job = viewModelScope.launch {
            val src = c.vod.source(siteKey)
            if (src == null) {
                _state.update { it.copy(loading = false, loadingMore = false, error = "站点已不在当前配置里") }
                return@launch
            }
            val timeout = (src.site.timeout ?: 15).coerceIn(5, 60) * 1000L
            try {
                val p = withTimeout(timeout) { withContext(Dispatchers.IO) { src.category(typeId, page) } }
                _state.update { st ->
                    val base = if (reset) emptyList() else st.items
                    val seen = base.mapTo(HashSet()) { it.vodId }
                    val merged = base + p.items.filter { seen.add(it.vodId) }
                    val pageCount = if (p.items.isEmpty() || (!reset && merged.size == base.size)) page else maxOf(p.pageCount, p.page)
                    st.copy(items = merged, page = page, pageCount = pageCount, loading = false, loadingMore = false)
                }
            } catch (e: CancellationException) {
                if (e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                fail(reset, "站点 ${timeout / 1000} 秒没有响应")
            } catch (e: Exception) {
                fail(reset, e.message ?: "加载失败")
            }
        }
    }

    private fun fail(reset: Boolean, msg: String) {
        _state.update { if (reset) it.copy(loading = false, error = msg) else it.copy(loadingMore = false, moreError = msg) }
    }

    fun siteName(): String = c.vod.source(siteKey)?.site?.name ?: siteKey
    fun isPan(): Boolean = c.vod.source(siteKey)?.site?.let { SiteKind.of(it) == SiteKind.Pan } == true

    fun runAction(action: String) {
        viewModelScope.launch { runCatching { c.vod.source(siteKey)?.let { s -> withContext(Dispatchers.IO) { s.action(action) } } } }
    }
}

/**
 * 文件夹浏览（设计稿 S06）：面包屑可直接跳回任一级（超过 4 级时中间折叠为「…」）；
 * 文件夹在前、视频在后；网盘类站点默认列表，可切回网格。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderScreen(container: AppContainer, route: FolderRoute, open: (NavKey) -> Unit, back: () -> Unit) {
    val crumb = route.crumbs.last()
    val vm: FolderViewModel = viewModel(key = "folder:${route.siteKey}:${route.crumbs.joinToString("/") { it.typeId }}") {
        FolderViewModel(container, route.siteKey, crumb.typeId)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    var list by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val folders = state.items.count { it.isFolder }
    val videos = state.items.size - folders
    val asList = list ?: (vm.isPan() || folders > 0)
    val sorted = state.copy(items = state.items.sortedBy { if (it.isFolder) 0 else 1 })
    // 返回上一级时恢复滚动位置（设计稿 S06）
    val gridKey = route.siteKey + "|" + route.crumbs.joinToString("/") { it.typeId }
    val gridState = remember(gridKey) { folderGridStates.getOrPut(gridKey) { LazyGridState() } }
    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(crumb.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                vm.siteName() + if (state.loaded) "，" + listOfNotNull(folders.takeIf { it > 0 }?.let { "$it 个文件夹" }, videos.takeIf { it > 0 }?.let { "$it 个视频" }).joinToString("，") else "",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") } },
                    actions = {
                        IconButton(onClick = { list = !asList }) {
                            Icon(if (asList) Icons.Rounded.GridView else Icons.Rounded.ViewAgenda, if (asList) "网格" else "列表")
                        }
                    },
                )
                Breadcrumbs(route.crumbs) { index ->
                    // 每进一级都压一个页面，跳回第 index 级就是返回 (层数 - 1 - index) 次
                    repeat(route.crumbs.size - 1 - index) { back() }
                }
            }
        },
    ) { padding ->
        CategoryPane(
            state = sorted,
            groups = emptyList(),
            filterable = false,
            onFilter = { _, _ -> },
            onReset = {},
            onLoadMore = { vm.load(reset = false) },
            onRetry = { vm.load(reset = true) },
            onItem = { item ->
                when {
                    item.isFolder -> open(FolderRoute(route.siteKey, route.crumbs + Crumb(item.vodId, item.vodName)))
                    !item.action.isNullOrBlank() -> vm.runAction(item.action!!)
                    else -> open(DetailRoute(route.siteKey, item.vodId, item.vodName, item.vodPic))
                }
            },
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding()),
            forceList = asList,
            gridState = gridState,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun Breadcrumbs(crumbs: List<Crumb>, onJump: (Int) -> Unit) {
    // 超过 4 级时中间折叠为「…」：保留第一级和最后两级
    val shown: List<Pair<Int, String>> = if (crumbs.size > 4) {
        listOf(0 to crumbs[0].name, -1 to "…") + crumbs.withIndex().toList().takeLast(2).map { it.index to it.value.name }
    } else {
        crumbs.mapIndexed { i, c -> i to c.name }
    }
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        itemsIndexed(shown) { pos, (index, name) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (pos > 0) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                val last = pos == shown.lastIndex
                Surface(
                    onClick = { if (index >= 0 && !last) onJump(index) },
                    enabled = index >= 0 && !last,
                    shape = RoundedCornerShape(8.dp),
                    color = if (last) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                    modifier = Modifier.tvFocus(RoundedCornerShape(8.dp)),
                ) {
                    Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (pos == 0) Icon(Icons.Rounded.Home, null, Modifier.size(16.dp).padding(end = 2.dp))
                        Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }
    }
}
