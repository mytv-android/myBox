package com.github.mytv.box.ui.player

import com.github.mytv.box.diag.AppLog
import com.github.mytv.box.data.AutoChangeMode
import com.github.mytv.box.vod.CandidateOrder
import com.github.mytv.box.vod.CandidateSort
import com.github.mytv.box.vod.SourceCandidate
import com.github.mytv.box.vod.untilUsable
import com.github.mytv.box.vod.TitleMatcher
import com.github.mytv.box.vod.AutoChange
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.data.PlayResolver
import com.github.mytv.box.data.PlayerSettingsRepository
import com.github.mytv.box.data.PreparedSubtitle
import com.github.mytv.box.data.SkipTimes
import com.github.mytv.box.data.db.VodRecord
import com.github.mytv.box.tvbox.Episode
import com.github.mytv.box.tvbox.Parse
import com.github.mytv.box.tvbox.ParseOutcome
import com.github.mytv.box.tvbox.ParseResolver
import com.github.mytv.box.tvbox.PlayLine
import com.github.mytv.box.tvbox.PlayTarget
import com.github.mytv.box.tvbox.Quality
import com.github.mytv.box.tvbox.SkipSegment
import com.github.mytv.box.tvbox.SniffPage
import com.github.mytv.box.tvbox.VodDetail
import com.github.mytv.box.tvbox.danmaku.DanmakuItem
import com.github.mytv.box.tvbox.danmaku.DanmakuMatch
import com.github.mytv.box.torrent.P2pKind
import com.github.mytv.box.torrent.P2pLinks
import com.github.mytv.box.torrent.TorrentMeta
import com.github.mytv.box.torrent.TorrentPlayable
import com.github.mytv.box.torrent.TorrentSelection
import com.github.mytv.box.ui.navigation.UrlPlayerRoute
import com.github.mytv.box.ui.navigation.VodPlayerRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** S11 逐步清单里一步的状态。 */
enum class StepStatus { Pending, Running, Done, Failed, Skipped }

/** 解析清单的一行：[name] 显示名，[detail] 说明（「同时询问 4 个接口」「最后的办法，最多 20 秒」），[reason] 失败原因。 */
data class ParseStepUi(
    val name: String,
    val detail: String = "",
    val status: StepStatus = StepStatus.Pending,
    val reason: String? = null,
    val elapsedMs: Long = 0,
    val startedAt: Long = 0,
    /** 这一步实际请求的地址，只用于「复制诊断信息」（显示前隐去 token）。 */
    val url: String = "",
)

sealed interface PlayerPhase {
    data class Loading(val label: String) : PlayerPhase

    /** 正在逐步解析（设计稿 S11 第一屏）。 */
    data class Resolving(val steps: List<ParseStepUi>, val current: Int) : PlayerPhase

    /** 站点只给了网页地址，需要 WebView 嗅探出真实媒体地址（S11 第二屏）。[pageIndex] 是正在嗅探的页面。 */
    data class NeedsSniff(
        val target: PlayTarget,
        val pages: List<SniffPage>,
        val concurrent: Boolean = false,
        val pageIndex: Int = 0,
        val steps: List<ParseStepUi> = emptyList(),
        val siteClick: String? = null,
    ) : PlayerPhase

    /** 磁力 / 种子 / 迅雷链接：拿种子信息、选文件、边下边播（S11「磁力与迅雷」）。 */
    data class Torrent(val t: TorrentUi) : PlayerPhase

    data class Ready(val media: PlayableMedia) : PlayerPhase

    /** 失败（S11 第三屏 / S20 站点提示）：[siteMessage] 是站点原样给的提示，[steps] 是每一步的结果。 */
    data class Failed(
        val message: String,
        val siteMessage: String? = null,
        val steps: List<ParseStepUi> = emptyList(),
        val diagnostics: String = "",
    ) : PlayerPhase
}

/** 弹幕的加载状态：[source] 说明来自哪里（站点 / 匹配到的片名）。 */
data class DanmakuState(
    val items: List<DanmakuItem> = emptyList(),
    val source: String = "",
    val loading: Boolean = false,
    val matches: List<DanmakuMatch> = emptyList(),
    val searching: Boolean = false,
    val message: String? = null,
    /** 正在发送实时弹幕。 */
    val sending: Boolean = false,
)

/** 在线搜索字幕的一条结果；[url] 为空时只能展示、不能下载。 */
data class SubtitleHit(val title: String, val url: String?, val lang: String? = null, val format: String? = null)

data class SubtitleSearchState(
    val searching: Boolean = false,
    val results: List<SubtitleHit> = emptyList(),
    val message: String? = null,
)

/**
 * 播放失败后的自动换源提示（设计稿 S09）：3 秒倒计时、可取消 / 重试本线路 / 立即换。
 * [nextLine] 非空 = 先换本站下一条线路；否则 [nextSite] 是搜到的同名片源（已带原进度）。
 * [auto] 为 false 时是「只提示」档：不自动执行，等用户点。
 */
data class AutoChangePrompt(
    val title: String,
    val detail: String,
    val nextLabel: String,
    val secondsLeft: Int,
    val auto: Boolean,
    val tried: List<String> = emptyList(),
    val nextLine: String? = null,
    val nextSite: VodPlayerRoute? = null,
    val nextEpisode: Int = 0,
    val resumeMs: Long = 0,
)

data class PlayerUiState(
    val title: String = "",
    val subtitle: String = "",
    val siteName: String = "",
    val pic: String? = null,
    val phase: PlayerPhase = PlayerPhase.Loading("正在获取播放地址"),
    /** 点播：当前线路的全部选集。 */
    val episodes: List<Episode> = emptyList(),
    val episodeIndex: Int = 0,
    val lines: List<PlayLine> = emptyList(),
    val lineFlag: String = "",
    /** 直链多地址：第几个备用地址。 */
    val urlIndex: Int = 0,
    val urlCount: Int = 1,
    val qualities: List<Quality> = emptyList(),
    val qualityIndex: Int = 0,
    /** 解析器列表（「自动」在最前）；当前线路需要解析时线路面板才显示。 */
    val parses: List<Parse> = emptyList(),
    /** 用户指定的解析器名；null = 自动。 */
    val chosenParse: String? = null,
    /** 当前线路为什么需要解析；null = 直连。 */
    val parseReason: String? = null,
    val siteSkips: List<SkipSegment> = emptyList(),
    val userSkips: SkipTimes = SkipTimes(),
    val danmaku: DanmakuState = DanmakuState(),
    /** 站点给的提示（`msg`），原样显示。 */
    val siteMessage: String? = null,
    /** 需要解析时站点给的网页地址（失败页「用浏览器打开播放页」）。 */
    val pageUrl: String? = null,
    /** 失败后的自动换源提示（S09）。 */
    val autoChange: AutoChangePrompt? = null,
    /** 在线搜索字幕（S10）。 */
    val subtitleSearch: SubtitleSearchState = SubtitleSearchState(),
    /** 竖屏页的演职员（设计稿 S08/S10）。 */
    val people: List<String> = emptyList(),
    /** 竖屏页的同类推荐（设计稿 S08/S10）。 */
    val recommend: List<com.github.mytv.box.tvbox.VodItem> = emptyList(),
    val recommendTitle: String = "同类推荐",
) {
    val isVod: Boolean get() = episodes.isNotEmpty()
    val hasNext: Boolean get() = episodeIndex + 1 < episodes.size
    val hasPrevious: Boolean get() = episodeIndex > 0 && episodes.isNotEmpty()
    val episodeName: String get() = episodes.getOrNull(episodeIndex)?.name.orEmpty()
}

