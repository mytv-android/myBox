package com.github.mytv.box.ui.live

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.data.LiveChannelKey
import com.github.mytv.box.data.LiveRepository
import com.github.mytv.box.data.LocalFileAccess
import com.github.mytv.box.data.UserLiveSources
import com.github.mytv.box.diag.AppLog
import com.github.mytv.box.diag.Redactor
import com.github.mytv.box.tvbox.Live
import com.github.mytv.box.tvbox.live.CatchupUrlBuilder
import com.github.mytv.box.tvbox.live.EpgNowNext
import com.github.mytv.box.tvbox.live.EpgProgramme
import com.github.mytv.box.tvbox.live.EpgSchedule
import com.github.mytv.box.tvbox.LocalFiles
import com.github.mytv.box.tvbox.live.LiveChannel
import com.github.mytv.box.tvbox.live.LivePlaylist
import com.github.mytv.box.tvbox.live.LocalFileException
import com.github.mytv.box.tvbox.live.LocalFileProblem
import com.github.mytv.box.tvbox.live.LiveSource
import com.github.mytv.box.tvbox.live.Timeshift
import com.github.mytv.box.ui.player.PlayableMedia
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/** 直播源列表里的一项：[index] 是在配置 `lives[]` 里的下标。 */
data class LiveSourceItem(val index: Int, val live: Live)

/** 分组栏的一项。「收藏」「最近」是本地分组（[virtual]）。 */
data class GroupItem(
    val name: String,
    val channels: List<LiveChannel>,
    val password: String? = null,
    val virtual: Boolean = false,
) {
    val locked: Boolean get() = !password.isNullOrEmpty()
}

/** 正在回看的节目：[url] 是生成的回看地址。 */
data class CatchupState(val programme: EpgProgramme, val url: String)

/** 进度条拖动时移产生的回看条目（不是节目单里的节目）。 */
internal const val TIMESHIFT_TITLE = "时移"

/** 直播地址在日志里的样子：网络地址只留协议和主机，本地文件不暴露路径、账号和参数。 */
internal fun liveUrlLabel(url: String): String {
    val clean = url.trim()
    if (LocalFiles.isLocal(clean)) return "本地文件"
    val scheme = clean.substringBefore("://", "").lowercase()
    val host = Redactor.hostOf(clean)
    return if (scheme.isEmpty() || host == null) "（地址未识别）" else "$scheme://$host"
}

/** 刚添加 / 明确选择的源优先于上次观看记录。 */
internal fun chooseLiveSourceIndex(items: List<LiveSourceItem>, pending: Int?, remembered: String?): Int {
    require(items.isNotEmpty())
    return pending?.takeIf { index -> items.any { it.index == index } }
        ?: items.firstOrNull { it.live.name == remembered }?.index
        ?: items.first().index
}

/** Media3 没有对应数据源的协议：这些线路注定播不了，失败原因直接说清楚（多半是运营商组播地址）。 */
internal fun unsupportedSchemeReason(url: String): String? {
    val scheme = url.substringBefore("://", "").lowercase()
    return when (scheme) {
        "udp", "rtp" -> "组播地址 $scheme:// 当前播放器不支持"
        "rtmp", "rtmps", "mms", "mmsh", "srt", "proxy" -> "协议 $scheme:// 当前播放器不支持"
        else -> null
    }
}

/** 正在播放的频道。[line] 是第几条线路；[message] 是换线提示（「线路 1 连接超时，已自动切换」）。 */
data class PlayingChannel(
    val group: String,
    val channel: LiveChannel,
    val line: Int = 0,
    val message: String? = null,
    val failed: Boolean = false,
    val catchup: CatchupState? = null,
    /** 线路是网页（parse=1）时嗅探到的真实地址。 */
    val sniffed: Pair<String, Map<String, String>>? = null,
    /** 递增：同一频道重新连接（刷新、换线）时让播放器重新打开。 */
    val attempt: Int = 0,
) {
    val source: LiveSource? get() = channel.sources.getOrNull(line)
    val lineCount: Int get() = channel.sources.size.coerceAtLeast(1)
}

