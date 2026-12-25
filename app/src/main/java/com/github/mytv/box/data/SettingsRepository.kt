package com.github.mytv.box.data

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class ThemeMode(val label: String) { System("跟随系统"), Light("浅色"), Dark("深色") }

/** 主题色从哪里来（设计稿 S18 外观）：封面取色跟随正在看的影片；系统取色只在 Android 12 及以上出现。 */
enum class ColorSource(val label: String, val description: String) {
    Cover("封面取色", "跟随正在看的影片"),
    Brand("品牌色", "丝绒红"),
    System("系统取色", "跟随桌面壁纸"),
}

/**
 * 取色风格：封面颜色在界面里占多大比重，直接对应 MaterialKolor 的 PaletteStyle（设计稿 S18「与规范的对应」）：
 * 忠于封面 Content、柔和 TonalSpot、鲜艳 Vibrant、表现力 Expressive。
 */
enum class PaletteChoice(val label: String, val description: String) {
    Content("忠于封面", "颜色最接近封面原色"),
    TonalSpot("柔和", "低饱和，长时间看不累"),
    Vibrant("鲜艳", "饱和度高，色彩跳脱"),
    Expressive("表现力", "主色之外再配一组对比色"),
}

/** 界面大小：文字和卡片一起缩放。 */
enum class UiScale(val label: String, val factor: Float) { Small("小", 0.9f), Standard("标准", 1f), Large("大", 1.1f), Larger("特大", 1.2f) }

/**
 * 布局模式（设计稿 S18 / S23）：盒子、投影仪把自己报成手机时手动改成电视。手动选择时同时锁定屏幕方向；
 * 跟设备有关，不参与同步。
 */
enum class LayoutMode(val label: String) { Auto("自动"), Phone("手机竖屏"), Tablet("平板横屏"), Tv("电视横屏") }

/** 首页推荐来源（规范 §5.8.0 `home_rec`：0 豆瓣热播 / 1 数据源推荐 / 2 历史）。 */
enum class HomeRec(val code: Int, val label: String) { Douban(0, "豆瓣热播"), Source(1, "数据源推荐"), History(2, "观看历史") }

/** 更新通道：稳定版只看 main 分支的正式发布，测试版也接收 dev 分支的预发布（设计稿 S22）。 */
enum class UpdateChannel(val label: String) { Stable("稳定版"), Dev("测试版") }

/** 代理（设计稿 S18 网络）：不走代理时只用系统代理；按配置时用配置的 `proxy` 规则（规范 §8.3）；自定义时所有请求都走它。 */
enum class ProxyMode(val label: String) { Off("不走代理"), Config("按配置的规则"), Custom("自定义代理") }

/** 网络设置（规范 §8.1 / §8.3）。 */
data class NetworkSettings(
    /** DoH 名字与地址（`doh_url`）；地址为空 = 系统 DNS。候选：系统、腾讯、阿里、360 + 配置里的 `doh`。 */
    val dohName: String = "",
    val dohUrl: String = "",
    /** 启用配置的 `hosts` 覆盖表。 */
    val useHosts: Boolean = true,
    val proxyMode: ProxyMode = ProxyMode.Config,
    /** 自定义代理：`http://user:pass@host:port` 或 `socks5://host:port`。 */
    val customProxy: String = "",
    /** 请求没带 User-Agent 时用这个；空 = OkHttp 默认。 */
    val userAgent: String = "",
)

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.System,
    val colorSource: ColorSource = ColorSource.Cover,
    val palette: PaletteChoice = PaletteChoice.TonalSpot,
    /** 纯黑背景：深色时用纯黑（OLED 省电）。 */
    val pureBlack: Boolean = false,
    /** 模糊材质：null = 按设备默认（电视关、其余开）。 */
    val blur: Boolean? = null,
    /** 没有推荐海报时用配置自带的壁纸（规范 §3.7）。 */
    val homeWallpaper: Boolean = true,
    val uiScale: UiScale = UiScale.Standard,
    val layoutMode: LayoutMode = LayoutMode.Auto,
    /** 电视侧栏的顺序与显隐；跟设备有关，不参与同步。 */
    val tvNavigation: List<TvNavItem> = TvNavLayout.defaults(),
    /** 减少动效：关掉形变和弹性动画，只保留淡入淡出。 */
    val reduceMotion: Boolean = false,
    val homeRec: HomeRec = HomeRec.Source,
    /** 开机直接进入直播（规范 `DEFAULT_LOAD_LIVE`）。 */
    val startInLive: Boolean = false,
    val updateChannel: UpdateChannel = UpdateChannel.Stable,
    /** 检查更新与下载更新包走哪条 GitHub 线路，见 [GithubMirror]。 */
    val githubMirror: GithubMirror = GithubMirror.Auto,
    val autoCheckUpdate: Boolean = true,
    /** 观看历史保留条数（规范 §5.8.0 `history_num`）。 */
    val historyLimit: Int = 100,
    /** 运行日志（`internal_log_enabled`）。 */
    val internalLog: Boolean = true,
    /** 播放器调试信息（`debug_open`）：画面上显示内核、码率、丢帧和缓冲。 */
    val debugOpen: Boolean = false,
    val network: NetworkSettings = NetworkSettings(),
    /** 发现页（S24）：入口开关、目录来源与内容区排序。 */
    val discover: DiscoverPrefs = DiscoverPrefs(),
    /** 首页频道条的顺序与内容（设计稿 S03 频道管理），见 [HomeChannels]；null = 默认（当前片源的全部分类）。 */
    val homeChannels: List<String>? = null,
    /** 最近看的影片封面取出的种子色（ARGB）；主题色来源是「封面取色」时用，启动屏也用它，不会先闪一下品牌色。 */
    val coverSeed: Int? = null,
) {
    /** 兼容旧代码：是否用系统取色。 */
    val dynamicColor: Boolean get() = colorSource == ColorSource.System

    /** 模糊材质的实际值。 */
    fun blurEnabled(tv: Boolean): Boolean = blur ?: !tv
}

