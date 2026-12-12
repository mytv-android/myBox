package com.github.mytv.box.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.SingletonImageLoader
import com.github.mytv.box.AppContainer
import com.github.mytv.box.BuildConfig
import com.github.mytv.box.component.ComponentStatus
import com.github.mytv.box.component.RuntimeComponent
import com.github.mytv.box.data.AppSettings
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.data.ParseStat
import com.github.mytv.box.data.DEFAULT_VIDEO_TAG_GROUPS
import com.github.mytv.box.data.PlayerSettings
import com.github.mytv.box.data.Subscription
import com.github.mytv.box.data.VideoTagGroup
import com.github.mytv.box.data.VideoTagState
import com.github.mytv.box.data.UserLive
import com.github.mytv.box.diag.AppLog
import com.github.mytv.box.tvbox.TvBoxConfig
import com.github.mytv.box.ui.remote.RemoteConfig
import com.github.mytv.box.update.UpdateUiState
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 缓存与存储的一项（设计稿 S18「数据」）。[size] 为 null 表示还在算。 */
data class StorageEntry(val id: String, val title: String, val description: String, val size: Long?, val clearable: Boolean = true)

/** 设置页的全部状态。 */
data class SettingsUiState(
    val app: AppSettings = AppSettings(),
    val player: PlayerSettings = PlayerSettings(),
    val config: ConfigState = ConfigState.Empty,
    val subscription: Subscription? = null,
    val userLives: List<UserLive> = emptyList(),
    val parseStats: Map<String, ParseStat> = emptyMap(),
    val searchGrid: Boolean = true,
    val fastSearch: Boolean = false,
    val searchSites: Int = 0,
    val update: UpdateUiState = UpdateUiState.Idle,
    val storage: List<StorageEntry> = emptyList(),
    /** 同步状态一句话（设置 › 数据 › 同步 的当前值）；null = 没开同步。 */
    val syncSummary: String? = null,
    /** 手机推送 / 管理网页「设为直播源」的直播地址（`live_api_url`）：设了就替换配置里的直播源。 */
    val liveApiUrl: String? = null,
    /** 远程管理里的接收设置（DLNA 投屏接收、本机名称、局域网访问），设置页只显示、点进远程管理再改。 */
    val remote: RemoteConfig = RemoteConfig(),
    /** 运行组件（Python 运行时、BT 引擎、JS 引擎、FSPlayer 播放内核）的安装与下载状态。 */
    val components: List<ComponentStatus> = emptyList(),
    /** 配置 `ijk` 选项组里选中的组名（设计稿 S18）；空 = 配置没有提供或还没选过。 */
    val ijkGroup: String = "",
    /** 视频标签目录（badges-noframe.json）的加载状态。 */
    val videoTags: VideoTagState = VideoTagState(),
) {
    val readyConfig: TvBoxConfig? get() = (config as? ConfigState.Ready)?.config

    /** 设置页要列的分组：配置加载好了用配置的，否则用内置的 15 组 + 硬件解码。 */
    val tagGroups: List<VideoTagGroup>
        get() = videoTags.catalog.groups.ifEmpty { DEFAULT_VIDEO_TAG_GROUPS }

    val snapshot: SettingsSnapshot
        get() {
            val ready = config as? ConfigState.Ready
            val cfg = ready?.config
            val lineName = ready?.lines?.takeIf { it.size > 1 }?.firstOrNull { it.url == ready.url }?.name
            return SettingsSnapshot(
                app = app,
                player = player,
                configName = subscription?.name?.takeIf { it.isNotBlank() } ?: ready?.let { r -> r.subscriptionUrl.substringAfter("://").substringBefore('/') },
                lineName = lineName,
                configLoading = config is ConfigState.Loading,
                siteCount = cfg?.sites?.size ?: 0,
                liveNames = cfg?.lives.orEmpty().map { it.name.ifBlank { "直播" } } + userLives.map { it.name },
                parseNames = cfg?.parses.orEmpty().map { it.name },
                hostsCount = cfg?.hosts?.size ?: 0,
                configProxyRules = cfg?.proxy?.size ?: 0,
                searchGrid = searchGrid,
                fastSearch = fastSearch,
                searchSites = searchSites,
                versionName = BuildConfig.VERSION_NAME,
                versionCode = BuildConfig.VERSION_CODE,
                hasUpdate = update is UpdateUiState.Available || update is UpdateUiState.ReadyToInstall,
                syncSummary = syncSummary,
                sitesWithPlayer = cfg?.sites?.count { it.playerType >= 0 } ?: 0,
            )
        }
}

