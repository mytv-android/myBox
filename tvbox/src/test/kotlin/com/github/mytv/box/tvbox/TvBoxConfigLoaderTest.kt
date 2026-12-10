package com.github.mytv.box.tvbox

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

class TvBoxConfigLoaderTest {

    private val config = """
        // 顶部注释
        {
          "spider": "./jar/spider.jar;md5;d41d8cd98f00b204e9800998ecf8427e",
          "sites": [{"key":"cms","name":"采集","type":1,"api":"./api.php/provide/vod/"}],
          "lives": [{"name":"直播","url":"../live/tv.m3u"}],
        }
    """.trimIndent()

    @Test
    fun load_resolvesRelativePathsAgainstFinalUrlAfterRedirect() = runTest {
        RoutedServer { req ->
            when (req.url.encodedPath) {
                "/old.json" -> MockResponse.Builder().code(302).setHeader("Location", "/repo/cfg/tv.json").build()
                "/repo/cfg/tv.json" -> textResponse(config)
                else -> notFound()
            }
        }.use { server ->
            val doc = TvBoxConfigLoader(testClient()).load(server.url("/old.json")) as ConfigDocument.Single
            assertEquals(server.url("/repo/cfg/jar/spider.jar") + ";md5;d41d8cd98f00b204e9800998ecf8427e", doc.config.spider)
            assertEquals(server.url("/repo/cfg/api.php/provide/vod/"), doc.config.sites.single().api)
            assertEquals(server.url("/repo/live/tv.m3u"), doc.config.lives.single().url)
            assertEquals(DEFAULT_USER_AGENT, server.requests.first().headers["User-Agent"])
        }
    }

    @Test
    fun load_base64Body() = runTest {
        RoutedServer { textResponse(Base64.getEncoder().encodeToString(config.toByteArray())) }.use { server ->
            val doc = TvBoxConfigLoader(testClient()).load(server.url("/b64")) as ConfigDocument.Single
            assertEquals("采集", doc.config.sites.single().name)
        }
    }

    @Test
    fun load_pkKeyDecryptsEcbBody() = runTest {
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec("secret".padEnd(16, '0').toByteArray(), "AES"))
        val body = cipher.doFinal(config.toByteArray()).joinToString("") { "%02X".format(it) }
        RoutedServer { textResponse(body) }.use { server ->
            val doc = TvBoxConfigLoader(testClient()).load(server.url("/enc.json") + ";pk;secret") as ConfigDocument.Single
            assertEquals("cms", doc.config.sites.single().key)
            // ;pk; 后缀不会被发到服务器
            assertEquals("/enc.json", server.requests.single().url.encodedPath)
        }
    }

    @Test
    fun load_depotIndex() = runTest {
        RoutedServer { textResponse("""{"urls":[{"name":"主线","url":"./main.json"}]}""") }.use { server ->
            val doc = TvBoxConfigLoader(testClient()).load(server.url("/index.json"))
            assertEquals(ConfigDocument.Depots(listOf(Depot("主线", server.url("/main.json")))), doc)
        }
    }

    @Test
    fun load_localFile() = runTest {
        val dir = File(System.getProperty("java.io.tmpdir"), "tvbox-test-" + System.nanoTime()).apply { mkdirs() }
        val file = File(dir, "tv.json").apply { writeText(config) }
        try {
            val uri = file.toURI().toString().replaceFirst("file:/", "file:///").replace("file:////", "file:///")
            val doc = TvBoxConfigLoader(testClient()).load(uri) as ConfigDocument.Single
            assertTrue(doc.config.sites.single().api, doc.config.sites.single().api.endsWith("/api.php/provide/vod/"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun load_errorsHaveChineseMessages() = runTest {
        RoutedServer { req ->
            when (req.url.encodedPath) {
                "/html" -> textResponse("<html><body>出错了</body></html>", contentType = "text/html")
                "/empty" -> textResponse("")
                else -> notFound()
            }
        }.use { server ->
            val loader = TvBoxConfigLoader(testClient())
            expectMessage("HTTP 404") { loader.load(server.url("/missing.json")) }
            expectMessage("JSON") { loader.load(server.url("/html")) }
            expectMessage("为空") { loader.load(server.url("/empty")) }
            expectMessage("为空") { loader.load("  ") }
        }
        val closed = RoutedServer { notFound() }
        val url = closed.url("/gone.json")
        closed.close()
        expectMessage("配置下载失败") { TvBoxConfigLoader(testClient()).load(url) }
    }

    private suspend fun expectMessage(part: String, block: suspend () -> Unit) {
        try {
            block()
            fail("expected TvBoxException containing '$part'")
        } catch (e: TvBoxException) {
            assertTrue("message '${e.message}' should contain '$part'", e.message!!.contains(part))
        }
    }
}
