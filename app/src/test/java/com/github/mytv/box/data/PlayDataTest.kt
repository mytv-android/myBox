package com.github.mytv.box.data

import com.github.mytv.box.tvbox.Parse
import com.github.mytv.box.tvbox.PlayTarget
import com.github.mytv.box.tvbox.SkipSegment
import com.github.mytv.box.tvbox.Subtitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PlayDataTest {
    @Test
    fun parseStatsKeepLastTwenty() {
        var s = ParseStat()
        repeat(25) { s = s.record(it % 5 != 0, 1_000) }
        assertEquals(20, s.count)
        assertEquals(0.8f, s.successRate, 0.001f)
        s = s.record(false, 1_000).record(false, 1_000).record(false, 1_000)
        assertEquals(3, s.failureStreak)
    }

    @Test
    fun failingParsesMoveToEndOfTheirRun() {
        val plan = listOf(Parse("自动", 4), Parse("甲", 1), Parse("乙", 1), Parse("丙", 1), Parse("网页", 0))
        val stats = mapOf("甲" to ParseStat("000"), "丙" to ParseStat("1"))
        assertEquals(listOf("自动", "乙", "丙", "甲", "网页"), ParseStats.reorder(plan, stats).map { it.name })
    }

    @Test
    fun mergeKeepsSiteExtras() {
        val site = PlayTarget(
            url = "https://page/1.html", needsParse = true, flag = "qiyi",
            subtitles = listOf(Subtitle("https/s.srt")), danmaku = "https/d.xml", skips = listOf(SkipSegment("opening", 0, 90_000)), positionMs = 5_000,
        )
        val resolved = PlayTarget(url = "https://cdn/v.m3u8", headers = mapOf("Referer" to "https://jx/"))
        val merged = PlayResolver.merge(site, resolved)
        assertEquals("https://cdn/v.m3u8", merged.url)
        assertEquals("https://jx/", merged.headers["Referer"])
        assertEquals(1, merged.subtitles.size)
        assertEquals("https/d.xml", merged.danmaku)
        assertEquals(90_000L, merged.skips.single().endMs)
        assertEquals(5_000L, merged.positionMs)
        assertFalse(merged.needsParse)
    }

    @Test
    fun seriesKey() {
        assertEquals("site|42", PlayerSettingsRepository.seriesKey("site", "42"))
    }
}
