package com.github.mytv.box.ui.discover

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.DiscoverProvider
import com.github.mytv.box.data.DiscoverPrefs
import com.github.mytv.box.vod.catalog.CatalogItem
import com.github.mytv.box.vod.catalog.CatalogRepository
import com.github.mytv.box.vod.catalog.CatalogSection
import com.github.mytv.box.vod.catalog.DiscoverSnapshot
import com.github.mytv.box.vod.catalog.boardId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CatalogSearchState(
    val open: Boolean = false,
    val query: String = "",
    val loading: Boolean = false,
    val results: List<CatalogItem> = emptyList(),
    val error: String? = null,
)

/**
 * 首页一个豆瓣榜单频道的状态（设计稿 S03 目录频道）：先出上次快照，再按 TTL 刷新。
 * [section] 是最近一次成功的快照；刷新失败时保留它，只把错误写上。
 */
data class BoardState(
    val section: CatalogSection? = null,
    val loading: Boolean = false,
    val error: String? = null,
) {
    val items: List<CatalogItem> get() = section?.items.orEmpty()

    /** 从未成功过、这次也失败了：频道与标签直接隐藏（设计稿 S03「从未成功过时频道隐藏」）。 */
    val dead: Boolean get() = !loading && error != null && items.isEmpty()
}

data class DiscoverUiState(
    val prefs: DiscoverPrefs = DiscoverPrefs(),
    val snapshot: DiscoverSnapshot? = null,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
    val search: CatalogSearchState = CatalogSearchState(),
    /** 当前 Hero 的豆瓣简介：榜单接口不带简介，切页时按需补拉。 */
    val heroIntro: String? = null,
    val heroIntroId: String? = null,
    /** 首页目录频道的豆瓣榜单：[boardId] → 状态。 */
    val boards: Map<String, BoardState> = emptyMap(),
)

/**
 * 发现页状态（S24）：先出缓存，再按内容区刷新。目录请求全部交给 [CatalogRepository]；
 * 这里只负责设置变化、逐行合并进度和目录搜索。
 */
