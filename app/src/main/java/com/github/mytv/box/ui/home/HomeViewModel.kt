package com.github.mytv.box.ui.home

import android.content.Context
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.data.HomeRec
import com.github.mytv.box.diag.AppLog
import com.github.mytv.box.ui.navigation.SearchQueryRoute
import com.github.mytv.box.ui.navigation.VodPlayerRoute
import com.github.mytv.box.vod.DoubanHot
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.data.Subscription
import com.github.mytv.box.tvbox.Depot
import com.github.mytv.box.data.db.VodRecord
import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.tvbox.VodClass
import com.github.mytv.box.tvbox.VodFilter
import com.github.mytv.box.tvbox.VodItem
import com.github.mytv.box.vod.LoadFailure
import com.github.mytv.box.vod.LoadProgress
import com.github.mytv.box.vod.SiteEntry
import com.github.mytv.box.vod.db.ConfigMeta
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
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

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
    /** 失败页上点过几次「重试」（设计稿 S20 诊断信息：已重试 N 次）。 */
    val configRetries: Int = 0,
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
    /** 配置公告；多行时首页左右滑动分页（设计稿 S20「多条公告」）。 */
    val notices: List<String> = emptyList(),
    val offline: Boolean = false,
    val hasCache: Boolean = false,
    /** 推荐区实际显示的来源（设置 › 首页推荐；豆瓣取不到、没有历史时退回站点推荐）。 */
    val recSource: HomeRec = HomeRec.Source,
    /** 配置自带的壁纸（设置 › 外观 › 首页壁纸 打开时）：没有推荐海报时铺在首页背后。 */
    val wallpaper: String? = null,
    /** 媒体库里已添加的 Emby / Jellyfin 账号数。 */
    val embyCount: Int = 0,
    /** 媒体库里已添加的网盘 / NAS 位置数。 */
    val driveCount: Int = 0,
) {
    val ready: ConfigState.Ready? get() = config as? ConfigState.Ready

    /** 只有媒体服务器 / 网盘、没有点播站点时，首页以媒体库为主（设计稿 S02「跳过」）。 */
    val hasLibrary: Boolean get() = embyCount + driveCount > 0

    /** 推荐区标题：只显示分类名或豆瓣热播、观看历史，不带站点名。 */
    fun recHeader(): String = recTitle ?: "推荐"
    val currentClass: VodClass? get() = classes.getOrNull(tab - 1)
    fun category(typeId: String): CategoryState = categories[typeId] ?: CategoryState()
}

/** 一个站点离开时的首页快照：切回来先还原内容与分类状态，滚动位置才恢复得回来（设计稿 S04）。 */
private data class SiteSnapshot(
    val classes: List<VodClass>,
    val filters: Map<String, List<VodFilter>>,
    val siteItems: List<VodItem>,
    val siteTitle: String?,
    val categories: Map<String, CategoryState>,
    val tab: Int,
)

/** 首页（设计稿 S01–S03）：配置加载过程、欢迎页、站点首页、分类分页与筛选。 */
class HomeViewModel(private val c: AppContainer, context: Context? = null) : ViewModel() {
    private val _ui = MutableStateFlow(HomeUiState())
    val ui: StateFlow<HomeUiState> = _ui.asStateFlow()

