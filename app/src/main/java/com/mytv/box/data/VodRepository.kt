package com.mytv.box.data

import com.mytv.box.tvbox.ParseResolver
import com.mytv.box.tvbox.PlayTarget
import com.mytv.box.tvbox.Site
import com.mytv.box.tvbox.VodItem
import com.mytv.box.tvbox.VodSource
import com.mytv.box.tvbox.VodSources
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap

/** 一个站点的搜索结果；[error] 不为空时表示这个站点失败了（设计稿 S06：失败的站点单独标出，不影响其他站点）。 */
data class SiteResults(val site: Site, val items: List<VodItem>, val error: String? = null)

class VodRepository(
    private val okHttp: OkHttpClient,
    private val sources: SourceRepository,
) {
    private val cache = ConcurrentHashMap<String, VodSource>()
    private val parseResolver = ParseResolver(okHttp)

    /** 当前配置里 key 对应站点的数据源；配置换了以后同 key 的站点会重新创建。 */
    fun source(siteKey: String): VodSource? {
        val config = (sources.state.value as? ConfigState.Ready)?.config ?: return null
        val site = config.sites.firstOrNull { it.key == siteKey } ?: return null
        val cached = cache[siteKey]
        if (cached != null && cached.site == site) return cached
        return VodSources.create(site, okHttp)?.also { cache[siteKey] = it }
    }

    /**
     * 聚合搜索：所有可搜索、当前版本支持的站点并发搜，最多同时 4 个，每站 15 秒超时。
     * 结果按站点返回顺序逐个发出，界面可以边搜边显示。
     */
    fun search(keyword: String): Flow<SiteResults> = channelFlow {
        val config = (sources.state.value as? ConfigState.Ready)?.config ?: return@channelFlow
        val sites = config.sites.filter { it.hide != 1 && it.searchable != 0 && VodSources.isSupported(it) }
        val gate = Semaphore(4)
        coroutineScope {
            for (site in sites) launch {
                gate.withPermit {
                    val src = source(site.key) ?: return@withPermit
                    val result = runCatching { withTimeoutOrNull(15_000) { src.search(keyword) } }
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

    /** 把选集地址变成能直接播放的地址：站点自己的 play 接口 → 配置里的 JSON 解析。 */
    suspend fun resolve(siteKey: String, flag: String, episodeUrl: String): PlayTarget {
        val src = source(siteKey) ?: error("站点已不在当前配置里")
        val target = src.play(flag, episodeUrl)
        if (!target.needsParse) return target
        val parses = (sources.state.value as? ConfigState.Ready)?.config?.parses.orEmpty()
        return parseResolver.resolve(target, parses)
            ?: error("这条线路需要网页解析，当前版本还不支持网页嗅探，请换一条线路")
    }
}
