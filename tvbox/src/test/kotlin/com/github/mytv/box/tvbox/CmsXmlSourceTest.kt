package com.github.mytv.box.tvbox

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.charset.Charset

class CmsXmlSourceTest {

    /** 规范 §4.2.2 的示例（详情形态）。 */
    private val detailXml = """
        <?xml version="1.0" encoding="utf-8"?>
        <rss version="5.1">
          <list page="1" pagecount="12" pagesize="20" recordcount="235">
            <video>
              <last>2024-01-01 12:00:00</last>
              <id>12345</id>
              <tid>1</tid>
              <name><![CDATA[影片名称]]></name>
              <type>动作片</type>
              <pic>https://img.example.com/cover.jpg</pic>
              <lang>国语</lang>
              <area>内地</area>
              <year>2023</year>
              <state>正片</state>
              <note><![CDATA[共40集]]></note>
              <actor><![CDATA[张三,李四]]></actor>
              <director><![CDATA[王五]]></director>
              <dl>
                <dd flag="zuidam3u8"><![CDATA[第01集${'$'}http://v.example.com/1/index.m3u8#第02集${'$'}http://v.example.com/2/index.m3u8]]></dd>
                <dd flag="zuidaall"><![CDATA[第01集${'$'}http://v.example.com/1.mp4#第02集${'$'}http://v.example.com/2.mp4]]></dd>
              </dl>
              <des><![CDATA[<p>中文简介</p>]]></des>
            </video>
          </list>
          <class>
            <ty id="1">动作片</ty>
            <ty id="2">喜剧片</ty>
          </class>
        </rss>
    """.trimIndent()

    /** maccms `ac=list` 形态：没有封面。 */
    private val listXml = """
        <?xml version="1.0" encoding="utf-8"?>
        <rss version="5.1">
          <list page="1" pagecount="3" pagesize="20" recordcount="50">
            <video><last>2024-01-01</last><id>12345</id><tid>1</tid><name><![CDATA[影片名称]]></name><type>动作片</type><dt>zuidam3u8</dt><note><![CDATA[共40集]]></note></video>
          </list>
          <class><ty id="1">动作片</ty><ty id="2">喜剧片</ty></class>
        </rss>
    """.trimIndent()

    private fun site(api: String) = Site(key = "xml", name = "XML站", type = 0, api = api)

    @Test
    fun home_parsesClassesAndFillsPicturesViaVideolist() = runTest {
        RoutedServer { req ->
            when (req.url.queryParameter("ac")) {
                null -> xmlResponse(listXml)
                "videolist" -> if (req.url.queryParameter("ids") == "12345") xmlResponse(detailXml) else notFound()
                else -> notFound()
            }
        }.use { server ->
            val home = CmsVodSource(site(server.url("/api.php/provide/vod/at/xml/")), testClient()).home()
            assertEquals(listOf(VodClass("1", "动作片"), VodClass("2", "喜剧片")), home.classes)
            assertEquals(listOf(VodItem("12345", "影片名称", "https://img.example.com/cover.jpg", "共40集", typeName = "动作片")), home.items)
        }
    }

