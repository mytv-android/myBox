package com.github.mytv.box.tvbox.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class EpgTemplatesTest {
    private val date = LocalDate.of(2024, 1, 1)

    @Test
    fun specTemplate_encodesNameWithPercent20() {
        val channel = LiveChannel(name = "CCTV1 综合")
        assertEquals(
            "http://epg.112114.xyz/?ch=CCTV1%20%E7%BB%BC%E5%90%88&date=2024-01-01",
            EpgTemplates.epgUrl("http://epg.112114.xyz/?ch={name}&date={date}", channel, date),
        )
    }

    @Test
    fun placeholders_preferTvgFields() {
        val channel = LiveChannel(name = "频道", tvgId = "cctv5+", tvgName = "CCTV5+ 体育", logo = "a b.png")
        assertEquals(
            "https://e/x?n=CCTV5%2B%20%E4%BD%93%E8%82%B2&i=cctv5%2B&e=cctv5%2B&d=2024-01-01&l=a%20b.png",
            EpgTemplates.epgUrl(" https://e/x?n={name}&i={id}&e={epg}&d={date}&l={logo} ", channel, date),
        )
        // 没有 tvg 字段时都退回频道名；没有台标时 {logo} 为空
        val plain = LiveChannel(name = "湖南卫视")
        assertEquals(
            "https://e/%E6%B9%96%E5%8D%97%E5%8D%AB%E8%A7%86/%E6%B9%96%E5%8D%97%E5%8D%AB%E8%A7%86?l=",
            EpgTemplates.epgUrl("https://e/{name}/{id}?l={logo}", plain, date),
        )
    }

    @Test
    fun fallback_appendsChannelAndDate() {
        val channel = LiveChannel(name = "CCTV1 综合", tvgName = "CCTV1")
        assertEquals("http://epg.x/api?ch=CCTV1&date=2024-01-01", EpgTemplates.epgUrl("http://epg.x/api", channel, date))
        assertEquals("https://epg.x/api?token=1&ch=CCTV1&date=2024-01-01", EpgTemplates.epgUrl("https://epg.x/api?token=1", channel, date))
        assertEquals("http://epg.x/api?ch=CCTV1&date=2024-01-01", EpgTemplates.epgUrl("http://epg.x/api?", channel, date))
        assertEquals("http://epg.x/api?a=1&ch=CCTV1&date=2024-01-01#top", EpgTemplates.epgUrl("http://epg.x/api?a=1#top", channel, date))
        val spaced = LiveChannel(name = "北京 卫视")
        assertEquals("http://epg.x/?ch=%E5%8C%97%E4%BA%AC%20%E5%8D%AB%E8%A7%86&date=2024-01-01", EpgTemplates.epgUrl("http://epg.x/", spaced, date))
    }

    @Test
    fun fallback_skipsXmlTvExistingParamsAndNonHttp() {
        val channel = LiveChannel(name = "CCTV1")
        assertEquals("http://epg.x/e.xml", EpgTemplates.epgUrl("http://epg.x/e.xml", channel, date))
        assertEquals("http://epg.x/e.xml.gz?v=2", EpgTemplates.epgUrl("http://epg.x/e.xml.gz?v=2", channel, date))
        assertEquals("http://epg.x/api?ch=CCTV9", EpgTemplates.epgUrl("http://epg.x/api?ch=CCTV9", channel, date))
        assertEquals("http://epg.x/api?date=2023-12-31", EpgTemplates.epgUrl("http://epg.x/api?date=2023-12-31", channel, date))
        assertEquals("CCTV1", EpgTemplates.epgUrl("CCTV1", channel, date))
        assertEquals("ftp://epg.x/api", EpgTemplates.epgUrl("ftp://epg.x/api", channel, date))
    }

    @Test
    fun logoUrl_replacesIdNameLogo() {
        val channel = LiveChannel(name = "CCTV1综合", tvgId = "CCTV1", logo = "cctv1")
        assertEquals(
            "https://epg.112114.xyz/logo/CCTV1%E7%BB%BC%E5%90%88.png",
            EpgTemplates.logoUrl("https://epg.112114.xyz/logo/{name}.png", channel),
        )
        assertEquals("https://l/CCTV1/cctv1.png", EpgTemplates.logoUrl("https://l/{id}/{logo}.png", channel))
        assertEquals("https://l/.png", EpgTemplates.logoUrl("https://l/{logo}.png", LiveChannel(name = "x")))
        assertEquals("https://l/static.png", EpgTemplates.logoUrl("https://l/static.png", channel))
        assertEquals("https://l/CCTV5%2B.png", EpgTemplates.logoUrl("https://l/{name}.png", LiveChannel(name = "CCTV5+")))
    }

    @Test
    fun isXmlTv_ignoresQueryFragmentAndCase() {
        assertTrue(EpgTemplates.isXmlTv("https://epg.x/e.xml"))
        assertTrue(EpgTemplates.isXmlTv("https://epg.x/e.XML?token=1"))
        assertTrue(EpgTemplates.isXmlTv("http://epg.51zmt.top:8000/e.xml.gz"))
        assertTrue(EpgTemplates.isXmlTv("http://epg.x/all.gz#v1"))
        assertFalse(EpgTemplates.isXmlTv("http://epg.x/api?file=e.xml"))
        assertFalse(EpgTemplates.isXmlTv("http://epg.x/?ch={name}&date={date}"))
        assertFalse(EpgTemplates.isXmlTv("http://epg.x/xml"))
    }

    @Test
    fun isTemplate() {
        assertTrue(EpgTemplates.isTemplate("http://x/?ch={name}"))
        assertFalse(EpgTemplates.isTemplate("http://x/e.xml"))
    }
}
