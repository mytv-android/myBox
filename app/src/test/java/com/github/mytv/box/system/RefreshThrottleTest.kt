package com.github.mytv.box.system

import org.junit.Assert.assertEquals
import org.junit.Test

/** 小组件、电视「继续观看」行的 15 分钟节流。 */
class RefreshThrottleTest {
    private val min = 60_000L

    @Test
    fun `first refresh always runs`() {
        assertEquals(0L, RefreshThrottle(15 * min).delayFor(now = 1_000, signature = "a"))
    }

    @Test
    fun `progress-only changes wait for the window`() {
        val t = RefreshThrottle(RefreshThrottle.FIFTEEN_MINUTES)
        t.markRan(now = 0, signature = "a")
        assertEquals(15 * min - 5_000, t.delayFor(now = 5_000, signature = "a"))
        assertEquals(min, t.delayFor(now = 14 * min, signature = "a"))
        assertEquals(0L, t.delayFor(now = 15 * min, signature = "a"))
        assertEquals(0L, t.delayFor(now = 40 * min, signature = "a"))
    }

    @Test
    fun `changed content and forced refresh run immediately`() {
        val t = RefreshThrottle(15 * min)
        t.markRan(now = 0, signature = listOf("a", "b"))
        assertEquals(0L, t.delayFor(now = 5_000, signature = listOf("b", "a")))
        assertEquals(0L, t.delayFor(now = 5_000, signature = listOf("a")))
        assertEquals(0L, t.delayFor(now = 5_000, signature = listOf("a", "b"), force = true))
        // 结构相同（列表内容相等）时照常节流
        assertEquals(15 * min - 5_000, t.delayFor(now = 5_000, signature = listOf("a", "b")))
    }

    @Test
    fun `window restarts after each refresh`() {
        val t = RefreshThrottle(15 * min)
        t.markRan(now = 0, signature = "a")
        t.markRan(now = 10 * min, signature = "a") // 比如 refreshNow
        assertEquals(15 * min, t.delayFor(now = 10 * min, signature = "a"))
        assertEquals(5 * min, t.delayFor(now = 20 * min, signature = "a"))
    }

    @Test
    fun `clock going backwards does not block refreshes`() {
        val t = RefreshThrottle(15 * min)
        t.markRan(now = 100 * min, signature = "a")
        assertEquals(0L, t.delayFor(now = 50 * min, signature = "a"))
    }
}
