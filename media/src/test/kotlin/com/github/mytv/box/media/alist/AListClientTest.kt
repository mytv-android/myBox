package com.github.mytv.box.media.alist

import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.RouteDispatcher
import com.github.mytv.box.media.TestHttp
import com.github.mytv.box.media.TestHttp.json
import com.github.mytv.box.media.bodyText
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class AListClientTest {

    private val server = MockWebServer()
    private lateinit var dispatcher: RouteDispatcher
    private var guestDisabled = false

    @Before
    fun setUp() {
        dispatcher = RouteDispatcher { r ->
            val body = runCatching { Json.parseToJsonElement(r.bodyText()).jsonObject }.getOrNull()
            val authed = r.headers["Authorization"] == "tok-1"
            when (r.url.encodedPath) {
                "/api/public/settings" -> json("""{"code":200,"message":"success","data":{"version":"v3.40.0"}}""")
                "/api/auth/login" -> json("""{"code":200,"message":"success","data":{"token":"tok-1"}}""")
                "/api/fs/list" -> when {
                    guestDisabled && !authed -> json("""{"code":401,"message":"Guest user is disabled, login please","data":null}""")
                    body!!["path"]!!.jsonPrimitive.content == "/私密" && body["password"]!!.jsonPrimitive.content != "1234" ->
                        json("""{"code":403,"message":"password is incorrect or you have no permission","data":null}""")
                    else -> {
                        val page = body["page"]!!.jsonPrimitive.int
                        val per = body["per_page"]!!.jsonPrimitive.int
                        val total = 503
                        val start = (page - 1) * per
                        val items = (start until minOf(total, start + per)).joinToString(",") { i ->
                            if (i == 0) """{"name":"Season 1","size":0,"is_dir":true,"modified":"2025-12-01T08:00:00+08:00"}"""
                            else """{"name":"E$i.mkv","size":${1000 + i},"is_dir":false,"modified":"2025-12-01T08:00:00.123+08:00","sign":"s$i","thumb":"","type":2}"""
                        }
                        json("""{"code":200,"message":"success","data":{"content":[$items],"total":$total,"readme":"","write":false,"provider":"Local"}}""")
                    }
                }
                "/api/fs/get" -> json(
                    """{"code":200,"message":"success","data":{"name":"E1.mkv","size":1001,"is_dir":false,"modified":"2025-12-01T08:00:00+08:00",
                       "sign":"abc","raw_url":"https://cdn.aliyundrive.net/xyz?sig=1","provider":"AliyundriveOpen"}}""",
                )
                else -> null
            }
        }
        server.dispatcher = dispatcher
        server.start()
    }

    @After
    fun tearDown() = server.close()

    private fun drive(login: AListLogin? = null, params: List<AListPathPassword> = emptyList(), path: String = "") =
        AListDrive(name = "家", server = server.url("/").toString(), version = 3, path = path, login = login, params = params)

    @Test
    fun listPagesThrough() = runBlocking {
        val client = AListClient(drive(path = "/影视"), TestHttp.client)
        val listing = client.list("/")
        assertEquals(503, listing.entries.size)
        assertFalse(listing.truncated)
        val dir = listing.entries[0]
        assertTrue(dir.isDirectory)
        assertEquals("/Season 1", dir.path)
        val file = listing.entries[1]
        assertEquals("/E1.mkv", file.path)
        assertEquals(1001L, file.size)
        assertEquals("s1", file.extra["sign"])
        assertEquals(java.time.OffsetDateTime.parse("2025-12-01T08:00:00.123+08:00").toInstant().toEpochMilli(), file.modified)
        val pages = dispatcher.requests.filter { it.url.encodedPath == "/api/fs/list" }
        assertEquals(2, pages.size)
        assertEquals("/影视", Json.parseToJsonElement(pages[0].bodyText()).jsonObject["path"]!!.jsonPrimitive.content)
    }

    @Test
    fun listTruncatesAtLimit() = runBlocking {
        val client = AListClient(drive(), TestHttp.client)
        val listing = client.list("/", maxEntries = 100)
        assertEquals(100, listing.entries.size)
        assertTrue(listing.truncated)
    }

    @Test
    fun guestDisabledLogsInAndRetries() = runBlocking {
        guestDisabled = true
        var saved: String? = null
        val client = AListClient(drive(login = AListLogin("admin", "pw")), TestHttp.client) { saved = it }
        val listing = client.list("/")
        assertEquals(503, listing.entries.size)
        assertEquals("tok-1", saved)
        assertEquals("tok-1", client.token)
        val login = dispatcher.find("POST", "/api/auth/login")!!
        assertEquals("admin", Json.parseToJsonElement(login.bodyText()).jsonObject["username"]!!.jsonPrimitive.content)
    }

    @Test
    fun guestDisabledWithoutAccountIsUnauthorized() = runBlocking {
        guestDisabled = true
        try {
            AListClient(drive(), TestHttp.client).list("/")
            fail()
        } catch (e: MediaException) {
            assertEquals(MediaErrorKind.Unauthorized, e.kind)
        }
    }

    @Test
    fun folderPassword() = runBlocking {
        val noPass = AListClient(drive(), TestHttp.client)
        try {
            noPass.list("/私密")
            fail()
        } catch (e: MediaException) {
            assertEquals(MediaErrorKind.PasswordRequired, e.kind)
        }
        // 配置里的目录密码，按最长匹配
        val configured = AListClient(drive(params = listOf(AListPathPassword("/", "x"), AListPathPassword("/私密", "1234"))), TestHttp.client)
        assertEquals("1234", configured.passwordFor("/私密/子目录"))
        assertEquals("x", configured.passwordFor("/公开"))
        assertEquals(503, configured.list("/私密").entries.size)
        // 运行时输入的密码
        noPass.setPassword("/私密", "1234")
        assertEquals(503, noPass.list("/私密").entries.size)
    }

    @Test
    fun playableUsesRawUrl() = runBlocking {
        val client = AListClient(drive(), TestHttp.client)
        val p = client.playable("/E1.mkv")
        assertEquals("https://cdn.aliyundrive.net/xyz?sig=1", p.url)
        assertEquals("video/x-matroska", p.mimeType)
        assertEquals(server.url("/d/%E7%94%B5%E5%BD%B1/a%20b.mkv").toString() + "?sign=s", client.downloadUrl("/电影/a b.mkv", "s"))
    }

    @Test
    fun serverPathBecomesRoot() {
        val client = AListClient(AListDrive(server = "http://alist.example.com/阿里分享"), TestHttp.client)
        assertEquals("/阿里分享", client.rootPath)
        assertEquals("/阿里分享/电影", client.alistPath("/电影"))
        assertEquals("http://alist.example.com/", client.host.toString())
    }
}
