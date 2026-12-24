package com.github.mytv.box.data

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, shadows = [AllFilesAccessShadow::class])
class LocalFileAccessTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        AllFilesAccessShadow.granted = false
    }

    // ------------------------------------------------------------------ 还缺什么授权

    @Test
    fun `缺所有文件访问时给出设置页入口，授权后不再缺`() {
        // 系统里没有这一页：给不出入口
        val none = LocalFileAccess.storageGrant(context) as LocalFileAccess.StorageGrant.AllFiles
        assertNull(none.intent)
        assertFalse(none.canRequest)

        registerActivity("com.android.tv.settings", ".Settings\$AllFilesAccessActivity") {
            it.addAction(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
            it.addCategory(Intent.CATEGORY_DEFAULT)
            it.addDataScheme("package")
        }
        val grant = LocalFileAccess.storageGrant(context) as LocalFileAccess.StorageGrant.AllFiles
        assertTrue(grant.canRequest)
        assertTrue(grant.hasSwitchPage)
        // 直接对着本应用的那一页
        assertEquals(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, grant.intent!!.action)
        assertEquals("package:${context.packageName}", grant.intent!!.dataString)

        AllFilesAccessShadow.granted = true
        assertEquals(LocalFileAccess.StorageGrant.Granted, LocalFileAccess.storageGrant(context))
    }

    @Test
    fun `没有对着本应用的那一页时打开所有文件访问列表页`() {
        registerActivity("com.android.settings", ".Settings\$ManageExternalSourcesActivity") {
            it.addAction(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            it.addCategory(Intent.CATEGORY_DEFAULT)
        }
        assertEquals(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION, LocalFileAccess.allFilesSettingsIntent(context)!!.action)
    }

    @Test
    fun `系统没有所有文件访问页时打开应用详情页`() {
        registerActivity("com.android.tv.settings", ".device.apps.AppInfoActivity") {
            it.addAction(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            it.addCategory(Intent.CATEGORY_DEFAULT)
            it.addDataScheme("package")
        }
        val grant = LocalFileAccess.storageGrant(context) as LocalFileAccess.StorageGrant.AllFiles
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, grant.intent!!.action)
        // 应用信息页里不一定有开关（原版 Android TV 12 就没有）：界面要另外给出 adb 授权的办法
        assertFalse(grant.hasSwitchPage)
        assertTrue(LocalFileAccess.allFilesCommand(context).contains(context.packageName))
    }

    // ------------------------------------------------------------------ 有没有系统文件选择器

    @Test
    fun `没有系统文件选择器时不算有`() {
        assertFalse(LocalFileAccess.hasDocumentPicker(context))
    }

    @Test
    fun `有系统文件选择器`() {
        registerDocumentPicker("com.android.documentsui", ".files.FilesActivity")
        assertTrue(LocalFileAccess.hasDocumentPicker(context))
    }

    @Test
    fun `Android TV 把选文件的入口解析到系统占位页，等于没有`() {
        // 点了只弹一句「You don't have an app that can do this」
        registerDocumentPicker("com.android.tv.frameworkpackagestubs", ".Stubs\$DocumentsStub")
        assertFalse(LocalFileAccess.hasDocumentPicker(context))
    }

    // ------------------------------------------------------------------ 手填路径现在读不读得了

    @Test
    fun `应用自己目录里的文件读得到，不在就是不在`() {
        val file = File(context.filesDir, "TV/JSIPTV.m3u").apply { parentFile!!.mkdirs(); writeText("#EXTM3U") }
        assertEquals(LocalFileAccess.Probe.READABLE, LocalFileAccess.probe(context, file.path))
        assertEquals(LocalFileAccess.Probe.READABLE, LocalFileAccess.probe(context, "file://${file.path}"))

        file.delete()
        assertEquals(LocalFileAccess.Probe.MISSING_FILE, LocalFileAccess.probe(context, file.path))
    }

    @Test
    fun `没有授权时分不清是路径写错还是没权限，先按需要授权报，授权后才说文件不在`() {
        // 应用目录之外的一个路径（测试里放哪都一样）：没有授权时系统不告诉应用文件在不在
        val path = File(context.getExternalFilesDir(null)!!.parentFile, "shared/JSIPTV.m3u").path
        assertEquals(LocalFileAccess.Probe.NEED_ACCESS, LocalFileAccess.probe(context, path))

        AllFilesAccessShadow.granted = true
        assertEquals(LocalFileAccess.Probe.MISSING_FILE, LocalFileAccess.probe(context, path))
    }

    @Test
    fun `网址和系统文档地址没有读取状态`() {
        assertNull(LocalFileAccess.probe(context, "https://example.com/tv.m3u"))
        assertNull(LocalFileAccess.probe(context, "content://com.android.externalstorage.documents/document/primary%3ATV%2FJSIPTV.m3u"))
    }

    // ------------------------------------------------------------------ 文件管理器给的地址对回真实路径

    @Test
    fun `系统文档地址对回共享存储里的路径`() {
        assertEquals(
            "/storage/emulated/0/TV/config.json",
            LocalFileAccess.sharedStoragePath(Uri.parse("content://com.android.externalstorage.documents/document/primary%3ATV%2Fconfig.json")),
        )
        assertEquals(
            "/storage/1234-5678/movies/a.mkv",
            LocalFileAccess.sharedStoragePath(Uri.parse("content://com.android.externalstorage.documents/document/1234-5678%3Amovies%2Fa.mkv")),
        )
    }

    @Test
    fun `file 地址和 sdcard 别名统一成同一个路径`() {
        assertEquals("/storage/emulated/0/TV/config.json", LocalFileAccess.sharedStoragePath(Uri.parse("file:///sdcard/TV/config.json")))
        assertEquals("/storage/emulated/0/TV/config.json", LocalFileAccess.sharedStoragePath(Uri.parse("file:///mnt/sdcard/TV/config.json")))
        assertEquals("/storage/emulated/0/TV/config.json", LocalFileAccess.sharedStoragePath(Uri.parse("file:///storage/self/primary/TV/config.json")))
        assertEquals("/storage/emulated/0/TV/config.json", LocalFileAccess.sharedStoragePath(Uri.parse("file:///storage/emulated/0/TV/config.json")))
        assertEquals(
            "/storage/emulated/0/我的 配置.json",
            LocalFileAccess.sharedStoragePath(Uri.parse("file:///storage/emulated/0/%E6%88%91%E7%9A%84%20%E9%85%8D%E7%BD%AE.json")),
        )
        assertEquals("/storage/emulated/0", LocalFileAccess.canonicalSharedPath("/sdcard"))
    }

    @Test
    fun `第三方文件管理器、媒体库和网络共享给的地址对不回本机路径`() {
        assertNull(LocalFileAccess.sharedStoragePath(Uri.parse("content://com.estrongs.files.provider/external/storage/emulated/0/TV/config.json")))
        assertNull(LocalFileAccess.sharedStoragePath(Uri.parse("content://media/external/file/1234")))
        assertNull(LocalFileAccess.sharedStoragePath(Uri.parse("https://example.com/tv.json")))
        assertNull(LocalFileAccess.sharedStoragePath(Uri.parse("file://nas.local/share/config.json")))
    }

    private fun registerActivity(pkg: String, name: String, filter: (IntentFilter) -> Unit) {
        val pm = shadowOf(context.packageManager)
        val component = ComponentName(pkg, name)
        pm.addActivityIfNotPresent(component)
        pm.addIntentFilterForActivity(component, IntentFilter().also(filter))
    }

    private fun registerDocumentPicker(pkg: String, name: String) {
        // 系统文档（DocumentsUI）清单里的声明：不限定类型
        registerActivity(pkg, name) {
            it.addAction(Intent.ACTION_OPEN_DOCUMENT)
            it.addCategory(Intent.CATEGORY_DEFAULT)
            it.addCategory(Intent.CATEGORY_OPENABLE)
            it.addDataType("*/*")
        }
    }

    // ------------------------------------------------------------------ 应用信息里显示的那一项权限

    @Test
    fun `应用信息里的存储权限按系统版本一起申请`() {
        val storage = listOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        assertEquals(storage, LocalFileAccess.runtimePermissions(24))
        assertEquals(storage, LocalFileAccess.runtimePermissions(32))
        assertEquals(listOf(Manifest.permission.READ_MEDIA_VIDEO), LocalFileAccess.runtimePermissions(33))
        assertEquals(listOf(Manifest.permission.READ_MEDIA_VIDEO), LocalFileAccess.runtimePermissions(36))
    }

    @Test
    fun `申请的权限都在清单里声明过`() {
        val manifest = java.io.File("src/main/AndroidManifest.xml").readText()
        (LocalFileAccess.runtimePermissions(28) + LocalFileAccess.runtimePermissions(35) + Manifest.permission.MANAGE_EXTERNAL_STORAGE)
            .forEach { assertTrue(it, manifest.contains("\"$it\"")) }
    }

    @Test
    @Config(sdk = [28])
    fun `Android 9 弹权限框就行，读写都给了才算能写`() {
        assertEquals(LocalFileAccess.StorageGrant.StoragePermission, LocalFileAccess.storageGrant(context))
        val app = shadowOf(context as Application)
        app.grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        assertEquals(LocalFileAccess.StorageGrant.Granted, LocalFileAccess.storageGrant(context))
        assertFalse(LocalFileAccess.canWriteShared(context))
        app.grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        assertTrue(LocalFileAccess.canWriteShared(context))
        assertEquals(emptyList<String>(), LocalFileAccess.missingPermissions(context))
    }
}
