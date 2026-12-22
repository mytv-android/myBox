package com.github.mytv.box.netdisk

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.github.mytv.box.library.crypto.SecretCipher
import java.io.File
import javax.crypto.KeyGenerator
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 账号库与「同步到全部源」：凭据加密落盘，并写进 CatVod 的 TV/ 目录、Node 源目录与共享存储的 TVBox/ 目录。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NetdiskStoreTest {

    private lateinit var app: Application
    private lateinit var store: NetdiskStore
    private lateinit var publicTvBox: File

    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val cipher = SecretCipher { key }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        publicTvBox = File(app.filesDir, "shared-root/TVBox")
        listOf("TV", "node_sources", "shared_prefs", "shared-root").forEach { File(app.filesDir, it).deleteRecursively() }
        app.getExternalFilesDir(null)?.let { File(it, "TV").deleteRecursively() }
        store = NetdiskStore(app, cipher, NetdiskMirror(app) { publicTvBox })
    }

    @After
    fun tearDown() {
        listOf("TV", "node_sources", "shared_prefs", "shared-root").forEach { File(app.filesDir, it).deleteRecursively() }
        app.getExternalFilesDir(null)?.let { File(it, "TV").deleteRecursively() }
    }

    @Test
    fun `save encrypts credential and mirrors cookie files`() = runBlocking {
        val nodeDir = File(app.filesDir, "node_sources/abc").apply { mkdirs() }
        File(nodeDir, "index.js").writeText("// source")

        val account = store.save(NetdiskDrive.Quark, """{"cookie":"__pus=quark-token; __puus=more"}""")

        assertTrue(account.loggedIn)
        assertEquals(1, store.state.value.loggedIn.size)
        assertEquals("__pus=quark-token; __puus=more", store.credential(NetdiskDrive.Quark))

        val pref = app.getSharedPreferences("netdisk_accounts", 0).all.values.filterIsInstance<String>()
        assertTrue("凭据不能明文落盘", pref.none { it.contains("quark-token") })

        val files = listOf(
            File(app.filesDir, "TV/quark.txt"),
            File(app.filesDir, "TV/quark_cookie.txt"),
            File(nodeDir, "quark.txt"),
            File(publicTvBox, "quark.txt"),
            File(publicTvBox, "quark_cookie.txt"),
        )
        files.forEach { file ->
            assertTrue("${file.path} 应该被写入", file.isFile)
            assertEquals("__pus=quark-token; __puus=more", file.readText())
        }
        app.getExternalFilesDir(null)?.let { ext ->
            assertEquals("__pus=quark-token; __puus=more", File(ext, "TV/quark.txt").readText())
        }
        val panConfig = File(app.filesDir, "TV/pan_config.json")
        assertTrue(panConfig.readText().contains("quark_cookie"))
        assertTrue(File(publicTvBox, "pan_config.json").readText().contains("quark_cookie"))
    }

    @Test
    fun `invalid credential is rejected and clear removes mirrored files`() = runBlocking {
        val error = runCatching { store.save(NetdiskDrive.Quark, "not-a-cookie") }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)

        store.save(NetdiskDrive.Quark, "__pus=to-clear")
        val file = File(app.filesDir, "TV/quark.txt")
        val publicFile = File(publicTvBox, "quark.txt")
        assertTrue(file.isFile)
        assertTrue(publicFile.isFile)

        store.clear(NetdiskDrive.Quark)
        assertFalse(file.exists())
        assertFalse(File(publicTvBox, "quark_cookie.txt").exists())
        assertFalse(publicFile.exists())
        assertNull(store.credential(NetdiskDrive.Quark).takeIf { it.isNotEmpty() })
        assertEquals(0, store.state.value.loggedIn.size)
    }

    @Test
    fun `shared tvbox mirror is skipped when no write access`() = runBlocking {
        val mirror = NetdiskMirror(app) { null }
        val drive = NetdiskDrive.Quark
        mirror.write(drive, "__pus=private-only")
        val privateFile = File(app.filesDir, "TV/quark.txt")
        assertTrue(privateFile.isFile)
        assertEquals("__pus=private-only", privateFile.readText())
        assertFalse(publicTvBox.exists())

        mirror.clear(drive, "__pus=private-only")
        assertFalse(privateFile.exists())
    }

    @Test
    fun `order updates persist and keep all drives`() {
        val reversed = NetdiskDrive.ordered.reversed()
        store.setOrder(reversed)
        assertEquals(reversed, store.state.value.order)
        store.setSearchOrder(listOf(NetdiskDrive.Pan123))
        assertEquals(NetdiskDrive.Pan123, store.state.value.searchOrder.first())
        assertEquals(NetdiskDrive.ordered.size, store.state.value.searchOrder.size)
    }
}
