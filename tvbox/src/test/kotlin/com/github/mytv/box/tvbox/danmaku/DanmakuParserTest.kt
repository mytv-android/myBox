package com.github.mytv.box.tvbox.danmaku

import com.github.mytv.box.tvbox.danmaku.DanmakuItem.Companion.MODE_BOTTOM
import com.github.mytv.box.tvbox.danmaku.DanmakuItem.Companion.MODE_SCROLL
import com.github.mytv.box.tvbox.danmaku.DanmakuItem.Companion.MODE_TOP
import com.github.mytv.box.tvbox.danmaku.DanmakuParser.XmlLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset
import kotlin.random.Random

class DanmakuParserTest {

    private fun resource(name: String): ByteArray =
        requireNotNull(javaClass.getResourceAsStream("/danmaku/$name")) { "缺少测试资源 $name" }.use { it.readBytes() }

    private fun d(p: String, text: String) = "<d p=\"$p\">$text</d>"

    // ---------------------------------------------------------------------------------------------
    // bilibili XML
    // ---------------------------------------------------------------------------------------------

    @Test
    fun bilibiliXml_fixture_sortedStableWithAllFields() {
        val items = DanmakuParser.parse(resource("bilibili.xml"))
        assertEquals(
            listOf(
                DanmakuItem(5500, MODE_TOP, 0xFF0000, 18, "顶部红色小字"),
                DanmakuItem(5500, MODE_SCROLL, 0x00FF00, 25, "同一时间第二条"), // 同一时间保持原顺序
                DanmakuItem(12345, MODE_SCROLL, 0xFFFFFF, 25, "文本"),
                DanmakuItem(30000, MODE_BOTTOM, 0xFFFFFF, 25, "底部弹幕"),
                DanmakuItem(61200, MODE_SCROLL, 0x0000FF, 36, "大号蓝色 & 符号 <b>"),
            ),
            items,
        )
    }

    @Test
    fun specGoldenVector_5_12_2_1() {
        val xml = """
            <i>
              <d p="12.345,1,25,16777215,1700000000,0,abc,123">弹幕文本</d>
              <d p="30.0,4,25,16777215,1700000000,0,abc,124">底部弹幕</d>
            </i>
        """.trimIndent()
        assertEquals(
            listOf(DanmakuItem(12345, MODE_SCROLL, 0xFFFFFF, 25, "弹幕文本"), DanmakuItem(30000, MODE_BOTTOM, 0xFFFFFF, 25, "底部弹幕")),
            DanmakuParser.parse(xml),
        )
    }

    @Test
    fun parseTime_specFormula() {
        assertEquals(12345L, DanmakuParser.parseTime("12.345,1,25,16777215,1700000000,0,abc,123"))
        assertEquals(30000L, DanmakuParser.parseTime("30.0,4,25,16777215"))
        assertEquals(12500L, DanmakuParser.parseTime("12.5")) // 规范用 split(",")[0]，没有逗号也能解
        assertEquals(0L, DanmakuParser.parseTime("0,1,25,1"))
        assertEquals(Long.MIN_VALUE, DanmakuParser.parseTime("abc,1,25,16777215"))
        assertEquals(Long.MIN_VALUE, DanmakuParser.parseTime(""))
        assertEquals(Long.MIN_VALUE, DanmakuParser.parseTime(",1,25"))
        assertEquals(Long.MIN_VALUE, DanmakuParser.parseTime("NaN,1"))
        assertEquals(Long.MIN_VALUE, DanmakuParser.parseTime("Infinity,1"))
    }

    @Test
    fun unparseableOrNegativeTimeAndBlankTextAreDropped() {
        val xml = "<i>" + d("abc,1,25,16777215", "坏时间") + d("-1.5,1,25,16777215", "负时间") +
            d("1,1,25,16777215", "   ") + d("2,1,25,16777215", "好的") + "</i>"
        assertEquals(listOf(DanmakuItem(2000, text = "好的")), DanmakuParser.parse(xml))
    }

    // ---------------------------------------------------------------------------------------------
    // 三级兜底（§5.12.2.2）
    // ---------------------------------------------------------------------------------------------

