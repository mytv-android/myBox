package com.github.mytv.box.vod

import com.github.mytv.box.tvbox.ConfigDocument
import com.github.mytv.box.tvbox.Depot
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.Base64

/** 多仓订阅（设计稿 S05）经 [ConfigFetcher] 的解析：相对地址按订阅地址补全、Base64 包装、广告条目过滤、本机文件。 */
class DepotFetchTest {
    private val server = MockWebServer()
    private val fetcher = ConfigFetcher(OkHttpClient())

    @Before fun start() = server.start()

    @After fun stop() = server.close()

    @Test
    fun `urls depot resolves relative lines against the subscription url`() = runTest {
        server.enqueue(
            MockResponse.Builder().body(
                """
                // 多仓
                {"urls":[
                  {"name":"线路一","url":"./one.json"},
                  {"name":"线路二","url":"https://b.example.com/two.json;pk;abc"},
                  {"name":"群号 123456 加群领取","url":"不是地址"}
                ]}
                """.trimIndent(),
            ).build(),
        )
        val steps = ArrayList<LoadStep>()
        val f = fetcher.fetch(server.url("/repo/depot.json").toString()) { _, s -> steps += s }
        val doc = f.doc as ConfigDocument.Depots
        assertEquals(
            listOf(Depot("线路一", server.url("/repo/one.json").toString()), Depot("线路二", "https://b.example.com/two.json;pk;abc")),
            doc.depots,
        )
        assertEquals("明文 JSON", f.decodeKind)
        assertTrue(steps.any { it.status == LoadStep.Status.DONE && it.detail == "多仓订阅，2 条线路" })
    }

    @Test
    fun `storeHouse depot hidden behind base64 decodes`() = runTest {
        val json = """{"storeHouse":[{"sourceName":"仓库","sourceUrl":"/s.json"}]}"""
        server.enqueue(MockResponse.Builder().body(Base64.getEncoder().encodeToString(json.toByteArray())).build())
        val doc = fetcher.fetch(server.url("/x/index").toString()).doc as ConfigDocument.Depots
        assertEquals(listOf(Depot("仓库", server.url("/s.json").toString())), doc.depots)
    }

    @Test
    fun `local depot file parses offline`() = runTest {
        val file = File.createTempFile("depot", ".json").apply { deleteOnExit() }
        file.writeText("""[{"name":"一","url":"http://a/1.json"},{"name":"二","url":"http://a/2.json"}]""")
        val f = fetcher.fetch(file.toPath().toUri().toString())
        assertEquals(listOf("一", "二"), (f.doc as ConfigDocument.Depots).depots.map { it.name })
    }

    @Test
    fun `system document config resolves sibling spider through same reader`() = runTest {
        val base = "content://docs/tree/primary%3ADownload/document/primary%3ADownload%2Ftv%2Fconfig.json"
        val spider = "content://docs/tree/primary%3ADownload/document/primary%3ADownload%2Ftv%2Fspider.jar"
        val reads = ArrayList<String>()
        val fetcher = ConfigFetcher(OkHttpClient(), localContent = { address ->
            reads += address
            when (address) {
                base -> """{"spider":"./spider.jar","sites":[{"key":"d","name":"豆瓣","type":3,"api":"csp_Douban"}]}""".toByteArray()
                else -> throw java.io.FileNotFoundException(address)
            }
        })
        val doc = fetcher.fetch(base).doc as ConfigDocument.Single
        assertEquals(spider, doc.config.spider)
        assertEquals(listOf(base), reads)
    }

    @Test
    fun `html page instead of a config gives a readable error`() = runTest {
        server.enqueue(MockResponse.Builder().body("<html><body>login</body></html>").build())
        try {
            fetcher.fetch(server.url("/login").toString())
            fail()
        } catch (e: ConfigLoadException) {
            assertTrue(e.message!!.contains("网页"))
        }
    }

    @Test
    fun `md5 checksum of a spider is not mistaken for a keyed config`() = runTest {
        server.enqueue(MockResponse.Builder().body("97ef55fda60bb81cde44413eca8affd4").build())
        try {
            fetcher.fetch(server.url("/cat/index.js.md5").toString())
            fail()
        } catch (e: ConfigLoadException) {
            assertTrue(e.message!!.contains("md5 校验文件"))
            assertFalse(e.needsKey)
        }
    }

    @Test
    fun `javascript spider is reported as a script`() = runTest {
        server.enqueue(MockResponse.Builder().body("var Dft=Object.create;function a(){}").build())
        try {
            fetcher.fetch(server.url("/cat/index.js").toString())
            fail()
        } catch (e: ConfigLoadException) {
            assertTrue(e.message!!.contains("爬虫脚本"))
            assertFalse(e.needsKey)
        }
    }

    @Test
    fun `jar bytes are reported as a spider package`() = runTest {
        server.enqueue(MockResponse.Builder().body(Buffer().write(byteArrayOf(0x50, 0x4b, 0x03, 0x04, 0, 0))).build())
        try {
            fetcher.fetch(server.url("/cat/spider.jar").toString())
            fail()
        } catch (e: ConfigLoadException) {
            assertTrue(e.message!!.contains("爬虫包"))
            assertFalse(e.needsKey)
        }
    }

    @Test
    fun `http error code is reported`() = runTest {
        server.enqueue(MockResponse.Builder().code(404).build())
        try {
            fetcher.fetch(server.url("/gone.json").toString())
            fail()
        } catch (e: ConfigLoadException) {
            assertEquals(404, e.httpCode)
        }
    }
}
