package com.github.mytv.box.vod

import com.github.mytv.box.data.VodRepository
import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.tvbox.VodDetail
import com.github.mytv.box.tvbox.VodItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 换源的一个候选（设计稿 S09）。 */
data class SourceCandidate(
    val site: Site,
    val item: VodItem,
    val match: TitleMatcher.Match,
    /** 这个站点本次搜索的响应时间。 */
    val latencyMs: Long,
    val isCurrent: Boolean = false,
    /** 补查到的详情；为 null 表示还在查或查失败。 */
    val detail: VodDetail? = null,
    val detailFailed: Boolean = false,
) {
    val episodes: Int get() = detail?.lines?.maxOfOrNull { it.episodes.size } ?: (TitleMatcher.episodeNumber(item.vodRemarks) ?: 0)
    val lineCount: Int get() = detail?.lines?.size ?: 0
    val quality: Int get() = detail?.lines?.maxOfOrNull { TitleMatcher.qualityScore(it.flag) } ?: TitleMatcher.qualityScore(item.vodRemarks)
    val year: Int? get() = TitleMatcher.yearOf(item.vodYear)
}

data class ChangeSourceState(
    val asked: Int = 0,
    val total: Int = 0,
    val candidates: List<SourceCandidate> = emptyList(),
    val running: Boolean = true,
    /** 没开快速搜索 / 不可搜索的站点数（界面写明跳过原因）。 */
    val skipped: Int = 0,
)

enum class CandidateSort(val label: String) { Fastest("最快"), MostEpisodes("集数最多"), BestQuality("画质最高") }

object CandidateOrder {
    /** 当前站点排最上面；其余按 [sort]，同分时按响应时间。 */
    fun sort(list: List<SourceCandidate>, sort: CandidateSort): List<SourceCandidate> {
        val byLatency = compareBy<SourceCandidate> { it.latencyMs }
        val primary = when (sort) {
            CandidateSort.Fastest -> byLatency
            CandidateSort.MostEpisodes -> compareByDescending<SourceCandidate> { it.episodes }.then(byLatency)
            CandidateSort.BestQuality -> compareByDescending<SourceCandidate> { it.quality }.then(compareByDescending { it.episodes }).then(byLatency)
        }
        return list.sortedWith(compareBy<SourceCandidate> { if (it.isCurrent) 0 else 1 }.then(primary))
    }

    /** 换过去马上能播：同名、详情已经查到、集数不少于当前。 */
    fun usable(c: SourceCandidate, currentEpisodes: Int): Boolean =
        !c.isCurrent && c.match == TitleMatcher.Match.SAME && c.episodes >= currentEpisodes && c.detail?.lines.orEmpty().any { it.episodes.isNotEmpty() }

    /** 推荐项：排序后第一个非当前、详情可用、集数不少于当前的候选。 */
    fun recommended(sorted: List<SourceCandidate>, currentEpisodes: Int): SourceCandidate? =
        sorted.firstOrNull { !it.isCurrent && it.match == TitleMatcher.Match.SAME && !it.detailFailed && it.episodes >= currentEpisodes }
}

/**
 * 自动换源用：攒够 [enough] 个 [usable] 的候选就停，到 [limitMs] 也停，返回最后看到的结果。
 * 不等全部站点答复：源里常有几十上百个站点，总有几个要一直等到超时。
 */
internal suspend fun Flow<ChangeSourceState>.untilUsable(limitMs: Long, enough: Int, usable: (SourceCandidate) -> Boolean): ChangeSourceState? {
    var latest: ChangeSourceState? = null
    withTimeoutOrNull(limitMs) { takeWhile { latest = it; it.candidates.count(usable) < enough }.collect() }
    return latest
}

/**
 * 站点的 `changeable`（规范 §3.3，默认 1）：为 0 的站点不参与换源。
 *
 * `Site` 模型由配置层维护（不在本次改动范围内）。模型还没加这个字段时按默认 1 处理；
 * 一旦配置层补上 `changeable`，这里通过 getter 自动读到，不用再改换源逻辑。
 */
private val changeableGetter: java.lang.reflect.Method? by lazy {
    runCatching { Site::class.java.getMethod("getChangeable") }.getOrNull()
}

internal fun Site.isChangeable(): Boolean =
    runCatching { (changeableGetter?.invoke(this) as? Int) != 0 }.getOrDefault(true)

/**
 * 同名换源（设计稿 S09）：对允许快速搜索的站点并发 `search(片名, quick = true)`，按片名与年份分成
 * 「同名同年」和「名字相近」，再对同名候选补查详情数集数与线路。结果缓存 10 分钟，播放失败自动换源可以直接用。
 */
class ChangeSourceRepository(private val vod: VodRepository, private val directory: () -> SiteDirectoryState) {
    private data class CacheKey(val name: String, val year: Int?)
    private class Cached(val time: Long, val state: ChangeSourceState)

    private val cache = HashMap<CacheKey, Cached>()
    private val lock = Mutex()

    fun cached(name: String, year: Int?): ChangeSourceState? = synchronized(cache) {
        cache[CacheKey(TitleMatcher.normalize(name), year)]?.takeIf { System.currentTimeMillis() - it.time < TTL }?.state
    }