    @Test
    fun level1_fastRegex_onlyWhenStartPositionPositive() {
        val xml = String(resource("bilibili.xml"), Charsets.UTF_8)
        val fast = DanmakuParser.parseXml(xml, 12345)
        assertEquals(XmlLevel.FAST_REGEX, fast.level)
        // 起播位置过滤：>= startPosition 的保留（边界相等也保留）
        assertEquals(listOf("文本", "底部弹幕", "大号蓝色 & 符号 <b>"), fast.raw.map { it.text })

        // startPosition = 0 不走 ①，直接 ② 流式解析
        assertEquals(XmlLevel.SAX, DanmakuParser.parseXml(xml, 0).level)
        assertEquals(XmlLevel.SAX, DanmakuParser.parseXml(xml, -5).level)
    }

    @Test
    fun level1_and_level2_giveSameItems() {
        val bytes = resource("bilibili.xml")
        val viaRegex = DanmakuParser.parse(bytes, startPositionMs = 1)
        val viaSax = DanmakuParser.parse(bytes, startPositionMs = 0)
        assertEquals(viaSax, viaRegex)
    }

    @Test
    fun level1_emptyFallsThroughToLevel2AndLevel3() {
        // 起播位置之后没有弹幕：① 空 → ② 空（算失败）→ ③ 也空
        val xml = "<i>" + d("1,1,25,16777215", "a") + d("2,1,25,16777215", "b") + "</i>"
        val result = DanmakuParser.parseXml(xml, 60_000)
        assertEquals(XmlLevel.RAW_REGEX, result.level)
        assertTrue(result.raw.isEmpty())
        assertEquals(emptyList<DanmakuItem>(), DanmakuParser.parse(xml, 60_000))
    }

    @Test
    fun level2_illegalEntitiesFixture_isRepairedAndParsedBySax() {
        val xml = String(resource("illegal_entities.xml"), Charsets.UTF_8)
        val result = DanmakuParser.parseXml(xml, 0)
        assertEquals(XmlLevel.SAX, result.level)
        assertEquals(
            listOf(
                "Tom & Jerry",
                "空格&nbsp;实体", // 非法命名实体被转义成字面量
                "&nbsp没分号",
                "平假名あ", // &#12354;
                "表情😀", // &#x1F600;
                "已转义&lt;不二次解码", // &amp;lt; 是合法实体，只解一层
                "?a=1&b=2&param",
            ),
            result.raw.map { it.text },
        )
        assertEquals(7, DanmakuParser.parse(xml).size)
    }

    @Test
    fun level3_noRootElement_saxFailsAndHalfResultIsDiscarded() {
        // 缺省根容器 <i>：SAX 在第二个顶层元素处抛异常（此时已解析出一条），必须清空后走 ③
        val xml = d("1,1,25,16777215", "第一条") + "\n" + d("2,1,25,16777215", "第二条") + "\n" + d("3,1,25,16777215", "第三条")
        val result = DanmakuParser.parseXml(xml, 0)
        assertEquals(XmlLevel.RAW_REGEX, result.level)
        assertEquals(listOf("第一条", "第二条", "第三条"), result.raw.map { it.text })
    }

    @Test
    fun level3_nestedElementInsideD_likeXmlPullNextText() {
        val xml = "<i>" + d("1,1,25,16777215", "hello<br/>world") + d("2,1,25,16777215", "ok") + "</i>"
        val result = DanmakuParser.parseXml(xml, 0)
        assertEquals(XmlLevel.RAW_REGEX, result.level)
        assertEquals(listOf("hello<br/>world", "ok"), result.raw.map { it.text })
    }

    @Test
    fun level3_legalLookingButInvalidCharRef() {
        // &#0; 形式上合法（不会被转义），但不是 XML 合法字符 → SAX 失败 → ③，正文保留字面量
        val xml = "<i>" + d("1,1,25,16777215", "x&#0;y") + "</i>"
        val result = DanmakuParser.parseXml(xml, 0)
        assertEquals(XmlLevel.RAW_REGEX, result.level)
        assertEquals(listOf("x&#0;y"), result.raw.map { it.text })
    }

