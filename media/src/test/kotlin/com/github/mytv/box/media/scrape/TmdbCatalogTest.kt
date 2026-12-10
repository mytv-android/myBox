package com.github.mytv.box.media.scrape

import com.github.mytv.box.media.RouteDispatcher
import com.github.mytv.box.media.TestHttp
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** 发现页（S24）用到的 TMDB 只读接口：路径、参数与类型标记。 */
class TmdbCatalogTest {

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

    private fun client() =
        TmdbClient(TmdbConfig(apiKey = "k", apiBaseUrl = server.url("/3/").toString(), imageBaseUrl = "https://img.example/t/p/"), TestHttp.client)

    @Test
    fun trendingSendsWindowLanguageAndMarksType() = runBlocking {
        val page = client().trending(TmdbType.Movie, "week")
        assertEquals(603, page.results.first().id)
        assertEquals(TmdbType.Movie, page.results.first().type)
        val req = dispatcher.requests.last()
        assertEquals("/3/trending/movie/week", req.url.encodedPath)
        assertEquals("zh-CN", req.url.queryParameter("language"))
        assertEquals("false", req.url.queryParameter("include_adult"))
    }

    @Test
    fun discoverSendsGenreSortAndVoteFloor() = runBlocking {
        val page = client().discover(TmdbType.Movie, genres = "9648", voteCountGte = 50)
        assertEquals(2, page.results.size)
        val req = dispatcher.requests.last()
        assertEquals("/3/discover/movie", req.url.encodedPath)
        assertEquals("9648", req.url.queryParameter("with_genres"))
        assertEquals("popularity.desc", req.url.queryParameter("sort_by"))
        assertEquals("50", req.url.queryParameter("vote_count.gte"))
        assertEquals("zh-CN", req.url.queryParameter("language"))
    }

    @Test
    fun onTheAirAndTopRatedUseTvAndMovieTypes() = runBlocking {
        val airing = client().onTheAir()
        assertEquals(TmdbType.Tv, airing.results.first().type)
        assertEquals("/3/tv/on_the_air", dispatcher.requests.last().url.encodedPath)

        val top = client().topRated(TmdbType.Movie)
        assertEquals(TmdbType.Movie, top.results.first().type)
        assertEquals("/3/movie/top_rated", dispatcher.requests.last().url.encodedPath)
    }

    @Test
    fun genresReturnLocalizedNames() = runBlocking {
        val genres = client().genres(TmdbType.Movie)
        assertEquals(listOf("悬疑", "科幻", "动画"), genres.map { it.name })
        assertEquals("zh-CN", dispatcher.requests.last().url.queryParameter("language"))
    }

    @Test
    fun tvSummaryDoesNotAppendCreditsOrImages() = runBlocking {
        val tv = client().tvSummary(1396)
        assertEquals("绝命毒师", tv.name)
        assertEquals(17419, tv.credits?.cast?.firstOrNull()?.id ?: -1)
        val req = dispatcher.requests.last { it.url.encodedPath == "/3/tv/1396" }
        assertEquals(null, req.url.queryParameter("append_to_response"))
    }
}
