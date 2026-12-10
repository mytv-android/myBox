package com.github.mytv.box.ui.player.danmaku

import com.github.mytv.box.data.DanmakuArea
import com.github.mytv.box.tvbox.danmaku.DanmakuItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DanmakuEngineTest {
    /** 每个字 20 像素宽。 */
    private val measure: (DanmakuItem) -> Float = { it.text.length * 20f }

    private fun config(lines: Int = 3, area: DanmakuArea = DanmakuArea.Lines) =
        DanmakuEngine.Config(width = 1000f, height = 600f, lineHeight = 40f, area = area, maxLines = lines, scrollDurationMs = 5_000, gapPx = 20f)

    @Test
    fun regionAndTracks() {
        assertEquals(3, config(3).trackCount)
        assertEquals(120f, config(3).regionHeight)
        assertEquals(7, config(area = DanmakuArea.Half).trackCount)
        assertEquals(15, config(area = DanmakuArea.Full).trackCount)
    }

    @Test
    fun scrollingMovesFromRightToLeft() {
        val engine = DanmakuEngine(listOf(DanmakuItem(1_000, text = "你好")))
        assertTrue(engine.layout(500, config(), measure).isEmpty())
        val start = engine.layout(1_000, config(), measure).single()
        assertEquals(1000f, start.x, 0.01f)
        val later = engine.layout(2_000, config(), measure).single()
        // 5 秒走完 1000 + 40 像素：1 秒走 208 像素
        assertEquals(1000f - 208f, later.x, 0.5f)
        assertEquals(0f, later.y)
    }

    @Test
    fun overlappingItemsTakeDifferentTracks() {
        val items = (0 until 3).map { DanmakuItem(1_000, text = "弹幕$it") }
        val placed = DanmakuEngine(items).layout(1_000, config(), measure)
        assertEquals(setOf(0f, 40f, 80f), placed.map { it.y }.toSet())
    }

    @Test
    fun itemsAreDroppedWhenTracksAreFull() {
        val items = (0 until 10).map { DanmakuItem(1_000, text = "满屏弹幕$it") }
        val placed = DanmakuEngine(items).layout(1_000, config(lines = 3), measure)
        assertEquals(3, placed.size)
    }

    @Test
    fun trackIsReusedAfterPreviousEntered() {
        val items = listOf(DanmakuItem(1_000, text = "一"), DanmakuItem(1_500, text = "二"))
        val engine = DanmakuEngine(items)
        engine.layout(1_000, config(), measure)
        val placed = engine.layout(1_500, config(), measure)
        // 第一条半秒走了 102 像素，已经完全进场（尾部离右边缘 82 > 20），第二条可以跟在同一轨道
        assertEquals(2, placed.size)
        assertTrue(placed.all { it.y == 0f })
    }

    @Test
    fun fixedItemsStayCentred() {
        val engine = DanmakuEngine(listOf(DanmakuItem(0, DanmakuItem.MODE_TOP, text = "顶部"), DanmakuItem(0, DanmakuItem.MODE_BOTTOM, text = "底部")))
        val placed = engine.layout(100, config(), measure)
        val top = placed.first { it.item.mode == DanmakuItem.MODE_TOP }
        val bottom = placed.first { it.item.mode == DanmakuItem.MODE_BOTTOM }
        assertEquals(480f, top.x, 0.01f)
        assertEquals(0f, top.y)
        assertEquals(80f, bottom.y)
        assertTrue(engine.layout(4_100, config(), measure).isEmpty())
    }

    @Test
    fun seekRebuildsVisibleSet() {
        val items = (0 until 100).map { DanmakuItem(it * 1_000L, text = "第${it}秒") }
        val engine = DanmakuEngine(items)
        engine.layout(1_000, config(), measure)
        // 往后拖到 60 秒：立刻显示 55–60 秒之间进场、还在屏幕上的弹幕
        val placed = engine.layout(60_000, config(), measure)
        assertTrue(placed.isNotEmpty())
        assertTrue(placed.all { it.item.timeMs in 55_000L..60_000L })
        // 往回拖
        val back = engine.layout(10_000, config(), measure)
        assertTrue(back.all { it.item.timeMs in 5_000L..10_000L })
    }

    @Test
    fun unsupportedModesAreIgnored() {
        val engine = DanmakuEngine(listOf(DanmakuItem(0, 7, text = "高级"), DanmakuItem(0, 8, text = "代码"), DanmakuItem(0, text = " ")))
        assertEquals(0, engine.size)
    }

    @Test
    fun speedFactor() {
        assertEquals(3_800L, DanmakuEngine.scrollDurationMs(1f))
        assertEquals(1_900L, DanmakuEngine.scrollDurationMs(0.5f))
        assertEquals(1_900L, DanmakuEngine.scrollDurationMs(0.1f))
    }
}