    @Test
    fun level3_unclosedRootAndUppercaseTags() {
        val unclosed = "<i>" + d("1,1,25,16777215", "a") + d("2,5,25,255", "b")
        assertEquals(XmlLevel.RAW_REGEX, DanmakuParser.parseXml(unclosed, 0).level)
        assertEquals(listOf(DanmakuItem(1000, text = "a"), DanmakuItem(2000, MODE_TOP, 0x0000FF, 25, "b")), DanmakuParser.parse(unclosed))

        // SAX 区分大小写拿不到 <D>，「一条都没有」同样算 ② 失败；③ 的正则不区分大小写
        val upper = "<I><D P='3.5,4,25,16777215'>大写</D></I>"
        val result = DanmakuParser.parseXml(upper, 0)
        assertEquals(XmlLevel.RAW_REGEX, result.level)
        assertEquals(listOf(DanmakuItem(3500, MODE_BOTTOM, 0xFFFFFF, 25, "大写")), DanmakuParser.parse(upper))
    }

    @Test
    fun regexPath_decodesTextSinglePassAndUnwrapsCdata() {
        // 无根元素 → 第 3 级正则路径
        val xml = d("1,1,25,16777215", "&amp;lt;b&amp;gt;") + d("2,1,25,16777215", "&lt;i&gt;&quot;&apos;&#12354;&#x41;&nbsp;") +
            d("3,1,25,16777215", "<![CDATA[原样 &amp; <保留>]]>")
        val result = DanmakuParser.parseXml(xml, 0)
        assertEquals(XmlLevel.RAW_REGEX, result.level)
        assertEquals(listOf("&lt;b&gt;", "<i>\"'あA&nbsp;", "原样 &amp; <保留>"), result.raw.map { it.text })
    }

    @Test
    fun regexPath_singleQuotedAndExtraAttributes() {
        val xml = "<d id=\"7\" p='4.25,5,25,16711680' class=\"x\">单引号</d><d\n p=\"5,1,25,1\"\n>跨行\n正文</d>"
        assertEquals(
            listOf(DanmakuItem(4250, MODE_TOP, 0xFF0000, 25, "单引号"), DanmakuItem(5000, MODE_SCROLL, 1, 25, "跨行\n正文")),
            DanmakuParser.parse(xml),
        )
    }

    // ---------------------------------------------------------------------------------------------
    // 非法实体修复（§5.12.2.3）
    // ---------------------------------------------------------------------------------------------

    @Test
    fun escapeIllegalEntities_keepsLegalOnes() {
        val legal = "a &amp; b &lt; &gt; &quot; &apos; &#12345; &#x1F600; &#X1f600; &#123456789;"
        assertSame(legal, DanmakuParser.escapeIllegalEntities(legal)) // 没有非法 & 时原串返回
    }

    @Test
    fun escapeIllegalEntities_escapesEveryIllegalAmpersand() {
        val cases = mapOf(
            "a & b" to "a &amp; b",
            "&nbsp" to "&amp;nbsp",
            "&nbsp;" to "&amp;nbsp;",
            "&param" to "&amp;param",
            "&#;" to "&amp;#;",
            "&#x;" to "&amp;#x;",
            "&#12a;" to "&amp;#12a;",
            "&#xZZ;" to "&amp;#xZZ;",
            "&AMP;" to "&amp;AMP;", // 命名实体区分大小写
            "&#1234567890;" to "&amp;#1234567890;", // 长度 11 > 10
            "&amp;x&y" to "&amp;x&amp;y", // 第一个非法 & 之前的合法实体不动，不会二次转义
            "&a;&amp;&" to "&amp;a;&amp;&amp;",
            "x&" to "x&amp;",
        )
        for ((input, expected) in cases) assertEquals(input, expected, DanmakuParser.escapeIllegalEntities(input))
    }

    @Test
    fun isLegalEntity_table() {
        for (entity in listOf("amp;", "lt;", "gt;", "quot;", "apos;", "#12345;", "#x1F600;", "#X1f600;", "#0;")) {
            assertTrue(entity, DanmakuParser.isLegalEntity("&$entity", 1))
        }
        for (entity in listOf("nbsp;", "nbsp", "#;", "#x;", "# 1;", "#١٢;", "verylongname;", "")) {
            assertFalse(entity, DanmakuParser.isLegalEntity("&$entity", 1))
        }
    }

