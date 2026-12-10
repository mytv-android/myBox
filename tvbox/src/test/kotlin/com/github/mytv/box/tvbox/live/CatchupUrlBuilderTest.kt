package com.github.mytv.box.tvbox.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class CatchupUrlBuilderTest {

    private val shanghai = ZoneId.of("Asia/Shanghai")

    private fun ms(text: String): Long = LocalDateTime.parse(text).atZone(shanghai).toInstant().toEpochMilli()

    private val start = ms("2026-11-13T18:45:00")
    private val end = ms("2026-11-13T19:32:00")
    private val now = ms("2026-11-13T21:00:00")

    private val playseek = "?playseek=\${(b)yyyyMMddHHmmss}-\${(e)yyyyMMddHHmmss}"

    @Test
    fun golden_s13_pltvDefaultRule() {
        // 设计稿 s13：/PLTV/ → /TVOD/，?playseek=开始-结束
        val url = "http://iptv.example/PLTV/88888888/224/3221226895/index.m3u8"
        val result = CatchupUrlBuilder.build(url, null, start, end, now, shanghai)
        assertEquals("http://iptv.example/TVOD/88888888/224/3221226895/index.m3u8?playseek=20261113184500-20261113193200", result)
    }

    @Test
    fun append_questionMarkBecomesAmpersandWhenUrlHasQuery() {
        val catchup = Catchup(type = "append", source = playseek)
        assertEquals(
            "http://a/live.m3u8?token=1&playseek=20261113184500-20261113193200",
            CatchupUrlBuilder.build("http://a/live.m3u8?token=1", catchup, start, end, now, shanghai),
        )
        // 真实样本：fanmingming 地址以 `?` 结尾（空查询）—— 不换成 `&`，也不拼出 `??`
        assertEquals(
            "http://[2409:8087::18]:6610/x/PLTV/1/index.m3u8?playseek=20261113184500-20261113193200",
            CatchupUrlBuilder.build("http://[2409:8087::18]:6610/x/PLTV/1/index.m3u8?", catchup, start, end, now, shanghai),
        )
        // 默认类型（空）同 append；catchup-source 以 & 开头（interface.txt 样本）
        val amp = Catchup(source = "&playbackbegin=\${(b)yyyyMMddHHmmss}&playbackend=\${(e)yyyyMMddHHmmss}")
        assertEquals(
            "http://m/01.m3u8?a=1&playbackbegin=20261113184500&playbackend=20261113193200",
            CatchupUrlBuilder.build("http://m/01.m3u8?a=1", amp, start, end, now, shanghai),
        )
    }

    @Test
    fun append_replaceRegexBeforeAppend() {
        val catchup = Catchup(type = "append", source = "?starttime={utc}", replace = "/live/(\\w+),/tvod/$1")
        assertEquals(
            "http://a/tvod/cctv1/index.m3u8?starttime=${start / 1000}",
            CatchupUrlBuilder.build("http://a/live/cctv1/index.m3u8", catchup, start, end, now, shanghai),
        )
    }

    @Test
    fun default_fullTemplateAndAllPlaceholders() {
        val template = "http://cu/{utc}/{utcend}/{lutc}/\${start}/\${end}/\${now}/\${timestamp}/{duration}/{duration:60}/" +
            "{offset:1}/\${offset}/{Y}{m}{d}{H}{M}{S}/{utc:Y-m-d H:M:S}/{utcend:YmdHMS}/{lutc:H}/" +
            "\${(b)timestamp}/\${(e)yyyy-MM-dd HH:mm|UTC}/{(b)HHmm}/{unknown}/\${utc:}/\${utcend:}"
        val result = CatchupUrlBuilder.build("http://live/1.m3u8", Catchup(type = "default", source = template), start, end, now, shanghai)
        val s = start / 1000
        val e = end / 1000
        val n = now / 1000
        val expected = "http://cu/$s/$e/$n/$s/$e/$n/$n/2820/47/8100/8100/20261113184500/2026-11-13 18:45:00/20261113193200/21/" +
            "$s/2026-11-13 11:32/1845//$s/$e"
        assertEquals(expected, result)
    }

    @Test
    fun vodTypeAndCorrection() {
        val vod = Catchup(type = "vod", source = "http://v/{utc}", correction = 3600)
        assertEquals("http://v/${start / 1000 + 3600}", CatchupUrlBuilder.build("http://live/1", vod, start, end, now, shanghai))
    }

    @Test
    fun shiftFlussonicAndXtream() {
        val s = start / 1000
        val n = now / 1000
        assertEquals(
            "http://a/1.m3u8?utc=$s&lutc=$n",
            CatchupUrlBuilder.build("http://a/1.m3u8", Catchup(type = "shift"), start, end, now, shanghai),
        )
        assertEquals(
            "http://a/1.m3u8?k=1&utc=$s&lutc=$n",
            CatchupUrlBuilder.build("http://a/1.m3u8?k=1", Catchup(type = "shift"), start, end, now, shanghai),
        )
        val fs = Catchup(type = "flussonic")
        assertEquals(
            "http://fs.host/ch1/timeshift_rel-${(now - start) / 1000}.m3u8?token=a",
            CatchupUrlBuilder.build("http://fs.host/ch1/index.m3u8?token=a", fs, start, end, now, shanghai),
        )
        assertEquals(
            "http://fs.host/ch1/video-timeshift_rel-${(now - start) / 1000}.m3u8",
            CatchupUrlBuilder.build("http://fs.host/ch1/video.m3u8", fs, start, end, now, shanghai),
        )
        assertEquals(
            "http://fs.host/ch1/timeshift_abs-$s.ts",
            CatchupUrlBuilder.build("http://fs.host/ch1/mpegts", fs, start, end, now, shanghai),
        )
        assertEquals(
            "http://xc.host/timeshift/user/pass/47/2026-11-13:18-45/1234.m3u8",
            CatchupUrlBuilder.build("http://xc.host/live/user/pass/1234.m3u8", Catchup(type = "xc"), start, end, now, shanghai),
        )
        assertEquals(
            "http://xc.host/timeshift/user/pass/47/2026-11-13:18-45/1234.ts",
            CatchupUrlBuilder.build("http://xc.host/user/pass/1234", Catchup(type = "xc"), start, end, now, shanghai),
        )
        assertNull(CatchupUrlBuilder.build("http://not-flussonic/", fs, start, end, now, shanghai))
    }

    @Test
    fun effective_regexGateAndAvailability() {
        val gated = Catchup(type = "append", source = "?x={utc}", regex = "migu")
        assertNull(CatchupUrlBuilder.effective("http://other/1.m3u8", gated))
        assertEquals(gated, CatchupUrlBuilder.effective("http://migu/1.m3u8", gated))
        assertEquals(gated.copy(regex = "a.c"), CatchupUrlBuilder.effective("http://abc/1.m3u8", gated.copy(regex = "a.c")))
        assertNull(CatchupUrlBuilder.effective("http://a/1.m3u8", null))
        assertNull(CatchupUrlBuilder.effective("http://a/1.m3u8", Catchup(type = "append")))
        assertEquals(Catchup.PLTV, CatchupUrlBuilder.effective("http://a/PLTV/1.m3u8", Catchup(type = "append")))

        val channel = LiveChannel("台", sources = listOf(LiveSource("http://a/PLTV/1.m3u8"), LiveSource("http://b/1.m3u8")))
        assertTrue(CatchupUrlBuilder.supports(channel))
        assertFalse(CatchupUrlBuilder.supports(channel, lineIndex = 1))
        assertEquals(
            "http://a/TVOD/1.m3u8?playseek=20261113184500-20261113193200",
            CatchupUrlBuilder.build(channel, CatchupUrlBuilder.ProgrammeWindow(start, end), nowMs = now, zone = shanghai),
        )

        assertTrue(CatchupUrlBuilder.isAvailable(Catchup(days = 1), start, now))
        assertFalse(CatchupUrlBuilder.isAvailable(Catchup(days = 1), start - 2 * 86_400_000L, now))
        assertTrue(CatchupUrlBuilder.isAvailable(null, start - 6 * 86_400_000L, now)) // 默认 7 天
        assertFalse(CatchupUrlBuilder.isAvailable(null, now + 60_000, now)) // 未开始
        assertEquals(7, Catchup().effectiveDays)
    }

    @Test
    fun timeshift_timeReplacementAndClamp() {
        val ts = Timeshift("http://127.0.0.1:9978/proxy?do=ts&t={time}", startMs = 1_000, windowMs = 3_600_000)
        assertEquals("http://127.0.0.1:9978/proxy?do=ts&t=123456", ts.urlAt(123_456))
        assertEquals(10_000_000L - 3_600_000, ts.clamp(0, nowMs = 10_000_000))
        assertEquals(10_000_000L, ts.clamp(20_000_000, nowMs = 10_000_000))
    }
}
