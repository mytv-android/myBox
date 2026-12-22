package com.github.mytv.box.tvbox.live

import com.github.mytv.box.tvbox.Live
import com.github.mytv.box.tvbox.RoutedServer
import com.github.mytv.box.tvbox.TvBoxConfigParser
import com.github.mytv.box.tvbox.ConfigDocument
import com.github.mytv.box.tvbox.TvBoxException
import com.github.mytv.box.tvbox.bytesResponse
import com.github.mytv.box.tvbox.notFound
import com.github.mytv.box.tvbox.testClient
import com.github.mytv.box.tvbox.textResponse
import com.github.mytv.box.tvbox.live.LocalFileException
import com.github.mytv.box.tvbox.live.LocalFileProblem
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.FileNotFoundException
import java.nio.charset.Charset
import java.util.Base64

class LiveLoaderTest {

    @Test
    fun unwrapProxy_allForms() {
        val target = "http://a/tv.txt"
        val urlSafe = Base64.getUrlEncoder().encodeToString(target.toByteArray())
        assertEquals(target, LiveLoader.unwrapProxy("proxy://do=live&type=txt&ext=$urlSafe"))
        assertEquals(target, LiveLoader.unwrapProxy("http://127.0.0.1:9978/proxy?do=live&type=txt&ext=$urlSafe"))
        assertEquals(target, LiveLoader.unwrapProxy("proxy://do=live&type=txt&ext=" + Base64.getEncoder().withoutPadding().encodeToString(target.toByteArray())))
        assertEquals(target, LiveLoader.unwrapProxy("proxy://do=live&type=txt&ext=http%3A%2F%2Fa%2Ftv.txt"))
        assertEquals("proxy://do=other&ext=x", LiveLoader.unwrapProxy("proxy://do=other&ext=x"))
        assertEquals("http://plain/tv.m3u", LiveLoader.unwrapProxy("http://plain/tv.m3u"))
        assertEquals("proxy://do=live&type=txt&ext=$urlSafe", LiveLoader.proxyUrl(target))
        // 中文地址（UTF-8）
        val cn = "http://a/直播.txt"
        assertEquals(cn, LiveLoader.unwrapProxy(LiveLoader.proxyUrl(cn)))
    }

