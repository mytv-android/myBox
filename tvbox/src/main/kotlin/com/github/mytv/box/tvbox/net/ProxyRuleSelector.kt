package com.github.mytv.box.tvbox.net

import com.github.mytv.box.tvbox.ProxyRule
import com.github.mytv.box.tvbox.containOrMatch
import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

/**
 * 按主机选代理（FongMi `OkProxySelector` + `Proxy`）：
 * - 规则的 `hosts` 用「包含或正则」匹配请求主机；**不含通配符 `*` 的规则优先**（FongMi 按 wildcard 排序）；
 *   `*` 单独出现表示所有主机；
 * - `urls` 支持 `http://[user:pass@]host:port` 与 `socks[5]://host:port`，其它协议忽略；
 * - 没有命中或命中的规则没有可用代理 → [fallback]（默认系统代理）；本机地址永不走代理。
 *
 * HTTP 代理的账号密码由 [authenticator] 以 `Proxy-Authorization: Basic` 提供；SOCKS 账号密码需要
 * `java.net.Authenticator`（全局状态），这里不处理。
 */
class ProxyRuleSelector(
    rules: List<ProxyRule>,
    private val fallback: ProxySelector? = ProxySelector.getDefault(),
) : ProxySelector() {

    private class Compiled(val rule: ProxyRule, val wildcard: Boolean, val proxies: List<Proxy>, val credentials: Map<String, String>)

    private val compiled: List<Compiled> = rules.map(::compile).sortedBy { it.wildcard }

    val isEmpty: Boolean get() = compiled.none { it.proxies.isNotEmpty() }

    /** 命中 [host] 的规则（测试与界面展示用）。 */
    fun find(host: String?): ProxyRule? = findCompiled(host)?.rule

    override fun select(uri: URI?): List<Proxy> {
        val item = findCompiled(uri?.host)
        if (item != null && item.proxies.isNotEmpty()) return item.proxies
        return fallback?.select(uri) ?: listOf(Proxy.NO_PROXY)
    }

    override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
        fallback?.connectFailed(uri, sa, ioe)
    }

    /** HTTP 代理认证：按代理地址找到规则里的 `user:pass`。 */
    val authenticator: Authenticator = object : Authenticator {
        override fun authenticate(route: Route?, response: Response): Request? {
            if (response.request.header("Proxy-Authorization") != null) return null
            val address = route?.proxy?.address() as? InetSocketAddress ?: return null
            val key = address.hostString + ":" + address.port
            val credential = compiled.firstNotNullOfOrNull { it.credentials[key] } ?: return null
            return response.request.newBuilder().header("Proxy-Authorization", credential).build()
        }
    }

    private fun findCompiled(host: String?): Compiled? {
        if (host.isNullOrEmpty() || host == "127.0.0.1" || host == "localhost") return null
        return compiled.firstOrNull { item ->
            item.rule.hosts.any { pattern ->
                val p = pattern.trim()
                p == "*" || containOrMatch(host, p) || (p.contains('*') && globMatches(host, p))
            }
        }
    }

    private fun compile(rule: ProxyRule): Compiled {
        val proxies = ArrayList<Proxy>()
        val credentials = HashMap<String, String>()
        for (raw in rule.urls) {
            val uri = try {
                URI(raw.trim())
            } catch (_: Exception) {
                continue
            }
            val scheme = uri.scheme?.lowercase() ?: continue
            val host = uri.host ?: continue
            if (uri.port <= 0) continue
            val type = when {
                scheme.startsWith("http") -> Proxy.Type.HTTP
                scheme.startsWith("socks") -> Proxy.Type.SOCKS
                else -> continue
            }
            proxies += Proxy(type, InetSocketAddress.createUnresolved(host, uri.port))
            val userInfo = uri.rawUserInfo
            if (type == Proxy.Type.HTTP && !userInfo.isNullOrEmpty()) {
                val user = decode(userInfo.substringBefore(':'))
                val pass = decode(userInfo.substringAfter(':', ""))
                credentials["$host:${uri.port}"] = Credentials.basic(user, pass)
            }
        }
        return Compiled(rule, rule.hosts.any { it.contains('*') }, proxies, credentials)
    }

    private fun decode(text: String): String = try {
        java.net.URLDecoder.decode(text, "UTF-8")
    } catch (_: Exception) {
        text
    }

    private fun globMatches(host: String, glob: String): Boolean {
        val regex = glob.split('*').joinToString(".*") { Regex.escape(it) }
        return Regex(regex, RegexOption.IGNORE_CASE).matches(host) ||
            (glob.startsWith("*.") && host.equals(glob.substring(2), ignoreCase = true))
    }
}
