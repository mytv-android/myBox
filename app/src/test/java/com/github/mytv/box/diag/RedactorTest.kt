package com.github.mytv.box.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RedactorTest {
    private val m = Redactor.MASK

    @Test
    fun headersAreMasked() {
        assertEquals("Cookie: $m", Redactor.redact("Cookie: sid=abc; uid=42"))
        assertEquals("Set-Cookie: $m", Redactor.redact("Set-Cookie: sid=abc; Path=/; HttpOnly"))
        assertEquals("Authorization: $m", Redactor.redact("Authorization: Bearer abc.def"))
        assertEquals("Proxy-Authorization: $m", Redactor.redact("Proxy-Authorization: Basic dXNlcjpwYXNz"))
        // 大小写、多行里只抹值
        val multi = Redactor.redact("GET /api\ncookie=a=b\nUser-Agent: okhttp")
        assertEquals("GET /api\ncookie=$m\nUser-Agent: okhttp", multi)
    }

    @Test
    fun sensitiveQueryValuesAreMasked() {
        val url = "http://h.example/api?wd=片名&token=abc123&access_token=x1&password=p&secret=s&api_key=k&sign=g&signature=sg&page=2"
        val out = Redactor.redact(url)
        assertEquals(
            "http://h.example/api?wd=片名&token=$m&access_token=$m&password=$m&secret=$m&api_key=$m&sign=$m&signature=$m&page=2",
            out,
        )
    }

    @Test
    fun jsonAndKeyValueFormsAreMasked() {
        assertEquals("""{"token":"$m","name":"x"}""", Redactor.redact("""{"token":"abc","name":"x"}"""))
        assertEquals("""{'password': '$m'}""", Redactor.redact("""{'password': 'hunter2'}"""))
        assertEquals("""{"Authorization":"$m"}""", Redactor.redact("""{"Authorization":"Bearer x"}"""))
        assertEquals("password: $m, user=bob", Redactor.redact("password: hunter2, user=bob"))
        assertEquals("api_key=$m sign=$m", Redactor.redact("api_key=k1 sign=abc"))
    }

    @Test
    fun wordsThatOnlyStartWithAKeyAreKept() {
        assertEquals("secretary=bob signal=1 tokenizer: x", Redactor.redact("secretary=bob signal=1 tokenizer: x"))
    }

    @Test
    fun urlUserInfoIsMasked() {
        assertEquals("http://$m@nas.local:5005/dav/a.mkv", Redactor.redact("http://user:pass@nas.local:5005/dav/a.mkv"))
        assertEquals("smb://$m@192.168.1.2/share", Redactor.redact("smb://admin:123@192.168.1.2/share"))
    }

    @Test
    fun jwtIsMasked() {
        val jwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJV_adQssw5c"
        assertEquals("bearer $m end", Redactor.redact("bearer $jwt end"))
    }

    @Test
    fun redactIsIdempotent() {
        val samples = listOf(
            "Cookie: a=b",
            "http://u:p@h/x?token=1&wd=2",
            """{"token":"abc","password":'p'}""",
            "Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0In0.abcdefghijkl",
            "api_key=k sign=s signature=t",
        )
        samples.forEach { s ->
            val once = Redactor.redact(s)
            assertEquals(s, once, Redactor.redact(once))
            val log = Redactor.forLog(s)
            assertEquals(s, log, Redactor.forLog(log))
        }
    }

    @Test
    fun logElidesPlainQueryValuesEvenAfterARedactedToken() {
        val out = Redactor.forLog("GET http://星河仓.example/api?wd=霓虹不眠&token=abc&page=2&ac=detail")
        assertEquals("GET http://星河仓.example/api?wd=…&token=$m&page=…&ac=…", out)
        assertFalse(out.contains("霓虹不眠"))
        // 账号密码与参数同时出现
        val both = Redactor.forLog("http://u:p@h.example/a?id=7")
        assertEquals("http://$m@h.example/a?id=…", both)
    }

    @Test
    fun hostHelpers() {
        assertEquals("a.example", Redactor.hostOf("https://user:pw@A.example:8443/x?y=1"))
        assertNull(Redactor.hostOf("csp_Bili"))
        assertNull(Redactor.hostOf(""))
        val only = Redactor.hostsOnly("连不上 https://a.example/api?token=1&wd=x 超时")
        assertEquals("连不上 a.example 超时", only)
        assertTrue(!only.contains("://"))
    }
}
