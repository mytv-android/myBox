package com.github.mytv.box.system

import org.junit.Assert.assertEquals
import org.junit.Test

/** 小组件缩略图的裁剪：裁成 16:9，竖版海报取偏上的一段。 */
class WidgetThumbnailsTest {
    private fun crop(w: Int, h: Int) = WidgetThumbnails.cropWindow(w, h, WidgetThumbnails.WIDTH, WidgetThumbnails.HEIGHT)

    @Test
    fun `exact 16 by 9 is kept whole`() {
        assertEquals(CropWindow(0, 0, 1280, 720), crop(1280, 720))
    }

    @Test
    fun `wide images are cut on both sides`() {
        // 2.35:1 → 宽 = 720 × 16 / 9 = 1280，左右各裁 (1692 - 1280) / 2
        assertEquals(CropWindow(206, 0, 1280, 720), crop(1692, 720))
    }

    @Test
    fun `portrait posters keep the upper part`() {
        // 300×450 海报：高 = 300 × 9 / 16 = 168，多出的 282 像素里上面留 30%
        assertEquals(CropWindow(0, 84, 300, 168), crop(300, 450))
    }

    @Test
    fun `degenerate sizes do not crash`() {
        assertEquals(CropWindow(0, 0, 0, 0), crop(0, 0))
        val tiny = crop(1, 1000)
        assertEquals(1, tiny.width)
        assertEquals(1, tiny.height)
    }
}
