package com.mytv.box.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveParserTest {
    @Test
    fun `txt groups channels and merges backup urls`() {
        val text = """
            ﻿央视,#genre#
            CCTV-1,http://a/1.m3u8#http://b/1.m3u8
            CCTV-1,http://c/1.m3u8
            // 注释
            无效行
            卫视,#genre#
            湖南卫视,https://h/hn.m3u8
        """.trimIndent()
        val groups = LiveParser.parse(text)
        assertEquals(listOf("央视", "卫视"), groups.map { it.name })
        assertEquals(listOf("http://a/1.m3u8", "http://b/1.m3u8", "http://c/1.m3u8"), groups[0].channels.single().urls)
        assertEquals("湖南卫视", groups[1].channels.single().name)
    }

    @Test
    fun `channels before any genre line go to 未分组`() {
        val groups = LiveParser.parse("频道A,http://x/a\n")
        assertEquals("未分组", groups.single().name)
    }

    @Test
    fun `m3u reads group-title logo and name`() {
        val text = """
            #EXTM3U x-tvg-url="http://epg"
            #EXTINF:-1 tvg-name="CCTV1" tvg-logo="http://logo/1.png" group-title="央视",CCTV-1 综合
            http://a/1.m3u8
            #EXTINF:-1 group-title="央视",CCTV-1 综合
            http://b/1.m3u8
            #EXTINF:-1,无分组频道
            http://c/2.m3u8
        """.trimIndent()
        val groups = LiveParser.parse(text)
        assertEquals(listOf("央视", "未分组"), groups.map { it.name })
        val cctv = groups[0].channels.single()
        assertEquals("CCTV-1 综合", cctv.name)
        assertEquals("http://logo/1.png", cctv.logo)
        assertEquals(listOf("http://a/1.m3u8", "http://b/1.m3u8"), cctv.urls)
        assertNull(groups[1].channels.single().logo)
    }

    @Test
    fun `proxy url unwraps base64 ext`() {
        // "http://example.com/live.txt" 的 URL 安全 base64，去掉了填充
        val url = "proxy://do=live&type=txt&ext=aHR0cDovL2V4YW1wbGUuY29tL2xpdmUudHh0"
        assertEquals("http://example.com/live.txt", LiveParser.unwrapProxy(url))
        assertEquals("http://plain/list.txt", LiveParser.unwrapProxy("http://plain/list.txt"))
    }
}
