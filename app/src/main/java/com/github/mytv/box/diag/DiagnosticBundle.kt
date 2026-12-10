package com.github.mytv.box.diag

import com.github.mytv.box.tvbox.TvBoxConfig
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 诊断包（设计稿 S23「诊断包」）：逐项勾选，打成一个 zip。每一项是包里的一个文本文件；
 * 写进包之前统一再脱敏一次（[Redactor.redact]），配置摘要和测速结果只留主机名。
 *
 * 纯 Kotlin：收集数据（读设备信息、读当前配置）在界面层做，这里只负责成文和打包，JVM 单元测试直接覆盖。
 */
enum class DiagItem(val fileName: String, val title: String) {
    Device("device.txt", "设备与系统"),
    Config("config.txt", "当前配置摘要"),
    Logs("log.txt", "最近日志"),
    Crash("crash.txt", "上次崩溃报告"),
    Speed("speed.txt", "各站点测速结果"),
}

/** 各项的原始内容；为 null（或空列表）表示这一项没有东西可装。 */
data class DiagnosticInputs(
    val device: String,
    val config: String? = null,
    val logs: List<String> = emptyList(),
    val crash: String? = null,
    val speed: String? = null,
) {
    fun available(item: DiagItem): Boolean = when (item) {
        DiagItem.Device -> device.isNotBlank()
        DiagItem.Config -> !config.isNullOrBlank()
        DiagItem.Logs -> logs.isNotEmpty()
        DiagItem.Crash -> !crash.isNullOrBlank()
        DiagItem.Speed -> !speed.isNullOrBlank()
    }
}

object DiagnosticBundle {
    /** 默认勾选：设计稿里测速结果默认不勾。 */
    val DEFAULT_ITEMS: Set<DiagItem> = setOf(DiagItem.Device, DiagItem.Config, DiagItem.Logs, DiagItem.Crash)

    /** 勾选且有内容的项 → (文件名, 文本)，顺序固定。 */
    fun entries(items: Set<DiagItem>, inputs: DiagnosticInputs): List<Pair<String, String>> =
        DiagItem.entries.filter { it in items && inputs.available(it) }.map { item ->
            val text = when (item) {
                DiagItem.Device -> inputs.device
                DiagItem.Config -> inputs.config.orEmpty()
                DiagItem.Logs -> inputs.logs.joinToString("\n")
                DiagItem.Crash -> inputs.crash.orEmpty()
                DiagItem.Speed -> inputs.speed.orEmpty()
            }
            item.fileName to Redactor.redact(text).trimEnd() + "\n"
        }

    fun writeZip(out: OutputStream, entries: List<Pair<String, String>>, time: Long = System.currentTimeMillis()) {
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name).apply { this.time = time })
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
    }

    fun zipBytes(entries: List<Pair<String, String>>, time: Long = System.currentTimeMillis()): ByteArray =
        ByteArrayOutputStream().also { writeZip(it, entries, time) }.toByteArray()

    /** myBox-diag-20261209-1530.zip */
    fun fileName(now: Long = System.currentTimeMillis()): String =
        "myBox-diag-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.ROOT).format(Date(now)) + ".zip"
}

/** 设备与系统：型号、Android 版本、ABI；不含序列号、Android ID 这类标识。 */
object DeviceSummary {
    fun build(environment: CrashEnvironment, abis: List<String>, extras: List<Pair<String, String>> = emptyList()): String = buildString {
        appendLine("myBox 诊断包 · 设备与系统")
        appendLine("应用：myBox ${environment.versionName} (${environment.versionCode})")
        appendLine("系统：Android ${environment.androidRelease} (API ${environment.api})")
        appendLine("型号：${environment.manufacturer} ${environment.model}".trimEnd())
        appendLine("ABI：" + abis.ifEmpty { listOf(environment.abi) }.filter(String::isNotBlank).joinToString(", ").ifBlank { "未知" })
        extras.forEach { (k, v) -> appendLine("$k：$v") }
    }.trimEnd()
}

/**
 * 当前配置摘要：只有站点名称、类型和域名，不含完整地址和 `ext` 参数（设计稿 S23 实现要点）。
 * 站点名里万一带了网址，也只留主机名。
 */
