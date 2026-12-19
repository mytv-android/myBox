package com.github.mytv.box.data

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import com.github.mytv.box.tvbox.Live
import com.github.mytv.box.tvbox.live.LiveLoader
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AndroidLiveContentReaderTest {
    @Test
    fun `系统文档地址经 ContentResolver 读取并解析为直播频道`() = runTest {
        Robolectric.buildContentProvider(LiveDocumentsProvider::class.java).create(AUTHORITY)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val address = "content://$AUTHORITY/document/JSIPTV.m3u"

        val playlist = LiveLoader(OkHttpClient(), contentReader = AndroidLiveContentReader(context))
            .load(Live(name = "江苏OTT", url = address))

        assertEquals("江苏卫视", playlist.channels.single().name)
        assertEquals("本地", playlist.groups.single().name)
    }

    class LiveDocumentsProvider : ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            val file = File.createTempFile("live-source", ".m3u", context!!.cacheDir)
            file.writeBytes(PLAYLIST)
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun query(
            uri: Uri,
            projection: Array<String>?,
            selection: String?,
            selectionArgs: Array<String>?,
            sortOrder: String?,
        ): Cursor? = null

        override fun getType(uri: Uri): String = "audio/x-mpegurl"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0
    }

    companion object {
        private const val AUTHORITY = "com.github.mytv.box.test.live.documents"
        private val PLAYLIST = "#EXTM3U\n#EXTINF:-1 group-title=\"本地\",江苏卫视\nhttp://example.com/live.m3u8\n".toByteArray()
    }
}
