package com.github.mytv.box.server

import com.github.mytv.box.tvbox.LocalEndpoint
import com.github.mytv.box.tvbox.LocalRequest
import com.github.mytv.box.tvbox.LocalResponse
import com.github.mytv.box.tvbox.LocalRoute
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.TimeUnit

class LocalHttpServerTest {
    private lateinit var server: LocalHttpServer
    private lateinit var base: String
    private val client = OkHttpClient.Builder().readTimeout(5, TimeUnit.SECONDS).build()

    private fun route(prefix: String, handler: (LocalRequest) -> LocalResponse?) = object : LocalRoute {
        override val prefix = prefix
        override fun handle(request: LocalRequest) = handler(request)
    }

    @Before
    fun setUp() {
        server = LocalHttpServer(preferredPort = 0)
        val port = server.start()
        base = "http://127.0.0.1:$port"
    }

    @After
    fun tearDown() = server.stop()

    private fun get(path: String, vararg headers: Pair<String, String>) =
        client.newCall(Request.Builder().url(base + path).apply { headers.forEach { header(it.first, it.second) } }.build()).execute()

    @Test
    fun `start publishes port to LocalEndpoint`() {
        assertEquals(server.port, LocalEndpoint.port)
        assertTrue(server.isRunning)
    }

    @Test
    fun `unknown path is 404 and route exceptions are 500`() {
        server.register(route("/boom") { error("坏了") })
        get("/nothing").use { assertEquals(404, it.code) }
        get("/boom").use {
            assertEquals(500, it.code)
            assertTrue(it.body.string().contains("坏了"))
        }
    }

    @Test
    fun `query params are decoded and longest prefix wins`() {
        server.register(route("/") { LocalResponse.text(200, "root") })
        server.register(route("/proxy") { LocalResponse.text(200, "proxy:" + it.params["do"] + "|" + it.params["url"] + "|" + it.path) })
        get("/proxy?do=js&url=http%3A%2F%2Fa.com%2F%E4%B8%AD%3Fx%3D1").use {
            assertEquals("proxy:js|http://a.com/中?x=1|/proxy", it.body.string())
        }
        get("/other").use { assertEquals("root", it.body.string()) }
        // 前缀要按路径段匹配：/proxyx 不归 /proxy 管
        get("/proxyx").use { assertEquals("root", it.body.string()) }
    }

    @Test
    fun `null from a route falls through to the next match`() {
        server.register(route("/api") { LocalResponse.text(200, "fallback") })
        server.register(route("/api/v1") { if (it.params["x"] == "1") LocalResponse.text(200, "v1") else null })
        get("/api/v1/a?x=1").use { assertEquals("v1", it.body.string()) }
        get("/api/v1/a").use { assertEquals("fallback", it.body.string()) }
    }

    @Test
    fun `form post merges params and raw body is kept`() {
        server.register(route("/action") { req ->
            LocalResponse.text(200, "${req.method} ${req.params["do"]} ${req.params["url"]} ${req.body?.size}")
        })
        val form = "do=push&url=https%3A%2F%2Fx.com%2Fa+b".toRequestBody("application/x-www-form-urlencoded".toMediaType())
        client.newCall(Request.Builder().url("$base/action").post(form).build()).execute().use {
            assertEquals("POST push https://x.com/a b 37", it.body.string())
        }
    }

    @Test
    fun `large body is spooled to a temp file and deleted afterwards`() {
        var seen: File? = null
        var seenSize = -1L
        server.register(route("/upload") { req ->
            seen = req.bodyFile
            seenSize = req.bodyFile?.length() ?: -1
            LocalResponse.text(200, "ok")
        })
        val bytes = ByteArray((LocalHttpServer.MEMORY_BODY_LIMIT + 10).toInt()) { (it % 251).toByte() }
        client.newCall(Request.Builder().url("$base/upload").post(bytes.toRequestBody()).build()).execute().use {
            assertEquals(200, it.code)
        }
        assertNotNull(seen)
        assertEquals(bytes.size.toLong(), seenSize)
        assertFalse(seen!!.exists())
    }

    @Test
    fun `unknown length is sent chunked`() {
        val payload = ByteArray(200_000) { (it % 97).toByte() }
        server.register(route("/stream") { LocalResponse(200, "application/octet-stream", ByteArrayInputStream(payload), -1) })
        get("/stream").use {
            assertEquals("chunked", it.header("Transfer-Encoding"))
            assertArrayEquals(payload, it.body.bytes())
        }
        // 同一连接上继续请求不受影响
        get("/stream").use { assertEquals(payload.size, it.body.bytes().size) }
    }

    @Test
    fun `cors and custom headers are sent, redirect works`() {
        server.register(route("/r") { LocalResponse.redirect("$base/t") })
        server.register(route("/t") { LocalResponse(200, "text/plain", "t".byteInputStream(), 1, mapOf("X-A" to "1")) })
        get("/r").use {
            assertEquals("t", it.body.string())
            assertEquals("1", it.header("X-A"))
            assertEquals("*", it.header("Access-Control-Allow-Origin"))
        }
    }

