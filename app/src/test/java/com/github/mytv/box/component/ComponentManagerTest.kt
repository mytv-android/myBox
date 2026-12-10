package com.github.mytv.box.component

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 运行组件的下载、SHA-256 校验、安装、更新与删除（本地 HTTP 服务充当 GitHub Releases）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ComponentManagerTest {
    private val abi = "x86_64"
    private val bt = RuntimeComponent.Torrent
    private val js = RuntimeComponent.QuickJs
    private val json = Json { encodeDefaults = true }

    private lateinit var app: Application
    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private val files = mutableMapOf<String, ByteArray>()
    private var manifest = ComponentsManifest(schema = ComponentsManifest.SCHEMA)

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        File(app.filesDir, "components").deleteRecursively()
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val name = request.url.pathSegments.last()
                val body = if (name == "components.json") json.encodeToString(ComponentsManifest.serializer(), manifest).toByteArray() else files[name]
                return if (body == null) MockResponse.Builder().code(404).build() else MockResponse.Builder().body(Buffer().write(body)).build()
            }
        }
        server.start()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
        File(app.filesDir, "components").walkBottomUp().forEach { it.setWritable(true); it.delete() }
    }

    private fun manager() = ComponentManager(app, OkHttpClient(), scope, server.url("/components/").toString(), abi)

    /** 发布一个组件：APK 里放 lib/<abi>/ 下的 .so。 */
    private fun publish(c: RuntimeComponent, revision: Int, lib: String, sha256: String? = null) {
        val name = "${c.key}-${c.compat}-r$revision-$abi.apk"
        val bytes = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry("lib/$abi/$lib"))
                zip.write("r$revision".toByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("lib/arm64-v8a/$lib"))
                zip.write("arm".toByteArray())
                zip.closeEntry()
            }
        }.toByteArray()
        files[name] = bytes
        val file = ComponentFile(name, bytes.size.toLong(), sha256 ?: ComponentVerifier.sha256(bytes))
        manifest = manifest.copy(components = manifest.components + ComponentRelease(c.key, c.compat, revision, "v$revision", mapOf(abi to file)))
    }

    @Test fun `第一次用到时下载、校验并解压本机 ABI 的原生库`() {
        publish(bt, 1, "libtorrent4j.so")
        val m = manager()
        val lib = m.libraryBlocking(bt, "libtorrent4j.so")
        assertEquals("r1", lib.readText())
        assertEquals(File(app.filesDir, "components/torrent/${bt.compat}-r1-$abi/lib/libtorrent4j.so"), lib)
        assertTrue(m.isLoaded(bt))
        assertEquals(1, m.current(bt)?.record?.revision)
        // 再次用到不再下载
        val requests = server.requestCount
        m.libraryBlocking(bt, "libtorrent4j.so")
        assertEquals(requests, server.requestCount)
        // 重启后从 installed.json 读回
        assertEquals(1, manager().current(bt)?.record?.revision)
    }

    @Test fun `SHA-256 与清单不一致时不安装`() {
        publish(bt, 1, "libtorrent4j.so", sha256 = "0".repeat(64))
        val m = manager()
        val e = assertThrows(ComponentException::class.java) { m.ensureBlocking(bt) }
        assertTrue(e.message!!, "SHA-256" in e.message!!)
        assertNull(m.current(bt))
        assertTrue(m.activity.value[bt] is ComponentTask.Failed)
        assertFalse(File(app.filesDir, "components/torrent/${bt.compat}-r1-$abi").exists())
    }

    @Test fun `清单里没有本机 ABI 时提示`() {
        manifest = manifest.copy(components = listOf(ComponentRelease(bt.key, bt.compat, 1, files = mapOf("arm64-v8a" to ComponentFile("x.apk", 1, "00")))))
        val e = assertThrows(ComponentException::class.java) { manager().ensureBlocking(bt) }
        assertTrue(e.message!!, abi in e.message!!)
    }

    @Test fun `更新到新 revision 后删掉旧版本目录`() {
        publish(js, 1, "libquickjs-android-wrapper.so")
        val m = manager()
        m.ensureBlocking(js)
        publish(js, 2, "libquickjs-android-wrapper.so")
        runBlocking { m.refresh().getOrThrow() }
        assertTrue(m.status.value.first { it.component == js }.updateAvailable)
        val files = m.installBlocking(js, update = true)
        assertEquals(2, files.record.revision)
        assertEquals("r2", File(files.libDir, "libquickjs-android-wrapper.so").readText())
        assertEquals(listOf("${js.compat}-r2-$abi"), File(app.filesDir, "components/quickjs").list()!!.toList())
    }

    @Test fun `正在使用的组件不能删除，没用的可以`() {
        publish(bt, 1, "libtorrent4j.so")
        publish(js, 1, "libquickjs-android-wrapper.so")
        val m = manager()
        m.libraryBlocking(bt, "libtorrent4j.so")
        m.ensureBlocking(js)
        runBlocking {
            assertFalse(m.delete(bt))
            assertTrue(m.delete(js))
        }
        assertNotNull(m.current(bt))
        assertNull(m.current(js))
        assertFalse(File(app.filesDir, "components/quickjs").exists())
    }
}
