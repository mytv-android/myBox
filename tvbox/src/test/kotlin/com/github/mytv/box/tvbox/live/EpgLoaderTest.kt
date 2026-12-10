package com.github.mytv.box.tvbox.live

import com.github.mytv.box.tvbox.RoutedServer
import com.github.mytv.box.tvbox.bytesResponse
import com.github.mytv.box.tvbox.jsonResponse
import com.github.mytv.box.tvbox.notFound
import com.github.mytv.box.tvbox.testClient
import com.github.mytv.box.tvbox.textResponse
import com.github.mytv.box.tvbox.xmlResponse
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

class EpgLoaderTest {
    private fun t(iso: String): Long = OffsetDateTime.parse(iso).toInstant().toEpochMilli()

    private val date = LocalDate.of(2024, 1, 1)

    private val json = """{"date":"2024-01-01","channel_name":"CCTV1","epg_data":[
        {"title":"朝闻天下","start":"06:00","end":"08:35"},
        {"title":"新闻30分","start":"12:00","end":"12:30"}]}"""

    private val xmltv = """<?xml version="1.0" encoding="UTF-8"?>
        <tv>
          <channel id="CCTV1"><icon src="http://logo/1.png"/><display-name>CCTV1综合</display-name></channel>
          <channel id="湖南卫视"><display-name>湖南卫视</display-name></channel>
          <programme start="20240101120000 +0800" stop="20240101130000 +0800" channel="CCTV1"><title>新闻30分</title></programme>
          <programme start="20240101190000 +0800" stop="20240101193000 +0800" channel="湖南卫视"><title>湖南新闻联播</title></programme>
          <programme start="20240102190000 +0800" stop="20240102193000 +0800" channel="湖南卫视"><title>次日新闻</title></programme>
        </tv>"""

    private fun gzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    @Test
    fun template_perChannelJson_encodesQuery(): Unit = runBlocking {
        RoutedServer { jsonResponse(json) }.use { server ->
            val channel = LiveChannel(name = "CCTV1 综合", epg = server.url("/epg") + "?ch={name}&date={date}")
            val result = EpgLoader(testClient()).load(channel, date)
            assertEquals(listOf("朝闻天下", "新闻30分"), result.map { it.title })
            assertEquals(t("2024-01-01T06:00+08:00"), result[0].startMs)
            val request = server.requests.single()
            assertEquals("/epg?ch=CCTV1%20%E7%BB%BC%E5%90%88&date=2024-01-01", request.target)
            assertEquals("CCTV1 综合", request.url.queryParameter("ch"))
        }
    }

    @Test
    fun sourceEpg_withoutPlaceholders_getsFallbackQuery(): Unit = runBlocking {
        RoutedServer { jsonResponse(json) }.use { server ->
            val channel = LiveChannel(name = "央视一套", tvgName = "CCTV1")
            val result = EpgLoader(testClient()).load(channel, date, sourceEpg = server.url("/api/epg"))
            assertEquals(2, result.size)
            assertEquals("/api/epg?ch=CCTV1&date=2024-01-01", server.requests.single().target)
        }
    }

    @Test
    fun xmltvFromPlaylist_isCachedAcrossChannels(): Unit = runBlocking {
        RoutedServer { xmlResponse(xmltv) }.use { server ->
            val loader = EpgLoader(testClient())
            val urls = listOf(server.url("/e.xml"))
            val cctv1 = loader.load(LiveChannel(name = "CCTV-1 综合"), date, playlistEpgUrls = urls)
            val hunan = loader.load(LiveChannel(name = "湖南卫视"), date, playlistEpgUrls = urls)
            val hunanTomorrow = loader.load(LiveChannel(name = "湖南卫视"), date.plusDays(1), playlistEpgUrls = urls)
            assertEquals(listOf("新闻30分"), cctv1.map { it.title })
            assertEquals(listOf("湖南新闻联播"), hunan.map { it.title })
            assertEquals(listOf("次日新闻"), hunanTomorrow.map { it.title })
            assertEquals(1, server.requests.size)
            assertEquals("http://logo/1.png", loader.cachedIcon(LiveChannel(name = "CCTV1")))
        }
    }

    @Test
    fun xmltvGzipFromSourceEpg(): Unit = runBlocking {
        val gz = gzip(xmltv.toByteArray())
        RoutedServer { bytesResponse(gz, "application/octet-stream") }.use { server ->
            val result = EpgLoader(testClient()).load(LiveChannel(name = "CCTV1"), date, sourceEpg = server.url("/e.xml.gz"))
            assertEquals(listOf("新闻30分"), result.map { it.title })
        }
    }