/**
 * 点播 / 直链播放页的数据部分：把路由统一成 [PlayableMedia]，负责解析（S11）、历史与进度、弹幕和外挂字幕。
 * ExoPlayer 本身在界面里创建（要 Context 和生命周期），这里只管「播什么」和「记到哪」。直播见 ui/live。
 */
class PlayerViewModel(private val c: AppContainer, private val route: NavKey) : ViewModel() {
    private val _ui = MutableStateFlow(PlayerUiState())
    val ui: StateFlow<PlayerUiState> = _ui.asStateFlow()

    private var detail: VodDetail? = null
    private var loadJob: Job? = null
    private var danmakuJob: Job? = null
    private var currentStep: Deferred<ParseOutcome>? = null
    private var siteTarget: PlayTarget? = null
    /** 当前媒体额外加的本地字幕（换集后清空）。 */
    private val extraSubtitles = ArrayList<PreparedSubtitle>()

    /** 自动换源档位（设置变化随时生效）。 */
    @Volatile private var autoChangeMode = AutoChangeMode.Auto
    private var autoChangeJob: Job? = null
    /** 本页面已经试过的线路（先换本站线路时避免绕圈）。 */
    private val triedLines = LinkedHashSet<String>()

    /** 下一集预解析（S11：片尾前 2 分钟）：过期就丢弃。 */
    private data class Prefetched(val key: String, val target: PlayTarget, val atMs: Long)
    private var prefetchJob: Job? = null
    private var prefetched: Prefetched? = null

    private val seriesKey: String? = when (route) {
        is VodPlayerRoute -> PlayerSettingsRepository.seriesKey(route.siteKey, route.vodId)
        is UrlPlayerRoute -> if (route.sourceKey != null && route.itemId != null) PlayerSettingsRepository.seriesKey(route.sourceKey, route.itemId) else null
        else -> null
    }

    init {
        when (route) {
            is VodPlayerRoute -> {
                _ui.update { it.copy(title = route.vodName, pic = route.vodPic, lineFlag = route.flag, episodeIndex = route.episodeIndex, siteName = siteName(route.siteKey)) }
                loadVod(route.episodeIndex, route.startPositionMs)
            }
            is UrlPlayerRoute -> {
                _ui.update { it.copy(title = route.title, pic = route.pic, urlCount = route.urls.size) }
                loadUrl(0)
            }
            else -> _ui.update { it.copy(phase = PlayerPhase.Failed("不支持的播放请求")) }
        }
        seriesKey?.let { key ->
            viewModelScope.launch { c.playerSettings.skipTimes(key).collect { t -> _ui.update { it.copy(userSkips = t) } } }
        }
        // 设置 › 解析 › 默认解析（parse_default）：还在当前配置里时作为初始选择
        viewModelScope.launch {
            val name = c.playerSettings.settings.first().parseDefault
            if (name.isNotBlank() && _ui.value.chosenParse == null) {
                val exists = (c.sources.state.value as? ConfigState.Ready)?.config?.parses?.any { it.name == name } == true
                if (exists) _ui.update { it.copy(chosenParse = name) }
            }
        }
        viewModelScope.launch { c.playerSettings.settings.collect { autoChangeMode = it.autoChangeMode } }
        // 别的应用分享进来的字幕（设计稿 S23「用 myBox 打开」）：加到正在播放的视频上
        viewModelScope.launch { c.subtitleInbox.collect { addLocalSubtitle(it.bytes, it.name) } }
        viewModelScope.launch { _ui.collect { state -> PlaybackTrace.record(route, state) } }
    }

    private fun siteName(siteKey: String): String =
        (c.sources.state.value as? ConfigState.Ready)?.config?.sites?.firstOrNull { it.key == siteKey }?.name.orEmpty()

    // ------------------------------------------------------------------------------------ 点播

