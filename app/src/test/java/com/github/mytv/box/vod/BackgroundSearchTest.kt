package com.github.mytv.box.vod

import com.github.mytv.box.tvbox.Episode
import com.github.mytv.box.tvbox.PlayLine
import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.tvbox.VodDetail
import com.github.mytv.box.tvbox.VodItem
import com.github.mytv.box.vod.TitleMatcher.Match
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BackgroundSearchTest {
    @Test
    fun `background search waits while a player is open`() = runTest {
        val presence = PlaybackPresence()
        presence.awaitClosed()
        assertEquals("没有播放页时不等", 0L, currentTime)

        presence.enter()
        val turn = async { presence.awaitClosed() }
        advanceTimeBy(60_000)
        assertFalse(turn.isCompleted)

        // 换集、换源：新播放页先进来，旧的才走；中间断开一小会儿也不放行
        presence.enter()
        presence.leave()
        presence.leave()
        advanceTimeBy(500)
        presence.enter()
        advanceTimeBy(60_000)
        assertFalse(turn.isCompleted)

        presence.leave()
        runCurrent()
        assertFalse("返回的动画走完再开始", turn.isCompleted)
        advanceTimeBy(2_000)
        assertTrue(turn.isCompleted)
    }

    private fun candidate(site: String, episodes: Int?, match: Match = Match.SAME) = SourceCandidate(
        Site(key = site, name = site), VodItem("1", "片"), match, 100,
        detail = episodes?.let { n -> VodDetail(vodId = "1", vodName = "片", lines = listOf(PlayLine("线路", List(n) { Episode("$it", "u$it") }))) },
    )

    @Test
    fun `usable needs matching title, checked episodes and enough of them`() {
        assertTrue(CandidateOrder.usable(candidate("a", 12), 12))
        assertFalse("集数不够", CandidateOrder.usable(candidate("a", 3), 12))
        assertFalse("选集还没查", CandidateOrder.usable(candidate("a", null), 0))
        assertFalse("没有选集", CandidateOrder.usable(candidate("a", 0), 0))
        assertFalse("名字只是相近", CandidateOrder.usable(candidate("a", 12, Match.SIMILAR), 12))
        assertFalse("就是当前这条", CandidateOrder.usable(candidate("a", 12).copy(isCurrent = true), 12))
    }

    @Test
    fun `finished cache without episodes is filled in instead of giving up`() = runTest {
        val cached = ChangeSourceState(1, 1, listOf(candidate("a", null)), running = false)
        val filled = cached.copy(candidates = listOf(candidate("a", 12)))
        val found = flow { emit(cached); delay(800); emit(filled) }.untilUsable(25_000, 3) { CandidateOrder.usable(it, 12) }
        assertEquals(filled, found)
    }

    @Test
    fun `stops once enough are usable, and keeps what was found at the time limit`() = runTest {
        val states = (1..5).map { n -> ChangeSourceState(n, 80, List(n) { candidate("s$it", 12) }) }
        val slow = flow { states.forEach { delay(1_000); emit(it) }; awaitCancellation() }
        val usable = { it: SourceCandidate -> CandidateOrder.usable(it, 12) }

        assertEquals(3, slow.untilUsable(25_000, 3, usable)?.candidates?.size)
        assertEquals(3_000L, currentTime)
        // 站点迟迟不答复：到点用已经找到的，不当作没找到
        assertEquals(5, slow.untilUsable(25_000, 9, usable)?.candidates?.size)
        assertEquals(28_000L, currentTime)
    }
}
