package com.mytv.box.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mytv.box.AppContainer
import com.mytv.box.data.ConfigState
import com.mytv.box.tvbox.Site
import com.mytv.box.vod.MergedVod
import com.mytv.box.vod.Pinyin
import com.mytv.box.vod.SearchGrouping
import com.mytv.box.vod.SearchHit
import com.mytv.box.vod.SearchMerge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 每个站点一格进度（设计稿 S07「流式进度」）。 */
enum class CellState { Waiting, Found, Empty, Failed }

data class SiteCell(val site: Site, val state: CellState = CellState.Waiting, val count: Int = 0, val error: String? = null, val order: Int = Int.MAX_VALUE)

data class SearchUiState(
    val query: String = "",
    /** 正在显示结果的关键字；为 null 时显示搜索首页（最近搜索 + 热搜）。 */
    val keyword: String? = null,
    val cells: List<SiteCell> = emptyList(),
    val hits: List<SearchHit> = emptyList(),
    val merged: List<MergedVod> = emptyList(),
    val running: Boolean = false,
    val startedAt: Long = 0,
    /** 打字时的快速搜索结果（只问开了快速搜索的站点）。 */
    val suggest: List<MergedVod> = emptyList(),
    val suggestSites: Int = 0,
    val suggestMs: Long = 0,
    val suggesting: Boolean = false,
    val hot: List<String> = emptyList(),
    val hotSource: String = "",
    /** 按站点视图选中的站点；null = 全部。 */
    val siteTab: String? = null,
) {
    val done: Int get() = cells.count { it.state != CellState.Waiting }
    val failed: List<SiteCell> get() = cells.filter { it.state == CellState.Failed }
    val waiting: Int get() = cells.count { it.state == CellState.Waiting }
}

/** 聚合搜索（设计稿 S07）：结果按站点返回的先后陆续出现，同名同年合并，失败的站点单独列出。 */
class SearchViewModel(private val c: AppContainer) : ViewModel() {
    private val _ui = MutableStateFlow(SearchUiState())
    val ui: StateFlow<SearchUiState> = _ui.asStateFlow()

    val history = c.searchHistory.observe()
    val fastSearch = c.vodPrefs.fastSearch
    val grouping = c.vodPrefs.searchGrouping
    val grid = c.vodPrefs.searchGrid
    val sites = c.sites

    private var searchJob: Job? = null
    private var suggestJob: Job? = null

    private var activeKey: String? = null

    init {
        viewModelScope.launch { loadHot() }
        viewModelScope.launch { c.sources.activeSiteKey.collect { activeKey = it } }
    }

    /** 当前站点（「只搜当前站点」用）。 */
    fun currentSiteKey(): String? {
        val ready = c.sources.state.value as? ConfigState.Ready ?: return null
        return c.sources.pickSite(ready.config, activeKey)?.key
    }

    /** 热搜：取当前站点首页推荐；没有时换成「最近看过的作品」。 */
    private suspend fun loadHot() {
        val ready = c.sources.state.first { it !is ConfigState.Loading } as? ConfigState.Ready
        val key = c.sources.activeSiteKey.first()
        val site = ready?.let { c.sources.pickSite(it.config, key) }
        val names = site?.let { s ->
            val src = c.vod.source(s.key)
            runCatching { withTimeoutOrNull(8_000) { withContext(Dispatchers.IO) { src?.home() } } }.getOrNull()?.items
                ?.map { it.vodName.trim() }?.filter(String::isNotEmpty)?.distinct()?.take(10)
        }.orEmpty()
        if (names.isNotEmpty()) {
            _ui.update { it.copy(hot = names, hotSource = "来自「${site?.name}」推荐") }
        } else {
            val watched = c.history.observe().first().map { it.vodName }.distinct().take(10)
            _ui.update { it.copy(hot = watched, hotSource = "最近看过的作品") }
        }
    }

    fun onQuery(q: String) {
        _ui.update { it.copy(query = q) }
        suggestJob?.cancel()
        val t = q.trim()
        if (t.isEmpty()) {
            _ui.update { it.copy(suggest = emptyList(), suggesting = false) }
            return
        }
        if (_ui.value.keyword == t) return
        // 输入停顿 400 ms 后只问开了快速搜索的站点，取前几条
        suggestJob = viewModelScope.launch {
            delay(400)
            val quickSites = c.sites.value.searchable.filter { it.quickSearch }.map { it.site }.take(8)
            if (quickSites.isEmpty()) return@launch
            _ui.update { it.copy(suggesting = true, suggest = emptyList(), suggestSites = quickSites.size) }
            val start = System.currentTimeMillis()
            val hits = ArrayList<SearchHit>()
            c.vod.search(t, quick = true, sites = quickSites, parallelism = 8).collect { r ->
                r.items.filter { !it.isFolder }.take(5).forEach { hits += SearchHit(r.site.key, r.site.name, it) }
                _ui.update { it.copy(suggest = SearchMerge.merge(hits).take(8), suggestMs = System.currentTimeMillis() - start) }
            }
            _ui.update { it.copy(suggesting = false, suggestMs = System.currentTimeMillis() - start) }
        }
    }

