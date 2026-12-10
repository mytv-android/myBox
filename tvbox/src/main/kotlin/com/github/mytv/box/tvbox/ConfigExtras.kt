package com.github.mytv.box.tvbox

import kotlinx.serialization.Serializable

// ---------------------------------------------------------------------------------------------
// 配置里的基础设施字段（规范 §3.1 / §3.6 / §8）：rules、doh、headers、proxy、ijk 与外部引用。
// 都是宽松解析：缺字段回落默认值，单条写坏只丢弃该条。
// ---------------------------------------------------------------------------------------------

/**
 * DoH 服务器（规范 §8.1）：[url] 是 RFC 8484 端点，[ips] **只**用来解析 DoH 服务器自身的域名（bootstrap）。
 * [url] 为空表示「系统 DNS」。
 */
@Serializable
data class Doh(
    val name: String = "",
    val url: String = "",
    val ips: List<String> = emptyList(),
) {
    val isSystem: Boolean get() = url.isBlank()
}

/**
 * 按域名附加的请求头（FongMi `Header`：`[{"host":"…","header":{…}}]`）。
 * [host] 用「包含或正则」匹配请求的主机名；空或 `*` 匹配所有主机。
 */
@Serializable
data class HostHeader(
    val host: String = "",
    val header: Map<String, String> = emptyMap(),
)

/**
 * 按域名走的代理（FongMi `Proxy`：`[{"name","hosts":[…],"urls":["http://u:p@ip:port","socks5://…"]}]`）。
 * 不含通配符的规则优先匹配。
 */
@Serializable
data class ProxyRule(
    val name: String = "",
    val hosts: List<String> = emptyList(),
    val urls: List<String> = emptyList(),
)

/** IJK 选项：[category] 1 format / 2 codec / 4 player（IjkMediaPlayer 的 OPT_CATEGORY_*）。 */
@Serializable
data class IjkOption(
    val category: Int = 4,
    val name: String = "",
    val value: String = "",
)

/** IJK 解码器分组（规范 §3.6 `ijk`）。myBox 不带 IJK，只解析保留，供设置页展示或外部播放器使用。 */
@Serializable
data class IjkGroup(
    val group: String = "",
    val options: List<IjkOption> = emptyList(),
)

/**
 * 嗅探/点击规则（规范 §3.6 / §8.5），两代结构用同一个模型承载，字段与 JSON 同名：
 *
 * - **旧结构**（M3 `VideoParseRuler`）：`{"host","rule":[…],"filter":[…]}` —— [host] 非空即为旧结构。
 *   [rule] 是白名单（同组正则**全部**命中才算视频），看起来像 JS 的条目（`document.`、`.click()` 等）当点击脚本；
 *   [filter] 是黑名单（同组全部命中即丢弃）；host 先精确匹配页面主机，找不到再用 `*`。
 * - **新结构**（FongMi `Rule`）：`{"name","hosts":[…],"regex":[…],"exclude":[…],"script":[…],"click":[…]}` ——
 *   第一个 host 命中的规则生效；[exclude] 命中 → 不是视频，[regex] 命中 → 是视频（包含或正则）。
 *   [regex] 里的 m3u8 广告正则（含 `#EXT-X-DISCONTINUITY` 等标签或纯数字，M3 `M3u8.isAd`）不参与地址匹配，
 *   通过 [com.github.mytv.box.tvbox.sniff.Sniffer.adRegex] 交给播放器做 m3u8 去广告。
 */
@Serializable
data class SniffRule(
    val name: String = "",
    val host: String = "",
    val hosts: List<String> = emptyList(),
    val rule: List<String> = emptyList(),
    val filter: List<String> = emptyList(),
    val regex: List<String> = emptyList(),
    val exclude: List<String> = emptyList(),
    val script: List<String> = emptyList(),
    val click: List<String> = emptyList(),
) {
    val isLegacy: Boolean get() = host.isNotBlank()
}

/** 待拉取的外部 JSON：[key] ∈ rules / headers / proxy / doh，[url] 已按配置地址解析。 */
@Serializable
data class ConfigInclude(val key: String, val url: String)

/** 请求头小工具：名称规范化与大小写不敏感的覆盖。 */
internal object Headers {
    private val CANONICAL = mapOf(
        "user-agent" to "User-Agent",
        "referer" to "Referer",
        "referrer" to "Referer",
        "origin" to "Origin",
        "cookie" to "Cookie",
        "authorization" to "Authorization",
        "content-type" to "Content-Type",
        "accept" to "Accept",
        "range" to "Range",
    )

    /** 常见头名规范成标准大小写（`user-agent` → `User-Agent`，`referrer` → `Referer`），其它原样。 */
    fun canonicalName(name: String): String = CANONICAL[name.trim().lowercase()] ?: name.trim()

    /** 复制并规范化头名；同名（忽略大小写）后者覆盖前者。 */
    fun canonical(headers: Map<String, String>): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        for ((k, v) in headers) if (k.isNotBlank()) out.putHeader(canonicalName(k), v)
        return out
    }
}

/** 大小写不敏感地覆盖一个请求头（先删掉同名的旧值）。 */
internal fun MutableMap<String, String>.putHeader(name: String, value: String) {
    val canonical = Headers.canonicalName(name)
    keys.filter { it.equals(canonical, ignoreCase = true) }.forEach { remove(it) }
    this[canonical] = value
}

/** FongMi `Util.containOrMatch`：包含，或整串匹配正则（非法正则当不匹配）。 */
internal fun containOrMatch(text: String, pattern: String): Boolean {
    if (pattern.isEmpty()) return false
    if (text.contains(pattern)) return true
    return try {
        Regex(pattern).matches(text)
    } catch (_: IllegalArgumentException) {
        false
    }
}
