package com.github.mytv.box.system

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import com.github.mytv.box.data.db.VodRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 电视 Watch Next 行的同步：加、改、删，用户在主屏上移除的不硬塞回去，没有 TV provider 时什么也不做。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class WatchNextPublisherTest {
    /** 内存里的 TvProvider：只实现 watch_next_program 表。 */
    class FakeTvProvider : ContentProvider() {
        val rows = LinkedHashMap<Long, ContentValues>()
        private var nextId = 1L

        override fun onCreate() = true
        override fun getType(uri: Uri): String? = null

        override fun insert(uri: Uri, values: ContentValues?): Uri {
            check(!failing) { "provider down" }
            val id = nextId++
            rows[id] = ContentValues(values).apply {
                if (!containsKey(PACKAGE)) put(PACKAGE, context!!.packageName)
                if (!containsKey(TvContractCompat.WatchNextPrograms.COLUMN_BROWSABLE)) put(TvContractCompat.WatchNextPrograms.COLUMN_BROWSABLE, 1)
            }
            return ContentUris.withAppendedId(TvContractCompat.WatchNextPrograms.CONTENT_URI, id)
        }

        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
            if (failing) throw SecurityException("no access")
            val columns = projection ?: WatchNextProgram.PROJECTION
            val cursor = MatrixCursor(columns)
            val id = uri.lastPathSegment?.toLongOrNull()
            rows.filterKeys { id == null || it == id }.forEach { (rowId, v) ->
                cursor.addRow(columns.map { c -> if (c == "_id") rowId else v.get(c) })
            }
            return cursor
        }

        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int {
            check(!failing) { "provider down" }
            val row = rows[ContentUris.parseId(uri)] ?: return 0
            row.putAll(values)
            updates++
            return 1
        }

        override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int {
            check(!failing) { "provider down" }
            return if (rows.remove(ContentUris.parseId(uri)) != null) 1 else 0
        }

        var updates = 0
        var failing = false

        companion object {
            const val PACKAGE = "package_name"

            // ProgramColumns 是包内可见的接口，列名直接写字面量
            const val TITLE = "title"
        }
    }

    private lateinit var context: Context
    private lateinit var provider: FakeTvProvider

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        provider = Robolectric.setupContentProvider(FakeTvProvider::class.java, TvContractCompat.AUTHORITY)
    }

    private fun rec(id: String, time: Long, pos: Long = 10 * 60_000L, ep: Int = 0, pic: String? = "https://img.example/$id.jpg") = VodRecord(
        sourceKey = "site", vodId = id, updateTime = time, vodName = "片子$id", vodPic = pic,
        flag = "线路一", episodeIndex = ep, positionMs = pos, durationMs = 45 * 60_000L,
    )

    private fun titles() = provider.rows.values.map { it.getAsString(FakeTvProvider.TITLE) }

    @Test
    fun `publishes continue-watching programs with play intent`() {
        WatchNextPublisher(context) { true }.sync(listOf(rec("a", 200, ep = 2), rec("b", 100)))
        assertEquals(listOf("片子a", "片子b"), titles())
        val a = provider.rows.values.first()
        assertEquals(TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE, a.getAsInteger(TvContractCompat.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE))
        assertEquals(200L, a.getAsLong(TvContractCompat.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS))
        assertEquals(10 * 60_000, a.getAsInteger(TvContractCompat.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS))
        assertEquals(45 * 60_000, a.getAsInteger(TvContractCompat.WatchNextPrograms.COLUMN_DURATION_MILLIS))
        assertEquals("第 3 集", a.getAsString("episode_title"))
        assertEquals("https://img.example/a.jpg", a.getAsString("poster_art_uri"))
        val intent = android.content.Intent.parseUri(a.getAsString(TvContractCompat.WatchNextPrograms.COLUMN_INTENT_URI), android.content.Intent.URI_INTENT_SCHEME)
        assertEquals("mybox", intent.data?.scheme)
        assertEquals("a", intent.data?.getQueryParameter("id"))
        assertEquals("2", intent.data?.getQueryParameter("ep"))
        assertEquals(context.packageName, intent.component?.packageName)
    }

    @Test
    fun `updates progress and removes finished or deleted records`() {
        val publisher = WatchNextPublisher(context) { true }
        publisher.sync(listOf(rec("a", 200), rec("b", 100)))
        val idB = provider.rows.keys.last()
        // a 看完了（或被删了）；b 往后看了一段
        publisher.sync(listOf(rec("b", 300, pos = 20 * 60_000L)))
        assertEquals(listOf("片子b"), titles())
        assertEquals(setOf(idB), provider.rows.keys)
        assertEquals(20 * 60_000, provider.rows[idB]!!.getAsInteger(TvContractCompat.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS))
        // 什么都没有了：全部拿掉
        publisher.sync(emptyList())
        assertTrue(provider.rows.isEmpty())
    }

    @Test
    fun `unchanged programs are not rewritten`() {
        val publisher = WatchNextPublisher(context) { true }
        publisher.sync(listOf(rec("a", 200)))
        val before = provider.updates
        publisher.sync(listOf(rec("a", 200)))
        assertEquals(before, provider.updates)
        assertEquals(1, provider.rows.size)
    }

    @Test
    fun `program removed by the user comes back only after watching again`() {
        val publisher = WatchNextPublisher(context) { true }
        publisher.sync(listOf(rec("a", 200)))
        val id = provider.rows.keys.single()
        provider.rows[id]!!.put(TvContractCompat.WatchNextPrograms.COLUMN_BROWSABLE, 0)

        publisher.sync(listOf(rec("a", 200)))
        assertEquals(setOf(id), provider.rows.keys)
        assertEquals(0, provider.rows[id]!!.getAsInteger(TvContractCompat.WatchNextPrograms.COLUMN_BROWSABLE))

        publisher.sync(listOf(rec("a", 900, pos = 30 * 60_000L)))
        val newId = provider.rows.keys.single()
        assertNotEquals(id, newId)
        assertEquals(1, provider.rows[newId]!!.getAsInteger(TvContractCompat.WatchNextPrograms.COLUMN_BROWSABLE))
    }

    @Test
    fun `orphans of this app are swept once, other apps untouched`() {
        provider.rows[100] = ContentValues().apply {
            put(FakeTvProvider.PACKAGE, context.packageName)
            put(FakeTvProvider.TITLE, "清数据之前写的")
        }
        provider.rows[101] = ContentValues().apply {
            put(FakeTvProvider.PACKAGE, "com.other.app")
            put(FakeTvProvider.TITLE, "别的应用")
        }
        WatchNextPublisher(context) { true }.sync(listOf(rec("a", 200)))
        assertEquals(setOf("片子a", "别的应用"), titles().toSet())
    }

    @Test
    fun `nothing happens without a tv provider`() {
        WatchNextPublisher(context) { false }.sync(listOf(rec("a", 200)))
        assertTrue(provider.rows.isEmpty())
    }

    @Test
    fun `provider errors are swallowed`() {
        provider.failing = true
        WatchNextPublisher(context) { true }.sync(listOf(rec("a", 200)))
        provider.failing = false
        assertTrue(provider.rows.isEmpty())
        // 下一次正常时照常写入
        WatchNextPublisher(context) { true }.sync(listOf(rec("a", 200)))
        assertEquals(listOf("片子a"), titles())
    }
}
