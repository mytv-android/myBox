package com.github.mytv.box.spider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream

/** `/proxy` 返回值 `Object[]{status, mime, body, headers?, base64?}` → LocalResponse 的转换（§5.9 / §7.13.9.5）。 */
class SpiderProxyRouteTest {

    private fun body(r: com.github.mytv.box.tvbox.LocalResponse) = r.body?.readBytes()?.toString(Charsets.UTF_8)

    @Test
    fun jarStyleInputStream() {
        val r = SpiderProxyRoute.toResponse(arrayOf(200, "application/vnd.apple.mpegurl", ByteArrayInputStream("#EXTM3U".toByteArray())))
        assertEquals(200, r.status)
        assertEquals("application/vnd.apple.mpegurl", r.mimeType)
        assertEquals("#EXTM3U", body(r))
        assertEquals(7L, r.length)
    }

    @Test
    fun redirectWithHeaders() {
        val r = SpiderProxyRoute.toResponse(arrayOf(302, "text/plain", null, mapOf("Location" to "http://v/a.m3u8")))
        assertEquals(302, r.status)
        assertEquals("http://v/a.m3u8", r.headers["Location"])
        assertNull(r.body)
    }

    @Test
    fun stringBodyAndStatusAsString() {
        val r = SpiderProxyRoute.toResponse(arrayOf("404", "", "没有"))
        assertEquals(404, r.status)
        assertEquals("application/octet-stream", r.mimeType)
        assertEquals("没有", body(r))
    }

    @Test
    fun pythonFiveTupleBase64() {
        val r = SpiderProxyRoute.toResponse(arrayOf(200, "image/png", "data:image/png;base64,aGVsbG8=", mapOf("Cache-Control" to "no-cache"), 1))
        assertEquals("hello", body(r))
        assertEquals("no-cache", r.headers["Cache-Control"])
        val bytes = SpiderProxyRoute.toResponse(arrayOf(200.0, "application/octet-stream", byteArrayOf(1, 2, 3)))
        assertEquals(200, bytes.status)
        assertEquals(3L, bytes.length)
    }
}
