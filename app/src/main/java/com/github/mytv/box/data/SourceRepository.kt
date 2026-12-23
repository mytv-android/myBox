package com.github.mytv.box.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.github.mytv.box.spider.AndroidLocalContentReader
import com.github.mytv.box.spider.SpiderSpecs
import com.github.mytv.box.tvbox.ConfigDocument
import com.github.mytv.box.tvbox.Depot
import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.tvbox.TvBoxConfig
import com.github.mytv.box.vod.ConfigFetcher
import com.github.mytv.box.vod.ConfigLoadException
import com.github.mytv.box.vod.LoadFailure
import com.github.mytv.box.vod.LoadProgress
import com.github.mytv.box.vod.LoadStep
import com.github.mytv.box.vod.VodPrefs
import com.github.mytv.box.vod.db.ConfigMeta
import com.github.mytv.box.vod.db.Health
import com.github.mytv.box.vod.db.VodExtrasDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.security.MessageDigest

/** 用户添加的一条配置地址（设计稿 S02 / S05 的「仓库」）。 */
@Serializable
data class Subscription(val name: String, val url: String)

/** 多仓订阅的一条线路（存进 [ConfigMeta.linesJson]）。 */
@Serializable
private data class LineJson(val name: String, val url: String)

/**
 * 当前配置的加载状态。
 * - 多仓订阅（`urls` / `storeHouse`）不再停在 [Depots]：按「记住的线路 → 其余线路」顺序取第一个能加载的，
 *   线路列表放在 [Ready.lines]，界面可以就地换线路（设计稿 S01 / S04 / S05）；[Depots] 只为兼容保留。
 * - [Ready.subscriptionUrl] 是用户添加的那个地址，[Ready.url] 是实际加载的配置（单仓时两者相同）。
 */
sealed interface ConfigState {
    data object Empty : ConfigState
    data class Loading(val url: String) : ConfigState
    data class Depots(val subscription: Subscription, val depots: List<Depot>) : ConfigState
    data class Ready(
        val url: String,
        val config: TvBoxConfig,
        val fromCache: Boolean,
        val subscriptionUrl: String = url,
        val lines: List<Depot> = emptyList(),
    ) : ConfigState
    data class Failed(val url: String, val message: String) : ConfigState
}

/** 预检结果（设计稿 S02：添加前就知道地址能不能用）。 */
data class ConfigPreview(
    val url: String,
    val elapsedMs: Long,
    val lines: List<Depot> = emptyList(),
    val siteCount: Int = 0,
    val liveCount: Int = 0,
    val parseCount: Int = 0,
    val spider: String? = null,
    val decodeKind: String = "",
    val error: String? = null,
    val needsKey: Boolean = false,
    /** 本机文件因为缺读取授权没读出来（预检面板据此给出「去授权」）。 */
    val localDenied: Boolean = false,
)

private val Context.sourceStore by preferencesDataStore(name = "sources")

/** 没有 TVBox 配置、只有 Conflux 扩展时使用的虚拟配置地址。 */
private const val VIRTUAL_URL = "conflux://local"

