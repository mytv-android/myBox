package com.github.mytv.box.vod

import com.github.mytv.box.data.Subscription
import com.github.mytv.box.data.db.CacheEntry
import com.github.mytv.box.data.db.SearchKeyword
import com.github.mytv.box.data.db.VodCollect
import com.github.mytv.box.data.db.VodRecord
import com.github.mytv.box.vod.backup.BackupCodec
import com.github.mytv.box.vod.backup.BackupFormatException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.ObjectOutputStream
import java.util.zip.GZIPOutputStream

class BackupCodecTest {
    private val record = VodRecord(
        id = 7, sourceKey = "csp_A", vodId = "v/1", updateTime = 1_700_000_000_000, siteName = "光年影视", vodName = "长夜将尽",
        vodPic = "https://img/1.jpg", vodRemarks = "更新至12集", flag = "高清线路", episodeIndex = 6, episodeName = "第7集",
        positionMs = 1_234_000, durationMs = 2_700_000,
    )
    private val collect = VodCollect(
        id = 3, sourceKey = "csp_A", vodId = "v/1", updateTime = 1_700_000_100_000, name = "长夜将尽", pic = null, siteName = "光年影视",
        remarks = "更新至12集", follow = true, episodeCount = 12, hasUpdate = true, lastCheck = 1_700_000_200_000,
    )

    @Test
    fun `myBox backup round trips every table`() {
        val progress = CacheEntry("abc123", BackupCodec.positionBytes(98_765))
        val text = BackupCodec.encode(
            records = listOf(record), collects = listOf(collect), cache = listOf(progress),
            keywords = listOf(SearchKeyword("山河", 5)), subscriptions = listOf(Subscription("星河", "https://x/tv.json;pk;key")), now = 42,
        )
        assertTrue(text.contains("\"app\": \"myBox\""))
        val data = BackupCodec.decode(text.toByteArray())
        assertEquals("myBox 备份", data.format)
        // id 不带进备份，导入时由本地库重新分配
        assertEquals(listOf(record.copy(id = 0)), data.records)
        assertEquals(listOf(collect.copy(id = 0)), data.collects)
        assertEquals("abc123", data.cache.single().key)
        assertArrayEquals(progress.data, data.cache.single().data)
        assertEquals(98_765L, BackupCodec.decodeStoredLong(data.cache.single().data))
        assertEquals(listOf(SearchKeyword("山河", 5)), data.keywords)
        assertEquals(listOf(Subscription("星河", "https://x/tv.json;pk;key")), data.subscriptions)
    }

    @Test
    fun `newer backup format is rejected with a clear message`() {
        try {
            BackupCodec.decode("""{"app":"myBox","format":99,"vodRecord":[]}""".toByteArray())
            fail()
        } catch (e: BackupFormatException) {
            assertTrue(e.message!!.contains("更新版本"))
        }
    }

    @Test
    fun `garbage and empty files are rejected`() {
        for (bad in listOf("", "   ", "<html></html>", """{"foo":1}""")) {
            try {
                BackupCodec.decode(bad.toByteArray())
                fail("should reject: $bad")
            } catch (_: BackupFormatException) {
            }
        }
    }

