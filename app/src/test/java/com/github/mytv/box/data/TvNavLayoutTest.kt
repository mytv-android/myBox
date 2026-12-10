package com.github.mytv.box.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvNavLayoutTest {
    @Test
    fun `默认顺序显示全部入口`() {
        assertEquals(TvNavDestination.entries.toList(), TvNavLayout.defaults().map { it.destination })
        assertTrue(TvNavLayout.defaults().none { it.hidden })
    }

    @Test
    fun `读取时去掉未知和重复项并补全以后新增的入口`() {
        val items = TvNavLayout.parse("search,home,search,unknown", "live,home,unknown")
        assertEquals(
            listOf(
                TvNavDestination.Search,
                TvNavDestination.Home,
                TvNavDestination.Live,
                TvNavDestination.Library,
                TvNavDestination.Mine,
            ),
            items.map { it.destination },
        )
        assertTrue(items.first { it.destination == TvNavDestination.Live }.hidden)
        assertFalse(items.first { it.destination == TvNavDestination.Home }.hidden)
    }

    @Test
    fun `上移下移会交换位置并在边界保持不动`() {
        val moved = TvNavLayout.move(TvNavLayout.defaults(), TvNavDestination.Search, -1)
        assertEquals(
            listOf(
                TvNavDestination.Home,
                TvNavDestination.Search,
                TvNavDestination.Live,
                TvNavDestination.Library,
                TvNavDestination.Mine,
            ),
            moved.map { it.destination },
        )
        assertEquals(TvNavLayout.defaults(), TvNavLayout.move(TvNavLayout.defaults(), TvNavDestination.Home, -1))
        assertEquals(TvNavLayout.defaults(), TvNavLayout.move(TvNavLayout.defaults(), TvNavDestination.Mine, 1))
    }

    @Test
    fun `首页和我的不能隐藏`() {
        var items = TvNavLayout.setHidden(TvNavLayout.defaults(), TvNavDestination.Live, true)
        items = TvNavLayout.setHidden(items, TvNavDestination.Library, true)
        items = TvNavLayout.setHidden(items, TvNavDestination.Home, true)
        items = TvNavLayout.setHidden(items, TvNavDestination.Mine, true)
        assertEquals(listOf(TvNavDestination.Live, TvNavDestination.Library), items.filter { it.hidden }.map { it.destination })
    }

    @Test
    fun `保存值再读取仍保持顺序和显隐`() {
        val original = TvNavLayout.setHidden(
            TvNavLayout.move(TvNavLayout.defaults(), TvNavDestination.Mine, -3),
            TvNavDestination.Search,
            true,
        )
        val restored = TvNavLayout.parse(TvNavLayout.orderValue(original), TvNavLayout.hiddenValue(original))
        assertEquals(original, restored)
    }
}
