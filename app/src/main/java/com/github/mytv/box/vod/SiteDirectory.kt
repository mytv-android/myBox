package com.github.mytv.box.vod

import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.data.SourceRepository
import com.github.mytv.box.data.VodRepository
import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.vod.db.Health
import com.github.mytv.box.vod.db.HealthDao
import com.github.mytv.box.vod.db.SitePref
import com.github.mytv.box.vod.db.SitePrefDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 站点类型徽章（设计稿 S04 / S05）：由 type 与 api 形态推断。 */
enum class SiteKind(val label: String) {
    Xml("采集 XML"), Json("采集 JSON"), Jar("JAR"), Js("JS"), Drpy("JS drpy2"), Python("Python"), Node("Node"), Api("API"), Pan("网盘"),
    Extension("Conflux 扩展"), Other("其他");

    val isCms: Boolean get() = this == Xml || this == Json

    companion object {
        fun of(site: Site): SiteKind {
            val api = site.api.trim().lowercase()
            return when {
                site.key.startsWith("conflux:") -> Extension
                site.type == 0 -> Xml
                site.type == 1 -> Json
                site.type == 4 -> Api
                site.type == 3 && (api.contains("alist") || api.contains("pan") || api.contains("cloud") || api.contains("webdav") || api.contains("samba")) -> Pan
                site.type == 3 && api.startsWith("csp_") -> Jar
                site.type == 3 && com.github.mytv.box.spider.SpiderSpecs.isNodeHttp(site.api) -> Node
                site.type == 3 && api.contains("drpy") -> Drpy
                site.type == 3 && (api.endsWith(".js") || api.contains(".js?")) -> Js
                site.type == 3 && (api.endsWith(".py") || api.contains(".py?")) -> Python
                else -> Other
            }
        }
    }
}

/** 切源面板与源中心里的一个站点：配置 + 用户设置 + 测速结果。 */
data class SiteEntry(
    val site: Site,
    val kind: SiteKind,
    val supported: Boolean,
    val pref: SitePref?,
    val health: Health?,
    /** 在配置 sites[] 里的位置。 */
    val configIndex: Int,
) {
    val key: String get() = site.key
    val hidden: Boolean get() = pref?.hidden == true || site.hide == 1
    val searchable: Boolean get() = site.searchable != 0 && pref?.searchOff != true && supported
    val quickSearch: Boolean get() = searchable && site.quickSearch != 0
    val filterable: Boolean get() = site.filterable != 0
    val pinned: Boolean get() = pref?.pinned == true
    val latencyMs: Long? get() = health?.takeIf { it.ok }?.latencyMs
    val failed: Boolean get() = health != null && !health.ok
}

data class SiteDirectoryState(
    val configKey: String? = null,
    val entries: List<SiteEntry> = emptyList(),
    val testing: Set<String> = emptySet(),
) {
    /** 切源面板与首页用：不隐藏、置顶优先、其余按用户顺序。 */
    val visible: List<SiteEntry> get() = entries.filter { !it.hidden }
    /** 参与聚合搜索的站点：放大镜开关与「眼睛」开关互不影响（设计稿 S05）。 */
    val searchable: List<SiteEntry> get() = entries.filter { it.searchable && it.site.hide != 1 }
}