class DiscoverViewModel(
    private val c: AppContainer,
    context: Context,
) : ViewModel() {
    private val repo = CatalogRepository(context.applicationContext, c.okHttp, c.media.settings)
    private val _ui = MutableStateFlow(DiscoverUiState())
    val ui: StateFlow<DiscoverUiState> = _ui.asStateFlow()

    private var loadJob: Job? = null
    private var searchJob: Job? = null
    private var introJob: Job? = null
    private val boardJobs = HashMap<String, Job>()

    init {
        viewModelScope.launch {
            c.settings.settings.map { it.discover }.distinctUntilChanged().collect { prefs ->
                val old = _ui.value.prefs
                _ui.update { it.copy(prefs = prefs) }
                if (!prefs.enabled) {
                    loadJob?.cancel()
                    _ui.update { it.copy(loading = false, refreshing = false) }
                    return@collect
                }
                if (_ui.value.snapshot == null || old.providers != prefs.providers || !old.enabled) load(force = false)
            }
        }
    }

    fun refresh() = load(force = true)

    fun setDiscoverEnabled(enabled: Boolean) = viewModelScope.launch { c.settings.setDiscoverEnabled(enabled) }

    fun setProvider(provider: DiscoverProvider, enabled: Boolean) = viewModelScope.launch {
        c.settings.setDiscoverProvider(provider, enabled)
    }

    fun setSectionVisible(id: String, visible: Boolean) = viewModelScope.launch {
        c.settings.updateDiscoverLayout { it.setVisible(id, visible) }
    }

    fun moveSection(id: String, delta: Int) = viewModelScope.launch {
        c.settings.updateDiscoverLayout { it.move(id, delta) }
    }

    fun resetLayout() = viewModelScope.launch { c.settings.resetDiscoverLayout() }

    fun dismissError() = _ui.update { it.copy(error = null) }

    /** 切到某一页精选时取它的豆瓣简介；已有简介或非豆瓣条目时不发请求。 */
    fun loadHeroIntro(item: CatalogItem?) {
        introJob?.cancel()
        if (item == null || item.overview != null || item.provider != "douban") {
            _ui.update { it.copy(heroIntro = null, heroIntroId = item?.id) }
            return
        }
        _ui.update { it.copy(heroIntro = null, heroIntroId = item.id) }
        introJob = viewModelScope.launch {
            val text = runCatching { repo.intro(item) }.getOrNull()
            _ui.update { if (it.heroIntroId == item.id) it.copy(heroIntro = text) else it }
        }
    }

    // ------------------------------------------------------------------ 首页目录频道

    /**
     * 取一个豆瓣榜单（设计稿 S03）：第一次先出磁盘快照，再请求；已有快照且没出错时不重复请求，
     * [force]（下拉刷新）时忽略 TTL。豆瓣来源关掉时不发请求。
     */
    fun loadBoard(type: String, tag: String, force: Boolean = false) {
        if (!_ui.value.prefs.enabled || DiscoverProvider.Douban !in _ui.value.prefs.providers) return
        val id = boardId(type, tag)
        val current = _ui.value.boards[id]
        if (current?.loading == true) return
        if (!force && current != null && (current.section != null || current.error != null)) return
        setBoard(id) { it.copy(loading = true) }
        boardJobs[id] = viewModelScope.launch {
            if (current?.section == null) repo.cachedBoard(type, tag)?.let { cached -> setBoard(id) { it.copy(section = cached) } }
            try {
                val section = repo.board(type, tag, force)
                setBoard(id) { it.copy(section = section, loading = false, error = section.error) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setBoard(id) { it.copy(loading = false, error = e.message ?: "加载失败") }
            }
        }
    }

    private fun setBoard(id: String, block: (BoardState) -> BoardState) =
        _ui.update { it.copy(boards = it.boards + (id to block(it.boards[id] ?: BoardState()))) }

    // ------------------------------------------------------------------ 目录搜索

    fun openSearch() = _ui.update { it.copy(search = it.search.copy(open = true)) }

    fun closeSearch() {
        searchJob?.cancel()
        _ui.update { it.copy(search = CatalogSearchState()) }
    }

    fun setSearchQuery(query: String) = _ui.update { it.copy(search = it.search.copy(query = query)) }

    fun runSearch() {
        val query = _ui.value.search.query.trim()
        if (query.isEmpty()) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _ui.update { it.copy(search = it.search.copy(loading = true, error = null, results = emptyList())) }
            try {
                val results = repo.searchCatalog(query)
                _ui.update { it.copy(search = it.search.copy(loading = false, results = results, error = if (results.isEmpty()) "目录里没有找到「$query」" else null)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(search = it.search.copy(loading = false, error = e.message ?: "目录搜索失败")) }
            }
        }
    }

    // ------------------------------------------------------------------ 加载

    private fun load(force: Boolean) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val prefs = _ui.value.prefs
            if (!prefs.enabled) {
                _ui.update { it.copy(loading = false, refreshing = false) }
                return@launch
            }
            if (!prefs.hasProvider) {
                _ui.update { it.copy(loading = false, refreshing = false, error = "至少打开一个目录来源（TMDB 或豆瓣）") }
                return@launch
            }
            val cached = repo.cached()
            if (cached != null) _ui.update { it.copy(snapshot = cached, loading = false) }
            _ui.update { it.copy(loading = cached == null, refreshing = true, error = null) }
            val result = try {
                repo.refresh(prefs, cached, force) { section ->
                    _ui.update { it.copy(snapshot = merge(it.snapshot, section)) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, refreshing = false, error = e.message ?: "目录加载失败") }
                return@launch
            }
            val useful = result.sections.any { it.hasContent }
            _ui.update {
                it.copy(
                    snapshot = result, loading = false, refreshing = false,
                    error = if (useful) null else result.sections.firstOrNull { it.error != null }?.error ?: "发现页暂时没有内容",
                )
            }
        }
    }

    private fun merge(snapshot: DiscoverSnapshot?, section: CatalogSection): DiscoverSnapshot {
        val old = snapshot ?: DiscoverSnapshot()
        val sections = old.sections.toMutableList()
        val index = sections.indexOfFirst { it.id == section.id }
        if (index >= 0) sections[index] = section else sections.add(section)
        return old.copy(sections = sections)
    }
}
