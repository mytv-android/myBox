package com.github.mytv.box.tvbox

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import java.util.concurrent.TimeUnit

/** 规范 §5.6 的完整解析流程：plan / execute / resolveAll、type 0~4、cat_ext、webParse。 */
class ParseFlowTest {

    private val page = "https://v.qq.com/x/cover/abc.html"
    private val target = PlayTarget(page, needsParse = true, flag = "qq")

    private fun flagExt(vararg flags: String) = JsonObject(mapOf("flag" to JsonArray(flags.map(::JsonPrimitive))))

    @Test
    fun golden_webParse() {
        // 规范 §9.4：webParse("https://x.com/v/1","mgtv")
        assertEquals("proxy://go=SuperParse&flag=mgtv&url=aHR0cHM6Ly94LmNvbS92LzE=", ParseResolver.webParse("https://x.com/v/1", "mgtv"))
        assertEquals("proxy://go=SuperParse&flag=&url=aHR0cHM6Ly94LmNvbS92LzE=", ParseResolver.webParse("https://x.com/v/1", null))
        assertEquals("https://x.com/v/1" to "mgtv", ParseResolver.decodeWebParse("proxy://go=SuperParse&flag=mgtv&url=aHR0cHM6Ly94LmNvbS92LzE="))
        assertEquals(
            "https://x.com/v/1" to "qq",
            ParseResolver.decodeWebParse("http://127.0.0.1:9978/proxy?go=SuperParse&flag=qq&url=aHR0cHM6Ly94LmNvbS92LzE%3D"),
        )
        assertNull(ParseResolver.decodeWebParse("proxy://do=live&ext=x"))
        assertNull(ParseResolver.decodeWebParse("https://x.com/"))
    }

    @Test
    fun withGod_insertedOnceAtFront() {
        val parses = listOf(Parse(name = "A", type = 1, url = "http://a/?url="))
        assertEquals(listOf("自动", "A"), ParseResolver.withGod(parses).map { it.name })
        assertEquals(4, ParseResolver.withGod(parses)[0].type)
        assertEquals(emptyList<Parse>(), ParseResolver.withGod(emptyList()))
        val already = ParseResolver.withGod(parses)
        assertEquals(already, ParseResolver.withGod(already))
    }

    @Test
    fun extUrl_catExtInsertedAfterQuestionMarkAndProxyRewritten() {
        val ext = JsonObject(mapOf("flag" to JsonArray(listOf(JsonPrimitive("qq"))), "other" to JsonPrimitive(1)))
        val url = ParseResolver.extUrl(Parse(name = "J", type = 1, url = "http://jx/api/?url=", ext = ext))
        val encoded = Base64.getUrlEncoder().encodeToString("""{"flag":["qq"]}""".toByteArray())
        assertEquals("http://jx/api/?cat_ext=$encoded&url=", url)
        // 没有 `?`、没有 ext、ext 里没有 flag/header 时原样
        assertEquals("http://jx/api/", ParseResolver.extUrl(Parse(url = "http://jx/api/", ext = ext)))
        assertEquals("http://jx/?url=", ParseResolver.extUrl(Parse(url = "http://jx/?url=")))
        assertEquals("http://jx/?url=", ParseResolver.extUrl(Parse(url = "http://jx/?url=", ext = JsonObject(mapOf("x" to JsonPrimitive(1))))))
        // proxy:// → 本地代理
        assertEquals(LocalEndpoint.proxyUrl() + "?do=jx&url=", ParseResolver.extUrl(Parse(url = "proxy://do=jx&url=")))
    }

