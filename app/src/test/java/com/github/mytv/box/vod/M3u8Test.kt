package com.github.mytv.box.vod

import com.github.mytv.box.vod.download.M3u8
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class M3u8Test {
    private val base = "https://cdn.example.com/v/abc/index.m3u8?token=1"

    @Test
    fun `master playlist picks largest resolution then bandwidth`() {
        val text = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
            360/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080,CODECS="avc1.640028,mp4a.40.2"
            1080/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720
            https://other.example.com/720.m3u8
        """.trimIndent()
        assertTrue(M3u8.isPlaylist(text))
        assertTrue(M3u8.isMaster(text))
        val variants = M3u8.variants(text, base)
        assertEquals(3, variants.size)
        assertEquals("https://cdn.example.com/v/abc/360/index.m3u8", variants[0].url)
        assertEquals("https://other.example.com/720.m3u8", variants[2].url)
        val best = M3u8.best(variants)!!
        assertEquals("https://cdn.example.com/v/abc/1080/index.m3u8", best.url)
        assertEquals(1080, best.height)
    }

    @Test
    fun `media playlist rewrites segments key and map to local names`() {
        val text = """
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-TARGETDURATION:10
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin?k=1",IV=0x00000000000000000000000000000001
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:9.97,
            seg-1.m4s
            #EXTINF:9.97,
            /abs/seg-2.m4s?sig=x
            #EXTINF:4.0,
            https://edge.example.com/seg-3
            #EXT-X-ENDLIST
        """.trimIndent()
        assertFalse(M3u8.isMaster(text))
        val r = M3u8.rewrite(text, base)
        val lines = r.playlist.trim().lines()
        assertEquals("#EXT-X-KEY:METHOD=AES-128,URI=\"key_1.key\",IV=0x00000000000000000000000000000001", lines[3])
        assertEquals("#EXT-X-MAP:URI=\"init_1.mp4\"", lines[4])
        assertEquals("seg_00001.m4s", lines[6])
        assertEquals("seg_00002.m4s", lines[8])
        assertEquals("seg_00003.ts", lines[10])
        assertEquals("#EXT-X-ENDLIST", lines.last())

        val urls = r.resources.associate { it.localName to it.url }
        assertEquals("https://cdn.example.com/v/abc/key.bin?k=1", urls["key_1.key"])
        assertEquals("https://cdn.example.com/v/abc/init.mp4", urls["init_1.mp4"])
        assertEquals("https://cdn.example.com/v/abc/seg-1.m4s", urls["seg_00001.m4s"])
        assertEquals("https://cdn.example.com/abs/seg-2.m4s?sig=x", urls["seg_00002.m4s"])
        assertEquals("https://edge.example.com/seg-3", urls["seg_00003.ts"])
        assertEquals(3, r.segments.size)
    }

    @Test
    fun `byterange segments of the same file download once`() {
        val text = """
            #EXTM3U
            #EXTINF:5,
            #EXT-X-BYTERANGE:1000@0
            all.ts
            #EXTINF:5,
            #EXT-X-BYTERANGE:1000@1000
            all.ts
        """.trimIndent()
        val r = M3u8.rewrite(text, base)
        assertEquals(1, r.segments.size)
        assertEquals(2, r.playlist.lines().count { it == "seg_00001.ts" })
        assertTrue(r.playlist.contains("#EXT-X-BYTERANGE:1000@1000"))
    }

    @Test
    fun `method none and skd keys are kept as is`() {
        val text = "#EXTM3U\n#EXT-X-KEY:METHOD=NONE\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://abc\"\n#EXTINF:1,\na.ts\n"
        val r = M3u8.rewrite(text, base)
        assertTrue(r.playlist.contains("#EXT-X-KEY:METHOD=NONE"))
        assertTrue(r.playlist.contains("URI=\"skd://abc\""))
        assertEquals(listOf(M3u8.Kind.SEGMENT), r.resources.map { it.kind })
    }

    @Test
    fun `attributes keep quoted commas`() {
        val a = M3u8.attributes("BANDWIDTH=1,CODECS=\"avc1,mp4a\",resolution=1x2")
        assertEquals("1", a["BANDWIDTH"])
        assertEquals("avc1,mp4a", a["CODECS"])
        assertEquals("1x2", a["RESOLUTION"])
    }

    @Test
    fun `bom before header still counts as playlist`() {
        assertTrue(M3u8.isPlaylist("﻿#EXTM3U\n"))
        assertFalse(M3u8.isPlaylist("<html>"))
    }
}
