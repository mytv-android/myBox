package com.github.mytv.box.share

import com.github.mytv.box.ui.navigation.DetailRoute
import com.github.mytv.box.ui.navigation.HistoryRoute
import com.github.mytv.box.ui.navigation.LiveRoute
import com.github.mytv.box.ui.navigation.SearchQueryRoute
import com.github.mytv.box.ui.navigation.SearchRoute
import com.github.mytv.box.ui.navigation.SettingsRoute
import com.github.mytv.box.ui.navigation.VodPlayerRoute
import com.github.mytv.box.ui.remote.RemoteManageRoute
import com.github.mytv.box.ui.scan.QrScanRoute
import com.github.mytv.box.vod.DoubanHot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareClassifierTest {
    @Test fun `文字里找出第一个链接`() {
        assertEquals("https://a.com/x.json", ShareClassifier.extractLink("看看这个 https://a.com/x.json，挺好用"))
        assertEquals("magnet:?xt=urn:btih:abc&dn=movie", ShareClassifier.extractLink("magnet:?xt=urn:btih:abc&dn=movie"))
        assertEquals("thunder://QUFodHRw", ShareClassifier.extractLink("迅雷 thunder://QUFodHRw 。"))
        assertNull(ShareClassifier.extractLink("没有链接的一段话"))
    }

    @Test fun `扩展名去掉参数和片段`() {
        assertEquals("m3u8", ShareClassifier.extension("https://a.com/live/index.M3U8?token=1#t"))
        assertEquals("json", ShareClassifier.extension("tvbox.json"))
        assertEquals("", ShareClassifier.extension("https://a.com/api"))
    }

    @Test fun `点播配置看出站点和解析数`() {
        val v = ShareClassifier.classify("""{"spider":"x.jar","sites":[{"key":"a"},{"key":"b"}],"parses":[{"name":"p"}]}""", "application/json", "https://a.com/c.json")
        assertEquals(ShareKind.VodConfig, v.kind)
        assertEquals("TVBox 点播配置，2 个站点，1 个解析", v.summary)
        assertEquals(ShareAction.AddConfig, ShareClassifier.actions(v.kind).first())
    }

    @Test fun `多仓订阅也算点播配置`() {
        val v = ShareClassifier.classify("""{"urls":[{"name":"线路一","url":"http://x"},{"name":"线路二","url":"http://y"}]}""")
        assertEquals(ShareKind.VodConfig, v.kind)
        assertEquals("多仓订阅，2 条线路", v.summary)
    }

    @Test fun `加密配置靠关键字认出来`() {
        val v = ShareClassifier.classify("""**base64-ish**{"sites":[ broken""", "text/plain", "https://a.com/c")
        assertEquals(ShareKind.VodConfig, v.kind)
    }

    @Test fun `m3u 频道列表和 HLS 视频分得开`() {
        val live = ShareClassifier.classify("#EXTM3U\n#EXTINF:-1,CCTV1\nhttp://a/1\n#EXTINF:-1,CCTV2\nhttp://a/2\n", null, "https://a.com/live.m3u")
        assertEquals(ShareKind.LiveList, live.kind)
        assertEquals("m3u 频道列表，2 个频道", live.summary)
        assertEquals(ShareAction.AddLive, ShareClassifier.actions(live.kind).first())

        val hls = ShareClassifier.classify("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:10\n#EXTINF:10,\n0.ts\n", "application/vnd.apple.mpegurl", "https://a.com/v/index.m3u8")
        assertEquals(ShareKind.Playable, hls.kind)
        assertEquals("HLS 视频（m3u8）", hls.summary)
        assertEquals(ShareAction.Play, ShareClassifier.actions(hls.kind).first())
    }

    @Test fun `服务器给 audio x-mpegurl 的频道列表仍是频道列表`() {
        val head = "#EXTM3U x-tvg-url=\"http://a/epg.xml\"\n#EXTINF:-1 group-title=\"央视\",CCTV1\nhttp://a/1.m3u8\n#EXTINF:-1,CCTV2\nhttp://a/2.m3u8\n"
        assertEquals(ShareKind.LiveList, ShareClassifier.classify(head, "audio/x-mpegurl; charset=utf-8", "http://a.com/live.m3u").kind)
        // 有些直播源用 .m3u8 结尾，内容决定
        assertEquals(ShareKind.LiveList, ShareClassifier.classify(head, "application/vnd.apple.mpegurl", "http://a.com/tv.m3u8").kind)
        // 分享进来的 .m3u 文件：只看类型猜不出，要读内容
        assertEquals(null, ShareClassifier.guess("live.m3u", "audio/x-mpegurl"))
        assertEquals(ShareKind.Playable, ShareClassifier.guess("index.m3u8", "application/vnd.apple.mpegurl"))
        assertEquals(ShareKind.Playable, ShareClassifier.guess("song.mp3", "audio/mpeg"))
    }

    @Test fun `txt 频道列表`() {
        val v = ShareClassifier.classify("央视,#genre#\nCCTV1,http://a/1\nCCTV2,http://a/2\n", "text/plain", "https://a.com/tv.txt")
        assertEquals(ShareKind.LiveList, v.kind)
        assertEquals("txt 频道列表，2 个频道", v.summary)
    }

    @Test fun `视频看名字和类型就够`() {
        assertEquals(ShareKind.Playable, ShareClassifier.classify("", "video/mp4", "movie.mp4").kind)
        assertEquals("视频（mkv）", ShareClassifier.classify("", null, "https://a.com/a.mkv").summary)
        assertEquals("磁力链接", ShareClassifier.classify("", null, "magnet:?xt=urn:btih:abc").summary)
        assertEquals("种子文件", ShareClassifier.classify("", "application/x-bittorrent", "a.torrent").summary)
        assertEquals(ShareKind.Playable, ShareClassifier.guess("thunder://abc"))
    }

    @Test fun `字幕只给加载字幕一个动作`() {
        val v = ShareClassifier.classify("1\n00:00:01,000 --> 00:00:02,000\n你好\n", null, "a.srt")
        assertEquals(ShareKind.Subtitle, v.kind)
        assertEquals(listOf(ShareAction.LoadSubtitle), ShareClassifier.actions(v.kind))
        assertEquals(ShareKind.Subtitle, ShareClassifier.guess("x", "application/x-subrip"))
    }

    @Test fun `认不出来的东西`() {
        assertEquals(ShareKind.Unknown, ShareClassifier.classify("<html><body>hi</body></html>", "text/html", "https://a.com/").kind)
        assertEquals(ShareKind.Unknown, ShareClassifier.classify("随便一段话").kind)
        assertNull(ShareClassifier.guess("https://a.com/api"))
    }

    @Test fun `磁力链接的名字取 dn`() {
        assertEquals("我的电影", ShareInspector.nameOf("magnet:?xt=urn:btih:abc&dn=%E6%88%91%E7%9A%84%E7%94%B5%E5%BD%B1"))
        assertEquals("磁力链接", ShareInspector.nameOf("magnet:?xt=urn:btih:abc"))
        assertEquals("c.json", ShareInspector.nameOf("https://a.com/x/c.json?t=1"))
        assertEquals("a_b_.txt", ShareInspector.safeName("a/b?.txt"))
    }
}

