@file:Suppress("DEPRECATION")

package com.github.mytv.box.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListPrefetchResultScope
import androidx.compose.foundation.lazy.LazyListPrefetchScope
import androidx.compose.foundation.lazy.layout.LazyLayoutPrefetchState.PrefetchHandle
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

/** 横排卡片的预取：提前备哪几张、什么时候取消。 */
@OptIn(ExperimentalFoundationApi::class)
class ShelfPrefetchTest {
    /** 还占着的预取，按排队顺序。 */
    private val held = LinkedHashSet<Int>()
    private val urgent = HashSet<Int>()
    private val scope = object : LazyListPrefetchScope {
        override fun schedulePrefetch(index: Int, onPrefetchFinished: (LazyListPrefetchResultScope.() -> Unit)?): PrefetchHandle {
            held += index
            // PrefetchHandle 是密封接口，Kotlin 里不能另写实现
            return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(PrefetchHandle::class.java)) { _, method, _ ->
                when (method.name) {
                    "cancel" -> held -= index
                    "markAsUrgent" -> urgent += index
                }
                null
            } as PrefetchHandle
        }
    }

    private class Item(override val index: Int, override val offset: Int) : LazyListItemInfo {
        override val key: Any get() = index
        override val size = 100
    }

    /** 每张 100 px、视口 400 px，从 [from] 张开始，已经滑过 [scrolled] px。 */
    private class Info(from: Int, scrolled: Int = 0, override val totalItemsCount: Int = 20) : LazyListLayoutInfo {
        override val visibleItemsInfo = (from until totalItemsCount).map { Item(it, (it - from) * 100 - scrolled) }.filter { it.offset < 400 }
        override val viewportStartOffset = 0
        override val viewportEndOffset = 400
        override val orientation = Orientation.Horizontal
    }

    private fun ShelfPrefetch.scroll(delta: Float, info: Info) {
        with(this) { scope.onVisibleItemsUpdated(info) }
        with(this) { scope.onScroll(delta, info) }
    }

    @Test
    fun `没横滑过的行不预取`() {
        with(ShelfPrefetch(4, tv = true)) { scope.onVisibleItemsUpdated(Info(0)) }
        assertEquals(emptySet<Int>(), held)
    }

    @Test
    fun `往前滑备两张，电视身后留一张`() {
        ShelfPrefetch(4, tv = false).scroll(-10f, Info(3))
        assertEquals(listOf(7, 8), held.toList())
        held.clear()
        ShelfPrefetch(4, tv = true).scroll(-10f, Info(3))
        assertEquals(listOf(7, 2, 8), held.toList())
    }

    @Test
    fun `掉头后取消原方向，改备另一边`() {
        val p = ShelfPrefetch(4, tv = false)
        p.scroll(-10f, Info(3))
        p.scroll(10f, Info(3))
        assertEquals(listOf(2, 1), held.toList())
    }

    @Test
    fun `到头不越界，条目数变了重新备`() {
        val p = ShelfPrefetch(4, tv = false)
        p.scroll(-10f, Info(16))
        assertEquals(emptySet<Int>(), held)
        p.scroll(-10f, Info(16, totalItemsCount = 30))
        assertEquals(listOf(20, 21), held.toList())
    }

    @Test
    fun `下一帧就要露出来的标为紧急`() {
        ShelfPrefetch(4, tv = false).scroll(-10f, Info(3))
        assertEquals(setOf(7), urgent)
        urgent.clear()
        // 只滑进半张：最后一张还有 50 px 在屏幕外
        ShelfPrefetch(4, tv = false).scroll(-10f, Info(3, scrolled = 50))
        assertEquals(emptySet<Int>(), urgent)
    }

    @Test
    fun `一屏张数`() {
        assertEquals(4, shelfVisibleCount(1080, 311f))
        assertEquals(2, shelfVisibleCount(0, 100f))
        assertEquals(14, shelfVisibleCount(1920, 10f))
    }
}