data class LiveUi(
    val lives: List<LiveSourceItem> = emptyList(),
    /** 当前直播源在配置 `lives[]` 里的下标；-1 = 没有直播源。 */
    val liveIndex: Int = -1,
    val loading: Boolean = false,
    val error: String? = null,
    val playlist: LivePlaylist? = null,
    val groups: List<GroupItem> = emptyList(),
    /** 分组栏选中的组（浏览用，和正在播放的组无关）。 */
    val groupIndex: Int = 0,
    val unlocked: Set<String> = emptySet(),
    val favourites: Set<LiveChannelKey> = emptySet(),
    val playing: PlayingChannel? = null,
    val nowNext: Map<String, EpgNowNext> = emptyMap(),
    /** 节目单（预览 / 节目单面板）：哪个频道、哪一天、节目列表。 */
    val epgChannel: LiveChannel? = null,
    val epgDate: LocalDate = LocalDate.now(),
    val programmes: List<EpgProgramme> = emptyList(),
    val epgLoading: Boolean = false,
    /**
     * 当前这个本机路径的直播列表因为缺读取授权（「所有文件访问」/ 存储权限）没加载出来：出错画面上给「去授权」的入口。
     * 不是这种情况时为 null。
     */
    val missingStorageGrant: LocalFileAccess.StorageGrant? = null,
) {
    val live: Live? get() = lives.firstOrNull { it.index == liveIndex }?.live
    fun isAccessible(group: Int): Boolean = groups.getOrNull(group)?.let { !it.locked || it.name in unlocked } ?: false
}

/**
 * 直播页与直播播放页共用的数据：直播源、分组 / 频道、收藏与最近、加锁分组、正在播放的频道和线路、
 * 现在 / 下一个节目、节目单和回看地址。播放器本身在界面里。
 */
