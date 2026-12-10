package com.github.mytv.box.spider

import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.tvbox.TvBoxException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.ByteString.Companion.decodeBase64
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.Collections

/** type 4（§4.6）：请求参数与 FongMi `SiteApi` 一致，返回与 type 3 同构。 */
class RemoteVodSourceTest {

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

    private fun site(ext: JsonPrimitive? = null, header: JsonObject? = null) =
        Site(key = "t4", name = "接口站", type = 4, api = server.url("/api/vod").toString(), ext = ext, header = header)

    private fun RecordedRequest.param(name: String): String? = url.queryParameter(name)

    @Test
    fun home_requestsFilterTrue() = runTest {
        route = { json("""{"class":[{"type_id":"1","type_name":"电影"}],"list":[{"vod_id":"a","vod_name":"甲"}]}""") }
        val home = RemoteVodSource(site(), client).home()
        assertEquals("电影", home.classes.single().typeName)
        assertEquals("甲", home.items.single().vodName)
        val r = requests.single()
        assertEquals("/api/vod", r.url.encodedPath)
        assertEquals("true", r.param("filter"))
        assertNull(r.param("extend"))
        assertEquals("okhttp/3.12.13", r.headers["User-Agent"])
    }

    @Test
    fun category_subTypeFilterBecomesTidAndLeavesExtend() = runTest {
        route = { json("""{"list":[]}""") }
        RemoteVodSource(site(), client).category("1", 1, mapOf("t" to "6", "area" to "大陆"))
        val r = requests.single()
        assertEquals("6", r.param("t"))
        assertEquals("""{"area":"大陆"}""", r.param("ext")!!.decodeBase64()!!.utf8())
    }

    @Test
    fun category_sendsBase64UrlFiltersAndPage() = runTest {
        route = { json("""{"page":2,"pagecount":9,"list":[{"vod_id":"1","vod_name":"x"}]}""") }
        val page = RemoteVodSource(site(), client).category("dy", 2, mapOf("area" to "大陆", "year" to "2024"))
        assertEquals(9, page.pageCount)
        val r = requests.single()
        assertEquals("detail", r.param("ac"))
        assertEquals("dy", r.param("t"))
        assertEquals("2", r.param("pg"))
        val ext = r.param("ext")!!
        assertTrue("应为 URL 安全 base64：$ext", ext.none { it == '+' || it == '/' })
        assertEquals("""{"area":"大陆","year":"2024"}""", ext.decodeBase64()!!.utf8())
    }

    @Test
    fun detailSearchPlay() = runTest {
        route = { req ->
            when {
                req.url.queryParameter("ids") != null -> json("""{"list":[{"vod_id":"9","vod_name":"九","vod_play_from":"a","vod_play_url":"1${'$'}http://v/1.m3u8"}]}""")
                req.url.queryParameter("wd") != null -> json("""{"list":[{"vod_id":"9","vod_name":"九"}],"pagecount":3}""")
                req.url.queryParameter("play") != null -> json("""{"parse":0,"url":"http://v/real.m3u8","header":{"Referer":"r"}}""")
                else -> json("{}")
            }
        }
        val source = RemoteVodSource(site(header = JsonObject(mapOf("X-Token" to JsonPrimitive("t")))), client)
        assertEquals("http://v/1.m3u8", source.detail("9")!!.lines.single().episodes.single().url)
        assertEquals("九", source.search("九", quick = true).single().vodName)
        assertEquals(3, source.search("九", false, 2).pageCount)
        val play = source.play("a", "http://v/1.m3u8", listOf("qq"))
        assertEquals("http://v/real.m3u8", play.url)
        assertEquals(mapOf("X-Token" to "t", "Referer" to "r"), play.headers)

        val (detail, search1, search2, playReq) = requests.toList()
        assertEquals("detail", detail.param("ac"))
        assertEquals("9", detail.param("ids"))
        assertEquals("九", search1.param("wd"))
        assertEquals("true", search1.param("quick"))
        assertEquals("", search1.param("extend"))
        assertNull(search1.param("pg"))
        assertEquals("2", search2.param("pg"))
        assertEquals("http://v/1.m3u8", playReq.param("play"))
        assertEquals("a", playReq.param("flag"))
        requests.forEach { assertEquals("t", it.headers["X-Token"]) }
    }

    @Test
    fun siteExtIsSentAsExtend() = runTest {
        RemoteVodSource(site(ext = JsonPrimitive("token=abc")), client).home()
        assertEquals("token=abc", requests.single().param("extend"))
        assertEquals("GET", requests.single().method)
    }

    @Test
    fun longExtSwitchesToPostForm() = runTest {
        val ext = "x".repeat(1001)
        RemoteVodSource(site(ext = JsonPrimitive(ext)), client).category("1", 1, emptyMap())
        val r = requests.single()
        assertEquals("POST", r.method)
        assertNull(r.param("extend"))
        val form = r.body!!.utf8()
        assertTrue(form.contains("extend=$ext"))
        assertTrue(form.contains("ac=detail"))
        assertTrue(form.contains("t=1"))
    }

    @Test
    fun playWithoutUrlFails() = runTest {
        route = { json("""{"parse":0,"url":"","msg":"无可用地址"}""") }
        try {
            RemoteVodSource(site(), client).play("a", "ep")
            fail("应当报错")
        } catch (e: TvBoxException) {
            assertTrue(e.message!!.contains("无可用地址"))
        }
    }

    @Test
    fun httpErrorIsTvBoxException() = runTest {
        route = { json("oops", 500) }
        try {
            RemoteVodSource(site(), client).home()
            fail("应当报错")
        } catch (e: TvBoxException) {
            assertTrue(e.message!!.contains("500"))
        }
    }

    @Test
    fun actionGetsTheActionUrl() = runTest {
        route = { json("""{"msg":"已收藏"}""") }
        val url = server.url("/act?id=1").toString()
        assertEquals("""{"msg":"已收藏"}""", RemoteVodSource(site(), client).action(url))
        assertEquals("/act", requests.single().url.encodedPath)
        assertNull(RemoteVodSource(site(), client).action("not a url"))
    }
}