class SettingsViewModel(val container: AppContainer, private val context: Context) : ViewModel() {
    private val storage = MutableStateFlow<List<StorageEntry>>(emptyList())

    /** 配置 ijk 解码选项组的选择：不随同步走（跟播放内核有关），存在本机。 */
    private val ijkPrefs = context.getSharedPreferences("ijk_decode", Context.MODE_PRIVATE)
    private val ijkGroup = MutableStateFlow(ijkPrefs.getString(KEY_IJK_GROUP, "").orEmpty())

    private val base = combine(
        container.settings.settings,
        container.playerSettings.settings,
        container.sources.state,
        container.sources.subscriptions,
        container.sources.activeSubscription,
    ) { app, player, config, subs, activeSub ->
        SettingsUiState(app = app, player = player, config = config, subscription = subs.firstOrNull { it.url == activeSub })
    }

    private val extras = combine(
        container.userLives.lives,
        container.parseStats.stats,
        container.vodPrefs.searchGrid,
        container.vodPrefs.fastSearch,
        container.sites,
    ) { lives, stats, grid, fast, sites ->
        Extras(lives, stats, grid, fast, sites.searchable.size)
    }

    private data class Extras(val lives: List<UserLive>, val stats: Map<String, ParseStat>, val grid: Boolean, val fast: Boolean, val searchSites: Int)

    private val devices = combine(
        container.sync.summary,
        container.liveApi.url,
        container.remote.config,
        container.components.status,
    ) { sync, liveApi, remote, components ->
        Devices(sync, liveApi, remote, components)
    }

    private data class Devices(val sync: String?, val liveApi: String?, val remote: RemoteConfig, val components: List<ComponentStatus>)

