package com.github.mytv.box.spider

import com.github.mytv.box.tvbox.LocalEndpoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 规范 §4.3.5（返回 JSON 契约）与 §5.1 / §5.2（playerContent 字段、parse / jx 判定）的黄金样例。 */
class SpiderResultParserTest {

    private val home = """
        {"class":[{"type_id":"1","type_name":"电影"},{"type_id":2,"type_name":"剧集"},{"type_id":"pan","type_name":"网盘","type_flag":"1"}],
         "filters":{"1":[{"key":"area","name":"地区","init":"","value":[{"n":"全部","v":""},{"n":"大陆","v":"大陆"}]}],
                    "9":"[{\"key\":\"year\",\"name\":\"年份\",\"value\":[{\"n\":\"2024\",\"v\":\"2024\"}]}]"},
         "list":[{"vod_id":"a","vod_name":"首页推荐","vod_pic":"http://img/a.jpg","vod_remarks":"HD"}]}
    """.trimIndent()

    @Test
    fun home_parsesClassesFiltersAndList() {
        val h = SpiderResultParser.home(home, null)
        assertEquals(listOf("1", "2", "pan"), h.classes.map { it.typeId })
        assertTrue(h.classes[2].folder)
        assertFalse(h.classes[0].folder)
        val area = h.filters.getValue("1").single()
        assertEquals("area", area.key)
        assertEquals("", area.init)
        assertEquals(listOf("全部" to "", "大陆" to "大陆"), area.values.map { it.name to it.value })
        // 字符串化的 JSON 数组也接受
        assertEquals("year", h.filters.getValue("9").single().key)
        assertEquals("首页推荐", h.items.single().vodName)
    }

    @Test
    fun home_homeVideoOverridesListWhenNotEmpty() {
        val video = """{"list":[{"vod_id":"v1","vod_name":"最近更新"}]}"""
        assertEquals("最近更新", SpiderResultParser.home(home, video).items.single().vodName)
        assertEquals("首页推荐", SpiderResultParser.home(home, """{"list":[]}""").items.single().vodName)
        assertEquals("首页推荐", SpiderResultParser.home(home, "").items.single().vodName)
    }

    @Test
    fun home_categoriesFilterAndOrder() {
        val h = SpiderResultParser.home(home, null, listOf("剧集", "电影"))
        assertEquals(listOf("剧集", "电影"), h.classes.map { it.typeName })
        // 一个都对不上时保留全部
        assertEquals(3, SpiderResultParser.home(home, null, listOf("不存在")).classes.size)
    }

    @Test
    fun home_typePidFoldsChildrenIntoCategoryFilter() {
        val json = """
            {"class":[
               {"type_id":"1","type_name":"电影"},
               {"type_id":"2","type_name":"剧集"},
               {"type_id":"6","type_pid":1,"type_name":"动作片"},
               {"type_id":"7","type_pid":"1","type_name":"喜剧片"}],
             "filters":{"1":[{"key":"area","name":"地区","init":"","value":[{"n":"全部","v":""},{"n":"大陆","v":"大陆"}]}]},
             "list":[]}
        """.trimIndent()
        val h = SpiderResultParser.home(json, null)
        assertEquals(listOf("1", "2"), h.classes.map { it.typeId })
        val groups = h.filters.getValue("1")
        assertEquals("t", groups.first().key)
        assertEquals("分类", groups.first().name)
        assertEquals(listOf("全部" to "1", "动作片" to "6", "喜剧片" to "7"), groups.first().values.map { it.name to it.value })
        // 站点原有的筛选组接在「分类」后面
        assertEquals("area", groups[1].key)
    }

    @Test
    fun home_invalidJsonIsEmpty() {
        val h = SpiderResultParser.home("<html>502</html>", null)
        assertTrue(h.classes.isEmpty() && h.items.isEmpty())
    }