    @Test
    fun home_xmlPidFoldsChildTypesIntoCategoryFilter() = runTest {
        val pidXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <rss><list page="1" pagecount="1"><video><id>1</id><name>甲</name><pic>http://p/1.jpg</pic></video></list>
            <class><ty id="1">电影</ty><ty id="6" pid="1">动作片</ty></class></rss>
        """.trimIndent()
        RoutedServer { xmlResponse(pidXml) }.use { server ->
            val home = CmsVodSource(site(server.url("/api.php/provide/vod/at/xml/")), testClient()).home()
            assertEquals(listOf("电影"), home.classes.map { it.typeName })
            assertEquals(
                listOf(VodFilterValue("全部", "1"), VodFilterValue("动作片", "6")),
                home.filters["1"]?.single()?.values,
            )
        }
    }

    @Test
    fun detail_goldenVector_linesFromDdFlag() = runTest {
        RoutedServer { req ->
            if (req.url.queryParameter("ac") == "videolist" && req.url.queryParameter("ids") == "12345") xmlResponse(detailXml) else notFound()
        }.use { server ->
            val detail = CmsVodSource(site(server.url("/api.php/provide/vod/at/xml/")), testClient()).detail("12345")!!
            assertEquals(
                VodDetail(
                    vodId = "12345", vodName = "影片名称", vodPic = "https://img.example.com/cover.jpg", typeName = "动作片",
                    vodYear = "2023", vodArea = "内地", vodRemarks = "共40集", vodActor = "张三,李四", vodDirector = "王五",
                    vodContent = "中文简介",
                    lines = listOf(
                        PlayLine(
                            "zuidam3u8",
                            listOf(
                                Episode("第01集", "http://v.example.com/1/index.m3u8"),
                                Episode("第02集", "http://v.example.com/2/index.m3u8"),
                            ),
                        ),
                        PlayLine(
                            "zuidaall",
                            listOf(Episode("第01集", "http://v.example.com/1.mp4"), Episode("第02集", "http://v.example.com/2.mp4")),
                        ),
                    ),
                ),
                detail,
            )
        }
    }

    @Test
    fun category_readsPagingAttributes() = runTest {
        RoutedServer { req ->
            if (req.url.queryParameter("ac") == "videolist" && req.url.queryParameter("t") == "1" && req.url.queryParameter("pg") == "1") {
                xmlResponse(detailXml)
            } else {
                notFound()
            }
        }.use { server ->
            val page = CmsVodSource(site(server.url("/xml")), testClient()).category("1", 1)
            assertEquals(1, page.page)
            assertEquals(12, page.pageCount)
            assertEquals(listOf("12345"), page.items.map { it.vodId })
        }
    }

    @Test
    fun search_type0SendsOnlyWd() = runTest {
        RoutedServer { xmlResponse(detailXml) }.use { server ->
            val items = CmsVodSource(site(server.url("/xml")), testClient()).search("影片")
            assertEquals(listOf("影片名称"), items.map { it.vodName })
            val url = server.requests.single().url
            assertEquals("影片", url.queryParameter("wd"))
            assertNull(url.queryParameter("ac"))
        }
    }

    @Test
    fun brokenXml_bareAmpersandAndHtmlEntitiesAreRepaired() = runTest {
        val broken = """
            Notice: Undefined index in /www/api.php on line 3<br />
            <?xml version="1.0" encoding="utf-8"?>
            <rss><list page="2" pagecount="9">
              <video><id>1</id><name>A&B&nbsp;版</name><pic>http://img/a.jpg?w=1&h=2</pic><note>HD</note>
                <dl><dd flag="hd"><![CDATA[正片${'$'}http://v/a.m3u8?a=1&b=2]]></dd></dl></video>
            </list></rss>
        """.trimIndent()
        RoutedServer { xmlResponse(broken) }.use { server ->
            val source = CmsVodSource(site(server.url("/xml")), testClient())
            val page = source.category("1", 2)
            assertEquals(VodPage(2, 9, listOf(VodItem("1", "A&B 版", "http://img/a.jpg?w=1&h=2", "HD"))), page)
            // CDATA 里的 & 原样保留
            assertEquals("http://v/a.m3u8?a=1&b=2", source.detail("1")!!.lines.single().episodes.single().url)
        }
    }

    @Test
    fun gbkEncodedXmlIsDecodedByDeclaration() = runTest {
        val gbk = Charset.forName("GBK")
        val xml = """<?xml version="1.0" encoding="GBK"?><rss><list page="1" pagecount="1"><video><id>8</id><name>国产剧</name><pic>http://p/8.jpg</pic></video></list></rss>"""
        RoutedServer { xmlResponse(xml, gbk) }.use { server ->
            val items = CmsVodSource(site(server.url("/xml")), testClient()).search("国产")
            assertEquals(listOf("国产剧"), items.map { it.vodName })
        }
    }

    @Test
    fun type1SiteReturningXmlIsSniffedByContent() = runTest {
        RoutedServer { xmlResponse(detailXml) }.use { server ->
            val source = CmsVodSource(Site(key = "j", name = "J", type = 1, api = server.url("/api")), testClient())
            assertEquals("影片名称", source.detail("12345")!!.vodName)
        }
    }
}
