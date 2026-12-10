package com.github.mytv.box.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImageUrlsTest {
    @Test fun `tmdb thumbnails become original`() {
        assertEquals("https://image.tmdb.org/t/p/original/a.jpg", heroImageUrl("https://image.tmdb.org/t/p/w342/a.jpg"))
        assertEquals("https://image.tmdb.org/t/p/original/a.jpg", heroImageUrl("https://image.tmdb.org/t/p/w1280/a.jpg"))
    }

    @Test fun `douban small poster becomes large`() {
        assertEquals(
            "https://img9.doubanio.com/view/photo/l_ratio_poster/public/p1.jpg",
            heroImageUrl("https://img9.doubanio.com/view/photo/s_ratio_poster/public/p1.jpg"),
        )
    }

    @Test fun `douban header suffix survives`() {
        val suffix = "@Referer=https://movie.douban.com/@User-Agent=PC_UA"
        assertEquals(
            "https://img9.doubanio.com/view/photo/l_ratio_poster/public/p1.jpg$suffix",
            heroImageUrl("https://img9.doubanio.com/view/photo/s_ratio_poster/public/p1.jpg$suffix"),
        )
    }

    @Test fun `other urls stay as is`() {
        assertEquals("https://example.com/a.jpg", heroImageUrl("https://example.com/a.jpg"))
        assertNull(heroImageUrl(null))
    }
}
