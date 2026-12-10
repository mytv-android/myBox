package com.github.mytv.box.tvbox.subtitle

import com.github.mytv.box.tvbox.Subtitle
import com.github.mytv.box.tvbox.subtitle.SubtitleFormats.PGS
import com.github.mytv.box.tvbox.subtitle.SubtitleFormats.SSA
import com.github.mytv.box.tvbox.subtitle.SubtitleFormats.SUBRIP
import com.github.mytv.box.tvbox.subtitle.SubtitleFormats.TTML
import com.github.mytv.box.tvbox.subtitle.SubtitleFormats.VOBSUB
import com.github.mytv.box.tvbox.subtitle.SubtitleFormats.VTT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class SubtitleFormatsTest {

    private fun resource(name: String): ByteArray =
        requireNotNull(javaClass.getResourceAsStream("/subtitle/$name")) { "缺少测试资源 $name" }.use { it.readBytes() }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test
    fun mimeTypeByExtension() {
        val cases = mapOf(
            "a.srt" to SUBRIP,
            "A.SRT" to SUBRIP,
            "https://x.com/sub/movie.zh.ass?token=1&t=2#frag" to SSA,
            "b.ssa" to SSA,
            "c.vtt" to VTT,
            "d.ttml" to TTML, // 规范：.ttml 必须是 TTML（M3 分派表映到 STL 是 bug）
            "e.dfxp" to TTML,
            "f.xml" to TTML,
            "g.sup" to PGS,
            "h.idx" to VOBSUB,
            "i.sub" to VOBSUB,
            "C:\\字幕\\电影.chs.SRT" to SUBRIP,
            "content://media/external/file/12/字幕.vtt" to VTT,
            "https://x.com/download?file=movie.ass" to SSA,
            "https://x.com/sub?id=1&ext=vtt" to VTT,
            "https://x.com/sub?format=.SRT" to SUBRIP,
            "https://x.com/sub?type=text%2Fvtt" to VTT,
        )
        for ((input, expected) in cases) assertEquals(input, expected, SubtitleFormats.mimeType(input))
        for (input in listOf("movie.mp4", "https://x.com/sub?id=1", "https://a.srt.example.com", "https://a.srt.example.com/x", "noext", "x.", "", "  ", null)) {
            assertNull(input.toString(), SubtitleFormats.mimeType(input))
        }
        assertTrue(SubtitleFormats.isSubtitle("x.SSA"))
        assertFalse(SubtitleFormats.isSubtitle("x.mkv"))
    }

    @Test
    fun specGoldenVector_playResultSubs() {
        // §9.4「播放返回」：{"name":"中文","url":"https://a/s.srt","format":"application/x-subrip"}
        assertEquals(Subtitle("https://a/s.srt", "中文", mimeType = "application/x-subrip"), SubtitleFormats.fill(Subtitle("https://a/s.srt", "中文")))
        assertEquals("application/x-subrip", SUBRIP)
        assertEquals("text/x-ssa", SSA)
        assertEquals("text/vtt", VTT)
        assertEquals("application/ttml+xml", TTML)
        assertEquals("application/pgs", PGS)
        assertEquals("application/vobsub", VOBSUB)
    }

    @Test
    fun sniffText() {
        assertEquals(VTT, SubtitleFormats.sniff(String(resource("sample.vtt"), Charsets.UTF_8)))
        assertEquals(VTT, SubtitleFormats.sniff("\uFEFF\n\nWEBVTT - 标题\n"))
        assertEquals(SSA, SubtitleFormats.sniff(String(resource("sample.ass"), Charsets.UTF_8)))
        assertEquals(SSA, SubtitleFormats.sniff("; 注释\n[V4 Styles]\nFormat: Name\n"))
        assertEquals(TTML, SubtitleFormats.sniff(String(resource("sample.ttml"), Charsets.UTF_8)))
        assertEquals(TTML, SubtitleFormats.sniff("<tt:tt xmlns:tt=\"http://www.w3.org/ns/ttml\"><tt:body/></tt:tt>"))
        assertEquals(SUBRIP, SubtitleFormats.sniff(String(resource("sample.srt"), Charsets.UTF_8)))
        assertEquals(SUBRIP, SubtitleFormats.sniff("1\r\n0:00:01.5 --> 0:00:02.5\r\nx"))
        assertEquals(VOBSUB, SubtitleFormats.sniff("# VobSub index file, v7 (do not modify this line!)\n"))
        // 弹幕 XML、JSON、网页都不是字幕
        assertNull(SubtitleFormats.sniff("<?xml version=\"1.0\"?><i><d p=\"1,1,25,16777215\">弹幕</d></i>"))
        assertNull(SubtitleFormats.sniff("<html><body><tt>monospace</tt></body></html>"))
        assertNull(SubtitleFormats.sniff("""{"subs":[]}"""))
        assertNull(SubtitleFormats.sniff(""))
    }

    @Test
    fun sniffBytes() {
        val pgs = bytes('P'.code, 'G'.code, 0, 0, 0x0E, 0x10, 0, 0, 0, 0, 0x16, 0, 0x13) + ByteArray(19)
        assertEquals(PGS, SubtitleFormats.sniff(pgs))
        assertNull(SubtitleFormats.sniff("PG-13 rated, not a subtitle".toByteArray()))
        assertEquals(VOBSUB, SubtitleFormats.sniff(bytes(0, 0, 1, 0xBA, 0x44, 0, 4, 0, 4, 1)))
        assertEquals(VTT, SubtitleFormats.sniff(bytes(0xFF, 0xFE) + String(resource("sample.vtt"), Charsets.UTF_8).toByteArray(Charsets.UTF_16LE)))
        assertEquals(SUBRIP, SubtitleFormats.sniff(String(resource("sample.srt"), Charsets.UTF_8).toByteArray(Charset.forName("GBK"))))
        // 只看文件头 8 KB：超长文件也不必整份解码
        val big = resource("sample.ass") + ByteArray(1024 * 1024) { 'x'.code.toByte() }
        assertEquals(SSA, SubtitleFormats.sniff(big))
        assertNull(SubtitleFormats.sniff(ByteArray(0)))
    }

    @Test
    fun resolve_contentWinsOverExtension() {
        assertEquals(VTT, SubtitleFormats.resolve("https://x/a.srt", resource("sample.vtt")))
        assertEquals(SUBRIP, SubtitleFormats.resolve("https://x/sub?id=1", resource("sample.srt")))
        assertEquals(SSA, SubtitleFormats.resolve("a.ass", "看不出格式".toByteArray())) // 内容认不出 → 扩展名
        assertEquals(TTML, SubtitleFormats.resolve("a.xml", resource("sample.ttml")))
        assertEquals(TTML, SubtitleFormats.resolve("a.xml", null))
        // .xml 但内容是弹幕：不是字幕
        assertNull(SubtitleFormats.resolve("https://x/a.xml?x=1", "<i><d p=\"1,1,25,1\">x</d></i>".toByteArray()))
        assertNull(SubtitleFormats.resolve(null, null))
    }

    @Test
    fun normalize() {
        assertEquals(SUBRIP, SubtitleFormats.normalize("srt"))
        assertEquals(SSA, SubtitleFormats.normalize(" .ASS "))
        assertEquals(SUBRIP, SubtitleFormats.normalize("text/srt"))
        assertEquals(SSA, SubtitleFormats.normalize("text/x-ass"))
        assertEquals(VTT, SubtitleFormats.normalize("TEXT/WEBVTT"))
        assertEquals(SUBRIP, SubtitleFormats.normalize("application/x-subrip"))
        assertEquals("application/x-custom", SubtitleFormats.normalize("application/x-custom"))
        assertNull(SubtitleFormats.normalize("foo"))
        assertNull(SubtitleFormats.normalize(""))
        assertNull(SubtitleFormats.normalize(null))
    }

    @Test
    fun fill() {
        val ok = Subtitle("https://x/a.srt", "中文", mimeType = VTT)
        assertSame(ok, SubtitleFormats.fill(ok)) // 已有标准 MIME 原样返回
        assertEquals(SUBRIP, SubtitleFormats.fill(Subtitle("https://x/a", mimeType = "srt")).mimeType)
        assertEquals(SSA, SubtitleFormats.fill(Subtitle("https://x/sub?id=1", name = "简体.ass")).mimeType)
        assertEquals(VTT, SubtitleFormats.fill(Subtitle("https://x/a.srt", flag = 1), resource("sample.vtt")).mimeType)
        assertEquals(SUBRIP, SubtitleFormats.fill(Subtitle("https://x/unknown")).mimeType) // 兜底 SubRip
        val filled = SubtitleFormats.fill(Subtitle("https://x/a.ttml", "英文", lang = "en", flag = 2))
        assertEquals(Subtitle("https://x/a.ttml", "英文", "en", TTML, 2), filled)
    }
}
