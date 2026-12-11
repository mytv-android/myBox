package com.github.mytv.box

import org.junit.Assert.assertEquals
import org.junit.Test

class CoverImageInterceptorTest {
    @Test fun `tmdb thumbnail sizes become original`() {
        assertEquals("https://image.tmdb.org/t/p/original/a.jpg", bestCoverUrl("https://image.tmdb.org/t/p/w342/a.jpg"))
        assertEquals("https://image.tmdb.org/t/p/original/a.jpg", bestCoverUrl("https://image.tmdb.org/t/p/w500/a.jpg"))
        assertEquals("https://image.tmdb.org/t/p/original/a.jpg", bestCoverUrl("https://image.tmdb.org/t/p/w1280/a.jpg"))
        assertEquals("https://image.tmdb.org/t/p/original/a.jpg", bestCoverUrl("https://image.tmdb.org/t/p/h632/a.jpg"))
        assertEquals("https://image.tmdb.org/t/p/original/a.jpg", bestCoverUrl("https://image.tmdb.org/t/p/original/a.jpg"))
    }

    @Test fun `douban small poster becomes large`() {
        assertEquals(
            "https://img9.doubanio.com/view/photo/l_ratio_poster/public/p1.jpg",
            bestCoverUrl("https://img9.doubanio.com/view/photo/s_ratio_poster/public/p1.jpg"),
        )
        assertEquals(
            "https://img9.doubanio.com/view/photo/l_ratio_poster/public/p1.jpg",
            bestCoverUrl("https://img9.doubanio.com/view/photo/m_ratio_poster/public/p1.jpg"),
        )
    }

    @Test fun `douban header suffix survives`() {
        val suffix = "@Referer=https://movie.douban.com/@User-Agent=PC_UA"
        assertEquals(
            "https://img9.doubanio.com/view/photo/l_ratio_poster/public/p1.jpg$suffix",
            bestCoverUrl("https://img9.doubanio.com/view/photo/s_ratio_poster/public/p1.jpg$suffix"),
        )
    }

    @Test fun `other hosts stay as is`() {
        val siteCover = "https://pic.example.com/upload/vod/20231201-1/a.jpg"
        assertEquals(siteCover, bestCoverUrl(siteCover))
        val logo = "https://live.example.com/logo/tv.png?w=120"
        assertEquals(logo, bestCoverUrl(logo))
    }
}
