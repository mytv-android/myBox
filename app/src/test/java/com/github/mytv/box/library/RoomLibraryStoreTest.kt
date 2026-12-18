package com.github.mytv.box.library

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.github.mytv.box.library.db.LockableField
import com.github.mytv.box.library.db.MediaDatabase
import com.github.mytv.box.library.db.RoomLibraryStore
import com.github.mytv.box.media.MediaEntry
import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.MediaFileRef
import com.github.mytv.box.media.MediaFileSystem
import com.github.mytv.box.media.MediaListing
import com.github.mytv.box.media.MediaPaths
import com.github.mytv.box.media.Playable
import com.github.mytv.box.media.scrape.FileFingerprint
import com.github.mytv.box.media.scrape.LibraryEpisode
import com.github.mytv.box.media.scrape.LibraryFile
import com.github.mytv.box.media.scrape.LibraryMovie
import com.github.mytv.box.media.scrape.LibraryScanner
import com.github.mytv.box.media.scrape.LibrarySeason
import com.github.mytv.box.media.scrape.LibraryShow
import com.github.mytv.box.media.scrape.MediaGuess
import com.github.mytv.box.media.scrape.MetadataSource
import com.github.mytv.box.media.scrape.ScanOptions
import com.github.mytv.box.media.scrape.UnmatchedItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** media.db 里的影视库：合并、锁定字段、忽略、删文件、指纹，以及不带 TMDB 的整轮扫描。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class RoomLibraryStoreTest {
    private lateinit var db: MediaDatabase
    private lateinit var store: RoomLibraryStore
    private var clock = 1_000L

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MediaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        store = RoomLibraryStore(db) { clock }
    }

    @After
    fun tearDown() = db.close()

    private fun file(path: String, size: Long = 1000, resolution: String? = null) = LibraryFile(MediaFileRef("d1", path, size, 1), resolution = resolution)

    @Test
    fun movieFilesMergeAndAddedAtStays() = runBlocking {
        store.saveMovie(LibraryMovie("m1", "北纬零度", year = 2025, files = listOf(file("/电影/北纬零度.2025.1080p.mkv", resolution = "1080p")), source = MetadataSource.FileName))
        clock = 5_000
        store.saveMovie(LibraryMovie("m1", "北纬零度", year = 2025, files = listOf(file("/电影/北纬零度.2025.2160p.HDR10.mkv", resolution = "2160p")), source = MetadataSource.Nfo))

        val m = store.movie("m1")!!
        assertEquals(2, m.files.size)
        assertEquals(MetadataSource.Nfo, m.source)
        val card = store.observeCards().first().single()
        assertEquals(1_000L, card.addedAt)
        assertEquals(2, card.count)
        assertEquals("4K", card.quality?.substringBefore(' '))
        assertEquals(2, store.observeFileIndex().first().size)
    }

    @Test
    fun lockedFieldsSurviveRescan() = runBlocking {
        store.saveMovie(LibraryMovie("m1", "Latitude Zero", year = 2025, plot = "old", files = listOf(file("/a.mkv"))))
        store.setLocked(RoomLibraryStore.KIND_MOVIE, "m1", setOf(LockableField.Title))
        store.saveMovie(LibraryMovie("m1", "北纬零度", year = 2026, plot = "new", files = listOf(file("/a.mkv"))))

        val m = store.movie("m1")!!
        assertEquals("Latitude Zero", m.title)
        assertEquals(2026, m.year)
        assertEquals("new", m.plot)
        assertEquals(setOf(LockableField.Title), store.lockedFields(RoomLibraryStore.KIND_MOVIE, "m1"))
    }

    @Test
    fun ignoredUnmatchedStaysIgnored() = runBlocking {
        val item = UnmatchedItem("u1", "d1", MediaGuess.Movie, listOf(file("/VID_20240513.mp4")), parsedTitle = "VID_20240513", reason = "文件名里没有片名")
        store.saveUnmatched(item)
        assertEquals(1, store.observeUnmatchedCount().first())
        store.setIgnored("u1", true)
        store.saveUnmatched(item.copy(reason = "又扫了一次"))
        assertEquals(0, store.observeUnmatchedCount().first())
        assertTrue(store.observeUnmatched().first().isEmpty())
        assertNotNull(store.unmatched("u1"))
    }

    @Test
    fun removingFilesShrinksOrDeletesItems() = runBlocking {
        store.saveMovie(LibraryMovie("m1", "A", files = listOf(file("/m/a.mkv"))))
        val eps = (1..3).map { LibraryEpisode(1, it, files = listOf(file("/s/S01E0$it.mkv"))) }
        store.saveShow(LibraryShow("s1", "深海回声", folder = MediaFileRef("d1", "/s"), seasons = listOf(LibrarySeason(1, episodes = eps))))

        store.removeFiles("d1", setOf("/m/a.mkv", "/s/S01E02.mkv"))
        assertNull(store.movie("m1"))
        val show = store.show("s1")!!
        assertEquals(listOf(1, 3), show.seasons.single().episodes.map { it.episode })
        assertEquals(2, store.observeFileIndex().first().size)
        assertNotNull(store.showForFolder("d1", "/s"))
    }

    @Test
    fun fingerprintsForgetUnderRoot() = runBlocking {
        store.saveFingerprints("d1", mapOf("/电影/a.mkv" to FileFingerprint(1, 1), "/剧集/b.mkv" to FileFingerprint(2, 2)))
        store.forgetFingerprints("d1", "/电影")
        assertEquals(setOf("/剧集/b.mkv"), store.fingerprints("d1").keys)
    }

    /** 不填 TMDB 也能扫：文件名认出电影和剧集，NFO 优先。 */
    @Test
    fun scanWithoutTmdbUsesFileNamesAndNfo() = runBlocking {
        val nfo = """
            <?xml version="1.0" encoding="UTF-8"?>
            <movie><title>北纬零度</title><originaltitle>Latitude Zero</originaltitle><year>2025</year><plot>气象站失联七天。</plot>
            <uniqueid type="tmdb" default="true">82451</uniqueid></movie>
        """.trimIndent()
        val fs = FakeFs(
            mapOf(
                "/电影/北纬零度 (2025)/北纬零度.2025.2160p.HDR10.mkv" to ByteArray(10),
                "/电影/北纬零度 (2025)/北纬零度.2025.2160p.HDR10.nfo" to nfo.toByteArray(),
                "/电影/北纬零度 (2025)/北纬零度.2025.2160p.HDR10.zh-CN.ass" to ByteArray(3),
                "/电影/The.Lighthouse.Keeper.2024.1080p.WEB-DL.x265.mkv" to ByteArray(10),
                "/剧集/深海回声/Season 1/深海回声.S01E01.光之语.mkv" to ByteArray(10),
                "/剧集/深海回声/Season 1/深海回声.S01E02.黑暗森林.mkv" to ByteArray(10),
            ),
        )
        val report = LibraryScanner(fs, store, null, ScanOptions(roots = listOf("/"), minVideoBytes = 0), now = { clock }).scan { }
        assertEquals(4, report.videoFiles)
        val cards = store.observeCards().first()
        val titles = cards.map { it.title }.toSet()
        assertTrue("NFO 的片名：$titles", "北纬零度" in titles)
        assertTrue("文件名认出的片名：$titles", titles.any { it.contains("Lighthouse", ignoreCase = true) })
        assertTrue("剧集：$titles", "深海回声" in titles)
        val nfoMovie = cards.first { it.title == "北纬零度" }
        assertEquals(2025, nfoMovie.year)
        assertEquals("Nfo", nfoMovie.source)
        val show = store.show(cards.first { it.title == "深海回声" }.id)!!
        assertEquals(2, show.episodeCount)
    }

    private class FakeFs(private val files: Map<String, ByteArray>) : MediaFileSystem {
        override val id = "d1"
        override val displayName = "测试"

        override suspend fun list(path: String): MediaListing {
            val dir = MediaPaths.normalize(path)
            val children = files.keys.filter { MediaPaths.isUnder(it, dir) && it != dir }
                .map { full -> MediaPaths.segments(full).drop(MediaPaths.segments(dir).size).first() }
                .distinct()
                .map { name ->
                    val p = MediaPaths.join(dir, name)
                    val bytes = files[p]
                    MediaEntry(p, name, isDirectory = bytes == null, size = bytes?.size?.toLong() ?: -1, modified = 1)
                }
            return MediaListing(dir, children)
        }

        override suspend fun stat(path: String): MediaEntry? = files[path]?.let { MediaEntry(path, MediaPaths.name(path), false, it.size.toLong(), 1) }

        override suspend fun playable(path: String) = Playable("http://test$path")

        override suspend fun readBytes(path: String, maxBytes: Long): ByteArray = files[path] ?: throw MediaException("没有", MediaErrorKind.NotFound)
    }
}
