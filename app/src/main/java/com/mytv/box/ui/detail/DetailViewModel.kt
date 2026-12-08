package com.mytv.box.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mytv.box.AppContainer
import com.mytv.box.data.ConfigState
import com.mytv.box.data.db.VodCollect
import com.mytv.box.data.db.VodRecord
import com.mytv.box.tvbox.Episode
import com.mytv.box.tvbox.VodDetail
import com.mytv.box.ui.navigation.DetailRoute
import com.mytv.box.vod.SourceCandidate
import com.mytv.box.vod.TitleMatcher
import com.mytv.box.vod.db.VodPref
import com.mytv.box.vod.follow.FollowCheck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class DetailUiState(
    val detail: VodDetail? = null,
    val loading: Boolean = true,
    val error: String? = null,
    val siteName: String = "",
    /** 站点还在当前配置里（不在时只能换源）。 */
    val siteExists: Boolean = true,
    val line: Int = 0,
    val reverse: Boolean = false,
    /** 「另有 N 个站点有这部」。 */
    val alternatives: Int = 0,
    val fastest: SourceCandidate? = null,
)

/** 详情（设计稿 S08）：详情放在内存仓库（VodRepository 有缓存），路由只带站点 key 与 vod_id。 */
class DetailViewModel(private val c: AppContainer, val route: DetailRoute) : ViewModel() {
    private val _ui = MutableStateFlow(DetailUiState())
    val ui: StateFlow<DetailUiState> = _ui.asStateFlow()
    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val events: SharedFlow<String> = _events.asSharedFlow()

    val record: Flow<VodRecord?> = c.history.observe(route.siteKey, route.vodId)
    val collect: Flow<VodCollect?> = c.favorites.observe(route.siteKey, route.vodId)
    val grid: Flow<Boolean> = c.vodPrefs.detailGrid
    private val prefs = c.vodExtras.vodPrefs()
    private var altJob: Job? = null

    init {
        viewModelScope.launch { prefs.observe(route.siteKey, route.vodId).collect { p -> _ui.update { it.copy(reverse = p?.reverse == true) } } }
        load(refresh = false)
    }

    fun load(refresh: Boolean) {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            // 冷启动时配置可能还在读缓存：等它就绪再取站点
            withTimeoutOrNull(15_000) { c.sources.state.first { it is ConfigState.Ready || it is ConfigState.Failed } }
            val ready = c.sources.state.value as? ConfigState.Ready
            val site = ready?.config?.sites?.firstOrNull { it.key == route.siteKey }
            _ui.update { it.copy(siteName = site?.name ?: route.siteKey, siteExists = site != null) }
            if (site == null) {
                _ui.update { it.copy(loading = false, error = "站点「${route.siteKey}」已不在当前配置里") }
                return@launch
            }
            val result = try {
                Result.success(c.vod.detail(route.siteKey, route.vodId, refresh))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            val detail = result.getOrNull()
            if (detail == null) {
                _ui.update { it.copy(loading = false, error = result.exceptionOrNull()?.message ?: "站点没有返回这部片的详情") }
                return@launch
            }
            val rec = record.first()
            val lineIndex = rec?.flag?.let { f -> detail.lines.indexOfFirst { it.flag == f } }?.takeIf { it >= 0 } ?: 0
            _ui.update { it.copy(detail = detail, loading = false, error = null, line = lineIndex) }
            // 追更：进详情即标为已读
            c.follow.markSeen(route.siteKey, route.vodId, FollowCheck.episodeCount(detail))
            findAlternatives(detail)
        }
    }

    /** 后台用快速搜索找其它站点的同名影片（不补详情，换源面板打开时再补）。 */
    private fun findAlternatives(detail: VodDetail) {
        altJob?.cancel()
        altJob = viewModelScope.launch {
            delay(1200)
            val year = TitleMatcher.yearOf(detail.vodYear)
            c.changeSource.search(detail.vodName, year, route.siteKey, route.vodId, detail, withDetails = false).collect { s ->
                val others = s.candidates.filter { !it.isCurrent && it.match == TitleMatcher.Match.SAME }
                _ui.update { it.copy(alternatives = others.size, fastest = others.minByOrNull { c -> c.latencyMs }) }
            }
        }
    }

    fun selectLine(i: Int) = _ui.update { it.copy(line = i) }

    fun toggleReverse() {
        viewModelScope.launch {
            val p = prefs.get(route.siteKey, route.vodId) ?: VodPref(route.siteKey, route.vodId)
            prefs.upsert(p.copy(reverse = !p.reverse))
        }
    }

    fun setGrid(grid: Boolean) = viewModelScope.launch { c.vodPrefs.setDetailGrid(grid) }

    fun toggleFavorite() {
        viewModelScope.launch {
            val d = _ui.value.detail
            val old = c.favorites.get(route.siteKey, route.vodId)
            if (old != null) {
                c.favorites.remove(route.siteKey, route.vodId)
                _events.emit("已取消收藏")
            } else {
                c.favorites.add(
                    VodCollect(
                        sourceKey = route.siteKey, vodId = route.vodId, updateTime = 0,
                        name = d?.vodName ?: route.name, pic = d?.vodPic ?: route.pic, siteName = _ui.value.siteName,
                        remarks = d?.vodRemarks, episodeCount = d?.let(FollowCheck::episodeCount) ?: 0,
                    ),
                )
                _events.emit("已收藏")
            }
        }
    }

    /** 追更：没收藏的先收藏再打开追更。 */
    fun toggleFollow() {
        viewModelScope.launch {
            val d = _ui.value.detail
            val old = c.favorites.get(route.siteKey, route.vodId)
            if (old == null) {
                c.favorites.add(
                    VodCollect(
                        sourceKey = route.siteKey, vodId = route.vodId, updateTime = 0,
                        name = d?.vodName ?: route.name, pic = d?.vodPic ?: route.pic, siteName = _ui.value.siteName,
                        remarks = d?.vodRemarks, follow = true, episodeCount = d?.let(FollowCheck::episodeCount) ?: 0,
                    ),
                )
                _events.emit("已追更：有新集时会通知你")
            } else {
                c.follow.setFollow(old, !old.follow)
                _events.emit(if (old.follow) "已取消追更" else "已追更：有新集时会通知你")
            }
        }
    }

    fun download(indices: List<Int>) {
        val d = _ui.value.detail ?: return
        val line = d.lines.getOrNull(_ui.value.line) ?: return
        val eps: List<Pair<Int, Episode>> = indices.sorted().mapNotNull { i -> line.episodes.getOrNull(i)?.let { i to it } }
        if (eps.isEmpty()) return
        viewModelScope.launch {
            val n = c.downloads.enqueue(route.siteKey, _ui.value.siteName, route.vodId, d.vodName, d.vodPic ?: route.pic, line.flag, eps)
            _events.emit(if (n > 0) "已加入下载：$n 集" else "这些集已经在下载列表里了")
        }
    }

    fun freeSpace(): Long = c.downloads.freeSpace()
}