    val state: StateFlow<SettingsUiState> = combine(base, extras, container.updates.state, storage, devices) { b, e, update, st, d ->
        b.copy(
            userLives = e.lives, parseStats = e.stats, searchGrid = e.grid, fastSearch = e.fast,
            searchSites = e.searchSites, update = update, storage = st,
            syncSummary = d.sync, liveApiUrl = d.liveApi, remote = d.remote, components = d.components,
        )
    }.combine(ijkGroup) { s, g -> s.copy(ijkGroup = g) }
        .combine(container.videoTags.state) { s, tags -> s.copy(videoTags = tags) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    /** 记住配置 ijk 选项组的选择（只在本机，跟播放内核有关，不同步）。 */
    fun setIjkGroup(name: String) {
        ijkGroup.value = name
        ijkPrefs.edit().putString(KEY_IJK_GROUP, name).apply()
    }

    init {
        // 运行组件的清单：打开设置时取一次（十分钟内取过就不取），好显示「有更新」和下载大小
        viewModelScope.launch { container.components.refreshIfStale() }
        // 视频标签：进设置页先亮缓存，再后台拉最新
        viewModelScope.launch {
            val url = container.playerSettings.settings.first().videoTags.configUrl
            container.videoTags.ensureLoaded(url)
        }
    }

    /** 删除运行组件；本进程已经加载的删不掉（对话框里也不给删）。 */
    fun deleteComponent(component: RuntimeComponent) = launch { components.delete(component) }

    /** 设置项里的动作：都在 ViewModel 作用域里跑，离开页面也会做完。 */
    fun launch(block: suspend AppContainer.() -> Unit) {
        viewModelScope.launch {
            runCatching { container.block() }.onFailure { AppLog.w("Settings", "保存设置失败", it) }
        }
    }

    /** 恢复本组默认（设计稿 S18：每组底部一个，没有全局一键重置）。 */
    fun reset(group: SettingsGroup) = launch {
        when (group) {
            SettingsGroup.Sources -> settings.resetSourcesGroup()
            SettingsGroup.Playback -> playerSettings.resetPlayback()
            SettingsGroup.VideoTags -> playerSettings.resetVideoTags()
            SettingsGroup.Parse -> playerSettings.resetParse()
            SettingsGroup.Live -> { playerSettings.resetLive(); settings.resetLiveGroup() }
            SettingsGroup.Subtitle -> playerSettings.resetSubtitleDanmaku()
            SettingsGroup.Network -> settings.resetNetwork()
            SettingsGroup.Appearance -> settings.resetAppearance()
            SettingsGroup.Search -> { vodPrefs.setSearchGrid(true); vodPrefs.setFastSearch(false) }
            SettingsGroup.Library -> Unit
            SettingsGroup.Data -> settings.resetDataGroup()
            SettingsGroup.About -> settings.resetAboutGroup()
        }
    }

    // ---- 缓存与存储 ----

    private val imageLoader get() = SingletonImageLoader.get(context)
    private val spiderDir get() = File(context.filesDir, "spider")
    private val subtitleDir get() = File(context.cacheDir, "subtitles")
    private val updateDir get() = File(context.cacheDir, "updates")

    fun refreshStorage() {
        viewModelScope.launch {
            storage.value = withContext(Dispatchers.IO) { measure() }
        }
    }

    private fun measure(): List<StorageEntry> = listOf(
        StorageEntry("http", "网络缓存", "配置、接口返回的数据", runCatching { container.okHttp.cache?.size() ?: 0L }.getOrDefault(0L)),
        StorageEntry("image", "图片缓存", "海报、台标、封面", runCatching { imageLoader.diskCache?.size ?: 0L }.getOrDefault(0L)),
        StorageEntry("torrent", "BT 缓存", "磁力和种子边下边播的数据", runCatching { container.torrent.cacheSize() }.getOrDefault(0L)),
        StorageEntry("spider", "爬虫缓存", "jar、JS 和 Python 爬虫文件，用到时重新下载", dirSize(spiderDir)),
        StorageEntry("subtitle", "字幕缓存", "下载过的外挂字幕", dirSize(subtitleDir)),
        StorageEntry("update", "更新安装包", "下载过的新版本安装包", dirSize(updateDir)),
        StorageEntry("downloads", "离线缓存的视频", "在「下载」里逐个管理", runCatching { dirSize(container.downloads.root) }.getOrDefault(0L), clearable = false),
    )

    fun clearStorage(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    when (id) {
                        "http" -> container.okHttp.cache?.evictAll()
                        "image" -> { imageLoader.diskCache?.clear(); imageLoader.memoryCache?.clear() }
                        "torrent" -> container.torrent.clearCache(0)
                        "spider" -> { container.spiders.destroyAll(); spiderDir.listFiles()?.forEach { it.deleteRecursively() } }
                        "subtitle" -> subtitleDir.listFiles()?.forEach { it.deleteRecursively() }
                        "update" -> updateDir.listFiles()?.forEach { it.deleteRecursively() }
                    }
                }.onFailure { AppLog.w("Settings", "清理缓存失败：$id", it) }
            }
            storage.value = withContext(Dispatchers.IO) { measure() }
        }
    }

    private fun dirSize(dir: File): Long = if (!dir.exists()) 0L else dir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    companion object {
        private const val KEY_IJK_GROUP = "group"
    }
}
