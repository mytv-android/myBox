package com.github.mytv.box.remote

import com.github.mytv.box.remote.control.LanGate
import com.github.mytv.box.remote.drives.DriveAccount
import com.github.mytv.box.remote.drives.DriveAccountRoutes
import com.github.mytv.box.remote.drives.DriveAccountStore
import com.github.mytv.box.server.LocalHttpServer
import com.github.mytv.box.tvbox.LocalEndpoint
import com.github.mytv.box.tvbox.LocalRequest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class DriveAccountRoutesTest {
    private val client = OkHttpClient()
    private lateinit var server: LocalHttpServer
    private val saved = CopyOnWriteArrayList<Pair<DriveAccount, Boolean>>()
    private var deleted = ""
    private val json = Json { ignoreUnknownKeys = true }

    private val store = object : DriveAccountStore {
        override fun list() = listOf(
            DriveAccount(
                id = "d1", type = "smb", name = "NAS", summary = "192.168.1.10，用户 lin",
                host = "192.168.1.10", port = 445, share = "影视", username = "lin",
                hasPassword = true, password = "secret",
            ),
        )

        override fun save(account: DriveAccount, keepPassword: Boolean): String {
            saved += account to keepPassword
            return account.id.ifEmpty { "new1" }
        }

        override fun test(account: DriveAccount, keepPassword: Boolean): String = "连接成功，找到 2 个共享：影视、备份"

        override fun delete(id: String) { deleted = id }
    }

    @Before
    fun setUp() {
        server = LocalHttpServer(preferredPort = 0)
        server.start()
        DriveAccountRoutes(store, LanGate { true }).routes.forEach(server::register)
    }

    @After
    fun tearDown() = server.stop()

    private fun url(path: String) = LocalEndpoint.baseUrl() + path

    @Serializable
    private data class ListResponse(val drives: List<DriveAccount>)

    private fun post(path: String, params: Map<String, String>): Pair<Int, String> {
        val form = FormBody.Builder().apply { params.forEach { (k, v) -> add(k, v) } }.build()
        return client.newCall(Request.Builder().url(url(path)).post(form).build()).execute().use { it.code to it.body.string() }
    }

    @Test
    fun `list never leaks the password`() {
        val list = client.newCall(Request.Builder().url(url("/drives")).build()).execute().use {
            assertEquals(200, it.code)
            json.decodeFromString(ListResponse.serializer(), it.body.string())
        }
        assertEquals(1, list.drives.size)
        assertEquals("d1", list.drives.single().id)
        assertEquals("", list.drives.single().password)
        assertTrue(list.drives.single().hasPassword)
    }

    @Test
    fun `save keeps an existing password when the field is blank`() {
        val (code, body) = post("/drive/save", mapOf("id" to "d1", "type" to "smb", "host" to "192.168.1.10", "share" to "影视", "username" to "lin", "password" to ""))
        assertEquals(200, code)
        assertTrue(body.contains("\"id\":\"d1\""))
        assertEquals("", saved.single().first.password)
        assertTrue(saved.single().second)

        post("/drive/save", mapOf("id" to "d1", "type" to "smb", "host" to "192.168.1.10", "share" to "影视", "password" to "", "clearPassword" to "1"))
        assertFalse(saved.last().second)
    }

    @Test
    fun `new webdav is accepted and smb needs a share`() {
        val (code, body) = post("/drive/save", mapOf("type" to "webdav", "url" to "http://192.168.1.10:5244/dav/", "username" to "lin", "password" to "pw"))
        assertEquals(200, code)
        assertTrue(body.contains("new1"))
        assertEquals("webdav", saved.last().first.type)
        assertEquals("pw", saved.last().first.password)
        assertFalse(saved.last().second)

        val (badCode, badBody) = post("/drive/save", mapOf("type" to "smb", "host" to "192.168.1.10"))
        assertEquals(400, badCode)
        assertTrue(badBody.contains("共享名"))
    }

    @Test
    fun `test connection and delete`() {
        val (code, body) = post("/drive/test", mapOf("type" to "smb", "host" to "192.168.1.10"))
        assertEquals(200, code)
        assertTrue(body.contains("找到 2 个共享"))
        post("/drive/delete", mapOf("id" to "d1"))
        assertEquals("d1", deleted)
    }

    @Test
    fun `lan gate blocks the routes`() {
        val routes = DriveAccountRoutes(store, LanGate { false }).routes
        val save = routes.first { it.prefix == "/drive/save" }
        val response = save.handle(LocalRequest("POST", "/drive/save", mapOf("type" to "smb", "host" to "1.2.3.4", "share" to "x"), emptyMap(), remoteAddress = "192.168.1.9"))
        assertEquals(403, response!!.status)
        assertTrue(saved.isEmpty())
    }
}
