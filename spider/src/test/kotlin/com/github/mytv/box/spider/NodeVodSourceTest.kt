package com.github.mytv.box.spider

import com.github.mytv.box.tvbox.SUB_TYPE_FILTER_KEY
import com.github.mytv.box.tvbox.Site
import com.google.gson.JsonParser
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections

/** CatVodOpen Node 源站点：`/spider/<key>/<type>/<method>` 的请求体与 type 3 同构响应解析。 */
class NodeVodSourceTest {

    private val requests: MutableList<RecordedRequest> = Collections.synchronizedList(mutableListOf())
    private var route: (RecordedRequest) -> MockResponse = { json("{}") }
    private lateinit var server: MockWebServer
    private val client = OkHttpClient()

    @Before
    fun setUp() {
        server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests += request
                    return route(request)
                }
            }
            start()
        }
    }

    @After
    fun tearDown() = server.close()

    private fun json(body: String, code: Int = 200) =
        MockResponse.Builder().code(code).setHeader("Content-Type", "application/json; charset=utf-8").body(body).build()

    private fun site(api: String = server.url("/spider/demo/3").toString()) =
        Site(key = "nodejs_demo", name = "Node 站", type = 3, api = api)

    private fun RecordedRequest.method(): String = url.encodedPath.substringAfterLast('/')

    private fun RecordedRequest.bodyJson() = JsonParser.parseString(body?.utf8()).getAsJsonObject()

    @Test
    fun home_returnsClassesAndItems() = runTest {
        route = {
            json("""{"class":[{"type_id":"1","type_name":"电影"}],"list":[{"vod_id":"a","vod_name":"甲"}]}""")
        }
        val home = NodeVodSource(site(), client).home()
        assertEquals("电影", home.classes.single().typeName)
        assertEquals("甲", home.items.single().vodName)
    }

    @Test
    fun init_isSentOnceBeforeOtherMethods() = runTest {
        route = { json("""{"list":[]}""") }
        val source = NodeVodSource(site(), client)
        source.home()
        source.search("x", false)
        val inits = requests.count { it.method() == "init" }
        assertEquals(1, inits)
        assertEquals("init", requests.first().method())
    }

    @Test
    fun category_sendsBothAliasesAndSubType() = runTest {
        route = { json("""{"page":2,"pagecount":5,"list":[{"vod_id":"b","vod_name":"乙"}]}""") }
        val page = NodeVodSource(site(), client)
            .category("1", 2, mapOf("area" to "大陆", SUB_TYPE_FILTER_KEY to "9"))
        assertEquals("乙", page.items.single().vodName)
        val body = requests.last { it.method() == "category" }.bodyJson()
        assertEquals("9", body["id"].getAsString())
        assertEquals(2, body["page"].getAsInt())
        assertEquals("大陆", body["filters"].getAsJsonObject()["area"].getAsString())
        assertEquals("大陆", body["extend"].getAsJsonObject()["area"].getAsString())
        assertFalse(body["extend"].getAsJsonObject().has(SUB_TYPE_FILTER_KEY))
    }

    @Test
    fun detail_sendsIdAndIds() = runTest {
        route = { json("""{"list":[{"vod_id":"42","vod_name":"详情","vod_play_url":"线路1${'$'}第1集${'$'}http://ep/1"}]}""") }
        val detail = NodeVodSource(site(), client).detail("42")!!
        assertEquals("详情", detail.vodName)
        val body = requests.last { it.method() == "detail" }.bodyJson()
        assertEquals("42", body["id"].getAsString())
        assertEquals("42", body["ids"].getAsJsonArray().single().getAsString())
    }

    @Test
    fun search_sendsKeywordAndPageAliases() = runTest {
        route = { json("""{"page":3,"pagecount":8,"list":[{"vod_id":"c","vod_name":"丙"}]}""") }
        val page = NodeVodSource(site(), client).search("hello", false, 3)
        assertEquals("丙", page.items.single().vodName)
        val body = requests.last { it.method() == "search" }.bodyJson()
        assertEquals("hello", body["wd"].getAsString())
        assertEquals("hello", body["key"].getAsString())
        assertEquals(3, body["page"].getAsInt())
        assertEquals(3, body["pg"].getAsInt())
    }

    @Test
    fun play_returnsDirectUrl() = runTest {
        route = { json("""{"parse":0,"url":"http://cdn/x.m3u8","header":{"Referer":"r"}}""") }
        val target = NodeVodSource(site(), client).play("线路1", "http://ep/1", listOf("vip"))
        assertEquals("http://cdn/x.m3u8", target.url)
        assertFalse(target.needsParse)
        assertEquals("r", target.headers["Referer"])
        val body = requests.last { it.method() == "play" }.bodyJson()
        assertEquals("http://ep/1", body["id"].getAsString())
        assertEquals("线路1", body["flag"].getAsString())
        assertEquals("vip", body["vipFlags"].getAsJsonArray().single().getAsString())
    }

    @Test
    fun httpErrorIsReported() = runTest {
        route = { json("""{"error":"boom"}""", 500) }
        try {
            NodeVodSource(site(), client).home()
            org.junit.Assert.fail()
        } catch (e: com.github.mytv.box.tvbox.TvBoxException) {
            assertTrue(e.message!!.contains("500"))
        }
    }

    @Test
    fun kindOf_detectsOnlyLoopbackSpiderApi() {
        assertEquals(SpiderKind.NODE, SpiderSpecs.kindOf(site("http://127.0.0.1:21000/spider/demo/3")))
        assertEquals(SpiderKind.NODE, SpiderSpecs.kindOf(site("http://localhost:21000/spider/demo/3")))
        // 远程的 /spider/ 地址不是本机 Node 源
        assertNull(SpiderSpecs.kindOf(site("http://example.com/spider/demo/3")))
        assertNull(SpiderSpecs.kindOf(site("127.0.0.1:21000/spider/demo/3")))
        assertNull(SpiderSpecs.kindOf(site("http://127.0.0.1:21000/other/demo/3")))
        assertFalse(SpiderSpecs.isNodeHttp("http://127.0.0.1/spider/demo/3"))
        // 类型 4 仍走远程接口
        assertEquals(SpiderKind.REMOTE, SpiderSpecs.kindOf(Site(key = "r", name = "r", type = 4, api = "http://127.0.0.1:21000/spider/x/3")))
    }
}
