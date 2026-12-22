package com.github.mytv.box.share

import android.app.Application
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.github.mytv.box.data.AllFilesAccessShadow
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** 「用 myBox 打开」一个配置或频道列表：以后读的是用户的原文件，只有对不回路径时才读应用目录里的副本。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, shadows = [AllFilesAccessShadow::class])
class ShareInspectorTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val inspector get() = ShareInspector(context, OkHttpClient())

    @Before
    fun setUp() {
        AllFilesAccessShadow.granted = false
        // 文件管理器经系统文档给文件；第三方文件管理器给自己的 provider
        Robolectric.buildContentProvider(Documents::class.java).create(SYSTEM_DOCUMENTS)
        Robolectric.buildContentProvider(Documents::class.java).create(THIRD_PARTY)
    }

    @Test
    fun `对不回路径的文件复制进应用目录`() = runTest {
        val ins = inspector.inspect(file("content://$THIRD_PARTY/external/config.json", "application/json", "config.json"))

        assertEquals(ShareKind.VodConfig, ins.verdict.kind)
        val copy = "file://" + File(context.filesDir, "imports/config.json").absolutePath
        assertEquals(copy, ins.address)
        assertEquals(copy, ins.copyAddress)
        assertFalse(ins.needsAccess)
    }

    @Test
    fun `能对回原文件路径但原文件读不了时添加后读原文件，并提示去授权`() = runTest {
        registerAllFilesPage()
        val ins = inspector.inspect(file(externalConfig(), "application/json", "config.json"))

        // 不再指向应用数据目录里的副本
        assertEquals("file:///storage/emulated/0/TV/config.json", ins.address)
        assertTrue(ins.needsAccess)
        // 识别内容用的副本留着，作为「存一份副本」的后路
        assertEquals("file://" + File(context.filesDir, "imports/config.json").absolutePath, ins.copyAddress)
    }

    @Test
    fun `系统的设置里没有所有文件访问页时只能用副本`() = runTest {
        val ins = inspector.inspect(file(externalConfig(), "application/json", "config.json"))

        assertEquals(ins.copyAddress, ins.address)
        assertFalse(ins.needsAccess)
    }

    @Test
    fun `file 路径的原文件读不了时按文件名认，同样提示去授权`() = runTest {
        registerAllFilesPage()
        val ins = inspector.inspect(file("file:///storage/emulated/0/TV/JSIPTV.m3u", "audio/mpegurl", "JSIPTV.m3u"))

        assertEquals("file:///storage/emulated/0/TV/JSIPTV.m3u", ins.address)
        assertTrue(ins.needsAccess)
        assertNull(ins.copyAddress)
        // 没读到内容，不能凭「音频类型」把它当成 HLS 视频
        assertEquals(ShareKind.LiveList, ins.verdict.kind)
    }

    @Test
    fun `原文件按路径读得到时直接读原文件，不留副本`() = runTest {
        // 共享存储里的原文件（测试里放在哪都一样，读得到就行）
        val real = File(context.cacheDir, "TV").apply { mkdirs() }.resolve("config.json").apply { writeText(CONFIG) }
        val inspectable = ShareInspector(context, OkHttpClient(), realPathOf = { real.path })

        val ins = inspectable.inspect(file(externalConfig(), "application/json", "config.json"))

        assertEquals(ShareKind.VodConfig, ins.verdict.kind)
        assertEquals("file://" + real.path, ins.address)
        assertFalse(ins.needsAccess)
        assertNull(ins.copyAddress)
        assertFalse(File(context.filesDir, "imports/config.json").exists())
    }

    /** 系统文件管理器（ExternalStorageProvider）给的文档地址，能对回 /storage/emulated/0/TV/config.json。 */
    private fun externalConfig() = "content://$SYSTEM_DOCUMENTS/document/primary%3ATV%2Fconfig.json"

    private fun file(uri: String, mime: String?, name: String) = Incoming.File(Uri.parse(uri), mime, name)

    private fun registerAllFilesPage() {
        val pm = shadowOf(context.packageManager)
        val component = ComponentName("com.android.tv.settings", ".Settings\$AllFilesAccessActivity")
        pm.addActivityIfNotPresent(component)
        pm.addIntentFilterForActivity(
            component,
            IntentFilter().apply {
                addAction(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("package")
            },
        )
    }

    class Documents : ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            val file = File.createTempFile("shared", ".json", context!!.cacheDir).apply { writeText(CONFIG) }
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? = null
        override fun getType(uri: Uri): String = "application/json"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0
    }

    companion object {
        private const val SYSTEM_DOCUMENTS = "com.android.externalstorage.documents"
        private const val THIRD_PARTY = "com.github.mytv.box.test.share.documents"
        private const val CONFIG = """{"spider":"./spider.jar","sites":[{"key":"a","name":"站点A","type":3,"api":"csp_A"}],"lives":[]}"""
    }
}
