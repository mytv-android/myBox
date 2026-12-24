package com.github.mytv.box.ui.player

import com.github.mytv.box.data.SkipTimes
import com.github.mytv.box.tvbox.SkipSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackLogicTest {
    private val site = listOf(
        SkipSegment("opening", 0, 92_000),
        SkipSegment("middle", 600_000, 630_000),
        SkipSegment("ending", 2_580_000),
    )

    @Test
    fun siteSkipsAreUsedWhenUserHasNone() {
        val plan = SkipLogic.plan(site, SkipTimes(), 2_710_000)
        assertEquals(0L until 92_000L, plan.opening)
        assertEquals(2_580_000L, plan.endingStartMs)
        assertEquals(listOf(600_000L until 630_000L), plan.middles)
        assertFalse(plan.fromUser)
    }

    @Test
    fun userSkipsOverrideSite() {
        val plan = SkipLogic.plan(site, SkipTimes(openingEndMs = 75_000, endingLengthMs = 120_000), 2_700_000)
        assertEquals(0L until 75_000L, plan.opening)
        // 片尾按「最后 2 分钟」换算成这一集的开始时刻
        assertEquals(2_580_000L, plan.endingStartMs)
        assertTrue(plan.fromUser)
    }

    @Test
    fun userEndingNeedsDuration() {
        val plan = SkipLogic.plan(emptyList(), SkipTimes(endingLengthMs = 120_000), 0)
        assertNull(plan.endingStartMs)
        assertTrue(plan.isEmpty)
    }

    @Test
    fun skipTargetInsideOpeningAndMiddle() {
        val plan = SkipLogic.plan(site, SkipTimes(), 2_710_000)
        assertEquals(92_000L, SkipLogic.skipTarget(plan, 0))
        assertEquals(92_000L, SkipLogic.skipTarget(plan, 50_000))
        assertEquals(630_000L, SkipLogic.skipTarget(plan, 605_000))
        // 快到区间结尾（不足 1.5 秒）就不跳了
        assertNull(SkipLogic.skipTarget(plan, 91_000))
        assertNull(SkipLogic.skipTarget(plan, 300_000))
    }

    @Test
    fun endingDetection() {
        val plan = SkipLogic.plan(site, SkipTimes(), 2_710_000)
        assertFalse(SkipLogic.inEnding(plan, 2_579_999, 2_710_000))
        assertTrue(SkipLogic.inEnding(plan, 2_580_000, 2_710_000))
        assertEquals(3, plan.markers(2_710_000).size)
    }

    @Test
    fun seekAcceleration() {
        assertEquals(10_000L, SeekAccel.stepMs(10_000, 0))
        assertEquals(10_000L, SeekAccel.stepMs(10_000, 5))
        assertEquals(30_000L, SeekAccel.stepMs(10_000, 6))
        assertEquals(60_000L, SeekAccel.stepMs(10_000, 20))
        assertEquals(120_000L, SeekAccel.stepMs(10_000, 40))
        assertEquals(0L, SeekAccel.clamp(-5_000, 100_000))
        assertEquals(100_000L, SeekAccel.clamp(150_000, 100_000))
        assertEquals(150_000L, SeekAccel.clamp(150_000, 0))
    }

    @Test
    fun timeFormatting() {
        assertEquals("0:00", formatTime(0))
        assertEquals("18:42", formatTime(1_122_000))
        assertEquals("1:02:03", formatTime(3_723_000))
        assertEquals("-0:10", formatTime(-10_000))
        assertEquals("-00:42:10", formatBehind(2_530_000))
        assertEquals("1.0×", formatSpeed(1f))
        assertEquals("1.25×", formatSpeed(1.25f))
        assertEquals("0.75×", formatSpeed(0.75f))
        assertEquals("2.0×", formatSpeed(2f))
    }

    @Test
    fun mimeHints() {
        assertEquals("application/x-mpegURL", PlayerEngine.mimeOf(null, "http://a/b/index.m3u8?token=1"))
        assertEquals("application/x-mpegURL", PlayerEngine.mimeOf("hls", "http://a/b/play"))
        assertEquals("application/dash+xml", PlayerEngine.mimeOf(null, "http://a/b/manifest.mpd"))
        assertEquals("application/x-rtsp", PlayerEngine.mimeOf(null, "rtsp://a/b"))
        assertNull(PlayerEngine.mimeOf(null, "http://a/b/movie.mkv"))
    }

    @Test
    fun externalPlayerPipeUrl() {
        assertEquals("http://a/v.m3u8", ExternalPlayers.pipeUrl("http://a/v.m3u8", emptyMap()))
        assertEquals(
            "http://a/v.m3u8|User-Agent=my+UA&Referer=http%3A%2F%2Fb%2F",
            ExternalPlayers.pipeUrl("http://a/v.m3u8", linkedMapOf("User-Agent" to "my UA", "Referer" to "http://b/")),
        )
    }

    @Test
    fun diagnosticsHideTokens() {
        assertEquals("http://a/p?id=1&token=***&x=2", PlayerViewModel.redact("http://a/p?id=1&token=abc&x=2"))
        assertEquals("http://a/p?key=***", PlayerViewModel.redact("http://a/p?key=secret"))
    }

    @Test
    fun confirmKeyShowsControlsBeforePausing() {
        assertEquals("播放中、控制条没显示：只叫出控制条", false, ConfirmKey.toggles(controlsVisible = false, playing = true))
        assertEquals("控制条已显示：暂停", true, ConfirmKey.toggles(controlsVisible = true, playing = true))
        assertEquals("已暂停：一下就继续播", true, ConfirmKey.toggles(controlsVisible = false, playing = false))
    }
}
