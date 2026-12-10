package com.github.mytv.box.sync

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 三方合并（设计稿 S23「合并」）：新的一边胜出、墓碑和 90 天过期、删除对修改的冲突、设置逐键、进度按时间不按位置。 */
class SyncMergeTest {
    private val all = SyncSection.entries.toSet()
    private val day = 24 * 60 * 60 * 1000L

    private fun rec(at: Long, v: String, by: String = "phone") = SyncRecord(updatedAt = at, data = JsonPrimitive(v), by = by)

    private fun tomb(at: Long, deletedAt: Long, by: String = "phone") = SyncRecord(updatedAt = at, deletedAt = deletedAt, by = by)

    private fun sections(s: SyncSection, vararg records: Pair<String, SyncRecord>): SyncSections = mapOf(s.key to mapOf(*records))

    private fun progress(at: Long, positionMs: Int, by: String) =
        SyncRecord(updatedAt = at, data = buildJsonObject { put("vodName", "霓虹不眠"); put("position", positionMs) }, by = by)

    @Test
    fun `both sides changed a favorite - the newer change wins without a conflict`() {
        val base = sections(SyncSection.Favorites, "s|1" to rec(1, "A"))
        val local = sections(SyncSection.Favorites, "s|1" to rec(30, "B"))
        val remote = sections(SyncSection.Favorites, "s|1" to rec(20, "C", by = "tv"))

        val r = SyncMerge.merge(base, local, remote, all, now = 100)
        assertEquals(rec(30, "B"), r.merged[SyncSection.Favorites.key]!!["s|1"])
        assertTrue(r.conflicts.isEmpty())

        val r2 = SyncMerge.merge(base, sections(SyncSection.Favorites, "s|1" to rec(10, "B")), remote, all, now = 100)
        assertEquals(rec(20, "C", by = "tv"), r2.merged[SyncSection.Favorites.key]!!["s|1"])
    }

    @Test
    fun `only one side changed - that side is taken even with an older timestamp`() {
        val base = sections(SyncSection.Configs, "u" to rec(50, "A"))
        val local = sections(SyncSection.Configs, "u" to rec(50, "A"))
        val remote = sections(SyncSection.Configs, "u" to rec(40, "B", by = "tv"))
        val r = SyncMerge.merge(base, local, remote, all, now = 100)
        assertEquals("B", r.merged[SyncSection.Configs.key]!!["u"]!!.data!!.jsonPrimitive.content)
        assertTrue(r.conflicts.isEmpty())
    }

    @Test
    fun `progress takes the later update even when its position is smaller`() {
        val base = sections(SyncSection.History, "s|1" to progress(1, 1_000, "phone"))
        // 这台手机重看：位置变小，但时间更晚
        val local = sections(SyncSection.History, "s|1" to progress(10, 3_000, "phone"))
        val remote = sections(SyncSection.History, "s|1" to progress(5, 9_000, "tv"))
        val merged = SyncMerge.merge(base, local, remote, all, now = 100).merged[SyncSection.History.key]!!["s|1"]!!
        assertEquals(3_000, merged.data!!.jsonObject["position"]!!.jsonPrimitive.int)

        val local2 = sections(SyncSection.History, "s|1" to progress(5, 9_000, "phone"))
        val remote2 = sections(SyncSection.History, "s|1" to progress(10, 3_000, "tv"))
        val merged2 = SyncMerge.merge(base, local2, remote2, all, now = 100).merged[SyncSection.History.key]!!["s|1"]!!
        assertEquals(3_000, merged2.data!!.jsonObject["position"]!!.jsonPrimitive.int)
        assertEquals("tv", merged2.by)
    }

    @Test
    fun `deletions travel as tombstones and expire after 90 days`() {
        val base = sections(SyncSection.Favorites, "s|1" to rec(1, "A"))
        val local = sections(SyncSection.Favorites, "s|1" to tomb(1, 100))
        val remote = sections(SyncSection.Favorites, "s|1" to rec(1, "A"))

        val kept = SyncMerge.merge(base, local, remote, all, now = 200).merged[SyncSection.Favorites.key]!!
        assertTrue(kept["s|1"]!!.deleted)

        val expired = SyncMerge.merge(base, local, remote, all, now = 100 + SyncDocument.TOMBSTONE_TTL_MS).merged[SyncSection.Favorites.key]!!
        assertNull(expired["s|1"])

        // 云端早就过期的墓碑也一起清掉
        val old = SyncMerge.merge(null, emptyMap(), sections(SyncSection.Favorites, "x" to tomb(1, 2)), all, now = 91 * day).merged
        assertTrue(old[SyncSection.Favorites.key].orEmpty().isEmpty())
    }