    @Test
    fun `FongMi backup imports history keep and config, gzip too`() {
        val json = """
            {"history":[
              {"key":"csp_A@@@v1@@@1","vodName":"长夜将尽","vodPic":"p","vodFlag":"线路1","vodRemarks":"第7集","position":60000,"duration":2700000,"createTime":1700000000000},
              {"key":"broken","vodName":"x"},
              {"key":"csp_A@@@v1","vodName":"重复","createTime":1}
            ],
            "keep":[
              {"key":"csp_B@@@v9","vodName":"霓虹不眠","siteName":"猫影视","createTime":5,"type":0},
              {"key":"live@@@CCTV1","vodName":"CCTV1","type":1}
            ],
            "config":[{"name":"星河","url":"https://x/tv.json","type":0},{"name":"直播","url":"https://x/live.txt","type":1}]}
        """.trimIndent()
        for (bytes in listOf(json.toByteArray(), gzip(json.toByteArray()))) {
            val data = BackupCodec.decode(bytes)
            assertEquals("FongMi 影视备份", data.format)
            val r = data.records.single()
            assertEquals("csp_A", r.sourceKey)
            assertEquals("v1", r.vodId)
            assertEquals("线路1", r.flag)
            assertEquals(6, r.episodeIndex)
            assertEquals(60_000L, r.positionMs)
            assertEquals(2_700_000L, r.durationMs)
            val k = data.collects.single()
            assertEquals("csp_B" to "v9", k.sourceKey to k.vodId)
            assertEquals("猫影视", k.siteName)
            assertEquals(listOf(Subscription("星河", "https://x/tv.json")), data.subscriptions)
        }
    }

    @Test
    fun `FongMi key splitting`() {
        assertEquals("a" to "b", BackupCodec.splitFongMiKey("a@@@b"))
        assertEquals("a" to "b", BackupCodec.splitFongMiKey("a@@@b@@@3"))
        assertNull(BackupCodec.splitFongMiKey("a"))
        assertNull(BackupCodec.splitFongMiKey("@@@b"))
        assertNull(BackupCodec.splitFongMiKey(null))
    }

    @Test
    fun `TVBox OSC record row uses columns first and VodInfo json as fallback`() {
        val info = """{"id":"88","name":"末班地铁","pic":"http://p","note":"全20集","playFlag":"量子","playIndex":18,"playNote":"第19集","sourceKey":"json_key"}"""
        val r = BackupCodec.recordFromTvBox("col_key", null, 99, info)!!
        assertEquals("col_key", r.sourceKey)
        assertEquals("88", r.vodId)
        assertEquals("末班地铁", r.vodName)
        assertEquals("量子", r.flag)
        assertEquals(18, r.episodeIndex)
        assertEquals("第19集", r.episodeName)
        assertEquals(99L, r.updateTime)
        val fromJson = BackupCodec.recordFromTvBox(null, "", 1, info)!!
        assertEquals("json_key", fromJson.sourceKey)
        assertNull(BackupCodec.recordFromTvBox(null, null, 1, null))
        assertEquals("id-only", BackupCodec.recordFromTvBox("k", "id-only", 1, "not json")!!.vodName)
    }

    @Test
    fun `stored progress decodes java serialized Long, Integer and raw 8 bytes`() {
        assertEquals(123_456_789L, BackupCodec.decodeStoredLong(javaSerialized(123_456_789L)))
        assertEquals(4321L, BackupCodec.decodeStoredLong(javaSerialized(4321)))
        assertEquals(77L, BackupCodec.decodeStoredLong(BackupCodec.positionBytes(77)))
        assertNull(BackupCodec.decodeStoredLong(byteArrayOf(1, 2, 3)))
        assertNull(BackupCodec.decodeStoredLong(null))
        assertNull(BackupCodec.decodeStoredLong(javaSerialized("text")))
    }

    @Test
    fun `sqlite and gzip magic detection`() {
        assertTrue(BackupCodec.isSqlite("SQLite format 3\u0000rest".toByteArray(Charsets.ISO_8859_1)))
        assertTrue(BackupCodec.isGzip(gzip("x".toByteArray())))
        assertEquals(false, BackupCodec.isSqlite("{}".toByteArray()))
    }

    @Test
    fun `legacy progress keys include the myBox key and are distinct`() {
        val keys = BackupCodec.legacyProgressKeys("s", "v", "f", 2)
        assertEquals(keys.distinct(), keys)
        assertTrue(keys.all { it.length == 32 })
    }

    private fun gzip(bytes: ByteArray): ByteArray = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(bytes) } }.toByteArray()

    private fun javaSerialized(value: Any): ByteArray = ByteArrayOutputStream().also { o -> ObjectOutputStream(o).use { it.writeObject(value) } }.toByteArray()
}
