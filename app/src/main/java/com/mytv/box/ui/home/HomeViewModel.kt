package com.mytv.box.ui.home

import androidx.navigation3.runtime.NavKey
import com.mytv.box.data.HomeRec
import com.mytv.box.diag.AppLog
import com.mytv.box.ui.navigation.SearchQueryRoute
import com.mytv.box.ui.navigation.VodPlayerRoute
import com.mytv.box.vod.DoubanHot
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mytv.box.AppContainer
import com.mytv.box.data.ConfigState
import com.mytv.box.data.Subscription
import com.mytv.box.data.db.VodRecord
import com.mytv.box.tvbox.Site
import com.mytv.box.tvbox.VodClass
import com.mytv.box.tvbox.VodFilter
import com.mytv.box.tvbox.VodItem
import com.mytv.box.vod.LoadFailure
import com.mytv.box.vod.LoadProgress
import com.mytv.box.vod.SiteEntry
import com.mytv.box.vod.db.ConfigMeta
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** 一个分类的分页状态（设计稿 S06）：各分类各自保留筛选、页码与已加载的条目。 */
data class CategoryState(
    val items: List<VodItem> = emptyList(),
    val page: Int = 0,
    val pageCount: Int = 1,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val moreError: String? = null,
    /** 已选筛选：key → v（含默认值）。 */
    val filters: Map<String, String> = emptyMap(),
) {
    val loaded: Boolean get() = page > 0
    val hasMore: Boolean get() = page < pageCount
}

data class HomeUiState(
    val restored: Boolean = false,
    val config: ConfigState = ConfigState.Empty,
    val progress: LoadProgress? = null,
    val failure: LoadFailure? = null,
    val subscriptions: List<Subscription> = emptyList(),
    val subscription: Subscription? = null,
    val lineName: String? = null,
    val metas: Map<String, ConfigMeta> = emptyMap(),
    val site: Site? = null,
    val siteEntry: SiteEntry? = null,
    /** 最近用过的站点（最多 3 个），源胶囊左右滑动在它们之间切换。 */
    val recentSites: List<SiteEntry> = emptyList(),
    val classes: List<VodClass> = emptyList(),
    val filters: Map<String, List<VodFilter>> = emptyMap(),
    /** 首页推荐（homeVideoContent）；站点没有推荐时用第一个分类的第一页顶上，[recTitle] 写明来源。 */
    val homeItems: List<VodItem> = emptyList(),
    val recTitle: String? = null,
    val homeLoading: Boolean = false,
    val homeError: String? = null,
    val homeLoaded: Boolean = false,
    val refreshing: Boolean = false,
    /** 0 = 推荐，i = classes[i - 1]。 */
    val tab: Int = 0,
    val categories: Map<String, CategoryState> = emptyMap(),
    val history: List<VodRecord> = emptyList(),
    /** 「移出继续观看」的记录：`sourceKey|vodId` → 隐藏时间；之后再看过会重新出现。 */
    val hidden: Map<String, Long> = emptyMap(),
    val notice: String? = null,
    val offline: Boolean = false,
    val hasCache: Boolean = false,
    /** 推荐区实际显示的来源（设置 › 首页推荐；豆瓣取不到、没有历史时退回站点推荐）。 */
    val recSource: HomeRec = HomeRec.Source,
    /** 配置自带的壁纸（设置 › 外观 › 首页壁纸 打开时）：没有推荐海报时铺在首页背后。 */
    val wallpaper: String? = null,
) {
    val ready: ConfigState.Ready? get() = config as? ConfigState.Ready

    /** 推荐区标题：站点推荐带站点名，豆瓣热播、观看历史不带。 */
    fun recHeader(siteName: String): String =
        if (recSource == HomeRec.Source) "$siteName ${recTitle ?: "推荐"}" else recTitle.orEmpty()
    val currentClass: VodClass? get() = classes.getOrNull(tab - 1)
    fun category(typeId: String): CategoryState = categories[typeId] ?: CategoryState()
}

