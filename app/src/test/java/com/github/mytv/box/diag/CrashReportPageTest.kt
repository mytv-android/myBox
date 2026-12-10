package com.github.mytv.box.diag

import com.github.mytv.box.tvbox.LocalRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashReportPageTest {
    private val env = CrashEnvironment("1.0", 128, "15", 35, "Google", "Pixel 7", "arm64-v8a")
    private val report = CrashReportText.parse(
        CrashReportText.build(
            env, 1_765_119_900_000L, "在看直播「体育频道」", "main",
            "java.lang.IllegalStateException: <script>alert(1)</script>\n\tat a.B.c(B.kt:1)",
            listOf("12-07 23:04:58.120 I/Live: token=abc & more"),
        ),
    )

    private fun get(path: String, method: String = "GET") = LocalRequest(method, path, emptyMap(), emptyMap())

    @Test
    fun pageEscapesReportAndHasActions() {
        val html = CrashReportPage.html(report, "昨天 23:05", PageColors(background = "#101010"))
        assertFalse(html.contains("<script>alert(1)</script>"))
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"))
        assertTrue(html.contains("&lt;redacted&gt;"))
        assertTrue(html.contains("当时在看直播「体育频道」。"))
        assertTrue(html.contains(">复制<"))
        assertTrue(html.contains(">去 GitHub 反馈<"))
        assertTrue(html.contains("--bg:#101010"))
        assertTrue(html.contains("href=\"" + CrashReportText.ISSUE_URL + "?title="))
        assertTrue(html.contains("viewport"))
    }

    @Test
    fun routeAnswersOnlyWhileOpen() {
        val route = CrashReportPageRoute()
        assertEquals(404, route.handle(get("/report"))!!.status)
        route.open("<p>报告</p>")
        val ok = route.handle(get("/report"))!!
        assertEquals(200, ok.status)
        assertTrue(ok.mimeType.startsWith("text/html"))
        assertEquals("no-store", ok.headers["Cache-Control"])
        assertEquals("<p>报告</p>", ok.body!!.readBytes().toString(Charsets.UTF_8))
        assertEquals(405, route.handle(get("/report", "POST"))!!.status)
        assertNull(route.handle(get("/reports")))
        assertNull(route.handle(get("/")))
        route.close()
        assertEquals(404, route.handle(get("/report/"))!!.status)
    }
}
