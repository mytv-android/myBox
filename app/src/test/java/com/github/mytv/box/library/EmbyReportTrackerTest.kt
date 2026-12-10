package com.github.mytv.box.library

import com.github.mytv.box.library.emby.EmbyReportTracker
import com.github.mytv.box.library.emby.PlaybackRow
import com.github.mytv.box.library.emby.ReportEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 历史表 → Emby 开始 / 进度 / 停止 的翻译。 */
class EmbyReportTrackerTest {
    private val key = "emby:srv_user"

    private fun row(id: String, time: Long, pos: Long, finished: Boolean = false, source: String = key) =
        PlaybackRow(source, id, time, pos, 7_200_000, finished)

    @Test
    fun firstSnapshotIsBaselineOnly() {
        val t = EmbyReportTracker()
        assertTrue(t.onRows(listOf(row("a", 100, 10_000), row("b", 90, 5_000)), now = 1_000).isEmpty())
        assertEquals(0, t.activeCount)
    }

    @Test
    fun startProgressPauseAndIdleStop() {
        val t = EmbyReportTracker(idleStopMs = 15_000)
        t.onRows(emptyList(), now = 0)

        val start = t.onRows(listOf(row("a", 1_000, 60_000)), now = 1_000)
        assertEquals(listOf(ReportEvent.Start(key, "a", 60_000)), start)

        val progress = t.onRows(listOf(row("a", 6_000, 65_000)), now = 6_000)
        assertEquals(listOf(ReportEvent.Progress(key, "a", 65_000, paused = false)), progress)

        // 位置没动但记录更新了（播放页退出时写的一次）→ 暂停
        val paused = t.onRows(listOf(row("a", 8_000, 65_000)), now = 8_000)
        assertEquals(listOf(ReportEvent.Progress(key, "a", 65_000, paused = true)), paused)

        // 同一份快照再来一次不重复上报
        assertTrue(t.onRows(listOf(row("a", 8_000, 65_000)), now = 9_000).isEmpty())

        assertTrue(t.onTick(now = 20_000).isEmpty())
        assertEquals(listOf(ReportEvent.Stop(key, "a", 65_000)), t.onTick(now = 23_000))
        assertEquals(0, t.activeCount)

        // 停止以后再播：重新开始
        assertEquals(listOf(ReportEvent.Start(key, "a", 70_000)), t.onRows(listOf(row("a", 30_000, 70_000)), now = 30_000))
    }

    @Test
    fun finishedRowStopsImmediately() {
        val t = EmbyReportTracker()
        t.onRows(emptyList(), now = 0)
        t.onRows(listOf(row("a", 1_000, 60_000)), now = 1_000)
        val events = t.onRows(listOf(row("a", 2_000, 7_150_000, finished = true)), now = 2_000)
        assertEquals(listOf(ReportEvent.Stop(key, "a", 7_150_000)), events)
        assertEquals(0, t.activeCount)

        // 一上来就是看完的（拖到结尾）：开始 + 停止，服务器才会标为已看
        val quick = t.onRows(listOf(row("b", 3_000, 7_199_000, finished = true)), now = 3_000)
        assertEquals(listOf(ReportEvent.Start(key, "b", 7_199_000), ReportEvent.Stop(key, "b", 7_199_000)), quick)
    }

    @Test
    fun ignoresOtherSources() {
        val t = EmbyReportTracker()
        t.onRows(emptyList(), now = 0)
        assertTrue(t.onRows(listOf(row("x", 1_000, 1_000, source = "drive:d1"), row("y", 1_000, 1_000, source = "site_a")), now = 1_000).isEmpty())
    }
}
