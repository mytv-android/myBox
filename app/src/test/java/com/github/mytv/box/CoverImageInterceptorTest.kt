package com.github.mytv.box

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.URLEncoder

class CoverImageInterceptorTest {
    private fun tmdb(tier: String) = "https://image.tmdb.org/t/p/$tier/a.jpg"
    private fun douban(tier: Char) = "https://img9.doubanio.com/view/photo/${tier}_ratio_poster/public/p1.jpg"

    @Test fun `tmdb poster takes the smallest tier that fills the card`() {
        // 手机 108 dp、平板 132 dp、电视 150 dp 的海报卡片，和手机整屏 Hero
        assertEquals(tmdb("w342"), coverUrlFor(tmdb("w342"), 275, 413))
        assertEquals(tmdb("w500"), coverUrlFor(tmdb("w342"), 354, 531))
        assertEquals(tmdb("w1280"), coverUrlFor(tmdb("w342"), 1080, 1426))
    }

    @Test fun `tmdb tier goes down as well as up`() {
        assertEquals(tmdb("w500"), coverUrlFor(tmdb("w1280"), 450, 253))
        assertEquals(tmdb("w342"), coverUrlFor(tmdb("h632"), 200, 300))
        // 方框里可能是剧照，按 16:9 取宽
        assertEquals(tmdb("w500"), coverUrlFor(tmdb("h632"), 200, 200))
        assertEquals(tmdb("w500"), coverUrlFor(tmdb("original"), 480, 270))
    }

    @Test fun `tmdb backdrop in a portrait box is sized by its height`() {
        // 1426 px 高的竖框里放 16:9 剧照，要 2535 px 宽才铺得满
        assertEquals(tmdb("original"), coverUrlFor(tmdb("w1280"), 1080, 1426))
    }

    @Test fun `full screen and unknown sizes take the original`() {
        assertEquals(tmdb("original"), coverUrlFor(tmdb("w1280"), 1920, 1080))
        assertEquals(tmdb("original"), coverUrlFor(tmdb("w342"), null, null))
        assertEquals(tmdb("original"), coverUrlFor(tmdb("w342"), 500, null))
        assertEquals(douban('l'), coverUrlFor(douban('s'), null, null))
    }

    @Test fun `douban poster takes the smallest tier that fills the card`() {
        assertEquals(douban('s'), coverUrlFor(douban('l'), 260, 390))
        assertEquals(douban('m'), coverUrlFor(douban('s'), 275, 413))
        assertEquals(douban('l'), coverUrlFor(douban('m'), 1080, 1426))
    }

    @Test fun `douban header suffix survives`() {
        val suffix = "@Referer=https://movie.douban.com/@User-Agent=PC_UA"
        assertEquals(douban('m') + suffix, coverUrlFor(douban('s') + suffix, 300, 450))
    }

    @Test fun `other hosts stay as is`() {
        val siteCover = "https://pic.example.com/upload/vod/20231201-1/a.jpg"
        assertEquals(siteCover, coverUrlFor(siteCover, 275, 413))
        val logo = "https://live.example.com/logo/tv.png?w=120"
        assertEquals(logo, coverUrlFor(logo, 80, 80))
    }

    @Test fun `spider image proxy changes the inner url`() {
        val proxied = "http://127.0.0.1:9978/proxy?do=image&url=${URLEncoder.encode(douban('s'), "UTF-8")}&cache=86400"
        val out = proxiedCoverUrlFor(proxied, 500, 750).toHttpUrlOrNull()!!
        assertEquals("image", out.queryParameter("do"))
        assertEquals(douban('m'), out.queryParameter("url"))
        assertEquals("86400", out.queryParameter("cache"))
    }

    @Test fun `other proxy requests stay as is`() {
        val js = "http://127.0.0.1:9978/proxy?do=js&url=x"
        assertEquals(js, proxiedCoverUrlFor(js, 275, 413))
        val inner = URLEncoder.encode("https://pic.example.com/a.jpg", "UTF-8")
        val ownCover = "http://127.0.0.1:9978/proxy?do=image&url=$inner"
        assertEquals(ownCover, proxiedCoverUrlFor(ownCover, 275, 413))
    }
}