    @Test
    fun decodeText_bomDeclaredUtf8AndGbkFallback() {
        val text = "央视,#genre#\nCCTV1,http://a"
        assertEquals(text, LiveLoader.decodeText(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text.toByteArray(), null))
        assertEquals(text, LiveLoader.decodeText(text.toByteArray(Charsets.UTF_8), null))
        assertEquals(text, LiveLoader.decodeText(text.toByteArray(Charset.forName("GBK")), null))
        val traditional = "央視,#genre#\nCCTV1,http://a"
        assertEquals(traditional, LiveLoader.decodeText(traditional.toByteArray(Charset.forName("Big5")), Charset.forName("Big5")))
        assertEquals(text, LiveLoader.decodeText(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE), null))
    }

    @Test
    fun remote_headersRedirectRelativeAndGbk() = runTest {
        RoutedServer { req ->
            when (req.url.encodedPath) {
                "/old/tv.txt" -> MockResponse.Builder().code(302).setHeader("Location", "/new/dir/tv.txt").build()
                "/new/dir/tv.txt" ->
                    if (req.headers["User-Agent"] == "LiveUA" && req.headers["X-K"] == "1") {
                        bytesResponse("卫视,#genre#\n湖南卫视,./hn.m3u8\n".toByteArray(Charset.forName("GBK")), "text/plain")
                    } else {
                        notFound()
                    }
                else -> notFound()
            }
        }.use { server ->
            val live = Live(name = "L", url = LiveLoader.proxyUrl(server.url("/old/tv.txt")), ua = "LiveUA", header = kotlinx.serialization.json.JsonPrimitive("{\"X-K\":\"1\"}"))
            val playlist = LiveLoader(testClient()).load(live)
            val channel = playlist.channels.single()
            assertEquals("湖南卫视", channel.name)
            assertEquals(server.url("/new/dir/hn.m3u8"), channel.url)
            assertEquals("LiveUA", channel.sources.single().headers["User-Agent"])
        }
    }

    @Test
    fun remote_httpErrorBecomesChineseMessage() = runTest {
        RoutedServer { notFound() }.use { server ->
            try {
                LiveLoader(testClient()).load(Live(name = "x", url = server.url("/missing.m3u")))
                fail("expected TvBoxException")
            } catch (e: TvBoxException) {
                assertTrue(e.message!!.contains("HTTP 404"))
            }
        }
    }

    @Test
    fun inlineFormBFromConfigAndSpider() = runTest {
        val config = (
            TvBoxConfigParser.parse(
                """{"lives":[{"group":"央视_密码","channels":[{"name":"CCTV1","urls":["http://a.m3u8","http://b.flv${'$'}备用源"]}]}]}""",
                "",
            ) as ConfigDocument.Single
            ).config
        val inline = LiveLoader(testClient()).load(config.lives.single())
        val group = inline.groups.single()
        assertEquals("央视", group.name)
        assertEquals("密码", group.password)
        assertEquals(listOf("", "备用源"), group.channels.single().sources.map { it.name })

        val spiderLive = Live(name = "s", type = 3, api = "csp_Live", url = "http://ignored/")
        val playlist = LiveLoader(testClient()) { live -> "体育,#genre#\n${live.api},http://s/1.m3u8" }.load(spiderLive)
        assertEquals("csp_Live", playlist.channels.single().name)
        try {
            LiveLoader(testClient()).load(spiderLive)
            fail("expected TvBoxException")
        } catch (e: TvBoxException) {
            assertTrue(e.message!!.contains("爬虫"))
        }
    }

    @Test
    fun localFile() = runTest {
        val file = File.createTempFile("live", ".m3u")
        try {
            file.writeText("#EXTM3U\n#EXTINF:-1 group-title=\"本地\",A\nhttp://a/1.m3u8\n")
            val playlist = LiveLoader(testClient()).load(Live(name = "f", url = file.toURI().toString()))
            assertEquals("本地", playlist.groups.single().name)
        } finally {
            file.delete()
        }
    }

    @Test
    fun localContentUsesAndroidReader() = runTest {
        val address = "content://documents/live/JSIPTV.m3u"
        val playlist = LiveLoader(testClient(), contentReader = { requested ->
            assertEquals(address, requested)
            "#EXTM3U\n#EXTINF:-1 group-title=\"本地\",江苏卫视\nhttp://a/1.m3u8\n".toByteArray()
        }).load(Live(name = "f", url = address))
        assertEquals("江苏卫视", playlist.channels.single().name)
    }

    @Test
    fun localContentReportsExpiredGrant() = runTest {
        try {
            LiveLoader(testClient(), contentReader = { throw FileNotFoundException("revoked") })
                .load(Live(url = "content://documents/live/expired.m3u"))
            fail("expected TvBoxException")
        } catch (e: TvBoxException) {
            assertTrue(e.message!!.contains("授权已失效"))
        }
    }

    @Test
    fun localFileReportsMissingFile() = runTest {
        val missing = File.createTempFile("live", ".m3u").apply { delete() }
        try {
            LiveLoader(testClient()).load(Live(url = missing.toURI().toString()))
            fail("expected TvBoxException")
        } catch (e: TvBoxException) {
            assertTrue(e.message!!.contains("文件不存在或路径不正确"))
        }
    }

    @Test
    fun barePathIsALocalFileAndIsReadByTheContentReader() = runTest {
        // 电视上手填的写法：没有 file://，就是一个绝对路径
        val address = "/storage/emulated/0/TV/JSIPTV.m3u"
        val playlist = LiveLoader(testClient(), contentReader = { requested ->
            assertEquals(address, requested)
            "#EXTM3U\n#EXTINF:-1 group-title=\"本地\",江苏卫视\nhttp://a/1.m3u8\n".toByteArray()
        }).load(Live(name = "f", url = address))
        assertEquals("江苏卫视", playlist.channels.single().name)
    }

    @Test
    fun fileAddressIsReadByTheContentReaderWhenThereIsOne() = runTest {
        // 有 contentReader（Android 上）时 file:// 也交给它：读不了还能去已授权的文件夹里找同一个文件
        val address = "file:///storage/emulated/0/TV/JSIPTV.m3u"
        val playlist = LiveLoader(testClient(), contentReader = { requested ->
            assertEquals(address, requested)
            "#EXTM3U\n#EXTINF:-1 group-title=\"本地\",江苏卫视\nhttp://a/1.m3u8\n".toByteArray()
        }).load(Live(url = address))
        assertEquals("江苏卫视", playlist.channels.single().name)
    }

    @Test
    fun localPathDeniedBySystemIsNotReportedAsMissingFile() = runTest {
        try {
            LiveLoader(testClient(), contentReader = { throw FileNotFoundException("open failed: EACCES (Permission denied)") })
                .load(Live(url = "file:///storage/emulated/0/TV/JSIPTV.m3u"))
            fail("expected LocalFileException")
        } catch (e: LocalFileException) {
            assertEquals(LocalFileProblem.DENIED, e.problem)
            assertTrue(e.message!!.contains("JSIPTV.m3u"))  // 路径分隔符跟跑测试的主机有关
            assertTrue(e.message!!.contains("没有读取权限"))
        }
    }

    @Test
    fun localPathThatIsReallyMissing() = runTest {
        try {
            LiveLoader(testClient(), contentReader = { throw FileNotFoundException("open failed: ENOENT (No such file or directory)") })
                .load(Live(url = "/storage/emulated/0/TV/JSIPTV.m3u"))
            fail("expected LocalFileException")
        } catch (e: LocalFileException) {
            assertEquals(LocalFileProblem.NOT_FOUND, e.problem)
            assertTrue(e.message!!.contains("文件不存在或路径不正确"))
        }
    }

    @Test
    fun localContentDeniedMeansThePickerGrantWasRevoked() = runTest {
        try {
            LiveLoader(testClient(), contentReader = { throw SecurityException("Permission Denial") })
                .load(Live(url = "content://documents/live/expired.m3u"))
            fail("expected LocalFileException")
        } catch (e: LocalFileException) {
            assertEquals(LocalFileProblem.REVOKED, e.problem)
            assertTrue(e.message!!.contains("授权已失效"))
        }
    }

    @Test
    fun remote_textResponseCharsetHeaderHonoured() = runTest {
        RoutedServer { textResponse("#EXTM3U\n#EXTINF:-1,频道\nhttp://a/1.m3u8", contentType = "audio/x-mpegurl; charset=utf-8") }.use { server ->
            assertEquals("频道", LiveLoader(testClient()).load(Live(url = server.url("/x.m3u"))).channels.single().name)
        }
    }
}
