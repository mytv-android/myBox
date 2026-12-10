package com.github.mytv.box.media.scrape

import com.github.mytv.box.media.FakeFileSystem
import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.RouteDispatcher
import com.github.mytv.box.media.TestHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class LibraryScannerTest {

    private val server = MockWebServer()
    private lateinit var dispatcher: RouteDispatcher
    private val fs = FakeFileSystem()
    private val store = InMemoryLibraryStore()

    @Before
    fun setUp() {
        dispatcher = TmdbFixtures.dispatcher()
        server.dispatcher = dispatcher
        server.start()
        fs.add("/电影/黑客帝国 The Matrix (1999)/The.Matrix.1999.1080p.BluRay.x264.mkv", size = 8_000_000_000)
        fs.addText("/电影/黑客帝国 The Matrix (1999)/The.Matrix.1999.1080p.BluRay.x264.chs.srt", "1\n00:00:01,000 --> 00:00:02,000\n你好\n")
        fs.add("/电影/黑客帝国 The Matrix (1999)/poster.jpg", size = 100_000)
        fs.add("/电影/让子弹飞 (2010)/让子弹飞.2010.mkv")
        fs.addText(
            "/电影/让子弹飞 (2010)/让子弹飞.2010.nfo",
            """<?xml version="1.0" encoding="UTF-8"?><movie><title>让子弹飞</title><year>2010</year><plot>NFO 里的简介</plot>
               <uniqueid type="tmdb" default="true">51533</uniqueid><genre>动作</genre><actor><name>姜文</name><role>张麻子</role></actor></movie>""",
        )
        fs.add("/电影/Dune/Dune.mkv")
        fs.add("/剧集/Breaking Bad (2008)/Season 01/Breaking.Bad.S01E01.mkv")
        fs.add("/剧集/Breaking Bad (2008)/Season 01/Breaking.Bad.S01E02.mkv")
        fs.add("/剧集/Breaking Bad (2008)/Season 01/Breaking.Bad.S01E01.sample.mkv", size = 10_000)
        fs.add("/剧集/Breaking Bad (2008)/poster.jpg", size = 10_000)
        fs.add("/@eaDir/Breaking.Bad.S01E01.mkv")
        fs.add("/电影/黑客帝国 The Matrix (1999)/Extras/Making of.mkv")
    }

    @After
    fun tearDown() = server.close()

    private fun tmdb() = TmdbClient(TmdbConfig(apiKey = "k", apiBaseUrl = server.url("/3/").toString()), TestHttp.client)

    private fun scanner(options: ScanOptions = ScanOptions(), withTmdb: Boolean = true) =
        LibraryScanner(fs, store, if (withTmdb) tmdb() else null, options, now = { 1_000L })

    @Test
    fun fullScan() = runBlocking {
        val progress = mutableListOf<ScanProgress>()
        val report = scanner().scan { synchronized(progress) { progress += it } }
        assertEquals(report.errors.toString(), 0, report.errors.size)
        // 样片、@eaDir、Extras 都跳过
        assertEquals(5, report.videoFiles)
        assertEquals(2, report.movies)
        assertEquals(1, report.shows)
        assertEquals(2, report.episodes)
        assertEquals(1, report.unmatched)
        assertEquals(ScanPhase.Done, progress.last().phase)
        assertTrue(progress.any { it.phase == ScanPhase.Walking })

        val movies = store.movies().associateBy { it.id }
        val matrix = movies.getValue("tmdb-movie-603")
        assertEquals("黑客帝国", matrix.title)
        assertEquals("The Matrix", matrix.originalTitle)
        assertEquals(MetadataSource.Tmdb, matrix.source)
        assertTrue(matrix.plot!!.startsWith("Set in the 22nd century"))
        assertEquals(listOf("Lana Wachowski"), matrix.directors)
        assertEquals("Keanu Reeves", matrix.cast.first().name)
        assertEquals("黑客帝国（系列）", matrix.collection)
        assertEquals("R", matrix.contentRating)
        assertEquals("tt0133093", matrix.ids.imdb)
        val file = matrix.files.single()
        assertEquals("/电影/黑客帝国 The Matrix (1999)/The.Matrix.1999.1080p.BluRay.x264.mkv", file.ref.path)
        assertEquals("nas", file.ref.sourceId)
        assertEquals(8_000_000_000L, file.ref.size)
        assertEquals(listOf("/电影/黑客帝国 The Matrix (1999)/The.Matrix.1999.1080p.BluRay.x264.chs.srt"), file.subtitles)
        assertEquals("1080p BluRay H.264", file.versionLabel)
        // 本地海报优先，TMDB 地址作为备选；标志图取中文的
        assertEquals("/电影/黑客帝国 The Matrix (1999)/poster.jpg", matrix.artwork.posterFile?.path)
        assertEquals("https://image.tmdb.org/t/p/w500/matrix.jpg", matrix.artwork.posterUrl)
        assertEquals("https://image.tmdb.org/t/p/w500/logo-zh.png", matrix.artwork.logoUrl)

        // NFO 优先：不去 TMDB 搜
        val bullets = movies.getValue("tmdb-movie-51533")
        assertEquals(MetadataSource.Nfo, bullets.source)
        assertEquals("NFO 里的简介", bullets.plot)
        assertEquals("张麻子", bullets.cast.single().role)
        assertFalse(dispatcher.requests.any { it.url.queryParameter("query")?.contains("子弹") == true })

        val show = store.shows().single()
        assertEquals("tmdb-tv-1396", show.id)
        assertEquals("绝命毒师", show.title)
        assertEquals("/剧集/Breaking Bad (2008)", show.folder?.path)
        assertEquals("/剧集/Breaking Bad (2008)/poster.jpg", show.artwork.posterFile?.path)
        assertEquals(81189, show.ids.tvdb)
        val season = show.seasons.single()
        assertEquals(1, season.number)
        assertEquals(7, season.totalEpisodes)
        assertEquals(listOf(1, 2), season.episodes.map { it.episode })
        assertEquals("Pilot", season.episodes[0].title)
        assertEquals("猫在袋中", season.episodes[1].title)
        assertEquals("https://image.tmdb.org/t/p/w300/e1.jpg", season.episodes[0].stillUrl)

        val unmatched = store.unmatched().single()
        assertEquals("Dune", unmatched.parsedTitle)
        assertEquals(MediaGuess.Movie, unmatched.kind)
        assertEquals(listOf(438631, 841), unmatched.candidates.map { it.tmdbId })
        assertEquals("有多个同名条目", unmatched.reason)
    }

    @Test
    fun incrementalScanSkipsUnchangedAndHandlesChanges() = runBlocking {
        scanner().scan()
        val requestsAfterFirst = dispatcher.requests.size

        // 什么都没变：不请求 TMDB
        val second = scanner().scan()
        assertEquals(5, second.unchanged)
        assertEquals(0, second.movies + second.shows + second.unmatched)
        assertEquals(requestsAfterFirst, dispatcher.requests.size)

        // 删一集、加一集
        fs.files.remove("/剧集/Breaking Bad (2008)/Season 01/Breaking.Bad.S01E02.mkv")
        fs.add("/剧集/Breaking Bad (2008)/Season 01/Breaking.Bad.S01E03.mkv")
        val third = scanner().scan()
        assertEquals(1, third.removed)
        assertEquals(1, third.episodes)
        val season = store.shows().single().seasons.single()
        assertEquals(listOf(1, 3), season.episodes.map { it.episode })
        assertEquals("……而袋在河中", season.episodes[1].title)
        assertEquals(listOf("Adam Bernstein"), season.episodes[1].directors)
        // 剧集目录之前认过：不再搜索
        val newRequests = dispatcher.requests.drop(requestsAfterFirst)
        assertFalse(newRequests.any { it.url.encodedPath.startsWith("/3/search") })

        // 文件变了（大小不同）：重新识别
        fs.add("/电影/Dune/Dune.mkv", size = 123)
        val fourth = scanner().scan()
        assertEquals(1, fourth.unmatched)
    }

    @Test
    fun offlineDeviceDoesNotWipeLibrary() = runBlocking {
        scanner().scan()
        fs.failing += "/剧集"
        val report = scanner().scan()
        assertEquals(0, report.removed)
        assertTrue(report.errors.any { it.path == "/剧集" })
        assertEquals(2, store.shows().single().episodeCount)
    }

    @Test
    fun forceRescansEverything() = runBlocking {
        scanner().scan()
        val report = scanner(ScanOptions(force = true)).scan()
        assertEquals(0, report.unchanged)
        assertEquals(2, report.movies)
        assertEquals(2, store.movies().size)
        assertEquals(2, store.shows().single().episodeCount)
    }

    @Test
    fun manualResolution() = runBlocking {
        val s = scanner()
        s.scan()
        val item = store.unmatched().single()
        s.resolve(item, ExternalLinks.parse("https://www.themoviedb.org/movie/438631-dune")!!)
        assertTrue(store.unmatched().isEmpty())
        val dune = store.movies().first { it.id == "tmdb-movie-438631" }
        assertEquals(MetadataSource.Manual, dune.source)
        assertEquals("/电影/Dune/Dune.mkv", dune.files.single().ref.path)
    }

    @Test
    fun writesNfoNextToVideos() = runBlocking {
        scanner(ScanOptions(writeNfo = true)).scan()
        val nfo = fs.text("/电影/黑客帝国 The Matrix (1999)/The.Matrix.1999.1080p.BluRay.x264.nfo")
        assertNotNull(nfo)
        val data = Nfo.read(nfo!!).single()
        assertEquals(603, data.tmdbId)
        assertEquals("黑客帝国", data.title)
        assertEquals("tmdb", data.stamp?.source)
        assertEquals(8_000_000_000L, data.stamp?.fileSize)
        // NFO 来源的电影不改写
        assertTrue(fs.text("/电影/让子弹飞 (2010)/让子弹飞.2010.nfo")!!.contains("NFO 里的简介"))
        val tvshow = Nfo.read(fs.text("/剧集/Breaking Bad (2008)/tvshow.nfo")!!).single()
        assertEquals(1396, tvshow.tmdbId)
        val ep = Nfo.read(fs.text("/剧集/Breaking Bad (2008)/Season 01/Breaking.Bad.S01E01.nfo")!!).single()
        assertEquals(NfoKind.Episode, ep.kind)
        assertEquals("Pilot", ep.title)

        // 写过的 NFO 下次强制扫描时被读到（NFO 优先），结果一致
        val again = scanner(ScanOptions(force = true)).scan()
        assertEquals(0, again.errors.size)
        assertEquals(MetadataSource.Nfo, store.movies().first { it.id == "tmdb-movie-603" }.source)
    }

    @Test
    fun offlineUsesFileNamesAndNumberedSiblings() = runBlocking {
        fs.add("/剧集/繁花/繁花01.mp4")
        fs.add("/剧集/繁花/繁花02.mp4")
        val report = scanner(withTmdb = false).scan()
        assertEquals(0, report.unmatched)
        val titles = store.movies().map { it.title }.toSet()
        assertTrue(titles.toString(), titles.containsAll(setOf("The Matrix", "让子弹飞", "Dune")))
        assertTrue(store.movies().filter { it.title != "让子弹飞" }.all { it.source == MetadataSource.FileName })
        val shows = store.shows().associateBy { it.title }
        assertEquals(listOf(1, 2), shows.getValue("繁花").seasons.single().episodes.map { it.episode })
        assertEquals(listOf(1, 2), shows.getValue("Breaking Bad").seasons.single().episodes.map { it.episode })
        assertTrue(dispatcher.requests.isEmpty())
    }

    @Test
    fun moviesLibraryForcesMovies() = runBlocking {
        scanner(ScanOptions(roots = listOf("/电影"), contentType = LibraryContentType.Movies)).scan()
        assertTrue(store.shows().isEmpty())
        assertEquals(setOf("tmdb-movie-603", "tmdb-movie-51533"), store.movies().map { it.id }.toSet())
    }

    @Test
    fun invalidKeyStopsScan() = runBlocking {
        val bad = LibraryScanner(fs, store, TmdbClient(TmdbConfig(apiKey = "bad", apiBaseUrl = server.url("/3/").toString()), TestHttp.client), ScanOptions(concurrency = 1))
        try {
            bad.scan()
            fail()
        } catch (e: MediaException) {
            assertEquals(MediaErrorKind.Unauthorized, e.kind)
        }
        // 没识别成功的不记指纹，换好 Key 后会重试
        assertTrue(store.fingerprints("nas").keys.none { it.contains("Matrix") })
    }

    @Test
    fun cancellationPropagates() = runBlocking {
        try {
            scanner().scan { if (it.phase == ScanPhase.Matching && it.done == 1) throw CancellationException("用户取消") }
            fail()
        } catch (e: CancellationException) {
            assertTrue(e.message.orEmpty().contains("用户取消") || e.cause?.message?.contains("用户取消") == true)
        }
    }

    @Test
    fun snapshotRoundTrip() = runBlocking {
        scanner().scan()
        val json = kotlinx.serialization.json.Json.encodeToString(LibrarySnapshot.serializer(), store.snapshot())
        val restored = InMemoryLibraryStore(kotlinx.serialization.json.Json.decodeFromString(LibrarySnapshot.serializer(), json))
        assertEquals(store.movies(), restored.movies())
        assertEquals(store.shows(), restored.shows())
        assertNull(restored.showForFolder("other", "/剧集/Breaking Bad (2008)"))
        assertEquals("tmdb-tv-1396", restored.showForFolder("nas", "/剧集/Breaking Bad (2008)")?.id)
    }
}