    @Test
    fun `a newer tombstone beats an older edit for favorites`() {
        val base = sections(SyncSection.Favorites, "s|1" to rec(1, "A"))
        val local = sections(SyncSection.Favorites, "s|1" to tomb(1, 30))
        val remote = sections(SyncSection.Favorites, "s|1" to rec(20, "B", by = "tv"))
        val r = SyncMerge.merge(base, local, remote, all, now = 100)
        assertTrue(r.merged[SyncSection.Favorites.key]!!["s|1"]!!.deleted)
        assertTrue(r.conflicts.isEmpty())
    }

    @Test
    fun `delete versus modify on a config is a conflict and local stays in the result`() {
        val url = "https://a.example/tvbox/v2.json"
        val base = sections(SyncSection.Configs, url to rec(1, "星河仓 线路二"))
        val local = sections(SyncSection.Configs, url to tomb(1, 20))
        val remote = sections(SyncSection.Configs, url to rec(31, "星河仓 线路二（新）", by = "tv"))

        val r = SyncMerge.merge(base, local, remote, all, now = 100)
        assertEquals(1, r.conflicts.size)
        val c = r.conflicts.single()
        assertEquals(SyncSection.Configs, c.section)
        assertEquals("configs/$url", c.id)
        assertTrue(c.local!!.deleted)
        assertEquals(remote[SyncSection.Configs.key]!![url], c.remote)
        assertEquals(setOf(url), r.conflictKeys(SyncSection.Configs))
        assertTrue(r.merged[SyncSection.Configs.key]!![url]!!.deleted)
    }

    @Test
    fun `settings merge key by key and conflict only on different values for the same key`() {
        val base = mapOf(SyncSection.Settings.key to mapOf("app.theme" to rec(1, "system"), "app.lang" to rec(1, "zh")))
        val local = mapOf(SyncSection.Settings.key to mapOf("app.theme" to rec(10, "dark"), "app.lang" to rec(1, "zh")))
        val remote = mapOf(SyncSection.Settings.key to mapOf("app.theme" to rec(1, "system"), "app.lang" to rec(12, "en", by = "tv")))

        val r = SyncMerge.merge(base, local, remote, all, now = 100)
        val s = r.merged[SyncSection.Settings.key]!!
        assertEquals("dark", s["app.theme"]!!.data!!.jsonPrimitive.content)
        assertEquals("en", s["app.lang"]!!.data!!.jsonPrimitive.content)
        assertTrue(r.conflicts.isEmpty())

        // 同一个键两边改成不同的值：冲突
        val remote2 = mapOf(SyncSection.Settings.key to mapOf("app.theme" to rec(12, "light", by = "tv"), "app.lang" to rec(1, "zh")))
        val r2 = SyncMerge.merge(base, local, remote2, all, now = 100)
        assertEquals(listOf("app.theme"), r2.conflicts.map { it.key })

        // 改成同一个值：不算冲突
        val remote3 = mapOf(SyncSection.Settings.key to mapOf("app.theme" to rec(12, "dark", by = "tv"), "app.lang" to rec(1, "zh")))
        assertTrue(SyncMerge.merge(base, local, remote3, all, now = 100).conflicts.isEmpty())
    }

    @Test
    fun `first merge without a base takes the newer side and never conflicts`() {
        val local = sections(SyncSection.Configs, "u" to rec(5, "A"))
        val remote = sections(SyncSection.Configs, "u" to rec(7, "B", by = "tv"), "v" to rec(3, "C", by = "tv"))
        val r = SyncMerge.merge(null, local, remote, all, now = 100)
        assertTrue(r.conflicts.isEmpty())
        assertEquals(setOf("u", "v"), r.merged[SyncSection.Configs.key]!!.keys)
        assertEquals("B", r.merged[SyncSection.Configs.key]!!["u"]!!.data!!.jsonPrimitive.content)
    }