    @Test
    fun page_folderCardsStyleAndAction() {
        val json = """
            {"page":"2","pagecount":5,"limit":20,"total":100,"list":[
              {"vod_id":"/d/电影","vod_name":"电影","vod_tag":"folder","style":{"type":"list","ratio":9}},
              {"vod_id":"7","vod_name":"片","vod_pic":"p","vod_remarks":"更新","vod_year":2024,"action":"{\"actionId\":\"x\"}"},
              {"vod_name":"没有 id 的条目被丢弃"}
            ]}
        """.trimIndent()
        val page = SpiderResultParser.page(json, 1)
        assertEquals(2, page.page)
        assertEquals(5, page.pageCount)
        assertEquals(2, page.items.size)
        assertTrue(page.items[0].isFolder)
        assertEquals("list", page.items[0].style?.type)
        assertEquals(4f, page.items[0].style?.ratio) // 上限 4
        assertEquals("2024", page.items[1].vodYear)
        assertEquals("{\"actionId\":\"x\"}", page.items[1].action)
    }

    @Test
    fun page_missingPagecountAssumesNextPageWhenItemsPresent() {
        assertEquals(4, SpiderResultParser.page("""{"list":[{"vod_id":"1","vod_name":"a"}]}""", 3).pageCount)
        val empty = SpiderResultParser.page("""{"list":[]}""", 3)
        assertEquals(3, empty.page)
        assertEquals(3, empty.pageCount)
    }

    @Test
    fun detail_picksMatchingIdAndCleansHtml() {
        val json = """
            {"list":[
              {"vod_id":"other","vod_name":"别的"},
              {"vod_id":"42","vod_name":"目标","type_name":"剧情","vod_actor":"<a href='x'>张三</a>,李四",
               "vod_content":"<p>简介 &amp; 更多</p>","vod_play_from":"线路一${'$'}${'$'}${'$'}线路二",
               "vod_play_url":"第1集${'$'}http://v/1.m3u8#第2集${'$'}http://v/2.m3u8${'$'}${'$'}${'$'}正片${'$'}https://v.qq.com/x.html"}
            ]}
        """.trimIndent()
        val d = SpiderResultParser.detail(json, "42")!!
        assertEquals("目标", d.vodName)
        assertEquals("张三,李四", d.vodActor)
        assertEquals("简介 & 更多", d.vodContent)
        assertEquals(listOf("线路一", "线路二"), d.lines.map { it.flag })
        assertEquals("http://v/2.m3u8", d.lines[0].episodes[1].url)
        assertEquals("https://v.qq.com/x.html", d.lines[1].episodes.single().url)
        // id 对不上时取第一条（爬虫常把 id 规整成别的形态）
        assertEquals("other", SpiderResultParser.detail(json, "nope")!!.vodId)
        assertNull(SpiderResultParser.detail("""{"list":[]}""", "1"))
    }

    @Test
    fun posters_convertProxyUrlsForItemsAndDetails() {
        val json = """
            {"list":[{"vod_id":"1","vod_name":"代理海报","vod_pic":"proxy://do=image&url=https://img/1.jpg&cache=86400"}]}
        """.trimIndent()
        val expected = "${LocalEndpoint.proxyUrl()}?do=image&url=https://img/1.jpg&cache=86400"
        assertEquals(expected, SpiderResultParser.home(json, null).items.single().vodPic)
        assertEquals(expected, SpiderResultParser.page(json, 1).items.single().vodPic)
        assertEquals(expected, SpiderResultParser.search(json).single().vodPic)
        assertEquals(expected, SpiderResultParser.detail(json, "1")!!.vodPic)

        val direct = """{"list":[{"vod_id":"2","vod_name":"直链海报","vod_pic":"https://img/2.jpg"}]}"""
        assertEquals("https://img/2.jpg", SpiderResultParser.home(direct, null).items.single().vodPic)
        assertEquals("https://img/2.jpg", SpiderResultParser.detail(direct, "2")!!.vodPic)
    }

    // ---- §5.1 / §5.2 playerContent ----

    @Test
    fun play_directUrl() {
        val t = SpiderResultParser.play("""{"parse":0,"url":"http://v/a.m3u8","header":{"Referer":"http://site/"}}""", "线路", "ep")
        assertEquals("http://v/a.m3u8", t.url)
        assertFalse(t.needsParse)
        assertFalse(t.jx)
        assertEquals(mapOf("Referer" to "http://site/"), t.headers)
        assertTrue(t.qualities.isEmpty())
    }