    /**
     * 边搜边出。[currentSiteKey] / [currentVodId] 标出当前正在用的那一条；[currentDetail] 在当前站点没被搜到时补成一条「当前」。
     * 轮到一个站点时先等 [turn] 返回：详情页的后台搜索用它在播放期间让路。
     */
    fun search(
        name: String,
        year: Int?,
        currentSiteKey: String,
        currentVodId: String,
        currentDetail: VodDetail? = null,
        parallelism: Int = 6,
        withDetails: Boolean = true,
        refresh: Boolean = false,
        turn: suspend () -> Unit = {},
    ): Flow<ChangeSourceState> = channelFlow {
        val hit = if (refresh) null else cached(name, year)
        if (hit != null) {
            send(hit)
            // 缓存来自不补详情的后台搜索（详情页的「另有 N 个站点」）：这次只补详情，不重新搜
            val missing = hit.candidates.filter { it.match == TitleMatcher.Match.SAME && !it.isCurrent && it.detail == null && !it.detailFailed }
            if (!withDetails || missing.isEmpty()) return@channelFlow
            var filled = hit.copy(running = true)
            send(filled)
            val gate = Semaphore(4)
            coroutineScope {
                for (c in missing) launch {
                    val detail = gate.withPermit { fetchDetail(c) }
                    lock.withLock {
                        filled = filled.copy(candidates = filled.candidates.map { if (it.site.key == c.site.key && it.item.vodId == c.item.vodId) it.copy(detail = detail, detailFailed = detail == null || detail.lines.isEmpty()) else it })
                        send(filled)
                    }
                }
            }
            filled = filled.copy(running = false)
            send(filled)
            synchronized(cache) { cache[CacheKey(TitleMatcher.normalize(name), year)] = Cached(System.currentTimeMillis(), filled) }
            return@channelFlow
        }
        val dir = directory()
        // changeable = 0 的站点不参与换源（规范 §3.3）；网盘与媒体库也不在 supported 里
        val all = dir.entries.filter { it.site.hide != 1 && it.supported && it.site.isChangeable() }
        val sites = all.filter { it.quickSearch }.map { it.site }
        var state = ChangeSourceState(total = sites.size, skipped = all.size - sites.size)
        if (currentDetail != null) {
            val currentSite = all.firstOrNull { it.key == currentSiteKey }?.site
            if (currentSite != null) {
                state = state.copy(
                    candidates = listOf(
                        SourceCandidate(
                            currentSite,
                            VodItem(currentVodId, currentDetail.vodName, currentDetail.vodPic, currentDetail.vodRemarks, currentDetail.vodYear),
                            TitleMatcher.Match.SAME, 0, isCurrent = true, detail = currentDetail,
                        ),
                    ),
                )
            }
        }
        send(state)
        val gate = Semaphore(parallelism)
        val detailGate = Semaphore(4)
        suspend fun publish(block: (ChangeSourceState) -> ChangeSourceState) {
            lock.withLock {
                state = block(state)
                send(state)
            }
        }
        coroutineScope {
            for (site in sites) launch {
                val found = gate.withPermit {
                    turn()
                    val src = vod.source(site.key) ?: return@withPermit emptyList<SourceCandidate>()
                    val timeout = (site.timeout ?: 15).coerceIn(5, 60) * 1000L
                    val start = System.currentTimeMillis()
                    val items = try {
                        withTimeoutOrNull(timeout) { withContext(Dispatchers.IO) { src.search(name, quick = true) } }.orEmpty()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                    val elapsed = System.currentTimeMillis() - start
                    items.mapNotNull { item ->
                        if (item.isFolder) return@mapNotNull null
                        val m = TitleMatcher.classify(name, year, item.vodName, TitleMatcher.yearOf(item.vodYear))
                        if (m == TitleMatcher.Match.NONE) null
                        else SourceCandidate(site, item, m, elapsed, isCurrent = site.key == currentSiteKey && item.vodId == currentVodId)
                    }.sortedBy { it.match.ordinal }.take(3)
                }
                publish { s ->
                    val merged = s.candidates.toMutableList()
                    for (c in found) {
                        val i = merged.indexOfFirst { it.site.key == c.site.key && it.item.vodId == c.item.vodId }
                        if (i >= 0) merged[i] = merged[i].copy(latencyMs = c.latencyMs) else merged += c
                    }
                    s.copy(asked = s.asked + 1, candidates = merged)
                }
                if (!withDetails) return@launch
                for (c in found.filter { it.match == TitleMatcher.Match.SAME && !it.isCurrent }) launch {
                    val detail = detailGate.withPermit { fetchDetail(c) }
                    publish { s ->
                        s.copy(
                            candidates = s.candidates.map {
                                if (it.site.key == c.site.key && it.item.vodId == c.item.vodId) it.copy(detail = detail, detailFailed = detail == null || detail.lines.isEmpty()) else it
                            },
                        )
                    }
                }
            }
        }
        publish { it.copy(running = false) }
        synchronized(cache) { cache[CacheKey(TitleMatcher.normalize(name), year)] = Cached(System.currentTimeMillis(), state) }
    }

    private suspend fun fetchDetail(c: SourceCandidate): VodDetail? = try {
        withTimeoutOrNull(20_000) { vod.detail(c.site.key, c.item.vodId) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val TTL = 10 * 60 * 1000L
    }
}
