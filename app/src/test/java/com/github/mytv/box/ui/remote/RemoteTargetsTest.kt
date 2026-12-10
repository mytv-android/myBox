package com.github.mytv.box.ui.remote

import com.github.mytv.box.playback.PlaybackInfo
import com.github.mytv.box.remote.control.VodPush
import com.github.mytv.box.remote.dlna.DidlItem
import com.github.mytv.box.ui.navigation.SearchQueryRoute
import com.github.mytv.box.ui.navigation.UrlPlayerRoute
import com.github.mytv.box.ui.navigation.VodPlayerRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteTargetsTest {

    @Test
    fun `从地址猜片名`() {
        assertEquals("长夜将尽", RemoteTargets.titleOf("https://cdn.example.com/movies/%E9%95%BF%E5%A4%9C%E5%B0%86%E5%B0%BD.mp4?t=1"))
        // index.m3u8 这种没意义的名字换成上一级目录
        assertEquals("ep01", RemoteTargets.titleOf("https://cdn.example.com/show/ep01/index.m3u8"))
        // 上一级是纯数字时用域名
        assertEquals("example.com", RemoteTargets.titleOf("https://www.example.com/1/index.m3u8"))
        assertEquals("example.com", RemoteTargets.titleOf("https://www.example.com/play?id=3"))
        assertEquals("Big Movie", RemoteTargets.titleOf("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=Big%20Movie"))
        assertEquals("磁力链接", RemoteTargets.titleOf("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567"))
        assertEquals("Movie.Name", RemoteTargets.titleOf("ed2k://|file|Movie.Name.mkv|1024|0123456789ABCDEF0123456789ABCDEF|/"))
    }

    @Test
    fun `推送的链接打开直链播放页，请求头带上`() {
        val r = RemoteTargets.forPush("https://cdn.example.com/a/movie.mp4", mapOf("Referer" to "https://example.com/"))
        assertEquals("movie", r.title)
        assertEquals("cdn.example.com", r.detail)
        val route = r.target as UrlPlayerRoute
        assertEquals(listOf("https://cdn.example.com/a/movie.mp4"), route.urls)
        assertEquals(mapOf("Referer" to "https://example.com/"), route.headers)
        assertEquals("磁力链接，边下边播", RemoteTargets.forPush("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567", emptyMap()).detail)
    }

    private val push = VodPush(
        siteKey = "gy", vodId = "42", vodName = "长夜将尽", vodPic = "https://img.example.com/p.jpg", flag = "量子",
        episodeIndex = 6, episodeName = "第 7 集", positionMs = 18 * 60_000L + 42_000, siteName = "光年影视",
        url = "http://192.168.1.5:9978/proxy?x=1",
    )

    @Test
    fun `本机有这个站点：点播播放页，从推送的进度接着播`() {
        val r = RemoteTargets.forVod(push, siteExists = true)
        assertEquals("长夜将尽 第 7 集", r.title)
        assertEquals("光年影视，从 18:42 继续", r.detail)
        assertEquals(
            VodPlayerRoute("gy", "42", "长夜将尽", "https://img.example.com/p.jpg", "量子", 6, 1_122_000),
            r.target,
        )
    }

    @Test
    fun `本机没有这个站点：按片名搜索`() {
        val r = RemoteTargets.forVod(push, siteExists = false)
        assertEquals(SearchQueryRoute("长夜将尽"), r.target)
        assertEquals("电视上没有「光年影视」这个站点，按片名搜索", r.detail)
    }

    @Test
    fun `对方在播直链：直链播放页`() {
        val r = RemoteTargets.forVod(push.copy(siteKey = "", vodId = "", episodeName = null), siteExists = false)
        val route = r.target as UrlPlayerRoute
        assertEquals(listOf("http://192.168.1.5:9978/proxy?x=1"), route.urls)
        assertEquals(1_122_000L, route.startPositionMs)
        assertEquals("长夜将尽", route.title)
    }

    @Test
    fun `DLNA 投过来的标题为空时从地址猜`() {
        val r = RemoteTargets.forDlna(DidlItem(title = "", url = "http://10.0.0.2/v/show.mp4", headers = mapOf("User-Agent" to "x")))
        assertEquals("show", r.title)
        assertEquals(mapOf("User-Agent" to "x"), (r.target as UrlPlayerRoute).headers)
        // 没带元数据时控制端把地址当标题
        assertEquals("show", RemoteTargets.forDlna(DidlItem(title = "http://10.0.0.2/v/show.mp4", url = "http://10.0.0.2/v/show.mp4")).title)
        assertEquals("纪录片", RemoteTargets.forDlna(DidlItem(title = " 纪录片 ", url = "http://10.0.0.2/v/show.mp4")).title)
    }

    private val info = PlaybackInfo(
        title = "长夜将尽", episodeName = "第 7 集", siteName = "光年影视", pic = "p", positionMs = 5_000, durationMs = 60_000,
        playing = true, ready = true, siteKey = "gy", vodId = "42", flag = "量子", episodeIndex = 6, episodeCount = 12,
        url = "http://127.0.0.1:9978/proxy?x=1", headers = mapOf("Referer" to "r"),
    )

    @Test
    fun `正在播放回给手机`() {
        val n = RemoteTargets.nowPlaying(info)
        assertEquals("长夜将尽", n.title)
        assertEquals("第 7 集，光年影视", n.subtitle)
        assertEquals(6, n.episodeIndex)
        assertEquals(12, n.episodeCount)
        assertTrue(n.playing)
        val single = RemoteTargets.nowPlaying(info.copy(episodeCount = 0, siteName = null))
        assertNull(single.subtitle)
        assertNull(single.episodeCount)
    }

    @Test
    fun `把正在看的推给电视`() {
        val v = RemoteTargets.vodPush(info, "http://192.168.1.8:9978/proxy?x=1", "https://cfg.example.com/tv.json")
        assertEquals("gy", v.siteKey)
        assertEquals("42", v.vodId)
        assertEquals("第 7 集", v.episodeName)
        assertEquals(5_000L, v.positionMs)
        assertEquals("https://cfg.example.com/tv.json", v.configUrl)
        assertEquals("http://192.168.1.8:9978/proxy?x=1", v.url)

        val direct = RemoteTargets.vodPush(info.copy(siteKey = null, vodId = null, live = true), "u", "c")
        assertEquals("", direct.siteKey)
        assertNull(direct.configUrl)
        assertEquals(0L, direct.positionMs)
    }

    @Test
    fun `磁力原样交给电视，其它地址要转换`() {
        val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567"
        assertEquals(magnet, RemoteTargets.shareableSource(info.copy(sourceUrl = magnet)))
        assertNull(RemoteTargets.shareableSource(info.copy(sourceUrl = "https://a.example.com/a.mp4")))
    }

    @Test
    fun `配置与直播源的显示名用文件名`() {
        assertEquals("live", RemoteTargets.configName("http://10.0.2.2:8800/live.m3u"))
        assertEquals("tv", RemoteTargets.configName("https://cfg.example.com/a/tv.json?t=1"))
        assertEquals("饭太硬", RemoteTargets.configName("https://cfg.example.com/%E9%A5%AD%E5%A4%AA%E7%A1%AC.json"))
        assertEquals("cfg.example.com", RemoteTargets.configName("https://www.cfg.example.com/"))
        assertEquals("cfg.example.com", RemoteTargets.configName("https://cfg.example.com"))
    }

    @Test
    fun `上传的文件：json 当点播配置，m3u 与 txt 当直播源`() {
        assertEquals(ConfigChange(ConfigKind.Vod, "u"), RemoteTargets.fileUse("tv.JSON", "u"))
        assertEquals(ConfigChange(ConfigKind.Live, "u"), RemoteTargets.fileUse("iptv.m3u", "u"))
        assertEquals(ConfigChange(ConfigKind.Live, "u"), RemoteTargets.fileUse("list.txt", "u"))
        assertNull(RemoteTargets.fileUse("movie.mp4", "u"))
        assertNull(RemoteTargets.fileUse("README", "u"))
    }
}
