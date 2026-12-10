package com.github.mytv.box.diag

import com.github.mytv.box.tvbox.Live
import com.github.mytv.box.tvbox.Parse
import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.tvbox.TvBoxConfig
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

class DiagnosticBundleTest {
    private val config = TvBoxConfig(
        spider = "https://jar.example.com/spider.jar;md5;0123456789abcdef",
        sites = listOf(
            Site(key = "cms", name = "光年影视", type = 1, api = "https://cms.example.com/api.php/provide/vod/?ac=list&token=tk-site"),
            Site(
                key = "csp", name = "星河仓", type = 3, api = "csp_XingHe",
                ext = buildJsonObject { put("cookie", "SESSDATA=ext-secret-value"); put("url", "https://ext-host.example/private/path") },
            ),
            Site(key = "js", name = "drpy 源", type = 3, api = "https://js.example.org/lib/drpy2.min.js", ext = JsonPrimitive("https://js.example.org/rules/a.js?key=ext-key")),
        ),
        lives = listOf(Live(name = "体育频道", url = "http://live.example.net/tv.m3u?user=u1&pass=p1")),
        parses = listOf(Parse(name = "解析一", type = 1, url = "https://parse.example.cn/?url=")),
    )

    @Test
    fun configSummaryHasNamesTypesAndDomainsOnly() {
        val text = ConfigSummary.build("https://sub.example.io/config.json?token=sub-token", "https://cfg.example.io/a.json", config)
        // 名称、类型、域名都在
        listOf("光年影视", "星河仓", "drpy 源", "体育频道", "解析一").forEach { assertTrue(it, text.contains(it)) }
        listOf("cms.example.com", "js.example.org", "live.example.net", "parse.example.cn", "jar.example.com", "cfg.example.io", "sub.example.io")
            .forEach { assertTrue(it, text.contains(it)) }
        assertTrue(text.contains("采集 JSON"))
        // 没有完整地址、查询参数、ext 里的东西
        assertFalse(text, text.contains("://"))
        listOf("token", "tk-site", "sub-token", "api.php", "spider.jar", "md5", "drpy2.min.js", "pass=p1", "ext-secret-value", "SESSDATA", "ext-host.example", "ext-key", "rules/a.js")
            .forEach { assertFalse(it, text.contains(it)) }
    }

    @Test
    fun configSummaryWithoutConfig() {
        val text = ConfigSummary.build(null, null, null)
        assertTrue(text.contains("没有加载配置"))
    }

    @Test
    fun zipEntriesMatchCheckedItems() {
        val inputs = DiagnosticInputs(
            device = DeviceSummary.build(
                CrashEnvironment("1.0", 128, "15", 35, "Google", "Pixel 7", "arm64-v8a"),
                abis = listOf("arm64-v8a", "armeabi-v7a"),
            ),
            config = ConfigSummary.build(null, "https://cfg.example.io/a.json", config),
            logs = listOf("12-09 10:00:00.000 I/T: a", "12-09 10:00:01.000 E/T: Cookie: sid=1"),
            crash = "myBox 崩溃报告\n异常：\njava.lang.RuntimeException",
            speed = SpeedSummary.build(listOf(SpeedSummary.Row("光年影视", true, 320, 0L), SpeedSummary.Row("星河仓", false, 0, 0L, "连不上 https://a.example/x?token=1"))),
        )
        val checked = setOf(DiagItem.Device, DiagItem.Logs, DiagItem.Speed)
        val entries = DiagnosticBundle.entries(checked, inputs)
        assertEquals(listOf("device.txt", "log.txt", "speed.txt"), entries.map { it.first })

        val names = unzip(DiagnosticBundle.zipBytes(entries)).keys.toList()
        assertEquals(listOf("device.txt", "log.txt", "speed.txt"), names)

        // 全选时五个都在；包里的内容再脱敏一次
        val all = unzip(DiagnosticBundle.zipBytes(DiagnosticBundle.entries(DiagItem.entries.toSet(), inputs)))
        assertEquals(DiagItem.entries.map { it.fileName }, all.keys.toList())
        assertFalse(all.getValue("log.txt").contains("sid=1"))
        assertTrue(all.getValue("device.txt").contains("ABI：arm64-v8a, armeabi-v7a"))
        assertTrue(all.getValue("device.txt").contains("Android 15 (API 35)"))
        assertFalse(all.getValue("speed.txt").contains("://"))
        assertTrue(all.getValue("speed.txt").contains("a.example"))
    }

    @Test
    fun itemsWithoutContentAreSkipped() {
        val inputs = DiagnosticInputs(device = "设备", logs = emptyList(), crash = null, speed = null, config = null)
        val entries = DiagnosticBundle.entries(DiagItem.entries.toSet(), inputs)
        assertEquals(listOf("device.txt"), entries.map { it.first })
        assertTrue(DiagnosticBundle.entries(emptySet(), inputs).isEmpty())
        assertTrue(DiagnosticBundle.fileName(0).matches(Regex("myBox-diag-\\d{8}-\\d{4}\\.zip")))
    }

    private fun unzip(bytes: ByteArray): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                out[e.name] = zip.readBytes().toString(Charsets.UTF_8)
            }
        }
        return out
    }
}
