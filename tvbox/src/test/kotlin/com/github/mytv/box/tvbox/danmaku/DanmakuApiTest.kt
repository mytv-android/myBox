package com.github.mytv.box.tvbox.danmaku

import com.github.mytv.box.tvbox.RoutedServer
import com.github.mytv.box.tvbox.jsonResponse
import com.github.mytv.box.tvbox.notFound
import com.github.mytv.box.tvbox.testClient
import com.github.mytv.box.tvbox.textResponse
import com.github.mytv.box.tvbox.xmlResponse
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class DanmakuApiTest {

    // ---- 响应构造 ----

    private fun ep(id: Int, title: String, number: String? = null): String =
        """{"episodeId":$id,"episodeTitle":"$title"${number?.let { ",\"episodeNumber\":\"$it\"" }.orEmpty()}}"""

    private fun anime(id: Int, title: String, type: String = "tvseries", episodes: List<String>, extra: String = ""): String =
        """{"animeId":$id,"animeTitle":"$title","type":"$type","typeDescription":"x"$extra,"episodes":[${episodes.joinToString(",")}]}"""

    private fun animes(vararg items: String): String = """{"hasMore":false,"animes":[${items.joinToString(",")}],"errorCode":0,"success":true}"""

    private val comments =
        """{"count":2,"comments":[{"cid":1,"p":"3,5,16711680,[BiliBili]u","m":"第二条"},{"cid":2,"p":"1.5,1,16777215,[Gamer]v","m":"第一条"}]}"""

    private val expectedComments = listOf(
        DanmakuItem(1500, DanmakuItem.MODE_SCROLL, 0xFFFFFF, 25, "第一条"),
        DanmakuItem(3000, DanmakuItem.MODE_TOP, 0xFF0000, 25, "第二条"),
    )

    private val bilibiliXml =
        """<?xml version="1.0" encoding="UTF-8"?><i><d p="2.5,1,25,16777215,0,0,a,1">文件弹幕</d></i>"""

    private val RecordedRequest.path: String get() = url.encodedPath
    private fun RecordedRequest.q(name: String): String? = url.queryParameter(name)

    private fun formFields(request: RecordedRequest): Map<String, String> =
        request.body?.utf8().orEmpty().split('&').filter { it.isNotEmpty() }.associate { pair ->
            URLDecoder.decode(pair.substringBefore('='), "UTF-8") to URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8")
        }

    private fun disconnect(): MockResponse = MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()

    // ---------------------------------------------------------------------------------------------
    // 形态 3：dandanplay 兼容接口
    // ---------------------------------------------------------------------------------------------

    @Test
    fun find_episodesHit_thenComment() = runTest {
        RoutedServer { req ->
            when {
                req.path == "/api/v2/search/episodes" && req.q("anime") == "庆余年" && req.q("episode") == "3" -> jsonResponse(
                    animes(anime(100, "庆余年 第二季(2024)", episodes = listOf(ep(1001, "第1集"), ep(1002, "第2集"), ep(1003, "第3集"), ep(1013, "第13集")))),
                )
                req.path == "/api/v2/comment/1003" && req.q("format") == "json" -> jsonResponse(comments)
                else -> notFound()
            }
        }.use { server ->
            val items = DefaultDanmakuApi(testClient(), server.url("/")).find("庆余年", "第3集")
            assertEquals(expectedComments, items)
            assertEquals(listOf("/api/v2/search/episodes", "/api/v2/comment/1003"), server.requests.map { it.path })
        }
    }

    @Test
    fun find_episodeNumberDowngrade_thenMatchByEpisodeNumberField() = runTest {
        RoutedServer { req ->
            when {
                req.path == "/api/v2/search/episodes" && req.q("episode") != null -> jsonResponse(animes())
                req.path == "/api/v2/search/episodes" -> jsonResponse(
                    animes(anime(200, "某剧", episodes = listOf(ep(2001, "【qq】 开端", "1"), ep(2005, "【qq】 结局之前", "5")))),
                )
                req.path == "/api/v2/comment/2005" -> jsonResponse(comments)
                else -> notFound()
            }
        }.use { server ->
            val items = DefaultDanmakuApi(testClient(), server.url("/")).find("某剧", "5")
            assertEquals(expectedComments, items)
            assertEquals(
                listOf("5", null),
                server.requests.filter { it.path == "/api/v2/search/episodes" }.map { it.q("episode") },
            )
            assertEquals("/api/v2/comment/2005", server.requests.last().path)
        }
    }

    @Test
    fun find_animeSearch_bangumi_comment() = runTest {
        RoutedServer { req ->
            when (req.path) {
                "/api/v2/search/episodes" -> jsonResponse(animes())
                "/api/v2/search/anime" -> if (req.q("keyword") == "鬼灭之刃") {
                    jsonResponse("""{"animes":[{"animeId":300,"bangumiId":"300","animeTitle":"鬼灭之刃","type":"tvseries","episodeCount":2}],"success":true}""")
                } else {
                    notFound()
                }
                "/api/v2/bangumi/300" -> jsonResponse(
                    """{"bangumi":{"animeId":300,"animeTitle":"鬼灭之刃","type":"tvseries","episodes":[""" +
                        """{"episodeId":"3001","episodeTitle":"第1话 残酷","episodeNumber":"1"},""" +
                        """{"episodeId":"3099","episodeTitle":"特别篇","episodeNumber":"S1"},""" +
                        """{"episodeId":"3002","episodeTitle":"第2话 培育师","episodeNumber":"2"}]},"success":true}""",
                )
                "/api/v2/comment/3002" -> jsonResponse(comments)
                else -> notFound()
            }
        }.use { server ->
            val items = DefaultDanmakuApi(testClient(), server.url("/")).find("鬼灭之刃", "第2集")
            assertEquals(expectedComments, items)
            assertEquals(
                listOf("/api/v2/search/episodes", "/api/v2/search/episodes", "/api/v2/search/anime", "/api/v2/bangumi/300", "/api/v2/comment/3002"),
                server.requests.map { it.path },
            )
        }
    }

    @Test
    fun find_movieFallback_prefersMandarin_orCantoneseWhenAsked() = runTest {
        RoutedServer { req ->
            when (req.path) {
                "/api/v2/search/episodes" -> jsonResponse(
                    animes(
                        anime(400, "流浪地球(2019)【电影】", type = "电影", episodes = listOf(ep(401, "【粤语】 流浪地球"), ep(402, "【国语】 流浪地球"))),
                    ),
                )
                "/api/v2/comment/401", "/api/v2/comment/402" -> jsonResponse(comments)
                else -> notFound()
            }
        }.use { server ->
            val api = DefaultDanmakuApi(testClient(), server.url("/"))
            assertEquals(expectedComments, api.find("流浪地球", "正片"))
            assertEquals("/api/v2/comment/402", server.requests.last().path)
            // 「正片」提不出集号：只搜一次（不带 episode），也不去搜番剧
            assertEquals(listOf("/api/v2/search/episodes", "/api/v2/comment/402"), server.requests.map { it.path })

            assertEquals(expectedComments, api.find("流浪地球", "粤语版"))
            assertEquals("/api/v2/comment/401", server.requests.last().path)
        }
    }

    @Test
    fun find_movieResultWithoutMatch_doesNotSearchAnime() = runTest {
        RoutedServer { req ->
            when (req.path) {
                "/api/v2/search/episodes" -> jsonResponse(animes("""{"animeId":5,"animeTitle":"某电影","type":"电影","episodes":[{"episodeTitle":"没有 id"}]}"""))
                else -> notFound()
            }
        }.use { server ->
            assertEquals(emptyList<DanmakuItem>(), DefaultDanmakuApi(testClient(), server.url("/")).find("某电影", "正片"))
            assertTrue(server.requests.none { it.path == "/api/v2/search/anime" })
        }
    }

    @Test
    fun find_yearPrefersMatchingAnime() = runTest {
        RoutedServer { req ->
            when (req.path) {
                "/api/v2/search/episodes" -> jsonResponse(animes())
                "/api/v2/search/anime" -> jsonResponse(
                    """{"animes":[{"animeId":11,"animeTitle":"三体","startDate":"2023-01-15T00:00:00"},{"animeId":22,"animeTitle":"三体","startDate":"2024-03-21T00:00:00"}]}""",
                )
                "/api/v2/bangumi/22" -> jsonResponse("""{"bangumi":{"type":"tvseries","episodes":[{"episodeId":2201,"episodeTitle":"第1集"}]}}""")
                "/api/v2/bangumi/11" -> jsonResponse("""{"bangumi":{"type":"tvseries","episodes":[{"episodeId":1101,"episodeTitle":"第1集"}]}}""")
                "/api/v2/comment/2201", "/api/v2/comment/1101" -> jsonResponse(comments)
                else -> notFound()
            }
        }.use { server ->
            val api = DefaultDanmakuApi(testClient(), server.url("/"))
            assertEquals(expectedComments, api.find("三体", "1", year = 2024))
            assertEquals("/api/v2/comment/2201", server.requests.last().path)
            assertEquals(expectedComments, api.find("三体", "1"))
            assertEquals("/api/v2/comment/1101", server.requests.last().path)
        }
    }

    @Test
    fun find_appliesNameTransformToTitleAndEpisode() = runTest {
        RoutedServer { req ->
            when {
                req.path == "/api/v2/search/episodes" && req.q("anime") == "庆余年" ->
                    jsonResponse(animes(anime(1, "庆余年", episodes = listOf(ep(11, "第1集")))))
                req.path == "/api/v2/comment/11" -> jsonResponse(comments)
                else -> notFound()
            }
        }.use { server ->
            val t2s = mapOf('慶' to '庆', '餘' to '余')
            val api = DefaultDanmakuApi(testClient(), server.url("/"), nameTransform = { s -> s.map { t2s[it] ?: it }.joinToString("") })
            assertEquals(expectedComments, api.find("  慶餘年 ", "第1集"))
            assertEquals("庆余年", server.requests.first().q("anime"))
        }
    }

    @Test
    fun baseUrlWithDefaultToken_isStripped() = runTest {
        RoutedServer { req ->
            when (req.path) {
                "/api/v2/search/episodes" -> jsonResponse(animes(anime(1, "片", episodes = listOf(ep(11, "第1集")))))
                "/api/v2/comment/11" -> jsonResponse(comments)
                else -> notFound()
            }
        }.use { server ->
            assertEquals(expectedComments, DefaultDanmakuApi(testClient(), server.url("/87654321/")).find("片", "1"))
            assertTrue(server.requests.all { !it.path.contains("87654321") })
        }
    }

    @Test
    fun normalizeBaseUrl_andForm() {
        assertEquals("https://logvardanmu.konfan.cn", DefaultDanmakuApi.normalizeBaseUrl("https://logvardanmu.konfan.cn/87654321"))
        assertEquals("https://x.com", DefaultDanmakuApi.normalizeBaseUrl(" https://x.com/87654321/ "))
        assertEquals("https://x.com", DefaultDanmakuApi.normalizeBaseUrl("https://x.com/danmaku/"))
        assertEquals("https://x.com", DefaultDanmakuApi.normalizeBaseUrl("https://x.com/87654321/danmaku"))
        assertEquals("https://x.com/api", DefaultDanmakuApi.normalizeBaseUrl("https://x.com/api//"))
        assertEquals("https://x.com/87654321/v", DefaultDanmakuApi.normalizeBaseUrl("https://x.com/87654321/v"))

        assertEquals(DefaultDanmakuApi.Form.PLACEHOLDER, DefaultDanmakuApi.formOf("https://x.com/s?anime={name}&episode={episode}"))
        assertEquals(DefaultDanmakuApi.Form.PLACEHOLDER, DefaultDanmakuApi.formOf("https://x.com/s/{name}"))
        assertEquals(DefaultDanmakuApi.Form.LEGACY, DefaultDanmakuApi.formOf("https://x.com/danmaku/"))
        assertEquals(DefaultDanmakuApi.Form.V2, DefaultDanmakuApi.formOf("https://x.com/87654321"))
        assertEquals(DefaultDanmakuApi.Form.V2, DefaultDanmakuApi.formOf(DanmakuSettings.DEFAULT_API))
    }

    @Test
    fun episodeNumberExtraction() {
        val cases = mapOf(
            "3" to 3, "03" to 3, "第3集" to 3, "第 12 话" to 12, "第1季第3集" to 3, "S01E03" to 3, "EP07" to 7,
            "Episode 9" to 9, "第3集 2024-01-05" to 3, "2024-01-05期" to 2024, "正片" to -1, "" to -1, "HD中字" to -1,
        )
        for ((text, expected) in cases) assertEquals(text, expected, DefaultDanmakuApi.episodeNumber(text))
        assertEquals(-1, DefaultDanmakuApi.episodeNumber(null))
        assertEquals(5, DefaultDanmakuApi.parseEpisodeNumber("5"))
        assertEquals(5, DefaultDanmakuApi.parseEpisodeNumber("5.0"))
        assertEquals(-1, DefaultDanmakuApi.parseEpisodeNumber("S1"))
        assertEquals(-1, DefaultDanmakuApi.parseEpisodeNumber(null))
    }

    // ---------------------------------------------------------------------------------------------
    // 重试、过期丢弃、取消
    // ---------------------------------------------------------------------------------------------

    @Test
    fun networkErrorIsRetried_thenSucceeds() = runTest {
        val failures = AtomicInteger()
        RoutedServer { req ->
            when (req.path) {
                "/api/v2/search/episodes" ->
                    if (failures.getAndIncrement() < 2) disconnect() else jsonResponse(animes(anime(1, "片", episodes = listOf(ep(11, "第1集")))))
                "/api/v2/comment/11" -> jsonResponse(comments)
                else -> notFound()
            }
        }.use { server ->
            assertEquals(expectedComments, DefaultDanmakuApi(testClient(), server.url("/")).find("片", "1"))
            assertTrue(server.requests.count { it.path == "/api/v2/search/episodes" } >= 3)
            assertTrue(server.requests.none { it.path == "/api/v2/search/anime" })
        }
    }

    @Test
    fun networkErrorRetriesExhausted_goStraightToAnimeSearch() = runTest {
        RoutedServer { req ->
            when (req.path) {
                "/api/v2/search/episodes" -> disconnect()
                "/api/v2/search/anime" -> jsonResponse("""{"animes":[{"animeId":7,"animeTitle":"片"}]}""")
                "/api/v2/bangumi/7" -> jsonResponse("""{"bangumi":{"episodes":[{"episodeId":71,"episodeTitle":"第1集"},{"episodeId":72,"episodeTitle":"第2集"}]}}""")
                "/api/v2/comment/72" -> jsonResponse(comments)
                else -> notFound()
            }
        }.use { server ->
            assertEquals(expectedComments, DefaultDanmakuApi(testClient(), server.url("/")).find("片", "2"))
            val paths = server.requests.map { it.path }
            // 第一次（带集号）最多 1 + 2 次；重试用尽后不做集号降级，直接搜番剧
            assertTrue(paths.toString(), paths.count { it == "/api/v2/search/episodes" } >= 3)
            assertEquals(listOf("/api/v2/search/anime", "/api/v2/bangumi/7", "/api/v2/comment/72"), paths.filter { it != "/api/v2/search/episodes" })
        }
    }

    @Test
    fun staleResponseIsDropped() = runTest {
        val oldArrived = CountDownLatch(1)
        val releaseOld = CountDownLatch(1)
        RoutedServer { req ->
            when {
                req.path == "/api/v2/search/episodes" && req.q("anime") == "旧剧" -> {
                    oldArrived.countDown()
                    releaseOld.await(10, TimeUnit.SECONDS)
                    jsonResponse(animes(anime(1, "旧剧", episodes = listOf(ep(9001, "第1集")))))
                }
                req.path == "/api/v2/search/episodes" && req.q("anime") == "新剧" ->
                    jsonResponse(animes(anime(2, "新剧", episodes = listOf(ep(9002, "第1集")))))
                req.path.startsWith("/api/v2/comment/") -> jsonResponse(comments)
                else -> notFound()
            }
        }.use { server ->
            try {
                val api = DefaultDanmakuApi(testClient(), server.url("/"))
                val old = async { api.find("旧剧", "1") }
                yield()
                assertTrue(oldArrived.await(10, TimeUnit.SECONDS))
                assertEquals(expectedComments, api.find("新剧", "1"))
                releaseOld.countDown()
                assertEquals(emptyList<DanmakuItem>(), old.await())
                // 过期的旧搜索不会再去取 9001 的弹幕
                assertTrue(server.requests.none { it.path == "/api/v2/comment/9001" })
            } finally {
                releaseOld.countDown()
            }
        }
    }

    @Test
    fun cancel_dropsInFlightCall() = runTest {
        val arrived = CountDownLatch(1)
        val release = CountDownLatch(1)
        RoutedServer { req ->
            when (req.path) {
                "/api/v2/search/episodes" -> {
                    arrived.countDown()
                    release.await(10, TimeUnit.SECONDS)
                    jsonResponse(animes(anime(1, "片", episodes = listOf(ep(11, "第1集")))))
                }
                "/api/v2/comment/11" -> jsonResponse(comments)
                else -> notFound()
            }
        }.use { server ->
            try {
                val api = DefaultDanmakuApi(testClient(), server.url("/"))
                val call = async { api.find("片", "1") }
                yield()
                assertTrue(arrived.await(10, TimeUnit.SECONDS))
                api.cancel()
                release.countDown()
                assertEquals(emptyList<DanmakuItem>(), call.await())
                assertTrue(server.requests.none { it.path == "/api/v2/comment/11" })
            } finally {
                release.countDown()
            }
        }
    }

    @Test
    fun coroutineCancellationPropagates() = runTest {
        val release = CountDownLatch(1)
        RoutedServer {
            release.await(10, TimeUnit.SECONDS)
            jsonResponse(animes())
        }.use { server ->
            try {
                // 如果 CancellationException 被吞掉，find 会正常返回空列表，withTimeoutOrNull 就不是 null
                val result = withTimeoutOrNull(1_000) { DefaultDanmakuApi(testClient(), server.url("/")).find("片", "1") }
                assertNull(result)
            } finally {
                release.countDown()
            }
        }
    }

    @Test
    fun badResponses_returnEmptyWithoutThrowing() = runTest {
        RoutedServer { req ->
            when (req.path) {
                "/api/v2/search/episodes" -> textResponse("<html>502</html>", code = 200)
                "/api/v2/search/anime" -> jsonResponse("""{"animes":[{"animeId":1}]}""")
                "/api/v2/bangumi/1" -> jsonResponse("oops", code = 500)
                else -> notFound()
            }
        }.use { server ->
            val api = DefaultDanmakuApi(testClient(), server.url("/"))
            assertEquals(emptyList<DanmakuItem>(), api.find("片", "1"))
            assertEquals(emptyList<DanmakuMatch>(), api.search("片"))
            assertEquals(emptyList<DanmakuItem>(), api.comments(DanmakuMatch("x", "not a url")))
            assertEquals(emptyList<DanmakuItem>(), api.comments(DanmakuMatch("x", server.url("/missing.xml"))))
        }
    }

    @Test
    fun blankTitle_makesNoRequest() = runTest {
        RoutedServer { notFound() }.use { server ->
            val api = DefaultDanmakuApi(testClient(), server.url("/"))
            assertEquals(emptyList<DanmakuItem>(), api.find("  ", "1"))
            assertEquals(emptyList<DanmakuMatch>(), api.search(""))
            assertTrue(server.requests.isEmpty())
        }
    }

    // ---------------------------------------------------------------------------------------------
    // search → comments
    // ---------------------------------------------------------------------------------------------

    @Test
    fun search_listsAllEpisodes_thenCommentsLoadsChosenOne() = runTest {
        RoutedServer { req ->
            when {
                req.path == "/api/v2/search/episodes" && req.q("episode") == null -> jsonResponse(
                    animes(
                        anime(1, "庆余年", episodes = listOf(ep(1001, "第1集"), ep(1002, "第2集"))),
                        anime(2, "庆余年 第二季", episodes = listOf(ep(2001, "第1集"))),
                    ),
                )
                req.path == "/api/v2/comment/1002" && req.q("format") == "json" -> jsonResponse(comments)
                else -> notFound()
            }
        }.use { server ->
            val api = DefaultDanmakuApi(testClient(), server.url("/"))
            val matches = api.search("庆余年", "第2集")
            assertEquals(listOf("庆余年 第1集", "庆余年 第2集", "庆余年 第二季 第1集"), matches.map { it.title })
            assertEquals(listOf("1001", "1002", "2001"), matches.map { it.episodeId })
            assertEquals(server.url("/api/v2/comment/1002?format=json"), matches[1].url)
            assertEquals("庆余年", matches[1].animeTitle)
            assertEquals("第2集", matches[1].episodeTitle)
            assertEquals(expectedComments, api.comments(matches[1]))
            assertEquals(listOf(3000L), api.comments(matches[1], startPositionMs = 2000).map { it.timeMs })
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 形态 1：占位符；形态 2：旧版 POST
    // ---------------------------------------------------------------------------------------------

    @Test
    fun placeholderForm_getWithEncodedValues_thenLoadsRelativeUrl() = runTest {
        RoutedServer { req ->
            when (req.path) {
                "/dm/search" -> jsonResponse("""{"code":0,"url":"/files/ep3.xml"}""")
                "/files/ep3.xml" -> xmlResponse(bilibiliXml)
                else -> notFound()
            }
        }.use { server ->
            val api = DefaultDanmakuApi(testClient(), server.url("/dm/search") + "?wd={name}&ep={episode}")
            assertEquals(listOf(DanmakuItem(2500, text = "文件弹幕")), api.find("A & B 庆余年", "第3集"))
            val first = server.requests.first()
            assertEquals("GET", first.method)
            assertEquals("A & B 庆余年", first.q("wd"))
            assertEquals("第3集", first.q("ep"))
            assertTrue(server.requests.none { it.path.startsWith("/api/v2/") })
        }
    }

    @Test
    fun placeholderForm_responseIsDanmakuItself() = runTest {
        RoutedServer { req ->
            if (req.path == "/dmku/") jsonResponse("""{"code":23,"danmuku":[[1.5,"top","#ff0000","","直接返回"]]}""") else notFound()
        }.use { server ->
            val api = DefaultDanmakuApi(testClient(), server.url("/dmku/") + "?ac=dm&id={name}")
            assertEquals(listOf(DanmakuItem(1500, DanmakuItem.MODE_TOP, 0xFF0000, 25, "直接返回")), api.find("片", ""))
            // search 列出的候选就是请求地址本身，comments 再 GET 一次
            val matches = api.search("片")
            assertEquals(1, matches.size)
            assertEquals("片", matches[0].title)
            assertEquals(listOf("直接返回"), api.comments(matches[0]).map { it.text })
        }
    }

    @Test
    fun placeholderForm_searchList() = runTest {
        RoutedServer { req ->
            when (req.path) {
                "/s" -> jsonResponse("""{"data":[{"name":"第1集","url":"${req.url.resolve("/a.xml")}"},{"title":"第2集","url":"/b.xml"},{"name":"无地址"}]}""")
                "/b.xml" -> xmlResponse(bilibiliXml)
                else -> notFound()
            }
        }.use { server ->
            val api = DefaultDanmakuApi(testClient(), server.url("/s") + "?q={name}")
            val matches = api.search("片")
            assertEquals(listOf("第1集", "第2集"), matches.map { it.title })
            assertEquals(listOf(server.url("/a.xml"), server.url("/b.xml")), matches.map { it.url })
            assertEquals(listOf("文件弹幕"), api.comments(matches[1]).map { it.text })
        }
    }

    @Test
    fun legacyPostForm_nameAndEpisodeFields() = runTest {
        RoutedServer { req ->
            when (req.path) {
                "/danmaku" -> if (req.method == "POST") {
                    jsonResponse("""[{"name":"第3集","url":"/files/ep3.json"}]""")
                } else {
                    notFound()
                }
                "/files/ep3.json" -> jsonResponse(comments)
                else -> notFound()
            }
        }.use { server ->
            val api = DefaultDanmakuApi(testClient(), server.url("/danmaku"))
            assertEquals(expectedComments, api.find("庆余年", "第3集"))
            val post = server.requests.first()
            assertEquals("POST", post.method)
            assertTrue(post.headers["Content-Type"].orEmpty().startsWith("application/x-www-form-urlencoded"))
            assertEquals(mapOf("name" to "庆余年", "episode" to "第3集"), formFields(post))
            assertTrue(server.requests.none { it.path.startsWith("/api/v2/") })
        }
    }

    @Test
    fun legacyPostForm_plainTextUrlResponse() = runTest {
        RoutedServer { req ->
            when (req.path) {
                "/x/danmaku/" -> textResponse("${req.url.resolve("/f.xml")}\n")
                "/f.xml" -> xmlResponse(bilibiliXml)
                else -> notFound()
            }
        }.use { server ->
            assertEquals(listOf("文件弹幕"), DefaultDanmakuApi(testClient(), server.url("/x/danmaku/")).find("片", "1").map { it.text })
        }
    }

    @Test
    fun legacyPostForm_fallsBackToV2OnStrippedBase() = runTest {
        RoutedServer { req ->
            when (req.path) {
                "/danmaku" -> notFound()
                "/api/v2/search/episodes" -> jsonResponse(animes(anime(1, "片", episodes = listOf(ep(11, "第1集")))))
                "/api/v2/comment/11" -> jsonResponse(comments)
                else -> notFound()
            }
        }.use { server ->
            assertEquals(expectedComments, DefaultDanmakuApi(testClient(), server.url("/danmaku")).find("片", "1"))
            assertEquals(listOf("/danmaku", "/api/v2/search/episodes", "/api/v2/comment/11"), server.requests.map { it.path })
        }
    }
}
