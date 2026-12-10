package com.github.mytv.box.tvbox

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CmsJsonSourceTest {

    private val homeJson = """
        {"code":1,"msg":"数据列表","page":1,"pagecount":10,"limit":"20","total":200,
         "list":[
           {"vod_id":1,"vod_name":"甲","type_id":1,"type_name":"电影","vod_remarks":"HD","vod_play_from":"m3u8"},
           {"vod_id":"2","vod_name":"乙","type_id":2,"type_name":"剧集","vod_remarks":"更新至5集"}
         ],
         "class":[{"type_id":1,"type_name":"电影"},{"type_id":"2","type_name":"剧集"},{"type_id":3,"type_name":"综艺"}]}
    """.trimIndent()

    private val picsJson = """
        {"code":1,"list":[
          {"vod_id":1,"vod_name":"甲","vod_pic":"https://img/1.jpg","vod_remarks":"HD"},
          {"vod_id":2,"vod_name":"乙","vod_pic":"/upload/2.jpg"}
        ]}
    """.trimIndent()

    private val detailJson = """
        {"code":1,"page":1,"pagecount":1,"list":[
          {"vod_id":"wrong","vod_name":"别的片","vod_play_from":"x","vod_play_url":"1${'$'}http://v/x.m3u8"},
          {"vod_id":42,"vod_name":"目标","vod_pic":"https://img/42.jpg","type_name":"动作片","vod_year":"2023",
           "vod_area":"内地","vod_remarks":"共2集","vod_actor":"张三,李四","vod_director":"王五",
           "vod_content":"<p>第一段 &amp; 第二段</p><script>bad()</script>",
           "vod_play_from":"m3u8${'$'}${'$'}${'$'}qq",
           "vod_play_url":"第01集${'$'}http://v/1.m3u8#第02集${'$'}http://v/2.m3u8#${'$'}${'$'}${'$'}正片${'$'}https://v.qq.com/x/cover/abc.html"}
        ]}
    """.trimIndent()

    private fun site(api: String, vararg extra: Pair<String, Any?>): Site {
        var s = Site(key = "cms", name = "测试站", type = 1, api = api)
        for ((k, v) in extra) {
            s = when (k) {
                "categories" -> s.copy(categories = @Suppress("UNCHECKED_CAST") (v as List<String>))
                "playUrl" -> s.copy(playUrl = v as String)
                "header" -> s.copy(header = v as JsonObject)
                "timeout" -> s.copy(timeout = v as Int)
                "filterable" -> s.copy(filterable = v as Int)
                else -> error("unknown $k")
            }
        }
        return s
    }

    @Test
    fun home_filtersCategoriesInConfigOrderAndFillsPictures() = runTest {
        RoutedServer { req ->
            when {
                req.url.queryParameter("ac") == null -> jsonResponse(homeJson)
                req.url.queryParameter("ac") == "detail" && req.url.queryParameter("ids") == "1,2" -> jsonResponse(picsJson)
                else -> notFound()
            }
        }.use { server ->
            val api = server.url("/api.php/provide/vod/")
            val source = CmsVodSource(site(api, "categories" to listOf("综艺", "电影", "不存在")), testClient())
            val home = source.home()
            assertEquals(listOf(VodClass("3", "综艺"), VodClass("1", "电影")), home.classes)
            assertEquals(
                listOf(
                    VodItem("1", "甲", "https://img/1.jpg", "HD", typeName = "电影"),
                    VodItem("2", "乙", server.url("/upload/2.jpg"), "更新至5集", typeName = "剧集"),
                ),
                home.items,
            )
            // 默认 UA
            assertEquals(DEFAULT_USER_AGENT, server.requests.first().headers["User-Agent"])
        }
    }

    @Test
    fun home_withoutCategoryFilterKeepsAllClasses() = runTest {
        RoutedServer { req -> if (req.url.queryParameter("ac") == null) jsonResponse(homeJson) else jsonResponse(picsJson) }.use { server ->
            val home = CmsVodSource(site(server.url("/api.php/provide/vod/")), testClient()).home()
            assertEquals(listOf("电影", "剧集", "综艺"), home.classes.map { it.typeName })
        }
    }

    @Test
    fun home_foldsChildTypesIntoCategoryFilter() = runTest {
        val subTypesJson = """
            {"code":1,"page":1,"pagecount":1,"list":[{"vod_id":11,"vod_name":"甲","vod_pic":"https://img/11.jpg"}],
             "class":[
               {"type_id":1,"type_pid":0,"type_name":"电影"},
               {"type_id":2,"type_pid":"0","type_name":"剧集"},
               {"type_id":6,"type_pid":1,"type_name":"动作片"},
               {"type_id":7,"type_pid":1,"type_name":"喜剧片"},
               {"type_id":8,"type_pid":"6","type_name":"港产动作"}
             ]}
        """.trimIndent()
        RoutedServer { jsonResponse(subTypesJson) }.use { server ->
            val home = CmsVodSource(site(server.url("/api.php/provide/vod/")), testClient()).home()
            assertEquals(listOf("电影", "剧集"), home.classes.map { it.typeName })
            assertEquals(
                listOf(
                    VodFilter(
                        key = "t", name = "分类", init = "1",
                        values = listOf(
                            VodFilterValue("全部", "1"),
                            VodFilterValue("动作片", "6"),
                            VodFilterValue("港产动作", "8"),
                            VodFilterValue("喜剧片", "7"),
                        ),
                    ),
                ),
                home.filters["1"],
            )
            assertNull(home.filters["2"])
        }
    }

    @Test
    fun home_mergesCmsFiltersAfterSubtypeFilter() = runTest {
        val json = """
            {"code":1,"list":[{"vod_id":11,"vod_name":"甲","vod_pic":"https://img/11.jpg"}],
             "class":[
               {"type_id":1,"type_name":"电影"},
               {"type_id":2,"type_name":"剧集"},
               {"type_id":6,"type_pid":1,"type_name":"动作片"}],
             "filters":{
               "1":[
                 {"key":"cate","name":"分类","value":[{"n":"全部","v":""},{"n":"热门","v":"热门"}]},
                 {"key":"year","name":"年份","init":"2025","value":[{"n":"2025","v":"2025"}]}
               ],
               "2":[{"key":"area","name":"地区","value":[{"n":"全部","v":""},{"n":"大陆","v":"大陆"}]}]
             }}
        """.trimIndent()
        RoutedServer { jsonResponse(json) }.use { server ->
            val home = CmsVodSource(site(server.url("/api.php/provide/vod/")), testClient()).home()
            assertEquals(listOf("电影", "剧集"), home.classes.map { it.typeName })
            assertEquals(listOf("t", "cate", "year"), home.filters.getValue("1").map { it.key })
            assertEquals(listOf("动作片" to "6"), home.filters.getValue("1").first().values.drop(1).map { it.name to it.value })
            assertEquals("2025", home.filters.getValue("1")[2].init)
            assertEquals(listOf("area"), home.filters.getValue("2").map { it.key })
        }
    }

    @Test
    fun home_acceptsCmsFiltersInsideDataWrapper() = runTest {
        val json = """
            {"code":1,"data":{
               "class":[{"type_id":1,"type_name":"电影"}],
               "list":[{"vod_id":11,"vod_name":"甲","vod_pic":"https://img/11.jpg"}],
               "filters":{"1":[{"key":"area","name":"地区","value":[{"n":"大陆","v":"大陆"}]}]}
             }}
        """.trimIndent()
        RoutedServer { jsonResponse(json) }.use { server ->
            val home = CmsVodSource(site(server.url("/api.php/provide/vod/")), testClient()).home()
            assertEquals(listOf("area"), home.filters.getValue("1").map { it.key })
            assertEquals("大陆", home.filters.getValue("1").single().values.single().value)
        }
    }

    @Test
    fun home_filterableZeroKeepsChildTypesAsTabs() = runTest {
        val subTypesJson = """
            {"code":1,"list":[{"vod_id":11,"vod_name":"甲","vod_pic":"https://img/11.jpg"}],
             "class":[{"type_id":1,"type_name":"电影"},{"type_id":6,"type_pid":1,"type_name":"动作片"}],
             "filters":{"1":[{"key":"year","name":"年份","value":[{"n":"2025","v":"2025"}]}]}}
        """.trimIndent()
        RoutedServer { jsonResponse(subTypesJson) }.use { server ->
            val home = CmsVodSource(site(server.url("/api.php/provide/vod/"), "filterable" to 0), testClient()).home()
            assertEquals(listOf("电影", "动作片"), home.classes.map { it.typeName })
            assertTrue(home.filters.isEmpty())
        }
    }

    @Test
    fun category_subTypeFilterOverridesT() = runTest {
        RoutedServer { req ->
            when {
                req.url.queryParameter("ac") == "detail" && req.url.queryParameter("t") == "6" ->
                    jsonResponse("""{"page":1,"pagecount":1,"list":[{"vod_id":21,"vod_name":"动作片条目"}]}""")
                req.url.queryParameter("ac") == "detail" -> jsonResponse("""{"page":1,"pagecount":1,"list":[]}""")
                else -> notFound()
            }
        }.use { server ->
            val page = CmsVodSource(site(server.url("/api.php/provide/vod/")), testClient())
                .category("1", 1, mapOf("t" to "6"))
            assertEquals(listOf("动作片条目"), page.items.map { it.vodName })
            assertEquals(listOf("6"), server.requests.single().url.queryParameterValues("t"))
        }
    }

    @Test
    fun category_usesAcDetailAndReadsStringPaging() = runTest {
        RoutedServer { req ->
            if (req.url.queryParameter("ac") == "detail" && req.url.queryParameter("t") == "2" && req.url.queryParameter("pg") == "3") {
                jsonResponse("""{"page":"3","pagecount":"7","list":[{"vod_id":9,"vod_name":"丙","vod_pic":"https://img/9.jpg","vod_remarks":"HD"}]}""")
            } else {
                notFound()
            }
        }.use { server ->
            val page = CmsVodSource(site(server.url("/api.php/provide/vod/")), testClient()).category("2", 3)
            assertEquals(VodPage(3, 7, listOf(VodItem("9", "丙", "https://img/9.jpg", "HD"))), page)
        }
    }

    @Test
    fun category_fallsBackToVideolist() = runTest {
        RoutedServer { req ->
            when (req.url.queryParameter("ac")) {
                "detail" -> jsonResponse("""{"page":1,"pagecount":0,"list":[]}""")
                "videolist" -> jsonResponse("""{"list":[{"vod_id":5,"vod_name":"丁"}]}""")
                else -> notFound()
            }
        }.use { server ->
            val page = CmsVodSource(site(server.url("/api.php/provide/vod/")), testClient()).category("1", 1)
            assertEquals(listOf("丁"), page.items.map { it.vodName })
            // 没给 pagecount：有数据就允许再翻一页
            assertEquals(2, page.pageCount)
            assertEquals(listOf("detail", "videolist"), server.requests.map { it.url.queryParameter("ac") })
        }
    }

    @Test
    fun detail_picksMatchingIdParsesLinesAndCleansHtml() = runTest {
        RoutedServer { req ->
            if (req.url.queryParameter("ac") == "detail" && req.url.queryParameter("ids") == "42") jsonResponse(detailJson) else notFound()
        }.use { server ->
            val detail = CmsVodSource(site(server.url("/api.php/provide/vod/")), testClient()).detail("42")!!
            assertEquals("42", detail.vodId)
            assertEquals("目标", detail.vodName)
            assertEquals("https://img/42.jpg", detail.vodPic)
            assertEquals("动作片", detail.typeName)
            assertEquals("2023", detail.vodYear)
            assertEquals("内地", detail.vodArea)
            assertEquals("共2集", detail.vodRemarks)
            assertEquals("张三,李四", detail.vodActor)
            assertEquals("王五", detail.vodDirector)
            assertEquals("第一段 & 第二段", detail.vodContent)
            assertEquals(
                listOf(
                    PlayLine("m3u8", listOf(Episode("第01集", "http://v/1.m3u8"), Episode("第02集", "http://v/2.m3u8"))),
                    PlayLine("qq", listOf(Episode("正片", "https://v.qq.com/x/cover/abc.html"))),
                ),
                detail.lines,
            )
        }
    }

    @Test
    fun detail_emptyListReturnsNull() = runTest {
        RoutedServer { jsonResponse("""{"code":1,"list":[]}""") }.use { server ->
            assertNull(CmsVodSource(site(server.url("/api.php/provide/vod/")), testClient()).detail("404"))
        }
    }

    @Test
    fun search_sendsAcDetailAndKeyword() = runTest {
        RoutedServer { req ->
            if (req.url.queryParameter("ac") == "detail" && req.url.queryParameter("wd") == "测试") {
                jsonResponse("""{"list":[{"vod_id":7,"vod_name":"<b>测试</b>片","vod_pic":"https://img/7.jpg","vod_remarks":"HD"}]}""")
            } else {
                notFound()
            }
        }.use { server ->
            val items = CmsVodSource(site(server.url("/api.php/provide/vod/")), testClient()).search("测试")
            assertEquals(listOf(VodItem("7", "测试片", "https://img/7.jpg", "HD")), items)
            assertEquals(1, server.requests.size)
        }
    }

    @Test
    fun apiWithExistingQueryKeepsItAndOverridesAc() = runTest {
        RoutedServer { jsonResponse("""{"list":[{"vod_id":1,"vod_name":"x","vod_pic":"https://p"}]}""") }.use { server ->
            CmsVodSource(site(server.url("/api.php/provide/vod/?ac=list&key=abc")), testClient()).search("k")
            val url = server.requests.single().url
            assertEquals("abc", url.queryParameter("key"))
            assertEquals(listOf("detail"), url.queryParameterValues("ac"))
        }
    }

    @Test
    fun play_mediaUrlIsDirectWebPageNeedsParse() = runTest {
        val source = CmsVodSource(site("http://127.0.0.1:1/api.php/provide/vod/"), testClient())
        assertEquals(PlayTarget("http://v/1.m3u8", flag = "m3u8"), source.play("m3u8", " http://v/1.m3u8 "))
        val page = source.play("qq", "https://v.qq.com/x/cover/abc.html")
        assertTrue(page.needsParse)
        assertEquals("qq", page.flag)
        assertEquals("https://v.qq.com/x/cover/abc.html", page.url)
    }

    @Test
    fun play_sitePlayUrlForcesParseAndIsCarried() = runTest {
        val source = CmsVodSource(site("http://127.0.0.1:1/api.php/provide/vod/", "playUrl" to "json:http://jx/?url="), testClient())
        val target = source.play("m3u8", "http://v/1.m3u8")
        assertTrue(target.needsParse)
        assertEquals("json:http://jx/?url=", target.playUrl)
        assertEquals("http://v/1.m3u8", target.url)
    }

    @Test
    fun play_parseHintFromDetailOverridesUrlSniffing() = runTest {
        RoutedServer {
            jsonResponse(
                """{"list":[{"vod_id":1,"vod_name":"a","parse":1,"vod_play_from":"hd","vod_play_url":"1${'$'}http://v/1.m3u8"}]}""",
            )
        }.use { server ->
            val source = CmsVodSource(site(server.url("/api.php/provide/vod/")), testClient())
            assertFalse(source.play("hd", "http://v/1.m3u8").needsParse)
            source.detail("1")
            assertTrue(source.play("hd", "http://v/1.m3u8").needsParse)
        }
    }

    @Test
    fun siteHeadersAreSentAndPassedToPlayer() = runTest {
        RoutedServer { jsonResponse("""{"list":[]}""") }.use { server ->
            val header = JsonObject(mapOf("User-Agent" to JsonPrimitive("Custom/1.0"), "Referer" to JsonPrimitive("http://r/")))
            val source = CmsVodSource(site(server.url("/api.php/provide/vod/"), "header" to header, "timeout" to 8), testClient())
            source.search("x")
            val request = server.requests.single()
            assertEquals("Custom/1.0", request.headers["User-Agent"])
            assertEquals("http://r/", request.headers["Referer"])
            assertEquals(mapOf("User-Agent" to "Custom/1.0", "Referer" to "http://r/"), source.play("f", "http://v/a.mp4").headers)
        }
    }

    @Test
    fun httpErrorBecomesTvBoxException() = runTest {
        RoutedServer { jsonResponse("oops", code = 500) }.use { server ->
            try {
                CmsVodSource(site(server.url("/api.php/provide/vod/")), testClient()).home()
                fail("expected TvBoxException")
            } catch (e: TvBoxException) {
                assertTrue(e.message!!, e.message!!.contains("HTTP 500"))
                assertTrue(e.message!!, e.message!!.contains("测试站"))
            }
        }
    }

    @Test
    fun garbageBodyBecomesTvBoxException() = runTest {
        RoutedServer { textResponse("<html><body>blocked</body>") }.use { server ->
            try {
                CmsVodSource(site(server.url("/api.php/provide/vod/")), testClient()).search("x")
                fail("expected TvBoxException")
            } catch (e: TvBoxException) {
                assertTrue(e.message!!, e.message!!.contains("无法解析"))
            }
        }
    }

    @Test
    fun connectionFailureBecomesTvBoxException() = runTest {
        val server = RoutedServer { jsonResponse("{}") }
        val api = server.url("/api.php/provide/vod/")
        server.close()
        try {
            CmsVodSource(site(api), testClient()).home()
            fail("expected TvBoxException")
        } catch (e: TvBoxException) {
            assertTrue(e.message!!, e.message!!.startsWith("「测试站」"))
        }
    }

    @Test
    fun vodSources_supportOnlyCmsTypes() {
        val client = testClient()
        assertTrue(VodSources.create(Site(key = "a", type = 1, api = "http://x/api.php"), client) is CmsVodSource)
        assertTrue(VodSources.isSupported(Site(key = "b", type = 0, api = "https://x/api.php/provide/vod/at/xml")))
        assertNull(VodSources.create(Site(key = "c", type = 3, api = "csp_AList"), client))
        assertNull(VodSources.create(Site(key = "d", type = 4, api = "http://x/api"), client))
        assertFalse(VodSources.isSupported(Site(key = "e", type = 1, api = "./js/a.js")))
    }
}
