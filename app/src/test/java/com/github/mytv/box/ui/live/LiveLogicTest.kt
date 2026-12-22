package com.github.mytv.box.ui.live

import com.github.mytv.box.tvbox.Live
import com.github.mytv.box.tvbox.live.LiveChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveLogicTest {
    @Test
    fun localSourceLabelsDoNotExposePaths() {
        assertEquals("本地文件", liveUrlLabel("file:///storage/emulated/0/TV/JSIPTV.m3u"))
        // 电视上手填的就是不带协议的绝对路径
        assertEquals("本地文件", liveUrlLabel("/storage/emulated/0/TV/JSIPTV.m3u"))
        assertEquals("本地文件", liveUrlLabel(" /storage/emulated/0/TV/JSIPTV.m3u "))
        assertEquals("本地文件", liveUrlLabel("content://com.android.externalstorage.documents/document/primary%3ATV%2FJSIPTV.m3u"))
        assertEquals("https://example.com", liveUrlLabel("https://example.com/tv.m3u?token=secret"))
    }

    @Test
    fun newlyAddedSourceWinsOverWatchHistory() {
        val items = listOf(
            LiveSourceItem(0, Live(name = "旧源", url = "file:///storage/emulated/0/TV/old.m3u")),
            LiveSourceItem(10_000, Live(name = "刚选的文件", url = "content://documents/new.m3u")),
        )
        assertEquals(10_000, chooseLiveSourceIndex(items, pending = 10_000, remembered = "旧源"))
        assertEquals(0, chooseLiveSourceIndex(items, pending = null, remembered = "旧源"))
    }

    @Test
    fun numberInputWaitsOneAndHalfSeconds() {
        val input = ChannelNumberInput()
        assertEquals("0", input.input(0, 1_000))
        assertEquals("02", input.input(2, 1_400))
        assertFalse(input.isDue(2_000))
        assertEquals(900L, input.remaining(2_000))
        assertTrue(input.isDue(2_900))
        assertEquals("02", input.commit())
        assertEquals("", input.text)
        assertNull(input.commit())
    }

    @Test
    fun numberInputRestartsAfterMaxDigits() {
        val input = ChannelNumberInput(maxDigits = 3)
        input.input(1, 0)
        input.input(2, 0)
        input.input(3, 0)
        assertEquals("4", input.input(4, 0))
        assertEquals("", input.backspace(0))
    }

    @Test
    fun stepWithinGroup() {
        val sizes = listOf(3, 2)
        assertEquals(ChannelRef(0, 1), ChannelNavigator.step(sizes, ChannelRef(0, 0), 1, reverse = false, crossGroup = true))
        assertEquals(ChannelRef(0, 0), ChannelNavigator.step(sizes, ChannelRef(0, 1), 1, reverse = true, crossGroup = true))
    }

    @Test
    fun stepAcrossGroups() {
        val sizes = listOf(3, 0, 2)
        // 组尾进入下一个非空组的第一个
        assertEquals(ChannelRef(2, 0), ChannelNavigator.step(sizes, ChannelRef(0, 2), 1, reverse = false, crossGroup = true))
        // 组头进入上一组（绕回最后一组）的最后一个
        assertEquals(ChannelRef(2, 1), ChannelNavigator.step(sizes, ChannelRef(0, 0), -1, reverse = false, crossGroup = true))
        // 跳过不可进入的组
        assertEquals(ChannelRef(0, 0), ChannelNavigator.step(sizes, ChannelRef(0, 2), 1, reverse = false, crossGroup = true) { it != 2 })
    }

    @Test
    fun stepWrapsInsideGroupWhenCrossGroupOff() {
        val sizes = listOf(3, 2)
        assertEquals(ChannelRef(0, 0), ChannelNavigator.step(sizes, ChannelRef(0, 2), 1, reverse = false, crossGroup = false))
        assertEquals(ChannelRef(0, 2), ChannelNavigator.step(sizes, ChannelRef(0, 0), -1, reverse = false, crossGroup = false))
    }

    @Test
    fun findByNumber() {
        val groups = listOf(
            listOf(LiveChannel("CCTV-1", number = "001"), LiveChannel("CCTV-5", number = "005")),
            listOf(LiveChannel("湖南卫视", number = "025"), LiveChannel("无号频道")),
        )
        assertEquals(ChannelRef(0, 1), ChannelNavigator.findByNumber(groups, "5"))
        assertEquals(ChannelRef(1, 0), ChannelNavigator.findByNumber(groups, "025"))
        // 没有这个号时按全局第 N 个
        assertEquals(ChannelRef(1, 1), ChannelNavigator.findByNumber(groups, "4"))
        assertNull(ChannelNavigator.findByNumber(groups, "99"))
        // 加锁组不参与
        assertNull(ChannelNavigator.findByNumber(groups, "25") { it != 1 })
    }

    @Test
    fun displayNumbers() {
        assertEquals("005", ChannelNavigator.displayNumber(LiveChannel("a", number = "5"), 0))
        assertEquals("A1", ChannelNavigator.displayNumber(LiveChannel("a", number = "A1"), 0))
        assertEquals("013", ChannelNavigator.displayNumber(LiveChannel("a"), 12))
    }

    @Test
    fun netSpeed() {
        assertEquals("512 B/s", formatNetSpeed(512))
        assertEquals("640 KB/s", formatNetSpeed(640 * 1024))
        assertEquals("2.4 MB/s", formatNetSpeed((2.4 * 1024 * 1024).toLong()))
    }

    @Test
    fun epgDatesFollowCatchupDays() {
        val today = java.time.LocalDate.of(2026, 11, 13)
        val dates = epgDates(today, 3)
        assertEquals(today.minusDays(3), dates.first())
        assertEquals(today.plusDays(1), dates.last())
        assertEquals("今天", dateLabel(today, today))
        assertEquals("昨天", dateLabel(today.minusDays(1), today))
        assertEquals("周三 11 日", dateLabel(today.minusDays(2), today))
    }
}
