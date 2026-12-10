package com.github.mytv.box.tvbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayUrlParserTest {

    @Test
    fun twoLines_standardFormat() {
        val lines = PlayUrlParser.parse(
            "zuidam3u8$$\$zuidaall",
            "第01集\$http://v/1.m3u8#第02集\$http://v/2.m3u8$$\$第01集\$http://v/1.mp4",
        )
        assertEquals(
            listOf(
                PlayLine("zuidam3u8", listOf(Episode("第01集", "http://v/1.m3u8"), Episode("第02集", "http://v/2.m3u8"))),
                PlayLine("zuidaall", listOf(Episode("第01集", "http://v/1.mp4"))),
            ),
            lines,
        )
    }

    @Test
    fun trailingAndRepeatedHashAreIgnored() {
        val lines = PlayUrlParser.parse("a", "第1集\$http://v/1.m3u8##第2集\$http://v/2.m3u8#")
        assertEquals(listOf("第1集", "第2集"), lines.single().episodes.map { it.name })
    }

    @Test
    fun missingDollar_usesWholeItemAsUrlAndNumbersTheName() {
        val lines = PlayUrlParser.parse("a", "http://v/1.m3u8#http://v/2.m3u8")
        assertEquals(listOf(Episode("01", "http://v/1.m3u8"), Episode("02", "http://v/2.m3u8")), lines.single().episodes)
    }

    @Test
    fun emptyNameAndEmptyUrl() {
        val episodes = PlayUrlParser.parseEpisodes("\$http://v/1.m3u8#第2集$#第3集\$\$http://v/3.m3u8#第4集\$http://v/4.m3u8\$extra")
        assertEquals(
            listOf(Episode("01", "http://v/1.m3u8"), Episode("第3集", "http://v/3.m3u8"), Episode("第4集", "http://v/4.m3u8")),
            episodes,
        )
    }

    @Test
    fun emptyLinesAreSkipped() {
        val lines = PlayUrlParser.parse("a$$\$b$$\$c", "$$\$第1集\$http://v/b.m3u8$$\$  ")
        assertEquals(listOf(PlayLine("b", listOf(Episode("第1集", "http://v/b.m3u8")))), lines)
    }

    @Test
    fun moreFlagsThanUrlGroups_extraFlagsDropped() {
        val lines = PlayUrlParser.parse("a$$\$b$$\$c", "1\$http://v/a.m3u8")
        assertEquals(listOf("a"), lines.map { it.flag })
    }

    @Test
    fun moreUrlGroupsThanFlags_defaultNames() {
        val lines = PlayUrlParser.parse("a", "1\$http://v/a.m3u8$$\$1\$http://v/b.m3u8")
        assertEquals(listOf("a", "线路2"), lines.map { it.flag })
        assertEquals(listOf("线路1"), PlayUrlParser.parse(null, "1\$http://v/a.m3u8").map { it.flag })
        assertEquals(listOf("线路1", "b"), PlayUrlParser.parse(" $$\$b", "1\$u1$$\$1\$u2").map { it.flag })
    }

    @Test
    fun nullOrBlankInputs() {
        assertEquals(emptyList<PlayLine>(), PlayUrlParser.parse("a", null))
        assertEquals(emptyList<PlayLine>(), PlayUrlParser.parse("a", "  "))
        assertEquals(emptyList<PlayLine>(), PlayUrlParser.parse(null, null))
    }

    @Test
    fun duplicatesInOneLineAreRemoved_newlineSeparatorAccepted() {
        val episodes = PlayUrlParser.parseEpisodes("第1集\$http://v/1.m3u8#第1集\$http://v/1.m3u8\n第2集\$http://v/2.m3u8")
        assertEquals(listOf("第1集", "第2集"), episodes.map { it.name })
    }

    @Test
    fun mediaUrlDetection() {
        val media = listOf(
            "http://v.example.com/1/index.m3u8",
            "https://cdn.example.com/a.mp4?sign=abc&t=1",
            "https://cdn.example.com/a.M3U8",
            "https://cdn.example.com/live/a.flv",
            "https://cdn.example.com/hls/a.m3u8/index",
            "https://cdn.example.com/play?type=m3u8",
            "https://cdn.example.com/get?id=1&format=mp4",
            "https://v3-dy-o.zjcdn.com/abc/video/tos/cn/tos-cn-ve-15/xxx/",
            "rtmp://live.example.com/app/stream",
            "https://cdn.example.com/a.mkv",
            // P2P（规范 §5.10）：交给 BT 引擎直接播，不走解析
            "magnet:?xt=urn:btih:abc",
            "thunder://QUFodHRwOi8veC95Lm1wNFpa",
            "ed2k://|file|a.mkv|1|0123456789ABCDEF0123456789ABCDEF|/",
            "https://bt.example.com/files/a.torrent",
            "https://bt.example.com/get?id=1&format=torrent",
        )
        val pages = listOf(
            "https://v.qq.com/x/cover/abc/def.html",
            "https://jx.example.com/?url=https://v.qq.com/a.m3u8",
            "https://www.iqiyi.com/v_19rr.html?vfm=1",
            "https://www.youtube.com/watch?v=abc",
            "https://site.mov/watch/1",
            "ftp://x/a.mp4",
            "",
            "https://bt.example.com/torrent/list.html",
        )
        media.forEach { assertTrue("should be media: $it", MediaUrls.isMediaUrl(it)) }
        pages.forEach { assertFalse("should not be media: $it", MediaUrls.isMediaUrl(it)) }
    }
}
