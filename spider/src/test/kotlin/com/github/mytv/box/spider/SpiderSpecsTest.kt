package com.github.mytv.box.spider

import com.github.mytv.box.tvbox.Site
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SpiderSpecsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun site(type: Int, api: String) = Site(key = "k", type = type, api = api)

    @Test
    fun kindOf() {
        assertEquals(SpiderKind.JAR, SpiderSpecs.kindOf(site(3, "csp_Bili")))
        assertEquals(SpiderKind.JS, SpiderSpecs.kindOf(site(3, "./js/豆瓣.js")))
        assertEquals(SpiderKind.JS, SpiderSpecs.kindOf(site(3, "https://x/lib/drpy2.min.js?v=1")))
        assertEquals(SpiderKind.JS, SpiderSpecs.kindOf(site(3, "https://x/lib/drpy2")))
        assertEquals(SpiderKind.JS, SpiderSpecs.kindOf(site(3, "http://x/a.mjs#h")))
        assertEquals(SpiderKind.PY, SpiderSpecs.kindOf(site(3, "https://x/py/a.py?extend=1")))
        assertEquals(SpiderKind.REMOTE, SpiderSpecs.kindOf(site(4, "https://api.example/vod")))
        assertNull(SpiderSpecs.kindOf(site(3, "")))
        assertNull(SpiderSpecs.kindOf(site(3, "something")))
        assertNull(SpiderSpecs.kindOf(site(4, "./relative")))
        assertNull(SpiderSpecs.kindOf(site(1, "csp_Bili")))
    }

    @Test
    fun className() {
        assertEquals("com.github.catvod.spider.Bili", SpiderSpecs.className("csp_Bili"))
        assertEquals("com.github.catvod.spider.XBPQ", SpiderSpecs.className("csp_XBPQ"))
        assertEquals("org.example.MySpider", SpiderSpecs.className("csp_org.example.MySpider"))
        assertEquals("com.github.catvod.spider.Demo", SpiderSpecs.className("Demo"))
    }

    @Test
    fun parseJarAndCacheName() {
        val spec = SpiderSpecs.parseJar("https://x/a.jar;md5;0123456789ABCDEF0123456789abcdef")
        assertEquals("https://x/a.jar", spec.source)
        assertEquals("0123456789ABCDEF0123456789abcdef", spec.md5)
        assertEquals(SpiderSpecs.md5Hex("https://x/a.jar") + ".jar", spec.cacheName)
        // md5 不参与缓存文件名
        assertEquals(spec.cacheName, SpiderSpecs.parseJar("https://x/a.jar").cacheName)
        assertEquals("", SpiderSpecs.parseJar(" https://x/a.jar ").md5)
        assertEquals(SpiderSpecs.jarKey("https://x/a.jar"), SpiderSpecs.jarKey("https://x/a.jar;md5;abc"))
    }

    @Test
    fun md5Golden() {
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", SpiderSpecs.md5Hex(""))
        assertEquals("900150983cd24fb0d6963f7d28e17f72", SpiderSpecs.md5Hex("abc"))
        val f = tmp.newFile("a.bin").apply { writeText("abc") }
        assertEquals("900150983cd24fb0d6963f7d28e17f72", SpiderSpecs.md5Hex(f))
    }

    @Test
    fun canReuse() {
        val f = tmp.newFile("x.jar").apply { writeText("abc") }
        val now = System.currentTimeMillis()
        f.setLastModified(now - 3L * 24 * 3600 * 1000)
        assertTrue(SpiderSpecs.canReuse(f, "", now)) // 无 md5、不满一周
        f.setLastModified(now - 8L * 24 * 3600 * 1000)
        assertFalse(SpiderSpecs.canReuse(f, "", now)) // 无 md5、超过一周
        assertTrue(SpiderSpecs.canReuse(f, "900150983CD24FB0D6963F7D28E17F72", now)) // md5 一致（大小写无关），不看时间
        assertFalse(SpiderSpecs.canReuse(f, "ffffffffffffffffffffffffffffffff", now))
        assertFalse(SpiderSpecs.canReuse(tmp.root.resolve("missing.jar"), "", now))
        assertFalse(SpiderSpecs.canReuse(tmp.newFile("empty.jar"), "", now))
    }

    @Test
    fun clanToAddress() {
        assertEquals("http://127.0.0.1:9978/file/tvbox/a.jar", SpiderSpecs.clanToAddress("clan://localhost/tvbox/a.jar", 9978))
        assertEquals("http://192.168.1.2:8080/file/a.jar", SpiderSpecs.clanToAddress("clan://192.168.1.2:8080/a.jar", 9978))
    }

    @Test
    fun resolveRelativePaths() {
        val base = "https://example.com/tv/box/config.json?x=1"
        assertEquals("https://example.com/tv/box/js/a.js", SpiderSpecs.resolve(base, "./js/a.js"))
        assertEquals("https://example.com/tv/lib/drpy2.min.js", SpiderSpecs.resolve(base, "../lib/drpy2.min.js"))
        assertEquals("https://example.com/root.jar", SpiderSpecs.resolve(base, "/root.jar"))
        assertEquals("https://cdn.example/x.jar", SpiderSpecs.resolve(base, "//cdn.example/x.jar"))
        assertEquals("https://example.com/tv/box/js/中文 名.js?v=2", SpiderSpecs.resolve(base, "./js/中文 名.js?v=2"))
        // 非相对值原样
        assertEquals("csp_Bili", SpiderSpecs.resolve(base, "csp_Bili"))
        assertEquals("https://x/a.jar", SpiderSpecs.resolve(base, "https://x/a.jar"))
        // ;md5; 两段各自解析
        assertEquals(
            "https://example.com/tv/box/a.jar;md5;https://example.com/tv/box/a.md5",
            SpiderSpecs.resolve(base, "./a.jar;md5;./a.md5"),
        )
        // file:// 配置
        assertEquals("file:///sdcard/tv/js/a.js", SpiderSpecs.resolve("file:///sdcard/tv/config.json", "./js/a.js"))
        assertEquals(
            "content://docs/tree/primary%3ADownload/document/primary%3ADownload%2Ftv%2Fspider.jar;md5;abc",
            SpiderSpecs.resolve(
                "content://docs/tree/primary%3ADownload/document/primary%3ADownload%2Ftv%2Fconfig.json",
                "./spider.jar;md5;abc",
            ),
        )
    }

    @Test
    fun resolveModule() {
        val api = "https://x.com/js/lib/drpy2.min.js"
        assertEquals("https://x.com/js/lib/cheerio.min.js", SpiderSpecs.resolveModule(api, "./cheerio.min.js"))
        assertEquals("https://x.com/js/lib/crypto-js.js", SpiderSpecs.resolveModule(api, "crypto-js.js"))
        assertEquals("https://x.com/js/模板.js", SpiderSpecs.resolveModule(api, "../模板.js"))
        assertEquals("https://y/z.js", SpiderSpecs.resolveModule(api, "https://y/z.js"))
        assertEquals("assets://js/lib/a.js", SpiderSpecs.resolveModule(api, "assets://js/lib/a.js"))
        assertEquals("/sdcard/TVBox/js/lib/a.js", SpiderSpecs.resolveModule("/sdcard/TVBox/js/foo.js", "./lib/a.js"))
        assertEquals("/sdcard/TVBox/js/lib/a.js", SpiderSpecs.resolveModule("/sdcard/TVBox/js/foo.js?v=1", "lib/a.js"))
        assertEquals(
            "content://docs/tree/primary%3ADownload/document/primary%3ADownload%2Ftv%2Fhelper.js",
            SpiderSpecs.resolveModule("content://docs/tree/primary%3ADownload/document/primary%3ADownload%2Ftv%2Fmain.js", "./helper.js"),
        )
    }

    @Test
    fun extTextAndHeaders() {
        assertEquals("", SpiderSpecs.extText(Site(key = "k")))
        assertEquals("https://x/rule.js", SpiderSpecs.extText(Site(key = "k", ext = JsonPrimitive("https://x/rule.js"))))
        val obj = JsonObject(mapOf("a" to JsonPrimitive(1), "b" to JsonArray(listOf(JsonPrimitive("x")))))
        assertEquals("""{"a":1,"b":["x"]}""", SpiderSpecs.extText(Site(key = "k", ext = obj)))

        val h1 = Site(key = "k", header = JsonObject(mapOf("User-Agent" to JsonPrimitive("ua"))))
        assertEquals(mapOf("User-Agent" to "ua"), SpiderSpecs.siteHeaders(h1))
        val h2 = Site(key = "k", header = JsonPrimitive("""{"Referer":"r"}"""))
        assertEquals(mapOf("Referer" to "r"), SpiderSpecs.siteHeaders(h2))
    }

    @Test
    fun timeoutClamp() {
        assertEquals(30_000L, SpiderSpecs.timeoutMillis(Site(key = "k")))
        assertEquals(5_000L, SpiderSpecs.timeoutMillis(Site(key = "k", timeout = 1)))
        assertEquals(60_000L, SpiderSpecs.timeoutMillis(Site(key = "k", timeout = 600)))
        assertEquals(15_000L, SpiderSpecs.timeoutMillis(Site(key = "k", timeout = 15)))
    }

    @Test
    fun localRefsInExtBecomeLocalHttp() {
        assertEquals("http://127.0.0.1:9978/file/storage/emulated/0/TV/a.json", SpiderSpecs.localRefsToHttp("file:///storage/emulated/0/TV/a.json", 9978))
        assertEquals("http://127.0.0.1:9978/file/TV/a.json", SpiderSpecs.localRefsToHttp("file://TV/a.json", 9978))
        assertEquals("""{"json":"http://127.0.0.1:9979/file/TV/a.json","n":1}""", SpiderSpecs.localRefsToHttp("""{"json":"clan://localhost/TV/a.json","n":1}""", 9979))
        assertEquals("https://example.com/a.json", SpiderSpecs.localRefsToHttp("https://example.com/a.json", 9978))
    }
}
