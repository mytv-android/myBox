package com.github.mytv.box.sync

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/** 三种后端对着 MockWebServer：WebDAV 的 If-Match / 412 重试、Gist 新建、Gitee 写之前重读。 */
class SyncBackendsTest {
    private val server = MockWebServer()
    private val http = OkHttpClient()

    @Before fun start() = server.start()

    @After fun stop() = server.close()

    private fun take(): RecordedRequest = server.takeRequest(5, TimeUnit.SECONDS) ?: error("没有收到请求")

    private fun ok(body: String = "", code: Int = 200, etag: String? = null): MockResponse =
        MockResponse.Builder().code(code).body(body).apply { if (etag != null) addHeader("ETag", etag) }.build()

    private suspend fun expectFailure(kind: SyncFailure, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: SyncException) {
            assertEquals(kind, e.kind)
            return
        }
        fail("应该抛出 $kind")
    }

    // ---------------------------------------------------------------------------------- WebDAV

    private fun webDav() = WebDavSyncBackend(
        SyncAccount("webdav", url = server.url("/dav/").toString(), username = "me", directory = "myBox"),
        "app-pass", http,
    )

    @Test
    fun `webdav creates the folder and the file with If-None-Match when nothing is there`() = runTest {
        server.enqueue(ok(code = 404))
        server.enqueue(ok(code = 201))
        server.enqueue(ok(code = 201, etag = "\"e1\""))
        val backend = webDav()

        assertNull(backend.read())
        val written = backend.write("{\"app\":\"myBox\"}", null)
        assertEquals("\"e1\"", written.revision)

        val get = take()
        assertEquals("GET", get.method)
        assertEquals("/dav/myBox/mybox-sync.json", get.url.encodedPath)
        val mkcol = take()
        assertEquals("MKCOL", mkcol.method)
        assertEquals("/dav/myBox/", mkcol.url.encodedPath)
        val put = take()
        assertEquals("PUT", put.method)
        assertEquals("*", put.headers["If-None-Match"])
        assertEquals("{\"app\":\"myBox\"}", put.body!!.utf8())
    }

    @Test
    fun `webdav 412 makes the loop read again, merge again and write with the new ETag`() = runTest {
        server.enqueue(ok("one", etag = "\"a\""))
        server.enqueue(ok(code = 412))
        server.enqueue(ok("two", etag = "\"b\""))
        server.enqueue(ok(code = 204, etag = "\"c\""))
        val seen = ArrayList<String>()

        val result = readMergeWrite(webDav(), maxRounds = 3) { remote ->
            seen += remote!!.content
            SyncStep.Upload("merged:" + remote.content) { it }
        }
        assertEquals(listOf("one", "two"), seen)
        assertEquals("\"c\"", result.revision)

        assertEquals("GET", take().method)
        val firstPut = take()
        assertEquals("\"a\"", firstPut.headers["If-Match"])
        assertEquals("merged:one", firstPut.body!!.utf8())
        assertEquals("GET", take().method)
        val secondPut = take()
        assertEquals("\"b\"", secondPut.headers["If-Match"])
        assertEquals("merged:two", secondPut.body!!.utf8())
    }

    @Test
    fun `webdav gives up after the last round`() = runTest {
        repeat(3) {
            server.enqueue(ok("x", etag = "\"$it\""))
            server.enqueue(ok(code = 412))
        }
        expectFailure(SyncFailure.Precondition) {
            readMergeWrite<RemoteFile>(webDav(), maxRounds = 3) { SyncStep.Upload("y") { it } }
        }
        assertEquals(6, server.requestCount)
    }

    @Test
    fun `webdav without ETag compares content hashes before writing`() = runTest {
        server.enqueue(ok("v1"))
        val backend = webDav()
        val remote = backend.read()!!
        assertEquals(WebDavSyncBackend.hashRevision("v1"), remote.revision)

        // 没变：照常写；PUT 没回 ETag 时补一次 HEAD
        server.enqueue(ok("v1"))
        server.enqueue(ok(code = 201))
        server.enqueue(ok(code = 200))
        assertEquals(WebDavSyncBackend.hashRevision("v2"), backend.write("v2", remote).revision)

        // 变了：不写，交给调用方重新合并
        server.enqueue(ok("changed by tv"))
        expectFailure(SyncFailure.Precondition) { backend.write("v3", remote) }
        assertEquals(5, server.requestCount)
    }

    @Test
    fun `webdav wrong password is an auth failure`() = runTest {
        server.enqueue(ok(code = 401))
        expectFailure(SyncFailure.Auth) { webDav().read() }
    }

    // ---------------------------------------------------------------------------------- Gist

    private fun gist(id: String = "") = GistSyncBackend("ghp_token", id, http, server.url("/"))

    private fun gistJson(id: String, content: String, version: String) =
        """{"id":"$id","updated_at":"2026-12-09T10:00:00Z","files":{"mybox-sync.json":{"content":${Json.encodeToString(String.serializer(), content)},"truncated":false}},"history":[{"version":"$version"}]}"""

    @Test
    fun `gist creates a private gist when none exists`() = runTest {
        server.enqueue(ok("[]"))
        server.enqueue(ok(gistJson("g1", "doc", "v1"), code = 201))
        val backend = gist()

        assertNull(backend.read())
        val created = backend.write("doc", null)
        assertEquals(RemoteFile("g1", "doc", "v1"), created)

        val list = take()
        assertEquals("/gists", list.url.encodedPath)
        assertEquals("100", list.url.queryParameter("per_page"))
        assertEquals("Bearer ghp_token", list.headers["Authorization"])
        val post = take()
        assertEquals("POST", post.method)
        assertEquals("/gists", post.url.encodedPath)
        val payload = Json.parseToJsonElement(post.body!!.utf8()).jsonObject
        assertEquals(false, payload["public"]!!.jsonPrimitive.boolean)
        assertEquals("doc", payload["files"]!!.jsonObject["mybox-sync.json"]!!.jsonObject["content"]!!.jsonPrimitive.content)
    }

    @Test
    fun `gist finds the existing gist and checks the version before patching`() = runTest {
        server.enqueue(ok("""[{"id":"other","files":{"notes.md":{}}},{"id":"g9","files":{"mybox-sync.json":{}}}]"""))
        server.enqueue(ok(gistJson("g9", "a", "v1")))
        val backend = gist()
        val remote = backend.read()!!
        assertEquals("g9", remote.id)

        server.enqueue(ok(gistJson("g9", "a", "v1")))
        server.enqueue(ok(gistJson("g9", "b", "v2")))
        assertEquals("v2", backend.write("b", remote).revision)
        take(); take(); take()
        val patch = take()
        assertEquals("PATCH", patch.method)
        assertEquals("/gists/g9", patch.url.encodedPath)

        // 别的设备先写了：版本对不上就不写
        server.enqueue(ok(gistJson("g9", "c", "v3")))
        expectFailure(SyncFailure.Precondition) { backend.write("d", remote.copy(revision = "v2")) }
        assertEquals(5, server.requestCount)
    }

    // ---------------------------------------------------------------------------------- Gitee

    private fun gitee(id: String = "") = GiteeSyncBackend("gitee_tk", id, http, server.url("/api/v5"))

    private fun giteeJson(id: String, content: String, at: String = "2026-12-09T18:00:00+08:00") =
        """{"id":"$id","updated_at":"$at","files":{"mybox-sync.json":{"content":${Json.encodeToString(String.serializer(), content)}}}}"""

    @Test
    fun `gitee re-reads before writing and puts the token in the body`() = runTest {
        server.enqueue(ok(giteeJson("s1", "a")))
        val backend = gitee("s1")
        val remote = backend.read()!!
        assertEquals(GiteeSyncBackend.giteeRevision("2026-12-09T18:00:00+08:00", "a"), remote.revision)
        val get = take()
        assertEquals("/api/v5/gists/s1", get.url.encodedPath)
        assertEquals("gitee_tk", get.url.queryParameter("access_token"))

        server.enqueue(ok(giteeJson("s1", "a")))
        server.enqueue(ok(giteeJson("s1", "b", "2026-12-09T18:00:01+08:00")))
        val written = backend.write("b", remote)
        assertEquals(GiteeSyncBackend.giteeRevision("2026-12-09T18:00:01+08:00", "b"), written.revision)
        assertEquals("GET", take().method)
        val patch = take()
        assertEquals("PATCH", patch.method)
        val payload = Json.parseToJsonElement(patch.body!!.utf8()).jsonObject
        assertEquals("gitee_tk", payload["access_token"]!!.jsonPrimitive.content)
        assertNull(patch.url.queryParameter("access_token"))
    }

    @Test
    fun `gitee notices a change within the same second through the content hash`() = runTest {
        server.enqueue(ok(giteeJson("s1", "a")))
        val backend = gitee("s1")
        val remote = backend.read()!!
        // 同一秒里被别的设备改了：updated_at 一样，内容不一样
        server.enqueue(ok(giteeJson("s1", "a-from-tv")))
        expectFailure(SyncFailure.Precondition) { backend.write("b", remote) }
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `gitee creates a snippet when there is none`() = runTest {
        server.enqueue(ok("[]"))
        server.enqueue(ok(giteeJson("new1", "doc"), code = 201))
        val backend = gitee()
        assertNull(backend.read())
        assertEquals("new1", backend.write("doc", null).id)
        take()
        val post = take()
        assertEquals("POST", post.method)
        val payload = Json.parseToJsonElement(post.body!!.utf8()).jsonObject
        assertEquals("gitee_tk", payload["access_token"]!!.jsonPrimitive.content)
        assertTrue(payload["files"]!!.jsonObject.containsKey("mybox-sync.json"))
    }

    @Test
    fun `revoked tokens are auth failures`() = runTest {
        server.enqueue(ok("""{"message":"Bad credentials"}""", code = 401))
        expectFailure(SyncFailure.Auth) { gist("g1").read() }
    }
}
