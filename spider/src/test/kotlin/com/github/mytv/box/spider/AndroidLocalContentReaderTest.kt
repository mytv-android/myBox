package com.github.mytv.box.spider

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.Manifest
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowEnvironment
import java.io.File
import java.io.FileNotFoundException

/** 测试里控制「所有文件访问」开没开：Robolectric 自带的 ShadowEnvironment 没有这一项。 */
@Implements(Environment::class)
class AllFilesAccessShadow : ShadowEnvironment() {
    companion object {
        @JvmField var granted: Boolean = false

        @JvmStatic
        @Implementation(minSdk = Build.VERSION_CODES.R)
        fun isExternalStorageManager(): Boolean = granted
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, shadows = [AllFilesAccessShadow::class])
class AndroidLocalContentReaderTest {
    @Before
    fun setUp() {
        AllFilesAccessShadow.granted = false
    }

    @Test
    fun `Android 11 起按路径读共享存储要的是所有文件访问`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(SharedStorageAccess.ALL_FILES, sharedStorageAccess(context))

        AllFilesAccessShadow.granted = true
        assertEquals(SharedStorageAccess.GRANTED, sharedStorageAccess(context))
    }

    @Test
    @Config(sdk = [29])
    fun `Android 10 按路径读共享存储不调用 API 30 的方法`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val legacy = Environment.isExternalStorageLegacy()
        assertEquals(if (legacy) SharedStorageAccess.STORAGE_PERMISSION else SharedStorageAccess.PICKER_ONLY, sharedStorageAccess(context))

        shadowOf(context.applicationContext as Application).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        assertEquals(if (legacy) SharedStorageAccess.GRANTED else SharedStorageAccess.PICKER_ONLY, sharedStorageAccess(context))
    }

    @Test
    @Config(sdk = [28])
    fun `Android 9 按路径读共享存储要的是存储权限`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(SharedStorageAccess.STORAGE_PERMISSION, sharedStorageAccess(context))

        shadowOf(context.applicationContext as Application).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        assertEquals(SharedStorageAccess.GRANTED, sharedStorageAccess(context))
    }

    @Test
    fun `应用自己目录里的文件带不带协议都读得到`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.filesDir, "TV/JSIPTV.m3u").apply { parentFile!!.mkdirs(); writeText("#EXTM3U") }

        assertEquals("#EXTM3U", AndroidLocalContentReader(context).read(file.path).decodeToString())
        assertEquals("#EXTM3U", AndroidLocalContentReader(context).read(file.toURI().toString()).decodeToString())
    }

    @Test
    fun `没有所有文件访问时共享存储里读不到按没有权限报而不是文件不存在`() {
        // 没有授权时系统连文件在不在都不告诉应用：统一报成 Permission denied，界面才会给「去授权」
        val context = ApplicationProvider.getApplicationContext<Context>()
        try {
            AndroidLocalContentReader(context).read("/storage/emulated/0/TV/JSIPTV.m3u")
            fail("expected FileNotFoundException")
        } catch (e: FileNotFoundException) {
            assertTrue(e.message!!, e.message!!.contains("Permission denied"))
        }
    }

    @Test
    fun `已经有所有文件访问时读不到就是文件真的不在`() {
        AllFilesAccessShadow.granted = true
        val context = ApplicationProvider.getApplicationContext<Context>()
        try {
            AndroidLocalContentReader(context).read("/storage/emulated/0/TV/JSIPTV.m3u")
            fail("expected FileNotFoundException")
        } catch (e: FileNotFoundException) {
            assertFalse(e.message!!, e.message!!.contains("Permission denied"))
        }
    }
    @Test
    fun `手写存储路径映射到已授权文档树`() {
        val tree = Uri.parse("content://$AUTHORITY/tree/primary%3ADownload%2Ftv")
        val document = safDocumentForPath(tree, "/sdcard/Download/tv/jar/spider.jar")
        assertEquals(
            "content://$AUTHORITY/tree/primary%3ADownload%2Ftv/document/primary%3ADownload%2Ftv%2Fjar%2Fspider.jar",
            document.toString(),
        )
        assertNull(safDocumentForPath(tree, "/sdcard/Movies/spider.jar"))
    }

    @Test
    fun `直接路径被分区存储拒绝后使用文件夹授权读取`() {
        Robolectric.buildContentProvider(LocalDocumentsProvider::class.java).create(AUTHORITY)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/primary%3ADownload%2Ftv")
        context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)

        val bytes = AndroidLocalContentReader(context).read("file:///storage/emulated/0/Download/tv/spider.jar")

        assertEquals(
            "content://$AUTHORITY/tree/primary%3ADownload%2Ftv/document/primary%3ADownload%2Ftv%2Fspider.jar",
            bytes.decodeToString(),
        )
    }

    class LocalDocumentsProvider : ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            val file = File.createTempFile("local-document", ".txt", context!!.cacheDir)
            file.writeText(uri.toString())
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? = null
        override fun getType(uri: Uri): String = "application/octet-stream"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0
    }

    companion object {
        private const val AUTHORITY = "com.github.mytv.box.test.local.documents"
    }
}
