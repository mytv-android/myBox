package com.github.mytv.box.ui.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ClipboardLinksTest {

    @Test
    fun `文字里夹着的 m3u8 地址能挑出来`() {
        val link = ClipboardLinks.classify("今晚看这个 https://cdn.example.com/v/index.m3u8?token=1 很好看")!!
        assertEquals("https://cdn.example.com/v/index.m3u8?token=1", link.url)
        assertEquals(ClipKind.Video, link.kind)
        assertTrue(link.kind.playable)
        assertEquals("视频链接", link.label)
    }

    @Test
    fun `结尾的标点不算进地址`() {
        assertEquals("https://a.example.com/v.mp4", ClipboardLinks.classify("https://a.example.com/v.mp4。")!!.url)
        assertEquals("https://a.example.com/v.mkv", ClipboardLinks.classify("(https://a.example.com/v.mkv)")!!.url)
    }

    @Test
    fun `竖线后面的请求头拆出来，推送时再拼回去`() {
        val link = ClipboardLinks.classify("https://a.example.com/x.mp4|Referer=https://a.example.com/&User-Agent=okhttp")!!
        assertEquals("https://a.example.com/x.mp4", link.url)
        assertEquals(mapOf("Referer" to "https://a.example.com/", "User-Agent" to "okhttp"), link.headers)
        assertTrue(link.pushText.startsWith("https://a.example.com/x.mp4|"))
        assertTrue(link.pushText.contains("Referer=https://a.example.com/"))
    }

    @Test
    fun `磁力、种子、ed2k、迅雷都算下载链接`() {
        val magnet = ClipboardLinks.classify("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=Movie")!!
        assertEquals(ClipKind.P2p, magnet.kind)
        assertEquals("磁力链接", magnet.label)
        assertEquals(ClipKind.P2p, ClipboardLinks.classify("https://bt.example.com/a/movie.torrent")!!.kind)
        assertEquals(ClipKind.P2p, ClipboardLinks.classify("ed2k://|file|Movie.mkv|1024|0123456789ABCDEF0123456789ABCDEF|/")!!.kind)
        val thunder = "thunder://" + Base64.getEncoder().encodeToString("AAhttp://dl.example.com/movie.mp4ZZ".toByteArray())
        val t = ClipboardLinks.classify(thunder)!!
        assertEquals(ClipKind.P2p, t.kind)
        assertEquals("下载链接", t.label)
        assertTrue(t.kind.playable)
    }

    @Test
    fun `配置、直播源、普通网页分开认`() {
        assertEquals(ClipKind.Config, ClipboardLinks.classify("https://cfg.example.com/tv.json")!!.kind)
        assertEquals(ClipKind.Live, ClipboardLinks.classify("https://live.example.com/iptv.m3u")!!.kind)
        assertEquals(ClipKind.Live, ClipboardLinks.classify("https://live.example.com/list.txt")!!.kind)
        val web = ClipboardLinks.classify("https://www.example.com/news/123")!!
        assertEquals(ClipKind.Web, web.kind)
        assertFalse(web.kind.playable)
        assertFalse(ClipKind.Config.playable)
        // 不带扩展名但写明了 m3u8 的接口地址
        assertEquals(ClipKind.Video, ClipboardLinks.classify("https://api.example.com/play?id=1&type=m3u8")!!.kind)
    }

    @Test
    fun `没有链接、太短、太长都不提示`() {
        assertNull(ClipboardLinks.classify(null))
        assertNull(ClipboardLinks.classify("  "))
        assertNull(ClipboardLinks.classify("今天吃什么"))
        assertNull(ClipboardLinks.classify("http://a.b"))
        assertNull(ClipboardLinks.classify("https://a.example.com/v.mp4 " + "x".repeat(9_000)))
    }
}