object ConfigSummary {
    fun build(subscriptionUrl: String?, configUrl: String?, config: TvBoxConfig?, siteKind: (com.github.mytv.box.tvbox.Site) -> String = ::siteType): String = buildString {
        appendLine("myBox 诊断包 · 当前配置摘要（只有名称、类型和域名）")
        if (config == null) {
            append("没有加载配置")
            return@buildString
        }
        val sub = Redactor.hostOf(subscriptionUrl)
        val cfg = Redactor.hostOf(configUrl)
        appendLine("配置域名：" + (cfg ?: "本地"))
        if (sub != null && sub != cfg) appendLine("订阅域名：$sub")
        config.spider?.let { appendLine("爬虫 jar 域名：" + (spiderHost(it) ?: "本地 / 内置")) }
        appendLine()
        appendLine("站点（${config.sites.size} 个）：")
        config.sites.forEachIndexed { i, s ->
            val hosts = listOfNotNull(Redactor.hostOf(s.api), s.jar?.let(::spiderHost)).distinct()
            val tail = if (hosts.isEmpty()) "" else " · " + hosts.joinToString(", ")
            appendLine("${i + 1}. ${clean(s.name)} · ${siteKind(s)}$tail")
        }
        if (config.lives.isNotEmpty()) {
            appendLine()
            appendLine("直播源（${config.lives.size} 个）：")
            config.lives.forEachIndexed { i, l ->
                val host = Redactor.hostOf(l.url) ?: Redactor.hostOf(l.api)
                val kind = when (l.kind) {
                    com.github.mytv.box.tvbox.LiveKind.REMOTE -> "列表"
                    com.github.mytv.box.tvbox.LiveKind.INLINE -> "内联分组"
                    com.github.mytv.box.tvbox.LiveKind.SPIDER -> "爬虫"
                }
                appendLine("${i + 1}. ${clean(l.name.ifBlank { "未命名" })} · $kind" + (host?.let { " · $it" } ?: ""))
            }
        }
        if (config.parses.isNotEmpty()) {
            appendLine()
            appendLine("解析（${config.parses.size} 个）：")
            config.parses.forEachIndexed { i, p ->
                val type = when (p.type) {
                    0 -> "网页"
                    1 -> "JSON"
                    2 -> "JSON 扩展"
                    3 -> "聚合"
                    4 -> "超级解析"
                    else -> "类型 ${p.type}"
                }
                appendLine("${i + 1}. ${clean(p.name)} · $type" + (Redactor.hostOf(p.url)?.let { " · $it" } ?: ""))
            }
        }
    }.trimEnd()

    /** 默认的类型说明（界面层传 [com.github.mytv.box.vod.SiteKind] 的中文名）。 */
    fun siteType(site: com.github.mytv.box.tvbox.Site): String = when (site.type) {
        0 -> "采集 XML"
        1 -> "采集 JSON"
        3 -> "爬虫"
        4 -> "API"
        else -> "类型 ${site.type}"
    }

    /** `./a.jar;md5;xxx` / `https://h/a.jar;md5;x` → 主机名；本地或 assets 返回 null。 */
    private fun spiderHost(spec: String): String? = Redactor.hostOf(spec.substringBefore(";"))

    private fun clean(name: String): String = Redactor.hostsOnly(name.replace(Regex("[\\r\\n]+"), " ").trim()).take(80)
}

/** 各站点测速结果：站点名、成功与否、延迟、时间；出错信息里的网址只留主机名。 */
object SpeedSummary {
    data class Row(val name: String, val ok: Boolean, val latencyMs: Long, val checkedAt: Long, val error: String? = null)

    fun build(rows: List<Row>): String = buildString {
        appendLine("myBox 诊断包 · 各站点测速结果（${rows.size} 个站点）")
        val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.ROOT)
        rows.forEach { r ->
            val name = Redactor.hostsOnly(r.name.replace(Regex("[\\r\\n]+"), " ")).take(80)
            val result = if (r.ok) "${r.latencyMs} ms" else "失败" + (r.error?.takeIf(String::isNotBlank)?.let { "（${Redactor.hostsOnly(it).replace('\n', ' ').take(160)}）" } ?: "")
            appendLine("$name · $result · ${fmt.format(Date(r.checkedAt))}")
        }
    }.trimEnd()
}
