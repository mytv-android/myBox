package com.github.mytv.box.sync

import com.github.mytv.box.library.crypto.SecretCipher
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.TimeZone
import javax.crypto.spec.SecretKeySpec

/** 同步文件的格式、本机凭据的加密存储、界面上的时间文字。 */
class SyncDocumentTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun failure(block: () -> Unit): SyncException {
        try {
            block()
        } catch (e: SyncException) {
            return e
        }
        fail("应该抛出 SyncException")
        throw AssertionError()
    }

    @Test
    fun `encode writes app and format and decodes back the same document`() {
        val doc = SyncDocument(
            updatedAt = 1_700_000_000_000,
            updatedBy = "d-1",
            devices = listOf(SyncDevice("d-1", "客厅电视", "tv", 1_700_000_000_000)),
            sections = mapOf(
                SyncSection.Favorites.key to mapOf("csp_x|123" to SyncRecord(updatedAt = 5, data = JsonPrimitive("霓虹不眠"), by = "d-1")),
                SyncSection.Configs.key to mapOf("https://a/x.json" to SyncRecord(updatedAt = 1, deletedAt = 9, by = "d-2")),
            ),
        )
        val text = SyncDocument.encode(doc)
        assertTrue(text.contains("\"app\":\"myBox\""))
        assertTrue(text.contains("\"format\":${SyncDocument.FORMAT}"))
        assertEquals(doc, SyncDocument.decode(text))
        assertEquals("客厅电视", SyncDocument.decode(text).uploader?.name)
    }

    @Test
    fun `decode ignores unknown fields from newer minor versions`() {
        val doc = SyncDocument.decode("""{"app":"myBox","format":1,"extra":true,"sections":{"favorites":{"k":{"updatedAt":3,"note":"x"}}}}""")
        assertEquals(3L, doc.section(SyncSection.Favorites)["k"]!!.updatedAt)
    }

    @Test
    fun `decode rejects a newer format, another app and broken json`() {
        val newer = failure { SyncDocument.decode("""{"app":"myBox","format":${SyncDocument.FORMAT + 1}}""") }
        assertEquals(SyncFailure.Corrupt, newer.kind)
        assertTrue(newer.message.contains("更新"))

        assertEquals(SyncFailure.Corrupt, failure { SyncDocument.decode("""{"app":"myMusic","format":1}""") }.kind)
        assertEquals(SyncFailure.Corrupt, failure { SyncDocument.decode("<html>not json</html>") }.kind)
    }

    @Test
    fun `credentials round trip through the encrypted file and never appear in plain text`() {
        val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
        val file = tmp.newFolder("sync").resolve(SyncSecretStore.FILE_NAME)
        val store = SyncSecretStore(file, SecretCipher { key })
        assertNull(store.load())

        val creds = SyncCredentials(password = "app-pass-123", token = "ghp_secretToken")
        store.save(creds)
        assertEquals(creds, store.load())
        val raw = file.readText()
        assertFalse(raw.contains("app-pass-123"))
        assertFalse(raw.contains("ghp_secretToken"))
        assertFalse(creds.toString().contains("ghp_secretToken"))

        // 换了密钥（换设备、清了 Keystore）：解不开就当没有，让用户重新输入
        val other = SyncSecretStore(file, SecretCipher { SecretKeySpec(ByteArray(32) { 7 }, "AES") })
        assertNull(other.load())

        store.clear()
        assertNull(store.load())
    }

    @Test
    fun `account identity changes with the location and title names the vendor`() {
        val a = SyncAccount("webdav", url = "dav.jianguoyun.com/dav", username = "me@x.com", directory = "/myBox/")
        assertEquals("坚果云 WebDAV", a.title)
        assertEquals("坚果云", a.shortName)
        assertEquals("dav.jianguoyun.com/dav/myBox/", a.location)
        assertEquals(a.identity, a.copy(directory = "myBox").identity)
        assertFalse(a.identity == a.copy(directory = "other").identity)
        assertEquals("abc123", extractRemoteId("https://gist.github.com/someone/abc123"))
    }

    @Test
    fun `relative times read like the design`() {
        val utc = TimeZone.getTimeZone("UTC")
        val now = 1_765_276_200_000L // 2025-12-09 10:30 UTC
        assertEquals("9:15", SyncText.clock(now - 75 * 60_000, now, utc))
        assertEquals("昨天 21:30", SyncText.clock(now - 13 * 3_600_000L, now, utc))
        assertEquals("3 天前", SyncText.clock(now - 3 * 86_400_000L, now, utc))
        assertEquals("10 月 1 日", SyncText.clock(1_759_276_800_000L, now, utc))
        assertEquals("3 天前同步过", SyncText.synced(now - 3 * 86_400_000L, now, utc))
        assertEquals(
            "这台手机、客厅电视（9:15）、书房平板（3 天前）",
            SyncText.devices(
                "这台手机", "me",
                listOf(
                    SyncDevice("pad", "书房平板", "tablet", now - 3 * 86_400_000L),
                    SyncDevice("me", "Pixel 9", "phone", now),
                    SyncDevice("tv", "客厅电视", "tv", now - 75 * 60_000),
                ),
                now, utc,
            ),
        )
    }
}
