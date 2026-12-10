package com.github.mytv.box.tvbox.danmaku

import com.github.mytv.box.tvbox.RoutedServer
import com.github.mytv.box.tvbox.textResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 弹幕 XML 来自网络，任何外部实体 / 外部 DTD 都不能读本地文件或发请求（XXE）。 */
class DanmakuXxeTest {

    private val secret: File = File.createTempFile("danmaku-xxe", ".txt").apply { writeText("TOP-SECRET-CONTENT") }

    @After
    fun cleanup() {
        secret.delete()
    }

    private fun assertNoLeak(items: List<DanmakuItem>) {
        assertTrue(items.toString(), items.none { "TOP-SECRET" in it.text })
    }

    @Test
    fun externalGeneralEntity_isNotExpanded() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE i [<!ENTITY xxe SYSTEM "${secret.toURI()}">]>
            <i><d p="1,1,25,16777215">&xxe;</d><d p="2,1,25,16777215">正常</d></i>""".trimIndent()
        val items = DanmakuParser.parse(xml)
        assertNoLeak(items)
        // &xxe; 不是合法实体，修复阶段已被转义成字面量
        assertEquals(listOf("&xxe;", "正常"), items.map { it.text })
    }

    @Test
    fun saxLayerItself_blocksExternalEntities() {
        // 绕过 escapeIllegalEntities，直接喂给第 2 级 SAX：靠解析器特性 + 空 EntityResolver 挡住
        val xml = """<?xml version="1.0"?>
            <!DOCTYPE i [<!ENTITY xxe SYSTEM "${secret.toURI()}">]>
            <i><d p="1,1,25,16777215">&xxe;</d><d p="2,1,25,16777215">ok</d></i>""".trimIndent()
        val out = mutableListOf<DanmakuParser.RawDanmaku>()
        DanmakuParser.parseBySax(xml, 0, out)
        assertTrue(out.map { it.text }.toString(), out.none { "TOP-SECRET" in it.text })
    }

    @Test
    fun externalDtdAndParameterEntities_makeNoNetworkRequest() {
        RoutedServer { textResponse("<!ENTITY leak \"TOP-SECRET-CONTENT\">", contentType = "application/xml-dtd") }.use { server ->
            val external = """<?xml version="1.0"?>
                <!DOCTYPE i SYSTEM "${server.url("/evil.dtd")}">
                <i><d p="1,1,25,16777215">&leak;</d></i>""".trimIndent()
            val parameter = """<?xml version="1.0"?>
                <!DOCTYPE i [<!ENTITY % ext SYSTEM "${server.url("/param.dtd")}"> %ext;]>
                <i><d p="2,1,25,16777215">&leak;正文</d></i>""".trimIndent()
            assertNoLeak(DanmakuParser.parse(external))
            assertNoLeak(DanmakuParser.parse(parameter))
            for (xml in listOf(external, parameter)) {
                DanmakuParser.parseBySax(xml, 0, mutableListOf())
            }
            assertTrue(server.requests.map { it.url }.toString(), server.requests.isEmpty())
        }
    }

    @Test
    fun billionLaughs_isNotExpanded() {
        val entities = (1..9).joinToString("") { n -> "<!ENTITY l$n \"" + "&l${n - 1};".repeat(10) + "\">" }
        val xml = "<?xml version=\"1.0\"?><!DOCTYPE i [<!ENTITY l0 \"lol\">$entities]><i><d p=\"1,1,25,16777215\">&l9;</d></i>"
        val start = System.nanoTime()
        val items = DanmakuParser.parse(xml)
        assertTrue("耗时过长", System.nanoTime() - start < 5_000_000_000L)
        assertEquals(listOf("&l9;"), items.map { it.text })
        assertFalse(items.any { it.text.contains("lollol") })
    }
}