class LiveViewModel(
    private val c: AppContainer,
    /** 指定的频道（全屏播放页）；null 时恢复上次看的频道。 */
    private val start: LiveChannelKey? = null,
    private val startLiveIndex: Int? = null,
    /** 非 0 时进页面后回看 [start] 频道这个开始时间的节目（找不到节目就照常播直播）。 */
    private val startCatchupMs: Long = 0L,
) : ViewModel() {
    private val repo: LiveRepository = c.live
    /** 全屏页指定的源，或仓库刚发来的选择；用一次即清掉。 */
    private var pendingLiveIndex: Int? = startLiveIndex
    private val _ui = MutableStateFlow(LiveUi())
    val ui: StateFlow<LiveUi> = _ui.asStateFlow()
    private var loadJob: Job? = null
    private var epgJob: Job? = null
    private val nowNextLoading = HashSet<String>()
    private var started = false

    init {
        viewModelScope.launch {
            // 单独设置了直播地址（手机推送、管理网页「设为直播源」）时替换配置里的 lives[]；
            // 用户自己添加的直播源（设置「直播地址」、分享进来的频道列表）排在后面
            combine(c.sources.state, c.liveApi.lives, c.userLives.lives, repo.pendingLiveIndex) { s, pushed, user, requested ->
                Triple((pushed ?: (s as? ConfigState.Ready)?.config?.lives.orEmpty()), user, requested)
            }.collect { (all, user, requested) ->
                val items = all.mapIndexedNotNull { i, l -> if (l.url.isNotBlank() || l.groups != null || l.api != null) LiveSourceItem(i, l) else null } +
                    user.mapIndexed { i, u -> LiveSourceItem(UserLiveSources.INDEX_BASE + i, UserLiveSources.toLive(u)) }
                val changed = items.map { it.live } != _ui.value.lives.map { it.live }
                if (requested != null) pendingLiveIndex = requested
                if (changed || requested != null) {
                    if (changed) _ui.update { LiveUi(lives = items, favourites = it.favourites) }
                    if (items.isNotEmpty() && (requested == null || items.any { it.index == requested })) {
                        val remembered = start?.live ?: repo.lastChannel.first()?.live
                        val pending = pendingLiveIndex
                        val pick = chooseLiveSourceIndex(items, pending, remembered)
                        if (pick == pending) pendingLiveIndex = null
                        selectLive(pick)
                        if (requested != null) repo.takePendingLiveIndex()
                    }
                }
            }
        }
        viewModelScope.launch {
            combine(repo.favourites, repo.recents, repo.passwords) { f, r, p -> Triple(f, r, p) }.collect { (fav, recents, passwords) ->
                _ui.update { s ->
                    val live = s.live
                    val unlockedByPassword = if (live == null) emptySet() else s.playlist?.groups.orEmpty()
                        .filter { g -> g.locked && passwords[LiveRepository.passwordKey(live, g.name)] == g.password }.map { it.name }.toSet()
                    s.copy(
                        favourites = fav.toSet(),
                        unlocked = s.unlocked + unlockedByPassword,
                        groups = buildGroups(s.playlist, live, fav, recents),
                    )
                }
            }
        }
    }

    private fun buildGroups(playlist: LivePlaylist?, live: Live?, fav: List<LiveChannelKey>, recents: List<LiveChannelKey>): List<GroupItem> {
        if (playlist == null || live == null) return emptyList()
        fun resolve(keys: List<LiveChannelKey>) = keys.filter { it.live == live.name }.mapNotNull { k ->
            playlist.groups.firstOrNull { it.name == k.group }?.channels?.firstOrNull { it.name == k.channel }
                ?: playlist.channels.firstOrNull { it.name == k.channel }
        }.distinctBy { it.group + "|" + it.name }
        return buildList {
            add(GroupItem("收藏", resolve(fav), virtual = true))
            add(GroupItem("最近", resolve(recents), virtual = true))
            playlist.groups.forEach { add(GroupItem(it.name, it.channels, it.password)) }
        }
    }

    /** DataStore 的新列表还没流到这里时，仓库会保留这次选择，避免被上次观看记录抢回旧源。 */
    fun selectAddedUserLive(position: Int) {
        repo.rememberLiveIndex(UserLiveSources.INDEX_BASE + position)
    }

    fun selectLive(index: Int) {
        val item = _ui.value.lives.firstOrNull { it.index == index } ?: return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            AppLog.i("Live", "加载直播源：${item.live.name.ifBlank { "#${item.index}" }} · ${item.live.url.takeIf { it.isNotBlank() }?.let(::liveUrlLabel) ?: "内置 / 爬虫"}")
            _ui.update {
                it.copy(liveIndex = index, loading = true, error = null, missingStorageGrant = null, playlist = null, groups = emptyList(), nowNext = emptyMap(), programmes = emptyList())
            }
            nowNextLoading.clear()
            val playlist = try {
                repo.load(item.live)
            } catch (e: LocalFileException) {
                // 手填的本机路径被系统拒绝：记下还缺的授权，出错画面上直接给「去授权」
                val grant = if (e.problem == LocalFileProblem.DENIED) repo.missingStorageGrant(item.live.url) else null
                AppLog.e("Live", "直播列表加载失败：${item.live.name} · ${e.message ?: e.javaClass.simpleName}")
                _ui.update { it.copy(loading = false, error = e.message ?: "直播列表加载失败", missingStorageGrant = grant) }
                return@launch
            } catch (e: Exception) {
                AppLog.e("Live", "直播列表加载失败：${item.live.name} · ${e.message ?: e.javaClass.simpleName}")
                _ui.update { it.copy(loading = false, error = e.message ?: "直播列表加载失败") }
                return@launch
            }
            AppLog.i("Live", "直播源加载完成：${item.live.name}，${playlist.channels.size} 个频道 / ${playlist.groups.size} 个分组")
            val fav = repo.favourites.first()
            val recents = repo.recents.first()
            val passwords = repo.passwords.first()
            val unlocked = playlist.groups.filter { g -> g.locked && passwords[LiveRepository.passwordKey(item.live, g.name)] == g.password }.map { it.name }.toSet()
            val groups = buildGroups(playlist, item.live, fav, recents)
            _ui.update { it.copy(loading = false, playlist = playlist, groups = groups, unlocked = unlocked, favourites = fav.toSet()) }
            // 恢复频道：指定的 → 上次看的 → 第一个可进入的组的第一个
            val first = !started
            val target = if (first) start ?: repo.lastChannel.first()?.takeIf { it.live == item.live.name } else null
            started = true
            val ref = target?.let { t -> findRef(t.group, t.channel) }
                ?: groups.indices.firstOrNull { g -> !groups[g].virtual && _ui.value.isAccessible(g) && groups[g].channels.isNotEmpty() }?.let { ChannelRef(it, 0) }
            if (ref != null) {
                // 接着回看：先把节目找出来，再和「播放」一起更新，免得先拉一下直播流
                val channel = _ui.value.groups.getOrNull(ref.group)?.channels?.getOrNull(ref.channel)
                val replay = if (first && start != null && startCatchupMs > 0 && channel != null && channel.name == start.channel) {
                    repo.programmes(item.live, playlist, channel, EpgSchedule.dateOf(startCatchupMs, zone())).firstOrNull { it.startMs == startCatchupMs }
                } else {
                    null
                }
                _ui.update { it.copy(groupIndex = ref.group) }
                play(ref)
                if (replay != null && channel != null) catchup(channel, _ui.value.playing?.group ?: channel.group, replay)
            }
        }
    }

    fun refresh() {
        val live = _ui.value.live ?: return
        viewModelScope.launch {
            runCatching { repo.load(live, refresh = true) }
            selectLive(_ui.value.liveIndex)
        }
    }

    private fun findRef(group: String, channel: String): ChannelRef? {
        val groups = _ui.value.groups
        val g = groups.indexOfFirst { !it.virtual && it.name == group }
        if (g >= 0) {
            val c = groups[g].channels.indexOfFirst { it.name == channel }
            if (c >= 0 && _ui.value.isAccessible(g)) return ChannelRef(g, c)
        }
        groups.forEachIndexed { gi, gr ->
            if (gr.virtual || !_ui.value.isAccessible(gi)) return@forEachIndexed
            val ci = gr.channels.indexOfFirst { it.name == channel }
            if (ci >= 0) return ChannelRef(gi, ci)
        }
        return null
    }

    fun selectGroup(index: Int) {
        _ui.update { it.copy(groupIndex = index.coerceIn(0, (it.groups.size - 1).coerceAtLeast(0))) }
    }

    /** 加锁分组输入密码；对了返回 true。[remember] 时记住密码。 */
    fun unlock(group: Int, input: String, remember: Boolean): Boolean {
        val s = _ui.value
        val g = s.groups.getOrNull(group) ?: return false
        if (!g.locked || g.password != input) return false
        _ui.update { it.copy(unlocked = it.unlocked + g.name) }
        val live = s.live
        if (remember && live != null) viewModelScope.launch { repo.rememberPassword(live, g.name, input) }
        return true
    }

    fun play(ref: ChannelRef) {
        val s = _ui.value
        val group = s.groups.getOrNull(ref.group) ?: return
        val channel = group.channels.getOrNull(ref.channel) ?: return
        play(channel.group.ifBlank { group.name }, channel)
    }

    fun play(group: String, channel: LiveChannel) {
        val live = _ui.value.live ?: return
        AppLog.i(
            "Live",
            "换台：${live.name} / $group / ${channel.name}，${channel.sources.size} 条线路 · " +
                channel.sources.joinToString("；") { s ->
                    (s.name.ifBlank { "线路" }) + " " + liveUrlLabel(s.url) + (if (s.parse) "（网页）" else "")
                },
        )
        _ui.update { it.copy(playing = PlayingChannel(group, channel)) }
        loadNowNext(channel)
        if (_ui.value.epgChannel == null || _ui.value.epgChannel?.name != channel.name) loadProgrammes(channel, today())
        viewModelScope.launch { repo.markWatched(LiveChannelKey(live.name, group, channel.name)) }
    }

    /** 上下键 / 上下滑换台。 */
    fun step(delta: Int, reverse: Boolean, crossGroup: Boolean) {
        val s = _ui.value
        val p = s.playing ?: return
        // 在真实分组里换（收藏 / 最近不参与跨组）
        val real = s.groups.indices.filter { !s.groups[it].virtual }
        val from = real.indexOfFirst { s.groups[it].name == p.group }.takeIf { it >= 0 } ?: return
        val channelIndex = s.groups[real[from]].channels.indexOfFirst { it.name == p.channel.name }.coerceAtLeast(0)
        val next = ChannelNavigator.step(
            real.map { s.groups[it].channels.size }, ChannelRef(from, channelIndex), delta, reverse, crossGroup,
        ) { s.isAccessible(real[it]) } ?: return
        play(ChannelRef(real[next.group], next.channel))
    }

    /** 数字键选台。 */
    fun playNumber(number: String): Boolean {
        val s = _ui.value
        val real = s.groups.indices.filter { !s.groups[it].virtual }
        val ref = ChannelNavigator.findByNumber(real.map { s.groups[it].channels }, number) { s.isAccessible(real[it]) } ?: return false
        play(ChannelRef(real[ref.group], ref.channel))
        return true
    }

    /** 左右键换线路。 */
    fun switchLine(delta: Int) {
        val p = _ui.value.playing ?: return
        if (p.lineCount <= 1) return
        val next = Math.floorMod(p.line + delta, p.lineCount)
        AppLog.i("Live", "换线路：${p.channel.name} ${p.line + 1} → ${next + 1}/${p.lineCount} · ${p.channel.sources.getOrNull(next)?.let { liveUrlLabel(it.url) }.orEmpty()}")
        _ui.update { it.copy(playing = p.copy(line = next, message = null, failed = false, catchup = null, sniffed = null, attempt = p.attempt + 1)) }
    }

    fun chooseLine(index: Int) {
        val p = _ui.value.playing ?: return
        val target = index.coerceIn(0, p.lineCount - 1)
        AppLog.i("Live", "选线路：${p.channel.name} ${target + 1}/${p.lineCount} · ${p.channel.sources.getOrNull(target)?.let { liveUrlLabel(it.url) }.orEmpty()}")
        _ui.update { it.copy(playing = p.copy(line = target, message = null, failed = false, catchup = null, sniffed = null, attempt = p.attempt + 1)) }
    }

    /** 当前线路连不上（出错或 [timeout] 内没出画面）：换下一条；都试过了就停在最后一条并提示。 */
    fun onLineFailed(reason: String, triedLines: Int) {
        val p = _ui.value.playing ?: return
        if (p.catchup != null) {
            AppLog.e("Live", "回看失败：${p.channel.name} · $reason")
            _ui.update { it.copy(playing = p.copy(failed = true, message = "回看地址打不开：$reason")) }
            return
        }
        // 组播 / 播放器不支持的协议：播放器报的是底层异常，换成人话
        val why = (p.sniffed?.first ?: p.source?.url)?.let(::unsupportedSchemeReason) ?: reason
        AppLog.w("Live", "线路失败：${p.channel.name} 线路 ${p.line + 1}/${p.lineCount} · $why${if (why != reason) "（播放器：$reason）" else ""}（已试 $triedLines 条）")
        if (triedLines < p.lineCount) {
            val next = (p.line + 1) % p.lineCount
            _ui.update {
                it.copy(playing = p.copy(line = next, message = "线路 ${p.line + 1} $why，已自动切换", failed = false, sniffed = null, attempt = p.attempt + 1))
            }
        } else {
            AppLog.e("Live", "直播失败：${p.channel.name} 的 ${p.lineCount} 条线路都没能播放 · 最后原因：$why")
            _ui.update { it.copy(playing = p.copy(failed = true, message = "这个频道暂时无法播放（$why）")) }
        }
    }

    fun retry() {
        val p = _ui.value.playing ?: return
        AppLog.i("Live", "重试：${p.channel.name} 线路 ${p.line + 1}/${p.lineCount}")
        _ui.update { it.copy(playing = p.copy(failed = false, message = null, sniffed = null, attempt = p.attempt + 1)) }
    }

    fun onSniffed(url: String, headers: Map<String, String>) {
        val p = _ui.value.playing ?: return
        _ui.update { it.copy(playing = p.copy(sniffed = url to headers)) }
    }

    fun toggleFavourite(channel: LiveChannel) {
        val live = _ui.value.live ?: return
        viewModelScope.launch { repo.toggleFavourite(LiveChannelKey(live.name, channel.group, channel.name)) }
    }

    fun isFavourite(channel: LiveChannel): Boolean {
        val live = _ui.value.live ?: return false
        return _ui.value.favourites.any { it.live == live.name && it.channel == channel.name }
    }

    // ------------------------------------------------------------------ 节目单

    fun zone(): ZoneId = _ui.value.live?.let(repo::zone) ?: EpgSchedule.DEFAULT_ZONE

    fun today(): LocalDate = EpgSchedule.dateOf(System.currentTimeMillis(), zone())

    /** 频道表里看到的频道：按需取「现在 / 下一个」节目（同一频道只取一次，10 分钟内不重复）。 */
    fun loadNowNext(channel: LiveChannel) {
        val s = _ui.value
        val live = s.live ?: return
        val playlist = s.playlist ?: return
        val key = channel.name
        val cached = s.nowNext[key]
        val now = System.currentTimeMillis()
        if (cached != null && (cached.now == null || cached.now!!.endMs > now)) return
        if (!nowNextLoading.add(key)) return
        viewModelScope.launch {
            val nn = repo.nowNext(live, playlist, channel, now)
            _ui.update { it.copy(nowNext = it.nowNext + (key to nn)) }
            nowNextLoading.remove(key)
        }
    }

    /** 节目单：[channel] 在 [date] 的节目；换频道或换日期时取消上一次请求（设计稿 S13）。 */
    fun loadProgrammes(channel: LiveChannel, date: LocalDate) {
        val s = _ui.value
        val live = s.live ?: return
        val playlist = s.playlist ?: return
        epgJob?.cancel()
        _ui.update { it.copy(epgChannel = channel, epgDate = date, epgLoading = true, programmes = if (it.epgChannel?.name == channel.name && it.epgDate == date) it.programmes else emptyList()) }
        epgJob = viewModelScope.launch {
            val list = repo.programmes(live, playlist, channel, date)
            _ui.update { it.copy(programmes = list, epgLoading = false) }
        }
    }

    /** 一个频道一天的节目（节目单网格按行取）。 */
    suspend fun programmesOf(channel: LiveChannel, date: LocalDate): List<EpgProgramme> {
        val s = _ui.value
        val live = s.live ?: return emptyList()
        val playlist = s.playlist ?: return emptyList()
        return repo.programmes(live, playlist, channel, date)
    }

    /** 可回看的天数（0 = 不可回看）。 */
    fun catchupDays(channel: LiveChannel, line: Int = 0): Int {
        val url = channel.sources.getOrNull(line)?.url ?: channel.url
        val rule = CatchupUrlBuilder.effective(url, channel.catchup ?: _ui.value.playlist?.catchup ?: _ui.value.live?.catchup) ?: return 0
        return rule.effectiveDays
    }

    fun canCatchup(channel: LiveChannel, programme: EpgProgramme, line: Int = 0): Boolean =
        catchupDays(channel, line) > 0 && CatchupUrlBuilder.isAvailable(
            CatchupUrlBuilder.effective(channel.sources.getOrNull(line)?.url ?: channel.url, effectiveCatchup(channel)), programme.startMs,
        )

    private fun effectiveCatchup(channel: LiveChannel) = channel.catchup ?: _ui.value.playlist?.catchup ?: _ui.value.live?.catchup

    /** 回看 [programme]（正在播的就是「从头看」）；不支持时返回 false。 */
    fun catchup(channel: LiveChannel, group: String, programme: EpgProgramme): Boolean {
        val s = _ui.value
        val current = s.playing?.takeIf { it.channel.name == channel.name }
        val line = current?.line ?: 0
        val url = channel.sources.getOrNull(line)?.url ?: channel.url
        val end = minOf(programme.endMs, System.currentTimeMillis())
        val built = CatchupUrlBuilder.build(url, effectiveCatchup(channel), programme.startMs, end, zone = zone()) ?: return false
        _ui.update {
            it.copy(playing = PlayingChannel(group, channel, line, catchup = CatchupState(programme, built), attempt = (current?.attempt ?: 0) + 1))
        }
        return true
    }

    /**
     * 进度条拖动时移（设计稿 S13）：拖到 [targetMs] 就从那个时刻看起。
     *
     * 优先用爬虫返回的 `timeshift {url,start,window}`（url 保留 `{time}`，用目标时刻的 Unix 毫秒替换）；
     * 没有时退到地址里自带的 `{time}`；再没有就按 m3u 的 catchup 规则生成「目标时刻 → 现在」的回看地址。
     * 返回是否成功进入时移。
     */
    fun timeshiftTo(targetMs: Long): Boolean {
        val s = _ui.value
        val p = s.playing ?: return false
        // 已经在时移里可以继续拖；真正的节目回看不允许改成时移
        if (p.catchup != null && p.catchup.programme.title != TIMESHIFT_TITLE) return false
        val source = p.source ?: return false
        val now = System.currentTimeMillis()
        val target = targetMs.coerceIn(now - 6 * 3_600_000L, now)
        if (target >= now - 5_000) return false
        val end = now
        val programme = EpgProgramme(target, end.coerceAtLeast(target + 60_000), TIMESHIFT_TITLE, channel = p.channel.name)
        val url = source.timeshift()?.let { ts -> ts.urlAt(ts.clamp(target)) }
            ?: if (source.url.contains("{time}")) source.url.replace("{time}", target.toString())
            else CatchupUrlBuilder.build(source.url, effectiveCatchup(p.channel), target, end, now, zone())
        if (url.isNullOrBlank()) return false
        AppLog.i("Live", "时移：${p.channel.name} 回溯 ${(now - target) / 1000}s · ${liveUrlLabel(url)}")
        _ui.update { it.copy(playing = p.copy(catchup = CatchupState(programme, url), failed = false, message = null, attempt = p.attempt + 1)) }
        return true
    }

    /** 爬虫层 `playerContent.timeshift` 字段；模型还没有这个字段时通过反射读取，拿不到返回 null。 */
    private val timeshiftGetter by lazy {
        runCatching { LiveSource::class.java.getMethod("getTimeshift") }.getOrNull()
    }

    private fun LiveSource.timeshift(): Timeshift? =
        runCatching { timeshiftGetter?.invoke(this) as? Timeshift }.getOrNull()

    /** 回到直播。 */
    fun backToLive() {
        val p = _ui.value.playing ?: return
        _ui.update { it.copy(playing = p.copy(catchup = null, failed = false, message = null, attempt = p.attempt + 1)) }
    }

    /** 当前要交给播放器的媒体；线路是网页（需要嗅探）且还没嗅探到时返回 null。 */
    fun mediaOf(p: PlayingChannel): PlayableMedia? {
        val live = _ui.value.live
        val source = p.source
        val base = live?.headers.orEmpty()
        val artwork = live?.let { repo.logo(it, _ui.value.playlist, p.channel) }
        p.catchup?.let { cu ->
            return PlayableMedia(
                cu.url, base + source?.headers.orEmpty(), title = "${p.channel.name} 回看", artwork = artwork,
                live = false, format = source?.format,
            )
        }
        if (source == null) return null
        if (source.parse && p.sniffed == null) return null
        val (url, headers) = p.sniffed ?: (source.url to (base + source.headers))
        return PlayableMedia(url, headers, title = p.channel.name, artwork = artwork, format = source.format, drm = source.drm, live = true, startPositionMs = 0)
    }
}