    private fun loadVod(index: Int, startPositionMs: Long?) {
        val r = route as VodPlayerRoute
        loadJob?.cancel()
        danmakuJob?.cancel()
        cancelAutoChange()
        extraSubtitles.clear()
        releaseTorrent()
        loadJob = viewModelScope.launch {
            _ui.update {
                it.copy(
                    phase = PlayerPhase.Loading("正在获取播放地址"), episodeIndex = index, qualities = emptyList(), qualityIndex = 0,
                    siteMessage = null, pageUrl = null, danmaku = DanmakuState(), siteSkips = emptyList(),
                    autoChange = null, subtitleSearch = SubtitleSearchState(),
                )
            }
            val d = detail ?: try {
                c.vod.detail(r.siteKey, r.vodId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (d == null) {
                _ui.update { it.copy(phase = PlayerPhase.Failed("详情加载失败，站点可能已经失效")) }
                return@launch
            }
            detail = d
            if (_ui.value.people.isEmpty()) _ui.update { it.copy(people = com.github.mytv.box.ui.detail.splitPeople(d.vodActor).take(12)) }
            if (_ui.value.recommend.isEmpty()) loadRecommend(r.siteKey, d)
            val flag = _ui.value.lineFlag.ifEmpty { r.flag }
            val line = d.lines.firstOrNull { it.flag == flag } ?: d.lines.firstOrNull()
            val ep = line?.episodes?.getOrNull(index)
            if (line == null || ep == null) {
                _ui.update { it.copy(phase = PlayerPhase.Failed("找不到这一集")) }
                return@launch
            }
            _ui.update {
                it.copy(
                    title = d.vodName, pic = d.vodPic ?: r.vodPic,
                    subtitle = if (line.episodes.size > 1) ep.name else "",
                    lines = d.lines, lineFlag = line.flag, episodes = line.episodes, episodeIndex = index,
                    parses = c.playResolver.parseChoices(),
                )
            }
            val start = startPositionMs ?: c.history.position(r.siteKey, r.vodId, line.flag, index) ?: 0L
            val siteStep = ParseStepUi("站点返回", status = StepStatus.Running, startedAt = now())
            _ui.update { it.copy(phase = PlayerPhase.Resolving(listOf(siteStep), 0)) }
            // 片尾前预解析过这一集：直接用它，切集不用再等站点（设计稿 S11）
            val cacheKey = prefetchKey(r.siteKey, line.flag, index)
            val cachedTarget = prefetched?.takeIf { it.key == cacheKey && now() - it.atMs < PREFETCH_TTL_MS }?.target
            if (cachedTarget != null) prefetched = null
            val target = cachedTarget ?: try {
                c.playResolver.play(r.siteKey, line.flag, ep.url)
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                fail("站点 ${timeoutSeconds()} 秒内没有返回播放地址", steps = listOf(siteStep.finish(StepStatus.Failed, "无响应")))
                return@launch
            } catch (e: Exception) {
                fail("站点返回出错：${e.message ?: "未知错误"}", steps = listOf(siteStep.finish(StepStatus.Failed, "出错")))
                return@launch
            }
            siteTarget = target
            _ui.update {
                it.copy(
                    siteMessage = target.message?.takeIf(String::isNotBlank), siteSkips = target.skips,
                    pageUrl = target.url.takeIf { u -> (target.needsParse || target.jx) && u.startsWith("http", ignoreCase = true) },
                )
            }
            resolveTarget(target, start, siteStep)
        }
    }

    /** 站点给的目标 → 可播放媒体：直连直接播；需要解析时按计划逐步解析（或只用用户选的解析器）。 */
    private suspend fun resolveTarget(target: PlayTarget, start: Long, siteStep: ParseStepUi) {
        val reason = c.playResolver.parseReason(target)
        _ui.update { it.copy(parseReason = reason) }
        if (reason == null) {
            if (target.url.isBlank()) {
                // 规范 §5.2：parse=0 且 url 为空时报错，不自动嗅探
                fail(target.message ?: "站点没有返回播放地址", siteMessage = target.message, steps = listOf(siteStep.finish(StepStatus.Failed, "没有播放地址")))
                return
            }
            ready(target, start)
            return
        }
        val chosen = _ui.value.chosenParse?.let { name -> _ui.value.parses.firstOrNull { it.name == name } }
        val plan = if (chosen != null) listOf(chosen) else c.playResolver.plan(target)
        val webCount = plan.count { it.type == 0 }
        // 网页解析合成一步「网页嗅探」放在最后（设计稿：最后的办法，最多 20 秒）
        val apiSteps = plan.filter { it.type != 0 }
        val steps = ArrayList<ParseStepUi>()
        steps += siteStep.finish(StepStatus.Done, reason)
        apiSteps.forEach { steps += ParseStepUi(it.name, stepDetail(it), url = c.playResolver.requestUrl(it, target)) }
        if (webCount > 0) steps += ParseStepUi("网页嗅探", "最后的办法，${webCount} 个页面，每页最多 20 秒")
        val sniffPages = ArrayList<SniffPage>()
        var concurrent = false
        for ((i, parse) in apiSteps.withIndex()) {
            val stepIndex = i + 1
            steps[stepIndex] = steps[stepIndex].copy(status = StepStatus.Running, startedAt = now())
            _ui.update { it.copy(phase = PlayerPhase.Resolving(steps.toList(), stepIndex)) }
            val began = now()
            val outcome: ParseOutcome? = try {
                coroutineScope {
                    val job = async { c.playResolver.execute(parse, target) }
                    currentStep = job
                    withTimeout(if (parse.type == 4) GOD_TIMEOUT_MS else STEP_TIMEOUT_MS) { job.await() }
                }
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                null
            } finally {
                currentStep = null
            }
            val elapsed = now() - began
            when (outcome) {
                is ParseOutcome.Resolved -> {
                    c.playResolver.record(parse, true, elapsed)
                    steps[stepIndex] = steps[stepIndex].finish(StepStatus.Done, "拿到地址", elapsed)
                    ready(PlayResolver.merge(target, outcome.target), start)
                    return
                }
                is ParseOutcome.Sniff -> {
                    sniffPages += outcome.pages
                    concurrent = concurrent || outcome.concurrent
                    steps[stepIndex] = steps[stepIndex].finish(StepStatus.Done, "需要网页嗅探", elapsed)
                }
                is ParseOutcome.Failed -> {
                    c.playResolver.record(parse, false, elapsed)
                    steps[stepIndex] = steps[stepIndex].finish(StepStatus.Failed, humanReason(outcome.reason), elapsed)
                }
                null -> {
                    c.playResolver.record(parse, false, elapsed)
                    val skipped = elapsed < (if (parse.type == 4) GOD_TIMEOUT_MS else STEP_TIMEOUT_MS) - 200
                    steps[stepIndex] = steps[stepIndex].finish(
                        if (skipped) StepStatus.Skipped else StepStatus.Failed,
                        if (skipped) "已跳过" else "${elapsed / 1000} 秒无响应，已跳过", elapsed,
                    )
                }
            }
            _ui.update { it.copy(phase = PlayerPhase.Resolving(steps.toList(), stepIndex)) }
        }
        // 网页解析步骤：每个 type 0 解析生成一个页面（原始页面用站点给的地址）
        for (parse in plan.filter { it.type == 0 }) {
            (c.playResolver.execute(parse, target) as? ParseOutcome.Sniff)?.let { sniffPages += it.pages }
        }
        val pages = sniffPages.distinctBy { it.url }
        if (pages.isEmpty()) {
            fail("没拿到播放地址", steps = steps, detailMessage = "${apiSteps.size} 个解析接口都失败了。多半是这条线路的源站失效，不是你的网络问题。")
            return
        }
        if (webCount == 0) steps += ParseStepUi("网页嗅探", "解析器要求嗅探，最多 20 秒")
        val webIndex = steps.lastIndex
        steps[webIndex] = steps[webIndex].copy(
            status = StepStatus.Running, startedAt = now(),
            url = pages.firstOrNull()?.url.orEmpty(),
        )
        _ui.update { it.copy(phase = PlayerPhase.NeedsSniff(target, pages, concurrent, 0, steps.toList(), siteClick(target))) }
    }

    private fun siteClick(target: PlayTarget): String? {
        val r = route as? VodPlayerRoute ?: return target.click
        val site = (c.sources.state.value as? ConfigState.Ready)?.config?.sites?.firstOrNull { it.key == r.siteKey }
        return target.click ?: site?.click
    }

    private fun stepDetail(parse: Parse): String = when (parse.type) {
        1 -> "JSON 解析接口"
        2 -> "Json 扩展（需要爬虫支持）"
        3 -> "Mix 扩展（需要爬虫支持）"
        4 -> "同时询问 ${_ui.value.parses.count { it.type == 1 }} 个接口，先回来的用"
        else -> ""
    }

    private fun humanReason(reason: String): String = when {
        reason.contains("没有返回可播放地址") || reason.contains("没有返回地址") -> "返回空地址"
        reason.contains("需要爬虫") -> "需要爬虫支持，已跳过"
        reason.contains("没有可用") -> "没有可用的解析"
        else -> "解析器报错"
    }

    /** 跳过正在进行的这一步（解析中）或这个页面（嗅探中）。 */
    fun skipStep() {
        currentStep?.cancel(CancellationException("用户跳过"))
        val phase = _ui.value.phase as? PlayerPhase.NeedsSniff ?: return
        onSniffPageFailed(phase.pageIndex, "已跳过")
    }

    /** 嗅探器：第 [index] 个页面失败（超时 / 跳过），换下一个；都失败了就整体失败。 */
    fun onSniffPageFailed(index: Int, reason: String) {
        val phase = _ui.value.phase as? PlayerPhase.NeedsSniff ?: return
        if (index != phase.pageIndex) return
        if (!phase.concurrent && index + 1 < phase.pages.size) {
            _ui.update { it.copy(phase = phase.copy(pageIndex = index + 1)) }
            return
        }
        val steps = phase.steps.toMutableList()
        if (steps.isNotEmpty()) steps[steps.lastIndex] = steps.last().finish(StepStatus.Failed, "20 秒内没有视频请求", now() - steps.last().startedAt)
        fail("没拿到播放地址", steps = steps, detailMessage = "解析接口和网页嗅探都失败了。多半是这条线路的源站失效，不是你的网络问题。")
    }

    /** 嗅探器拿到真实地址后回填。 */
    fun onSniffed(url: String, headers: Map<String, String>) {
        val phase = _ui.value.phase as? PlayerPhase.NeedsSniff ?: return
        viewModelScope.launch {
            val start = when (val r = route) {
                is VodPlayerRoute -> c.history.position(r.siteKey, r.vodId, _ui.value.lineFlag, _ui.value.episodeIndex) ?: 0L
                else -> 0L
            }
            val target = phase.target.copy(url = url, headers = headers, needsParse = false, playUrl = "")
            ready(target, phase.target.positionMs ?: start)
        }
    }

    private suspend fun ready(target: PlayTarget, start: Long) {
        // 规范 §5.10.1：push:// 前缀在起播前去掉（手机推送过来的剧集地址）
        val finalUrl = unwrapPush(
            target.playUrl.takeIf { it.isNotBlank() && !it.startsWith("json:") && !it.startsWith("parse:") && !target.needsParse }
                ?.let { it + target.url } ?: target.url,
        )
        val qualityIndex = target.qualities.indexOfFirst { it.url == target.url }.coerceAtLeast(0)
        _ui.update { it.copy(phase = PlayerPhase.Loading("正在加载字幕"), qualities = target.qualities, qualityIndex = qualityIndex) }
        val subs = prepareSubtitles(target.subtitles.map { Triple(it, it.flag, target.headers) })
        if (P2pLinks.isP2p(finalUrl)) {
            startTorrent(finalUrl, target.positionMs ?: start, subs + extraSubtitles)
            loadDanmaku(target)
            return
        }
        // 迅雷 / 快车 / 旋风包着的普通直链：还原成原始地址再播
        val media = PlayableMedia(
            url = P2pLinks.unwrap(finalUrl), headers = target.headers, subtitles = subs + extraSubtitles,
            startPositionMs = target.positionMs ?: start, format = target.format, drm = target.drm,
            title = mediaTitle(), artwork = _ui.value.pic,
        )
        _ui.update { it.copy(phase = PlayerPhase.Ready(media)) }
        loadDanmaku(target)
    }

    private fun mediaTitle(): String = _ui.value.let { s -> if (s.subtitle.isNotEmpty()) "${s.title} ${s.subtitle}" else s.title }

    private suspend fun prepareSubtitles(list: List<Triple<com.github.mytv.box.tvbox.Subtitle, Int, Map<String, String>>>): List<PreparedSubtitle> {
        if (list.isEmpty()) return emptyList()
        return withTimeoutOrNull(SUBTITLE_TIMEOUT_MS) {
            coroutineScope {
                list.map { (s, flag, headers) -> async { c.mediaExtras.prepareSubtitle(s.url, s.name, s.mimeType, s.lang, flag, headers) } }.awaitAll()
            }
        } ?: list.map { (s, flag, _) -> PreparedSubtitle(s.url, s.name, s.mimeType ?: "application/x-subrip", s.lang, flag) }
    }

    fun playEpisode(index: Int) {
        if (route !is VodPlayerRoute) return
        if (index !in _ui.value.episodes.indices) return
        // 手动切集：重新允许自动换源，并清掉上一轮的试过记录
        autoChangeStarted = false
        triedLines.clear()
        loadVod(index, null)
    }

    fun switchLine(flag: String) {
        if (route !is VodPlayerRoute) return
        val line = detail?.lines?.firstOrNull { it.flag == flag } ?: return
        autoChangeStarted = false
        triedLines.clear()
        _ui.update { it.copy(lineFlag = flag, chosenParse = null) }
        loadVod(_ui.value.episodeIndex.coerceAtMost(line.episodes.lastIndex).coerceAtLeast(0), null)
    }

    // ------------------------------------------------------------------------------------ 预解析下一集（S11）

    private fun prefetchKey(siteKey: String, flag: String, index: Int) = "$siteKey|$flag|$index"

    /**
     * 片尾前 2 分钟调用：后台把下一集的播放地址解析好，切集时直接用。
     * 只做站点请求和 JSON 解析；需要网页嗅探的线路不预解析（嗅探要 WebView）。失败就算了，不影响播放。
     */
    fun prefetchNextEpisode() {
        val r = route as? VodPlayerRoute ?: return
        val s = _ui.value
        if (!s.hasNext || s.episodes.isEmpty()) return
        if (s.phase !is PlayerPhase.Ready) return
        val index = s.episodeIndex + 1
        val line = detail?.lines?.firstOrNull { it.flag == s.lineFlag } ?: return
        val ep = line.episodes.getOrNull(index) ?: return
        val key = prefetchKey(r.siteKey, s.lineFlag, index)
        if (prefetched?.key == key || prefetchJob?.isActive == true) return
        prefetchJob = viewModelScope.launch {
            val target = try {
                c.playResolver.play(r.siteKey, line.flag, ep.url)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@launch
            }
            if (target.url.isBlank() && !target.needsParse && !target.jx) return@launch
            val reason = c.playResolver.parseReason(target)
            val resolved = if (reason == null) target else resolveForPrefetch(target) ?: return@launch
            prefetched = Prefetched(key, resolved, now())
            AppLog.i("Player", "已预解析下一集：第 ${index + 1} 集（${line.flag}）")
        }
    }

    /** 预解析只跑不会弹网页的解析步骤（JSON / 扩展），超过单步超时就放弃。 */
    private suspend fun resolveForPrefetch(target: PlayTarget): PlayTarget? {
        val chosen = _ui.value.chosenParse?.let { name -> _ui.value.parses.firstOrNull { it.name == name } }
        val plan = if (chosen != null) listOf(chosen) else c.playResolver.plan(target)
        val apiSteps = plan.filter { it.type != 0 }
        if (apiSteps.isEmpty()) return null
        for (parse in apiSteps) {
            val outcome = try {
                withTimeoutOrNull(if (parse.type == 4) GOD_TIMEOUT_MS else STEP_TIMEOUT_MS) { c.playResolver.execute(parse, target) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (outcome is ParseOutcome.Resolved) return PlayResolver.merge(target, outcome.target)
        }
        return null
    }

    /** 线路面板里选解析器；null / 「自动」= 按计划自动。 */
    fun chooseParse(name: String?) {
        val target = siteTarget ?: return
        _ui.update { it.copy(chosenParse = name?.takeIf { n -> n != ParseResolver.GOD_NAME }) }
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val start = savedPosition()
            resolveTarget(target, start, ParseStepUi("站点返回", status = StepStatus.Done, startedAt = now()))
        }
    }

    fun selectQuality(index: Int) {
        val s = _ui.value
        val q = s.qualities.getOrNull(index) ?: return
        val media = (s.phase as? PlayerPhase.Ready)?.media ?: return
        _ui.update { it.copy(qualityIndex = index, phase = PlayerPhase.Ready(media.copy(url = q.url, startPositionMs = -1))) }
    }

    /** 本地选的字幕：加到当前媒体并从当前位置继续。 */
    fun addLocalSubtitle(bytes: ByteArray, name: String) {
        viewModelScope.launch {
            val prepared = c.mediaExtras.prepareLocalSubtitle(bytes, name)
            extraSubtitles += prepared
            val media = (_ui.value.phase as? PlayerPhase.Ready)?.media ?: return@launch
            _ui.update { it.copy(phase = PlayerPhase.Ready(media.copy(subtitles = media.subtitles + prepared, startPositionMs = -1))) }
        }
    }

    // ------------------------------------------------------------------------------------ 在线搜索字幕（S10）

    private val subtitleSearcher by lazy { SubtitleSearch(c.mediaHttp.client()) }
    private var subtitleJob: Job? = null

    /** 按片名 + 集数在配置的字幕搜索接口（`assrt`）里搜；失败原因写进 [PlayerUiState.subtitleSearch]。 */
    fun searchSubtitles() {
        subtitleJob?.cancel()
        subtitleJob = viewModelScope.launch {
            _ui.update { it.copy(subtitleSearch = SubtitleSearchState(searching = true)) }
            val cfg = (c.sources.state.value as? ConfigState.Ready)?.config
            val s = _ui.value
            val state = subtitleSearcher.search(cfg?.assrt, s.title, s.episodeName.takeIf { s.episodes.size > 1 })
            _ui.update { it.copy(subtitleSearch = state) }
        }
    }

    fun closeSubtitleSearch() {
        subtitleJob?.cancel()
        subtitleJob = null
        _ui.update { it.copy(subtitleSearch = SubtitleSearchState()) }
    }

    /** 选一条在线字幕：下载、转码后挂到当前媒体上，从当前位置继续。 */
    fun chooseSubtitle(hit: SubtitleHit) {
        val url = hit.url ?: return
        subtitleJob?.cancel()
        subtitleJob = viewModelScope.launch {
            _ui.update { it.copy(subtitleSearch = it.subtitleSearch.copy(searching = true, message = "正在下载字幕…")) }
            val prepared = c.mediaExtras.prepareSubtitle(url, hit.title, hit.format, hit.lang, 1)
            extraSubtitles += prepared
            val media = (_ui.value.phase as? PlayerPhase.Ready)?.media
            if (media == null) {
                _ui.update { it.copy(subtitleSearch = SubtitleSearchState(message = "已经找到字幕，等画面起来后再挂上")) }
                return@launch
            }
            _ui.update {
                it.copy(
                    phase = PlayerPhase.Ready(media.copy(subtitles = media.subtitles + prepared, startPositionMs = -1)),
                    subtitleSearch = SubtitleSearchState(),
                )
            }
        }
    }

    // ------------------------------------------------------------------------------------ 弹幕

    private fun loadDanmaku(target: PlayTarget?) {
        danmakuJob?.cancel()
        danmakuJob = viewModelScope.launch {
            val prefs = c.playerSettings.settings.first().danmaku
            // Conflux 弹幕扩展已经把 cue 拿回来了
            val inline = target?.danmakuItems.orEmpty()
            if (inline.isNotEmpty() && prefs.open) {
                _ui.update { it.copy(danmaku = DanmakuState(inline, source = "扩展")) }
                return@launch
            }
            val url = target?.danmaku?.takeIf { it.startsWith("http", ignoreCase = true) }
            if (url != null) {
                _ui.update { it.copy(danmaku = DanmakuState(loading = true)) }
                val items = c.mediaExtras.loadDanmaku(url, target.headers)
                _ui.update { it.copy(danmaku = DanmakuState(items, source = "站点提供", message = if (items.isEmpty()) "站点的弹幕文件是空的" else null)) }
                return@launch
            }
            if (!prefs.open || route !is VodPlayerRoute) return@launch
            _ui.update { it.copy(danmaku = DanmakuState(loading = true)) }
            val s = _ui.value
            val items = danmakuCall {
                c.mediaExtras.danmakuApi(prefs.api).find(s.title, s.episodeName.takeIf { s.episodes.size > 1 }, detail?.vodYear?.take(4)?.toIntOrNull())
            }
            _ui.update {
                it.copy(danmaku = DanmakuState(items, source = if (items.isEmpty()) "" else "按片名与集数找到", message = if (items.isEmpty()) "没有找到匹配的弹幕" else null))
            }
        }
    }

    /** 弹幕接口调用：网络或解析失败当作没有结果；协程取消照常抛出，免得被取消的旧任务把「没有找到」写进界面。 */
    private suspend fun <T> danmakuCall(block: suspend () -> List<T>): List<T> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }

    /** 「换一个」：按片名列出候选。 */
    fun searchDanmaku() {
        danmakuJob?.cancel()
        danmakuJob = viewModelScope.launch {
            val prefs = c.playerSettings.settings.first().danmaku
            _ui.update { it.copy(danmaku = it.danmaku.copy(searching = true, matches = emptyList(), message = null)) }
            val s = _ui.value
            val matches = danmakuCall { c.mediaExtras.danmakuApi(prefs.api).search(s.title, s.episodeName.ifBlank { null }) }
            _ui.update { it.copy(danmaku = it.danmaku.copy(searching = false, matches = matches, message = if (matches.isEmpty()) "没有搜到候选" else null)) }
        }
    }

    fun chooseDanmaku(match: DanmakuMatch) {
        danmakuJob?.cancel()
        danmakuJob = viewModelScope.launch {
            val prefs = c.playerSettings.settings.first().danmaku
            _ui.update { it.copy(danmaku = it.danmaku.copy(loading = true)) }
            val items = danmakuCall { c.mediaExtras.danmakuApi(prefs.api).comments(match) }
            _ui.update { it.copy(danmaku = DanmakuState(items, source = match.title, message = if (items.isEmpty()) "这个候选没有弹幕" else null)) }
        }
    }

    /**
     * 发一条弹幕（设计稿 S10「弹幕输入与实时发送」）。
     *
     * 实时弹幕走爬虫的 `danmaku(id, emit)`（规范 §7.8），当前配置层还没有这条链路；
     * 这里先把弹幕放进本机列表立刻显示，并如实说明「只在本机可见」，不假装已经发到站点。
     */
    fun sendDanmaku(text: String, positionMs: Long) {
        val body = text.trim()
        if (body.isEmpty()) return
        val item = DanmakuItem(
            timeMs = positionMs.coerceAtLeast(0),
            mode = DanmakuItem.MODE_SCROLL,
            color = DanmakuItem.DEFAULT_COLOR,
            size = DanmakuItem.DEFAULT_SIZE,
            text = body,
        )
        AppLog.i("Player", "发送弹幕（本机）：$body @ ${positionMs}ms")
        _ui.update { s ->
            s.copy(
                danmaku = s.danmaku.copy(
                    items = (s.danmaku.items + item).sortedBy { it.timeMs },
                    sending = false,
                    message = "当前配置没有实时弹幕接口，这条只在本机显示",
                ),
            )
        }
    }

    // ------------------------------------------------------------------------------------ 片头片尾

    /** 把当前位置设为片头结束（[ms] ≤ 0 清除）。 */
    fun setOpeningEnd(ms: Long) = updateSkips { it.copy(openingEndMs = ms.coerceAtLeast(0)) }

    /** 把当前位置设为片尾开始：存「片尾长度」，换集后按各集时长换算。 */
    fun setEndingStart(positionMs: Long, durationMs: Long) =
        updateSkips { it.copy(endingLengthMs = if (positionMs <= 0 || durationMs <= positionMs) 0 else durationMs - positionMs) }

    fun clearSkips() = updateSkips { SkipTimes() }

    private fun updateSkips(transform: (SkipTimes) -> SkipTimes) {
        val key = seriesKey ?: return
        viewModelScope.launch { c.playerSettings.setSkipTimes(key, transform(_ui.value.userSkips)) }
    }

    /** 播完一集：有下一集就接着播，返回是否还有下一集。 */
    fun onEnded(): Boolean {
        val s = _ui.value
        if (route is VodPlayerRoute && s.hasNext) {
            viewModelScope.launch { saveProgress(0, 0, finishedEpisode = true) }
            loadVod(s.episodeIndex + 1, 0)
            return true
        }
        return false
    }

    // ------------------------------------------------------------------------------------ 直链

    private fun loadUrl(index: Int) {
        val r = route as UrlPlayerRoute
        val url = unwrapPush(r.urls.getOrNull(index) ?: run {
            _ui.update { it.copy(phase = PlayerPhase.Failed("没有可播放的地址")) }
            return
        })
        loadJob?.cancel()
        releaseTorrent()
        loadJob = viewModelScope.launch {
            val start = r.startPositionMs
                ?: if (r.sourceKey != null && r.itemId != null) c.history.position(r.sourceKey, r.itemId, "", 0) ?: 0L else 0L
            // 磁力、种子、迅雷 / 快车 / 旋风（手机推送、剪贴板、DLNA 都可能给这种地址）：下面交给 startTorrent 边下边播
            _ui.update { it.copy(urlIndex = index, phase = PlayerPhase.Loading("正在加载字幕")) }
            val subs = prepareSubtitles(
                r.subtitles.mapIndexed { i, s -> Triple(com.github.mytv.box.tvbox.Subtitle(s.url, s.name, s.lang, s.mimeType), if (i == 0) 1 else 0, r.headers) },
            )
            if (P2pLinks.isP2p(url)) {
                startTorrent(url, start, subs + extraSubtitles)
                return@launch
            }
            // 迅雷 / 快车 / 旋风包着的普通直链：还原成原始地址再播
            val media = PlayableMedia(P2pLinks.unwrap(url), r.headers, subs + extraSubtitles, start, title = _ui.value.title.ifBlank { r.title }, artwork = r.pic)
            _ui.update { it.copy(phase = PlayerPhase.Ready(media)) }
        }
    }

    // ------------------------------------------------------------------------------------ 磁力 / BT（S11）

    private var torrentHash: String? = null
    private var torrentMeta: TorrentMeta? = null
    private var torrentPlayable: TorrentPlayable? = null
    private var torrentStart = 0L
    private var torrentBaseSubs: List<PreparedSubtitle> = emptyList()
    private var torrentWatch: Job? = null

    /**
     * 地址是磁力 / 种子 / 迅雷链接：先拿种子信息，默认选最大的视频并马上开始下载；种子里只有一个视频就直接播，
     * 有多个就停在文件选择页，等用户点「播放所选文件」（[playTorrentSelection]）。
     */
    private suspend fun startTorrent(link: String, start: Long, baseSubs: List<PreparedSubtitle>) {
        releaseTorrent()
        val raw = link.trim()
        val unwrapped = P2pLinks.unwrap(raw)
        val wrapped = unwrapped != raw
        val label = when {
            wrapped -> "迅雷链接"
            P2pLinks.kind(raw) == P2pKind.MAGNET -> "磁力链接"
            P2pLinks.kind(raw) == P2pKind.ED2K -> "电驴链接"
            else -> "种子文件"
        }
        val initial = TorrentUi(title = P2pLinks.displayName(unwrapped) ?: mediaTitle(), linkLabel = label, link = raw, unwrapped = wrapped)
        _ui.update { it.copy(phase = PlayerPhase.Torrent(initial)) }
        val meta = try {
            c.torrent.open(raw)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail("${label}打不开", detailMessage = e.message ?: "${label}打不开")
            return
        }
        val video = meta.defaultFile ?: run {
            fail("种子里没有视频文件", detailMessage = "这个种子里有 ${meta.files.size} 个文件，没有能播放的视频。")
            return
        }
        torrentMeta = meta
        torrentHash = meta.infoHash
        // 剪贴板 / 推送来的磁力只带占位标题，换成种子名
        if (meta.name.isNotBlank() && _ui.value.title.let { it.isBlank() || it in PLACEHOLDER_TITLES }) _ui.update { it.copy(title = meta.name) }
        torrentStart = start
        torrentBaseSubs = baseSubs
        val files = meta.files.map {
            val kind = when {
                it.isVideo -> TorrentFileUi.Kind.Video
                it.isSubtitle -> TorrentFileUi.Kind.Subtitle
                else -> TorrentFileUi.Kind.Other
            }
            TorrentFileUi(it.index, it.name, it.size, kind)
        }
        val free = withContext(Dispatchers.IO) { runCatching { c.torrent.freeSpace() }.getOrDefault(0L) }
        val chooser = initial.copy(title = meta.name.ifBlank { initial.title }, fetching = false, files = files, freeSpace = free)
        _ui.update { it.copy(phase = PlayerPhase.Torrent(chooser)) }
        if (!selectTorrentFileNow(video.index)) return
        watchTorrent(meta.infoHash)
        if (chooser.videoCount <= 1) playTorrentSelection()
    }

    /** 文件选择页换了视频：改下载优先级（同名字幕跟着换）。 */
    fun selectTorrentFile(index: Int) {
        viewModelScope.launch { selectTorrentFileNow(index) }
    }

    private suspend fun selectTorrentFileNow(index: Int): Boolean {
        val meta = torrentMeta ?: return false
        val playable = try {
            withContext(Dispatchers.IO) { c.torrent.play(meta, index) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail("种子播放失败", detailMessage = e.message ?: "种子播放失败")
            return false
        }
        torrentPlayable = playable
        updateTorrentUi { it.copy(selected = index, subtitleIndexes = playable.subtitles.map { s -> s.first.index }.toSet(), bufferedPercent = 0) }
        return true
    }

    /** 文件选择页每秒刷新：开播前的缓冲比例、节点数、速度。 */
    private fun watchTorrent(hash: String) {
        torrentWatch?.cancel()
        torrentWatch = viewModelScope.launch {
            while (true) {
                val selected = (_ui.value.phase as? PlayerPhase.Torrent)?.t?.selected
                if (selected != null && selected >= 0) {
                    val (progress, buffered) = withContext(Dispatchers.IO) {
                        c.torrent.progress(hash) to c.torrent.bufferedAhead(hash, selected, 0)
                    }
                    val percent = (buffered * 100 / TORRENT_BUFFER_TARGET).toInt().coerceIn(0, 100)
                    updateTorrentUi { it.copy(bufferedPercent = percent, peers = progress?.peers ?: 0, downloadRate = progress?.downloadRate ?: 0) }
                }
                delay(1000)
            }
        }
    }

    private fun updateTorrentUi(transform: (TorrentUi) -> TorrentUi) {
        _ui.update { s -> (s.phase as? PlayerPhase.Torrent)?.let { s.copy(phase = PlayerPhase.Torrent(transform(it.t))) } ?: s }
    }

    /** 播放选中的文件：视频与同名字幕都经本地服务 `/torrent/...` 边下边读。 */
    fun playTorrentSelection() {
        val playable = torrentPlayable ?: return
        val video = playable.file
        viewModelScope.launch {
            torrentWatch?.cancel()
            _ui.update { it.copy(phase = PlayerPhase.Loading("正在加载字幕")) }
            val subs = prepareSubtitles(
                playable.subtitles.mapIndexed { i, (file, url) ->
                    val lang = TorrentSelection.subtitleLanguage(file, video)
                    Triple(com.github.mytv.box.tvbox.Subtitle(url, file.name, lang, subtitleMime(file.name)), if (i == 0) 1 else 0, emptyMap())
                },
            )
            // 等字幕期间换了集 / 换了线路：这个种子已经放掉了
            if (torrentPlayable !== playable) return@launch
            val media = PlayableMedia(
                url = playable.url, subtitles = subs + torrentBaseSubs, startPositionMs = torrentStart,
                title = mediaTitle(), artwork = _ui.value.pic,
            )
            _ui.update { it.copy(phase = PlayerPhase.Ready(media)) }
        }
    }

    private fun subtitleMime(name: String): String? = when (name.substringAfterLast('.').lowercase()) {
        "srt" -> "application/x-subrip"
        "ass", "ssa" -> "text/x-ssa"
        "vtt" -> "text/vtt"
        else -> null
    }

    /** 停掉当前种子：数据留 24 小时（再播同一个不用重下），顺手清掉过期的。 */
    private fun releaseTorrent() {
        torrentWatch?.cancel()
        torrentWatch = null
        val hash = torrentHash ?: return
        torrentHash = null
        torrentMeta = null
        torrentPlayable = null
        c.appScope.launch(Dispatchers.IO) {
            runCatching {
                c.torrent.stop(hash, deleteFiles = false)
                c.torrent.clearCache()
            }
        }
    }

    override fun onCleared() {
        releaseTorrent()
        autoChangeJob?.cancel()
        prefetchJob?.cancel()
        subtitleJob?.cancel()
        super.onCleared()
    }

    /** 换源面板要的当前详情（已经在播放页加载过，不再请求）。 */
    fun currentDetail(): VodDetail? = detail

    /** 竖屏页的同类推荐（设计稿 S08/S10）：同站点同分类，取不到就空着。 */
    private fun loadRecommend(siteKey: String, d: VodDetail) {
        viewModelScope.launch {
            val src = c.vod.source(siteKey) ?: return@launch
            val home = runCatching { withTimeoutOrNull(10_000) { withContext(Dispatchers.IO) { src.home() } } }.getOrNull() ?: return@launch
            val typeName = d.typeName?.takeIf { it.isNotBlank() }
            val cls = typeName?.let { t ->
                home.classes.firstOrNull { it.typeName == t } ?: home.classes.firstOrNull { t.contains(it.typeName) || it.typeName.contains(t) }
            }
            val page = cls?.let { runCatching { withTimeoutOrNull(10_000) { withContext(Dispatchers.IO) { src.category(it.typeId, 1) } } }.getOrNull() }
            val items = (page?.items ?: home.items)
                .filter { it.vodId != d.vodId && !it.isFolder }
                .distinctBy { it.vodId }
                .take(18)
            if (items.isEmpty()) return@launch
            _ui.update {
                it.copy(
                    recommend = items,
                    recommendTitle = listOfNotNull(
                        siteName(siteKey).takeIf(String::isNotBlank),
                        (cls?.typeName ?: typeName)?.takeIf(String::isNotBlank),
                    ).joinToString(" · ").ifBlank { "同类推荐" } + " 推荐",
                )
            }
        }
    }

    // ------------------------------------------------------------------------------------ 公共

    /** 播放出错：还有备用地址就换下一个，返回是否换了。[positionMs] 用于自动换源后从原进度续播。 */
    fun onError(message: String, positionMs: Long = -1): Boolean {
        val s = _ui.value
        if (route is UrlPlayerRoute && s.urlIndex + 1 < s.urlCount) {
            loadUrl(s.urlIndex + 1)
            return true
        }
        fail(message, siteMessage = s.siteMessage, detailMessage = "播放器打不开这个地址：$message", resumeMs = positionMs)
        return false
    }

    fun retry() {
        val resume = _ui.value.autoChange?.resumeMs?.takeIf { it > 0 }
        cancelAutoChange()
        autoChangeStarted = false
        triedLines.clear()
        when (route) {
            is VodPlayerRoute -> loadVod(_ui.value.episodeIndex, resume)
            is UrlPlayerRoute -> loadUrl(0)
        }
    }

    private fun fail(
        message: String,
        siteMessage: String? = null,
        steps: List<ParseStepUi> = emptyList(),
        detailMessage: String? = null,
        resumeMs: Long = -1,
    ) {
        AppLog.w("Player", "播放失败：$message")
        if (tryAutoChangeSource(message, siteMessage, steps, detailMessage, resumeMs)) return
        failNow(message, siteMessage, steps, detailMessage)
    }

    private fun failNow(message: String, siteMessage: String?, steps: List<ParseStepUi>, detailMessage: String?) {
        autoChangeJob?.cancel()
        autoChangeJob = null
        val s = _ui.value
        val diag = buildString {
            appendLine("myBox 播放诊断")
            when (val r = route) {
                is VodPlayerRoute -> appendLine("站点 key：${r.siteKey}，影片：${r.vodId}，线路 flag：${s.lineFlag}，第 ${s.episodeIndex + 1} 集")
                is UrlPlayerRoute -> appendLine("直链：${r.title}，第 ${s.urlIndex + 1}/${s.urlCount} 个地址")
            }
            siteTarget?.let { appendLine("站点返回：${redact(it.url)}（parse=${if (it.needsParse) 1 else 0}，jx=${if (it.jx) 1 else 0}）") }
            steps.forEach {
                appendLine("· ${it.name}：${it.reason ?: it.status.name}，${it.elapsedMs} ms")
                if (it.url.isNotBlank()) appendLine("  请求：${redact(it.url)}")
            }
            append("结果：").append(message)
        }
        _ui.update { it.copy(phase = PlayerPhase.Failed(detailMessage ?: message, siteMessage, steps, diag), autoChange = null) }
    }

    /** 每个播放页同一条线路只自动换一次；换到新线路会重新允许（[triedLines] 防止绕圈）。 */
    @Volatile private var autoChangeStarted = false

    /**
     * 出错时自动换源（设计稿 S09）：先换本站下一条线路；都试过再从同名换源的缓存 / 搜索结果里挑一个同名片源。
     * 找到目标后给出 3 秒倒计时（可取消、重试本线路、立即换），到点按设置档位执行。
     * 返回是否接手了这次失败（由提示或搜索流程接管）。
     */
    private fun tryAutoChangeSource(
        message: String,
        siteMessage: String?,
        steps: List<ParseStepUi>,
        detailMessage: String?,
        resumeMs: Long,
    ): Boolean {
        val r = route as? VodPlayerRoute ?: return false
        if (autoChangeStarted || autoChangeMode == AutoChangeMode.Off) return false
        autoChangeStarted = true
        val s0 = _ui.value
        val name = detail?.vodName ?: r.vodName
        val triedSites = c.autoChangeTried.getOrPut(TitleMatcher.normalize(name)) { java.util.Collections.synchronizedSet(HashSet()) }
        triedSites += r.siteKey
        val reason = steps.lastOrNull { it.status == StepStatus.Failed || it.status == StepStatus.Skipped }
            ?.let { "${it.name}：${it.reason ?: "失败"}" } ?: message
        // 播放出错时保留画面（Ready），解析失败时换成找源提示
        val keepVideo = s0.phase is PlayerPhase.Ready
        viewModelScope.launch {
            val resume = if (resumeMs > 0) resumeMs else savedPosition()
            // 1) 先换本站下一条没试过的线路
            val nextLine = detail?.lines?.firstOrNull { it.flag != s0.lineFlag && it.flag !in triedLines && it.episodes.isNotEmpty() }
            if (nextLine != null) {
                if (!keepVideo) _ui.update { it.copy(phase = PlayerPhase.Loading("正在换本站下一条线路…")) }
                showAutoChangePrompt(
                    AutoChangePrompt(
                        title = if (message.contains("卡顿")) "连续卡顿" else "这条线路播不了",
                        detail = reason,
                        nextLabel = "本站「${nextLine.flag}」线路",
                        secondsLeft = 0, auto = false,
                        tried = (triedLines.toList() + s0.lineFlag).distinct(),
                        nextLine = nextLine.flag, nextEpisode = s0.episodeIndex, resumeMs = resume,
                    ),
                )
                return@launch
            }
            // 2) 换站点：10 分钟内搜过的只补查选集，没搜过的实时搜；有几个能播的就够挑了，不等全部站点答复
            if (!keepVideo) _ui.update { it.copy(phase = PlayerPhase.Loading("这个片源播不了，正在找其它站点的同名片源…")) }
            val year = TitleMatcher.yearOf(detail?.vodYear)
            val usable = { it: SourceCandidate -> it.site.key !in triedSites && CandidateOrder.usable(it, s0.episodes.size) }
            val found = c.changeSource.search(name, year, r.siteKey, r.vodId, detail).untilUsable(FIND_SOURCE_LIMIT_MS, enough = 3, usable)
            val sorted = CandidateOrder.sort(found?.candidates.orEmpty().filter(usable), CandidateSort.Fastest)
            val pick = CandidateOrder.recommended(sorted, s0.episodes.size)
            val line = pick?.detail?.lines?.firstOrNull { it.episodes.isNotEmpty() }
            if (pick == null || line == null) {
                AppLog.i("Player", "自动换源：没有找到可用的同名片源")
                failNow(message, siteMessage, steps, (detailMessage ?: message) + "\n其它站点也没找到能播的同名片源。")
                return@launch
            }
            triedSites += pick.site.key
            val episode = s0.episodeIndex.coerceIn(0, line.episodes.lastIndex)
            val next = VodPlayerRoute(
                pick.site.key, pick.item.vodId, pick.item.vodName.ifBlank { name }, pick.item.vodPic ?: r.vodPic,
                line.flag, episode, startPositionMs = resume.takeIf { it > 0 },
            )
            showAutoChangePrompt(
                AutoChangePrompt(
                    title = if (message.contains("卡顿")) "连续卡顿" else "这条线路播不了",
                    detail = reason,
                    nextLabel = "「${pick.site.name}」",
                    secondsLeft = 0, auto = false,
                    tried = (triedLines.toList() + s0.lineFlag).distinct(),
                    nextSite = next, nextEpisode = episode, resumeMs = resume,
                ),
            )
        }
        return true
    }

    /** 显示倒计时提示；「自动换源」档会每秒递减，到 0 执行。 */
    private fun showAutoChangePrompt(prompt: AutoChangePrompt) {
        autoChangeJob?.cancel()
        val auto = autoChangeMode == AutoChangeMode.Auto
        val shown = prompt.copy(auto = auto, secondsLeft = if (auto) AUTO_CHANGE_SECONDS else 0)
        _ui.update { it.copy(autoChange = shown) }
        if (!auto) return
        autoChangeJob = viewModelScope.launch {
            for (left in (AUTO_CHANGE_SECONDS - 1) downTo 0) {
                delay(1_000)
                _ui.update { s -> s.copy(autoChange = s.autoChange?.copy(secondsLeft = left)) }
            }
            autoChangeJob = null
            executeAutoChange()
        }
    }

    /** 取消自动换源（不换了）。 */
    fun cancelAutoChange() {
        autoChangeJob?.cancel()
        autoChangeJob = null
        if (_ui.value.autoChange != null) _ui.update { it.copy(autoChange = null) }
    }

    /** 立即换（倒计时期间点「立即换」，或「只提示」档点「换过去」）。 */
    fun changeNow() {
        autoChangeJob?.cancel()
        autoChangeJob = null
        executeAutoChange()
    }

    /** 重试本线路：清掉提示，从原进度重新起播。 */
    fun retryLine() {
        val p = _ui.value.autoChange
        cancelAutoChange()
        if (route !is VodPlayerRoute) { retry(); return }
        autoChangeStarted = false
        triedLines.clear()
        loadVod(_ui.value.episodeIndex, (p?.resumeMs ?: 0).takeIf { it > 0 })
    }

    private fun executeAutoChange() {
        val p = _ui.value.autoChange ?: run { autoChangeJob = null; return }
        autoChangeJob = null
        _ui.update { it.copy(autoChange = null) }
        if (p.nextLine != null) {
            val line = detail?.lines?.firstOrNull { it.flag == p.nextLine } ?: return
            triedLines += p.nextLine
            // 换到新线路后还可以继续自动换（避免同一个提示反复弹）
            autoChangeStarted = false
            _ui.update { it.copy(lineFlag = p.nextLine, chosenParse = null) }
            loadVod(p.nextEpisode.coerceIn(0, line.episodes.lastIndex), p.resumeMs.takeIf { it > 0 })
        } else {
            val next = p.nextSite ?: return
            val from = route as? VodPlayerRoute ?: return
            AppLog.i("Player", "自动换源：${_ui.value.siteName} → ${next.vodName}（从 ${p.resumeMs} ms 续播）")
            c.autoChange.tryEmit(
                AutoChange(
                    from = from, to = next,
                    message = "「${_ui.value.siteName.ifBlank { "当前站点" }}」播不了，已换到${p.nextLabel}",
                ),
            )
        }
    }

    private suspend fun savedPosition(): Long = when (val r = route) {
        is VodPlayerRoute -> c.history.position(r.siteKey, r.vodId, _ui.value.lineFlag, _ui.value.episodeIndex)
            ?: r.startPositionMs ?: 0L
        else -> 0L
    }

    /** 规范 §5.10.1：`push://` 前缀起播前去掉。 */
    private fun unwrapPush(url: String): String =
        if (url.startsWith("push://", ignoreCase = true)) url.substring("push://".length) else url

    private fun timeoutSeconds(): Int {
        val r = route as? VodPlayerRoute ?: return 15
        val site = (c.sources.state.value as? ConfigState.Ready)?.config?.sites?.firstOrNull { it.key == r.siteKey }
        return (site?.timeout ?: 15).coerceIn(5, 60)
    }

    /** 定时（每 5 秒）、暂停、切集和离开时调用：写逐集进度和观看历史。 */
    suspend fun saveProgress(positionMs: Long, durationMs: Long, finishedEpisode: Boolean = false) {
        val s = _ui.value
        when (val r = route) {
            is VodPlayerRoute -> {
                if (s.episodes.isEmpty()) return
                if (finishedEpisode) c.history.clearPosition(r.siteKey, r.vodId, s.lineFlag, s.episodeIndex)
                else c.history.savePosition(r.siteKey, r.vodId, s.lineFlag, s.episodeIndex, positionMs)
                c.history.record(
                    VodRecord(
                        sourceKey = r.siteKey, vodId = r.vodId, updateTime = 0, siteName = siteName(r.siteKey),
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
                    VodRecord(sourceKey = key, vodId = id, updateTime = 0, vodName = r.title, vodPic = r.pic, positionMs = positionMs, durationMs = durationMs),
                )
            }
            else -> Unit
        }
    }

    companion object {
        /** 单个解析接口最多等多久（超时即跳到下一个）。 */
        const val STEP_TIMEOUT_MS = 10_000L
        const val GOD_TIMEOUT_MS = 20_000L
        const val SUBTITLE_TIMEOUT_MS = 8_000L
        /** 自动换源倒计时（设计稿 S09：3 秒）。 */
        const val AUTO_CHANGE_SECONDS = 3
        /** 自动换源最多花多久找其它站点。 */
        const val FIND_SOURCE_LIMIT_MS = 25_000L
        /** 预解析结果的有效期：超过就丢弃（规范 §5.5）。 */
        const val PREFETCH_TTL_MS = 10 * 60 * 1000L
        /** 文件选择页的「已缓冲」以开头这么多字节为 100%（够播放器起播）。 */
        const val TORRENT_BUFFER_TARGET = 8L * 1024 * 1024
        /** 剪贴板、推送给磁力链接的占位标题（拿到种子信息后换成种子名）。 */
        val PLACEHOLDER_TITLES = setOf("磁力链接", "下载链接", "种子文件")

        private fun now() = System.currentTimeMillis()

        private fun ParseStepUi.finish(status: StepStatus, reason: String?, elapsed: Long = now() - startedAt) =
            copy(status = status, reason = reason, elapsedMs = elapsed.coerceAtLeast(0))

        /** 诊断信息隐去 token / key 这类查询参数（设计稿 S11）。 */
        fun redact(url: String): String =
            url.replace(Regex("(?i)([?&](?:token|key|sign|auth|password|pwd|t)=)[^&#]*"), "$1***")
    }
}
