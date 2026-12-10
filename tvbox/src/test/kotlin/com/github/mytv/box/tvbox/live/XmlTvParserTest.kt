package com.github.mytv.box.tvbox.live

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.zip.GZIPOutputStream

class XmlTvParserTest {
    private fun t(iso: String): Long = OffsetDateTime.parse(iso).toInstant().toEpochMilli()

    private fun stream(xml: String): InputStream = ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8))

    private fun gzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    private fun fixture(): ByteArray =
        checkNotNull(javaClass.getResourceAsStream("/epg/migu_playback.xml")).use { it.readBytes() }

    private val day = LocalDate.of(2024, 1, 1)

    /** 规范 §6.5 的 XMLTV 示例。 */
    private val specXml = """
        <tv date="20240101">
          <channel id="CCTV1"><icon src="http://logo/1.png"/><display-name>CCTV1综合</display-name></channel>
          <programme start="20240101120000 +0800" stop="20240101130000" channel="CCTV1">
            <title>新闻30分</title>
          </programme>
        </tv>
    """.trimIndent()

    @Test
    fun specExample_stopWithoutZoneIsGmt8() {
        val result = XmlTvParser.parseDay(stream(specXml), "CCTV1", day)
        assertEquals(listOf(EpgProgramme(t("2024-01-01T12:00+08:00"), t("2024-01-01T13:00+08:00"), "新闻30分", null, "CCTV1")), result)
    }

    @Test
    fun specExample_matchesByDisplayNameAndNormalization() {
        // display-name 原样相等
        assertEquals(1, XmlTvParser.parseDay(stream(specXml), "CCTV1综合", day).size)
        // 归一化：CCTV-1 综合 → CCTV1，与 <channel id="CCTV1"> 相等
        assertEquals(1, XmlTvParser.parseDay(stream(specXml), "CCTV-1 综合", day).size)
        // tvg-id 优先
        assertEquals(1, XmlTvParser.parseDay(stream(specXml), LiveChannel(name = "央视一套", tvgId = "cctv1"), day).size)
        // 对不上的频道
        assertTrue(XmlTvParser.parseDay(stream(specXml), "CCTV2", day).isEmpty())
    }

    @Test
    fun lowercaseIdMatchesDashedPlaylistName() {
        val xml = """<tv><channel id="cctv1"><display-name>综合频道</display-name></channel>
            <programme start="20240101080000 +0800" stop="20240101090000 +0800" channel="cctv1"><title>朝闻天下</title></programme></tv>"""
        // normalize("cctv1") == normalize("CCTV-1 综合") == "CCTV1"
        assertEquals(listOf("朝闻天下"), XmlTvParser.parseDay(stream(xml), "CCTV-1 综合", day).map { it.title })
        // display-name 也参与匹配
        assertEquals(1, XmlTvParser.parseDay(stream(xml), "综合频道", day).size)
    }

    @Test
    fun nonCctvNamesKeepInnerSpaces() {
        // 规范 §9.3 第 25 条：北京 卫视 与 北京卫视 归一化后仍不同
        val xml = """<tv><channel id="北京 卫视"/>
            <programme start="20240101080000 +0800" stop="20240101090000 +0800" channel="北京 卫视"><title>x</title></programme></tv>"""
        assertTrue(XmlTvParser.parseDay(stream(xml), "北京卫视", day).isEmpty())
        assertEquals(1, XmlTvParser.parseDay(stream(xml), " 北京 卫视 ", day).size)
    }

    @Test
    fun dayWindowKeepsCrossMidnightOnly() {
        val xml = """<tv>
            <programme start="20231231220000 +0800" stop="20231231233000 +0800" channel="C"><title>前一天</title></programme>
            <programme start="20231231233000 +0800" stop="20240101003000 +0800" channel="C"><title>跨午夜</title></programme>
            <programme start="20240101233000 +0800" stop="20240102003000 +0800" channel="C"><title>跨到次日</title></programme>
            <programme start="20240102000000 +0800" stop="20240102010000 +0800" channel="C"><title>次日</title></programme>
        </tv>"""
        assertEquals(listOf("跨午夜", "跨到次日"), XmlTvParser.parseDay(stream(xml), "C", day).map { it.title })
        assertEquals(listOf("跨到次日", "次日"), XmlTvParser.parseDay(stream(xml), "C", day.plusDays(1)).map { it.title })
    }

    @Test
    fun invalidProgrammesAreDropped() {
        val xml = """<tv>
            <programme start="20240101100000 +0800" stop="20240101100000 +0800" channel="C"><title>零长</title></programme>
            <programme start="20240101110000 +0800" stop="20240101103000 +0800" channel="C"><title>倒序</title></programme>
            <programme start="2024-01-01 12:00" stop="20240101130000 +0800" channel="C"><title>坏开始</title></programme>
            <programme start="20240101130000 +0800" stop="garbage" channel="C"><title>坏结束</title></programme>
            <programme start="20241301130000 +0800" stop="20241301140000 +0800" channel="C"><title>非法月份</title></programme>
            <programme start="20240101140000 +0800" stop="20240101150000 +0800"><title>没有频道</title></programme>
            <programme start="20240101150000 +0800" stop="20240101160000 +0800" channel="C"><title>好的</title></programme>
        </tv>"""
        assertEquals(listOf("好的"), XmlTvParser.parseDay(stream(xml), "C", day).map { it.title })
    }

    @Test
    fun firstNonEmptyTitleAndDesc() {
        val xml = """<tv><programme start="20240101100000 +0800" stop="20240101110000 +0800" channel="C">
            <title lang="en"></title><title>   </title><title lang="zh"> 真标题 </title><title>第二个标题</title>
            <desc/><desc>简介一</desc><desc>简介二</desc>
        </programme>
        <programme start="20240101110000 +0800" stop="20240101120000 +0800" channel="C"></programme></tv>"""
        val result = XmlTvParser.parseDay(stream(xml), "C", day)
        assertEquals("真标题", result[0].title)
        assertEquals("简介一", result[0].desc)
        assertEquals("", result[1].title)
        assertNull(result[1].desc)
    }

    @Test
    fun missingStopFilledFromNextStart_lastDropped() {
        val xml = """<tv>
            <programme start="20240101100000 +0800" channel="C"><title>a</title></programme>
            <programme start="20240101113000 +0800" stop="20240101120000 +0800" channel="C"><title>b</title></programme>
            <programme start="20240101130000 +0800" channel="C"><title>c</title></programme>
        </tv>"""
        val result = XmlTvParser.parseDay(stream(xml), "C", day)
        assertEquals(listOf("a", "b"), result.map { it.title })
        assertEquals(t("2024-01-01T11:30+08:00"), result[0].endMs)
    }

    @Test
    fun timeFormatsAndZoneOverride() {
        assertEquals(t("2024-01-01T12:00+08:00"), XmlTvParser.parseTime("20240101120000 +0800"))
        assertEquals(t("2024-01-01T12:00+08:00"), XmlTvParser.parseTime("20240101120000+08:00"))
        assertEquals(t("2024-01-01T12:00+08:00"), XmlTvParser.parseTime("20240101120000 +08"))
        assertEquals(t("2024-01-01T12:00Z"), XmlTvParser.parseTime("20240101120000 Z"))
        assertEquals(t("2024-01-01T12:00Z"), XmlTvParser.parseTime("20240101120000 UTC"))
        assertEquals(t("2024-01-01T12:00-05:00"), XmlTvParser.parseTime(" 20240101120000 -0500 "))
        assertEquals(t("2024-01-01T12:00+08:00"), XmlTvParser.parseTime("20240101120000"))
        assertEquals(t("2024-01-01T12:00+08:00"), XmlTvParser.parseTime("202401011200"))
        assertEquals(t("2024-01-01T12:00Z"), XmlTvParser.parseTime("20240101120000", ZoneOffset.UTC))
        assertNull(XmlTvParser.parseTime("2024-01-01 12:00"))
        assertNull(XmlTvParser.parseTime("20240230120000 +0800"))
        assertNull(XmlTvParser.parseTime("20240101120000 +2500"))
        assertNull(XmlTvParser.parseTime(""))
        assertNull(XmlTvParser.parseTime(null))

        val xml = """<tv><programme start="20240101000000" stop="20240101010000" channel="C"><title>x</title></programme></tv>"""
        val utc = XmlTvParser.parseDay(stream(xml), "C", day, ZoneOffset.UTC)
        assertEquals(t("2024-01-01T00:00Z"), utc.single().startMs)
    }

    @Test
    fun tvgShiftMovesProgrammes() {
        val xml = """<tv><programme start="20240101230000 +0800" stop="20240101233000 +0800" channel="C"><title>x</title></programme></tv>"""
        val shifted = XmlTvParser.parseDay(stream(xml), LiveChannel(name = "C", tvgShift = 1.5), day.plusDays(1))
        assertEquals(t("2024-01-02T00:30+08:00"), shifted.single().startMs)
        assertTrue(XmlTvParser.parseDay(stream(xml), LiveChannel(name = "C", tvgShift = 1.5), day).isEmpty())
    }

    private fun secretFile(): File = File.createTempFile("epg-secret", ".txt").apply {
        writeText("TOP-SECRET-CONTENT")
        deleteOnExit()
    }

    @Test
    fun xxe_externalGeneralEntityDoesNotLeak() {
        val secret = secretFile()
        val xml = """<?xml version="1.0"?>
            <!DOCTYPE tv [ <!ENTITY xxe SYSTEM "${secret.toURI()}"> ]>
            <tv><channel id="C"><display-name>&xxe;</display-name></channel>
            <programme start="20240101100000 +0800" stop="20240101110000 +0800" channel="C"><title>前&xxe;后</title><desc>&xxe;</desc></programme></tv>"""
        val result = XmlTvParser.parseDay(stream(xml), "C", day)
        assertEquals(1, result.size)
        assertFalse(result.single().title.contains("SECRET"))
        assertFalse(result.single().desc.orEmpty().contains("SECRET"))
        assertEquals(setOf("C"), XmlTvParser.index(stream(xml)).channelIds)
    }

    @Test
    fun xxe_externalParameterEntityIsNotLoaded() {
        // 外部参数实体若被读入，文件内容会混进 DTD 导致解析失败；关闭后应当正常解析
        val secret = secretFile()
        val xml = """<?xml version="1.0"?>
            <!DOCTYPE tv [ <!ENTITY % remote SYSTEM "${secret.toURI()}"> %remote; ]>
            <tv><programme start="20240101100000 +0800" stop="20240101110000 +0800" channel="C"><title>x</title></programme></tv>"""
        assertEquals(listOf("x"), XmlTvParser.parseDay(stream(xml), "C", day).map { it.title })
    }

    @Test
    fun doctypeWithExternalDtdIsTolerated() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE tv SYSTEM "http://127.0.0.1:9/xmltv.dtd">
            <tv><programme start="20240101100000 +0800" stop="20240101110000 +0800" channel="C"><title>x</title></programme></tv>"""
        assertEquals(1, XmlTvParser.parseDay(stream(xml), "C", day).size)
    }

    @Test
    fun cancellationStopsParsing() {
        val body = StringBuilder("<tv>")
        repeat(2000) { i ->
            body.append("""<programme start="20240101000000 +0800" stop="20240101000100 +0800" channel="C"><title>$i</title></programme>""")
        }
        body.append("</tv>")
        var calls = 0
        var callsAtCancel = -1
        try {
            XmlTvParser.parseDay(stream(body.toString()), "C", day) {
                calls++
                if (calls >= 100 && callsAtCancel < 0) callsAtCancel = calls
                callsAtCancel >= 0
            }
            fail("应当被取消")
        } catch (e: CancellationException) {
            assertEquals("EPG request superseded", e.message)
        }
        // 取消后不再继续回调
        assertEquals(callsAtCancel, calls)
    }

    @Test
    fun gzipIsDetectedByMagic() {
        val plain = XmlTvParser.parseDay(ByteArrayInputStream(fixture()), "CCTV1综合", LocalDate.of(2026, 8, 9))
        val gz = XmlTvParser.parseDay(ByteArrayInputStream(gzip(fixture())), "CCTV1综合", LocalDate.of(2026, 8, 9))
        assertEquals(10, plain.size)
        assertEquals(plain, gz)
    }

    @Test
    fun truncatedXmlReturnsParsedPart() {
        val xml = """<tv><programme start="20240101100000 +0800" stop="20240101110000 +0800" channel="C"><title>完整</title></programme>
            <programme start="20240101110000 +0800" stop="20240101120000 +0800" channel="C"><title>截"""
        assertEquals(listOf("完整"), XmlTvParser.parseDay(stream(xml), "C", day).map { it.title })
        assertTrue(XmlTvParser.parseDay(stream("not xml at all"), "C", day).isEmpty())
        assertTrue(XmlTvParser.parseDay(ByteArrayInputStream(ByteArray(0)), "C", day).isEmpty())
    }

    @Test
    fun miguFixture_singleChannelDay() {
        val date = LocalDate.of(2026, 8, 9)
        val cctv1 = XmlTvParser.parseDay(ByteArrayInputStream(fixture()), "CCTV-1 综合", date)
        assertEquals(10, cctv1.size)
        assertEquals("星光大道-2026-43", cctv1.first().title)
        assertEquals(t("2026-08-09T00:00+08:00"), cctv1.first().startMs)
        assertEquals(t("2026-08-09T06:00+08:00"), cctv1.last().endMs)
        assertEquals("CCTV1综合", cctv1.first().channel)
        assertEquals(cctv1.sortedBy { it.startMs }, cctv1)

        val cctv5plus = XmlTvParser.parseDay(ByteArrayInputStream(fixture()), "cctv-5+体育赛事", date)
        assertEquals(10, cctv5plus.size)
        assertEquals("CCTV5+体育赛事", cctv5plus.first().channel)

        // 东方卫视的第一条从 8 日 23:43 跨到 9 日 00:10：两天都能看到
        val dragonDay8 = XmlTvParser.parseDay(ByteArrayInputStream(fixture()), "东方卫视", LocalDate.of(2026, 8, 8))
        assertEquals(listOf("极限挑战宝藏行"), dragonDay8.map { it.title })
        val dragonDay9 = XmlTvParser.parseDay(ByteArrayInputStream(fixture()), "东方卫视", date)
        assertEquals(10, dragonDay9.size)
        assertEquals("极限挑战宝藏行", dragonDay9.first().title)
    }

    @Test
    fun miguFixture_bulkAndIndex() {
        val channels = listOf(
            LiveChannel(name = "CCTV1", tvgName = "CCTV1综合"),
            LiveChannel(name = "东方卫视"),
            LiveChannel(name = "湖南卫视"),
            LiveChannel(name = "CCTV5+", tvgId = "CCTV5+"),
        )
        val result = XmlTvParser.parse(ByteArrayInputStream(fixture()), channels)
        assertEquals(setOf("CCTV1", "东方卫视", "CCTV5+"), result.programmes.keys)
        assertEquals(10, result.programmesFor(channels[0]).size)
        assertTrue(result.programmesFor(channels[2]).isEmpty())

        val window = XmlTvParser.parse(
            ByteArrayInputStream(fixture()), channels,
            fromMs = t("2026-08-09T01:00+08:00"), toMs = t("2026-08-09T02:00+08:00"),
        )
        // 00:47–01:31 与 01:31–02:01 与窗口有交集；02:01 开播的不在窗口内
        assertEquals(listOf("生活早参考-特别节目（生活圈）2026-215", "晚间新闻"), window.programmesFor(channels[0]).map { it.title })

        val index = XmlTvParser.index(ByteArrayInputStream(fixture()))
        assertEquals(listOf("CCTV1综合", "CCTV5+体育赛事", "东方卫视"), index.channelIds.toList())
        assertEquals(30, index.programmeCount)
        assertEquals("CCTV1综合", index.resolve(LiveChannel(name = "CCTV-1")))
        assertNull(index.resolve(LiveChannel(name = "湖南卫视")))
        assertEquals(10, index.programmes(LiveChannel(name = "东方卫视"), LocalDate.of(2026, 8, 9)).size)
    }

    @Test
    fun iconsAreCollectedForLogoFallback() {
        val channel = LiveChannel(name = "CCTV-1")
        val result = XmlTvParser.parse(stream(specXml), listOf(channel))
        assertEquals("http://logo/1.png", result.iconFor(channel))
        assertEquals("http://logo/1.png", XmlTvParser.index(stream(specXml)).icon(channel))
    }

    @Test
    fun normalizationCollisionPicksOneChannelByPriority() {
        val xml = """<tv>
            <channel id="CCTV4中文国际"><display-name>CCTV4中文国际</display-name></channel>
            <channel id="CCTV4欧洲"><display-name>CCTV4欧洲</display-name></channel>
            <programme start="20240101100000 +0800" stop="20240101110000 +0800" channel="CCTV4中文国际"><title>国际</title></programme>
            <programme start="20240101100000 +0800" stop="20240101110000 +0800" channel="CCTV4欧洲"><title>欧洲</title></programme>
        </tv>"""
        // 原样相等优先
        assertEquals(listOf("欧洲"), XmlTvParser.parseDay(stream(xml), "CCTV4欧洲", day).map { it.title })
        // 只有归一化能对上时取文档里第一个有节目的频道，不把两个频道混在一起
        assertEquals(listOf("国际"), XmlTvParser.parseDay(stream(xml), "CCTV-4", day).map { it.title })
        // tvg-id 优先于频道名
        assertEquals(listOf("欧洲"), XmlTvParser.parseDay(stream(xml), LiveChannel(name = "CCTV4", tvgId = "CCTV4欧洲"), day).map { it.title })
    }

    @Test
    fun duplicateProgrammesRemoved() {
        val p = """<programme start="20240101100000 +0800" stop="20240101110000 +0800" channel="C"><title>x</title></programme>"""
        val xml = "<tv>$p$p<programme start=\"20240101090000 +0800\" stop=\"20240101100000 +0800\" channel=\"C\"><title>y</title></programme></tv>"
        assertEquals(listOf("y", "x"), XmlTvParser.parseDay(stream(xml), "C", day).map { it.title })
    }

    @Test
    fun indexRespectsProgrammeLimit() {
        val body = StringBuilder("<tv>")
        repeat(50) { i ->
            body.append("""<programme start="202401011${i % 10}0000 +0800" stop="202401011${i % 10}3000 +0800" channel="C$i"><title>$i</title></programme>""")
        }
        body.append("</tv>")
        val index = XmlTvParser.index(stream(body.toString()), maxProgrammes = 20)
        assertEquals(20, index.programmeCount)
    }
}