    @Test
    fun fallsBackInOrder_channelThenSourceThenPlaylist(): Unit = runBlocking {
        RoutedServer { request ->
            when (request.url.encodedPath) {
                "/channel" -> notFound()
                "/source" -> jsonResponse("""{"epg_data":[]}""")
                "/e.xml" -> xmlResponse(xmltv)
                else -> notFound()
            }
        }.use { server ->
            val channel = LiveChannel(name = "CCTV1", epg = server.url("/channel") + "?ch={name}&date={date}")
            val result = EpgLoader(testClient()).load(
                channel, date,
                sourceEpg = server.url("/source") + "?id={id}",
                playlistEpgUrls = listOf(server.url("/e.xml")),
            )
            assertEquals(listOf("新闻30分"), result.map { it.title })
            assertEquals(listOf("/channel", "/source", "/e.xml"), server.requests.map { it.url.encodedPath })
        }
    }

    @Test
    fun sourceEpgListAndDuplicateTemplatesRequestedOnce(): Unit = runBlocking {
        RoutedServer { request ->
            if (request.url.encodedPath == "/e.xml") xmlResponse(xmltv) else jsonResponse("{}")
        }.use { server ->
            val template = server.url("/api") + "?ch={name}&date={date}"
            // 列表解析器把源级模板继承到频道上，源级再给一次：同一地址只请求一次
            val channel = LiveChannel(name = "湖南卫视", epg = template)
            val result = EpgLoader(testClient()).load(channel, date, sourceEpg = template + "," + server.url("/e.xml"))
            assertEquals(listOf("湖南新闻联播"), result.map { it.title })
            assertEquals(listOf("/api", "/e.xml"), server.requests.map { it.url.encodedPath })
        }
    }

    @Test
    fun perChannelXmlResponse_usesSoleChannelWhenNamesDiffer(): Unit = runBlocking {
        val single = """<tv><channel id="1001"><display-name>综合</display-name></channel>
            <programme start="20240101120000 +0800" stop="20240101130000 +0800" channel="1001"><title>新闻30分</title></programme></tv>"""
        RoutedServer { textResponse(single, contentType = "text/plain") }.use { server ->
            val channel = LiveChannel(name = "CCTV1", epg = server.url("/x") + "?ch={name}&date={date}")
            assertEquals(listOf("新闻30分"), EpgLoader(testClient()).load(channel, date).map { it.title })
        }
    }

    @Test
    fun nonUrlEpgValuesAreIgnored(): Unit = runBlocking {
        RoutedServer { jsonResponse(json) }.use { server ->
            val loader = EpgLoader(testClient())
            assertTrue(loader.load(LiveChannel(name = "CCTV1", epg = "cctv1"), date).isEmpty())
            assertTrue(loader.load(LiveChannel(name = "CCTV1"), date).isEmpty())
            assertEquals(0, server.requests.size)
            val sources = loader.sources(
                LiveChannel(name = "x", epg = "http://a/?ch={name}&date={date},http://b/e.xml"),
                sourceEpg = "http://c/api?fields=a,b",
                playlistEpgUrls = listOf("http://d/epg", "not-a-url"),
            )
            assertEquals(
                listOf(
                    EpgLoader.EpgSource.PerChannel("http://a/?ch={name}&date={date}"),
                    EpgLoader.EpgSource.XmlTv("http://b/e.xml"),
                    EpgLoader.EpgSource.PerChannel("http://c/api?fields=a,b"),
                    EpgLoader.EpgSource.XmlTv("http://d/epg"),
                ),
                sources,
            )
        }
    }

    @Test
    fun failedXmltvIsNotRetriedUntilBackoffExpires(): Unit = runBlocking {
        var now = 1_000_000L
        RoutedServer { notFound() }.use { server ->
            val loader = EpgLoader(testClient()) { now }
            val urls = listOf(server.url("/e.xml"))
            assertTrue(loader.load(LiveChannel(name = "CCTV1"), date, playlistEpgUrls = urls).isEmpty())
            assertTrue(loader.load(LiveChannel(name = "湖南卫视"), date, playlistEpgUrls = urls).isEmpty())
            assertEquals(1, server.requests.size)
            now += EpgLoader.FAILURE_TTL_MS + 1
            loader.load(LiveChannel(name = "CCTV1"), date, playlistEpgUrls = urls)
            assertEquals(2, server.requests.size)
        }
    }

