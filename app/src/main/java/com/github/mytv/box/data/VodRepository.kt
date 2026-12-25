package com.github.mytv.box.data

import com.github.mytv.box.tvbox.ParseOutcome
import com.github.mytv.box.tvbox.ParseResolver
import com.github.mytv.box.tvbox.PlayTarget
import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.tvbox.SniffPage
import com.github.mytv.box.tvbox.SourceEnv
import com.github.mytv.box.tvbox.VodDetail
import com.github.mytv.box.tvbox.VodItem
import com.github.mytv.box.tvbox.VodSource
import com.github.mytv.box.vod.SiteKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap

/** 一个站点的搜索结果；[error] 不为空时表示这个站点失败了（设计稿 S07：失败的站点单独标出，不影响其他站点）。 */
data class SiteResults(val site: Site, val items: List<VodItem>, val error: String? = null)

/**
 * 点播数据入口：按站点挑实现（[VodProviders]），缓存站点实例和最近看过的详情。
 * 配置换了以后旧实例会 close（爬虫要释放 JS 引擎 / Python 解释器里的状态）。
 */
class VodRepository(
    private val okHttp: OkHttpClient,
    private val sources: SourceRepository,
    val providers: VodProviders,
) {
    private val cache = ConcurrentHashMap<String, VodSource>()
    private val parseResolver = ParseResolver(okHttp)
    private val details = object : LinkedHashMap<String, VodDetail>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, VodDetail>?) = size > 32
    }

    private val ready: ConfigState.Ready? get() = sources.state.value as? ConfigState.Ready

    fun isSupported(site: Site): Boolean = providers.isSupported(site)

    /** 当前配置里 key 对应站点的数据源；配置换了以后同 key 的站点会重新创建。 */
    fun source(siteKey: String): VodSource? {
        val state = ready ?: return null
        val site = state.config.sites.firstOrNull { it.key == siteKey } ?: return null
        cache[siteKey]?.takeIf { it.site == site }?.let { return it }
        // 搜索在后台线程里建实例，首页、详情在主线程要实例：同一个站点只建一次，不然后建的会把正在用的那个关掉
        return synchronized(cache) {
            cache[siteKey]?.takeIf { it.site == site }?.let { return it }
            val provider = providers.find(site) ?: return null
            val created = runCatching { provider.create(site, SourceEnv(state.config, state.url, okHttp)) }.getOrNull() ?: return null
            cache.put(siteKey, created)?.let { old -> runCatching { old.close() } }
            created
        }
    }

    /** 切换配置时释放所有站点实例。 */
    fun closeAll() {
        cache.values.forEach { runCatching { it.close() } }
        cache.clear()
        synchronized(details) { details.clear() }
    }

    /** 详情（带缓存）：播放页、换集、追更检查都会反复要同一部片子的详情。 */
    suspend fun detail(siteKey: String, vodId: String, refresh: Boolean = false): VodDetail? {
        val key = "$siteKey\u0000$vodId"
        if (!refresh) synchronized(details) { details[key] }?.let { return it }
        val src = source(siteKey) ?: error("站点已不在当前配置里")
        val detail = withContext(Dispatchers.IO) { src.detail(vodId) } ?: return null
        synchronized(details) { details[key] = detail }
        return detail
    }

    /** 可参与搜索的站点：未隐藏、searchable != 0、当前版本支持。[quick] 时还要求 quickSearch != 0。 */
    fun searchableSites(quick: Boolean = false): List<Site> =
        ready?.config?.sites.orEmpty().filter {
            it.hide != 1 && it.searchable != 0 && (!quick || it.quickSearch != 0) && isSupported(it)
        }

    /**
     * 聚合搜索：可搜索的站点并发搜，每站超时取站点 timeout（5–60 秒，默认 15）。
     * 结果按站点返回顺序逐个发出，界面可以边搜边显示。[sites] 为空时搜全部。
     *
     * 设计稿 S07「并发」：JAR 爬虫与 Python 站点各自排队（同类型内并发 8），
     * 避免同一套 dex / 解释器实例被同一批请求打满；其余站点共用 [parallelism] 个并发。
     *
     * 轮到一个站点时先等 [turn] 返回：搜索页用它在播放期间让路。
     */
    fun search(
        keyword: String,
        quick: Boolean = false,
        sites: List<Site>? = null,
        parallelism: Int = 4,
        turn: suspend () -> Unit = {},
    ): Flow<SiteResults> = channelFlow {
        val targets = sites ?: searchableSites(quick)
        val normal = Semaphore(parallelism)
        val jars = Semaphore(8)
        val pythons = Semaphore(8)
        coroutineScope {
            for (site in targets) launch {
                val gate = when (SiteKind.of(site)) {
                    SiteKind.Jar -> jars
                    SiteKind.Python -> pythons
                    else -> normal
                }
                gate.withPermit {
                    turn()
                    val src = source(site.key) ?: return@withPermit
                    val timeout = (site.timeout ?: 15).coerceIn(5, 60) * 1000L
                    val result = runCatching { withTimeoutOrNull(timeout) { withContext(Dispatchers.IO) { src.search(keyword, quick) } } }
                    send(
                        result.fold(
                            onSuccess = { items -> if (items == null) SiteResults(site, emptyList(), "超时") else SiteResults(site, items) },
                            onFailure = { SiteResults(site, emptyList(), it.message ?: "搜索失败") },
                        ),
                    )
                }
            }
        }
    }

    /**
     * 把选集地址变成播放目标（规范 §5.2 / §5.6）：站点 play → 需要解析（`parse=1` 或 `jx=1`）时按
     * [ParseResolver.resolveAll] 的计划依次走 JSON / 扩展解析，第一个拿到地址的直接返回（保留站点给的字幕、弹幕、
     * 跳过区间、起播位置）。只能网页嗅探时返回的 [PlayTarget.needsParse] 仍为 true，嗅探页面见 [sniffPages]。
     * 播放页需要逐步显示进度时用 [PlayResolver]（同样的计划，每一步单独执行）。
     */
    suspend fun resolve(siteKey: String, flag: String, episodeUrl: String): PlayTarget {
        val src = source(siteKey) ?: error("站点已不在当前配置里")
        val config = ready?.config
        val target = withContext(Dispatchers.IO) { src.play(flag, episodeUrl, config?.flags.orEmpty()) }
        if (!target.needsParse && !target.jx) return target
        val outcome = parseResolver.resolveAll(target.copy(needsParse = true), config?.parses.orEmpty(), config?.flags.orEmpty())
        return if (outcome is ParseOutcome.Resolved) PlayResolver.merge(target, outcome.target) else target.copy(needsParse = true)
    }

    /** 网页嗅探的候选页面（按解析顺序；带解析的请求头与点击脚本），供播放页的 WebView 嗅探器逐个尝试。 */
    suspend fun sniffPages(target: PlayTarget): List<SniffPage> {
        val config = ready?.config
        val parses = config?.parses.orEmpty()
        val needs = target.copy(needsParse = true)
        return parseResolver.plan(needs, parses, config?.flags.orEmpty())
            .filter { it.type == 0 }
            .flatMap { (parseResolver.execute(it, needs, parses) as? ParseOutcome.Sniff)?.pages.orEmpty() }
            .distinctBy { it.url }
    }
}
