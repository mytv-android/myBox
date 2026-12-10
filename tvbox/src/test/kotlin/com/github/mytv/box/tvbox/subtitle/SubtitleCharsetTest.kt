package com.github.mytv.box.tvbox.subtitle

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class SubtitleCharsetTest {

    private val gb18030 = Charset.forName("GB18030")
    private val big5 = Charset.forName("Big5")

    private val simplified = String(resource("sample.srt"), Charsets.UTF_8)

    private val traditional = """
        1
        00:00:01,000 --> 00:00:03,500
        這是第一句中文字幕，我們來測試一下編碼識別。

        2
        00:00:04,000 --> 00:00:06,000
        他說：「你好，世界！」今天天氣很好。
    """.trimIndent() + "\n"

    private fun resource(name: String): ByteArray =
        requireNotNull(javaClass.getResourceAsStream("/subtitle/$name")) { "缺少测试资源 $name" }.use { it.readBytes() }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun assertDetects(expected: Charset, input: ByteArray, text: String) {
        assertEquals(expected, SubtitleCharset.detect(input))
        assertEquals(text, SubtitleCharset.decode(input))
        assertArrayEquals(text.toByteArray(Charsets.UTF_8), SubtitleCharset.toUtf8(input))
    }

    @Test
    fun utf8_withAndWithoutBom() {
        val plain = resource("sample.srt")
        assertDetects(Charsets.UTF_8, plain, simplified)
        assertSame(plain, SubtitleCharset.toUtf8(plain)) // 已是无 BOM 的 UTF-8：不复制
        assertDetects(Charsets.UTF_8, bytes(0xEF, 0xBB, 0xBF) + plain, simplified)
    }

    @Test
    fun utf16AndUtf32Boms() {
        assertDetects(Charsets.UTF_16LE, bytes(0xFF, 0xFE) + simplified.toByteArray(Charsets.UTF_16LE), simplified)
        assertDetects(Charsets.UTF_16BE, bytes(0xFE, 0xFF) + simplified.toByteArray(Charsets.UTF_16BE), simplified)
        val utf32le = Charset.forName("UTF-32LE")
        val utf32be = Charset.forName("UTF-32BE")
        assertDetects(utf32le, bytes(0xFF, 0xFE, 0, 0) + simplified.toByteArray(utf32le), simplified)
        assertDetects(utf32be, bytes(0, 0, 0xFE, 0xFF) + simplified.toByteArray(utf32be), simplified)
    }

    @Test
    fun utf16WithoutBom_detectedByZeroBytes() {
        assertDetects(Charsets.UTF_16LE, simplified.toByteArray(Charsets.UTF_16LE), simplified)
        assertDetects(Charsets.UTF_16BE, simplified.toByteArray(Charsets.UTF_16BE), simplified)
        val english = "1\n00:00:01,000 --> 00:00:02,000\nHello world\n"
        assertDetects(Charsets.UTF_16LE, english.toByteArray(Charsets.UTF_16LE), english)
    }

    @Test
    fun gbk_isReportedAsGb18030() {
        assertDetects(gb18030, simplified.toByteArray(Charset.forName("GBK")), simplified)
        // GB18030 独有的四字节字符（CJK 扩展 A「㐀」）
        val withExtA = simplified + "扩展字：㐀\n"
        assertDetects(gb18030, withExtA.toByteArray(gb18030), withExtA)
        // 几乎全是 ASCII、只有一两个汉字
        val mostlyAscii = "Dialogue: 0,0:00:01.00,0:00:02.00,Default,Hello 世界\n"
        assertDetects(gb18030, mostlyAscii.toByteArray(Charset.forName("GBK")), mostlyAscii)
    }

    @Test
    fun big5_traditional() {
        assertDetects(big5, traditional.toByteArray(big5), traditional)
        val short = "繁體中文字幕測試：這是一句話。"
        assertDetects(big5, short.toByteArray(big5), short)
    }

    @Test
    fun gbkAndBig5_areNotConfused() {
        // 同一份字节在两种编码下都「合法」时，靠常用字命中决胜
        for (text in listOf(simplified, "你好，我们今天去看电影吧。", "他说这个问题很重要。")) {
            assertEquals(text, gb18030, SubtitleCharset.detect(text.toByteArray(Charset.forName("GBK"))))
        }
        for (text in listOf(traditional, "你好，我們今天去看電影吧。", "他說這個問題很重要。")) {
            assertEquals(text, big5, SubtitleCharset.detect(text.toByteArray(big5)))
        }
    }

    @Test
    fun asciiEmptyAndLatin1Fallback() {
        assertEquals(Charsets.UTF_8, SubtitleCharset.detect("WEBVTT\n\n00:00.000 --> 00:01.000\nhi\n".toByteArray()))
        assertEquals(Charsets.UTF_8, SubtitleCharset.detect(ByteArray(0)))
        assertEquals("", SubtitleCharset.decode(ByteArray(0)))
        // 没有任何中文特征的非 UTF-8 字节：按规范兜底 GB18030
        assertEquals(gb18030, SubtitleCharset.detect("café crème".toByteArray(Charsets.ISO_8859_1)))
    }

    @Test
    fun strictUtf8Validation() {
        assertTrue(SubtitleCharset.isUtf8("中文😀abc".toByteArray()))
        assertFalse(SubtitleCharset.isUtf8(bytes(0xC0, 0x80))) // 超长编码
        assertFalse(SubtitleCharset.isUtf8(bytes(0xE0, 0x80, 0x80))) // 超长编码
        assertFalse(SubtitleCharset.isUtf8(bytes(0xED, 0xA0, 0x80))) // 代理区
        assertFalse(SubtitleCharset.isUtf8(bytes(0xF4, 0x90, 0x80, 0x80))) // > U+10FFFF
        assertFalse(SubtitleCharset.isUtf8(bytes(0xF5, 0x80, 0x80, 0x80)))
        assertFalse(SubtitleCharset.isUtf8(bytes(0x80)))
        assertFalse(SubtitleCharset.isUtf8(bytes(0xE4, 0xB8, 0x41))) // 续字节不对
        val truncated = "中文".toByteArray().copyOf(5) // 第二个字只剩两个字节
        assertTrue(SubtitleCharset.isUtf8(truncated))
        assertFalse(SubtitleCharset.isUtf8(truncated, allowTruncatedTail = false))
    }

    @Test
    fun gb18030Bom() {
        val input = bytes(0x84, 0x31, 0x95, 0x33) + simplified.toByteArray(gb18030)
        assertDetects(gb18030, input, simplified)
    }
}