private val Context.settingsStore by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {
    private object Keys {
        val themeMode = stringPreferencesKey("theme_mode")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val colorSource = stringPreferencesKey("color_source")
        val palette = stringPreferencesKey("palette")
        val pureBlack = booleanPreferencesKey("pure_black")
        val blur = booleanPreferencesKey("blur")
        val homeWallpaper = booleanPreferencesKey("home_wallpaper")
        val uiScale = stringPreferencesKey("ui_scale")
        val layoutMode = stringPreferencesKey("layout_mode")
        val tvNavOrder = stringPreferencesKey("tv_nav_order")
        val tvNavHidden = stringPreferencesKey("tv_nav_hidden")
        val reduceMotion = booleanPreferencesKey("reduce_motion")
        val homeRec = intPreferencesKey("home_rec")
        val startInLive = booleanPreferencesKey("DEFAULT_LOAD_LIVE")
        val updateChannel = stringPreferencesKey("update_channel")
        val githubMirror = stringPreferencesKey("github_mirror")
        val autoCheckUpdate = booleanPreferencesKey("auto_check_update")
        val historyLimit = intPreferencesKey("history_num")
        val internalLog = booleanPreferencesKey("internal_log_enabled")
        val debugOpen = booleanPreferencesKey("debug_open")
        val dohName = stringPreferencesKey("doh_name")
        val dohUrl = stringPreferencesKey("doh_url")
        val useHosts = booleanPreferencesKey("use_hosts")
        val proxyMode = stringPreferencesKey("proxy_mode")
        val customProxy = stringPreferencesKey("custom_proxy")
        val userAgent = stringPreferencesKey("user_agent")
        val coverSeed = intPreferencesKey("cover_seed")
        val discoverEnabled = booleanPreferencesKey("discover_enabled")
        val discoverProviders = stringPreferencesKey("discover_providers")
        val discoverOrder = stringPreferencesKey("discover_section_order")
        val discoverHidden = stringPreferencesKey("discover_hidden_sections")
        val homeChannels = stringPreferencesKey("home_channels")
    }

    val settings: Flow<AppSettings> = context.settingsStore.data.map { it.toSettings() }.distinctUntilChanged()

    suspend fun current(): AppSettings = settings.first()

    suspend fun setThemeMode(mode: ThemeMode) = edit { it[Keys.themeMode] = mode.name }
    suspend fun setColorSource(source: ColorSource) = edit {
        it[Keys.colorSource] = source.name
        it.remove(Keys.dynamicColor)
    }
    suspend fun setDynamicColor(enabled: Boolean) = setColorSource(if (enabled) ColorSource.System else ColorSource.Brand)
    suspend fun setPalette(palette: PaletteChoice) = edit { it[Keys.palette] = palette.name }
    suspend fun setPureBlack(enabled: Boolean) = edit { it[Keys.pureBlack] = enabled }
    suspend fun setBlur(enabled: Boolean) = edit { it[Keys.blur] = enabled }
    suspend fun setHomeWallpaper(enabled: Boolean) = edit { it[Keys.homeWallpaper] = enabled }
    suspend fun setUiScale(scale: UiScale) = edit { it[Keys.uiScale] = scale.name }
    suspend fun setLayoutMode(mode: LayoutMode) = edit { it[Keys.layoutMode] = mode.name }
    suspend fun setReduceMotion(enabled: Boolean) = edit { it[Keys.reduceMotion] = enabled }
    suspend fun setHomeRec(rec: HomeRec) = edit { it[Keys.homeRec] = rec.code }
    suspend fun setStartInLive(enabled: Boolean) = edit { it[Keys.startInLive] = enabled }
    suspend fun setUpdateChannel(channel: UpdateChannel) = edit { it[Keys.updateChannel] = channel.name }
    suspend fun setGithubMirror(mirror: GithubMirror) = edit { it[Keys.githubMirror] = mirror.name }
    suspend fun setAutoCheckUpdate(enabled: Boolean) = edit { it[Keys.autoCheckUpdate] = enabled }
    suspend fun setHistoryLimit(limit: Int) = edit { it[Keys.historyLimit] = limit.coerceIn(10, 1000) }
    suspend fun setInternalLog(enabled: Boolean) = edit { it[Keys.internalLog] = enabled }
    suspend fun setDebugOpen(enabled: Boolean) = edit { it[Keys.debugOpen] = enabled }

    private val liveCoverSeed = MutableStateFlow<Int?>(null)

    /** 本次运行里最近一次取到的封面种子色；还没取过时为 null，用存档里的 [AppSettings.coverSeed]。 */
    val coverSeed: StateFlow<Int?> = liveCoverSeed.asStateFlow()

    /**
     * 封面种子色只改内存：首页 Hero 每 6 秒轮换一次，每次都写 DataStore 会重写整个设置文件，
     * 还会让所有读设置的地方跟着收到一次更新。切到后台时由 [persistCoverSeed] 存一次，下次启动屏用。
     */
    fun setCoverSeed(argb: Int) {
        liveCoverSeed.value = argb
    }

    suspend fun persistCoverSeed() {
        val seed = liveCoverSeed.value ?: return
        if (settings.first().coverSeed != seed) edit { it[Keys.coverSeed] = seed }
    }

    suspend fun setDiscoverEnabled(enabled: Boolean) = edit { it[Keys.discoverEnabled] = enabled }

    suspend fun setDiscoverProvider(provider: DiscoverProvider, enabled: Boolean) = edit { p ->
        val current = DiscoverProviders.parse(p[Keys.discoverProviders]).toMutableSet()
        if (enabled) current += provider else current -= provider
        p[Keys.discoverProviders] = DiscoverProviders.format(current)
    }

    suspend fun updateDiscoverLayout(transform: (DiscoverLayout) -> DiscoverLayout) = edit { p ->
        val layout = transform(DiscoverLayout.parse(p[Keys.discoverOrder], p[Keys.discoverHidden])).normalized()
        p[Keys.discoverOrder] = layout.order.joinToString(",")
        p[Keys.discoverHidden] = layout.hidden.joinToString(",")
    }

    suspend fun resetDiscoverLayout() = edit { p ->
        p.remove(Keys.discoverOrder)
        p.remove(Keys.discoverHidden)
    }

    /** 频道管理（设计稿 S03）：删除、添加、拖动排序都把完整列表存成显式存档，推荐固定第一。 */
    suspend fun setHomeChannels(ids: List<String>) = edit { p ->
        p[Keys.homeChannels] = HomeChannels.format(ids)
    }

    /** 频道管理「恢复默认」：回到默认（列出当前片源的全部分类）。 */
    suspend fun resetHomeChannels() = edit { it.remove(Keys.homeChannels) }

    suspend fun updateTvNavigation(transform: (List<TvNavItem>) -> List<TvNavItem>) = edit { p ->
        val items = transform(TvNavLayout.parse(p[Keys.tvNavOrder], p[Keys.tvNavHidden]))
        p[Keys.tvNavOrder] = TvNavLayout.orderValue(items)
        p[Keys.tvNavHidden] = TvNavLayout.hiddenValue(items)
    }

    suspend fun resetTvNavigation() = edit { p ->
        p.remove(Keys.tvNavOrder)
        p.remove(Keys.tvNavHidden)
    }

    suspend fun setNetwork(transform: (NetworkSettings) -> NetworkSettings) = edit { prefs ->
        val n = transform(prefs.toSettings().network)
        prefs[Keys.dohName] = n.dohName
        prefs[Keys.dohUrl] = n.dohUrl.trim()
        prefs[Keys.useHosts] = n.useHosts
        prefs[Keys.proxyMode] = n.proxyMode.name
        prefs[Keys.customProxy] = n.customProxy.trim()
        prefs[Keys.userAgent] = n.userAgent.trim()
    }

    // ---- 恢复本组默认（设计稿 S18：每个分组详情底部一个，没有全局一键重置）----

    suspend fun resetAppearance() = edit { p ->
        listOf(Keys.themeMode, Keys.dynamicColor, Keys.colorSource, Keys.palette, Keys.pureBlack, Keys.blur, Keys.homeWallpaper, Keys.uiScale, Keys.layoutMode, Keys.tvNavOrder, Keys.tvNavHidden, Keys.reduceMotion)
            .forEach { p.remove(it) }
    }

    suspend fun resetNetwork() = edit { p -> listOf(Keys.dohName, Keys.dohUrl, Keys.useHosts, Keys.proxyMode, Keys.customProxy, Keys.userAgent).forEach { p.remove(it) } }
    suspend fun resetSourcesGroup() = edit { p ->
        p.remove(Keys.homeRec)
        p.remove(Keys.homeChannels)
        listOf(Keys.discoverEnabled, Keys.discoverProviders, Keys.discoverOrder, Keys.discoverHidden).forEach { p.remove(it) }
    }
    suspend fun resetLiveGroup() = edit { it.remove(Keys.startInLive) }
    suspend fun resetDataGroup() = edit { it.remove(Keys.historyLimit) }
    suspend fun resetAboutGroup() = edit { p -> listOf(Keys.updateChannel, Keys.githubMirror, Keys.autoCheckUpdate, Keys.internalLog, Keys.debugOpen).forEach { p.remove(it) } }

    // ---- 同步（S23）：设置逐键合并；跟设备有关的键（界面大小、布局模式、电视侧栏）不同步 ----

    /** 参与同步的设置：键 → 字符串值。 */
    suspend fun syncable(): Map<String, String> {
        val s = current()
        return buildMap {
            put("theme_mode", s.themeMode.name)
            put("color_source", s.colorSource.name)
            put("palette", s.palette.name)
            put("pure_black", s.pureBlack.toString())
            put("home_wallpaper", s.homeWallpaper.toString())
            put("reduce_motion", s.reduceMotion.toString())
            put("home_rec", s.homeRec.code.toString())
            put("DEFAULT_LOAD_LIVE", s.startInLive.toString())
            put("history_num", s.historyLimit.toString())
            put("update_channel", s.updateChannel.name)
            put("doh_name", s.network.dohName)
            put("doh_url", s.network.dohUrl)
            put("use_hosts", s.network.useHosts.toString())
            put("proxy_mode", s.network.proxyMode.name)
            put("user_agent", s.network.userAgent)
            put("discover_enabled", s.discover.enabled.toString())
            put("discover_providers", DiscoverProviders.format(s.discover.providers))
            put("discover_section_order", s.discover.layout.normalized().order.joinToString(","))
            put("discover_hidden_sections", s.discover.layout.normalized().hidden.joinToString(","))
            put("home_channels", s.homeChannels?.let(HomeChannels::format).orEmpty())
        }
    }

    suspend fun applySyncable(values: Map<String, String>) = edit { p ->
        values["theme_mode"]?.let { v -> p[Keys.themeMode] = v }
        values["color_source"]?.let { v -> p[Keys.colorSource] = v; p.remove(Keys.dynamicColor) }
        values["palette"]?.let { v -> p[Keys.palette] = v }
        values["pure_black"]?.toBooleanStrictOrNull()?.let { v -> p[Keys.pureBlack] = v }
        values["home_wallpaper"]?.toBooleanStrictOrNull()?.let { v -> p[Keys.homeWallpaper] = v }
        values["reduce_motion"]?.toBooleanStrictOrNull()?.let { v -> p[Keys.reduceMotion] = v }
        values["home_rec"]?.toIntOrNull()?.let { v -> p[Keys.homeRec] = v }
        values["DEFAULT_LOAD_LIVE"]?.toBooleanStrictOrNull()?.let { v -> p[Keys.startInLive] = v }
        values["history_num"]?.toIntOrNull()?.let { v -> p[Keys.historyLimit] = v.coerceIn(10, 1000) }
        values["update_channel"]?.let { v -> p[Keys.updateChannel] = v }
        values["doh_name"]?.let { v -> p[Keys.dohName] = v }
        values["doh_url"]?.let { v -> p[Keys.dohUrl] = v }
        values["use_hosts"]?.toBooleanStrictOrNull()?.let { v -> p[Keys.useHosts] = v }
        values["proxy_mode"]?.let { v -> p[Keys.proxyMode] = v }
        values["user_agent"]?.let { v -> p[Keys.userAgent] = v }
        values["discover_enabled"]?.toBooleanStrictOrNull()?.let { v -> p[Keys.discoverEnabled] = v }
        values["discover_providers"]?.let { v -> p[Keys.discoverProviders] = v }
        values["discover_section_order"]?.let { v -> p[Keys.discoverOrder] = v }
        values["discover_hidden_sections"]?.let { v -> p[Keys.discoverHidden] = v }
        values["home_channels"]?.let { v ->
            val parsed = HomeChannels.parse(v.ifBlank { null })
            if (parsed == null) p.remove(Keys.homeChannels) else p[Keys.homeChannels] = HomeChannels.format(parsed)
        }
    }

    private suspend fun edit(block: (MutablePreferences) -> Unit) {
        context.settingsStore.edit(block)
    }

    private fun Preferences.toSettings() = AppSettings(
        themeMode = enumOr(this[Keys.themeMode], ThemeMode.System),
        colorSource = this[Keys.colorSource]?.let { n -> ColorSource.entries.firstOrNull { it.name == n } }
            ?: when (this[Keys.dynamicColor]) {
                // 旧版本只有「跟随系统壁纸取色」开关
                true -> ColorSource.System
                false -> ColorSource.Brand
                null -> ColorSource.Cover
            },
        palette = parsePalette(this[Keys.palette]),
        pureBlack = this[Keys.pureBlack] ?: false,
        blur = this[Keys.blur],
        homeWallpaper = this[Keys.homeWallpaper] ?: true,
        uiScale = enumOr(this[Keys.uiScale], UiScale.Standard),
        layoutMode = enumOr(this[Keys.layoutMode], LayoutMode.Auto),
        tvNavigation = TvNavLayout.parse(this[Keys.tvNavOrder], this[Keys.tvNavHidden]),
        reduceMotion = this[Keys.reduceMotion] ?: false,
        homeRec = HomeRec.entries.firstOrNull { it.code == this[Keys.homeRec] } ?: HomeRec.Source,
        startInLive = this[Keys.startInLive] ?: false,
        updateChannel = enumOr(this[Keys.updateChannel], UpdateChannel.Stable),
        githubMirror = GithubMirror.fromName(this[Keys.githubMirror]),
        autoCheckUpdate = this[Keys.autoCheckUpdate] ?: true,
        historyLimit = this[Keys.historyLimit] ?: 100,
        internalLog = this[Keys.internalLog] ?: true,
        debugOpen = this[Keys.debugOpen] ?: false,
        network = NetworkSettings(
            dohName = this[Keys.dohName].orEmpty(),
            dohUrl = this[Keys.dohUrl].orEmpty(),
            useHosts = this[Keys.useHosts] ?: true,
            proxyMode = enumOr(this[Keys.proxyMode], ProxyMode.Config),
            customProxy = this[Keys.customProxy].orEmpty(),
            userAgent = this[Keys.userAgent].orEmpty(),
        ),
        discover = DiscoverPrefs(
            enabled = this[Keys.discoverEnabled] ?: true,
            providers = DiscoverProviders.parse(this[Keys.discoverProviders]),
            layout = DiscoverLayout.parse(this[Keys.discoverOrder], this[Keys.discoverHidden]),
        ),
        homeChannels = HomeChannels.parse(this[Keys.homeChannels]),
        coverSeed = this[Keys.coverSeed],
    )

    companion object {
        /** 旧版本存过「保真」（Fidelity），按「忠于封面」处理。 */
        fun parsePalette(name: String?): PaletteChoice = when (name) {
            null -> PaletteChoice.TonalSpot
            "Fidelity" -> PaletteChoice.Content
            else -> PaletteChoice.entries.firstOrNull { it.name == name } ?: PaletteChoice.TonalSpot
        }
    }
}

internal inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
    name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: fallback