    /** 完整搜索：搜索范围内的全部站点（快速模式下只问开了快速搜索的站点）。 */
    fun search(keyword: String = _ui.value.query, onlySite: String? = null) {
        val k = keyword.trim()
        if (k.isEmpty()) return
        suggestJob?.cancel()
        searchJob?.cancel()
        viewModelScope.launch { c.searchHistory.add(k) }
        searchJob = viewModelScope.launch {
            val fast = c.vodPrefs.fastSearch.first()
            val dir = c.sites.value
            val targets = when {
                onlySite != null -> dir.entries.filter { it.key == onlySite && it.supported }
                fast -> dir.searchable.filter { it.quickSearch }
                else -> dir.searchable
            }.map { it.site }
            _ui.update {
                it.copy(
                    query = k, keyword = k, cells = targets.map { s -> SiteCell(s) }, hits = emptyList(), merged = emptyList(),
                    running = targets.isNotEmpty(), startedAt = System.currentTimeMillis(), suggest = emptyList(), suggesting = false, siteTab = null,
                )
            }
            runSearch(k, targets, fast)
        }
    }

    private suspend fun runSearch(k: String, targets: List<Site>, quick: Boolean) {
        var order = _ui.value.cells.count { it.state != CellState.Waiting }
        c.vod.search(k, quick = quick, sites = targets, parallelism = 8).collect { r ->
            val items = r.items
            _ui.update { s ->
                val newHits = s.hits + items.map { SearchHit(r.site.key, r.site.name, it) }
                s.copy(
                    hits = newHits,
                    merged = SearchMerge.merge(newHits),
                    cells = s.cells.map { cell ->
                        if (cell.site.key != r.site.key) cell
                        else cell.copy(
                            state = when {
                                r.error != null -> CellState.Failed
                                items.isEmpty() -> CellState.Empty
                                else -> CellState.Found
                            },
                            count = items.size, error = r.error, order = order,
                        )
                    },
                )
            }
            order++
        }
        // 没被派发到的站点（当前版本不支持、实例创建失败）标成失败
        _ui.update { s ->
            s.copy(running = false, cells = s.cells.map { if (it.state == CellState.Waiting) it.copy(state = CellState.Failed, error = "无法创建站点") else it })
        }
    }

    /** 失败站点单独重试。 */
    fun retry(siteKey: String) {
        val k = _ui.value.keyword ?: return
        val site = _ui.value.cells.firstOrNull { it.site.key == siteKey }?.site ?: return
        _ui.update { s -> s.copy(running = true, cells = s.cells.map { if (it.site.key == siteKey) it.copy(state = CellState.Waiting, error = null) else it }) }
        viewModelScope.launch { runSearch(k, listOf(site), quick = false) }
    }

    fun retryAll() {
        val k = _ui.value.keyword ?: return
        val failed = _ui.value.failed.map { it.site }
        if (failed.isEmpty()) return
        _ui.update { s -> s.copy(running = true, cells = s.cells.map { if (it.state == CellState.Failed) it.copy(state = CellState.Waiting, error = null) else it }) }
        viewModelScope.launch { runSearch(k, failed, quick = false) }
    }

    /** 从搜索范围里排除（关掉这个站点的放大镜）。 */
    fun exclude(siteKey: String) {
        val key = c.sites.value.configKey ?: return
        viewModelScope.launch { c.siteDirectory.setSearchOff(key, siteKey, true) }
        _ui.update { s -> s.copy(cells = s.cells.filterNot { it.site.key == siteKey }) }
    }

    fun clear() {
        searchJob?.cancel()
        suggestJob?.cancel()
        _ui.update { it.copy(query = "", keyword = null, cells = emptyList(), hits = emptyList(), merged = emptyList(), running = false, suggest = emptyList(), suggesting = false) }
    }

    fun selectSiteTab(key: String?) = _ui.update { it.copy(siteTab = key) }

    fun setFast(on: Boolean) = viewModelScope.launch { c.vodPrefs.setFastSearch(on) }
    fun setGrouping(g: SearchGrouping) = viewModelScope.launch { c.vodPrefs.setSearchGrouping(g) }
    fun setGrid(grid: Boolean) = viewModelScope.launch { c.vodPrefs.setSearchGrid(grid) }
    fun removeHistory(k: String) = viewModelScope.launch { c.searchHistory.remove(k) }
    fun clearHistory() = viewModelScope.launch { c.searchHistory.clear() }

    fun saveScope(enabled: Set<String>) {
        val dir = c.sites.value
        val key = dir.configKey ?: return
        val all = dir.entries.filter { it.site.searchable != 0 && it.supported }.map { it.key }
        viewModelScope.launch { c.siteDirectory.setSearchScope(key, all, enabled) }
    }

    /** 电视联想：本地按历史、热搜和看过的片名匹配拼音首字母。 */
    suspend fun localSuggestions(q: String): List<String> {
        if (q.isBlank()) return emptyList()
        val pool = (c.searchHistory.observe().first().map { it.keyword } + _ui.value.hot + c.history.observe().first().map { it.vodName } +
            _ui.value.merged.map { it.title }).distinct()
        return withContext(Dispatchers.Default) { pool.filter { Pinyin.matches(it, q) }.take(12) }
    }
}
