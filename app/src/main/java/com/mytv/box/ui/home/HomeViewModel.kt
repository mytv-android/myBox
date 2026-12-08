package com.mytv.box.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mytv.box.AppContainer
import com.mytv.box.data.ConfigState
import com.mytv.box.tvbox.Site
import com.mytv.box.tvbox.VodClass
import com.mytv.box.tvbox.VodItem
import com.mytv.box.tvbox.VodSources
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val config: ConfigState = ConfigState.Empty,
    val site: Site? = null,
    val sites: List<Site> = emptyList(),
    /** 第 0 个标签是站点首页推荐，后面是分类。 */
    val classes: List<VodClass> = emptyList(),
    val tab: Int = 0,
    val items: List<VodItem> = emptyList(),
    val page: Int = 1,
    val pageCount: Int = 1,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
)

class HomeViewModel(private val c: AppContainer) : ViewModel() {
    private val _ui = MutableStateFlow(HomeUiState())
    val ui: StateFlow<HomeUiState> = _ui.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch {
            combine(c.sources.state, c.sources.activeSiteKey) { state, key -> state to key }
                .distinctUntilChanged()
                .collect { (state, key) ->
                    val ready = state as? ConfigState.Ready
                    val site = ready?.let { c.sources.pickSite(it.config, key) }
                    val sites = ready?.config?.sites.orEmpty().filter { it.hide != 1 }
                    val before = _ui.value
                    _ui.update { it.copy(config = state, site = site, sites = sites) }
                    // 同一个站点（比如后台刷新了配置）不重新加载首页
                    if (site != null && (site != before.site || before.classes.isEmpty() && before.items.isEmpty())) loadHome(site)
                    if (site == null) _ui.update { it.copy(classes = emptyList(), items = emptyList(), error = null, loading = false) }
                }
        }
    }

    fun isSupported(site: Site) = VodSources.isSupported(site)

    fun selectSite(site: Site) {
        viewModelScope.launch { c.sources.setActiveSite(site.key) }
    }

    fun retry() {
        val s = _ui.value
        val site = s.site ?: return
        if (s.classes.isEmpty() || s.tab == 0) loadHome(site) else selectTab(s.tab, force = true)
    }

    private fun loadHome(site: Site) {
        job?.cancel()
        job = viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null, tab = 0, items = emptyList(), classes = emptyList(), page = 1, pageCount = 1) }
            val src = c.vod.source(site.key)
            if (src == null) {
                _ui.update { it.copy(loading = false, error = "这个站点的类型（type ${site.type}）当前版本还不支持") }
                return@launch
            }
            runCatching { src.home() }
                .onSuccess { home ->
                    _ui.update { it.copy(loading = false, classes = home.classes, items = home.items) }
                    // 有的站点首页没有推荐列表：直接打开第一个分类
                    if (home.items.isEmpty() && home.classes.isNotEmpty()) selectTab(1)
                }
                .onFailure { e -> _ui.update { it.copy(loading = false, error = e.message ?: "加载失败") } }
        }
    }

    fun selectTab(index: Int, force: Boolean = false) {
        val s = _ui.value
        val site = s.site ?: return
        if (index == s.tab && !force && s.items.isNotEmpty()) return
        if (index == 0) { loadHome(site); return }
        val cls = s.classes.getOrNull(index - 1) ?: return
        job?.cancel()
        job = viewModelScope.launch {
            _ui.update { it.copy(tab = index, loading = true, error = null, items = emptyList(), page = 1, pageCount = 1) }
            val src = c.vod.source(site.key) ?: return@launch
            runCatching { src.category(cls.typeId, 1) }
                .onSuccess { p -> _ui.update { it.copy(loading = false, items = p.items, page = p.page, pageCount = p.pageCount) } }
                .onFailure { e -> _ui.update { it.copy(loading = false, error = e.message ?: "加载失败") } }
        }
    }

    fun loadMore() {
        val s = _ui.value
        if (s.tab == 0 || s.loading || s.loadingMore || s.page >= s.pageCount) return
        val site = s.site ?: return
        val cls = s.classes.getOrNull(s.tab - 1) ?: return
        viewModelScope.launch {
            _ui.update { it.copy(loadingMore = true) }
            val src = c.vod.source(site.key) ?: return@launch
            runCatching { src.category(cls.typeId, s.page + 1) }
                .onSuccess { p ->
                    _ui.update { cur ->
                        val seen = cur.items.mapTo(HashSet()) { it.vodId }
                        cur.copy(loadingMore = false, items = cur.items + p.items.filter { it.vodId !in seen }, page = p.page, pageCount = p.pageCount)
                    }
                }
                .onFailure { _ui.update { it.copy(loadingMore = false) } }
        }
    }

    fun reloadConfig() = c.sources.reload()
}
