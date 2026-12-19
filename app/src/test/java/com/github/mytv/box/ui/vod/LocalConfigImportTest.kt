package com.github.mytv.box.ui.vod

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LocalConfigImportTest {
    @Test
    fun `配置保留文档地址并在补授权后解析同目录 jar`() = runTest {
        Robolectric.buildContentProvider(ConfigDocumentsProvider::class.java).create(AUTHORITY)
        val context = ApplicationProvider.getApplicationContext<Context>()
        ConfigDocumentsProvider.body = """{"spider":"./spider.jar","sites":[{"key":"d","name":"豆瓣","type":3,"api":"csp_Douban"}]}"""
        val original = Uri.parse("content://$AUTHORITY/document/primary%3ADownload%2Ftv%2Fconfig.json")

        val selected = importLocalConfig(context, original)
        assertNotNull(selected)
        requireNotNull(selected)
        assertEquals(original.toString(), selected.url)
        assertTrue(selected.needsDirectory)
        assertFalse(File(context.filesDir, "local_configs").exists())

        val tree = Uri.parse("content://$AUTHORITY/tree/primary%3ADownload")
        val completed = completeLocalConfigImport(context, selected, tree)
        assertNotNull(completed)
        requireNotNull(completed)
        assertFalse(completed.needsDirectory)
        assertEquals(
            "content://$AUTHORITY/tree/primary%3ADownload/document/primary%3ADownload%2Ftv%2Fconfig.json",
            completed.url,
        )
    }

    @Test
    fun `不带相对引用的单文件不需要文件夹授权`() = runTest {
        Robolectric.buildContentProvider(ConfigDocumentsProvider::class.java).create(AUTHORITY)
        val context = ApplicationProvider.getApplicationContext<Context>()
        ConfigDocumentsProvider.body = """{"sites":[{"key":"cms","name":"采集","type":1,"api":"https://example.com/api.php"}]}"""
        val original = Uri.parse("content://$AUTHORITY/document/primary%3ADownload%2Fconfig.json")

        val selected = importLocalConfig(context, original)

        assertNotNull(selected)
        assertFalse(requireNotNull(selected).needsDirectory)
    }

    class ConfigDocumentsProvider : ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            val file = File.createTempFile("local-config", ".json", context!!.cacheDir)
            file.writeText(body)
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun query(
            uri: Uri,
            projection: Array<String>?,
            selection: String?,
            selectionArgs: Array<String>?,
            sortOrder: String?,
        ): Cursor = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply { addRow(arrayOf("config.json")) }

        override fun getType(uri: Uri): String = "application/json"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0

        companion object {
            var body: String = "{}"
        }
    }

    companion object {
        private const val AUTHORITY = "com.github.mytv.box.test.config.documents"
    }
}
