package com.github.mytv.box.tvbox.sniff

import com.github.mytv.box.tvbox.SniffRule
import com.github.mytv.box.tvbox.TvBoxConfig
import com.github.mytv.box.tvbox.containOrMatch
import com.github.mytv.box.tvbox.net.AdBlocker
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * WebView 嗅探的判定逻辑（规范 §5.7 / §3.6 / §8.5），纯函数，app 的 WebView 在拦截每个子请求时调用。
 *
 * [isMedia] 的判定顺序：
 * 1. `ads` 广告域名（[AdBlocker.isAd]）→ 否；
 * 2. 旧结构 `filter` 黑名单（页面主机**精确**命中，组内条目全部命中）→ 否；旧结构的条目按「包含或正则查找」匹配
 *    （M3 只做正则查找，但规则作者常把 `?` 当普通字符写，如 `m3u8?pt=m3u8`）；
 * 3. 新结构规则（第一个 `hosts` 命中「页面主机,页面 `url=` 参数的主机」的规则，包含或正则）：
 *    `exclude` 命中（包含或正则查找）→ 否；`regex` 命中 → 是（m3u8 去广告正则不参与，见 [adRegex]）；
 * 4. 通用排除：地址含 `url=http`、`v=http`，或路径含 `.html` → 否；
 * 5. 通用后缀正则（FongMi `Sniffer.SNIFFER` + M3 `snifferMatch` 的通用部分；不含 `.ts`，避免把 HLS 切片当成片源）→ 是；
 * 6. 旧结构 `rule` 白名单（页面主机精确命中，找不到用 `*`；组内正则**全部**命中）→ 是；
 * 7. 可选的响应头：`Content-Type` 是音视频 / HLS / DASH → 是（原版不看 Content-Type，这是补充信号，只在 URL 判不出时用）。
 *
 * 规范要求「只取第一个命中的地址，总超时 20 秒」，计时与停止由 app 负责（[TIMEOUT_MILLIS]）。
 */