    @Test
    fun play_parseAcceptsNumberAndString() {
        assertTrue(SpiderResultParser.play("""{"parse":1,"url":"https://v.qq.com/x.html"}""", "qq", "ep").needsParse)
        assertTrue(SpiderResultParser.play("""{"parse":"1","url":"https://v.qq.com/x.html"}""", "qq", "ep").needsParse)
        assertFalse(SpiderResultParser.play("""{"parse":"0","url":"http://v/a.mp4"}""", "qq", "ep").needsParse)
    }

    @Test
    fun play_jxForcesParseAndVipFlags() {
        val jx = SpiderResultParser.play("""{"jx":1,"url":"https://v.qq.com/x.html"}""", "qq", "ep")
        assertTrue(jx.jx)
        assertTrue(jx.needsParse)
        // playUrl 为空且 flag 在 flags 白名单 → 走 VIP 解析
        val vip = SpiderResultParser.play("""{"parse":1,"url":"https://v.qq.com/x.html"}""", "qq", "ep", listOf("qq", "iqiyi"))
        assertTrue(vip.jx)
        // 爬虫给了 playUrl 就不再按白名单
        val prefixed = SpiderResultParser.play("""{"parse":1,"playUrl":"https://jx.example/?url=","url":"https://v.qq.com/x.html"}""", "qq", "ep", listOf("qq"))
        assertFalse(prefixed.jx)
        assertEquals("https://jx.example/?url=", prefixed.playUrl)
        // 爬虫没给就用站点的
        assertEquals("json:http://jx/", SpiderResultParser.play("""{"parse":1,"url":"u"}""", "qq", "ep", sitePlayUrl = "json:http://jx/").playUrl)
    }

    @Test
    fun play_emptyUrlWithParseFallsBackToEpisode() {
        val sniff = SpiderResultParser.play("""{"parse":1,"url":""}""", "qq", "https://v.qq.com/ep.html")
        assertEquals("https://v.qq.com/ep.html", sniff.url)
        // parse=0 + 空 url：不嗅探，由调用方报错，并带上 msg
        val none = SpiderResultParser.play("""{"parse":0,"url":"","msg":"需要登录"}""", "qq", "https://v.qq.com/ep.html")
        assertEquals("", none.url)
        assertFalse(none.needsParse)
        assertEquals("需要登录", none.message)
    }

    @Test
    fun play_multiQualityArray() {
        val t = SpiderResultParser.play("""{"parse":0,"url":["4K","http://v/4k.m3u8","1080P","http://v/1080.m3u8"]}""", "f", "ep")
        assertEquals("http://v/4k.m3u8", t.url)
        assertEquals(listOf("4K", "1080P"), t.qualities.map { it.name })
    }

    @Test
    fun play_multiQualityObjectWithPosition() {
        val json = """{"url":{"values":[{"n":"标清","v":"http://v/sd.m3u8"},{"n":"高清","v":"http://v/hd.m3u8"}],"position":1}}"""
        val t = SpiderResultParser.play(json, "f", "ep")
        assertEquals("http://v/hd.m3u8", t.url)
        assertEquals(2, t.qualities.size)
        // 字符串化的对象也认
        val str = SpiderResultParser.play("""{"url":"{\"values\":[{\"n\":\"a\",\"v\":\"http://v/a\"}]}"}""", "f", "ep")
        assertEquals("http://v/a", str.url)
        assertTrue(str.qualities.isEmpty()) // 只有一个画质时不展示切换
    }

    @Test
    fun play_headerAsStringAndMergedOverSiteHeaders() {
        val t = SpiderResultParser.play(
            """{"url":"http://v/a.mp4","header":"{\"User-Agent\":\"okhttp\",\"Referer\":\"r\"}"}""", "f", "ep",
            siteHeaders = mapOf("User-Agent" to "site-ua", "Cookie" to "c=1"),
        )
        assertEquals(mapOf("User-Agent" to "okhttp", "Cookie" to "c=1", "Referer" to "r"), t.headers)
        assertEquals(mapOf("X" to "1"), SpiderResultParser.play("""{"url":"u","headers":{"X":1}}""", "f", "ep").headers)
    }