    @Test
    fun decodeXmlString_specOrder_vs_singlePassTextDecoder() {
        assertEquals("a&b\"c'd>e<f", DanmakuParser.decodeXmlString("a&amp;b&quot;c&apos;d&gt;e&lt;f"))
        assertEquals("", DanmakuParser.decodeXmlString(""))
        // 规范顺序是连续 replace：&amp;lt; 会被解两层（只用于 p 属性，p 里只有数字和逗号）
        assertEquals("<", DanmakuParser.decodeXmlString("&amp;lt;"))
        // 正文用单遍解码，与标准 XML 语义一致
        assertEquals("&lt;", DanmakuParser.decodeEntities("&amp;lt;"))
        assertEquals("a&b", DanmakuParser.decodeEntities("a&amp;b"))
        assertEquals("&#xD800; &unknown; & alone", DanmakuParser.decodeEntities("&#xD800; &unknown; & alone"))
    }

    // ---------------------------------------------------------------------------------------------
    // p 的四段与颜色
    // ---------------------------------------------------------------------------------------------

    @Test
    fun paramHeuristic_bilibiliVsDandanplay() {
        fun item(p: String) = DanmakuParser.toItem(p, "t")
        // bilibili time,mode,size,color —— M3 normalizeDanmakuParam 会把这里的 25 当成颜色，不能照抄
        assertEquals(DanmakuItem(1500, MODE_SCROLL, 255, 25, "t"), item("1.5,1,25,255"))
        assertEquals(DanmakuItem(1500, MODE_BOTTOM, 0x00FF00, 18, "t"), item("1.5,4,18,65280,1700000000,0,abc,1"))
        // dandanplay time,mode,color,user
        assertEquals(DanmakuItem(1500, MODE_SCROLL, 0xFFFFFF, 25, "t"), item("1.5,1,16777215,[BiliBili]abc"))
        assertEquals(DanmakuItem(1500, MODE_TOP, 0xFF0000, 25, "t"), item("1.5,5,16711680,user"))
        assertEquals(DanmakuItem(1500, MODE_SCROLL, 0xFF0000, 25, "t"), item("1.5,1,#ff0000,u"))
        // 边界：100 仍是字号，101 起是颜色
        assertEquals(DanmakuItem(1500, MODE_SCROLL, 255, 100, "t"), item("1.5,1,100,255"))
        assertEquals(DanmakuItem(1500, MODE_SCROLL, 101, 25, "t"), item("1.5,1,101,u"))
        // 段数不足 / 非法段取默认
        assertEquals(DanmakuItem(1500, MODE_SCROLL, 0xFFFFFF, 25, "t"), item("1.5"))
        assertEquals(DanmakuItem(1500, MODE_SCROLL, 0xFFFFFF, 25, "t"), item("1.5,abc,x,y"))
        assertEquals(DanmakuItem(1500, MODE_SCROLL, 0xFFFFFF, 25, "t"), item("1.5,0,0,-1")) // mode 0 → 滚动；-1 = 白
        assertEquals(DanmakuItem(1500, 7, 0xFFFFFF, 25, "t"), item("1.5,7,25,16777215")) // 高级弹幕原样保留
        assertNull(item("-1,1,25,1"))
        assertNull(DanmakuParser.toItem("1,1,25,1", " "))
    }

    @Test
    fun parseColor_formats() {
        assertEquals(0xFFFFFF, DanmakuParser.parseColor("#fff"))
        assertEquals(0xFF0000, DanmakuParser.parseColor("#FF0000"))
        assertEquals(0xFF0000, DanmakuParser.parseColor("#80FF0000"))
        assertEquals(0x00FF00, DanmakuParser.parseColor("0x00ff00"))
        assertEquals(0xFF0000, DanmakuParser.parseColor("rgb(255, 0, 0)"))
        assertEquals(0x0A0B0C, DanmakuParser.parseColor("rgba(10,11,12,0.5)"))
        assertEquals(0xFFFFFF, DanmakuParser.parseColor("16777215"))
        assertEquals(0, DanmakuParser.parseColor("-16777216")) // 有符号 ARGB 黑
        assertEquals(0xFFFFFF, DanmakuParser.parseColor("-1"))
        assertNull(DanmakuParser.parseColor("abc"))
        assertNull(DanmakuParser.parseColor("#zz"))
        assertNull(DanmakuParser.parseColor("#"))
        assertNull(DanmakuParser.parseColor(""))
        assertNull(DanmakuParser.parseColor(null))
    }

