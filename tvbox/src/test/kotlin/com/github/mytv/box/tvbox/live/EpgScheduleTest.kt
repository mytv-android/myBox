package com.github.mytv.box.tvbox.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class EpgScheduleTest {
    private fun t(iso: String): Long = OffsetDateTime.parse(iso).toInstant().toEpochMilli()

    private val a = EpgProgramme(t("2024-01-01T18:00+08:00"), t("2024-01-01T18:45+08:00"), "城乡纪事")
    private val b = EpgProgramme(t("2024-01-01T18:45+08:00"), t("2024-01-01T19:32+08:00"), "山河故梦 第 20 集")
    private val c = EpgProgramme(t("2024-01-01T19:38+08:00"), t("2024-01-01T20:25+08:00"), "山河故梦 第 21 集")
    private val list = listOf(a, b, c)

    @Test
    fun programme_containsAndProgress() {
        assertTrue(a.contains(a.startMs))
        assertFalse(a.contains(a.endMs))
        assertEquals(0f, a.progress(a.startMs - 1), 0f)
        assertEquals(0.5f, a.progress(a.startMs + a.durationMs / 2), 0.001f)
        assertEquals(1f, a.progress(a.endMs + 1), 0f)
        assertTrue(a.isEnded(a.endMs))
        assertTrue(c.isFuture(b.startMs))
        assertTrue(b.overlaps(t("2024-01-01T19:00+08:00"), t("2024-01-01T19:01+08:00")))
        assertFalse(b.overlaps(b.endMs, b.endMs + 1))
    }

    @Test
    fun nowNext_insideProgramme() {
        val result = EpgSchedule.nowNext(list, t("2024-01-01T19:00+08:00"))
        assertSame(b, result.now)
        assertSame(c, result.next)
    }

    @Test
    fun nowNext_gapReturnsNextStartingAfter() {
        val result = EpgSchedule.nowNext(list, t("2024-01-01T19:35+08:00"))
        assertNull(result.now)
        assertSame(c, result.next)
    }

    @Test
    fun nowNext_edges() {
        assertSame(a, EpgSchedule.nowNext(list, t("2024-01-01T17:00+08:00")).next)
        assertNull(EpgSchedule.nowNext(list, t("2024-01-01T17:00+08:00")).now)
        val last = EpgSchedule.nowNext(list, t("2024-01-01T20:00+08:00"))
        assertSame(c, last.now)
        assertNull(last.next)
        assertTrue(EpgSchedule.nowNext(list, t("2024-01-01T21:00+08:00")).isEmpty)
        assertTrue(EpgSchedule.nowNext(emptyList(), 0).isEmpty)
        // 节目交界：结束时刻属于下一条
        assertSame(b, EpgSchedule.nowNext(list, b.startMs).now)
    }

    @Test
    fun indexAt_toleratesOverlap() {
        val long = EpgProgramme(t("2024-01-01T18:00+08:00"), t("2024-01-01T21:00+08:00"), "长节目")
        val inner = EpgProgramme(t("2024-01-01T18:30+08:00"), t("2024-01-01T19:00+08:00"), "插播")
        val programmes = listOf(long, inner)
        assertEquals(1, EpgSchedule.indexAt(programmes, t("2024-01-01T18:40+08:00")))
        assertEquals(0, EpgSchedule.indexAt(programmes, t("2024-01-01T19:30+08:00")))
    }

    @Test
    fun dayWindow_isGmt8ByDefault() {
        val date = LocalDate.of(2024, 1, 1)
        assertEquals(t("2024-01-01T00:00+08:00"), EpgSchedule.dayStart(date))
        assertEquals(EpgSchedule.dayStart(date) + 86_400_000L, EpgSchedule.dayEnd(date))
        val range = EpgSchedule.dayRange(date)
        assertEquals(EpgSchedule.dayStart(date), range.first)
        assertEquals(EpgSchedule.dayEnd(date) - 1, range.last)
        assertEquals(date, EpgSchedule.dateOf(t("2023-12-31T16:00Z")))
        assertEquals(LocalDate.of(2023, 12, 31), EpgSchedule.dateOf(t("2023-12-31T16:00Z"), ZoneOffset.UTC))
    }

    @Test
    fun forDay_keepsCrossMidnight() {
        val crossing = EpgProgramme(t("2023-12-31T23:30+08:00"), t("2024-01-01T00:30+08:00"), "跨午夜")
        val before = EpgProgramme(t("2023-12-31T22:00+08:00"), t("2023-12-31T23:30+08:00"), "前一天")
        val nextDay = EpgProgramme(t("2024-01-02T00:00+08:00"), t("2024-01-02T01:00+08:00"), "次日")
        val result = EpgSchedule.forDay(listOf(before, crossing, a, nextDay), LocalDate.of(2024, 1, 1))
        assertEquals(listOf(crossing, a), result)
    }

    @Test
    fun normalize_sortsDropsInvalidAndDuplicates() {
        val bad = EpgProgramme(10, 10, "坏")
        assertEquals(listOf(a, b, c), EpgSchedule.normalize(listOf(c, a, b, a.copy(), bad)))
    }

    @Test
    fun days_andEpgDay() {
        val today = LocalDate.of(2024, 1, 10)
        assertEquals(listOf(today.minusDays(1), today, today.plusDays(1)), EpgSchedule.days(today))
        val week = EpgSchedule.days(today, pastDays = 7, futureDays = 1)
        assertEquals(9, week.size)
        assertEquals(LocalDate.of(2024, 1, 3), week.first())
        assertEquals(EpgDay.YESTERDAY, EpgDay.of(LocalDate.of(2024, 1, 9), today))
        assertEquals(EpgDay.TOMORROW, EpgDay.of(LocalDate.of(2024, 1, 11), today))
        assertNull(EpgDay.of(LocalDate.of(2024, 1, 7), today))
        assertEquals(LocalDate.of(2024, 1, 9), EpgDay.YESTERDAY.date(today))
        assertEquals(LocalDate.of(2024, 1, 1), EpgDay.TODAY.date(t("2023-12-31T16:30Z")))
    }

    @Test
    fun zoneOf_parsesCommonForms() {
        assertEquals(ZoneId.of("Asia/Shanghai"), EpgSchedule.zoneOf("Asia/Shanghai"))
        assertEquals(ZoneOffset.ofHours(8).normalized(), EpgSchedule.zoneOf("GMT+8").normalized())
        assertEquals(ZoneOffset.ofHours(8), EpgSchedule.zoneOf("+0800"))
        assertEquals(ZoneOffset.ofHours(8), EpgSchedule.zoneOf("8"))
        assertEquals(ZoneOffset.ofHoursMinutes(-3, -30), EpgSchedule.zoneOf("UTC-03:30").normalized())
        assertEquals(EpgSchedule.DEFAULT_ZONE, EpgSchedule.zoneOf(null))
        assertEquals(EpgSchedule.DEFAULT_ZONE, EpgSchedule.zoneOf("火星时间"))
    }
}
