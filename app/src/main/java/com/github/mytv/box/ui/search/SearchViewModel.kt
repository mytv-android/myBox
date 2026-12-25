package com.github.mytv.box.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.data.HomeRec
import com.github.mytv.box.data.SiteResults
import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.vod.DoubanHot
import com.github.mytv.box.vod.MergedVod
import com.github.mytv.box.vod.Pinyin
import com.github.mytv.box.vod.SearchGrouping
import com.github.mytv.box.vod.SearchHit
import com.github.mytv.box.vod.SearchMerge
import com.github.mytv.box.vod.SearchMerger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    /** 只是超时的站点（设计稿 S20「只重试超时的站点」）：网络抖一下，重试就有机会。 */
    val timeouts: List<SiteCell> get() = failed.filter { it.error == "超时" }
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

    /** 搜索范围里「按仓库」勾选用的仓库列表（只有当前仓库的站点能参与搜索）。 */
    val subscriptions = c.sources.subscriptions
    val activeSubscription = c.sources.activeSubscription

    private var searchJob: Job? = null
    private var suggestJob: Job? = null

    private var activeKey: String? = null

    /** 当前关键字的合并状态。换关键字就换新的：上一次搜索里还没发布的那一批凭它认出来并丢掉。 */
    private class Results {
        val merger = SearchMerger()
        val lock = Mutex()
    }

    @Volatile private var results = Results()

    init {
        viewModelScope.launch { c.sources.activeSiteKey.collect { activeKey = it } }
        // 热搜跟随 home_rec 与当前站点：设置改了、切了站点或配置刚就绪时重新取（设计稿 S07）
        viewModelScope.launch {
            combine(
                c.settings.settings.map { it.homeRec }.distinctUntilChanged(),
                c.sources.activeSiteKey.distinctUntilChanged(),
                c.sources.state.map { (it as? ConfigState.Ready)?.url }.distinctUntilChanged(),
                // 站点目录（置顶 / 隐藏 / 搜索开关）就绪或变化后也重取热搜
                c.sites.map { it.configKey }.distinctUntilChanged(),
            ) { rec, key, url, dirKey -> Triple(rec, key, url to dirKey) }.collectLatest { loadHot() }
        }
    }

    /** 当前站点（「只搜当前站点」用）。 */
    fun currentSiteKey(): String? {
        val ready = c.sources.state.value as? ConfigState.Ready ?: return null
        return c.sources.pickSite(ready.config, activeKey)?.key
    }

    /**
     * 热搜（设计稿 S07）：读取设置 `home_rec`。
     * - 豆瓣热播：优先用配置里的豆瓣类站点，没有就用内置豆瓣接口；
     * - 数据源推荐：当前站点首页；
     * - 观看历史：直接用本地记录。
     * 取不到时统一退回「最近看过的作品」。
     */
    private suspend fun loadHot() {
        val ready = c.sources.state.first { it !is ConfigState.Loading } as? ConfigState.Ready
        val key = c.sources.activeSiteKey.first()
        val site = ready?.let { c.sources.pickSite(it.config, key) }
        val pref = c.settings.settings.first().homeRec
        var names: List<String> = emptyList()
        var source = "数据源推荐"
        when (pref) {
            HomeRec.History -> {
                names = c.history.observe().first().map { it.vodName }.distinct().take(10)
                source = "最近看过的作品"
            }
            HomeRec.Douban -> {
                val douban = c.sites.value.entries.firstOrNull { isDouban(it) }
                val list = if (douban != null) {
                    val src = c.vod.source(douban.key)
                    runCatching { withTimeoutOrNull(8_000) { withContext(Dispatchers.IO) { src?.home() } } }.getOrNull()?.items.orEmpty()
                } else {
                    runCatching { DoubanHot.fetch(c.okHttp) }.getOrNull().orEmpty()
                }
                names = list.map { it.vodName.trim() }.filter(String::isNotEmpty).distinct().take(10)
                source = if (douban != null) "来自「${douban.site.name}」的豆瓣热榜" else "豆瓣热榜，每小时更新"
            }
            HomeRec.Source -> {
                names = site?.let { s ->
                    val src = c.vod.source(s.key)
                    runCatching { withTimeoutOrNull(8_000) { withContext(Dispatchers.IO) { src?.home() } } }.getOrNull()?.items
                        ?.map { it.vodName.trim() }?.filter(String::isNotEmpty)?.distinct()?.take(10)
                }.orEmpty()
                // 区分豆瓣类站点：即使选的是「数据源推荐」，来自豆瓣也写明
                source = when {
                    site == null -> "数据源推荐"
                    isDouban(site.key, site.name, site.api) -> "来自「${site.name}」的豆瓣热榜"
                    else -> "来自「${site.name}」推荐"
                }
            }
        }
        if (names.isNotEmpty()) {
            _ui.update { it.copy(hot = names, hotSource = source) }
        } else {
            val watched = c.history.observe().first().map { it.vodName }.distinct().take(10)
            _ui.update { it.copy(hot = watched, hotSource = "最近看过的作品") }
        }
    }

    /** 豆瓣类站点：名称、key 或接口里带「豆瓣 / douban」。 */
    private fun isDouban(entry: com.github.mytv.box.vod.SiteEntry): Boolean =
        isDouban(entry.key, entry.site.name, entry.site.api)

    private fun isDouban(key: String, name: String, api: String): Boolean {
        val t = "$key $name $api".lowercase()
        return t.contains("豆瓣") || t.contains("douban")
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
            val dir = c.sites.value
            // 设计稿 S07：快速搜索只用于打字时的联想；回车 / 搜索全部是完整搜索，问搜索范围内的全部站点
            val targets = when {
                onlySite != null -> dir.entries.filter { it.key == onlySite && it.supported }
                else -> dir.searchable
            }.map { it.site }
            results = Results()
            _ui.update {
                it.copy(
                    query = k, keyword = k, cells = targets.map { s -> SiteCell(s) }, hits = emptyList(), merged = emptyList(),
                    running = targets.isNotEmpty(), startedAt = System.currentTimeMillis(), suggest = emptyList(), suggesting = false, siteTab = null,
                )
            }
            runSearch(k, targets, quick = false)
        }
    }

    private suspend fun runSearch(k: String, targets: List<Site>, quick: Boolean) {
        val out = results
        coroutineScope {
            val arrived = c.vod.search(k, quick = quick, sites = targets, parallelism = 8, turn = c.playback::awaitClosed)
                .flowOn(Dispatchers.Default).buffer(Channel.UNLIMITED).produceIn(this)
            while (true) {
                // 第一批马上显示；之后几十个站点挤在一起返回时攒成一批，界面每秒最多刷新几次
                val batch = arrayListOf(arrived.receiveCatching().getOrNull() ?: break)
                while (true) batch += arrived.tryReceive().getOrNull() ?: break
                publish(out, batch)
                delay(PUBLISH_INTERVAL_MS)
            }
        }
        // 没被派发到的站点（当前版本不支持、实例创建失败）标成失败
        update(out) { s ->
            s.copy(running = false, cells = s.cells.map { if (it.state == CellState.Waiting) it.copy(state = CellState.Failed, error = "无法创建站点") else it })
        }
    }

    /** 把一批站点的结果并进界面状态。合并要归一化片名、认年份和集数，放在后台线程。 */
    private suspend fun publish(out: Results, batch: List<SiteResults>) = out.lock.withLock {
        withContext(Dispatchers.Default) {
            val hits = batch.flatMap { r -> r.items.map { SearchHit(r.site.key, r.site.name, it) } }
            out.merger.add(hits)
            val merged = out.merger.snapshot()
            val arrival = batch.withIndex().associateBy { it.value.site.key }
            update(out) { s ->
                val done = s.done
                s.copy(
                    hits = if (hits.isEmpty()) s.hits else s.hits + hits,
                    merged = merged,
                    cells = s.cells.map { cell ->
                        val (index, r) = arrival[cell.site.key] ?: return@map cell
                        cell.copy(
                            state = when {
                                r.error != null -> CellState.Failed
                                r.items.isEmpty() -> CellState.Empty
                                else -> CellState.Found
                            },
                            count = r.items.size, error = r.error, order = done + index,
                        )
                    },
                )
            }
        }
    }

    /** 只在 [out] 还是当前这次搜索时更新。 */
    private inline fun update(out: Results, block: (SearchUiState) -> SearchUiState) = _ui.update { if (results === out) block(it) else it }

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

    fun retryTimeouts() {
        val k = _ui.value.keyword ?: return
        val timedOut = _ui.value.timeouts.map { it.site }
        if (timedOut.isEmpty()) return
        _ui.update { s -> s.copy(running = true, cells = s.cells.map { if (it.error == "超时") it.copy(state = CellState.Waiting, error = null) else it }) }
        viewModelScope.launch { runSearch(k, timedOut, quick = false) }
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
        results = Results()
        _ui.update { it.copy(query = "", keyword = null, cells = emptyList(), hits = emptyList(), merged = emptyList(), running = false, suggest = emptyList(), suggesting = false) }
    }

    fun selectSiteTab(key: String?) = _ui.update { it.copy(siteTab = key) }

    fun setFast(on: Boolean) = viewModelScope.launch { c.vodPrefs.setFastSearch(on) }
    fun setGrouping(g: SearchGrouping) = viewModelScope.launch { c.vodPrefs.setSearchGrouping(g) }
    fun setGrid(grid: Boolean) = viewModelScope.launch { c.vodPrefs.setSearchGrid(grid) }
    fun removeHistory(k: String) = viewModelScope.launch { c.searchHistory.remove(k) }
    fun clearHistory() = viewModelScope.launch { c.searchHistory.clear() }

    /** 搜索范围「按仓库」：切到另一个仓库后再勾选（只有当前仓库的站点能参与搜索）。 */
    fun selectRepository(url: String) = viewModelScope.launch {
        c.sources.subscriptions.first().firstOrNull { it.url == url }?.let { c.sources.select(it) }
    }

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

    private companion object {
        /** 搜索结果两次刷新之间至少隔这么久：看着仍是边到边出，滚动时不会每来一个站点就重组一遍。 */
        const val PUBLISH_INTERVAL_MS = 200L
    }
}
