package com.github.mytv.box.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogcatReaderTest {
    @Test
    fun `解析 threadtime 日志并按 pid 级别关键词过滤`() {
        val output = """
            --------- beginning of main
            12-22 13:06:09.356  4092  4111 I OpenGLRenderer: Davey! duration=3665ms
            12-22 13:06:11.522  4172  4172 D ProfileInstaller: Installing profile
            12-22 13:06:12.000  4092  4104 E Player  : playback failed url=https://a.example/v.m3u8?token=secret&wd=abc
            12-22 13:06:13.000  9999  9999 E OtherApp: token=abc should be dropped
            12-22 13:06:14.000  4092  4104 W Player  : retrying
        """.trimIndent()

        val info = LogcatReader.parseOutput(output, pid = 4092, minLevel = 'I', limit = 10)
        assertEquals(listOf("OpenGLRenderer", "Player", "Player"), info.map { it.tag })
        assertEquals(listOf('I', 'E', 'W'), info.map { it.level })
        assertTrue(info.first().message.startsWith("Davey!"))

        val warn = LogcatReader.parseOutput(output, pid = 4092, minLevel = 'W', limit = 10)
        assertEquals(listOf('E', 'W'), warn.map { it.level })

        val errorOnly = LogcatReader.parseOutput(output, pid = 4092, minLevel = 'E', limit = 10)
        assertEquals(1, errorOnly.size)
        assertEquals("Player", errorOnly.single().tag)

        val keyword = LogcatReader.parseOutput(output, pid = 4092, minLevel = 'I', keyword = "retry", limit = 10)
        assertEquals(1, keyword.size)
        assertEquals('W', keyword.single().level)

        val limited = LogcatReader.parseOutput(output, pid = 4092, minLevel = 'I', limit = 2)
        assertEquals(listOf("Player", "Player"), limited.map { it.tag })
        assertEquals(listOf('E', 'W'), limited.map { it.level })
    }

    @Test
    fun `解析单行并丢弃非日志行`() {
        val entry = LogcatReader.parseLine("12-22 13:06:12.345  123  456 E MyTag  : something happened")
        assertEquals(
            LogcatReader.Entry("12-22 13:06:12.345", 123, 'E', "MyTag", "something happened"),
            entry,
        )
        assertNull(LogcatReader.parseLine("--------- beginning of crash"))
        assertNull(LogcatReader.parseLine("not a log line"))
        val emptyMessage = LogcatReader.parseLine("12-22 13:06:12.345  123  456 W Tag: ")
        assertEquals("", emptyMessage?.message)
    }

    @Test
    fun `脱敏凭据网址查询参数与本地路径`() {
        val raw = "12-22 13:06:12.000  4092  4104 E Player: url=https://a.example/v.m3u8?token=topsecret&wd=片名 " +
            "file=/storage/emulated/0/Movies/a.mkv content://media/external/video/1 Authorization: Bearer abc123"
        val line = LogcatReader.sanitizeLine(raw)
        assertTrue(line, !line.contains("topsecret"))
        assertTrue(line, !line.contains("片名"))
        assertTrue(line, !line.contains("/storage/emulated"))
        assertTrue(line, !line.contains("content://"))
        assertTrue(line, !line.contains("abc123"))
        assertTrue(line, line.contains("token=<redacted>"))
        assertTrue(line, line.contains("wd=…"))
        assertTrue(line, line.contains("<path>"))
    }

    @Test
    fun `超长行截断且级别名称解析正确`() {
        val long = "x".repeat(500)
        val sanitized = LogcatReader.sanitizeLine(long, maxChars = 20)
        assertEquals(21, sanitized.length)
        assertTrue(sanitized.endsWith("…"))
        assertEquals('D', LogcatReader.parseLevel("debug"))
        assertEquals('I', LogcatReader.parseLevel("INFO"))
        assertEquals('W', LogcatReader.parseLevel("warn"))
        assertEquals('E', LogcatReader.parseLevel("error"))
        assertNull(LogcatReader.parseLevel("trace"))
        assertTrue(LogcatReader.levelValue('E') > LogcatReader.levelValue('I'))
    }
}
