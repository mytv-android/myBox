package com.github.mytv.box.remote

import com.github.mytv.box.remote.control.LanGate
import com.github.mytv.box.remote.control.RemoteSender
import com.github.mytv.box.remote.files.FileListing
import com.github.mytv.box.remote.files.FileRoutes
import com.github.mytv.box.remote.files.MultipartPart
import com.github.mytv.box.remote.files.MultipartReader
import com.github.mytv.box.server.LocalHttpServer
import com.github.mytv.box.tvbox.LocalEndpoint
import com.github.mytv.box.tvbox.LocalFiles
import com.github.mytv.box.tvbox.LocalRequest
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random

class FileRoutesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val client = OkHttpClient()
    private lateinit var server: LocalHttpServer
    private lateinit var root: File
    private val received = CopyOnWriteArrayList<Pair<File, RemoteSender>>()
    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setUp() {
        root = tmp.newFolder("storage")
        File(root, "Download").mkdirs()
        File(root, "Download/家用精选.json").writeText("{\"sites\":[]}")
        server = LocalHttpServer(preferredPort = 0)
        server.start()
        FileRoutes({ root }, LanGate { true }) { f, s -> received += f to s }.routes.forEach(server::register)
    }

    @After
    fun tearDown() = server.stop()

    private fun url(path: String) = LocalEndpoint.baseUrl() + path
    private fun enc(path: String) = "/file/" + path.replace('\\', '/').trimStart('/').split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    @Test
    fun `listing, upload, new folder and delete`() {
        val top = client.newCall(Request.Builder().url(url("/file")).build()).execute().use { json.decodeFromString(FileListing.serializer(), it.body.string()) }
        assertEquals(root.canonicalPath, top.root)
        assertNull(top.parent)
        assertEquals(listOf("Download"), top.files.map { it.name })
        val download = top.files.single().path

        // 上传：字段名带 files- 前缀，名字里有中文与空格，内容大于解析缓冲区
        val big = Random(1).nextBytes(300_000)
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("path", download)
            .addFormDataPart("files-0", "北纬零度 zh-CN.ass", "字幕".toByteArray().toRequestBody("text/plain".toMediaType()))
            .addFormDataPart("files-1", "home.mp4", big.toRequestBody("video/mp4".toMediaType()))
            .build()
        client.newCall(Request.Builder().url(url("/upload")).header(RemoteSender.HEADER_NAME, "%E6%9E%97").post(body).build()).execute().use {
            assertEquals(it.body.string(), 200, it.code)
        }
        assertEquals("字幕", File(download, "北纬零度 zh-CN.ass").readText())
        assertArrayEquals(big, File(download, "home.mp4").readBytes())
        assertEquals(listOf("北纬零度 zh-CN.ass", "home.mp4"), received.map { it.first.name })
        assertEquals("林", received.first().second.name)

        // 同名再传一次：自动改名
        client.newCall(Request.Builder().url(url("/upload?path=" + URLEncoder.encode(download, "UTF-8")))
            .post(MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("files-0", "home.mp4", "x".toRequestBody()).build()).build())
            .execute().use { assertEquals(200, it.code) }
        assertTrue(File(download, "home (1).mp4").exists())

        // 读文件支持 Range
        client.newCall(Request.Builder().url(url(enc(File(download, "home.mp4").path))).header("Range", "bytes=10-19").build()).execute().use {
            assertEquals(206, it.code)
            assertArrayEquals(big.copyOfRange(10, 20), it.body.bytes())
        }

        post("/newFolder", mapOf("path" to download, "name" to "字幕"))
        assertTrue(File(download, "字幕").isDirectory)
        post("/delFile", mapOf("path" to File(download, "home (1).mp4").path))
        assertFalse(File(download, "home (1).mp4").exists())
        post("/delFolder", mapOf("path" to File(download, "字幕").path))
        assertFalse(File(download, "字幕").exists())

        val list = client.newCall(Request.Builder().url(url(enc(download))).build()).execute().use { json.decodeFromString(FileListing.serializer(), it.body.string()) }
        assertEquals(root.canonicalPath, list.parent)
        assertEquals(listOf("home.mp4", "北纬零度 zh-CN.ass", "家用精选.json").sorted(), list.files.map { it.name }.sorted())
    }

    private fun post(path: String, params: Map<String, String>) {
        val form = FormBody.Builder().apply { params.forEach { (k, v) -> add(k, v) } }.build()
        client.newCall(Request.Builder().url(url(path)).post(form).build()).execute().use { assertEquals(it.body.string(), 200, it.code) }
    }

    @Test
    fun `lan requests cannot leave the root but loopback can`() {
        val routes = FileRoutes({ root }, LanGate { true }).routes
        val browse = routes.first { it.prefix == "/file" }
        val outside = tmp.newFile("secret.txt").apply { writeText("s") }
        val lan = LocalRequest("GET", "/file/" + outside.path.replace('\\', '/'), emptyMap(), emptyMap(), remoteAddress = "192.168.1.9")
        assertEquals(403, browse.handle(lan)!!.status)
        val traversal = lan.copy(path = "/file/" + File(root, "../secret.txt").path.replace('\\', '/'))
        assertEquals(403, browse.handle(traversal)!!.status)
        assertEquals(200, browse.handle(lan.copy(remoteAddress = "127.0.0.1"))!!.status)
        val del = routes.first { it.prefix == "/delFile" }
        assertEquals(403, del.handle(LocalRequest("POST", "/delFile", mapOf("path" to outside.path), emptyMap(), remoteAddress = "10.0.0.2"))!!.status)
        assertTrue(outside.exists())
        assertEquals(403, del.handle(LocalRequest("POST", "/delFile", mapOf("path" to root.path), emptyMap(), remoteAddress = "10.0.0.2"))!!.status)
    }

    @Test
    fun `multipart reader handles boundary-like content and preamble`() {
        val boundary = "----b0und"
        val tricky = "line\r\n------b0un not the end\r\n--\r\n------b0unX".toByteArray()
        val body = ("preamble\r\n--$boundary\r\n" +
            "Content-Disposition: form-data; name=\"path\"\r\n\r\n/x/y\r\n" +
            "--$boundary\r\n" +
            "Content-Disposition: form-data; name=\"files-0\"; filename=\"C:\\\\fake\\\\a \\\"b\\\".txt\"\r\n" +
            "Content-Type: text/plain\r\n\r\n").toByteArray() + tricky + "\r\n--$boundary--\r\nepilogue".toByteArray()
        val reader = MultipartReader(ByteArrayInputStream(body), boundary)
        val p1 = reader.next()!!
        assertEquals("path", p1.name)
        assertNull(p1.fileName)
        assertEquals("/x/y", p1.body.readBytes().toString(Charsets.UTF_8))
        val p2 = reader.next()!!
        assertEquals("files-0", p2.name)
        assertEquals("a \"b\".txt", p2.fileName)
        assertArrayEquals(tricky, p2.body.readBytes())
        assertNull(reader.next())
    }

    @Test
    fun `disposition with rfc5987 filename`() {
        val d = MultipartPart.parseDisposition("form-data; name=\"f\"; filename=\"x.ass\"; filename*=UTF-8''%E5%8C%97.ass")
        assertEquals("f", d["name"])
        val part = MultipartPart(mapOf("content-disposition" to "form-data; name=\"f\"; filename*=UTF-8''%E5%8C%97.ass"), ByteArrayInputStream(ByteArray(0)))
        assertEquals("北.ass", part.fileName)
        assertEquals("----x", MultipartReader.boundary("multipart/form-data; boundary=\"----x\""))
        assertNull(MultipartReader.boundary("application/json"))
    }

    @Test
    fun `names are sanitized and made unique`() {
        assertEquals("a_b.txt", FileRoutes.sanitize("..\\..\\a:b.txt"))
        val dir = tmp.newFolder("u")
        File(dir, "a.txt").writeText("1")
        assertEquals("a (1).txt", FileRoutes.uniqueFile(dir, "a.txt").name)
        assertEquals("b", FileRoutes.uniqueFile(dir, "b").name)
    }

    @Test
    fun `file paths are also accepted relative to the shared storage root`() {
        File(root, "TVBoxRel").mkdirs()
        File(root, "TVBoxRel/cookie.txt").writeText("abc")
        LocalFiles.sharedRoot = root.canonicalPath
        try {
            val browse = FileRoutes({ root }, LanGate { true }).routes.first { it.prefix == "/file" }
            fun status(path: String, from: String) = browse.handle(LocalRequest("GET", path, emptyMap(), emptyMap(), remoteAddress = from))!!.status
            assertEquals(200, status("/file/TVBoxRel/cookie.txt", "127.0.0.1"))
            assertEquals(404, status("/file/TVBoxRel/none.txt", "127.0.0.1"))
            // 局域网请求仍然出不了根目录
            assertEquals(403, status("/file/TVBoxRel/../../secret.txt", "192.168.1.9"))
        } finally {
            LocalFiles.sharedRoot = null
        }
    }
}
