package com.github.mytv.box.netdisk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 网盘凭据的识别与规范化：夸克/UC 看 __pus，百度看 BDUSS，阿里取 refresh_token。 */
class NetdiskCredentialsTest {

    @Test
    fun `quark accepts cookie with pus and strips json envelope`() {
        val raw = """{"cookie":"__pus=abc123; __puus=def456"}"""
        assertTrue(NetdiskCredentials.isUsable(NetdiskDrive.Quark, raw))
        assertEquals("__pus=abc123; __puus=def456", NetdiskCredentials.normalize(NetdiskDrive.Quark, raw))
        assertFalse(NetdiskCredentials.isUsable(NetdiskDrive.Quark, "foo=bar"))
    }

    @Test
    fun `uc requires pus or puus`() {
        assertTrue(NetdiskCredentials.isUsable(NetdiskDrive.Uc, "__pus=xyz789"))
        assertTrue(NetdiskCredentials.isUsable(NetdiskDrive.Uc, "__puus=xyz789"))
        assertFalse(NetdiskCredentials.isUsable(NetdiskDrive.Uc, "uid=1; token=longenough"))
    }

    @Test
    fun `baidu requires long enough bduss`() {
        assertTrue(NetdiskCredentials.isUsable(NetdiskDrive.Baidu, "BDUSS=abcdefghijklmn; STOKEN=x"))
        assertFalse(NetdiskCredentials.isUsable(NetdiskDrive.Baidu, "BDUSS=short"))
        assertEquals("BDUSS=abcdefghijklmn; STOKEN=x", NetdiskCredentials.normalize(NetdiskDrive.Baidu, " BDUSS=abcdefghijklmn; STOKEN=x "))
    }

    @Test
    fun `ali extracts refresh token from json cookie and ali_token form`() {
        val token = "refresh-token-1234567890"
        assertEquals(token, NetdiskCredentials.extractAliRefreshToken(token))
        assertEquals(token, NetdiskCredentials.extractAliRefreshToken("ali_token=$token"))
        assertEquals(token, NetdiskCredentials.extractAliRefreshToken("""{"refresh_token":"$token"}"""))
        assertEquals(token, NetdiskCredentials.extractAliRefreshToken("foo=1; refresh_token=$token; bar=2"))
        assertEquals("ali_token=$token", NetdiskCredentials.normalize(NetdiskDrive.Ali, token))
        assertFalse(NetdiskCredentials.isUsable(NetdiskDrive.Ali, "short"))
        assertFalse(NetdiskCredentials.isUsable(NetdiskDrive.Ali, "https://example.com/token"))
    }

    @Test
    fun `extended drives reject urls and placeholders`() {
        assertTrue(NetdiskCredentials.isUsable(NetdiskDrive.Pan115, "UID=123; CID=456; SEID=longenough"))
        assertTrue(NetdiskCredentials.isUsable(NetdiskDrive.Pan123, "token-1234567890"))
        assertFalse(NetdiskCredentials.isUsable(NetdiskDrive.Thunder, "https://pan.xunlei.com/s/abc"))
        assertFalse(NetdiskCredentials.isUsable(NetdiskDrive.Tianyi, "null"))
        assertFalse(NetdiskCredentials.isUsable(NetdiskDrive.Mobile, "未登录"))
        assertFalse(NetdiskCredentials.isUsable(NetdiskDrive.PikPak, "<html>502 Bad Gateway</html>"))
    }

    @Test
    fun `account id survives relogin and separates accounts`() {
        val first = "uid=1; __pus=same-account-token; extra=one"
        val second = "uid=1; __pus=same-account-token; extra=two"
        val other = "uid=2; __pus=another-account-token"
        assertEquals(
            NetdiskCredentials.deriveAccountId(NetdiskDrive.Quark, first),
            NetdiskCredentials.deriveAccountId(NetdiskDrive.Quark, second),
        )
        assertNotEquals(
            NetdiskCredentials.deriveAccountId(NetdiskDrive.Quark, first),
            NetdiskCredentials.deriveAccountId(NetdiskDrive.Quark, other),
        )
    }

    @Test
    fun `cookie map round trip keeps case and skips attributes`() {
        val map = NetdiskCredentials.parseCookieMap("BDUSS=abc; Path=/; Secure")
        assertEquals(mapOf("BDUSS" to "abc"), map)
        assertEquals("abc", NetdiskCredentials.cookieValueIgnoreCase(map, "bduss"))
        assertEquals("BDUSS=abc", NetdiskCredentials.formatCookieMap(map))
    }

    @Test
    fun `drive alias matching finds netdisk lines`() {
        assertEquals(NetdiskDrive.Quark, NetdiskDrive.matchText("夸父 4K"))
        assertEquals(NetdiskDrive.Uc, NetdiskDrive.matchText("优汐"))
        assertEquals(NetdiskDrive.Baidu, NetdiskDrive.matchText("嘟嘟原画"))
        assertEquals(NetdiskDrive.Ali, NetdiskDrive.matchText("阿里云盘"))
        assertEquals(NetdiskDrive.Pan115, NetdiskDrive.matchText("115原画"))
        assertEquals(NetdiskDrive.Pan123, NetdiskDrive.matchText("123云盘"))
    }
}
