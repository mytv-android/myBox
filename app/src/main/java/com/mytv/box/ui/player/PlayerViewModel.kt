package com.mytv.box.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mytv.box.AppContainer
import com.mytv.box.data.ConfigState
import com.mytv.box.data.db.VodRecord
import com.mytv.box.tvbox.Episode
import com.mytv.box.tvbox.PlayLine
import com.mytv.box.tvbox.PlayTarget
import com.mytv.box.tvbox.VodDetail
import com.mytv.box.ui.navigation.LivePlayerRoute
import com.mytv.box.ui.navigation.SubtitleRef
import com.mytv.box.ui.navigation.UrlPlayerRoute
import com.mytv.box.ui.navigation.VodPlayerRoute
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import androidx.navigation3.runtime.NavKey

/** 交给播放器的一路媒体：地址 + 请求头 + 外挂字幕 + 起播位置。 */
data class PlayableMedia(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<SubtitleRef> = emptyList(),
    val startPositionMs: Long = 0,
    /** 站点 / 解析给的完整播放目标（字幕、弹幕、跳过区间、多画质都在里面）；直链为 null。 */
    val target: PlayTarget? = null,
)

sealed interface PlayerPhase {
    data class Loading(val label: String) : PlayerPhase
    data class Ready(val media: PlayableMedia) : PlayerPhase
    /** 站点只给了网页地址，需要 WebView 嗅探出真实媒体地址。 */
    data class NeedsSniff(val target: PlayTarget, val pages: List<String>) : PlayerPhase
    data class Failed(val message: String) : PlayerPhase
}

data class PlayerUiState(
    val title: String = "",
    val subtitle: String = "",
    val phase: PlayerPhase = PlayerPhase.Loading("正在获取播放地址"),
    /** 点播：当前线路的全部选集，播放页的选集面板 / 下一集用。 */
    val episodes: List<Episode> = emptyList(),
    val episodeIndex: Int = 0,
    val lines: List<PlayLine> = emptyList(),
    val lineFlag: String = "",
    /** 同一路媒体的第几个备用地址（直链多地址、直播多线路）。 */
    val urlIndex: Int = 0,
    val urlCount: Int = 1,
)

/**
 * 播放页的数据部分：把三种路由（点播 / 直链 / 直播）统一成 [PlayableMedia]，并负责历史与进度。
 * ExoPlayer 本身在界面里创建（要 Context 和生命周期），这里只管「播什么」和「记到哪」。
 */
class PlayerViewModel(private val c: AppContainer, private val route: NavKey) : ViewModel() {
    private val _ui = MutableStateFlow(PlayerUiState())
    val ui: StateFlow<PlayerUiState> = _ui.asStateFlow()

    private var detail: VodDetail? = null
    private var loadJob: Job? = null

    init {
        when (route) {
            is VodPlayerRoute -> {
                _ui.update { it.copy(title = route.vodName, lineFlag = route.flag, episodeIndex = route.episodeIndex) }
                loadVod(route.episodeIndex, route.startPositionMs)
            }
            is UrlPlayerRoute -> {
                _ui.update { it.copy(title = route.title, urlCount = route.urls.size) }
                loadUrl(0)
            }
            is LivePlayerRoute -> {
                _ui.update { it.copy(title = route.channel, subtitle = route.group) }
                loadLive(0)
            }
            else -> _ui.update { it.copy(phase = PlayerPhase.Failed("不支持的播放请求")) }
        }
    }

    // ------------------------------------------------------------------------------------ 点播

