package com.github.mytv.box.conflux

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfluxJsonTest {

    private val catalog = """
    {
      "format": 1,
      "title": "示例源",
      "description": "可选",
      "updated": "2026-09-24T08:00:00.123Z",
      "packages": [
        {"id":"a.b","title":"A","version":"1.2.0","engine":1,"types":["widget","detail"],"url":"https://example.com/a.js"},
        {"id":"old","title":"Old","version":"1.0.0","engine":2,"types":["widget"],"url":"https://example.com/old.js"},
        {"id":"bad","title":"Bad","version":"1.0.0","engine":1,"types":["widget"],"url":"ftp://example.com/bad.js"}
      ]
    }
    """.trimIndent()

    @Test
    fun `目录校验必填字段并丢弃不合法条目`() {
        val parsed = ConfluxJson.catalog(catalog)
        assertEquals(1, parsed.format)
        assertEquals("示例源", parsed.title)
        assertEquals(listOf("a.b"), parsed.packages.map { it.id })
    }

    @Test(expected = ConfluxException::class)
    fun `format 不是 1 时整份目录失败`() {
        ConfluxJson.catalog(catalog.replace("\"format\": 1", "\"format\": 2"))
    }

    @Test(expected = ConfluxException::class)
    fun `types 缺失时整份目录失败`() {
        ConfluxJson.catalog(catalog.replace("\"types\":[\"widget\",\"detail\"],", ""))
    }

    @Test(expected = ConfluxException::class)
    fun `updated 不是 ISO 时间时整份目录失败`() {
        ConfluxJson.catalog(catalog.replace("\"2026-09-24T08:00:00.123Z\"", "\"昨天\""))
    }

    @Test
    fun `条目解析跳过坏数据`() {
        val json = Json.parseToJsonElement(
            """
            {"items":[
              {"ref":{"source":"custom","id":"1"},"title":"ok","images":{"poster":"p.jpg"}},
              {"ref":{"source":"","id":"2"},"title":"bad"},
              {"title":"no ref"}
            ],"next":{"page":2}}
            """.trimIndent(),
        )
        val page = ConfluxJson.page(json)
        assertEquals(1, page.items.size)
        assertEquals("ok", page.items[0].title)
        assertTrue(page.next != null)
    }

    @Test
    fun `时间轴过滤非法区间并排序`() {
        val json = Json.parseToJsonElement(
            """
            [
              {"type":"credits","start":100,"end":90},
              {"type":"intro","start":80,"end":95},
              {"type":"recap","start":10,"end":30}
            ]
            """.trimIndent(),
        )
        val segments = ConfluxJson.timeline(json)
        assertEquals(listOf("recap", "intro"), segments.map { it.type })
    }
}