    @Test
    fun plan_ordersStepsByTypeAndVipFlag() {
        val parses = listOf(
            Parse(name = "W1", type = 0, url = "https://w1/?url="),
            Parse(name = "J1", type = 1, url = "http://j1/?url=", ext = flagExt("qq")),
            Parse(name = "J2", type = 1, url = "http://j2/?url=", ext = flagExt("youku")),
            Parse(name = "并发", type = 2, url = "Parallel"),
            Parse(name = "聚合", type = 3, url = "Demo", ext = flagExt("mgtv")),
            Parse(name = "自动", type = 4),
        )
        val resolver = ParseResolver(testClient())
        assertEquals(listOf("J1", "并发", "原始页面", "W1"), resolver.plan(target, parses).map { it.name })
        assertEquals(listOf("J1", "并发", "W1", "原始页面"), resolver.plan(target, parses, vipFlags = listOf("QQ")).map { it.name })
        assertEquals(listOf("json"), resolver.plan(target.copy(playUrl = "json:http://site/?url="), parses).map { it.name })
        assertEquals(listOf("W1"), resolver.plan(target.copy(playUrl = "parse:W1"), parses).map { it.name })
        assertEquals(listOf("原始页面"), resolver.plan(target.copy(playUrl = "parse:不存在"), parses).map { it.name })
        assertEquals(listOf("站点解析"), resolver.plan(target.copy(playUrl = "https://site/?url="), parses).map { it.name })
        assertTrue(resolver.plan(target.copy(needsParse = false), parses).isEmpty())
    }

    @Test
    fun execute_type0And1WithCatExtAndHeaders() = runTest {
        RoutedServer { req ->
            if (req.url.encodedPath == "/jx/" && req.url.queryParameter("url") == page && req.url.queryParameter("cat_ext") != null &&
                req.headers["X-P"] == "1"
            ) {
                jsonResponse("""{"data":{"url":"http://cdn/a.m3u8","header":{"Referer":"http://r/"}}}""")
            } else {
                notFound()
            }
        }.use { server ->
            val json = Parse(name = "J", type = 1, url = server.url("/jx/?url="), ext = JsonObject(mapOf("flag" to JsonArray(listOf(JsonPrimitive("qq"))), "header" to JsonObject(mapOf("X-P" to JsonPrimitive("1"))))))
            val resolver = ParseResolver(testClient())
            val resolved = resolver.execute(json, target) as ParseOutcome.Resolved
            assertEquals("http://cdn/a.m3u8", resolved.target.url)
            assertEquals(mapOf("Referer" to "http://r/"), resolved.target.headers)
            assertEquals("J", resolved.parse?.name)

            val web = Parse(name = "W", type = 0, url = "https://web/?url=", header = JsonObject(mapOf("User-Agent" to JsonPrimitive("W-UA"))), click = "js();")
            val sniff = resolver.execute(web, target) as ParseOutcome.Sniff
            assertEquals(listOf(SniffPage("https://web/?url=$page", mapOf("User-Agent" to "W-UA"), "js();", "W")), sniff.pages)
            val original = resolver.execute(ParseResolver.ORIGINAL_PAGE, target.copy(headers = mapOf("A" to "b"))) as ParseOutcome.Sniff
            assertEquals(page, original.pages.single().url)
            assertEquals(mapOf("A" to "b"), original.pages.single().headers)

            val failed = resolver.execute(Parse(name = "坏", type = 1, url = server.url("/bad/?url=")), target)
            assertTrue(failed is ParseOutcome.Failed)
            assertTrue(resolver.execute(Parse(name = "?", type = 9), target) is ParseOutcome.Failed)
        }
    }

    private class FakeExtension : ParseExtension {
        var jsonCall: Triple<String, Map<String, String>, String>? = null
        var mixCall: List<Any>? = null
        override suspend fun jsonExt(key: String, jxs: Map<String, String>, url: String): String? {
            jsonCall = Triple(key, jxs, url)
            return """{"url":"http://cdn/json-ext.m3u8","header":"{\"User-Agent\":\"EXT\"}"}"""
        }

        override suspend fun mixExt(key: String, jxs: Map<String, Map<String, String>>, name: String, flag: String, url: String): String? {
            mixCall = listOf(key, jxs, name, flag, url)
            return """{"url":"https://page/needs-sniff","parse":1,"header":{"Referer":"https://p/"}}"""
        }
    }