class Sniffer(
    rules: List<SniffRule> = emptyList(),
    private val adBlocker: AdBlocker? = null,
) {

    private class LegacyGroup(val host: String, val regex: List<String>)

    private val modern: List<SniffRule> = rules.filterNot { it.isLegacy }
    private val legacyRules = ArrayList<LegacyGroup>()
    private val legacyFilters = ArrayList<LegacyGroup>()
    private val legacyScripts = LinkedHashMap<String, MutableList<String>>()
    private val patterns = ConcurrentHashMap<String, Regex>()

    init {
        for (rule in rules.filter { it.isLegacy }) {
            val host = rule.host.trim()
            val (scripts, regex) = rule.rule.partition(::looksLikeScript)
            if (regex.isNotEmpty()) legacyRules += LegacyGroup(host, regex)
            if (rule.filter.isNotEmpty()) legacyFilters += LegacyGroup(host, rule.filter)
            val allScripts = scripts + rule.script + rule.click
            if (allScripts.isNotEmpty()) legacyScripts.getOrPut(host) { ArrayList() } += allScripts
        }
    }

    /**
     * [url] 是否是可以直接播放的媒体地址。
     * @param pageUrl 当前嗅探的页面（决定用哪条规则）；为 null 时用 [url] 自身选规则
     * @param headers 响应头（可选，见类说明第 7 步）
     */
    fun isMedia(url: String, pageUrl: String? = null, headers: Map<String, String>? = null): Boolean {
        val target = url.trim()
        if (target.isEmpty()) return false
        if (adBlocker?.isAd(target) == true) return false
        val page = pageUrl?.takeIf(String::isNotBlank) ?: target
        if (isFiltered(target, page)) return false

        rule(page)?.let { rule ->
            for (exclude in rule.exclude) if (containsOrFind(target, exclude)) return false
            for (regex in rule.regex) if (!isM3u8AdRegex(regex) && containsOrFind(target, regex)) return true
        }

        if (isGenericExcluded(target)) return false
        if (GENERIC.containsMatchIn(target) || M3_GENERIC.containsMatchIn(target)) return true
        if (matchesLegacyRules(target, page)) return true
        return headers != null && isMediaContentType(headers)
    }

    /** 页面命中的新结构规则（FongMi `Sniffer.getRule`）；没有返回 null。 */
    fun rule(pageUrl: String): SniffRule? {
        if (modern.isEmpty()) return null
        val hosts = hostKey(pageUrl) ?: return null
        return modern.firstOrNull { rule -> rule.hosts.any { containOrMatch(hosts, it.trim()) } }
    }

    /** 页面加载完成后依次执行的脚本（新结构 `script`）。 */
    fun pageScripts(pageUrl: String): List<String> = rule(pageUrl)?.script.orEmpty()

    /**
     * 页面要执行的点击脚本（规范 §5.7）：
     * 1. 站点 `click`（`页面URL片段;JS代码`）：页面地址**包含**片段才执行，JS 原样执行、不补 `.click()`；
     *    没有 `;` 时整段当 JS、对所有页面执行；
     * 2. 否则新结构规则的 `click`；
     * 3. 再否则旧结构 `rules[].rule` 里该主机的脚本（M3 `VideoParseRuler.getHostScript`：页面地址包含 host 的第一条）。
     */
    fun clickScripts(pageUrl: String, siteClick: String? = null): List<String> {
        siteClick?.trim()?.takeIf(String::isNotEmpty)?.let { click ->
            val index = click.indexOf(';')
            if (index < 0) return listOf(click)
            val fragment = click.substring(0, index).trim()
            val script = click.substring(index + 1).trim()
            if (script.isNotEmpty() && (fragment.isEmpty() || pageUrl.contains(fragment))) return listOf(script)
        }
        rule(pageUrl)?.click?.takeIf { it.isNotEmpty() }?.let { return it }
        for ((host, scripts) in legacyScripts) {
            if (host.isNotEmpty() && host != "*" && pageUrl.contains(host) && scripts.isNotEmpty()) return listOf(scripts.first())
        }
        return legacyScripts["*"]?.take(1).orEmpty()
    }

    /**
     * [url]（m3u8 地址）对应主机的 m3u8 去广告正则（M3 `VideoParseRuler.getHostsRegex` / `M3u8.isAd`）：
     * 规则 `regex` 里含 `#EXT-X-DISCONTINUITY`、`#EXTINF` 等标签或是纯数字（广告切片时长）的条目。
     */
    fun adRegex(url: String): List<String> {
        val out = ArrayList<String>()
        for (rule in modern) {
            if (rule.hosts.any { it.isNotBlank() && url.contains(it.trim()) }) out += rule.regex.filter(::isM3u8AdRegex)
        }
        return out.distinct()
    }

    /** WebView 子请求是否是广告（返回空响应用）。 */
    fun isAd(url: String): Boolean = adBlocker?.isAd(url) == true

    // ------------------------------------------------------------------------------------------

    private fun isFiltered(url: String, pageUrl: String): Boolean {
        if (legacyFilters.isEmpty()) return false
        val host = pageUrl.toHttpUrlOrNull()?.host ?: return false
        return legacyFilters.any { group -> group.host == host && group.regex.all { containsOrFind(url, it) } }
    }

    private fun matchesLegacyRules(url: String, pageUrl: String): Boolean {
        if (legacyRules.isEmpty()) return false
        val host = pageUrl.toHttpUrlOrNull()?.host
        val groups = legacyRules.filter { it.host == host }.ifEmpty { legacyRules.filter { it.host == "*" } }
        return groups.any { group -> group.regex.isNotEmpty() && group.regex.all { containsOrFind(url, it) } }
    }

    private fun hostKey(url: String): String? {
        val parsed = url.toHttpUrlOrNull() ?: return null
        val inner = parsed.queryParameter("url")?.toHttpUrlOrNull()?.host.orEmpty()
        return parsed.host + "," + inner
    }

    private fun containsOrFind(text: String, pattern: String): Boolean =
        pattern.isNotEmpty() && (text.contains(pattern) || find(text, pattern))

    private fun find(text: String, pattern: String): Boolean {
        val regex = patterns[pattern] ?: try {
            Regex(pattern).also { patterns[pattern] = it }
        } catch (_: IllegalArgumentException) {
            return text.contains(pattern)
        }
        return regex.containsMatchIn(text)
    }

    companion object {
        /** 规范 §5.7：单次嗅探总超时。 */
        const val TIMEOUT_MILLIS = 20_000L

        /** 不带任何规则的默认嗅探器（只用通用后缀规则与内置广告表）。 */
        val DEFAULT: Sniffer = Sniffer(emptyList(), AdBlocker.from(emptyList()))

        /** 由配置构造：`rules` + `ads`（为空时内置默认表）。 */
        fun from(config: TvBoxConfig?): Sniffer = Sniffer(config?.rules.orEmpty(), AdBlocker.from(config))

        /** FongMi `Sniffer.SNIFFER`。 */
        private val GENERIC = Regex(
            "https?://[^\\s]{12,}\\.(?:m3u8|mp4|mkv|flv|mp3|m4a|aac|mpd)|https?://.*?video/tos[^\\s]*|rtmp:[^\\s]+",
        )

        /** M3 `DefaultConfig.snifferMatch` 中与站点无关的部分。 */
        private val M3_GENERIC = Regex(
            "http((?!http).){20,}?/m3u8\\?pt=m3u8.*|" +
                "http((?!http).)*?default\\.ixigua\\.com/.*|" +
                "http((?!http).)*?dycdn-tos\\.pstatp[^?]*|" +
                "http.*?/playlist/m3u8/\\?vid=.*|" +
                "http.*?\\.php\\?type=m3u8&.*|" +
                "http((?!http).)*?netease\\.com/file/.*",
        )

        private val SCRIPT_HINTS = listOf("document.", "window.", ".click(", "querySelector", "javascript:", "\$(", "getElementBy")

        private val M3U8_AD_TAGS = listOf(
            "#EXT-X-DISCONTINUITY", "#EXTINF", "#EXT-X-ENDLIST", "#EXT-X-KEY", "#EXT-X-CUE-OUT", "#EXT-X-CUE-IN", "#EXT-X-DATERANGE",
        )

        private val MEDIA_TYPES = listOf(
            "video/", "audio/", "application/vnd.apple.mpegurl", "application/x-mpegurl", "audio/mpegurl", "application/dash+xml",
        )

        /** 旧结构 `rule` 里的条目是不是 JS（而不是嗅探正则）。 */
        fun looksLikeScript(text: String): Boolean = SCRIPT_HINTS.any { text.contains(it) }

        /** M3 `M3u8.isAd`：含 m3u8 标签或是纯数字（广告切片时长）。 */
        fun isM3u8AdRegex(regex: String): Boolean =
            M3U8_AD_TAGS.any { regex.contains(it) } || regex.trim().toDoubleOrNull() != null

        /** 通用排除（FongMi）：`url=http`、`v=http`、路径含 `.html`。 */
        fun isGenericExcluded(url: String): Boolean {
            if (url.contains("url=http") || url.contains("v=http")) return true
            val path = url.substringBefore('?').substringBefore('#')
            return path.contains(".html")
        }

        fun isMediaContentType(headers: Map<String, String>): Boolean {
            val type = headers.entries.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }?.value?.lowercase() ?: return false
            return MEDIA_TYPES.any { type.startsWith(it) || type.contains(it) }
        }
    }
}
