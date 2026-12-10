package com.github.mytv.box.tvbox

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ParseResolverTest {

    private val page = "https://v.qq.com/x/cover/abc.html"

    private fun flagExt(vararg flags: String) = JsonObject(mapOf("flag" to JsonArray(flags.map(::JsonPrimitive))))

    @Test
    fun type1_readsUrlHeaderAndTopLevelUserAgent() = runTest {
        RoutedServer { req ->
            if (req.url.encodedPath == "/jx/" && req.url.queryParameter("url") == page) {
                jsonResponse("""{"code":200,"url":"http://cdn/a.m3u8","header":{"Referer":"http://r/"},"user-agent":"UA1"}""")
            } else {
                notFound()
            }
        }.use { server ->
            val parses = listOf(
                Parse(name = "嗅探", type = 0, url = "https://web/?url="),
                Parse(name = "J", type = 1, url = server.url("/jx/?url=")),
            )
            val target = PlayTarget(page, needsParse = true, flag = "qq")
            val result = ParseResolver(testClient()).resolve(target, parses)
            assertEquals(
                PlayTarget("http://cdn/a.m3u8", mapOf("Referer" to "http://r/", "User-Agent" to "UA1"), needsParse = false, flag = "qq"),
                result,
            )
        }
    }

    @Test
    fun failingParseFallsThroughToNext_dataWrapperAndStringHeaders() = runTest {
        RoutedServer { req ->
            when (req.url.encodedPath) {
                "/bad/" -> jsonResponse("""{"code":404,"msg":"解析失败"}""")
                "/down/" -> jsonResponse("oops", code = 502)
                "/good/" -> jsonResponse("""{"code":200,"data":{"url":"https://cdn/b.mp4","headers":"{\"Cookie\":\"c=1\"}"}}""")
                else -> notFound()
            }
        }.use { server ->
            val parses = listOf(
                Parse(name = "A", type = 1, url = server.url("/bad/?url=")),
                Parse(name = "B", type = 1, url = server.url("/down/?url=")),
                Parse(name = "C", type = 1, url = server.url("/good/?url=")),
            )
            val result = ParseResolver(testClient()).resolve(PlayTarget(page, needsParse = true, flag = "qq"), parses)!!
            assertEquals("https://cdn/b.mp4", result.url)
            assertEquals(mapOf("Cookie" to "c=1"), result.headers)
            assertEquals(listOf("/bad/", "/down/", "/good/"), server.requests.map { it.url.encodedPath })
        }
    }

    @Test
    fun extFlagRestrictsParsesToMatchingFlag() = runTest {
        RoutedServer { req ->
            when (req.url.encodedPath) {
                "/qq/" -> jsonResponse("""{"url":"http://cdn/qq.m3u8"}""")
                "/youku/" -> jsonResponse("""{"url":"http://cdn/youku.m3u8"}""")
                else -> notFound()
            }
        }.use { server ->
            val parses = listOf(
                Parse(name = "Q", type = 1, url = server.url("/qq/?url="), ext = flagExt("qq", "qiyi")),
                Parse(name = "Y", type = 1, url = server.url("/youku/?url="), ext = flagExt("YOUKU")),
            )
            val resolver = ParseResolver(testClient())
            val result = resolver.resolve(PlayTarget("https://v.youku.com/v_show/id_x.html", needsParse = true, flag = "youku"), parses)
            assertEquals("http://cdn/youku.m3u8", result!!.url)
            assertEquals(listOf("/youku/"), server.requests.map { it.url.encodedPath })
            // 没有任何解析声明该 flag 时退回全部 type 1
            val other = resolver.resolve(PlayTarget("https://www.mgtv.com/b/1.html", needsParse = true, flag = "mgtv"), parses)
            assertEquals("http://cdn/qq.m3u8", other!!.url)
        }
    }

    @Test
    fun sitePlayUrlJsonDirectiveIsUsedFirst() = runTest {
        RoutedServer { req ->
            if (req.url.encodedPath == "/site-jx/") jsonResponse("""{"url":"http://cdn/site.m3u8"}""") else notFound()
        }.use { server ->
            val target = PlayTarget("http://v/1.m3u8", needsParse = true, flag = "hd", playUrl = "json:" + server.url("/site-jx/?url="))
            val result = ParseResolver(testClient()).resolve(target, listOf(Parse(name = "X", type = 1, url = server.url("/other/?url="))))
            assertEquals("http://cdn/site.m3u8", result!!.url)
            assertEquals(listOf("/site-jx/"), server.requests.map { it.url.encodedPath })
        }
    }

    @Test
    fun parseDirectiveSelectsNamedParse() = runTest {
        RoutedServer { req ->
            if (req.url.encodedPath == "/named/") jsonResponse("""{"url":"http://cdn/named.m3u8"}""") else notFound()
        }.use { server ->
            val parses = listOf(
                Parse(name = "first", type = 1, url = server.url("/first/?url=")),
                Parse(name = "named", type = 1, url = server.url("/named/?url=")),
            )
            val target = PlayTarget(page, needsParse = true, flag = "qq", playUrl = "parse:named")
            assertEquals("http://cdn/named.m3u8", ParseResolver(testClient()).resolve(target, parses)!!.url)
        }
    }

    @Test
    fun nothingResolvable_returnsNull() = runTest {
        RoutedServer { jsonResponse("""{"code":0,"url":"$page","msg":"echo"}""") }.use { server ->
            val resolver = ParseResolver(testClient())
            val target = PlayTarget(page, needsParse = true, flag = "qq")
            // 只有 type 0
            assertNull(resolver.resolve(target, listOf(Parse(name = "W", type = 0, url = "https://web/?url="))))
            // type 1 原样回显输入地址 = 没解出来
            assertNull(resolver.resolve(target, listOf(Parse(name = "E", type = 1, url = server.url("/echo/?url=")))))
            // 普通 playUrl 前缀是网页嗅探
            assertNull(resolver.resolve(target.copy(playUrl = "https://jx.site/?url="), listOf(Parse(name = "E", type = 1, url = server.url("/echo/?url=")))))
        }
    }

    @Test
    fun directTargetIsReturnedUnchanged() = runTest {
        val target = PlayTarget("http://v/1.m3u8", flag = "hd")
        assertSame(target, ParseResolver(testClient()).resolve(target, emptyList()))
    }

    @Test
    fun sniffUrls_orderAndDirectives() {
        val resolver = ParseResolver(testClient())
        val parses = listOf(
            Parse(name = "W1", type = 0, url = "https://w1/?url="),
            Parse(name = "W2", type = 0, url = "https://w2/?url=", ext = flagExt("youku")),
            Parse(name = "J", type = 1, url = "https://j/?url="),
        )
        val target = PlayTarget(page, needsParse = true, flag = "qq")
        assertEquals(listOf("https://w1/?url=$page", page), resolver.sniffUrls(target, parses, vipFlags = listOf("qq")))
        assertEquals(listOf(page, "https://w1/?url=$page"), resolver.sniffUrls(target, parses))
        assertEquals(listOf("https://jx.site/?url=$page"), resolver.sniffUrls(target.copy(playUrl = "https://jx.site/?url="), parses))
        assertEquals(listOf("https://w2/?url=$page"), resolver.sniffUrls(target.copy(playUrl = "parse:W2"), parses))
        assertEquals(emptyList<String>(), resolver.sniffUrls(target.copy(needsParse = false), parses))
    }
}