    /** 壁纸按 md5(url) 缓存到本机，失败进黑名单（设计稿 S01）。 */
    private val wallpapers = context?.let { WallpaperCache(it.applicationContext, c.okHttp) }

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
    /** 每个站点上次停留的分类 Tab（0 = 推荐）：切走再切回来时恢复（设计稿 S04「回到上一个站点及其滚动位置」）。 */
    private val siteTabs = HashMap<String, Int>()
    /**
     * 每个站点最后一次成功展示的快照：切走再切回来时先还原内容与分类状态，
     * LazyGridState 保留的滚动位置才有足够的条目可恢复（设计稿 S04 撤销切换）。
     */
    private val siteSnapshots = HashMap<String, SiteSnapshot>()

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
        // 断网横幅消失后自动重载当前页（设计稿 S20）：首页重拉，分类页重新请求第 1 页。
        viewModelScope.launch {
            var wasOffline = false
            c.network.online.collect { on ->
                _ui.update { it.copy(offline = !on) }
                if (on && wasOffline) {
                    refresh()
                    _ui.value.currentClass?.let { loadCategory(it.typeId, reset = true) }
                }
                wasOffline = !on
            }
        }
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
        // Conflux 扩展装 / 删或在包详情里增删实例后，首页上的小组件立即跟着变
        viewModelScope.launch {
            c.conflux.state
                .map { state -> state.packages.map { "${it.id}@${it.manifest.version}#${it.instances.size}" } }
                .distinctUntilChanged()
                .collect {
                    if (_ui.value.site?.key?.startsWith("conflux:") == true) refresh()
                }
        }
        // 设置 › 外观 › 首页壁纸：用配置里的第一张壁纸；按 md5(url) 缓存，失败进黑名单不重试（设计稿 S01）
        viewModelScope.launch {
            combine(c.settings.settings.map { it.homeWallpaper }, c.sources.state) { on, state ->
                if (!on) null else (state as? ConfigState.Ready)?.config?.let { cfg -> cfg.wallpapers.firstOrNull() ?: cfg.wallpaper }
            }.distinctUntilChanged().collect { w ->
                val local = w?.let { wallpapers?.resolve(it) }
                _ui.update { it.copy(wallpaper = local) }
            }
        }
        // 只有媒体服务器 / 网盘时，首页以媒体库为主（设计稿 S02）：统计媒体库里的账号与位置
        viewModelScope.launch {
            combine(c.media.emby.accounts, c.media.drives.drives) { emby, drives -> emby.size to drives.size }
                .collect { (emby, drives) -> _ui.update { it.copy(embyCount = emby, driveCount = drives) } }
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
                val texts = notice?.lines()?.map(String::trim)?.filter(String::isNotEmpty).orEmpty()
                _ui.update { it.copy(notices = if (notice != null && noticeHash(notice) != dismissed) texts else emptyList()) }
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
                    val refreshed = ready != null && !ready.fromCache && (before.config as? ConfigState.Ready)?.fromCache == true
                    _ui.update {
                        it.copy(
                            config = state, site = site,
                            siteEntry = c.sites.value.entries.firstOrNull { e -> e.key == site?.key },
                            configRetries = if (state is ConfigState.Ready) 0 else it.configRetries,
                        )
                    }
                    when {
                        site == null -> {
                            homeJob?.cancel()
                            lastSiteKey = null
                            siteItems = emptyList()
                            siteTitle = null
                            _ui.update { it.copy(classes = emptyList(), homeItems = emptyList(), homeError = null, homeLoading = false, homeLoaded = false, categories = emptyMap(), tab = 0) }
                        }
                        shouldReloadHome(site, before, lastSiteKey, refreshed) -> loadHome(site)
                    }
                }
        }
    }

    // ------------------------------------------------------------------------------- 站点首页

    private fun loadHome(site: Site, refresh: Boolean = false) {
        // 切走时把当前站点的内容与分类状态存下来，回来时先还原（设计稿 S04 撤销切换）
        val previousKey = lastSiteKey
        if (!refresh && previousKey != null && previousKey != site.key) {
            siteSnapshots[previousKey] = SiteSnapshot(
                classes = _ui.value.classes,
                filters = _ui.value.filters,
                siteItems = siteItems,
                siteTitle = siteTitle,
                categories = _ui.value.categories,
                tab = _ui.value.tab,
            )
        }
        lastSiteKey = site.key
        homeJob?.cancel()
        categoryJobs.values.forEach { it.cancel() }
        categoryJobs.clear()
        val snapshot = if (refresh) null else siteSnapshots[site.key]
        _ui.update {
            it.copy(
                homeLoading = !refresh, refreshing = refresh, homeError = null,
                classes = if (refresh) it.classes else snapshot?.classes.orEmpty(),
                homeItems = if (refresh) it.homeItems else snapshot?.siteItems.orEmpty(),
                filters = if (refresh) it.filters else snapshot?.filters.orEmpty(),
                categories = if (refresh) {
                    it.categories.mapValues { (_, v) -> v.copy(items = emptyList(), page = 0) }
                } else {
                    // 离开时可能正在请求：还原成静止状态，等当前分类按需重新请求
                    snapshot?.categories.orEmpty().mapValues { (_, v) -> v.copy(loading = false, loadingMore = false, error = null, moreError = null) }
                },
                tab = if (refresh) it.tab else snapshot?.tab ?: 0, homeLoaded = false, recTitle = null,
            )
        }
        if (!refresh) {
            siteItems = snapshot?.siteItems.orEmpty()
            siteTitle = snapshot?.siteTitle
        } else if (recPref == HomeRec.Douban) {
            doubanItems = null
        }
        publishRec()
        homeJob = viewModelScope.launch {
            val src = c.vod.source(site.key)
            if (src == null) {
                _ui.update { it.copy(homeLoading = false, refreshing = false, homeLoaded = true, homeError = "这个站点的类型（type ${site.type}）当前版本还不支持") }
                return@launch
            }
            val timeout = (site.timeout ?: 15).coerceIn(5, 60) * 1000L
            val start = System.currentTimeMillis()
            val result = try {
                src.prepare()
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
                    // 非刷新（含从别的站点切回来）时恢复这个站点上次的分类 Tab（设计稿 S04）
                    val desired = if (refresh) it.tab else siteTabs[site.key] ?: it.tab
                    it.copy(
                        homeLoading = false, refreshing = false, homeLoaded = true, classes = classes, filters = home.filters,
                        homeItems = home.items, tab = desired.coerceAtMost(classes.size),
                    )
                }
                publishRec()
                val tab = _ui.value.tab
                if (tab > 0) _ui.value.currentClass?.let { loadCategory(it.typeId, reset = true) }
                // 站点没有推荐：拿第一个分类的第一页顶上（设计稿 S03「站点没有推荐时这一行换成……」）
                if (home.items.isEmpty() && classes.isNotEmpty()) fillRecommendations(site, classes.first())
            }.onFailure { e ->
                // 本次加载已结束：整页错误由 RecommendFeed 按「有错误且没有任何内容」显示
                _ui.update { it.copy(homeLoading = false, refreshing = false, homeLoaded = true, homeError = e.message ?: "加载失败") }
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
        s.site?.key?.let { siteTabs[it] = index }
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
                src.prepare()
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

    /** 站点分类频道（设计稿 S03「站点分类频道」）露出来时按需请求第 1 页；已加载、正在加载或出过错时不重复请求。 */
    fun ensureCategory(typeId: String) {
        val st = _ui.value.category(typeId)
        if (!st.loaded && !st.loading && st.error == null) loadCategory(typeId, reset = true)
    }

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

    /** 遥控器频道 ±：在最近 3 个站点里前后切换。 */
    fun cycleSite(forward: Boolean) {
        val s = _ui.value
        val list = s.recentSites
        if (list.size < 2) return
        val i = list.indexOfFirst { it.key == s.site?.key }.coerceAtLeast(0)
        val next = list[(i + if (forward) 1 else list.size - 1) % list.size]
        selectSite(next.key)
    }

    fun reloadConfig() {
        _ui.update { it.copy(configRetries = it.configRetries + 1) }
        c.sources.reload()
    }

    /** 多仓订阅失败后换到另一条线路（设计稿 S20「换到线路二」）。 */
    fun selectLine(line: Depot) {
        val sub = _ui.value.subscription ?: return
        c.sources.selectLine(sub, line)
    }

    fun useCache() {
        c.sources.useCache()
    }

    fun select(sub: Subscription) = c.sources.select(sub)

    fun dismissNotice(never: Boolean) {
        val n = (c.sources.state.value as? ConfigState.Ready)?.config?.notice ?: return
        if (never) viewModelScope.launch { c.vodPrefs.dismissNotice(noticeHash(n)) }
        _ui.update { it.copy(notices = emptyList()) }
    }

    /** 首次进入首页提示一次去哪里切换站点（设计稿 S02「添加之后」；v0.6 起切源在「我的 › 片源」）。 */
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

/**
 * 配置更新后是否要（重新）加载首页：
 * - 换了站点：加载；
 * - 同一站点但站点地址变了（比如 Node 源重启后换了本机端口）：上次没加载完或失败过才重新加载，已经成功展示的不打断；
 * - 后台把冷启动用的缓存配置刷新成最新：之前首页失败过就自动重试一次。
 */
internal fun shouldReloadHome(site: Site?, before: HomeUiState, lastSiteKey: String?, refreshed: Boolean): Boolean {
    if (site == null) return false
    if (site.key != lastSiteKey) return true
    if (site != before.site && (!before.homeLoaded || before.homeError != null)) return true
    return refreshed && before.homeError != null
}

sealed interface HomeEvent {
    data class Message(val text: String) : HomeEvent
    data class SiteSwitched(val name: String, val previousKey: String) : HomeEvent
}

/**
 * 首页壁纸缓存（设计稿 S01 §3.7）：下载后按 `md5(url)` 存到 `cache/wallpaper/`，
 * 失败地址写入黑名单，之后不再重试；同一次运行里成功的地址只下载一次。
 */
private class WallpaperCache(context: Context, private val client: OkHttpClient) {
    private val dir = File(context.cacheDir, "wallpaper").apply { mkdirs() }
    private val badFile = File(dir, "blacklist.txt")
    private val bad = ConcurrentHashMap.newKeySet<String>().apply {
        runCatching { badFile.readLines().map(String::trim).filter(String::isNotEmpty).forEach(::add) }
    }
    private val memo = ConcurrentHashMap<String, String>()

    suspend fun resolve(url: String): String? {
        val u = url.trim()
        if (u.isEmpty()) return null
        // 本机文件与 assets 交给 Coil 自己读，不走下载缓存
        if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) return u
        val key = md5Hex(u)
        if (key in bad) return null
        memo[key]?.let { return it }
        val file = File(dir, key + ext(u))
        if (file.isFile && file.length() > 0) return file.toURI().toString().also { memo[key] = it }
        val local = withContext(Dispatchers.IO) { download(u, file) }
        if (local == null) {
            bad.add(key)
            runCatching { badFile.appendText(key + "\n") }
        } else {
            memo[key] = local
        }
        return local
    }

    private fun download(url: String, file: File): String? = runCatching {
        val request = Request.Builder().url(url).header("User-Agent", "myBox").build()
        client.newCall(request).execute().use { res ->
            if (!res.isSuccessful) error("HTTP ${res.code}")
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.delete()
            var total = 0L
            res.body.byteStream().use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > MAX_BYTES) error("壁纸太大")
                        output.write(buffer, 0, n)
                    }
                }
            }
            if (temp.length() == 0L) {
                temp.delete()
                error("壁纸为空")
            }
            if (file.exists()) file.delete()
            if (!temp.renameTo(file)) {
                temp.delete()
                error("无法写入 ${file.name}")
            }
            file.toURI().toString()
        }
    }.onFailure { AppLog.w("Home", "壁纸 ${url.take(100)} 下载失败：${it.message}") }.getOrNull()

    private fun ext(url: String): String {
        val path = url.substringBefore('?').substringBefore('#')
        val e = path.substringAfterLast('.', "").lowercase()
        return if (e in IMAGE_EXT) ".$e" else ".img"
    }

    private fun md5Hex(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    companion object {
        private const val MAX_BYTES = 20L * 1024 * 1024
        private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "gif", "avif", "bmp")
    }
}

/** 「继续观看」只放还没看完、站点还在的点播记录。 */
internal fun List<VodRecord>.continueWatching(hasSite: (String) -> Boolean, hidden: Map<String, Long> = emptyMap()): List<VodRecord> =
    filter { !it.finished && hasSite(it.sourceKey) && (hidden["${it.sourceKey}|${it.vodId}"] ?: 0L) < it.updateTime }.take(12)

internal val VodRecord.progressFraction: Float
    get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

/** 排序组单独拿出来（设计稿 S06）：名为「排序」或 key 为 by / sort / order 的一组。 */
internal val VodFilter.isSort: Boolean
    get() = name.contains("排序") || key.lowercase() in setOf("by", "sort", "order", "orderby")
