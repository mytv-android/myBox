package com.github.mytv.box.media.smb

import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.RouteDispatcher
import com.github.mytv.box.media.TestHttp
import com.github.mytv.box.media.stream.ByteArraySource
import com.github.mytv.box.media.stream.ByteRange
import com.github.mytv.box.media.stream.HttpRange
import com.github.mytv.box.media.stream.HttpRelayRoute
import com.github.mytv.box.media.stream.RandomAccessSource
import com.github.mytv.box.media.stream.RangeRequest
import com.github.mytv.box.tvbox.LocalEndpoint
import com.github.mytv.box.tvbox.LocalRequest
import com.github.mytv.box.tvbox.LocalResponse
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** SMB 本地流路由（[SmbStreamRoute]）的 Range 行为，用内存文件代替 SMB。 */
class StreamRouteTest {

    private val data = ByteArray(10_000) { (it * 31 % 251).toByte() }

    private fun request(path: String, range: String? = null, method: String = "GET") =
        LocalRequest(method, path, emptyMap(), if (range != null) mapOf("range" to range) else emptyMap())

    private fun LocalResponse.bytes(): ByteArray = body?.use { it.readBytes() } ?: ByteArray(0)

    private class CountingSource(private val inner: RandomAccessSource, val closed: AtomicInteger) : RandomAccessSource by inner {
        override fun close() {
            closed.incrementAndGet()
        }
    }

    @Test
    fun fullPartialSuffixAndHead() {
        val route = SmbStreamRoute()
        val closed = AtomicInteger()
        val path = route.register("北纬零度 2025.mkv", key = "nas\u0000/a.mkv", chunkSize = 1000) { CountingSource(ByteArraySource(data), closed) }
        assertTrue(path, path.startsWith("/smb/"))
        assertTrue(path, path.endsWith("/%E5%8C%97%E7%BA%AC%E9%9B%B6%E5%BA%A6%202025.mkv"))
        // 令牌是随机的，不含任何凭据
        assertTrue(path.split('/')[2].matches(Regex("[0-9a-f]{32}")))

        val full = route.handle(request(path))!!
        assertEquals(200, full.status)
        assertEquals("video/x-matroska", full.mimeType)
        assertEquals(10_000L, full.length)
        assertEquals("bytes", full.headers["Accept-Ranges"])
        assertArrayEquals(data, full.bytes())

        val partial = route.handle(request(path, "bytes=100-2599"))!!
        assertEquals(206, partial.status)
        assertEquals("bytes 100-2599/10000", partial.headers["Content-Range"])
        assertEquals(2500L, partial.length)
        assertArrayEquals(data.copyOfRange(100, 2600), partial.bytes())

        val open = route.handle(request(path, "bytes=9990-"))!!
        assertEquals(206, open.status)
        assertArrayEquals(data.copyOfRange(9990, 10_000), open.bytes())

        val suffix = route.handle(request(path, "bytes=-500"))!!
        assertEquals("bytes 9500-9999/10000", suffix.headers["Content-Range"])
        assertArrayEquals(data.copyOfRange(9500, 10_000), suffix.bytes())

        val head = route.handle(request(path, method = "HEAD"))!!
        assertEquals(200, head.status)
        assertNull(head.body)
        assertEquals(10_000L, head.length)

        val bad = route.handle(request(path, "bytes=20000-"))!!
        assertEquals(416, bad.status)
        assertEquals("bytes */10000", bad.headers["Content-Range"])

        // 每次请求打开一次、用完关闭
        assertEquals(6, closed.get())
    }

    @Test
    fun sameKeyKeepsUrlAndUnknownTokenIs404() {
        val route = SmbStreamRoute()
        val a = route.register("a.mkv", key = "k") { ByteArraySource(data) }
        val b = route.register("a.mkv", key = "k") { ByteArraySource(data) }
        assertEquals(a, b)
        val c = route.register("a.mkv", key = "other") { ByteArraySource(data) }
        assertNotEquals(a, c)
        assertEquals(404, route.handle(request("/smb/00000000000000000000000000000000/a.mkv"))!!.status)
        assertNull(route.handle(request("/proxy?do=x")))
        assertEquals(405, route.handle(request(a, method = "POST"))!!.status)
        route.unregister(a)
        assertEquals(404, route.handle(request(a))!!.status)
        assertEquals("http://127.0.0.1:${LocalEndpoint.port}$c", route.urlOf(c))
    }

    @Test
    fun openFailureMapsToStatus() {
        val route = SmbStreamRoute()
        val path = route.register("gone.mkv") { throw MediaException("文件不存在", MediaErrorKind.NotFound) }
        assertEquals(404, route.handle(request(path))!!.status)
    }

    @Test
    fun capacityEvictsOldest() {
        val route = SmbStreamRoute(capacity = 2)
        val first = route.register("1.mkv", key = "1") { ByteArraySource(data) }
        route.register("2.mkv", key = "2") { ByteArraySource(data) }
        route.register("3.mkv", key = "3") { ByteArraySource(data) }
        assertEquals(404, route.handle(request(first))!!.status)
    }

    @Test
    fun rangeParsing() {
        assertEquals(RangeRequest.Full, HttpRange.parse(null, 100))
        assertEquals(RangeRequest.Full, HttpRange.parse("items=0-1", 100))
        assertEquals(RangeRequest.Partial(ByteRange(0, 99)), HttpRange.parse("bytes=0-", 100))
        assertEquals(RangeRequest.Partial(ByteRange(10, 99)), HttpRange.parse("bytes=10-500", 100))
        assertEquals(RangeRequest.Partial(ByteRange(0, 99)), HttpRange.parse("bytes=-500", 100))
        assertEquals(RangeRequest.Partial(ByteRange(0, 9)), HttpRange.parse("bytes=0-9, 20-29", 100))
        assertEquals(RangeRequest.Full, HttpRange.parse("bytes=50-10", 100))
        assertEquals(RangeRequest.Unsatisfiable, HttpRange.parse("bytes=100-", 100))
        assertEquals(RangeRequest.Unsatisfiable, HttpRange.parse("bytes=-0", 100))
    }

    @Test
    fun relayForwardsRange() {
        MockWebServer().use { server ->
            val dispatcher = RouteDispatcher { r ->
                if (r.headers["Range"] == "bytes=5-9") {
                    MockResponse.Builder().code(206).addHeader("Content-Range", "bytes 5-9/100").addHeader("Content-Type", "video/mp4").body("56789").build()
                } else {
                    null
                }
            }
            server.dispatcher = dispatcher
            server.start()
            val relay = HttpRelayRoute()
            val path = relay.register(server.url("/f.mp4").toString(), "f.mp4", TestHttp.client, headers = mapOf("Authorization" to "Basic x"))
            val response = relay.handle(request(path, "bytes=5-9"))!!
            assertEquals(206, response.status)
            assertEquals("bytes 5-9/100", response.headers["Content-Range"])
            assertEquals("56789", String(response.bytes()))
            assertEquals("Basic x", dispatcher.requests.single().headers["Authorization"])
        }
    }
}
