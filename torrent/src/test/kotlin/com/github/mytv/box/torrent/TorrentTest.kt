package com.github.mytv.box.torrent

import com.github.mytv.box.server.LocalHttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.TorrentBuilder
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.swig.settings_pack
import java.io.File
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.random.Random

class TorrentTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `thunder, flashget and qqdl links are unwrapped`() {
        val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=%E5%86%B0%E6%B2%B3"
        val thunder = "thunder://" + Base64.getEncoder().encodeToString("AA${magnet}ZZ".toByteArray())
        assertEquals(magnet, P2pLinks.unwrap(thunder))
        assertEquals(P2pKind.MAGNET, P2pLinks.kind(thunder))
        val flashget = "Flashget://" + Base64.getEncoder().encodeToString("[FLASHGET]http://a/b.torrent[FLASHGET]".toByteArray()) + "&abc"
        assertEquals("http://a/b.torrent", P2pLinks.unwrap(flashget))
        assertEquals(P2pKind.TORRENT, P2pLinks.kind(flashget))
        assertEquals("http://x/y.mp4", P2pLinks.unwrap("qqdl://" + Base64.getEncoder().encodeToString("http://x/y.mp4".toByteArray())))
        assertNull(P2pLinks.kind("http://x/y.mp4"))
        // GBK 编码的迅雷链接
        val gbk = "thunder://" + Base64.getEncoder().encodeToString("AAhttp://x/冰河.mp4ZZ".toByteArray(charset("GBK")))
        assertEquals("http://x/冰河.mp4", P2pLinks.unwrap(gbk))
    }

    @Test
    fun `magnet hash, name and ed2k parsing`() {
        assertEquals("0123456789abcdef0123456789abcdef01234567", P2pLinks.infoHash("magnet:?xt=urn:btih:0123456789ABCDEF0123456789ABCDEF01234567&dn=x"))
        // base32 形式
        assertEquals("0123456789abcdef0123456789abcdef01234567", P2pLinks.infoHash("magnet:?xt=urn:btih:AERUKZ4JVPG66AJDIVTYTK6N54ASGRLH"))
        assertEquals("冰河", P2pLinks.displayName("magnet:?xt=urn:btih:x&dn=%E5%86%B0%E6%B2%B3"))
        val ed2k = Ed2kLink.parse("ed2k://|file|%E5%86%B0%E6%B2%B3.mkv|734003200|0123456789abcdef0123456789abcdef|/")!!
        assertEquals("冰河.mkv", ed2k.name)
        assertEquals(734003200L, ed2k.size)
        assertEquals(P2pKind.ED2K, P2pLinks.kind("ed2k://|file|a|1|0123456789abcdef0123456789abcdef|/"))
    }

    @Test
    fun `largest video is chosen and same-name subtitles follow it`() {
        val files = listOf(
            TorrentFile(0, "冰河纪事/种子说明.txt", 1_000, 0),
            TorrentFile(1, "冰河纪事/冰河纪事.E01.mkv", 900_000_000, 1_000),
            TorrentFile(2, "冰河纪事/冰河纪事.E02.mkv", 950_000_000, 900_001_000),
            TorrentFile(3, "冰河纪事/冰河纪事.E02.zh-CN.ass", 50_000, 1_850_001_000),
            TorrentFile(4, "冰河纪事/冰河纪事.E01.srt", 40_000, 1_850_051_000),
        )
        val video = TorrentSelection.defaultFile(files)!!
        assertEquals(2, video.index)
        assertEquals(listOf(3), TorrentSelection.subtitlesFor(video, files).map { it.index })
        assertEquals("zh-CN", TorrentSelection.subtitleLanguage(files[3], video))
        assertFalse(files[0].isVideo)
        // 只有一个视频时所有字幕都归它
        val single = listOf(files[1], files[3], files[4])
        assertEquals(listOf(3, 4), TorrentSelection.subtitlesFor(files[1], single).map { it.index })
    }

    @Test
    fun `piece math`() {
        val f = TorrentFile(1, "a.mkv", 1000, 300)
        assertEquals(2..3, PieceMath.pieces(f, 128, 0, 200))   // 300..499
        assertEquals(10..10, PieceMath.pieces(f, 128, 999, 10)) // 1299 → 10
        assertEquals(10, PieceMath.pieceAt(f, 128, 5000))
    }

    @Test
    fun `stream a torrent from a local seeder through the local server`() {
        val engineDir = tmp.newFolder("work")
        val engine = TorrentEngine(
            engineDir, OkHttpClient(),
            TorrentSettings(enableDht = false, enableLsd = false, listenInterfaces = "127.0.0.1:0", extraTrackers = emptyList(), pieceTimeoutMs = 30_000),
        )
        assumeTrue("libtorrent 原生库不可用", runCatching { Class.forName("org.libtorrent4j.swig.libtorrent_jni") }.isSuccess)

        // 准备内容：一个视频、一个同名字幕、一个说明文件
        val content = tmp.newFolder("seed", "冰河纪事")
        val video = Random(7).nextBytes(3 * 1024 * 1024 + 12345)
        File(content, "冰河纪事.mp4").writeBytes(video)
        File(content, "冰河纪事.zh-CN.srt").writeText("1\n00:00:01,000 --> 00:00:02,000\n你好\n")
        File(content, "种子说明.txt").writeText("readme")
        val torrentBytes = TorrentBuilder().path(content).pieceSize(64 * 1024).generate().entry().bencode()
        val torrentFile = File(tmp.root, "冰河纪事.torrent").apply { writeBytes(torrentBytes) }

        // 做种端
        val seeder = SessionManager(false)
        val pack = SettingsPack().apply {
            setEnableDht(false); setEnableLsd(false)
            listenInterfaces("127.0.0.1:0")
            setBoolean(settings_pack.bool_types.allow_multiple_connections_per_ip.swigValue(), true)
        }
        seeder.start(SessionParams(pack))
        val server = LocalHttpServer(preferredPort = 0)
        try {
            seeder.download(TorrentInfo(torrentBytes), content.parentFile, null, null, null, TorrentFlags.SEED_MODE)
            var port = 0
            repeat(50) {
                if (port == 0) {
                    port = seeder.swig().listen_port()
                    if (port == 0) Thread.sleep(100)
                }
            }
            assertTrue("做种端没有监听端口", port > 0)

            val meta = runBlocking { engine.open(torrentFile.path) }
            assertEquals(3, meta.files.size)
            assertEquals("冰河纪事.mp4", meta.defaultFile!!.name)

            server.start()
            server.register(TorrentStreamRoute(engine))
            val playable = engine.play(meta, peers = listOf("127.0.0.1" to port))
            assertEquals(listOf("冰河纪事.zh-CN.srt"), playable.subtitles.map { it.first.name })
            assertTrue(playable.url, playable.url.contains("/torrent/${meta.infoHash}/"))

            val http = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build()
            // 先从中间拖进度：要等对应分片下完
            http.newCall(Request.Builder().url(playable.url).header("Range", "bytes=2000000-2099999").build()).execute().use {
                assertEquals(206, it.code)
                assertEquals("video/mp4", it.header("Content-Type"))
                assertArrayEquals(video.copyOfRange(2_000_000, 2_100_000), it.body.bytes())
            }
            http.newCall(Request.Builder().url(playable.url).build()).execute().use {
                assertEquals(200, it.code)
                assertArrayEquals(video, it.body.bytes())
            }
            http.newCall(Request.Builder().url(playable.subtitles.single().second).build()).execute().use {
                assertTrue(it.body.string().contains("你好"))
            }
            assertTrue(engine.bufferedAhead(meta.infoHash, meta.defaultFile!!.index, 0) >= video.size)
            val progress = engine.progress(meta.infoHash)!!
            assertTrue(progress.totalDone >= video.size)

            // 退出播放：数据先留着（24 小时内再播不用重下），过期后清掉
            engine.stop(meta.infoHash, deleteFiles = false)
            val data = File(engineDir, "data/${meta.infoHash}")
            assertTrue(data.exists())
            assertTrue(engine.cacheSize() >= video.size)
            engine.clearCache()
            assertTrue(data.exists())
            engine.clearCache(olderThanMs = 0)
            assertFalse(data.exists())
            assertTrue(engine.freeSpace() > 0)
            http.newCall(Request.Builder().url(playable.url).build()).execute().use { assertEquals(404, it.code) }
        } finally {
            server.stop()
            engine.shutdown()
            seeder.stop()
        }
    }
}