    @Test
    fun play_subsDanmakuDrmSkipsPosition() {
        val json = """
            {"parse":0,"url":"http://v/a.mpd","format":"application/dash+xml","position":90000,"click":"document.click()",
             "subs":[{"url":"http://s/zh.srt","name":"中文","lang":"zh","flag":1},
                     {"url":"http://s/en.vtt?x=1","name":"EN"},
                     {"url":"http://s/x.sub","name":"X","format":"text/x-custom"},
                     {"name":"无地址被丢弃"}],
             "danmaku":[{"name":"弹幕","url":"http://d/1.xml"}],
             "drm":{"type":"Widevine","key":"https://lic/","forceKey":true,"header":{"Auth":"t"}},
             "skips":[{"type":"opening","start":0,"end":90000},{"type":"ending","start":2400000}]}
        """.trimIndent()
        val t = SpiderResultParser.play(json, "f", "ep")
        assertEquals(listOf("application/x-subrip", "text/vtt", "text/x-custom"), t.subtitles.map { it.mimeType })
        assertEquals(1, t.subtitles[0].flag)
        assertEquals("zh", t.subtitles[0].lang)
        assertEquals("http://d/1.xml", t.danmaku)
        assertEquals("widevine", t.drm?.type)
        assertTrue(t.drm!!.forceKey)
        assertEquals(mapOf("Auth" to "t"), t.drm!!.headers)
        assertEquals(2, t.skips.size)
        assertNull(t.skips[1].endMs)
        assertEquals(90000L, t.positionMs)
        assertEquals("application/dash+xml", t.format)
        assertEquals("document.click()", t.click)
    }

    @Test
    fun play_danmakuStringAndObject() {
        assertEquals("http://d/a.xml", SpiderResultParser.play("""{"url":"u","danmaku":"http://d/a.xml"}""", "f", "ep").danmaku)
        assertEquals("http://d/b.xml", SpiderResultParser.play("""{"url":"u","danmaku":{"url":"http://d/b.xml"}}""", "f", "ep").danmaku)
    }

    @Test
    fun play_flagOverride() {
        assertEquals("新线路", SpiderResultParser.play("""{"url":"u","flag":"新线路"}""", "旧", "ep").flag)
        assertEquals("旧", SpiderResultParser.play("""{"url":"u"}""", "旧", "ep").flag)
    }

    @Test
    fun proxyUrls() {
        val base = LocalEndpoint.proxyUrl()
        assertEquals("$base?do=js&url=x", SpiderResultParser.proxyUrl("proxy://do=js&url=x"))
        assertEquals(
            "http://127.0.0.1:${LocalEndpoint.port}/proxy?do=py",
            SpiderResultParser.proxyUrl("http://127.0.0.1:UndCover/proxy?do=py"),
        )
        val t = SpiderResultParser.play("""{"url":"proxy://do=jar&siteKey=k","subs":[{"url":"proxy://do=sub"}]}""", "f", "ep")
        assertEquals("$base?do=jar&siteKey=k", t.url)
        assertEquals("$base?do=sub", t.subtitles.single().url)
    }

    @Test
    fun action_returnsJsonOrNull() {
        assertEquals("""{"msg":"ok"}""", SpiderResultParser.action("""{"msg":"ok"}"""))
        assertNull(SpiderResultParser.action(""))
        assertNull(SpiderResultParser.action("not json"))
    }

    @Test
    fun parse_lenientAndBom() {
        assertTrue(SpiderResultParser.parse("﻿{a:'x', 'b':1}") != null)
        assertNull(SpiderResultParser.parse("null"))
        assertNull(SpiderResultParser.parse(null))
    }

    @Test
    fun mimeOf() {
        assertEquals("text/x-ssa", SpiderResultParser.mimeOf("http://s/a.ASS"))
        assertEquals("application/ttml+xml", SpiderResultParser.mimeOf("http://s/a.xml#t"))
        assertNull(SpiderResultParser.mimeOf("http://s/a"))
    }
}
