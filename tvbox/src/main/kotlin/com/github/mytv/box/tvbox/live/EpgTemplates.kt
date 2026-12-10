package com.github.mytv.box.tvbox.live

import java.net.URLEncoder
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * EPG / 台标模板（规范 §6.5；语义参考 TVBoxOS-M3 `EpgService.address`（AGPL-3.0）与 FongMi `Channel.live` / `LiveApi.fetchEpgDay`（GPL-3.0））。
 *
 * | 变量 | 取值 |
 * | --- | --- |
 * | `{name}` | `tvgName` 优先，空则频道名（[LiveChannel.displayTvgName]） |
 * | `{id}` / `{epg}` | `tvgId` 优先，空则频道名（[LiveChannel.epgKey]） |
 * | `{date}` | `yyyy-MM-dd` |
 * | `{logo}` | 频道自己的台标值 |
 *
 * 所有取值都做 `URLEncoder(UTF-8)` 并把 `+` 换成 `%20`。
 */
object EpgTemplates {
    private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)

    /** 是否是模板（含 `{`）。 */
    fun isTemplate(url: String): Boolean = url.contains('{')

    /**
     * 是否是 XMLTV 整包地址：路径以 `.xml`、`.xml.gz` 或 `.gz` 结尾（忽略查询串与片段，大小写不敏感）。
     * 这种地址批量下载一次，按频道名匹配（规范 §6.5「两种 EPG 数据源」第 2 种）。
     */
    fun isXmlTv(url: String): Boolean {
        val path = url.trim().substringBefore('#').substringBefore('?').lowercase(Locale.ROOT)
        return path.endsWith(".xml") || path.endsWith(".gz")
    }

    /**
     * 每频道 EPG 请求地址：替换 `{name}` / `{id}` / `{epg}` / `{date}` / `{logo}`。
     *
     * 兜底（规范 §6.5）：模板不含 `{`、不是 `.xml`/`.gz`、是 http(s)、且不含 `ch=` / `date=` 时，
     * 自动追加 `?ch=<name>&date=<date>`（地址已有 `?` 时用 `&` 连接；片段 `#…` 保持在最后）。
     */
    fun epgUrl(template: String, channel: LiveChannel, date: LocalDate): String {
        val t = template.trim()
        val day = date.format(DATE)
        if (isTemplate(t)) {
            return t.replace("{name}", encode(channel.displayTvgName))
                .replace("{id}", encode(channel.epgKey))
                .replace("{epg}", encode(channel.epgKey))
                .replace("{date}", encode(day))
                .replace("{logo}", encode(channel.logo.orEmpty()))
        }
        if (isXmlTv(t) || !isHttp(t) || t.contains("ch=") || t.contains("date=")) return t
        val fragmentAt = t.indexOf('#')
        val base = if (fragmentAt >= 0) t.substring(0, fragmentAt) else t
        val fragment = if (fragmentAt >= 0) t.substring(fragmentAt) else ""
        val separator = when {
            base.endsWith('?') || base.endsWith('&') -> ""
            base.contains('?') -> "&"
            else -> "?"
        }
        return base + separator + "ch=" + encode(channel.displayTvgName) + "&date=" + encode(day) + fragment
    }

    /**
     * 台标地址：替换 `{id}` / `{name}` / `{logo}`（`{logo}` 是频道自己的台标值，没有为空），取值同样 URL 编码。
     * 是否套用由调用方判断（规范 §6.5：源级 `logo` 含 `{` 且频道台标不是 http 时）；模板不含 `{` 时原样返回。
     */
    fun logoUrl(template: String, channel: LiveChannel): String {
        val t = template.trim()
        if (!isTemplate(t)) return t
        return t.replace("{id}", encode(channel.epgKey))
            .replace("{name}", encode(channel.displayTvgName))
            .replace("{logo}", encode(channel.logo.orEmpty()))
    }

    internal fun isHttp(url: String): Boolean =
        url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
