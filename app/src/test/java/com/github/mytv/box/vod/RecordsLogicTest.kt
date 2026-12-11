package com.github.mytv.box.vod

import com.github.mytv.box.data.db.VodCollect
import com.github.mytv.box.data.db.VodRecord
import com.github.mytv.box.tvbox.Episode
import com.github.mytv.box.tvbox.PlayLine
import com.github.mytv.box.tvbox.VodDetail
import com.github.mytv.box.vod.follow.FollowCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class RecordsLogicTest {
    private val zone = ZoneId.of("Asia/Shanghai")

    // 2026-12-10 是周四
    private val now = at(2026, 12, 10, 22, 0)

    @Test
    fun `date groups today, yesterday, this week and earlier`() {
        assertEquals(DateGroup.Today, RecordGroups.groupOf(at(2026, 12, 10, 0, 1), now, zone))
        assertEquals(DateGroup.Yesterday, RecordGroups.groupOf(at(2026, 12, 9, 23, 59), now, zone))
        assertEquals(DateGroup.ThisWeek, RecordGroups.groupOf(at(2026, 12, 7, 8, 0), now, zone))
        assertEquals(DateGroup.Earlier, RecordGroups.groupOf(at(2026, 12, 6, 23, 0), now, zone))
        // 周一时「昨天」是上周日，不算本周
        val monday = at(2026, 12, 7, 9, 0)
        assertEquals(DateGroup.Yesterday, RecordGroups.groupOf(at(2026, 12, 6, 9, 0), monday, zone))
        assertEquals(DateGroup.Earlier, RecordGroups.groupOf(at(2026, 12, 5, 9, 0), monday, zone))
    }

    @Test
    fun `grouping keeps fixed order and newest first`() {
        val list = listOf(rec(1, at(2026, 12, 1, 1, 0)), rec(2, at(2026, 12, 10, 9, 0)), rec(3, at(2026, 12, 10, 21, 0)), rec(4, at(2026, 12, 9, 9, 0)))
        val groups = RecordGroups.group(list, now, zone)
        assertEquals(listOf(DateGroup.Today, DateGroup.Yesterday, DateGroup.Earlier), groups.map { it.first })
        assertEquals(listOf(3L, 2L), groups[0].second.map { it.id })
    }

    @Test
    fun `time labels and progress lines`() {
        assertEquals("21:36", RecordGroups.timeLabel(at(2026, 12, 10, 21, 36), now, zone))
        assertEquals("周二", RecordGroups.timeLabel(at(2026, 12, 8, 21, 36), now, zone))
        assertEquals("11月3日", RecordGroups.timeLabel(at(2026, 11, 3, 1, 0), now, zone))
        assertEquals("2025年1月3日", RecordGroups.timeLabel(at(2025, 1, 3, 1, 0), now, zone))
        assertEquals("第 7 集，剩 18 分钟", RecordGroups.progressLine(rec(1, now, index = 6, pos = 27 * 60_000L, dur = 45 * 60_000L)))
        assertEquals("第9集，已看完", RecordGroups.progressLine(rec(1, now, name = "第9集", pos = 44 * 60_000L, dur = 45 * 60_000L)))
        assertEquals("第 2 集，看到 26:10", RecordGroups.progressLine(rec(1, now, index = 1, pos = 1_570_000)))
        assertEquals("1:02:15", RecordGroups.clock(3_735_000))
    }

    @Test
    fun `library and download keys`() {
        assertTrue(RecordGroups.isLibrary("emby:客厅"))
        assertFalse(RecordGroups.isLibrary("csp_A"))
        assertTrue(RecordGroups.isDownload("download"))
    }

    @Test
    fun `follow check counts episodes and flags updates after the first check`() {
        val detail = VodDetail("1", "山河故梦", vodRemarks = "更新至28集", lines = listOf(line(26), line(28)))
        assertEquals(28, FollowCheck.episodeCount(detail))
        assertEquals(30, FollowCheck.episodeCount(VodDetail("1", "x", vodRemarks = "更新至30集")))

        val first = FollowCheck.apply(col(episodes = 0), detail, now = 5)
        assertEquals(28, first.episodeCount)
        assertFalse(first.hasUpdate)
        assertEquals(5L, first.lastCheck)

        val updated = FollowCheck.apply(col(episodes = 26), detail, now = 6)
        assertTrue(updated.hasUpdate)
        assertEquals("更新至28集", updated.remarks)
        assertEquals(2, FollowCheck.newEpisodes(updated, seen = 26))
        assertEquals(1, FollowCheck.newEpisodes(updated, seen = -1))
        assertEquals(0, FollowCheck.newEpisodes(updated.copy(hasUpdate = false), seen = 26))

        // 线路一时为空（站点抽风）不把集数清零
        val empty = FollowCheck.apply(col(episodes = 26), VodDetail("1", "山河故梦"), now = 7)
        assertEquals(26, empty.episodeCount)
        assertFalse(empty.hasUpdate)
    }

    @Test
    fun `config url extraction and hints`() {
        assertEquals("https://a.com/tv.json", ConfigUrls.extract("快来用 https://a.com/tv.json，很好用"))
        assertEquals("https://a.com/tv.json;pk;Key01", ConfigUrls.extract("地址：https://a.com/tv.json;pk;Key01 复制打开"))
        assertEquals("a.com/x/tv.json", ConfigUrls.extract("口令 a.com/x/tv.json 。"))
        assertNull(ConfigUrls.extract("没有地址"))
        assertTrue(ConfigUrls.looksLikeConfig("clan://localhost/tv.json"))
        assertEquals(listOf(ConfigUrls.Hint.Key, ConfigUrls.Hint.Http), ConfigUrls.hints("http://a/b;pk;k"))
        assertEquals(listOf(ConfigUrls.Hint.NoScheme), ConfigUrls.hints("a.com/tv.json"))
        assertEquals(emptyList<ConfigUrls.Hint>(), ConfigUrls.hints("https://a.com/tv.json"))
        assertEquals(listOf(ConfigUrls.Hint.Checksum), ConfigUrls.hints("https://a.com/cat/index.js.md5"))
        assertEquals(listOf(ConfigUrls.Hint.Script), ConfigUrls.hints("https://a.com/cat/index.js"))
        assertEquals("a.com/tv.json;pk;••••••", ConfigUrls.short("https://a.com/tv.json;pk;secret"))
    }

    @Test
    fun `pinyin initials of transliterated text`() {
        assertEquals("cyjj2", Pinyin.initialsOfLatin(" chang  ye  jiang  jin 2"))
        assertEquals("hk2024", Pinyin.initialsOfLatin("Hello, Kitty 2024"))
        assertEquals("", Pinyin.initialsOfLatin("···"))
    }

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int): Long = LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    private fun rec(id: Long, time: Long, index: Int = 0, name: String = "", pos: Long = 0, dur: Long = 0) =
        VodRecord(id = id, sourceKey = "s", vodId = "v$id", updateTime = time, vodName = "片$id", episodeIndex = index, episodeName = name, positionMs = pos, durationMs = dur)

    private fun col(episodes: Int) = VodCollect(sourceKey = "s", vodId = "1", updateTime = 0, name = "山河故梦", follow = true, episodeCount = episodes)

    private fun line(n: Int) = PlayLine("线路$n", List(n) { Episode("第${it + 1}集", "u$it") })
}