class DeepLinksTest {
    @Test fun `接着播的链接来回一致，返回栈是详情加播放`() {
        val link = DeepLinks.play("csp_a", "id/1", "名字 & 符号", "https://p/1.jpg?a=b", "线路一", 3)
        val t = DeepLinks.parse(link) as DeepLinkTarget.Stack
        assertEquals(
            listOf(
                DetailRoute("csp_a", "id/1", "名字 & 符号", "https://p/1.jpg?a=b"),
                VodPlayerRoute("csp_a", "id/1", "名字 & 符号", "https://p/1.jpg?a=b", "线路一", 3),
            ),
            t.stack,
        )
    }

    @Test fun `没有线路时只打开详情`() {
        val t = DeepLinks.parse(DeepLinks.play("s", "1", "n", null, null, 0)) as DeepLinkTarget.Stack
        assertEquals(listOf(DetailRoute("s", "1", "n", null)), t.stack)
    }

    @Test fun `各个入口`() {
        assertEquals(DeepLinkTarget.Stack(listOf(HistoryRoute)), DeepLinks.parse("mybox://history"))
        assertEquals(DeepLinkTarget.SwitchTo(SearchRoute), DeepLinks.parse("mybox://search"))
        assertEquals(DeepLinkTarget.Stack(listOf(SearchQueryRoute("繁花"))), DeepLinks.parse("mybox://search?q=%E7%B9%81%E8%8A%B1"))
        assertEquals(DeepLinkTarget.SwitchTo(LiveRoute), DeepLinks.parse("MYBOX://live"))
        assertEquals(DeepLinkTarget.Stack(listOf(SettingsRoute("network", "network.doh"))), DeepLinks.parse("mybox://settings?group=network&item=network.doh"))
        // 扫码推送：手机上扫码，电视上是远程管理
        assertEquals(DeepLinkTarget.Stack(listOf(QrScanRoute)), DeepLinks.parse("mybox://push"))
        assertEquals(DeepLinkTarget.Stack(listOf(RemoteManageRoute)), DeepLinks.parse("mybox://push", tv = true))
        assertEquals(DeepLinkTarget.Stack(listOf(RemoteManageRoute)), DeepLinks.parse("mybox://remote"))
        assertNull(DeepLinks.parse("https://a.com/play"))
        assertNull(DeepLinks.parse("mybox://unknown"))
        assertNull(DeepLinks.parse("mybox://play?site=a"))
    }
}

class DoubanHotTest {
    @Test fun `解析热门并交替合并`() {
        val movies = DoubanHot.parse("""{"subjects":[{"rate":"7.5","title":"电影一","cover":"https://img1.doubanio.com/a.jpg","id":"1","episodes_info":""},{"rate":"","title":"电影二","cover":"","id":"2"}]}""")
        val tv = DoubanHot.parse("""{"subjects":[{"rate":"8.1","title":"剧一","cover":"https://img1.doubanio.com/b.jpg","id":"3","episodes_info":"更新至10集"},{"title":"电影一"}]}""")
        assertEquals("msearch:电影一", movies[0].vodId)
        assertEquals("豆瓣 7.5", movies[0].vodRemarks)
        assertNull(movies[1].vodPic)
        assertNull(movies[1].vodRemarks)
        assertEquals("豆瓣 8.1 · 更新至10集", tv[0].vodRemarks)
        val merged = DoubanHot.merge(listOf(movies, tv))
        assertEquals(listOf("电影一", "剧一", "电影二"), merged.map { it.vodName })
        assertTrue(DoubanHot.isSearch(merged[1]))
    }

    @Test fun `new_search_subjects 的 data 也认，坏数据返回空`() {
        assertEquals(1, DoubanHot.parse("""{"data":[{"title":"甲","cover":"https://x/y.jpg","rate":"9.0"}]}""").size)
        assertTrue(DoubanHot.parse("<html>请登录</html>").isEmpty())
        assertTrue(DoubanHot.parse("""{"msg":"rate limit"}""").isEmpty())
    }
}