/** 首页（设计稿 S01–S03）：配置加载过程、欢迎页、站点首页、分类分页与筛选。 */
class HomeViewModel(private val c: AppContainer) : ViewModel() {
    private val _ui = MutableStateFlow(HomeUiState())
    val ui: StateFlow<HomeUiState> = _ui.asStateFlow()

    private val _events = MutableSharedFlow<HomeEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<HomeEvent> = _events.asSharedFlow()

    private var homeJob: Job? = null

    /** 站点自己的推荐（或第一个分类顶上的），[recPref] 不是站点推荐时先存着。 */
    private var siteItems: List<VodItem> = emptyList()
    private var siteTitle: String? = null
    private var recPref: HomeRec = HomeRec.Source
    private var doubanItems: List<VodItem>? = null
    private var doubanJob: Job? = null
    private val categoryJobs = HashMap<String, Job>()
    private var lastSiteKey: String? = null

    init {
        viewModelScope.launch { c.sources.restored.collect { r -> _ui.update { it.copy(restored = r) } } }
        viewModelScope.launch { c.sources.progress.collect { p -> _ui.update { it.copy(progress = p) } } }
        viewModelScope.launch {
            c.sources.failure.collect { f ->
                _ui.update { it.copy(failure = f) }
                val has = f != null && c.sources.hasCache(f.url)
                _ui.update { it.copy(hasCache = has) }
            }
        }
        viewModelScope.launch { c.sources.metas.collect { m -> _ui.update { it.copy(metas = m) } } }
        viewModelScope.launch { c.network.online.collect { on -> _ui.update { it.copy(offline = !on) } } }
        viewModelScope.launch {
            c.history.observe().collect { list ->
                _ui.update { it.copy(history = list) }
                if (recPref == HomeRec.History) publishRec()
            }
        }
        // 设置 › 源与配置 › 首页推荐（home_rec）
        viewModelScope.launch {
            c.settings.settings.map { it.homeRec }.distinctUntilChanged().collect { rec ->
                recPref = rec
                publishRec()
            }
        }
        // 设置 › 外观 › 首页壁纸：用配置里的第一张壁纸
        viewModelScope.launch {
            combine(c.settings.settings.map { it.homeWallpaper }, c.sources.state) { on, state ->
                if (!on) null else (state as? ConfigState.Ready)?.config?.let { cfg -> cfg.wallpapers.firstOrNull() ?: cfg.wallpaper }
            }.distinctUntilChanged().collect { w -> _ui.update { it.copy(wallpaper = w) } }
        }
        viewModelScope.launch {
            c.vodExtras.vodPrefs().observeHidden().collect { list -> _ui.update { it.copy(hidden = list.associate { p -> "${p.sourceKey}|${p.vodId}" to p.hiddenAt }) } }
        }
        viewModelScope.launch { c.sources.events.collect { _events.emit(HomeEvent.Message(it)) } }
        viewModelScope.launch {
            combine(c.sources.subscriptions, c.sources.activeSubscription, c.sources.state) { subs, active, state -> Triple(subs, active, state) }
                .collect { (subs, active, state) ->
                    val ready = state as? ConfigState.Ready
                    val subUrl = ready?.subscriptionUrl ?: active
                    val sub = subs.firstOrNull { it.url == subUrl }
                    val line = ready?.lines?.firstOrNull { it.url == ready.url }?.name
                    _ui.update { it.copy(subscriptions = subs, subscription = sub, lineName = line) }
                }
        }
        viewModelScope.launch {
            combine(c.sources.state, c.vodPrefs.dismissedNotice) { s, d -> s to d }.collect { (s, dismissed) ->
                val notice = (s as? ConfigState.Ready)?.config?.notice?.trim()?.takeIf(String::isNotEmpty)
                _ui.update { it.copy(notice = notice?.takeIf { n -> noticeHash(n) != dismissed }) }
            }
        }
        viewModelScope.launch {
            combine(c.sites, c.vodPrefs.recentSites, c.sources.activeSiteKey) { dir, recent, key -> Triple(dir, recent, key) }
                .collect { (dir, recent, key) ->
                    val byKey = dir.entries.associateBy { it.key }
                    val current = _ui.value.site?.key ?: key
                    val recents = (listOfNotNull(current) + recent).distinct().mapNotNull { byKey[it] }
                        .filter { it.supported && !it.hidden }.take(3)
                    _ui.update { it.copy(recentSites = recents, siteEntry = byKey[it.site?.key]) }
                }
        }
        viewModelScope.launch {
            combine(c.sources.state, c.sources.activeSiteKey) { state, key -> state to key }
                .distinctUntilChanged()
                .collect { (state, key) ->
                    val ready = state as? ConfigState.Ready
                    val site = ready?.let { c.sources.pickSite(it.config, key) }
                    val before = _ui.value
                    _ui.update { it.copy(config = state, site = site, siteEntry = c.sites.value.entries.firstOrNull { e -> e.key == site?.key }) }
                    when {
                        site == null -> {
                            homeJob?.cancel()
                            lastSiteKey = null
                            siteItems = emptyList()
                            siteTitle = null
                            _ui.update { it.copy(classes = emptyList(), homeItems = emptyList(), homeError = null, homeLoading = false, homeLoaded = false, categories = emptyMap(), tab = 0) }
                        }
                        // 同一个站点（比如后台刷新了配置）不重新加载首页
                        site.key != lastSiteKey || site != before.site && !before.homeLoaded -> loadHome(site)
                    }
                }
        }
    }

