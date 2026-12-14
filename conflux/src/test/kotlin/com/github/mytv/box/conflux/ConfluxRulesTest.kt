package com.github.mytv.box.conflux

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfluxRulesTest {

    @Test
    fun `版本比较按三段补零`() {
        assertEquals(0, ConfluxRules.compareVersion("1.2", "1.2.0"))
        assertTrue(ConfluxRules.compareVersion("1.10.0", "1.9.0")!! > 0)
        assertTrue(ConfluxRules.compareVersion("1.2.0-beta.1", "1.2.0")!! == 0)
        assertNull(ConfluxRules.compareVersion("1.x", "1.2.0"))
        assertTrue(ConfluxRules.isNewer("2.0.0", "1.9.9"))
        assertFalse(ConfluxRules.isNewer("1.0.0", "1.0.0"))
    }

    @Test
    fun `params 合并顺序是 default 用户值 constants`() {
        val fields = listOf(
            ConfluxField(name = "limit", title = "数量", type = "number", default = JsonPrimitive(20)),
            ConfluxField(name = "token", title = "Token", type = "text", default = JsonPrimitive("")),
        )
        val merged = ConfluxRules.mergeFields(
            fields,
            mapOf("limit" to JsonPrimitive(5), "token" to JsonPrimitive("  ")),
            JsonObject(mapOf("limit" to JsonPrimitive(9), "site" to JsonPrimitive("x"))),
        )
        assertEquals(9, merged["limit"]!!.toString().toInt())
        assertEquals("", (merged["token"] as JsonPrimitive).content)
        assertEquals("x", (merged["site"] as JsonPrimitive).content)
    }

    @Test
    fun `accepts 同时看 source 与 mediaType`() {
        val ext = ConfluxExtension(type = "detail", id = "main", accepts = ConfluxAccepts(listOf("custom"), listOf("tv")))
        assertTrue(ConfluxRules.accepts(ext, MediaRef("custom", "1", "tv")))
        assertFalse(ConfluxRules.accepts(ext, MediaRef("custom", "1", "movie")))
        assertFalse(ConfluxRules.accepts(ext, MediaRef("url", "1", "tv")))
        assertFalse(ConfluxRules.accepts(ConfluxExtension(type = "detail", id = "x"), MediaRef("custom", "1")))
    }

    @Test
    fun `必填与可见条件`() {
        val fields = listOf(
            ConfluxField(name = "mode", title = "模式", type = "select", default = JsonPrimitive("a")),
            ConfluxField(
                name = "token", title = "Token", type = "text", required = true,
                visibleWhen = ConfluxVisibleWhen("mode", listOf("b")),
            ),
            ConfluxField(name = "on", title = "开关", type = "boolean", required = true, default = JsonPrimitive(false)),
        )
        assertTrue(ConfluxRules.missingRequired(fields, mapOf("mode" to JsonPrimitive("a"))).isEmpty())
        assertEquals(listOf("token"), ConfluxRules.missingRequired(fields, mapOf("mode" to JsonPrimitive("b"))).map { it.name })
    }

    @Test
    fun `服务默认缓存时间`() {
        assertEquals(60L, ConfluxRules.defaultTtl("detail", "load"))
        assertEquals(0L, ConfluxRules.defaultTtl("playback", "sources"))
        assertEquals(86400L, ConfluxRules.defaultTtl("timeline", "segments"))
        val ext = ConfluxExtension(type = "detail", id = "x", cache = ConfluxCache(ttlSeconds = 5))
        assertEquals(5L, ConfluxRules.ttlOf(ext, "load"))
    }
}