    @Test
    fun `disabled categories keep the cloud data and unknown sections are preserved`() {
        val remote = mapOf(
            SyncSection.Favorites.key to mapOf("s|1" to rec(1, "云端")),
            "future" to mapOf("k" to rec(1, "新版本写的")),
        )
        val local = sections(SyncSection.Favorites, "s|2" to rec(5, "本机"))
        val r = SyncMerge.merge(null, local, remote, all - SyncSection.Favorites, now = 100)
        assertEquals(remote[SyncSection.Favorites.key], r.merged[SyncSection.Favorites.key])
        assertEquals(remote["future"], r.merged["future"])
    }

    @Test
    fun `while blocked the base keeps the old snapshot for conflicting keys only`() {
        val base = mapOf(SyncSection.Configs.key to mapOf("u" to rec(1, "A"), "v" to rec(1, "V")))
        val remote = mapOf(SyncSection.Configs.key to mapOf("u" to rec(9, "B"), "v" to rec(9, "V2")))
        val conflict = SyncConflict(SyncSection.Configs, "u", null, remote[SyncSection.Configs.key]!!["u"])
        val next = SyncMerge.baseWhileBlocked(base, remote, listOf(conflict))
        assertEquals(rec(1, "A"), next[SyncSection.Configs.key]!!["u"])
        assertEquals(rec(9, "V2"), next[SyncSection.Configs.key]!!["v"])
    }

    @Test
    fun `scan seeds from the base then records changes and deletions`() {
        val base = mapOf("a" to rec(5, "A"))
        val seeded = SyncMerge.scan(
            shadow = null,
            current = mapOf("a" to LocalItem(JsonPrimitive("A")), "b" to LocalItem(JsonPrimitive("B"), at = 7)),
            base = base, now = 100, deviceId = "phone",
        )
        assertEquals(rec(5, "A"), seeded["a"])
        assertEquals(rec(7, "B"), seeded["b"])

        val changed = SyncMerge.scan(seeded, mapOf("a" to LocalItem(JsonPrimitive("A2"))), base, now = 200, deviceId = "phone")
        assertEquals(rec(200, "A2"), changed["a"])
        assertEquals(200L, changed["b"]!!.deletedAt)

        // 被历史条数上限挤掉的不算删除
        val trimmed = SyncMerge.scan(seeded, mapOf("a" to LocalItem(JsonPrimitive("A"))), base, now = 200, deviceId = "phone") { k, _ -> k == "b" }
        assertFalse("b" in trimmed)
    }

    @Test
    fun `local view overlays the shadow on the base`() {
        val base = mapOf(SyncSection.Favorites.key to mapOf("a" to rec(1, "A"), "z" to rec(1, "Z")))
        val shadow = mapOf(SyncSection.Favorites.key to mapOf("a" to rec(9, "A2")))
        val view = SyncMerge.localView(base, shadow, setOf(SyncSection.Favorites))[SyncSection.Favorites.key]!!
        assertEquals(rec(9, "A2"), view["a"])
        assertEquals(rec(1, "Z"), view["z"])
    }

    @Test
    fun `use local overwrites the cloud with tombstones and use remote takes the cloud`() {
        val local = sections(SyncSection.Favorites, "a" to rec(1, "A"))
        val remote = sections(SyncSection.Favorites, "a" to rec(2, "A", by = "tv"), "b" to rec(3, "B", by = "tv"))
        val over = SyncMerge.overwriteRemote(local, remote, all, now = 100, deviceId = "phone")[SyncSection.Favorites.key]!!
        assertFalse(over["a"]!!.deleted)
        assertEquals(100L, over["b"]!!.deletedAt)

        val taken = SyncMerge.useRemote(remote, all, now = 100)
        assertEquals(remote[SyncSection.Favorites.key], taken[SyncSection.Favorites.key])
    }

    @Test
    fun `history in the cloud keeps the newest 1000 entries`() {
        val many = (1..1005).associate { "s|$it" to rec(it.toLong(), "v$it") }
        val capped = SyncMerge.capHistory(many)
        assertEquals(SyncDocument.HISTORY_CAP, capped.size)
        assertFalse("s|5" in capped)
        assertTrue("s|1005" in capped)
    }

    @Test
    fun `same sections ignores empty sections but not timestamps`() {
        val a = mapOf(SyncSection.Favorites.key to mapOf("a" to rec(1, "A")), SyncSection.Lives.key to emptyMap())
        val b = mapOf(SyncSection.Favorites.key to mapOf("a" to rec(1, "A")))
        assertTrue(SyncMerge.sameSections(a, b))
        assertFalse(SyncMerge.sameSections(a, mapOf(SyncSection.Favorites.key to mapOf("a" to rec(2, "A")))))
    }
}
