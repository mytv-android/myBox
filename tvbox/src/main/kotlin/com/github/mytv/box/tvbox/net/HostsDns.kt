package com.github.mytv.box.tvbox.net

import okhttp3.Dns
import java.net.InetAddress
import java.net.UnknownHostException

/**
 * `hosts` DNS 覆盖表（规范 §8.3，FongMi `OkDns`）：每项 `域名=IP` 或 `域名=目标域名`，在 DNS 解析前替换主机名。
 *
 * 查找顺序：
 * 1. 精确命中（忽略大小写）；
 * 2. 按配置顺序逐条：**包含**（`baidu.com` 命中 `hm.baidu.com`）→ **通配符**（`*.example.com` 命中任意子域与
 *    `example.com` 本身，`*` 可出现在任意位置）→ **正则整串匹配**（非法正则当不匹配）；
 * 3. 都不中 → 原主机名。
 *
 * 目标是 IP 字面量时直接返回（不发 DNS 查询），否则把目标域名交给 [delegate]（系统 DNS 或 DoH）解析。
 */
class HostsDns(hosts: List<String>, private val delegate: Dns = Dns.SYSTEM) : Dns {

    private val exact = LinkedHashMap<String, String>()
    private val rules = ArrayList<Pair<String, String>>()
    private val globs = HashMap<String, Regex>()

    init {
        for (line in hosts) {
            val index = line.indexOf('=')
            if (index <= 0) continue
            val from = line.substring(0, index).trim()
            val to = line.substring(index + 1).trim()
            if (from.isEmpty() || to.isEmpty()) continue
            exact[from.lowercase()] = to
            rules += from to to
            if (from.contains('*')) globs[from] = globToRegex(from)
        }
    }

    /** 覆盖表为空。 */
    val isEmpty: Boolean get() = exact.isEmpty()

    /** [hostname] 替换后的目标（IP 或域名）；没有命中时原样返回。WebView 侧也可以用它做同样的替换。 */
    fun target(hostname: String): String {
        val host = hostname.trim().trimEnd('.')
        exact[host.lowercase()]?.let { return it }
        for ((pattern, to) in rules) {
            if (host.contains(pattern, ignoreCase = true)) return to
            val glob = globs[pattern]
            if (glob != null) {
                if (glob.matches(host)) return to
                continue
            }
            val matched = try {
                Regex(pattern, RegexOption.IGNORE_CASE).matches(host)
            } catch (_: IllegalArgumentException) {
                false
            }
            if (matched) return to
        }
        return hostname
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val target = target(hostname)
        IpLiteral.parse(target)?.let { return listOf(InetAddress.getByAddress(hostname, it.address)) }
        val addresses = delegate.lookup(target)
        if (addresses.isEmpty()) throw UnknownHostException("$hostname → $target")
        return addresses
    }

    private fun globToRegex(glob: String): Regex {
        val body = glob.split('*').joinToString(".*") { Regex.escape(it) }
        // `*.example.com` 同时匹配裸域 `example.com`
        val bare = if (glob.startsWith("*.")) "|" + Regex.escape(glob.substring(2)) else ""
        return Regex("(?:$body$bare)", RegexOption.IGNORE_CASE)
    }
}

/** IP 字面量识别：只认 IPv4 点分十进制与 IPv6（含 `[...]`），不会触发 DNS 查询。 */
internal object IpLiteral {
    private val IPV4 = Regex("^(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}$")
    private val IPV6 = Regex("^[0-9A-Fa-f:.]+(%[\\w.]+)?$")

    fun parse(text: String): InetAddress? {
        val value = text.trim().removePrefix("[").removeSuffix("]")
        val literal = IPV4.matches(value) || (value.contains(':') && IPV6.matches(value))
        if (!literal) return null
        return try {
            InetAddress.getByName(value)
        } catch (_: Exception) {
            null
        }
    }
}