/**
 * 站点目录：把当前配置的 sites[] 与本地设置（隐藏、参与搜索、置顶、自定义顺序）和测速结果合在一起。
 * 设置按配置地址分开保存（不同配置里同名 key 互不影响）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SiteDirectory(
    private val sources: SourceRepository,
    private val vod: VodRepository,
    private val prefs: SitePrefDao,
    private val healthDao: HealthDao,
    private val vodPrefs: VodPrefs,
) {
    private val testing = MutableStateFlow<Set<String>>(emptySet())

    val state: Flow<SiteDirectoryState> = sources.state.map { (it as? ConfigState.Ready) }.flatMapLatest { ready ->
        if (ready == null) {
            flowOf(SiteDirectoryState())
        } else {
            val key = ready.url
            combine(prefs.observe(key), healthDao.observe(key), vodPrefs.siteSort, testing) { p, h, sort, t ->
                val pm = p.associateBy { it.siteKey }
                val hm = h.associateBy { it.target }
                // 配置的 sites[] 里同一个 key 可能重复（合并订阅、手写配置）；站点列表用 key 作 Lazy key，
                // 设置、测速、取源也都按 key 索引，重复项无法区分，只保留第一项，否则列表会因重复 key 崩溃
                val seen = HashSet<String>()
                val entries = ready.config.sites.mapIndexedNotNull { i, s ->
                    if (!seen.add(s.key)) return@mapIndexedNotNull null
                    SiteEntry(s, SiteKind.of(s), vod.isSupported(s), pm[s.key], hm[s.key], i)
                }
                SiteDirectoryState(key, order(entries, sort), t)
            }
        }
    }

    private fun order(list: List<SiteEntry>, sort: SiteSort): List<SiteEntry> {
        val base = when (sort) {
            SiteSort.Config -> list.sortedBy { it.configIndex }
            SiteSort.Custom -> list.sortedWith(compareBy<SiteEntry> { if (it.pref?.position ?: -1 >= 0) it.pref!!.position else Int.MAX_VALUE }.thenBy { it.configIndex })
            SiteSort.Latency -> list.sortedWith(compareBy<SiteEntry> { if (it.failed) 1 else 0 }.thenBy { it.latencyMs ?: Long.MAX_VALUE }.thenBy { it.configIndex })
            SiteSort.Name -> list.sortedBy { it.site.name }
        }
        // 置顶的在前；隐藏的、不支持的沉底；最近一次测速失败的也沉底（设计稿 S04 / S01：
        // 超时站点排到后面，但配置顺序下同样要让失败站点沉底，所以放在排序最后一级、稳定排序保留原相对位置）
        return base.sortedWith(
            compareBy<SiteEntry> { if (it.pinned) 0 else 1 }
                .thenBy { if (it.hidden || !it.supported) 1 else 0 }
                .thenBy { if (it.failed) 1 else 0 },
        )
    }

    private suspend fun update(configKey: String, siteKey: String, block: (SitePref) -> SitePref) {
        val current = prefs.all(configKey).firstOrNull { it.siteKey == siteKey } ?: SitePref(configKey, siteKey)
        prefs.upsert(block(current))
    }

    suspend fun setHidden(configKey: String, siteKey: String, hidden: Boolean) = update(configKey, siteKey) { it.copy(hidden = hidden) }
    suspend fun setSearchOff(configKey: String, siteKey: String, off: Boolean) = update(configKey, siteKey) { it.copy(searchOff = off) }
    suspend fun setPinned(configKey: String, siteKey: String, pinned: Boolean) = update(configKey, siteKey) { it.copy(pinned = pinned) }

    /** 搜索范围一次性设置：[enabled] 里的参与，其余关掉（设计稿 S07「搜索范围」）。 */
    suspend fun setSearchScope(configKey: String, all: List<String>, enabled: Set<String>) {
        val current = prefs.all(configKey).associateBy { it.siteKey }
        prefs.upsertAll(all.map { k -> (current[k] ?: SitePref(configKey, k)).copy(searchOff = k !in enabled) })
    }

    /** 拖动排序后保存完整顺序，并切到「自定义」。 */
    suspend fun saveOrder(configKey: String, keys: List<String>) {
        val current = prefs.all(configKey).associateBy { it.siteKey }
        prefs.upsertAll(keys.mapIndexed { i, k -> (current[k] ?: SitePref(configKey, k)).copy(position = i) })
        vodPrefs.setSiteSort(SiteSort.Custom)
    }

    suspend fun resetPrefs(configKey: String) {
        prefs.clear(configKey)
        vodPrefs.setSiteSort(SiteSort.Config)
    }

    /**
     * 测速（设计稿 S04 / S05）：并发请求站点首页，超时取站点 timeout（5–60 秒，默认 15）。
     * 结果写进测速表，切源面板的延迟与健康点据此显示。
     */
    suspend fun speedTest(configKey: String, sites: List<Site>, parallelism: Int = 6) = coroutineScope {
        val gate = Semaphore(parallelism)
        testing.update { it + sites.map(Site::key) }
        sites.map { site ->
            async {
                gate.withPermit {
                    val src = vod.source(site.key)
                    val start = System.currentTimeMillis()
                    val timeout = (site.timeout ?: 15).coerceIn(5, 60) * 1000L
                    val result = if (src == null) {
                        Result.failure(IllegalStateException("当前版本不支持"))
                    } else {
                        runCatching { withTimeoutOrNull(timeout) { withContext(Dispatchers.IO) { src.home() } } ?: throw IllegalStateException("超时") }
                    }
                    val elapsed = System.currentTimeMillis() - start
                    healthDao.upsert(
                        Health(configKey, site.key, elapsed, result.isSuccess, result.exceptionOrNull()?.message?.take(80), System.currentTimeMillis()),
                    )
                    testing.update { it - site.key }
                }
            }
        }.awaitAll()
    }

    /** 记下一次正常的访问延迟（首页加载成功时顺手写入，省得用户手动测速）。 */
    suspend fun recordLatency(configKey: String, siteKey: String, elapsedMs: Long, ok: Boolean, error: String? = null) {
        healthDao.upsert(Health(configKey, siteKey, elapsedMs, ok, error, System.currentTimeMillis()))
    }

    val testingKeys: StateFlow<Set<String>> = testing.asStateFlow()
}