    // ---------------------------------------------------------------------------------------------
    // JSON
    // ---------------------------------------------------------------------------------------------

    @Test
    fun json_dandanplay() {
        assertEquals(
            listOf(
                DanmakuItem(3500, MODE_TOP, 0xFF0000, 25, "顶部红"),
                DanmakuItem(12340, MODE_SCROLL, 0xFFFFFF, 25, "第一条"),
                DanmakuItem(60000, MODE_BOTTOM, 0x00FF00, 25, "底部绿"),
            ),
            DanmakuParser.parse(resource("dandanplay.json")),
        )
    }

    @Test
    fun json_dplayerV3() {
        assertEquals(
            listOf(
                DanmakuItem(500, MODE_BOTTOM, 0x00FF00, 25, "底部"),
                DanmakuItem(1500, MODE_SCROLL, 0xFFFFFF, 25, "滚动"),
                DanmakuItem(2000, MODE_SCROLL, 0xFFFFFF, 25, "名字类型"),
                DanmakuItem(3250, MODE_TOP, 0xFF0000, 25, "顶部"),
            ),
            DanmakuParser.parse(resource("dplayer.json")),
        )
    }

    @Test
    fun json_danmakuWrapperWithPOrTimeFields() {
        val json = """{"danmaku":[
            {"p":"1.5,1,25,16711680","text":"p 字段"},
            {"time":2.5,"text":"time 字段","color":"#00ff00","mode":"top","size":30},
            {"time":"3","m":"字符串时间","type":"bottom"}
        ]}"""
        assertEquals(
            listOf(
                DanmakuItem(1500, MODE_SCROLL, 0xFF0000, 25, "p 字段"),
                DanmakuItem(2500, MODE_TOP, 0x00FF00, 30, "time 字段"),
                DanmakuItem(3000, MODE_BOTTOM, 0xFFFFFF, 25, "字符串时间"),
            ),
            DanmakuParser.parse(json),
        )
    }

    @Test
    fun json_dataArrayOfBilibiliStyleObjects_progressInMs() {
        val json = """{"code":0,"data":[{"id":1,"progress":1500,"mode":4,"fontsize":18,"color":255,"content":"b站 JSON"},{"progress":0,"mode":1,"content":"零点"}]}"""
        assertEquals(
            listOf(DanmakuItem(0, MODE_SCROLL, 0xFFFFFF, 25, "零点"), DanmakuItem(1500, MODE_BOTTOM, 255, 18, "b站 JSON")),
            DanmakuParser.parse(json),
        )
    }

    @Test
    fun json_plainArrayDanmukuNestedAndXmlString() {
        assertEquals(
            listOf(DanmakuItem(1000, text = "y"), DanmakuItem(3000, MODE_BOTTOM, 0xFFFFFF, 25, "x")),
            DanmakuParser.parse("""[{"time":"3","text":"x","type":"bottom"},{"stime":1,"content":"y"}]"""),
        )
        assertEquals(
            listOf(DanmakuItem(1200, MODE_TOP, 0xFFFFFF, 25, "弹幕库")),
            DanmakuParser.parse("""{"code":23,"name":"x","danum":1,"danmuku":[[1.2,"top","#fff","","弹幕库","",""]]}"""),
        )
        assertEquals(
            listOf(DanmakuItem(1000, text = "嵌套")),
            DanmakuParser.parse("""{"code":0,"data":{"list":[{"p":"1,1,25,16777215","m":"嵌套"}]}}"""),
        )
        assertEquals(
            listOf(DanmakuItem(1000, text = "xml in json")),
            DanmakuParser.parse("""{"code":0,"data":"<i><d p=\"1,1,25,16777215\">xml in json</d></i>"}"""),
        )
    }

    @Test
    fun json_startPositionFilter() {
        assertEquals(listOf(12340L, 60000L), DanmakuParser.parse(resource("dandanplay.json"), startPositionMs = 10_000).map { it.timeMs })
    }

