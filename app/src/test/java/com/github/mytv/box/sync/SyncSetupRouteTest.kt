package com.github.mytv.box.sync

import com.github.mytv.box.tvbox.LocalRequest
import com.github.mytv.box.tvbox.LocalResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 电视扫码设置的一次性页面：10 分钟过期、只能提交一次、请求体不超过 16 KB、屏幕地址不带令牌。 */
class SyncSetupRouteTest {
    @get:Rule val tmp = TemporaryFolder()

    private var now = 1_000_000L
    private val token = "0f1e2d3c4b5a69788796a5b4c3d2e1f0"
    private val route = SyncSetupRoute(clock = { now }, newToken = { token })
    private val submitted = ArrayList<SyncSetupSubmission>()

    private fun start(theme: SyncSetupTheme = SyncSetupTheme()): SyncSetupSession =
        route.start(theme, onSubmit = { submitted += it }, status = { SyncSetupStatus("working", "电视正在处理", "正在测试连接…") })

    private fun get(path: String, t: String? = token) =
        route.handle(LocalRequest("GET", path, t?.let { mapOf("t" to it) }.orEmpty(), emptyMap()))!!

    private fun post(body: String?, t: String = token, bodyFile: java.io.File? = null) =
        route.handle(LocalRequest("POST", "/sync/connect", mapOf("t" to t), mapOf("Content-Type" to "application/json"), body?.toByteArray(), bodyFile))!!

    private fun LocalResponse.text(): String = body!!.readBytes().toString(Charsets.UTF_8)

    private val webDav = """{"provider":"webdav","url":"dav.jianguoyun.com/dav/","username":"me@example.com","password":"app-pass","directory":"/myBox/"}"""

    @Test
    fun `without a session or with a wrong token nothing is served`() {
        assertEquals(404, get("/sync").status)
        start()
        assertEquals(404, get("/sync", t = "wrong").status)
        assertEquals(404, get("/sync/status", t = null).status)
        assertNull(route.handle(LocalRequest("GET", "/syncthing", emptyMap(), emptyMap())))
    }

    @Test
    fun `page opens once per token and never contains the token or any account`() {
        val s = start()
        assertFalse(s.opened)
        val page = get("/sync")
        assertEquals(200, page.status)
        assertEquals("no-store", page.headers["Cache-Control"])
        val html = page.text()
        assertTrue(html.contains("设置 myBox 同步"))
        assertFalse(html.contains(token))
        assertTrue(s.opened)
        assertEquals("http://192.168.1.8:9978/sync", SyncSetupRoute.displayUrl("http://192.168.1.8:9978"))
        assertEquals("http://192.168.1.8:9978/sync?t=$token", SyncSetupRoute.qrUrl("http://192.168.1.8:9978/", token))
    }

    @Test
    fun `a valid submission is accepted exactly once`() {
        val s = start()
        assertEquals("idle", s.status().state)
        val first = post(webDav)
        assertEquals(202, first.status)
        assertEquals(1, submitted.size)
        val sub = submitted.single()
        assertEquals("webdav", sub.account.kind)
        assertEquals("https://dav.jianguoyun.com/dav/", sub.account.url)
        assertEquals("myBox", sub.account.directory)
        assertEquals("app-pass", sub.credentials.password)
        assertEquals("working", s.status().state)

        val second = post(webDav)
        assertEquals(409, second.status)
        assertEquals(1, submitted.size)
    }

    @Test
    fun `invalid input does not use up the session`() {
        start()
        assertEquals(400, post("not json").status)
        assertEquals(400, post("""{"provider":"webdav","url":"dav.jianguoyun.com","username":"me","password":""}""").status)
        assertEquals(400, post("""{"provider":"gist","token":"has space"}""").status)
        assertEquals(400, post("""{"provider":"dropbox","token":"x"}""").status)
        assertTrue(submitted.isEmpty())
        assertEquals(202, post("""{"provider":"gitee","token":"abc","remote":"https://gitee.com/u/codes/xyz"}""").status)
        assertEquals("xyz", submitted.single().account.remoteId)
        assertEquals("abc", submitted.single().credentials.token)
    }

    @Test
    fun `bodies over 16 KB are refused`() {
        start()
        val padding = "x".repeat(SyncSetupRoute.MAX_BODY_BYTES)
        assertEquals(413, post("""{"provider":"gist","token":"t","remote":"$padding"}""").status)
        val big = tmp.newFile("upload.bin").apply { writeBytes(ByteArray(10)) }
        assertEquals(413, post(null, bodyFile = big).status)
        assertTrue(submitted.isEmpty())
    }

    @Test
    fun `sessions expire after 10 minutes`() {
        val s = start()
        now += SyncSetupRoute.SESSION_MILLIS - 1000
        assertEquals(1L, s.remainingSeconds())
        assertEquals(200, get("/sync").status)
        now += 1000
        assertTrue(s.isExpired())
        assertEquals(410, get("/sync").status)
        // 过期以后会话就没了
        assertNull(route.current)
        assertEquals(404, post(webDav).status)
        assertTrue(submitted.isEmpty())
    }

    @Test
    fun `stopping a newer session is not affected by an older one`() {
        val old = start()
        val newer = start()
        route.stop(old)
        assertNotNull(route.current)
        route.stop(newer)
        assertNull(route.current)
    }

    @Test
    fun `theme colors are validated before they reach the page`() {
        start(SyncSetupTheme(primary = "red;}</style><script>alert(1)</script>", background = "#102030"))
        val html = get("/sync").text()
        assertTrue(html.contains("--bg:#102030"))
        assertTrue(html.contains("--primary:${SyncSetupTheme().primary}"))
        assertFalse(html.contains("alert(1)"))
    }
}
