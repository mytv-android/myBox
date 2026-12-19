package com.github.mytv.box.spider

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AndroidLocalContentReaderTest {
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