    @Test
    fun xmltvCacheExpires(): Unit = runBlocking {
        var now = 1_000_000L
        RoutedServer { xmlResponse(xmltv) }.use { server ->
            val loader = EpgLoader(testClient()) { now }
            val urls = listOf(server.url("/e.xml"))
            loader.load(LiveChannel(name = "CCTV1"), date, playlistEpgUrls = urls)
            loader.load(LiveChannel(name = "CCTV1"), date, playlistEpgUrls = urls)
            assertEquals(1, server.requests.size)
            now += EpgLoader.XMLTV_TTL_MS + 1
            assertEquals(1, loader.load(LiveChannel(name = "CCTV1"), date, playlistEpgUrls = urls).size)
            assertEquals(2, server.requests.size)
            loader.clearCache()
            loader.load(LiveChannel(name = "CCTV1"), date, playlistEpgUrls = urls)
            assertEquals(3, server.requests.size)
        }
    }

    @Test
    fun cancellationCancelsDownloadAndAllowsRetry(): Unit = runBlocking {
        val release = CountDownLatch(1)
        RoutedServer { request ->
            if (request.url.encodedPath == "/slow.xml") release.await(10, TimeUnit.SECONDS)
            xmlResponse(xmltv)
        }.use { server ->
            try {
                val loader = EpgLoader(testClient())
                val urls = listOf(server.url("/slow.xml"))
                val job = async(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
                    loader.load(LiveChannel(name = "CCTV1"), date, playlistEpgUrls = urls)
                }
                withTimeout(5_000) { while (server.requests.isEmpty()) delay(10) }
                val begin = System.nanoTime()
                job.cancel()
                job.join()
                assertTrue(job.isCancelled)
                assertTrue("取消应立即生效", System.nanoTime() - begin < TimeUnit.SECONDS.toNanos(2))
                release.countDown()
                // 取消不算失败：马上可以重新加载
                val retry = withTimeout(5_000) { loader.load(LiveChannel(name = "CCTV1"), date, playlistEpgUrls = urls) }
                assertEquals(listOf("新闻30分"), retry.map { it.title })
                assertEquals(2, server.requests.size)
            } finally {
                release.countDown()
            }
        }
    }

    @Test
    fun concurrentLoadsShareOneDownload_andOneCancelDoesNotAffectOthers(): Unit = runBlocking {
        val release = CountDownLatch(1)
        RoutedServer { release.await(10, TimeUnit.SECONDS); xmlResponse(xmltv) }.use { server ->
            try {
                val loader = EpgLoader(testClient())
                val urls = listOf(server.url("/e.xml"))
                val first = async(Dispatchers.Default) { loader.load(LiveChannel(name = "CCTV1"), date, playlistEpgUrls = urls) }
                val second = async(Dispatchers.Default) { loader.load(LiveChannel(name = "湖南卫视"), date, playlistEpgUrls = urls) }
                withTimeout(5_000) { while (server.requests.isEmpty()) delay(10) }
                delay(100)
                first.cancel()
                first.join()
                release.countDown()
                val hunan = withTimeout(5_000) { second.await() }
                assertEquals(listOf("湖南新闻联播"), hunan.map { it.title })
                assertEquals(1, server.requests.size)
            } finally {
                release.countDown()
            }
        }
    }

    @Test
    fun nowNext_loadsTomorrowWhenTodayEnds(): Unit = runBlocking {
        RoutedServer { xmlResponse(xmltv) }.use { server ->
            val loader = EpgLoader(testClient())
            val urls = listOf(server.url("/e.xml"))
            val now = loader.nowNext(LiveChannel(name = "湖南卫视"), t("2024-01-01T19:10+08:00"), playlistEpgUrls = urls)
            assertEquals("湖南新闻联播", now.now?.title)
            assertEquals("次日新闻", now.next?.title)
            val gap = loader.nowNext(LiveChannel(name = "CCTV1"), t("2024-01-01T11:00+08:00"), playlistEpgUrls = urls)
            assertNull(gap.now)
            assertEquals("新闻30分", gap.next?.title)
        }
    }

    @Test
    fun httpErrorsAndGarbageGiveEmpty(): Unit = runBlocking {
        RoutedServer { request ->
            when (request.url.encodedPath) {
                "/html" -> textResponse("<html><body>维护中</body></html>", contentType = "text/html")
                "/text" -> textResponse("暂无数据")
                else -> MockResponse.Builder().code(500).body("boom").build()
            }
        }.use { server ->
            val loader = EpgLoader(testClient())
            for (path in listOf("/html", "/text", "/err")) {
                val channel = LiveChannel(name = "CCTV1", epg = server.url(path) + "?ch={name}&date={date}")
                assertTrue(path, loader.load(channel, date).isEmpty())
            }
        }
    }
}