    // ------------------------------------------------------------------------------- 站点首页

    private fun loadHome(site: Site, refresh: Boolean = false) {
        lastSiteKey = site.key
        homeJob?.cancel()
        categoryJobs.values.forEach { it.cancel() }
        categoryJobs.clear()
        val keepTab = refresh
        _ui.update {
            it.copy(
                homeLoading = !refresh, refreshing = refresh, homeError = null,
                classes = if (refresh) it.classes else emptyList(),
                homeItems = if (refresh) it.homeItems else emptyList(),
                filters = if (refresh) it.filters else emptyMap(),
                categories = if (refresh) it.categories.mapValues { (_, v) -> v.copy(items = emptyList(), page = 0) } else emptyMap(),
                tab = if (keepTab) it.tab else 0, homeLoaded = false, recTitle = null,
            )
        }
        if (!refresh) {
            siteItems = emptyList()
            siteTitle = null
        } else if (recPref == HomeRec.Douban) {
            doubanItems = null
        }
        publishRec()
        homeJob = viewModelScope.launch {
            val src = c.vod.source(site.key)
            if (src == null) {
                _ui.update { it.copy(homeLoading = false, refreshing = false, homeError = "这个站点的类型（type ${site.type}）当前版本还不支持") }
                return@launch
            }
            val timeout = (site.timeout ?: 15).coerceIn(5, 60) * 1000L
            val start = System.currentTimeMillis()
            val result = try {
                Result.success(withTimeout(timeout) { withContext(Dispatchers.IO) { src.home() } })
            } catch (e: CancellationException) {
                if (e is kotlinx.coroutines.TimeoutCancellationException) Result.failure(IllegalStateException("站点 ${timeout / 1000} 秒没有响应")) else throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            val elapsed = System.currentTimeMillis() - start
            c.sites.value.configKey?.let { key ->
                runCatching { c.siteDirectory.recordLatency(key, site.key, elapsed, result.isSuccess, result.exceptionOrNull()?.message?.take(80)) }
            }
            result.onSuccess { home ->
                val classes = orderClasses(home.classes, site.categories)
                siteItems = home.items
                siteTitle = null
                _ui.update {
                    it.copy(
                        homeLoading = false, refreshing = false, homeLoaded = true, classes = classes, filters = home.filters,
                        homeItems = home.items, tab = it.tab.coerceAtMost(classes.size),
                    )
                }
                publishRec()
                val tab = _ui.value.tab
                if (tab > 0) _ui.value.currentClass?.let { loadCategory(it.typeId, reset = true) }
                // 站点没有推荐：拿第一个分类的第一页顶上（设计稿 S03「站点没有推荐时这一行换成……」）
                if (home.items.isEmpty() && classes.isNotEmpty()) fillRecommendations(site, classes.first())
            }.onFailure { e ->
                _ui.update { it.copy(homeLoading = false, refreshing = false, homeError = e.message ?: "加载失败") }
            }
        }
    }

    private suspend fun fillRecommendations(site: Site, cls: VodClass) {
        val src = c.vod.source(site.key) ?: return
        val page = runCatching { withContext(Dispatchers.IO) { src.category(cls.typeId, 1, defaultFilters(cls.typeId)) } }.getOrNull() ?: return
        if (_ui.value.site?.key != site.key) return
        siteItems = page.items
        siteTitle = cls.typeName
        publishRec()
    }

    // ------------------------------------------------------------------------------- 首页推荐来源

    /** 按 [recPref] 决定推荐区放什么：豆瓣热播 / 站点推荐 / 观看历史；取不到时退回站点推荐。 */
    private fun publishRec() {
        val history = _ui.value.history
        val douban = doubanItems
        when {
            recPref == HomeRec.History && history.isNotEmpty() ->
                _ui.update { it.copy(homeItems = history.take(30).map(::historyItem), recTitle = "观看历史", recSource = HomeRec.History) }
            recPref == HomeRec.Douban && !douban.isNullOrEmpty() ->
                _ui.update { it.copy(homeItems = douban, recTitle = DoubanHot.TITLE, recSource = HomeRec.Douban) }
            else -> _ui.update { it.copy(homeItems = siteItems, recTitle = siteTitle, recSource = HomeRec.Source) }
        }
        if (recPref == HomeRec.Douban && douban == null && doubanJob?.isActive != true) {
            doubanJob = viewModelScope.launch {
                val list = runCatching { DoubanHot.fetch(c.okHttp) }
                    .onFailure { e -> if (e is CancellationException) throw e; AppLog.w("Home", "豆瓣热播取不到：${e.message}") }
                    .getOrNull()
                doubanItems = list.orEmpty()
                if (list.isNullOrEmpty()) _events.emit(HomeEvent.Message("豆瓣热播没取到，先显示站点推荐"))
                publishRec()
            }
        }
    }

    private fun historyItem(r: VodRecord) = VodItem(
        vodId = HISTORY_PREFIX + r.id,
        vodName = r.vodName,
        vodPic = r.vodPic,
        vodRemarks = listOf(r.siteName, r.episodeName.ifBlank { "第 ${r.episodeIndex + 1} 集" }).filter(String::isNotBlank).joinToString(" · "),
    )

    /** 豆瓣条目点开走全站搜索；观看历史条目点开接着播。其余返回 null，照常进详情。 */
    fun recRoute(item: VodItem): NavKey? = when {
        DoubanHot.isSearch(item) -> SearchQueryRoute(item.vodName)
        item.vodId.startsWith(HISTORY_PREFIX) -> _ui.value.history.firstOrNull { HISTORY_PREFIX + it.id == item.vodId }
            ?.let { VodPlayerRoute(it.sourceKey, it.vodId, it.vodName, it.vodPic, it.flag, it.episodeIndex) }
        else -> null
    }

    /** 站点 categories 只作快捷标签（规范 §4.2.4）：给了就按它的顺序排、只留这些，其余照站点返回。 */
    private fun orderClasses(classes: List<VodClass>, categories: List<String>): List<VodClass> {
        if (categories.isEmpty()) return classes
        val picked = categories.mapNotNull { name -> classes.firstOrNull { it.typeName == name } }
        return picked.ifEmpty { classes }
    }

    fun retryHome() {
        _ui.value.site?.let { loadHome(it) }
    }

    /** 下拉刷新：重新请求当前站点（设计稿 S03）。 */
    fun refresh() {
        val s = _ui.value
        val site = s.site ?: return
        loadHome(site, refresh = true)
    }

    fun selectTab(index: Int) {
        val s = _ui.value
        if (index == s.tab) return
        _ui.update { it.copy(tab = index) }
        val cls = s.classes.getOrNull(index - 1) ?: return
        val st = s.category(cls.typeId)
        if (!st.loaded && !st.loading) loadCategory(cls.typeId, reset = true)
    }

    // ------------------------------------------------------------------------------- 分类与筛选

    /** 每组默认选中 init 对应的项；没有 init 时选中第一项（设计稿 S06）。 */
    fun defaultFilters(typeId: String): Map<String, String> =
        _ui.value.filters[typeId].orEmpty().mapNotNull { f ->
            val v = f.init?.takeIf { i -> f.values.any { it.value == i } } ?: f.values.firstOrNull()?.value
            v?.let { f.key to it }
        }.toMap()

    fun loadCategory(typeId: String, reset: Boolean) {
        val site = _ui.value.site ?: return
        val current = _ui.value.category(typeId)
        if (!reset && (current.loading || current.loadingMore || !current.hasMore)) return
        val filters = if (current.filters.isEmpty() && current.page == 0) defaultFilters(typeId) else current.filters
        val page = if (reset) 1 else current.page + 1
        categoryJobs[typeId]?.cancel()
        setCategory(typeId) {
            if (reset) it.copy(loading = true, error = null, moreError = null, filters = filters, items = if (it.filters == filters) it.items else emptyList())
            else it.copy(loadingMore = true, moreError = null, filters = filters)
        }
        categoryJobs[typeId] = viewModelScope.launch {
            val src = c.vod.source(site.key)
            if (src == null) {
                setCategory(typeId) { it.copy(loading = false, loadingMore = false, error = "当前版本不支持这个站点") }
                return@launch
            }
            val timeout = (site.timeout ?: 15).coerceIn(5, 60) * 1000L
            val result = try {
                Result.success(withTimeout(timeout) { withContext(Dispatchers.IO) { src.category(typeId, page, filters) } })
            } catch (e: CancellationException) {
                if (e is kotlinx.coroutines.TimeoutCancellationException) Result.failure(IllegalStateException("站点 ${timeout / 1000} 秒没有响应")) else throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            result.onSuccess { p ->
                setCategory(typeId) { st ->
                    val base = if (reset) emptyList() else st.items
                    val seen = base.mapTo(HashSet()) { it.vodId }
                    val merged = base + p.items.filter { seen.add(it.vodId) }
                    // 站点给的 pagecount 不可信时：这一页没有新条目就当到底了
                    val pageCount = if (p.items.isEmpty() || merged.size == base.size && !reset) p.page.coerceAtLeast(page) else maxOf(p.pageCount, p.page)
                    st.copy(items = merged, page = page, pageCount = pageCount, loading = false, loadingMore = false, error = null, moreError = null)
                }
            }.onFailure { e ->
                val msg = e.message ?: "加载失败"
                setCategory(typeId) { if (reset) it.copy(loading = false, error = msg) else it.copy(loadingMore = false, moreError = msg) }
            }
        }
    }

    fun loadMore(typeId: String) = loadCategory(typeId, reset = false)

    /** 点选即生效：每次改筛选都重新请求第 1 页。 */
    fun setFilter(typeId: String, key: String, value: String) {
        val st = _ui.value.category(typeId)
        val base = st.filters.ifEmpty { defaultFilters(typeId) }
        if (base[key] == value) return
        setCategory(typeId) { it.copy(filters = base + (key to value)) }
        loadCategory(typeId, reset = true)
    }

    fun resetFilters(typeId: String) {
        setCategory(typeId) { it.copy(filters = defaultFilters(typeId)) }
        loadCategory(typeId, reset = true)
    }

    private fun setCategory(typeId: String, block: (CategoryState) -> CategoryState) {
        _ui.update { it.copy(categories = it.categories + (typeId to block(it.category(typeId)))) }
    }

    // ------------------------------------------------------------------------------- 站点与配置

    /** 切站点；[undo] 不为空时首页给 4 秒的撤销（设计稿 S04）。 */
    fun selectSite(key: String, announce: Boolean = true) {
        val previous = _ui.value.site
        if (previous?.key == key) return
        viewModelScope.launch {
            c.sources.setActiveSite(key)
            val name = c.sites.value.entries.firstOrNull { it.key == key }?.site?.name ?: key
            if (announce && previous != null) _events.emit(HomeEvent.SiteSwitched(name, previous.key))
        }
    }

    /** 源胶囊左右滑动：在最近 3 个站点里前后切换。 */
    fun cycleSite(forward: Boolean) {
        val s = _ui.value
        val list = s.recentSites
        if (list.size < 2) return
        val i = list.indexOfFirst { it.key == s.site?.key }.coerceAtLeast(0)
        val next = list[(i + if (forward) 1 else list.size - 1) % list.size]
        selectSite(next.key)
    }

    fun reloadConfig() = c.sources.reload()

    fun useCache() {
        c.sources.useCache()
    }

    fun select(sub: Subscription) = c.sources.select(sub)

    fun dismissNotice(never: Boolean) {
        val n = (c.sources.state.value as? ConfigState.Ready)?.config?.notice ?: return
        if (never) viewModelScope.launch { c.vodPrefs.dismissNotice(noticeHash(n)) }
        _ui.update { it.copy(notice = null) }
    }

    /** 首次进入首页提示一次源胶囊的用法（设计稿 S02「添加之后」）。 */
    suspend fun consumeSourceTip(): Boolean {
        if (c.vodPrefs.sourceTipShown.first()) return false
        c.vodPrefs.markSourceTipShown()
        return true
    }

    /** 卡片带 action（爬虫自定义动作）时透传给站点，结果以提示条显示。 */
    fun runAction(siteKey: String, action: String) {
        viewModelScope.launch {
            val src = c.vod.source(siteKey) ?: return@launch
            val result = runCatching { withContext(Dispatchers.IO) { src.action(action) } }
            val msg = result.getOrNull()?.let { r -> extractMessage(r) } ?: result.exceptionOrNull()?.message ?: "已执行"
            _events.emit(HomeEvent.Message(msg))
        }
    }

    private fun extractMessage(raw: String): String {
        val m = Regex("\"(?:msg|message|toast)\"\\s*:\\s*\"([^\"]*)\"").find(raw)?.groupValues?.get(1)
        return (m ?: raw).take(120)
    }

    /** 历史条目的站点是否还在当前配置里（不在时继续观看改走同名搜索）。 */
    fun hasSite(key: String): Boolean = _ui.value.ready?.config?.sites?.any { it.key == key } == true

    companion object {
        private const val HISTORY_PREFIX = "mhistory:"

        fun noticeHash(text: String): String = text.hashCode().toUInt().toString(16) + ":" + text.length
    }
}

sealed interface HomeEvent {
    data class Message(val text: String) : HomeEvent
    data class SiteSwitched(val name: String, val previousKey: String) : HomeEvent
}

/** 「继续观看」只放还没看完、站点还在的点播记录。 */
internal fun List<VodRecord>.continueWatching(hasSite: (String) -> Boolean, hidden: Map<String, Long> = emptyMap()): List<VodRecord> =
    filter { !it.finished && hasSite(it.sourceKey) && (hidden["${it.sourceKey}|${it.vodId}"] ?: 0L) < it.updateTime }.take(12)

internal val VodRecord.progressFraction: Float
    get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

/** 排序组单独拿出来（设计稿 S06）：名为「排序」或 key 为 by / sort / order 的一组。 */
internal val VodFilter.isSort: Boolean
    get() = name.contains("排序") || key.lowercase() in setOf("by", "sort", "order", "orderby")
