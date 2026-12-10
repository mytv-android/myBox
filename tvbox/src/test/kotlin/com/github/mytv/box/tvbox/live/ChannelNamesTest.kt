package com.github.mytv.box.tvbox.live

import org.junit.Assert.assertEquals
import org.junit.Test

class ChannelNamesTest {

    @Test
    fun goldenVectors() {
        // 规范 §6.5.1 / §9.4 黄金向量（TVBoxOS-M3 XmlTvParserTest）
        assertEquals("CCTV1", ChannelNames.normalize("CCTV-1 综合"))
        assertEquals("CCTV5+", ChannelNames.normalize("cctv-5+体育赛事"))
        assertEquals("CCTV4K", ChannelNames.normalize("CCTV-4K超高清"))
        assertEquals("湖南卫视", ChannelNames.normalize(" 湖南卫视 "))
        assertEquals("", ChannelNames.normalize(null))
        // 第 4 步：非 CCTV 名返回未删空格的原样 trim
        assertEquals("北京 卫视", ChannelNames.normalize("北京 卫视"))
        assertEquals("CCTV1", ChannelNames.normalize("CCTV1 综合"))
    }

    @Test
    fun cctvVariants() {
        assertEquals("CCTV1", ChannelNames.normalize("CCTV1综合"))
        assertEquals("CCTV1", ChannelNames.normalize("cctv1"))
        assertEquals("CCTV13", ChannelNames.normalize("CCTV-13 新闻"))
        assertEquals("CCTV5+", ChannelNames.normalize("CCTV5+"))
        assertEquals("CCTV4K", ChannelNames.normalize("cctv4k"))
        // 归一化碰撞：欧洲/美洲版都归成 CCTV4（解析器按优先级只取一个 XMLTV 频道）
        assertEquals("CCTV4", ChannelNames.normalize("CCTV4欧洲"))
        // 数字后跟非中文：不命中第 3 步，第 4 步保留大写的紧凑形
        assertEquals("CCTV1HD", ChannelNames.normalize("cctv-1 hd"))
        assertEquals("CCTV", ChannelNames.normalize("cctv"))
        assertEquals("CCTV新闻", ChannelNames.normalize("cctv 新闻"))
    }

    @Test
    fun nonCctvNamesKeepCaseAndInnerSpaces() {
        assertEquals("CGTN 纪录", ChannelNames.normalize("  CGTN 纪录\t"))
        assertEquals("Hunan TV", ChannelNames.normalize("Hunan TV"))
        assertEquals("东方-卫视", ChannelNames.normalize("东方-卫视"))
        assertEquals("", ChannelNames.normalize("   "))
    }

    @Test
    fun trimFollowsJavaStringTrim() {
        // Java String.trim() 只去 <= U+0020 的字符，全角空格保留（与 M3 逐字节一致）
        val ideographicSpace = Char(0x3000)
        assertEquals("湖南卫视$ideographicSpace", ChannelNames.normalize(" 湖南卫视$ideographicSpace"))
    }

    @Test
    fun keysArePrioritisedAndDeduplicated() {
        val channel = LiveChannel(name = "CCTV-1 综合", tvgId = "cctv1", tvgName = "CCTV-1 综合")
        assertEquals(listOf("cctv1" to "CCTV1", "CCTV-1 综合" to "CCTV1"), ChannelNames.keys(channel))
        assertEquals(listOf("湖南卫视" to "湖南卫视"), ChannelNames.keys(LiveChannel(name = " 湖南卫视 ", tvgId = " ")))
    }
}
