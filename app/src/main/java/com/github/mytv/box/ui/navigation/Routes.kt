package com.github.mytv.box.ui.navigation

import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.vod.catalog.CatalogItem
import kotlinx.serialization.Serializable

// ---------------------------------------------------------------------------------------------
// 跨功能共享的路由。只在一个功能内部用的子页面路由，放在那个功能自己的包里（避免多人同时改这个文件）。
// ---------------------------------------------------------------------------------------------

/** 底栏 / 侧栏的五个一级页面（设计稿 2.2）。 */
@Serializable data object HomeRoute : NavKey
@Serializable data object LiveRoute : NavKey
@Serializable data object SearchRoute : NavKey
@Serializable data object LibraryRoute : NavKey
@Serializable data object MineRoute : NavKey

/** myHarness：用户自带模型的应用内助手；从「我的」与全局悬浮入口进入。 */
@Serializable data object HarnessRoute : NavKey

/** 发现（S24）：独立元数据目录；不是底部 / 侧栏的五个一级页面，从首页顶栏或电视侧栏进入。[query] 用来从搜索无结果页带着关键词直接搜目录。 */
@Serializable data class DiscoverRoute(val query: String? = null) : NavKey

/** 网盘与配置中心：10 个网盘账号的扫码 / Cookie 登录、同步到全部源与网盘顺序。 */
@Serializable data object NetdiskRoute : NavKey

/** 电视上的目录详情二级页面；手机目录详情仍使用底部面板。 */
@Serializable data class CatalogDetailRoute(val item: CatalogItem) : NavKey

@Serializable data class DetailRoute(val siteKey: String, val vodId: String, val name: String, val pic: String? = null) : NavKey

/** 带关键字打开搜索（同名换源、历史里的失效条目、远程推送的搜索）。 */
@Serializable data class SearchQueryRoute(val keyword: String) : NavKey

/**
 * 点播播放：播放页自己取详情（[com.github.mytv.box.data.VodRepository.detail] 有缓存）、按 [flag] 找线路、
 * 按 [episodeIndex] 找集，再走站点 play + 解析 / 嗅探。[startPositionMs] 为 null 时用记住的进度。
 */
@Serializable
data class VodPlayerRoute(
    val siteKey: String,
    val vodId: String,
    val vodName: String,
    val vodPic: String? = null,
    val flag: String,
    val episodeIndex: Int,
    val startPositionMs: Long? = null,
) : NavKey

/** 外挂字幕（播放地址之外单独给的）。 */
@Serializable data class SubtitleRef(val url: String, val name: String = "", val mimeType: String? = null, val lang: String? = null)

/**
 * 直接可播的地址：媒体库（Emby / Jellyfin / SMB / WebDAV / 本地文件）、远程推送、投屏接收。
 * 多个 [urls] 依次当备用线路。[sourceKey] + [itemId] 不为空时记历史和进度（sourceKey 形如 `emby:<服务器>`）。
 */
@Serializable
data class UrlPlayerRoute(
    val title: String,
    val urls: List<String>,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<SubtitleRef> = emptyList(),
    val sourceKey: String? = null,
    val itemId: String? = null,
    val pic: String? = null,
    val startPositionMs: Long? = null,
) : NavKey

/**
 * 直播播放：[liveIndex] 是配置 `lives[]` 里的第几个源；频道用分组名 + 频道名定位（列表刷新后下标会变）。
 * 播放页可以在频道之间切换（遥控器上下键），所以带的是定位信息而不是地址。
 */
@Serializable
data class LivePlayerRoute(
    val liveIndex: Int,
    val group: String,
    val channel: String,
    /** 非 0 时进页面后接着回看这个开始时间的节目（直播页小窗正在回看时点全屏）。 */
    val catchupStartMs: Long = 0L,
) : NavKey

@Serializable data object SourcesRoute : NavKey
@Serializable data object AppearanceRoute : NavKey
@Serializable data object TvNavigationRoute : NavKey
@Serializable data object AboutRoute : NavKey
@Serializable data object LicensesRoute : NavKey
@Serializable data class LicenseTextRoute(val title: String, val file: String) : NavKey

// ---- 点播：添加源、观看历史、收藏与追更、下载、本机数据（设计稿 S02 / S14）----

/** 添加配置（S02）：[url] 不为空时预填（扫码、推送、历史里的失效地址）。 */
@Serializable data class AddSourceRoute(val url: String? = null) : NavKey
@Serializable data object HistoryRoute : NavKey
/** 收藏；[followOnly] 时只看追更。 */
@Serializable data class FavoritesRoute(val followOnly: Boolean = false) : NavKey
@Serializable data object DownloadsRoute : NavKey
/** 本机数据：保留条数、备份与恢复、清空历史。 */
@Serializable data object LocalDataRoute : NavKey

/**
 * 我的 › 片源（设计稿 S04 手机第二屏 / S14 标注 2）：当前站点、最近站点、仓库与线路、测速、直播源与源中心入口。
 * v0.6 起切源收在「我的」里。
 */
@Serializable data object SourceSettingsRoute : NavKey

// ---- 设置（设计稿 S18）、反馈与同步（S23）----

/**
 * 设置。[group] 为空 = 设置首页；不为空时直接打开那一组（分组 id 见 `ui/settings/SettingsModel.kt`：
 * sources / playback / parse / live / subtitle / network / appearance / search / data / about）。
 * [item] 不为空时滚到那一项并闪一下（设置搜索、别处的「去设置」链接）。
 */
@Serializable data class SettingsRoute(val group: String? = null, val item: String? = null) : NavKey

/** 问题反馈：崩溃报告、运行日志、播放器调试信息、诊断包、到 GitHub 提问。 */
@Serializable data object FeedbackRoute : NavKey

/** 上次崩溃报告全文（查看、复制、分享 .txt）。 */
@Serializable data object CrashReportRoute : NavKey

/** 同步：账号、设备列表、同步哪些、自动同步、冲突。 */
@Serializable data object SyncRoute : NavKey

// ---- Conflux 扩展（docs.conflux.one）：扩展包、订阅与 widget 实例 ----

@Serializable data object ConfluxRoute : NavKey
@Serializable data class ConfluxPackageRoute(val packageId: String) : NavKey
/** 编辑 widget 实例；[instanceId] 为空时新建。 */
@Serializable data class ConfluxInstanceRoute(val packageId: String, val extensionId: String, val instanceId: String? = null) : NavKey
/** 编辑没有实例的扩展参数（目前只有 search 声明 params）。 */
@Serializable data class ConfluxParamsRoute(val packageId: String, val extensionId: String) : NavKey