class SourceRepository(
    private val context: Context,
    private val okHttp: OkHttpClient,
    private val scope: CoroutineScope,
    /** 站点是否有可用实现（[VodProviders.isSupported]）。 */
    private val isSupported: (Site) -> Boolean,
    /** CatVodOpen Node 源（`index.js.md5`）的加载器；为 null 时这类地址按普通配置处理。 */
    nodeSources: ConfigFetcher.NodeConfigSource? = null,
    /** 额外站点（Conflux 扩展包）：并进当前配置的 sites[]，用户切换扩展后由 [virtualSiteChanges] 触发重发。 */
    private val virtualSites: () -> List<Site> = { emptyList() },
    private val virtualSiteChanges: Flow<Unit>? = null,
) {
    private val localContent = AndroidLocalContentReader(context)
    // assets:// 配置从 APK 内置资源读取（设计稿 S01，规范 §3.1.1）
    private val fetcher = ConfigFetcher(
        okHttp,
        assets = { path -> runCatching { context.assets.open(path).use { it.readBytes() } }.getOrNull() },
        localContent = localContent::read,
        nodes = nodeSources,
    )
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val cacheDir = File(context.filesDir, "config")
    private val prefs = VodPrefs(context)
    private val meta = VodExtrasDatabase.get(context).configMeta()
    private val health = VodExtrasDatabase.get(context).health()

    private object Keys {
        val subscriptions = stringPreferencesKey("subscriptions")
        /** 正在使用的配置地址：可能是某条订阅，也可能是多仓里选中的那条线路。 */
        val activeUrl = stringPreferencesKey("active_url")
        /** 正在使用的订阅（用户添加的那个地址）。 */
        val activeSubscription = stringPreferencesKey("active_subscription")
        val activeSiteKey = stringPreferencesKey("active_site")
    }

    val subscriptions: Flow<List<Subscription>> = context.sourceStore.data.map { prefs ->
        prefs[Keys.subscriptions]?.let { runCatching { json.decodeFromString(ListSerializer(Subscription.serializer()), it) }.getOrNull() }.orEmpty()
            .distinctBy { it.url }
    }
    val activeUrl: Flow<String?> = context.sourceStore.data.map { it[Keys.activeUrl] }
    val activeSubscription: Flow<String?> = context.sourceStore.data.map { it[Keys.activeSubscription] ?: it[Keys.activeUrl] }
    val activeSiteKey: Flow<String?> = context.sourceStore.data.map { it[Keys.activeSiteKey] }

    /** 每个订阅的加载记录：更新时间、站点数、失败原因、线路（设计稿 S05 仓库卡片）。 */
    val metas: Flow<Map<String, ConfigMeta>> = meta.observe().map { list -> list.associateBy { it.url } }

    private val _state = MutableStateFlow<ConfigState>(ConfigState.Empty)
    val state: StateFlow<ConfigState> = _state.asStateFlow()

    /** 冷启动读完缓存前为 false：界面在这之前只画品牌闪屏，避免欢迎页一闪而过。 */
    private val _restored = MutableStateFlow(false)
    val restored: StateFlow<Boolean> = _restored.asStateFlow()

    /** 正在进行的加载步骤（设计稿 S01）；空闲时为 null。 */
    private val _progress = MutableStateFlow<LoadProgress?>(null)
    val progress: StateFlow<LoadProgress?> = _progress.asStateFlow()

    /** 最近一次失败（当前订阅）；成功后清空。 */
    private val _failure = MutableStateFlow<LoadFailure?>(null)
    val failure: StateFlow<LoadFailure?> = _failure.asStateFlow()

    /** 一次性提示：线路回退、刷新后站点增减（首页用 Snackbar 显示）。 */
    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private var loadJob: Job? = null

    init {
        // 冷启动：先用上次成功的缓存把界面立起来，再在后台刷新
        scope.launch {
            val url = activeUrl.first()
            if (url == null) {
                // 没有 TVBox 配置时，装好的 Conflux 扩展也能直接作为片源使用
                val extra = runCatching { virtualSites() }.getOrDefault(emptyList())
                if (extra.isNotEmpty()) _state.value = ConfigState.Ready(VIRTUAL_URL, TvBoxConfig(sites = extra), fromCache = false)
                _restored.value = true
                return@launch
            }
            val subUrl = activeSubscription.first() ?: url
            val lines = linesOf(subUrl)
            readCache(url)?.let { _state.value = ConfigState.Ready(url, withVirtualSites(it), fromCache = true, subscriptionUrl = subUrl, lines = lines) }
            _restored.value = true
            val sub = subscriptions.first().firstOrNull { it.url == subUrl } ?: Subscription(defaultName(subUrl), subUrl)
            launchLoad { refreshActive(sub, url) }
        }
        // Conflux 装了 / 删了扩展包：把新的虚拟站点并进当前配置，首页和搜索立即能看到
        virtualSiteChanges?.let { changes ->
            scope.launch {
                changes.collect {
                    _state.value = when (val s = _state.value) {
                        is ConfigState.Ready -> {
                            val cfg = withVirtualSites(s.config)
                            if (s.url == VIRTUAL_URL && cfg.sites.isEmpty()) ConfigState.Empty else s.copy(config = cfg)
                        }
                        ConfigState.Empty -> {
                            val extra = runCatching { virtualSites() }.getOrDefault(emptyList())
                            if (extra.isEmpty()) ConfigState.Empty else ConfigState.Ready(VIRTUAL_URL, TvBoxConfig(sites = extra), fromCache = false)
                        }
                        else -> s
                    }
                }
            }
        }
    }

    /** Conflux 虚拟站点每次都按当前安装列表重算；先去掉旧的 `conflux:` 站点，避免重复。 */
    private fun withVirtualSites(config: TvBoxConfig): TvBoxConfig {
        val extra = runCatching { virtualSites() }.getOrDefault(emptyList())
        if (extra.isEmpty() && config.sites.none { it.key.startsWith("conflux:") }) return config
        val base = config.sites.filterNot { it.key.startsWith("conflux:") }
        return config.copy(sites = base + extra)
    }

    // ------------------------------------------------------------------------------- 订阅增删改

    suspend fun addSubscription(name: String, url: String) {
        val clean = url.trim()
        val sub = Subscription(name.trim().ifEmpty { defaultName(clean) }, clean)
        val current = subscriptions.first()
        saveSubscriptions(current.filterNot { it.url == clean } + sub)
        prefs.rememberConfig(clean, sub.name)
        select(sub)
    }

    /** 改名或改地址（设计稿 S05）；改了正在用的订阅的地址时重新加载。 */
    suspend fun updateSubscription(old: Subscription, name: String, url: String) {
        val clean = url.trim().ifEmpty { old.url }
        val next = Subscription(name.trim().ifEmpty { defaultName(clean) }, clean)
        val current = subscriptions.first()
        val mapped = current.map { if (it.url == old.url) next else it }
        // 改成别的订阅已在用的地址：保留刚改的这条，丢掉旧的重复项，列表按 url 作 Lazy key 不能重复
        val deduped = if (clean != old.url && current.any { it.url == old.url }) mapped.filter { it === next || it.url != clean } else mapped
        saveSubscriptions(deduped)
        val wasActive = activeSubscription.first() == old.url
        if (clean != old.url) {
            meta.delete(old.url)
            prefs.setDepotLine(old.url, null)
            if (wasActive) select(next)
        }
    }

    suspend fun removeSubscription(sub: Subscription) {
        saveSubscriptions(subscriptions.first().filterNot { it.url == sub.url })
        if (activeSubscription.first() == sub.url) {
            context.sourceStore.edit { it.remove(Keys.activeUrl); it.remove(Keys.activeSubscription); it.remove(Keys.activeSiteKey) }
            loadJob?.cancel()
            _progress.value = null
            _failure.value = null
            _state.value = ConfigState.Empty
        }
        clearCacheFiles(sub.url)
        meta.delete(sub.url)
        prefs.setDepotLine(sub.url, null)
    }

    /** 从备份或文件导入配置地址：只加进列表，不切换；返回新加的个数。 */
    suspend fun importSubscriptions(list: List<Subscription>): Int {
        val current = subscriptions.first()
        val fresh = list.filter { s -> s.url.isNotBlank() && current.none { it.url == s.url.trim() } }
            .map { Subscription(it.name.trim().ifEmpty { defaultName(it.url.trim()) }, it.url.trim()) }
            .distinctBy { it.url }
        if (fresh.isNotEmpty()) saveSubscriptions(current + fresh)
        return fresh.size
    }

    /** 拖动排序后整体保存。 */
    suspend fun reorder(list: List<Subscription>) = saveSubscriptions(list)

    // ------------------------------------------------------------------------------- 加载

    /** 切换到某条订阅：多仓订阅按「记住的线路 → 其余线路」取第一个能加载的。 */
    fun select(sub: Subscription) {
        launchLoad { loadSubscription(sub, preferredLine = null, background = false) }
    }

    /** 多仓订阅里手动换线路：记住选择，下次启动直接用它。 */
    fun selectLine(sub: Subscription, line: Depot) {
        launchLoad {
            prefs.setDepotLine(sub.url, line.url)
            loadSubscription(sub, preferredLine = line.url, background = false)
        }
    }

    /** 兼容旧接口：在当前订阅里选一条线路。 */
    fun selectDepot(depot: Depot) {
        scope.launch {
            val subUrl = activeSubscription.first() ?: (state.value as? ConfigState.Depots)?.subscription?.url ?: depot.url
            val sub = subscriptions.first().firstOrNull { it.url == subUrl } ?: Subscription(defaultName(subUrl), subUrl)
            selectLine(sub, depot)
        }
    }

    /** 重新加载当前配置；失败时保留正在用的配置（设计稿 S05「失败也能用」）。 */
    fun reload() {
        val s = _state.value
        // 虚拟配置（只有 Conflux 扩展）没有可刷新的地址
        if (s is ConfigState.Ready && s.url == VIRTUAL_URL) return
        val subUrl = when (s) {
            is ConfigState.Ready -> s.subscriptionUrl
            is ConfigState.Failed -> s.url
            is ConfigState.Loading -> return
            is ConfigState.Depots -> s.subscription.url
            ConfigState.Empty -> null
        } ?: return
        launchLoad {
            val sub = subscriptions.first().firstOrNull { it.url == subUrl } ?: Subscription(defaultName(subUrl), subUrl)
            if (s is ConfigState.Ready) refreshActive(sub, s.url) else loadSubscription(sub, preferredLine = null, background = false)
        }
    }

    /** 刷新任意一条订阅：正在用的走 [reload]，其余只更新缓存与加载记录，不切换。 */
    suspend fun refresh(sub: Subscription): Result<Unit> {
        val active = (_state.value as? ConfigState.Ready)?.subscriptionUrl ?: activeSubscription.first()
        if (active == sub.url) {
            reload()
            return Result.success(Unit)
        }
        return runCatching {
            val f = fetcher.fetch(sub.url)
            when (val doc = f.doc) {
                is ConfigDocument.Single -> {
                    writeCache(sub.url, doc.config, f.text)
                    recordSuccess(sub.url, doc.config, f, emptyList(), null)
                }
                is ConfigDocument.Depots -> {
                    val line = prefs.depotLines.first()[sub.url]?.let { u -> doc.depots.firstOrNull { it.url == u } } ?: doc.depots.first()
                    val lf = fetcher.fetch(line.url)
                    val cfg = (lf.doc as? ConfigDocument.Single)?.config ?: throw ConfigLoadException("线路「${line.name}」仍是多仓订阅")
                    writeCache(line.url, cfg, lf.text)
                    recordSuccess(sub.url, cfg, lf, doc.depots, line.url)
                }
            }
        }.onFailure { e -> if (e is CancellationException) throw e; recordFailure(sub.url, e.message ?: "加载失败") }
    }

    /** 冷启动失败时「先用上次成功的缓存继续」（设计稿 S01 / S20）。 */
    fun useCache(): Boolean {
        val fail = _failure.value ?: return false
        scope.launch {
            val subUrl = fail.url
            val lineUrl = meta.get(subUrl)?.activeLine ?: subUrl
            val cfg = readCache(lineUrl) ?: readCache(subUrl) ?: return@launch
            _state.value = ConfigState.Ready(lineUrl, withVirtualSites(cfg), fromCache = true, subscriptionUrl = subUrl, lines = linesOf(subUrl))
            _progress.value = null
        }
        return true
    }

    suspend fun hasCache(subUrl: String): Boolean = withContext(Dispatchers.IO) {
        val line = meta.get(subUrl)?.activeLine
        (line != null && cacheFile(line).isFile) || cacheFile(subUrl).isFile
    }

    /** 清除这条订阅的配置缓存（不影响正在用的内存状态）。 */
    suspend fun clearCache(sub: Subscription) {
        clearCacheFiles(sub.url)
        linesOf(sub.url).forEach { clearCacheFiles(it.url) }
    }

    /** 解密并补全路径后的原文（设计稿 S05「原始配置」）；没有缓存时现下载一份。 */
    suspend fun rawText(url: String): Result<String> = withContext(Dispatchers.IO) {
        val f = rawFile(url)
        if (f.isFile) return@withContext Result.success(f.readText())
        runCatching { fetcher.fetch(url).text }
    }

    /** 预检：下载并试解析，不改变当前状态（设计稿 S02）。 */
    suspend fun preview(url: String): ConfigPreview {
        val start = System.currentTimeMillis()
        return try {
            val f = fetcher.fetch(url)
            when (val doc = f.doc) {
                is ConfigDocument.Depots -> ConfigPreview(url, System.currentTimeMillis() - start, lines = doc.depots, decodeKind = f.decodeKind)
                is ConfigDocument.Single -> ConfigPreview(
                    url, System.currentTimeMillis() - start,
                    siteCount = doc.config.sites.size, liveCount = doc.config.lives.size, parseCount = doc.config.parses.size,
                    spider = doc.config.spider?.substringBefore(';')?.substringAfterLast('/'), decodeKind = f.decodeKind,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val c = e as? ConfigLoadException
            ConfigPreview(
                url, System.currentTimeMillis() - start, error = e.message ?: "加载失败",
                needsKey = c?.needsKey == true, localDenied = c?.localDenied == true,
            )
        }
    }

    /** 线路测速（设计稿 S04 / S05）：并发下载每条线路，结果写进测速表。 */
    suspend fun testLines(lines: List<Depot>) = coroutineScope {
        lines.map { line ->
            async(Dispatchers.IO) {
                val start = System.currentTimeMillis()
                val ok = withTimeoutOrNull(15_000) { runCatching { fetcher.fetch(line.url) }.isSuccess } ?: false
                val elapsed = System.currentTimeMillis() - start
                health.upsert(Health(LINES_KEY, line.url, elapsed, ok, if (ok) null else if (elapsed >= 15_000) "超时" else "失败", System.currentTimeMillis()))
            }
        }.awaitAll()
    }

    val lineHealth: Flow<Map<String, Health>> = health.observe(LINES_KEY).map { list -> list.associateBy { it.target } }

    suspend fun setActiveSite(key: String) {
        context.sourceStore.edit { it[Keys.activeSiteKey] = key }
        prefs.touchSite(key)
    }

    /** 当前站点：记住的那个，失效时退回第一个能用的。 */
    fun pickSite(config: TvBoxConfig, remembered: String?): Site? {
        val visible = config.sites.filter { it.hide != 1 }
        return visible.firstOrNull { it.key == remembered && isSupported(it) }
            ?: visible.firstOrNull { isSupported(it) }
    }

    // ------------------------------------------------------------------------------- 内部

    private fun launchLoad(block: suspend () -> Unit) {
        loadJob?.cancel()
        loadJob = scope.launch {
            try {
                block()
            } finally {
                _progress.value = null
            }
        }
    }

    /** 后台刷新正在用的配置：只试当前线路，失败保留缓存。 */
    private suspend fun refreshActive(sub: Subscription, lineUrl: String) {
        val lines = linesOf(sub.url)
        val title = titleOf(sub, lines.firstOrNull { it.url == lineUrl })
        val before = (_state.value as? ConfigState.Ready)?.config
        try {
            val f = fetchWithProgress(lineUrl, title)
            val cfg = when (val doc = f.doc) {
                is ConfigDocument.Single -> doc.config
                is ConfigDocument.Depots -> {
                    // 订阅本身从单仓变成了多仓：按多仓重新走一遍
                    loadSubscription(sub, preferredLine = null, background = true)
                    return
                }
            }
            apply(sub, lineUrl, cfg, f, lines, background = true)
            if (before != null) {
                val old = before.sites.map { it.key }.toSet()
                val now = cfg.sites.map { it.key }.toSet()
                val added = (now - old).size
                val removed = (old - now).size
                if (added > 0 || removed > 0) {
                    _events.tryEmit("配置已更新：" + listOfNotNull(added.takeIf { it > 0 }?.let { "新增 $it 个站点" }, removed.takeIf { it > 0 }?.let { "移除 $it 个站点" }).joinToString("，"))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordFailure(sub.url, e.message ?: "加载失败")
            if (_state.value !is ConfigState.Ready) {
                _failure.value = failureOf(sub.url, title, e)
                _state.value = ConfigState.Failed(sub.url, e.message ?: "配置加载失败")
            }
        }
    }

    private suspend fun loadSubscription(sub: Subscription, preferredLine: String?, background: Boolean) {
        val current = _state.value as? ConfigState.Ready
        if (!background && current?.subscriptionUrl != sub.url) _state.value = ConfigState.Loading(sub.url)
        _failure.value = null
        val title = sub.name
        val first = try {
            fetchWithProgress(sub.url, title)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(sub, title, e, keep = background || current?.subscriptionUrl == sub.url)
            return
        }
        when (val doc = first.doc) {
            is ConfigDocument.Single -> apply(sub, sub.url, doc.config, first, emptyList(), background)
            is ConfigDocument.Depots -> loadLines(sub, doc.depots, preferredLine, background, depth = 1)
        }
    }

    private suspend fun loadLines(sub: Subscription, lines: List<Depot>, preferredLine: String?, background: Boolean, depth: Int) {
        val remembered = preferredLine ?: prefs.depotLines.first()[sub.url]
        val ordered = lines.sortedBy { if (it.url == remembered) 0 else 1 }
        var lastError: Exception? = null
        val failedNames = ArrayList<String>()
        val reasons = ArrayList<String>()
        for (line in ordered) {
            val title = titleOf(sub, line)
            val start = System.currentTimeMillis()
            try {
                val f = fetchWithProgress(line.url, title, note = failedNames.takeIf { it.isNotEmpty() }?.let { "${it.joinToString("、")} 不可用，正在试「${line.name}」" })
                health.upsert(Health(LINES_KEY, line.url, System.currentTimeMillis() - start, true, null, System.currentTimeMillis()))
                when (val doc = f.doc) {
                    is ConfigDocument.Single -> {
                        apply(sub, line.url, doc.config, f, lines, background)
                        if (failedNames.isNotEmpty()) _events.tryEmit("${failedNames.joinToString("、")} 不可用，已改用「${line.name}」")
                        return
                    }
                    is ConfigDocument.Depots -> if (depth < MAX_DEPOT_DEPTH) {
                        loadLines(sub, doc.depots, null, background, depth + 1)
                        return
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("SourceRepository", "line ${line.name} (${line.url}) failed", e)
                lastError = e
                failedNames += line.name
                reasons += "${line.name}：${e.message ?: e.javaClass.simpleName}"
                health.upsert(Health(LINES_KEY, line.url, System.currentTimeMillis() - start, false, e.message, System.currentTimeMillis()))
            }
        }
        val current = _state.value as? ConfigState.Ready
        // 多条线路都失败时把每条的原因都写出来，否则只看得到最后一条
        val error = when {
            lastError == null -> ConfigLoadException("多仓订阅里没有能加载的线路")
            reasons.size > 1 -> ConfigLoadException("${reasons.size} 条线路都加载失败：" + reasons.joinToString("；"), httpCode = (lastError as? ConfigLoadException)?.httpCode, cause = lastError)
            else -> lastError
        }
        fail(sub, sub.name, error, keep = background || current?.subscriptionUrl == sub.url)
    }

    private suspend fun fail(sub: Subscription, title: String, e: Exception, keep: Boolean) {
        recordFailure(sub.url, e.message ?: "加载失败")
        val current = _state.value as? ConfigState.Ready
        if (keep && current != null) {
            _events.tryEmit("「${sub.name}」刷新失败，继续用之前的配置")
            return
        }
        _failure.value = failureOf(sub.url, title, e)
        _state.value = ConfigState.Failed(sub.url, e.message ?: "配置加载失败")
    }

    private fun failureOf(url: String, title: String, e: Exception): LoadFailure {
        val c = e as? ConfigLoadException
        return LoadFailure(
            url = url, title = title, message = e.message ?: "配置加载失败", httpCode = c?.httpCode,
            text = c?.text, line = c?.line, column = c?.column, decodeKind = c?.decodeKind, needsKey = c?.needsKey == true,
            localDenied = c?.localDenied == true, elapsedMs = 0,
        )
    }

    private suspend fun fetchWithProgress(url: String, title: String, note: String? = null): ConfigFetcher.Fetched {
        // 步骤按设计稿 S01 的顺序排列：「合并外部规则」「爬虫包」「直播源与壁纸」按配置内容出现
        val steps = LinkedHashMap<String, LoadStep>()
        STEP_LABELS.forEach { steps[it] = LoadStep(it, LoadStep.Status.WAITING) }
        fun publish() {
            val ordered = steps.values.sortedBy { stepOrder(it.label) }
            _progress.value = LoadProgress(url, title, ordered, note)
        }
        publish()
        val f = fetcher.fetch(url) { _, step ->
            steps[step.label] = step
            publish()
        }
        val cfg = (f.doc as? ConfigDocument.Single)?.config
        if (cfg != null) {
            // 爬虫包：校验本地缓存的 md5 与缓存年龄，让用户在加载页就能看到结果（设计稿 S01）
            cfg.spider?.let { spec ->
                val step = jarStep(spec)
                steps[step.label] = step
            }
            val supported = cfg.sites.count { it.hide != 1 && isSupported(it) }
            steps[PREPARE] = LoadStep(PREPARE, LoadStep.Status.DONE, "可用 $supported / ${cfg.sites.size}")
            steps[FINAL] = LoadStep(FINAL, LoadStep.Status.DONE, finalDetail(cfg))
        } else {
            steps.remove(PREPARE)
        }
        publish()
        return f
    }

    /** 爬虫包步骤：读本地缓存判断 md5 是否一致 / 是否超过一周（设计稿 S01，规范 §4.3.2.1）。 */
    private suspend fun jarStep(spec: String): LoadStep = withContext(Dispatchers.IO) {
        val parsed = SpiderSpecs.parseJar(spec)
        val name = parsed.source.substringAfterLast('/').ifBlank { "爬虫包" }
        val file = File(context.filesDir, "spider/jar/${parsed.cacheName}")
        val detail = when {
            !file.isFile || file.length() == 0L -> "未缓存，首次使用时下载"
            parsed.md5.startsWith("http://", true) || parsed.md5.startsWith("https://", true) -> "已缓存，md5 地址用时校验"
            parsed.md5.isEmpty() -> {
                val days = ((System.currentTimeMillis() - file.lastModified()) / 86_400_000L).coerceAtLeast(0)
                if (days >= 7) "无 md5，缓存 $days 天已过期" else "无 md5，缓存 $days 天"
            }
            else -> {
                val same = runCatching { SpiderSpecs.md5Hex(file).equals(parsed.md5, ignoreCase = true) }.getOrDefault(false)
                if (same) "md5 一致，用缓存" else "md5 不一致，首次使用时重新下载"
            }
        }
        LoadStep("$JAR $name", LoadStep.Status.DONE, detail)
    }

    /** 直播源与壁纸步骤的结果（设计稿 S01）；壁纸在首页按需下载并缓存。 */
    private fun finalDetail(cfg: TvBoxConfig): String {
        val walls = cfg.wallpapers.size.takeIf { it > 0 } ?: cfg.wallpaper?.let { 1 } ?: 0
        val parts = ArrayList<String>(2)
        if (cfg.lives.isNotEmpty()) parts += "${cfg.lives.size} 个直播源"
        if (walls > 0) parts += "$walls 张壁纸（按需缓存）"
        return if (parts.isEmpty()) "没有直播源与壁纸" else parts.joinToString("，")
    }

    /** 设计稿 S01 的步骤顺序；未知步骤排在最后。 */
    private fun stepOrder(label: String): Int = when {
        label == "下载配置" -> 0
        label == "解密" -> 1
        label == "解析" -> 2
        label == "合并外部规则" -> 3
        label.startsWith(JAR) -> 4
        label == PREPARE -> 5
        label == FINAL -> 6
        else -> 9
    }

    private suspend fun apply(sub: Subscription, url: String, config: TvBoxConfig, f: ConfigFetcher.Fetched, lines: List<Depot>, background: Boolean) {
        context.sourceStore.edit { it[Keys.activeUrl] = url; it[Keys.activeSubscription] = sub.url }
        writeCache(url, config, f.text)
        recordSuccess(sub.url, config, f, lines, url.takeIf { lines.isNotEmpty() })
        _failure.value = null
        _state.value = ConfigState.Ready(url, withVirtualSites(config), fromCache = false, subscriptionUrl = sub.url, lines = lines)
        if (!background) prefs.rememberConfig(sub.url, sub.name)
    }

    private suspend fun recordSuccess(subUrl: String, config: TvBoxConfig, f: ConfigFetcher.Fetched, lines: List<Depot>, activeLine: String?) {
        meta.upsert(
            ConfigMeta(
                url = subUrl, lastSuccess = System.currentTimeMillis(),
                siteCount = config.sites.size, liveCount = config.lives.size, parseCount = config.parses.size,
                hasSpider = config.spider != null || config.sites.any { !it.jar.isNullOrBlank() },
                sizeBytes = f.sizeBytes, elapsedMs = f.elapsedMs, lastError = null, lastErrorAt = 0,
                linesJson = json.encodeToString(ListSerializer(LineJson.serializer()), lines.map { LineJson(it.name, it.url) }),
                activeLine = activeLine,
            ),
        )
    }

    private suspend fun recordFailure(subUrl: String, message: String) {
        val old = meta.get(subUrl) ?: ConfigMeta(subUrl)
        meta.upsert(old.copy(lastError = message, lastErrorAt = System.currentTimeMillis()))
    }

    suspend fun linesOf(subUrl: String): List<Depot> = meta.get(subUrl)?.linesJson?.let { decodeLines(it) }.orEmpty()

    fun decodeLines(text: String): List<Depot> =
        runCatching { json.decodeFromString(ListSerializer(LineJson.serializer()), text) }.getOrNull().orEmpty()
            .map { Depot(it.name, it.url) }.distinctBy { it.url }

    private fun titleOf(sub: Subscription, line: Depot?): String = if (line == null) sub.name else "${sub.name} ${line.name}"

    private suspend fun saveSubscriptions(list: List<Subscription>) {
        context.sourceStore.edit {
            it[Keys.subscriptions] = json.encodeToString(ListSerializer(Subscription.serializer()), list.distinctBy { it.url })
        }
    }

    private fun cacheFile(url: String) = File(cacheDir, sha1(url) + ".json")
    private fun rawFile(url: String) = File(cacheDir, sha1(url) + ".txt")

    private suspend fun clearCacheFiles(url: String) = withContext(Dispatchers.IO) {
        cacheFile(url).delete()
        rawFile(url).delete()
    }

    private suspend fun readCache(url: String): TvBoxConfig? = withContext(Dispatchers.IO) {
        val f = cacheFile(url)
        if (!f.isFile) null else runCatching { json.decodeFromString(TvBoxConfig.serializer(), f.readText()) }.getOrNull()
    }

    private suspend fun writeCache(url: String, config: TvBoxConfig, text: String) = withContext(Dispatchers.IO) {
        runCatching {
            cacheDir.mkdirs()
            cacheFile(url).writeText(json.encodeToString(TvBoxConfig.serializer(), config))
            rawFile(url).writeText(text)
        }
    }

    companion object {
        /** 测速表里线路的 configKey。 */
        const val LINES_KEY = "#lines"
        private const val MAX_DEPOT_DEPTH = 8
        private const val PREPARE = "准备站点"
        private const val JAR = "爬虫包"
        private const val FINAL = "直播源与壁纸"
        private val STEP_LABELS = listOf("下载配置", "解密", "解析", PREPARE)

        fun defaultName(url: String): String =
            runCatching { java.net.URI(url.substringBefore(";pk;").trim()).host }.getOrNull()?.removePrefix("www.")
                ?: url.substringBefore(";pk;").substringAfterLast('/').substringBeforeLast('.').ifBlank { "配置" }

        private fun sha1(s: String): String =
            MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
