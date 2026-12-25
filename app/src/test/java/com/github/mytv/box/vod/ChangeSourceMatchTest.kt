package com.github.mytv.box.vod

import com.github.mytv.box.tvbox.Episode
import com.github.mytv.box.tvbox.PlayLine
import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.tvbox.VodDetail
import com.github.mytv.box.tvbox.VodItem
import com.github.mytv.box.vod.TitleMatcher.Match
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangeSourceMatchTest {
    @Test
    fun `normalize folds width, punctuation, case and bracket year`() {
        assertEquals("山河故梦", TitleMatcher.normalize(" 山河·故梦（2024） "))
        assertEquals("abc2", TitleMatcher.normalize("ＡＢＣ　２"))
        assertEquals("夜的命名术", TitleMatcher.normalize("夜的命名术:"))
        assertTrue(TitleMatcher.sameTitle("长夜将尽", "长夜 将尽 [2023]"))
        assertFalse(TitleMatcher.sameTitle("", ""))
    }

    @Test
    fun `year parsing and tolerance`() {
        assertEquals(2023, TitleMatcher.yearOf("2023-05"))
        assertNull(TitleMatcher.yearOf("12345"))
        assertNull(TitleMatcher.yearOf(null))
        assertTrue(TitleMatcher.yearsCompatible(2023, 2024))
        assertFalse(TitleMatcher.yearsCompatible(2023, 2025))
        assertTrue(TitleMatcher.yearsCompatible(null, 2025))
    }

    @Test
    fun `classify same, similar and none`() {
        assertEquals(Match.SAME, TitleMatcher.classify("长夜将尽", 2023, "长夜将尽", 2024))
        assertEquals(Match.SAME, TitleMatcher.classify("长夜将尽", 2023, "长夜将尽", null))
        assertEquals(Match.SIMILAR, TitleMatcher.classify("长夜将尽", 2023, "长夜将尽", 2010))
        assertEquals(Match.SIMILAR, TitleMatcher.classify("长夜将尽", 2023, "长夜将尽 第二季", 2024))
        assertEquals(Match.NONE, TitleMatcher.classify("夜", null, "长夜将尽", null))
        assertEquals(Match.NONE, TitleMatcher.classify("山河故梦", null, "霓虹不眠", null))
        // 只看同年：差 1 年也不算同一部
        assertEquals(Match.SIMILAR, TitleMatcher.classify("长夜将尽", 2023, "长夜将尽", 2024, strictYear = true))
    }

    @Test
    fun `episode numbers and quality from names`() {
        assertEquals(12, TitleMatcher.episodeNumber("更新至12集"))
        assertEquals(3, TitleMatcher.episodeNumber("第3期"))
        assertEquals(7, TitleMatcher.episodeNumber("EP07"))
        assertEquals(40, TitleMatcher.episodeNumber(" 40 "))
        assertNull(TitleMatcher.episodeNumber("HD中字"))
        assertEquals(4, TitleMatcher.qualityScore("4K蓝光"))
        assertEquals(3, TitleMatcher.qualityScore("1080P"))
        assertEquals(2, TitleMatcher.qualityScore("高清"))
        assertEquals(0, TitleMatcher.qualityScore(null))
    }

    @Test
    fun `aggregate search merges same title within a year but never guesses`() {
        val hits = listOf(
            hit("a", "长夜将尽", "2023", "更新至12集"),
            hit("b", "长夜将尽（2023）", "2024", "全20集"),
            hit("c", "长夜将尽", "2010"),
            hit("d", "霓虹不眠", null),
            hit("e", "长夜·将尽", null),
        )
        val merged = SearchMerge.merge(hits)
        // 2010 年版单独成组；无年份的结果遇到两组年份时不并入（宁可不合并）
        assertEquals(listOf("长夜将尽", "长夜将尽", "霓虹不眠", "长夜·将尽"), merged.map { it.title })
        assertEquals(listOf("a", "b"), merged[0].hits.map { it.siteKey })
        assertEquals(2023, merged[0].year)
        // 默认进入集数最多的站点
        assertEquals("b", merged[0].primary.siteKey)
    }

    @Test
    fun `search merge folds a yearless hit into the only group with that title`() {
        val merged = SearchMerge.merge(listOf(hit("a", "山河故梦", "2024"), hit("b", "山河故梦", null), hit("a", "山河故梦", "2024")))
        assertEquals(1, merged.size)
        assertEquals(listOf("a", "b"), merged.single().hits.map { it.siteKey })
    }

    @Test
    fun `incremental merge equals a one shot merge and reuses untouched groups`() {
        val batches = listOf(
            listOf(hit("a", "长夜将尽", "2023", "更新至12集"), hit("a", "霓虹不眠", null)),
            listOf(hit("b", "长夜将尽（2023）", "2024", "全20集"), hit("b", "长夜将尽", "2010")),
            listOf(hit("c", "长夜·将尽", null), hit("a", "霓虹不眠", null), hit("c", "霓虹不眠", "2019")),
        )
        val merger = SearchMerger()
        val snapshots = batches.map { merger.add(it); merger.snapshot() }
        batches.indices.forEach { i -> assertEquals(SearchMerge.merge(batches.take(i + 1).flatten()), snapshots[i]) }
        // 第三批没碰 2023 版那一组：同一个实例，界面不用重组那张卡片
        assertSame(snapshots[1][0], snapshots[2][0])
        assertNotSame(snapshots[1][1], snapshots[2][1])
        assertEquals("b", snapshots[2][0].primary.siteKey)
        assertEquals("全20集", snapshots[2][0].card.vodRemarks)
    }

    @Test
    fun `candidate order keeps current first and recommends a complete faster site`() {
        val current = cand("cur", 0, episodes = 20, isCurrent = true)
        val slowFull = cand("slow", 900, episodes = 20, flag = "1080P")
        val fastShort = cand("fast", 100, episodes = 12)
        val failed = cand("bad", 50, episodes = 0, failed = true)
        val sorted = CandidateOrder.sort(listOf(slowFull, fastShort, current, failed), CandidateSort.Fastest)
        assertEquals(listOf("cur", "bad", "fast", "slow"), sorted.map { it.site.key })
        assertEquals(listOf("cur", "slow", "fast", "bad"), CandidateOrder.sort(sorted, CandidateSort.MostEpisodes).map { it.site.key })
        assertEquals("slow", CandidateOrder.sort(sorted, CandidateSort.BestQuality)[1].site.key)
        // 推荐：不是当前、详情可用、集数不比当前少
        assertEquals("slow", CandidateOrder.recommended(sorted, currentEpisodes = 20)?.site?.key)
        assertEquals("fast", CandidateOrder.recommended(sorted, currentEpisodes = 0)?.site?.key)
    }

    private fun hit(site: String, name: String, year: String?, remarks: String? = null) =
        SearchHit(site, site.uppercase(), VodItem(vodId = "$site-$name", vodName = name, vodYear = year, vodRemarks = remarks))

    private fun cand(key: String, latency: Long, episodes: Int, isCurrent: Boolean = false, failed: Boolean = false, flag: String = "线路") =
        SourceCandidate(
            site = Site(key),
            item = VodItem("id-$key", "长夜将尽"),
            match = Match.SAME,
            latencyMs = latency,
            isCurrent = isCurrent,
            detail = if (failed) null else VodDetail("id-$key", "长夜将尽", lines = listOf(PlayLine(flag, List(episodes) { Episode("第${it + 1}集", "u$it") }))),
            detailFailed = failed,
        )
}
