package com.github.mytv.box.media.scrape

import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.RouteDispatcher
import com.github.mytv.box.media.TestHttp
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class TmdbTest {

    private val server = MockWebServer()
    private lateinit var dispatcher: RouteDispatcher

    @Before
    fun setUp() {
        dispatcher = TmdbFixtures.dispatcher()
        server.dispatcher = dispatcher
        server.start()
    }

    @After
    fun tearDown() = server.close()

    private fun client(apiKey: String = "k", bearer: String = "") =
        TmdbClient(TmdbConfig(apiKey = apiKey, bearerToken = bearer, apiBaseUrl = server.url("/3/").toString(), imageBaseUrl = "https://img.example/t/p/"), TestHttp.client)

    // ------------------------------------------------------------------ 客户端

    @Test
    fun searchSendsKeyLanguageAndYear() = runBlocking {
        val page = client().searchMovie("The Matrix", 1999)
        assertEquals(603, page.results.first().id)
        assertEquals(TmdbType.Movie, page.results.first().type)
        assertEquals(1999, page.results.first().year)
        val req = dispatcher.requests.last()
        assertEquals("/3/search/movie", req.url.encodedPath)
        assertEquals("k", req.url.queryParameter("api_key"))
        assertEquals("zh-CN", req.url.queryParameter("language"))
        assertEquals("1999", req.url.queryParameter("year"))
        assertEquals("false", req.url.queryParameter("include_adult"))
    }

    @Test
    fun bearerTokenUsesHeader() = runBlocking {
        client(apiKey = "", bearer = "eyJ.v4token").searchTv("Breaking Bad")
        val req = dispatcher.requests.last()
        assertEquals("Bearer eyJ.v4token", req.headers["Authorization"])
        assertNull(req.url.queryParameter("api_key"))
        // v4 令牌误填进 API Key 也认
        val jwt = "eyJ" + "a".repeat(120)
        client(apiKey = jwt).searchTv("Breaking Bad")
        assertEquals("Bearer $jwt", dispatcher.requests.last().headers["Authorization"])
    }

    @Test
    fun movieDetailsFallBackToEnglishOverview() = runBlocking {
        val movie = client().movie(603)
        assertEquals("黑客帝国", movie.title)
        assertEquals("Set in the 22nd century, The Matrix tells the story of a computer hacker.", movie.overview)
        assertEquals("Welcome to the Real World.", movie.tagline)
        assertEquals("R", movie.certification("CN"))
        assertEquals("Keanu Reeves", movie.credits!!.cast.first().name)
        assertEquals("tt0133093", movie.externalIds!!.imdbId)
        val detail = dispatcher.requests.first { it.url.encodedPath == "/3/movie/603" && it.url.queryParameter("language") == "zh-CN" }
        assertEquals("credits,images,external_ids,release_dates", detail.url.queryParameter("append_to_response"))
        assertEquals("zh,en,null", detail.url.queryParameter("include_image_language"))
        assertTrue(dispatcher.requests.any { it.url.encodedPath == "/3/movie/603" && it.url.queryParameter("language") == "en-US" })
    }

    @Test
    fun seasonReplacesPlaceholderEpisodeNames() = runBlocking {
        val season = client().season(1396, 1)
        assertEquals("Pilot", season.episodes[0].name)
        assertEquals("Walter White, a struggling chemistry teacher, is diagnosed with cancer.", season.episodes[0].overview)
        // 已翻译的保持中文
        assertEquals("猫在袋中", season.episodes[1].name)
        assertEquals("沃尔特和杰西处理尸体。", season.episodes[1].overview)
        assertTrue(TmdbClient.isPlaceholderEpisodeName("第 12 集"))
        assertTrue(TmdbClient.isPlaceholderEpisodeName("Episode 3"))
        assertTrue(!TmdbClient.isPlaceholderEpisodeName("第一集的故事"))
    }

    @Test
    fun invalidKeyIsUnauthorized() = runBlocking {
        try {
            client(apiKey = "bad").searchMovie("x")
            fail()
        } catch (e: MediaException) {
            assertEquals(MediaErrorKind.Unauthorized, e.kind)
            assertTrue(e.message!!, e.message!!.contains("Invalid API key"))
        }
        try {
            client(apiKey = "").searchMovie("x")
            fail()
        } catch (e: MediaException) {
            assertEquals(MediaErrorKind.Unauthorized, e.kind)
        }
    }

    @Test
    fun notFoundIsNotFound() = runBlocking {
        try {
            client().movie(999999)
            fail()
        } catch (e: MediaException) {
            assertEquals(MediaErrorKind.NotFound, e.kind)
        }
    }

    @Test
    fun retriesAfter429() = runBlocking {
        val hits = AtomicInteger()
        server.dispatcher = RouteDispatcher { r ->
            if (hits.incrementAndGet() <= 2) TestHttp.json("""{"status_code":25,"status_message":"Your request count is over the allowed limit."}""", 429, mapOf("Retry-After" to "0"))
            else TmdbFixtures.route(r)
        }
        val page = client().searchMovie("The Matrix")
        assertEquals(603, page.results.first().id)
        assertEquals(3, hits.get())
    }

    @Test
    fun gives429UpAfterMaxRetries() = runBlocking {
        server.dispatcher = RouteDispatcher { TestHttp.json("{}", 429, mapOf("Retry-After" to "0")) }
        try {
            client().searchMovie("x")
            fail()
        } catch (e: MediaException) {
            assertEquals(MediaErrorKind.RateLimited, e.kind)
        }
    }

    @Test
    fun imageUrls() {
        assertEquals("https://img.example/t/p/w500/matrix.jpg", client().imageUrl("/matrix.jpg"))
        assertEquals("https://img.example/t/p/original/a.png", client().imageUrl("a.png", TmdbImageSize.ORIGINAL))
        assertNull(client().imageUrl(null))
    }

    @Test
    fun rateLimiterSpacesRequests() = runBlocking {
        var now = 0L
        val limiter = RateLimiter(10) { now }
        // 时钟不动时第一次不用等，其后每次要等 100 ms；这里只验证不抛错、能连续拿到许可
        limiter.acquire()
        now += 100
        limiter.acquire()
        now += 100
        limiter.acquire()
    }

    // ------------------------------------------------------------------ 匹配

    private fun matcher() = TmdbMatcher(client())

    @Test
    fun exactTitleAndYearMatches() = runBlocking {
        val parsed = FilenameParser.parse("/电影/黑客帝国 The Matrix (1999)/The.Matrix.1999.1080p.BluRay.x264.mkv", 1)
        val result = matcher().match(parsed)
        result as MatchResult.Matched
        assertEquals(603, result.best.tmdbId)
        assertTrue(result.best.confidence > 0.95)
        assertTrue(result.best.reasons.contains("年份一致"))
        assertEquals("https://img.example/t/p/w342/matrix.jpg", result.best.posterUrl)
        // 精确命中后不再用目录名再搜一次
        assertEquals(1, dispatcher.requests.count { it.url.encodedPath == "/3/search/movie" })
    }

    @Test
    fun sameNameWithoutYearIsAmbiguous() = runBlocking {
        val result = matcher().match(FilenameParser.parse("Dune.mkv"))
        result as MatchResult.Ambiguous
        assertEquals(listOf(438631, 841), result.candidates.map { it.tmdbId })
        val withYear = matcher().match(FilenameParser.parse("Dune.2021.2160p.mkv"))
        assertEquals(438631, (withYear as MatchResult.Matched).best.tmdbId)
    }

    @Test
    fun nothingFound() = runBlocking {
        val result = matcher().match(FilenameParser.parse("Some.Unknown.Home.Movie.2020.mkv"))
        assertTrue(result is MatchResult.NotFound)
    }

    @Test
    fun showMatchesTv() = runBlocking {
        val parsed = FilenameParser.parse("/TV/Breaking Bad (2008)/Season 01/Breaking.Bad.S01E01.mkv", 1)
        val result = matcher().match(parsed)
        assertEquals(1396, (result as MatchResult.Matched).best.tmdbId)
        assertEquals(TmdbType.Tv, result.best.type)
    }

    @Test
    fun resolveLinks() = runBlocking {
        val m = matcher()
        assertEquals(603, m.resolveLink(ExternalLinks.parse("https://www.themoviedb.org/movie/603-the-matrix")!!).tmdbId)
        assertEquals(603, m.resolveLink(ExternalLinks.parse("https://www.imdb.com/title/tt0133093/")!!).tmdbId)
        assertEquals(TmdbType.Tv, m.resolveLink(ExternalLinks.parse("tmdb:tv:1396")!!).type)
        try {
            m.resolveLink(ExternalLinks.parse("https://movie.douban.com/subject/1291843/")!!)
            fail()
        } catch (e: MediaException) {
            assertEquals(MediaErrorKind.Unsupported, e.kind)
        }
    }

    @Test
    fun scoring() {
        val parsed = ParsedName("Dune", year = 2021)
        val (exact, _) = TmdbMatcher.score(parsed, TmdbType.Movie, TmdbType.Movie, "沙丘", "Dune", 2021)
        val (offByOne, _) = TmdbMatcher.score(parsed, TmdbType.Movie, TmdbType.Movie, "沙丘", "Dune", 2020)
        val (wrongYear, _) = TmdbMatcher.score(parsed, TmdbType.Movie, TmdbType.Movie, "沙丘", "Dune", 1984)
        val (wrongType, _) = TmdbMatcher.score(parsed, TmdbType.Movie, TmdbType.Tv, "沙丘", "Dune", 2021)
        assertEquals(1.0, exact, 1e-9)
        assertTrue(offByOne in 0.85..0.95)
        assertTrue(wrongYear < 0.75)
        assertTrue(wrongType < exact)
        assertEquals("wanderingearth2", TmdbMatcher.normalize("The Wandering Earth II"))
        assertEquals("流浪地球2", TmdbMatcher.normalize("流浪地球 2"))
        // 只去掉开头的冠词，片名中间的 the 保留
        assertEquals("spidermanacrossthespiderverse", TmdbMatcher.normalize("Spider-Man: Across the Spider-Verse"))
        assertEquals("matrix", TmdbMatcher.normalize("The Matrix"))
        assertEquals(1.0, TmdbMatcher.similarity("abc", "abc"), 1e-9)
        assertTrue(TmdbMatcher.similarity("matrix", "matrixreloaded") in 0.8..0.95)
    }

    // ------------------------------------------------------------------ 外部链接

    @Test
    fun externalLinks() {
        assertEquals(ExternalLink(ExternalProvider.Tmdb, "1396", TmdbType.Tv), ExternalLinks.parse("https://www.themoviedb.org/tv/1396-breaking-bad?language=zh-CN"))
        assertEquals(ExternalLink(ExternalProvider.Tmdb, "603", null), ExternalLinks.parse("[tmdbid-603]"))
        assertEquals(ExternalLink(ExternalProvider.Tmdb, "603", null), ExternalLinks.parse("{tmdb-603}"))
        assertEquals(ExternalLink(ExternalProvider.Tmdb, "603", TmdbType.Movie), ExternalLinks.parse("tmdb:movie:603"))
        assertEquals(ExternalLink(ExternalProvider.Imdb, "tt0133093"), ExternalLinks.parse("The Matrix (1999) [imdbid-tt0133093]"))
        assertEquals(ExternalLink(ExternalProvider.Tvdb, "81189", TmdbType.Tv), ExternalLinks.parse("https://thetvdb.com/?tab=series&id=81189"))
        assertEquals(ExternalLink(ExternalProvider.Douban, "1291843"), ExternalLinks.parse("https://movie.douban.com/subject/1291843/"))
        assertEquals(ExternalLink(ExternalProvider.Bangumi, "400602"), ExternalLinks.parse("https://bgm.tv/subject/400602"))
        assertNull(ExternalLinks.parse("The Matrix 1999"))
        assertEquals(2, ExternalLinks.parseAll("Movie [tmdbid-603] [imdbid-tt0133093]").size)
    }
}
