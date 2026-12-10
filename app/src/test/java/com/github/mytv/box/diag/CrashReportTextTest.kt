package com.github.mytv.box.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class CrashReportTextTest {
    private val env = CrashEnvironment(
        versionName = "1.0", versionCode = 128, androidRelease = "15", api = 35,
        manufacturer = "Google", model = "Pixel 7", abi = "arm64-v8a",
    )
    private val stack = """
        java.lang.IllegalStateException: Surface 已释放
        	at player.ExoHost.attachSurface(ExoHost.kt:214)
        	at player.PlayerScreen${'$'}onResume(PlayerScreen.kt:88)
        	at android.os.Handler.dispatchMessage(Handler.java:106)
    """.trimIndent()
    private val logs = listOf(
        "12-07 23:04:58.120 I/Player: GET http://星河仓.example/api?wd=…&token=abc",
        "12-07 23:04:59.001 W/Net: Cookie: sid=1",
    )

    private fun build(activity: String = "在播放「霓虹不眠」第 3 集") = CrashReportText.build(
        environment = env, crashedAt = 1_765_119_900_000L, activity = activity,
        threadName = "main", stackTrace = stack, recentLogs = logs,
    )

    @Test
    fun buildThenParseRoundTrips() {
        val text = build()
        val r = CrashReportText.parse(text)
        assertEquals(text, r.text)
        assertEquals(1_765_119_900_000L, r.crashedAt)
        assertEquals(env.line(), r.environment)
        assertEquals("在播放「霓虹不眠」第 3 集", r.activity)
        assertEquals("IllegalStateException: Surface 已释放", r.exception)
        assertEquals("IllegalStateException", r.exceptionClass)
    }

    @Test
    fun reportIsRedactedBeforeWriting() {
        val text = build()
        assertFalse(text.contains("token=abc"))
        assertFalse(text.contains("sid=1"))
        assertTrue(text.contains("token=${Redactor.MASK}"))
        assertTrue(text.contains("Cookie: ${Redactor.MASK}"))
        assertTrue(text.contains("（2 条）"))
    }

    @Test
    fun previewHasEnvironmentExceptionStackAndLogs() {
        val p = CrashReportText.parse(build()).preview()
        assertEquals(env.line(), p[0])
        assertEquals("IllegalStateException: Surface 已释放", p[1])
        assertEquals("  at player.ExoHost.attachSurface(ExoHost.kt:214)", p[2])
        assertEquals("  at player.PlayerScreen\$onResume(PlayerScreen.kt:88)", p[3])
        assertEquals(6, p.size)
        assertEquals("Cookie: ${Redactor.MASK}", p.last())
    }

    @Test
    fun unknownActivityAndEmptyLogs() {
        val text = CrashReportText.build(env, 1L, "", "worker-1", "java.lang.RuntimeException", emptyList())
        val r = CrashReportText.parse(text)
        assertEquals("未知", r.activity)
        assertEquals("RuntimeException", r.exception)
        assertTrue(text.contains(CrashReportText.NO_LOGS))
    }

    @Test
    fun issueTitleIsShortAndOneLine() {
        val r = CrashReportText.parse(build())
        val title = r.issueTitle()
        assertTrue(title.length <= CrashReportText.MAX_TITLE)
        assertTrue(title.startsWith("myBox 1.0 (128) · Android 15"))
        assertTrue(title.endsWith("IllegalStateException"))
        val long = CrashReportText.issueTitle("x".repeat(300) + "\n第二行", "SomeVeryLongException")
        assertEquals(CrashReportText.MAX_TITLE, long.length)
        assertFalse(long.contains('\n'))
    }

    @Test
    fun issueUrlCarriesTitleButNotTheReport() {
        val r = CrashReportText.parse(build())
        val url = CrashReportText.issueUrl(r.issueTitle(), hasReport = true)
        assertTrue(url.startsWith(CrashReportText.ISSUE_URL + "?title="))
        val decoded = URLDecoder.decode(url, "UTF-8")
        assertTrue(decoded.contains(r.issueTitle()))
        // 报告正文（调用栈、日志、当时在做什么）不进网址
        assertFalse(decoded.contains("attachSurface"))
        assertFalse(decoded.contains("Surface 已释放"))
        assertFalse(decoded.contains("星河仓"))
        assertFalse(decoded.contains("霓虹不眠"))
        assertFalse(decoded.contains(Redactor.MASK))
        assertTrue(url.length < 1_500)
        // 没有崩溃时也能用，标题同样只有环境摘要
        val ask = URLDecoder.decode(CrashReportText.issueUrl(CrashReportText.issueTitle(env.line()), hasReport = false), "UTF-8")
        assertTrue(ask.contains("title=" + env.line()))
    }

    @Test
    fun exportFileName() {
        val name = CrashReportText.fileName(1_765_119_900_000L)
        assertTrue(name.matches(Regex("myBox-crash-\\d{8}-\\d{4}\\.txt")))
    }
}
