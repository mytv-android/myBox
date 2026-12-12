package com.github.mytv.box.ui.settings

import com.github.mytv.box.data.AppSettings
import com.github.mytv.box.data.ColorSource
import com.github.mytv.box.data.DecoderMode
import com.github.mytv.box.data.PlayerSettings
import com.github.mytv.box.data.ProxyMode
import com.github.mytv.box.data.RenderMode
import com.github.mytv.box.data.ThemeMode

/**
 * 生成分组摘要用的全部输入（设计稿 S18「分组摘要」）：纯数据，单元测试直接构造。
 * 改完设置后上游 Flow 变化 → 快照变化 → 摘要立即更新。
 */
data class SettingsSnapshot(
    val app: AppSettings = AppSettings(),
    val player: PlayerSettings = PlayerSettings(),
    /** 当前配置名（订阅名，没有就用地址）；null = 还没添加配置。 */
    val configName: String? = null,
    /** 多仓时当前线路名。 */
    val lineName: String? = null,
    val configLoading: Boolean = false,
    val siteCount: Int = 0,
    /** 配置里的直播源名 + 用户自己加的。 */
    val liveNames: List<String> = emptyList(),
    val parseNames: List<String> = emptyList(),
    val hostsCount: Int = 0,
    val configProxyRules: Int = 0,
    val searchGrid: Boolean = true,
    val fastSearch: Boolean = false,
    val searchSites: Int = 0,
    val versionName: String = "",
    val versionCode: Int = 0,
    val hasUpdate: Boolean = false,
    /** 同步状态一句话（「同步到坚果云」）；null = 没开同步。 */
    val syncSummary: String? = null,
    /** 站点单独指定了播放器的数量（`sites[].playerType` ≠ -1）。 */
    val sitesWithPlayer: Int = 0,
)

object SettingsSummary {
    fun of(group: SettingsGroup, s: SettingsSnapshot): String = when (group) {
        SettingsGroup.Sources -> sources(s)
        SettingsGroup.Playback -> playback(s)
        SettingsGroup.VideoTags -> videoTags(s)
        SettingsGroup.Parse -> parse(s)
        SettingsGroup.Live -> live(s)
        SettingsGroup.Subtitle -> subtitle(s)
        SettingsGroup.Network -> network(s)
        SettingsGroup.Appearance -> appearance(s)
        SettingsGroup.Search -> search(s)
        SettingsGroup.Library -> library()
        SettingsGroup.Data -> data(s)
        SettingsGroup.About -> about(s)
    }

    fun sources(s: SettingsSnapshot): String {
        val name = s.configName ?: return if (s.liveNames.isEmpty()) "还没有添加配置" else "直播 ${s.liveNames.first()}"
        val config = listOfNotNull(name, s.lineName).joinToString(" ")
        val live = s.liveNames.firstOrNull()?.let { "；直播 $it" }.orEmpty()
        return config + live
    }

    fun playback(s: SettingsSnapshot): String = listOf(
        s.player.kernel.takeIf { it.available }?.label ?: "Media3",
        if (s.player.decoder == DecoderMode.Hardware) "硬解码" else "软解码",
        if (s.player.render == RenderMode.Texture) "TextureView" else "SurfaceView",
    ).joinToString("，")

    fun videoTags(s: SettingsSnapshot): String {
        val t = s.player.videoTags
        if (!t.enabled) return "不显示标签"
        return "${t.style.label} · ${t.size.label}"
    }

    fun parse(s: SettingsSnapshot): String {
        val chosen = s.player.parseDefault.takeIf { it.isNotBlank() && it in s.parseNames }
        return when {
            chosen != null -> "默认「$chosen」，系统 WebView"
            s.parseNames.isEmpty() -> "配置没有提供解析"
            else -> "自动选择，${s.parseNames.size} 个解析"
        }
    }

    fun live(s: SettingsSnapshot): String {
        val l = s.player.live
        val shows = listOfNotNull("网速".takeIf { l.showNetSpeed }, "时间".takeIf { l.showTime })
        val tail = when (shows.size) {
            2 -> "，显示网速和时间"
            1 -> "，显示${shows.first()}"
            else -> ""
        }
        val boot = if (s.app.startInLive) "开机进直播；" else ""
        return "${boot}超时 ${l.connectTimeoutSec} 秒$tail"
    }

    fun subtitle(s: SettingsSnapshot): String {
        val d = s.player.danmaku
        val size = "字号 ${subtitleSp(s.player.subtitleSize)}"
        return if (d.open) "$size；弹幕最多 ${d.maxLine} 行" else "$size；弹幕关闭"
    }

    fun network(s: SettingsSnapshot): String {
        val n = s.app.network
        val doh = if (n.dohUrl.isBlank()) "系统 DNS" else "DoH ${n.dohName.ifBlank { "自定义" }}"
        val hosts = if (n.useHosts && s.hostsCount > 0) "hosts ${s.hostsCount} 条" else null
        val proxy = when (n.proxyMode) {
            ProxyMode.Off -> "不走代理"
            ProxyMode.Config -> if (s.configProxyRules > 0) "代理 ${s.configProxyRules} 条规则" else null
            ProxyMode.Custom -> "自定义代理"
        }
        return listOfNotNull(doh, hosts, proxy).joinToString("；")
    }

    fun appearance(s: SettingsSnapshot): String {
        val mode = when (s.app.themeMode) {
            ThemeMode.System -> "跟随系统深浅色"
            ThemeMode.Light -> "浅色"
            ThemeMode.Dark -> if (s.app.pureBlack) "纯黑" else "深色"
        }
        val source = when (s.app.colorSource) {
            ColorSource.Cover -> "封面取色"
            ColorSource.Brand -> "品牌色"
            ColorSource.System -> "系统取色"
        }
        return "$source，$mode"
    }

    fun search(s: SettingsSnapshot): String =
        (if (s.searchGrid) "缩略图" else "列表") + "，${s.searchSites} 个站点参与" + if (s.fastSearch) "，快速搜索" else ""

    fun library(): String = "刮削规则、TMDB 密钥和 NFO 写回"

    fun data(s: SettingsSnapshot): String =
        "保留 ${s.app.historyLimit} 条历史" + (s.syncSummary?.let { "；$it" } ?: "")

    fun about(s: SettingsSnapshot): String {
        val v = "myBox ${s.versionName}（构建 ${s.versionCode}）"
        return if (s.hasUpdate) "$v，有新版本" else v
    }

    /** 字幕字号：存的是百分比，界面上换成近似的 sp（默认 20）。 */
    fun subtitleSp(percent: Int): Int = Math.round(20 * percent / 100f)

    /** 「-0.5 秒」「+1.2 秒」「不偏移」。 */
    fun delayLabel(ms: Long): String = when {
        ms == 0L -> "不偏移"
        else -> (if (ms > 0) "+" else "-") + "%.1f 秒".format(kotlin.math.abs(ms) / 1000f)
    }
}
