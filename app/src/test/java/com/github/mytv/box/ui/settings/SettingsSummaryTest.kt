package com.github.mytv.box.ui.settings

import com.github.mytv.box.data.AppSettings
import com.github.mytv.box.data.ColorSource
import com.github.mytv.box.data.DanmakuPrefs
import com.github.mytv.box.data.DecoderMode
import com.github.mytv.box.data.LivePrefs
import com.github.mytv.box.data.NetworkSettings
import com.github.mytv.box.data.PlayerSettings
import com.github.mytv.box.data.ProxyMode
import com.github.mytv.box.data.RenderMode
import com.github.mytv.box.data.SettingsRepository
import com.github.mytv.box.data.PaletteChoice
import com.github.mytv.box.data.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSummaryTest {
    @Test
    fun `源与配置写出配置名、线路和第一个直播源`() {
        val s = SettingsSnapshot(configName = "星河仓", lineName = "线路一", liveNames = listOf("IPTV 组播", "自建"))
        assertEquals("星河仓 线路一；直播 IPTV 组播", SettingsSummary.of(SettingsGroup.Sources, s))
        assertEquals("还没有添加配置", SettingsSummary.of(SettingsGroup.Sources, SettingsSnapshot()))
        assertEquals("直播 自建", SettingsSummary.of(SettingsGroup.Sources, SettingsSnapshot(liveNames = listOf("自建"))))
    }

    @Test
    fun `播放摘要是内核、解码、渲染`() {
        val s = SettingsSnapshot(player = PlayerSettings(decoder = DecoderMode.Hardware, render = RenderMode.Texture))
        assertEquals("Media3，硬解码，TextureView", SettingsSummary.of(SettingsGroup.Playback, s))
        val soft = SettingsSnapshot(player = PlayerSettings(decoder = DecoderMode.Software, render = RenderMode.Surface))
        assertEquals("Media3，软解码，SurfaceView", SettingsSummary.of(SettingsGroup.Playback, soft))
    }

    @Test
    fun `解析摘要只在默认解析还在配置里时写名字`() {
        val names = listOf("极速解析", "备用")
        assertEquals("默认「极速解析」，系统 WebView", SettingsSummary.parse(SettingsSnapshot(player = PlayerSettings(parseDefault = "极速解析"), parseNames = names)))
        assertEquals("自动选择，2 个解析", SettingsSummary.parse(SettingsSnapshot(player = PlayerSettings(parseDefault = "已删除"), parseNames = names)))
        assertEquals("配置没有提供解析", SettingsSummary.parse(SettingsSnapshot()))
    }

    @Test
    fun `直播摘要随显示开关变化`() {
        val both = SettingsSnapshot(player = PlayerSettings(live = LivePrefs(connectTimeoutSec = 10)))
        assertEquals("超时 10 秒，显示网速和时间", SettingsSummary.live(both))
        val one = SettingsSnapshot(player = PlayerSettings(live = LivePrefs(connectTimeoutSec = 5, showNetSpeed = false)))
        assertEquals("超时 5 秒，显示时间", SettingsSummary.live(one))
        val boot = SettingsSnapshot(app = AppSettings(startInLive = true), player = PlayerSettings(live = LivePrefs(showNetSpeed = false, showTime = false)))
        assertEquals("开机进直播；超时 10 秒", SettingsSummary.live(boot))
    }

    @Test
    fun `字幕弹幕摘要`() {
        assertEquals("字号 20；弹幕最多 3 行", SettingsSummary.subtitle(SettingsSnapshot()))
        val off = SettingsSnapshot(player = PlayerSettings(subtitleSize = 150, danmaku = DanmakuPrefs(open = false)))
        assertEquals("字号 30；弹幕关闭", SettingsSummary.subtitle(off))
    }

    @Test
    fun `网络摘要`() {
        val s = SettingsSnapshot(app = AppSettings(network = NetworkSettings(dohName = "腾讯", dohUrl = "https://doh.pub/dns-query")), hostsCount = 2)
        assertEquals("DoH 腾讯；hosts 2 条", SettingsSummary.network(s))
        val off = SettingsSnapshot(app = AppSettings(network = NetworkSettings(useHosts = false, proxyMode = ProxyMode.Off)), hostsCount = 2)
        assertEquals("系统 DNS；不走代理", SettingsSummary.network(off))
        val custom = SettingsSnapshot(app = AppSettings(network = NetworkSettings(proxyMode = ProxyMode.Custom)))
        assertEquals("系统 DNS；自定义代理", SettingsSummary.network(custom))
    }

    @Test
    fun `外观摘要`() {
        assertEquals("封面取色，跟随系统深浅色", SettingsSummary.appearance(SettingsSnapshot()))
        val s = SettingsSnapshot(app = AppSettings(colorSource = ColorSource.Brand, themeMode = ThemeMode.Dark, pureBlack = true))
        assertEquals("品牌色，纯黑", SettingsSummary.appearance(s))
    }

    @Test
    fun `搜索、数据、关于摘要`() {
        assertEquals("缩略图，12 个站点参与", SettingsSummary.search(SettingsSnapshot(searchSites = 12)))
        assertEquals("列表，3 个站点参与，快速搜索", SettingsSummary.search(SettingsSnapshot(searchGrid = false, fastSearch = true, searchSites = 3)))
        assertEquals("保留 100 条历史；同步到坚果云", SettingsSummary.data(SettingsSnapshot(syncSummary = "同步到坚果云")))
        assertEquals("保留 50 条历史", SettingsSummary.data(SettingsSnapshot(app = AppSettings(historyLimit = 50))))
        assertEquals("myBox 1.0（构建 128），有新版本", SettingsSummary.about(SettingsSnapshot(versionName = "1.0", versionCode = 128, hasUpdate = true)))
    }

    @Test
    fun `字幕偏移的写法`() {
        assertEquals("不偏移", SettingsSummary.delayLabel(0))
        assertEquals("-0.5 秒", SettingsSummary.delayLabel(-500))
        assertEquals("+1.2 秒", SettingsSummary.delayLabel(1200))
    }

    @Test
    fun `设置搜索按名称、说明和关键词匹配，标题命中排前面`() {
        val timeout = ChoiceItem("live.timeout", "连接超时", "超过这个时间还没出画面，就换下一条线路", listOf(ChoiceOption("10 秒")), 0, keywords = "live_connect_timeout") {}
        val ua = TextItem("network.ua", "User-Agent", "请求没有自带 UA 时用这个", text = "", keywords = "UA 请求头") {}
        assertTrue(SettingsSearch.matches(timeout, "超时"))
        assertTrue(SettingsSearch.matches(timeout, "live_connect"))
        assertTrue(SettingsSearch.matches(timeout, "换 线路"))
        assertTrue(SettingsSearch.matches(ua, "user agent"))
        assertTrue(SettingsSearch.matches(ua, "请求头"))
        assertFalse(SettingsSearch.matches(ua, "超时"))
        assertFalse(SettingsSearch.matches(ua, "  "))
        assertTrue(SettingsSearch.rank(timeout, "连接超时") < SettingsSearch.rank(timeout, "换下一条"))
    }

    @Test
    fun `旧版本的取色风格名照样能读`() {
        assertEquals(PaletteChoice.Content, SettingsRepository.parsePalette("Fidelity"))
        assertEquals(PaletteChoice.Vibrant, SettingsRepository.parsePalette("Vibrant"))
        assertEquals(PaletteChoice.TonalSpot, SettingsRepository.parsePalette(null))
        assertEquals(PaletteChoice.TonalSpot, SettingsRepository.parsePalette("Monochrome"))
    }

    @Test
    fun `倍速和大小的显示`() {
        assertEquals("1×", SettingsItems.speedLabel(1f))
        assertEquals("1.25×", SettingsItems.speedLabel(1.25f))
        assertEquals("0.5×", SettingsItems.speedLabel(0.5f))
        assertEquals("1.5 MB", SettingsItems.formatSize(1_572_864))
        assertEquals(2, SettingsItems.nearest(listOf(0.4f, 0.6f, 0.8f, 0.9f, 1f), 0.79f))
    }
}
