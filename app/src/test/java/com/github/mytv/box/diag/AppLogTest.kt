package com.github.mytv.box.diag

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AppLogTest {
    @Before
    fun setUp() {
        AppLog.sink = null
        AppLog.enabled = true
        AppLog.clear()
    }

    @After
    fun tearDown() {
        AppLog.enabled = true
        AppLog.clear()
    }

    @Test
    fun ringBufferKeepsOnlyTheLatestEntries() {
        repeat(AppLog.MAX_ENTRIES + 37) { AppLog.add('I', "T", "第 $it 条", at = it.toLong()) }
        val all = AppLog.snapshot()
        assertEquals(AppLog.MAX_ENTRIES, all.size)
        assertEquals(AppLog.MAX_ENTRIES, AppLog.size)
        assertEquals("第 37 条", all.first().message)
        assertEquals("第 ${AppLog.MAX_ENTRIES + 36} 条", all.last().message)
    }

    @Test
    fun disablingClearsAndStopsRecording() {
        AppLog.i("T", "一条")
        assertEquals(1, AppLog.size)
        AppLog.enabled = false
        assertEquals(0, AppLog.size)
        AppLog.e("T", "关着时不记")
        assertTrue(AppLog.snapshot().isEmpty())
        AppLog.enabled = true
        AppLog.w("T", "又开了")
        assertEquals(listOf("又开了"), AppLog.snapshot().map { it.message })
    }

    @Test
    fun entriesAreRedactedOnWrite() {
        AppLog.e("Player", "Cookie: sid=1\nGET http://h.example/api?wd=片名&token=abc", IllegalStateException("password=hunter2"))
        val msg = AppLog.snapshot().single().message
        assertFalse(msg.contains("片名"))
        assertFalse(msg.contains("abc"))
        assertFalse(msg.contains("sid=1"))
        assertFalse(msg.contains("hunter2"))
        assertTrue(msg.contains("token=${Redactor.MASK}"))
        assertTrue(msg.contains("IllegalStateException"))
    }

    @Test
    fun exportIsOneLinePerEntry() {
        AppLog.add('D', "A", "x", at = 0)
        AppLog.add('W', "B", "y", at = 1)
        val lines = AppLog.exportText().lines()
        assertEquals(2, lines.size)
        assertTrue(lines[0].endsWith("D/A: x"))
        assertTrue(lines[1].endsWith("W/B: y"))
        // 「MM-dd HH:mm:ss.SSS L/…」：级别固定在第 19 个字符（日志页按它上色）
        assertEquals('W', lines[1][19])
    }
}