    private fun loadVod(index: Int, startPositionMs: Long?) {
        val r = route as VodPlayerRoute
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _ui.update { it.copy(phase = PlayerPhase.Loading("正在获取播放地址"), episodeIndex = index) }
            val d = detail ?: runCatching { c.vod.detail(r.siteKey, r.vodId) }.getOrNull()
            if (d == null) {
                _ui.update { it.copy(phase = PlayerPhase.Failed("详情加载失败，站点可能已经失效")) }
                return@launch
            }
            detail = d
            val flag = _ui.value.lineFlag.ifEmpty { r.flag }
            val line = d.lines.firstOrNull { it.flag == flag } ?: d.lines.firstOrNull()
            val ep = line?.episodes?.getOrNull(index)
            if (line == null || ep == null) {
                _ui.update { it.copy(phase = PlayerPhase.Failed("找不到这一集")) }
                return@launch
            }
            _ui.update {
                it.copy(
                    title = d.vodName,
                    subtitle = if (line.episodes.size > 1) ep.name else "",
                    lines = d.lines, lineFlag = line.flag, episodes = line.episodes, episodeIndex = index,
                )
            }
            val start = startPositionMs ?: c.history.position(r.siteKey, r.vodId, line.flag, index) ?: 0L
            runCatching { c.vod.resolve(r.siteKey, line.flag, ep.url) }.fold(
                onSuccess = { target ->
                    val phase = if (target.needsParse) {
                        val pages = c.vod.sniffPages(target)
                        if (pages.isEmpty()) PlayerPhase.Failed(target.message ?: "这条线路需要解析，但配置里没有可用的解析接口")
                        else PlayerPhase.NeedsSniff(target, pages)
                    } else if (target.url.isBlank()) {
                        PlayerPhase.Failed(target.message ?: "站点没有返回播放地址")
                    } else {
                        PlayerPhase.Ready(
                            PlayableMedia(
                                url = target.playUrl.takeIf { it.isNotBlank() && !it.startsWith("json:") && !it.startsWith("parse:") }
                                    ?.let { it + target.url } ?: target.url,
                                headers = target.headers,
                                subtitles = target.subtitles.map { s -> SubtitleRef(s.url, s.name, s.mimeType, s.lang) },
                                startPositionMs = target.positionMs ?: start,
                                target = target,
                            ),
                        )
                    }
                    _ui.update { it.copy(phase = phase) }
                },
                onFailure = { e -> _ui.update { it.copy(phase = PlayerPhase.Failed(e.message ?: "解析失败")) } },
            )
        }
    }

    /** 嗅探器拿到真实地址后回填。 */
    fun onSniffed(url: String, headers: Map<String, String>) {
        val phase = _ui.value.phase as? PlayerPhase.NeedsSniff ?: return
        val r = route as? VodPlayerRoute
        viewModelScope.launch {
            val start = r?.let { c.history.position(it.siteKey, it.vodId, _ui.value.lineFlag, _ui.value.episodeIndex) } ?: 0L
            _ui.update {
                it.copy(phase = PlayerPhase.Ready(PlayableMedia(url, phase.target.headers + headers, startPositionMs = start, target = phase.target)))
            }
        }
    }

    fun playEpisode(index: Int) {
        if (route !is VodPlayerRoute) return
        if (index !in _ui.value.episodes.indices) return
        loadVod(index, null)
    }

    fun switchLine(flag: String) {
        if (route !is VodPlayerRoute) return
        val line = detail?.lines?.firstOrNull { it.flag == flag } ?: return
        _ui.update { it.copy(lineFlag = flag) }
        loadVod(_ui.value.episodeIndex.coerceAtMost(line.episodes.lastIndex).coerceAtLeast(0), null)
    }

    /** 播完一集：有下一集就接着播，返回是否还有下一集。 */
    fun onEnded(): Boolean {
        val s = _ui.value
        if (route is VodPlayerRoute && s.episodeIndex + 1 < s.episodes.size) {
            viewModelScope.launch { saveProgress(0, 0, finishedEpisode = true) }
            loadVod(s.episodeIndex + 1, 0)
            return true
        }
        return false
    }

    // ------------------------------------------------------------------------------------ 直链

    private fun loadUrl(index: Int) {
        val r = route as UrlPlayerRoute
        val url = r.urls.getOrNull(index) ?: run {
            _ui.update { it.copy(phase = PlayerPhase.Failed("没有可播放的地址")) }
            return
        }
        viewModelScope.launch {
            val start = r.startPositionMs
                ?: if (r.sourceKey != null && r.itemId != null) c.history.position(r.sourceKey, r.itemId, "", 0) ?: 0L else 0L
            _ui.update {
                it.copy(urlIndex = index, phase = PlayerPhase.Ready(PlayableMedia(url, r.headers, r.subtitles, start)))
            }
        }
    }

    // ------------------------------------------------------------------------------------ 直播

    private fun loadLive(urlIndex: Int) {
        val r = route as LivePlayerRoute
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _ui.update { it.copy(phase = PlayerPhase.Loading("正在打开频道")) }
            val live = (c.sources.state.value as? ConfigState.Ready)?.config?.lives?.getOrNull(r.liveIndex)
            if (live == null) {
                _ui.update { it.copy(phase = PlayerPhase.Failed("直播源已不在当前配置里")) }
                return@launch
            }
            val channel = runCatching { c.live.load(live) }.getOrNull()
                ?.firstOrNull { it.name == r.group }?.channels?.firstOrNull { it.name == r.channel }
            val url = channel?.urls?.getOrNull(urlIndex)
            if (url == null) {
                _ui.update { it.copy(phase = PlayerPhase.Failed("频道没有可用的线路")) }
                return@launch
            }
            val headers = buildMap { live.ua?.takeIf { it.isNotBlank() }?.let { put("User-Agent", it) } }
            _ui.update { it.copy(urlIndex = urlIndex, urlCount = channel.urls.size, phase = PlayerPhase.Ready(PlayableMedia(url, headers))) }
        }
    }

    // ------------------------------------------------------------------------------------ 公共

    /** 播放出错：还有备用地址就换下一个，返回是否换了。 */
    fun onError(message: String): Boolean {
        val s = _ui.value
        if (s.urlIndex + 1 < s.urlCount) {
            when (route) {
                is UrlPlayerRoute -> loadUrl(s.urlIndex + 1)
                is LivePlayerRoute -> loadLive(s.urlIndex + 1)
                else -> Unit
            }
            return true
        }
        _ui.update { it.copy(phase = PlayerPhase.Failed(message)) }
        return false
    }

    fun retry() {
        when (route) {
            is VodPlayerRoute -> loadVod(_ui.value.episodeIndex, null)
            is UrlPlayerRoute -> loadUrl(0)
            is LivePlayerRoute -> loadLive(0)
        }
    }

    /** 定时（每 5 秒）和离开时调用：写逐集进度和观看历史。直播不记。 */
    suspend fun saveProgress(positionMs: Long, durationMs: Long, finishedEpisode: Boolean = false) {
        val s = _ui.value
        when (val r = route) {
            is VodPlayerRoute -> {
                if (s.episodes.isEmpty()) return
                val siteName = (c.sources.state.value as? ConfigState.Ready)?.config?.sites?.firstOrNull { it.key == r.siteKey }?.name.orEmpty()
                if (finishedEpisode) c.history.clearPosition(r.siteKey, r.vodId, s.lineFlag, s.episodeIndex)
                else c.history.savePosition(r.siteKey, r.vodId, s.lineFlag, s.episodeIndex, positionMs)
                c.history.record(
                    VodRecord(
                        sourceKey = r.siteKey, vodId = r.vodId, updateTime = 0, siteName = siteName,
                        vodName = detail?.vodName ?: r.vodName, vodPic = detail?.vodPic ?: r.vodPic, vodRemarks = detail?.vodRemarks,
                        flag = s.lineFlag, episodeIndex = s.episodeIndex,
                        episodeName = s.episodes.getOrNull(s.episodeIndex)?.name.orEmpty(),
                        positionMs = positionMs, durationMs = durationMs,
                    ),
                )
            }
            is UrlPlayerRoute -> {
                val key = r.sourceKey ?: return
                val id = r.itemId ?: return
                c.history.savePosition(key, id, "", 0, positionMs)
                c.history.record(
                    VodRecord(
                        sourceKey = key, vodId = id, updateTime = 0, vodName = r.title, vodPic = r.pic,
                        positionMs = positionMs, durationMs = durationMs,
                    ),
                )
            }
            else -> Unit
        }
    }
}
