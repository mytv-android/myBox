package com.github.mytv.box.vod

import com.github.mytv.box.spider.node.NodeEngine
import com.github.mytv.box.tvbox.ConfigDocument
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/** CatVodOpen Node 源（`index.js.md5`）：下载/校验/缓存、把 `/config` 的 video.sites 摊平成普通配置。 */
class NodeSourceLoaderTest {

    private lateinit var server: MockWebServer
    private val requests: MutableList<RecordedRequest> = java.util.Collections.synchronizedList(mutableListOf())
    private val client = OkHttpClient()
    private val dir: File = java.nio.file.Files.createTempDirectory("node-source").toFile()

    private val source = "module.exports={start:async()=>({}),stop:async()=>{}}".toByteArray()
    private val md5 = MessageDigest.getInstance("MD5").digest(source).joinToString("") { "%02x".format(it) }

    @Before
    fun setUp() {
        server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests += request
                    return when (request.url.encodedPath) {
                        "/cat/index.js.md5" -> text(md5)
                        "/cat/index.js" -> MockResponse.Builder().body(okio.Buffer().write(source)).build()
                        "/config" -> text("""{"video":{"sites":[{"key":"demo","name":"演示","type":3,"api":"/spider/demo/3"}]}}""")
                        else -> MockResponse.Builder().code(404).build()
                    }
                }
            }
            start()
        }
    }

    @After
    fun tearDown() {
        server.close()
        dir.deleteRecursively()
    }

    private fun text(body: String) = MockResponse.Builder().setHeader("Content-Type", "text/plain").body(body).build()

    private class FakeEngine(private val base: String) : NodeEngine {
        var loads = 0
        var unloads = 0
        var lastPort = 0
        override fun load(hostScript: File, sourceDir: File, preferredPort: Int): String {
            loads++
            lastPort = preferredPort
            assertTrue(File(sourceDir, "index.js").isFile)
            return base
        }
        override fun unload() { unloads++ }
    }

    private fun loader(engine: NodeEngine) = NodeSourceLoader(
        dir, File(dir, "host.js"), { "// host".toByteArray() }, client,
    ) { engine }

    @Test
    fun `md5 source starts engine and flattens config`() = runTest {
        val fake = FakeEngine(server.url("").toString().trimEnd('/'))
        val steps = ArrayList<LoadStep>()
        val f = loader(fake).fetch(server.url("/cat/index.js.md5").toString()) { _, step -> steps += step }

        assertEquals(1, fake.loads)
        assertTrue(fake.lastPort in 19000..22999)
        assertEquals("Node 源", f.decodeKind)
        val cfg = (f.doc as ConfigDocument.Single).config
        assertEquals(listOf("演示"), cfg.sites.map { it.name })
        // 相对 api 按 /config 的地址补全
        assertEquals(server.url("/spider/demo/3").toString(), cfg.sites.single().api)
        assertTrue(steps.any { it.status == LoadStep.Status.DONE && it.detail.contains("1 个站点") })
    }

    @Test
    fun `configFetcher routes md5 address to the node loader`() = runTest {
        val fake = FakeEngine(server.url("").toString().trimEnd('/'))
        val f = ConfigFetcher(client, nodes = loader(fake)).fetch(server.url("/cat/index.js.md5").toString())
        assertEquals("Node 源", f.decodeKind)
        assertEquals(1, fake.loads)
        assertEquals(1, (f.doc as ConfigDocument.Single).config.sites.size)
    }

    @Test
    fun `same md5 reuses the cached script`() = runTest {
        val fake = FakeEngine(server.url("").toString().trimEnd('/'))
        val first = loader(fake)
        first.fetch(server.url("/cat/index.js.md5").toString()) { _, _ -> }
        first.fetch(server.url("/cat/index.js.md5").toString()) { _, _ -> }
        assertEquals(2, fake.loads)
        assertEquals(1, requests.count { it.url.encodedPath == "/cat/index.js" })
        assertEquals(2, requests.count { it.url.encodedPath == "/cat/index.js.md5" })
    }

    @Test
    fun `md5 mismatch is reported before starting node`() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                "/cat/index.js.md5" -> text("00000000000000000000000000000000")
                "/cat/index.js" -> MockResponse.Builder().body(okio.Buffer().write(source)).build()
                else -> MockResponse.Builder().code(404).build()
            }
        }
        val fake = FakeEngine(server.url("").toString().trimEnd('/'))
        try {
            loader(fake).fetch(server.url("/cat/index.js.md5").toString()) { _, _ -> }
            fail()
        } catch (e: ConfigLoadException) {
            assertTrue(e.message!!.contains("md5 不一致"))
        }
        assertEquals(0, fake.loads)
    }

    @Test
    fun `gitee source is rejected with a readable message`() = runTest {
        val fake = FakeEngine("http://127.0.0.1:1")
        assertTrue(loader(fake).handles("gitee://Token@gitee.com/a/b/dist/index.js.md5"))
        try {
            loader(fake).fetch("gitee://Token@gitee.com/a/b/dist/index.js.md5") { _, _ -> }
            fail()
        } catch (e: ConfigLoadException) {
            assertTrue(e.message!!.contains("gitee://"))
        }
        assertEquals(0, fake.loads)
    }

    @Test
    fun `url helpers strip md5 and keep query`() {
        assertEquals("https://a/cat/index.js?x=1", NodeSourceUrl.withoutMd5("https://a/cat/index.js.md5?x=1"))
        // 只去掉后缀，路径本身的大小写要保留（URL 区分大小写）
        assertEquals("https://a/cat/index.JS", NodeSourceUrl.withoutMd5("https://a/cat/index.JS.MD5"))
        assertTrue(NodeSourceUrl.isSource("https://a/cat/index.js.md5"))
        assertFalse(NodeSourceUrl.isSource("https://a/cat/index.js"))
        assertEquals(null, NodeSourceUrl.normalize("github://Token@github.com/a/b/dist/index.js.md5"))
        assertEquals("http://a.com/x/index.js.md5", NodeSourceUrl.normalize("a.com/x/index.js.md5"))
        assertTrue(NodeSourceUrl.preferredPort("https://a/x/index.js.md5") in 19000..22999)
        // 同一地址每次都是同一个端口（缓存里的站点地址重启后还能用）
        assertEquals(NodeSourceUrl.preferredPort("https://a/x"), NodeSourceUrl.preferredPort("https://a/x"))
    }
}