    @Test
    fun execute_type2And3ThroughExtension() = runTest {
        val parses = listOf(
            Parse(name = "J1", type = 1, url = "http://j1/?url=", ext = flagExt("qq")),
            Parse(name = "W1", type = 0, url = "https://w1/?url="),
            Parse(name = "并发", type = 2, url = "Parallel"),
            Parse(name = "聚合", type = 3, url = "Demo"),
        )
        val ext = FakeExtension()
        val resolver = ParseResolver(testClient(), ext)
        val json = resolver.execute(parses[2], target, parses) as ParseOutcome.Resolved
        assertEquals("http://cdn/json-ext.m3u8", json.target.url)
        assertEquals(mapOf("User-Agent" to "EXT"), json.target.headers)
        val (key, jxs, url) = ext.jsonCall!!
        assertEquals("Parallel", key)
        assertEquals(listOf("J1"), jxs.keys.toList())
        assertTrue(jxs["J1"]!!.startsWith("http://j1/?cat_ext="))
        assertEquals(page, url)

        val mix = resolver.execute(parses[3], target, parses) as ParseOutcome.Sniff
        assertEquals(SniffPage("https://page/needs-sniff", mapOf("Referer" to "https://p/"), null, "聚合"), mix.pages.single())
        val call = ext.mixCall!!
        assertEquals("Demo", call[0])
        @Suppress("UNCHECKED_CAST")
        val mixJxs = call[1] as Map<String, Map<String, String>>
        assertEquals(listOf("J1", "W1"), mixJxs.keys.toList())
        assertEquals(mapOf("type" to "0", "ext" to "{}", "url" to "https://w1/?url="), mixJxs["W1"])
        assertEquals(listOf("聚合", "qq", page), call.subList(2, 5))

        // 没有扩展时 type 2/3 直接失败
        assertTrue(ParseResolver(testClient()).execute(parses[2], target, parses) is ParseOutcome.Failed)
    }

    @Test
    fun god_firstSuccessfulJsonWinsElseConcurrentWebSniff() = runTest {
        RoutedServer { req ->
            when (req.url.encodedPath) {
                "/slow/" -> MockResponse.Builder().code(200).body("""{"url":"http://cdn/slow.m3u8"}""").headersDelay(2, TimeUnit.SECONDS).build()
                "/fast/" -> jsonResponse("""{"url":"http://cdn/fast.m3u8"}""")
                else -> notFound()
            }
        }.use { server ->
            val parses = listOf(
                Parse(name = "W1", type = 0, url = "https://w1/?url="),
                Parse(name = "慢", type = 1, url = server.url("/slow/?url=")),
                Parse(name = "快", type = 1, url = server.url("/fast/?url=")),
                Parse(name = "坏", type = 1, url = server.url("/bad/?url=")),
            )
            val resolver = ParseResolver(testClient())
            val god = resolver.execute(ParseResolver.GOD, target, parses) as ParseOutcome.Resolved
            assertEquals("http://cdn/fast.m3u8", god.target.url)
            assertEquals("快", god.parse?.name)

            val onlyBad = listOf(parses[0], parses[3], Parse(name = "W2", type = 0, url = "https://w2/?url="))
            val sniff = resolver.execute(ParseResolver.GOD, target, onlyBad) as ParseOutcome.Sniff
            assertTrue(sniff.concurrent)
            assertEquals(listOf("https://w1/?url=$page", "https://w2/?url=$page"), sniff.pages.map { it.url })
            assertTrue(resolver.execute(ParseResolver.GOD, target, listOf(parses[3])) is ParseOutcome.Failed)
        }
    }

    @Test
    fun resolveAll_returnsFirstResolvedOrMergedSniffPages() = runTest {
        RoutedServer { req ->
            if (req.url.encodedPath == "/good/") jsonResponse("""{"url":"http://cdn/good.m3u8"}""") else notFound()
        }.use { server ->
            val resolver = ParseResolver(testClient())
            val steps = ArrayList<String>()
            val parses = listOf(
                Parse(name = "坏", type = 1, url = server.url("/bad/?url=")),
                Parse(name = "好", type = 1, url = server.url("/good/?url=")),
            )
            val ok = resolver.resolveAll(target, parses, onStep = { steps += it.name }) as ParseOutcome.Resolved
            assertEquals("http://cdn/good.m3u8", ok.target.url)
            assertEquals(listOf("坏", "好"), steps)

            val webOnly = listOf(parses[0], Parse(name = "W", type = 0, url = "https://w/?url="))
            val sniff = resolver.resolveAll(target, webOnly, vipFlags = listOf("qq")) as ParseOutcome.Sniff
            assertEquals(listOf("https://w/?url=$page", page), sniff.pages.map { it.url })

            val direct = PlayTarget("http://v/1.m3u8")
            assertEquals(ParseOutcome.Resolved(direct, null), resolver.resolveAll(direct, parses))
        }
    }
}
