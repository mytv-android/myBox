package com.github.mytv.box.ui.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanUrlsTest {
    private val lan = "192.168.1.8"

    @Test
    fun `本机地址换成局域网 IP，端口和路径不变`() {
        assertEquals("http://192.168.1.8:9978/torrent/abc?i=2", LanUrls.forRemote("http://127.0.0.1:9978/torrent/abc?i=2", lan, 9978))
        assertEquals("http://192.168.1.8/live.m3u8", LanUrls.forRemote("http://localhost/live.m3u8", lan, 9978))
        assertEquals("http://192.168.1.8:8080/a", LanUrls.forRemote("http://[::1]:8080/a", lan, 9978))
        assertEquals("http://192.168.1.8:9978/x", LanUrls.forRemote("http://0.0.0.0:9978/x", lan, 9978))
        assertEquals("http://u:p@192.168.1.8:9978/a", LanUrls.forRemote("http://u:p@127.0.0.1:9978/a", lan, 9978))
    }

    @Test
    fun `外网地址、磁力原样给出去`() {
        val cdn = "https://cdn.example.com/hls/index.m3u8?token=1"
        assertEquals(cdn, LanUrls.forRemote(cdn, lan, 9978))
        assertEquals(cdn, LanUrls.forRemote(cdn, null, 9978))
        val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567"
        assertEquals(magnet, LanUrls.forRemote(magnet, lan, 9978))
    }

    @Test
    fun `没连 Wi-Fi 时本机地址给不出去`() {
        assertNull(LanUrls.forRemote("http://127.0.0.1:9978/proxy?do=js", null, 9978))
        assertNull(LanUrls.forRemote("file:///sdcard/a.mp4", null, 9978))
        assertNull(LanUrls.forRemote("", lan, 9978))
    }

    @Test
    fun `proxy 与 assets 先转成本地服务地址`() {
        assertEquals("http://192.168.1.8:9978/proxy?do=js&url=x", LanUrls.forRemote("proxy://do=js&url=x", lan, 9978))
        assertEquals("http://192.168.1.8:9978/proxy?do=js", LanUrls.forRemote("proxy://?do=js", lan, 9978))
        assertEquals("http://192.168.1.8:9978/js/a.js", LanUrls.forRemote("assets://js/a.js", lan, 9978))
    }

    @Test
    fun `本地文件优先用令牌地址，没有时退回 file 路由`() {
        assertEquals(
            "http://192.168.1.8:9978/file/sdcard/Movies/a%20b.mp4",
            LanUrls.forRemote("file:///sdcard/Movies/a%20b.mp4", lan, 9978),
        )
        var registered: String? = null
        val url = LanUrls.forRemote("file:///sdcard/Movies/a.mp4", lan, 9978) { path ->
            registered = path
            "http://127.0.0.1:9978/local/tok/a.mp4"
        }
        assertEquals("/sdcard/Movies/a.mp4", registered)
        assertEquals("http://192.168.1.8:9978/local/tok/a.mp4", url)
    }

    @Test
    fun `content 地址别的设备打不开`() {
        assertNull(LanUrls.forRemote("content://media/external/video/1", lan, 9978))
    }

    @Test
    fun `isLocalOnly 认得本机地址`() {
        assertTrue(LanUrls.isLocalOnly("http://127.0.0.1:9978/torrent/1"))
        assertTrue(LanUrls.isLocalOnly("file:///sdcard/a.mp4"))
        assertTrue(LanUrls.isLocalOnly("proxy://do=js"))
        assertFalse(LanUrls.isLocalOnly("https://cdn.example.com/a.m3u8"))
        assertFalse(LanUrls.isLocalOnly("magnet:?xt=urn:btih:abc"))
    }
}
