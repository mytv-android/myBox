package com.github.mytv.box.tvbox.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset

class JsonEpgParserTest {
    private fun t(iso: String): Long = OffsetDateTime.parse(iso).toInstant().toEpochMilli()

    private val date = LocalDate.of(2024, 1, 1)

    @Test
    fun diypFormat() {
        val json = """
            {"date":"2024-01-01","channel_name":"CCTV1","url":"http://epg.112114.xyz","epg_data":[
              {"title":"朝闻天下","start":"06:00","end":"08:35","desc":"新闻"},
              {"title":"生活早参考","start":"08:35","end":"09:20","desc":""}
            ]}
        """.trimIndent()
        val result = JsonEpgParser.parse(json, date)
        assertEquals(2, result.size)
        assertEquals(EpgProgramme(t("2024-01-01T06:00+08:00"), t("2024-01-01T08:35+08:00"), "朝闻天下", "新闻", "CCTV1"), result[0])
        assertEquals(t("2024-01-01T09:20+08:00"), result[1].endMs)
        assertNull(result[1].desc)
    }

    @Test
    fun jsonDateWinsOverRequestedDate() {
        val json = """{"date":"2024-02-03","epg_data":[{"title":"a","start":"10:00","end":"11:00"}]}"""
        assertEquals(t("2024-02-03T10:00+08:00"), JsonEpgParser.parse(json, date).single().startMs)
        val noDate = """{"epg_data":[{"title":"a","start":"10:00","end":"11:00"}]}"""
        assertEquals(t("2024-01-01T10:00+08:00"), JsonEpgParser.parse(noDate, date).single().startMs)
    }

    @Test
    fun endBeforeStartAddsADay_and2400IsMidnight() {
        val json = """{"date":"2024-01-01","epg_data":[
            {"title":"晚间新闻","start":"23:00","end":"23:30"},
            {"title":"午夜剧场","start":"23:30","end":"00:30"},
            {"title":"另一条","start":"22:00","end":"24:00"}]}"""
        val result = JsonEpgParser.parse(json, date)
        assertEquals(listOf("另一条", "晚间新闻", "午夜剧场"), result.map { it.title })
        assertEquals(t("2024-01-02T00:00+08:00"), result[0].endMs)
        assertEquals(t("2024-01-02T00:30+08:00"), result[2].endMs)
    }

    @Test
    fun missingEndFilledFromNextStart_lastToEndOfDay() {
        val json = """{"epg_data":[{"title":"a","start":"08:00"},{"title":"b","start":"09:15:30"},{"title":"c","start":"20:00","end":""}]}"""
        val result = JsonEpgParser.parse(json, date)
        assertEquals(t("2024-01-01T09:15:30+08:00"), result[0].endMs)
        assertEquals(t("2024-01-01T20:00+08:00"), result[1].endMs)
        assertEquals(t("2024-01-02T00:00+08:00"), result[2].endMs)
    }

    @Test
    fun clockListRollsOverMidnight() {
        val json = """{"epg_data":[
            {"title":"深夜","start":"23:50","end":"00:40"},
            {"title":"凌晨","start":"00:40","end":"01:30"}]}"""
        val result = JsonEpgParser.parse(json, date)
        assertEquals(t("2024-01-01T23:50+08:00"), result[0].startMs)
        assertEquals(t("2024-01-02T00:40+08:00"), result[1].startMs)
        assertEquals(t("2024-01-02T01:30+08:00"), result[1].endMs)
    }

    @Test
    fun fullDateTimesAndEpochValues() {
        val json = """[
            {"name":"整点","startTime":"2024-01-01 12:00:00","endTime":"2024/01/01 13:00"},
            {"title":"秒","start":1704085200,"end":"1704088800"},
            {"title":"毫秒","start":"1704088800000","end":1704092400000},
            {"title":"紧凑","start":"20240101150000","end":"202401011600"},
            {"title":"带偏移","start":"2024-01-01T08:00:00Z","stop":"2024-01-01T09:00:00+00:00"}
        ]"""
        val result = JsonEpgParser.parse(json, date)
        assertEquals(listOf("整点", "秒", "毫秒", "紧凑", "带偏移"), result.map { it.title })
        assertEquals(t("2024-01-01T12:00+08:00"), result[0].startMs)
        assertEquals(t("2024-01-01T13:00+08:00"), result[0].endMs)
        assertEquals(t("2024-01-01T13:00+08:00"), result[1].startMs)
        assertEquals(t("2024-01-01T14:00+08:00"), result[1].endMs)
        assertEquals(t("2024-01-01T14:00+08:00"), result[2].startMs)
        assertEquals(t("2024-01-01T15:00+08:00"), result[3].startMs)
        assertEquals(t("2024-01-01T16:00+08:00"), result[3].endMs)
        assertEquals(t("2024-01-01T16:00+08:00"), result[4].startMs)
        assertEquals(t("2024-01-01T17:00+08:00"), result[4].endMs)
    }

    @Test
    fun alternativeListKeysAndWrappers() {
        val item = """{"title":"x","start":"10:00","end":"11:00"}"""
        for (json in listOf(
            """{"data":[$item]}""",
            """{"list":[$item]}""",
            """{"programs":[$item]}""",
            """{"code":200,"data":{"date":"2024-01-01","epg_data":[$item]}}""",
            """{"result":{"list":[$item]}}""",
            """[{"date":"2024-01-01","epg_data":[$item]}]""",
        )) {
            val result = JsonEpgParser.parse(json, date)
            assertEquals(json, listOf(t("2024-01-01T10:00+08:00")), result.map { it.startMs })
        }
    }

    @Test
    fun invalidItemsDroppedAndGarbageGivesEmpty() {
        val json = """{"epg_data":[
            {"title":"坏时间","start":"25:61","end":"26:00"},
            {"title":"没有开始"},
            "不是对象",
            {"title":"好的","start":"10:00","end":"11:00"},
            {"title":"零长","start":"12:00","end":"12:00"}]}"""
        assertEquals(listOf("好的"), JsonEpgParser.parse(json, date).map { it.title })
        assertTrue(JsonEpgParser.parse("", date).isEmpty())
        assertTrue(JsonEpgParser.parse("<html>404</html>", date).isEmpty())
        assertTrue(JsonEpgParser.parse("{\"epg_data\":[", date).isEmpty())
        assertTrue(JsonEpgParser.parse("{\"code\":404,\"msg\":\"not found\"}", date).isEmpty())
        assertTrue(JsonEpgParser.parse("[]", date).isEmpty())
    }

    @Test
    fun zoneParameterIsUsedForLocalTimes() {
        val json = """{"date":"2024-01-01","epg_data":[{"title":"a","start":"10:00","end":"11:00"}]}"""
        assertEquals(t("2024-01-01T10:00Z"), JsonEpgParser.parse(json, date, ZoneOffset.UTC).single().startMs)
    }

    @Test
    fun duplicatesRemovedAndSorted() {
        val json = """{"epg_data":[
            {"title":"b","start":"11:00","end":"12:00"},
            {"title":"a","start":"10:00","end":"11:00"},
            {"title":"a","start":"10:00","end":"11:00"}]}"""
        assertEquals(listOf("a", "b"), JsonEpgParser.parse(json, date).map { it.title })
    }
}