    @Test
    fun `range requests return 206 with the right slice`() {
        val data = ByteArray(1000) { it.toByte() }
        val file = File.createTempFile("range", ".mp4").apply { writeBytes(data); deleteOnExit() }
        server.register(route("/file") { RangeResponse.file(it, file) })
        get("/file").use {
            assertEquals(200, it.code)
            assertEquals("bytes", it.header("Accept-Ranges"))
            assertEquals("video/mp4", it.header("Content-Type"))
            assertArrayEquals(data, it.body.bytes())
        }
        get("/file", "Range" to "bytes=100-199").use {
            assertEquals(206, it.code)
            assertEquals("bytes 100-199/1000", it.header("Content-Range"))
            assertArrayEquals(data.copyOfRange(100, 200), it.body.bytes())
        }
        get("/file", "Range" to "bytes=990-").use {
            assertEquals("bytes 990-999/1000", it.header("Content-Range"))
            assertEquals(10, it.body.bytes().size)
        }
        get("/file", "Range" to "bytes=-5").use {
            assertArrayEquals(data.copyOfRange(995, 1000), it.body.bytes())
        }
        get("/file", "Range" to "bytes=5000-").use {
            assertEquals(416, it.code)
            assertEquals("bytes */1000", it.header("Content-Range"))
        }
    }

    @Test
    fun `head returns headers without body`() {
        val file = File.createTempFile("head", ".mkv").apply { writeBytes(ByteArray(64)); deleteOnExit() }
        server.register(route("/file") { RangeResponse.file(it, file) })
        client.newCall(Request.Builder().url("$base/file").head().build()).execute().use {
            assertEquals(200, it.code)
            assertEquals("64", it.header("Content-Length"))
        }
        get("/file").use { assertEquals(64, it.body.bytes().size) }
    }

    @Test
    fun `keep-alive serves several requests on one socket`() {
        server.register(route("/k") { LocalResponse.text(200, "k" + it.params["i"]) })
        Socket("127.0.0.1", server.port).use { s ->
            s.soTimeout = 3000
            val out = s.getOutputStream()
            val reader = s.getInputStream().bufferedReader()
            for (i in 1..3) {
                out.write("GET /k?i=$i HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
                out.flush()
                assertEquals("HTTP/1.1 200 OK", reader.readLine())
                var len = 0
                while (true) {
                    val line = reader.readLine()
                    if (line.isEmpty()) break
                    if (line.startsWith("Content-Length:")) len = line.substringAfter(':').trim().toInt()
                }
                val body = CharArray(len)
                reader.read(body)
                assertEquals("k$i", String(body))
            }
        }
    }

    @Test
    fun `chunked request body is decoded`() {
        server.register(route("/c") { LocalResponse.text(200, String(it.bodyFile?.readBytes() ?: it.body ?: ByteArray(0))) })
        Socket("127.0.0.1", server.port).use { s ->
            s.soTimeout = 3000
            s.getOutputStream().write(
                ("POST /c HTTP/1.1\r\nHost: x\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n" +
                    "5\r\nhello\r\n6\r\n world\r\n0\r\n\r\n").toByteArray(),
            )
            val text = s.getInputStream().readBytes().toString(Charsets.UTF_8)
            assertTrue(text, text.endsWith("hello world"))
        }
    }

    @Test
    fun `busy port falls back to the next one`() {
        ServerSocket(0).use { taken ->
            val other = LocalHttpServer(preferredPort = taken.localPort)
            try {
                val port = other.start()
                assertTrue(port > taken.localPort)
            } finally {
                other.stop()
            }
        }
    }

    @Test
    fun `all candidate ports busy falls back to an os assigned port`() {
        ServerSocket(0).use { taken ->
            val other = LocalHttpServer(preferredPort = taken.localPort, portAttempts = 1)
            try {
                val port = other.start()
                assertTrue(other.isRunning)
                assertTrue("应换到别的空闲端口，实际 $port", port != taken.localPort)
            } finally {
                other.stop()
            }
        }
    }

    @Test
    fun `range parser edge cases`() {
        assertNull(RangeResponse.parse(null, 10))
        assertNull(RangeResponse.parse("items=1-2", 10))
        assertEquals(RangeResponse.Span(0, 9), RangeResponse.parse("bytes=0-", 10))
        assertEquals(RangeResponse.Span(2, 9), RangeResponse.parse("bytes=2-100", 10))
        assertEquals(RangeResponse.Span(0, 9), RangeResponse.parse("bytes=-100", 10))
        assertEquals(RangeResponse.Span(3, 4), RangeResponse.parse("bytes=3-4, 6-7", 10))
    }
}