    @Test
    fun json_withoutDanmakuOrBroken_isEmptyOrFallsBackToXml() {
        assertEquals(emptyList<DanmakuItem>(), DanmakuParser.parse("""[{"name":"第1集","url":"http://x/1.xml"}]"""))
        assertEquals(emptyList<DanmakuItem>(), DanmakuParser.parse("""{"comments":["""))
        assertEquals(emptyList<DanmakuItem>(), DanmakuParser.parse("""{"code":404,"msg":"not found"}"""))
        // 「[」开头但其实是带 <d> 的脏数据：JSON 解析失败后按 XML 兜底
        assertEquals(listOf(DanmakuItem(1000, text = "x")), DanmakuParser.parse("""[garbage] <d p="1,1,25,16777215">x</d>"""))
    }

    // ---------------------------------------------------------------------------------------------
    // 编码与坏输入
    // ---------------------------------------------------------------------------------------------

    private val chineseXml = "<i>" + d("1,1,25,16777215", "这是简体中文弹幕，我们来测试一下") + d("2,1,25,16777215", "你好世界") + "</i>"

    @Test
    fun bytes_gbkWithDeclaration() {
        val xml = "<?xml version=\"1.0\" encoding=\"GBK\"?>$chineseXml"
        val items = DanmakuParser.parse(xml.toByteArray(Charset.forName("GBK")))
        assertEquals(listOf("这是简体中文弹幕，我们来测试一下", "你好世界"), items.map { it.text })
    }

    @Test
    fun bytes_gbkWithoutDeclaration_big5_utf16Bom_utf8Bom() {
        val expected = listOf("这是简体中文弹幕，我们来测试一下", "你好世界")
        assertEquals(expected, DanmakuParser.parse(chineseXml.toByteArray(Charset.forName("GBK"))).map { it.text })
        assertEquals(expected, DanmakuParser.parse(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + chineseXml.toByteArray(Charsets.UTF_16LE)).map { it.text })
        assertEquals(expected, DanmakuParser.parse(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + chineseXml.toByteArray()).map { it.text })

        val traditional = "<i>" + d("1,1,25,16777215", "這是繁體中文彈幕，我們來測試一下") + "</i>"
        assertEquals(listOf("這是繁體中文彈幕，我們來測試一下"), DanmakuParser.parse(traditional.toByteArray(Charset.forName("Big5"))).map { it.text })
    }

    @Test
    fun garbageInput_neverThrows() {
        val random = Random(42)
        repeat(50) {
            DanmakuParser.parse(random.nextBytes(random.nextInt(0, 4096)))
        }
        assertEquals(emptyList<DanmakuItem>(), DanmakuParser.parse(""))
        assertEquals(emptyList<DanmakuItem>(), DanmakuParser.parse("   \n﻿"))
        assertEquals(emptyList<DanmakuItem>(), DanmakuParser.parse(ByteArray(0)))
        assertEquals(emptyList<DanmakuItem>(), DanmakuParser.parse("<html><body>502 Bad Gateway</body></html>"))
        assertEquals(emptyList<DanmakuItem>(), DanmakuParser.parse("[".repeat(100_000)))
        assertEquals(emptyList<DanmakuItem>(), DanmakuParser.parse("<d p=\"1\">" + "&".repeat(200_000)))
    }

    // ---------------------------------------------------------------------------------------------
    // toXml
    // ---------------------------------------------------------------------------------------------

    @Test
    fun toXml_roundTripAndEscaping() {
        val items = DanmakuParser.parse(resource("bilibili.xml")) + DanmakuItem(70_001, MODE_TOP, 0x123456, 30, "a<b>&\"c'\u0001d")
        val xml = DanmakuParser.toXml(items)
        assertTrue(xml, xml.contains("<d p=\"70.001,5,30,1193046\">a&lt;b&gt;&amp;&quot;c&apos;d</d>"))
        assertTrue(xml, xml.contains("<d p=\"5.500,5,18,16711680\">顶部红色小字</d>"))
        val back = DanmakuParser.parseXml(xml, 0)
        assertEquals(XmlLevel.SAX, back.level) // 生成的是合法 XML
        assertEquals(items.map { if (it.timeMs == 70_001L) it.copy(text = "a<b>&\"c'd") else it }, DanmakuParser.parse(xml))
    }
}
