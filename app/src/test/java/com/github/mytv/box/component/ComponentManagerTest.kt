package com.github.mytv.box.component

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import com.github.mytv.box.data.MirrorKind
import com.github.mytv.box.data.MirrorRoute
import com.github.mytv.box.data.TIER_FAST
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
import java.io.IOException
import java.security.cert.CertPathValidatorException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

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
    /** 本地服务收到的请求路径，按顺序记录：用来确认下载走了哪条线路。 */
    private val requestPaths = mutableListOf<String>()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        File(app.filesDir, "components").deleteRecursively()
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requestPaths += request.url.encodedPath
                // /blocked/ 模拟被劫持、证书链校验失败的线路
                if (request.url.encodedPath.startsWith("/blocked/")) return MockResponse.Builder().code(404).build()
                val name = request.url.pathSegments.last()
                // /tampered/ 模拟返回 200 但内容被改过的镜像（大小对得上，只有 SHA-256 能发现）
                if (request.url.encodedPath.startsWith("/tampered/")) {
                    val real = files.getValue(name)
                    val tampered = real.copyOf().also { it[0] = (it[0] + 1).toByte() }
                    return MockResponse.Builder().body(Buffer().write(tampered)).build()
                }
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
    private fun publish(c: RuntimeComponent, revision: Int, lib: String, sha256: String? = null): String {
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
        return name
    }

    private fun route(id: String, prefix: String) = MirrorRoute(id, id, prefix, MirrorKind.PREFIX, proxiesApi = false, tier = TIER_FAST)

    /** 直连/被拦截的线路失败后继续换镜像线路；镜像优先的顺序由 [ComponentManager] 决定。 */
    @Test fun `线路失败时继续用镜像地址下载`() {
        val name = publish(bt, 1, "libtorrent4j.so")
        val m = ComponentManager(
            app, OkHttpClient(), scope, server.url("/components/").toString(), abi,
            mirrorRoutes = { target ->
                if (target.endsWith(".apk")) {
                    listOf(route("blocked", server.url("/blocked/").toString()), route("mirror", server.url("/mirror/").toString()))
                } else {
                    emptyList()
                }
            },
        )
        val files = m.ensureBlocking(bt)
        assertEquals("r1", File(files.libDir, "libtorrent4j.so").readText())
        assertTrue(requestPaths.toString(), requestPaths.any { it.startsWith("/mirror/") && it.endsWith(name) })
        assertFalse(requestPaths.toString(), requestPaths.any { it == "/components/$name" })
    }

    /** 镜像返回 200 的错误页时不能当成组件装上，要换下一条线路。 */
    @Test fun `镜像内容校验不过时换下一条线路`() {
        val name = publish(bt, 1, "libtorrent4j.so")
        val m = ComponentManager(
            app, OkHttpClient(), scope, server.url("/components/").toString(), abi,
            mirrorRoutes = { target ->
                if (target.endsWith(".apk")) {
                    listOf(route("tampered", server.url("/tampered/").toString()), route("mirror", server.url("/mirror/").toString()))
                } else {
                    emptyList()
                }
            },
        )
        val files = m.ensureBlocking(bt)
        assertEquals("r1", File(files.libDir, "libtorrent4j.so").readText())
        assertTrue(requestPaths.toString(), requestPaths.any { it.startsWith("/mirror/") && it.endsWith(name) })
    }

    /** 只有证书问题才值得用不校验证书的连接兜底；普通 404、下载不完整不该降级。 */
    @Test fun `只有证书错误才走不校验证书的兜底`() {
        val cert = SSLHandshakeException("handshake failed").apply {
            initCause(CertPathValidatorException("Trust anchor for certification path not found"))
        }
        assertTrue(cert.isCertificateFailure())
        assertTrue(SSLPeerUnverifiedException("hostname not verified").isCertificateFailure())
        assertFalse(IOException("HTTP 404").isCertificateFailure())
        assertFalse(IOException("下载不完整（1 / 2）").isCertificateFailure())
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

    /** 线路不好时光拉清单就要一两分钟：本机清单里已有能用的版本时直接下载。 */
    @Test fun `按需安装先用本机已有的清单，文件被换掉了再拉最新的`() {
        publish(bt, 1, "libtorrent4j.so")
        // 清单先放到本机：刚拿过清单时启动后不会再在后台拉一次，请求记录里只剩安装发出的
        File(app.filesDir, "components/manifest.json").apply { parentFile!!.mkdirs() }
            .writeText(json.encodeToString(ComponentsManifest.serializer(), manifest))
        val m = manager()
        m.ensureBlocking(bt)
        assertFalse(requestPaths.toString(), requestPaths.any { it.endsWith("components.json") })

        // 本机清单里的文件已经从发布页删掉、换成了新 revision
        val old = publish(js, 1, "libquickjs-android-wrapper.so")
        runBlocking { m.refresh().getOrThrow() }
        files.remove(old)
        publish(js, 2, "libquickjs-android-wrapper.so")
        assertEquals(2, m.ensureBlocking(js).record.revision)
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
        // status 由 combine(...).stateIn 异步更新：等它反映新清单，不能紧跟着读 .value
        val status = runBlocking {
            withTimeout(5_000) { m.status.first { list -> list.first { it.component == js }.updateAvailable } }
        }
        assertTrue(status.first { it.component == js }.updateAvailable)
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
