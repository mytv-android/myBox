package com.github.mytv.box.library.net

import java.io.IOException
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

/**
 * 局域网地址不走系统 HTTP 代理。手机 / 电视设了 Wi-Fi 代理（或者 Clash 一类的 HTTP 代理）时，代理服务器
 * 到不了家里的 NAS、Emby，请求只会拿到 502。
 *
 * 直连：回环、私有网段（10/8、172.16/12、192.168/16）、链路本地（169.254/16）、CGNAT（100.64/10，Tailscale 等
 * 组网常用）、IPv6 回环 / 链路本地 / ULA，以及不带点的主机名和 `.local`、`.lan`、`.home.arpa`。
 * 其余地址照旧交给系统的代理设置（TMDB、公网 Emby 该走代理还走代理）。不做 DNS 解析，不会阻塞。
 */
class LanProxySelector(private val fallback: () -> ProxySelector? = ProxySelector::getDefault) : ProxySelector() {

    override fun select(uri: URI): List<Proxy> {
        val host = uri.host ?: return DIRECT
        if (isLanHost(host)) return DIRECT
        return fallback()?.takeIf { it !== this }?.select(uri)?.takeIf { it.isNotEmpty() } ?: DIRECT
    }

    override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
        fallback()?.takeIf { it !== this }?.connectFailed(uri, sa, ioe)
    }

    companion object {
        private val DIRECT = listOf(Proxy.NO_PROXY)
        private val LAN_SUFFIXES = listOf(".local", ".lan", ".home.arpa", ".localdomain")

        fun isLanHost(rawHost: String): Boolean {
            val host = rawHost.trim().removePrefix("[").removeSuffix("]").lowercase()
            if (host.isEmpty()) return false
            if (':' in host) return isLanIpv6(host)
            ipv4(host)?.let { return isLanIpv4(it) }
            if ('.' !in host) return true // nas、localhost、DESKTOP-xxx
            return LAN_SUFFIXES.any { host.endsWith(it) }
        }

        /**
         * 系统代理会不会拦这个局域网地址。会的话，播放器（用的是应用共用的 OkHttp，跟随系统代理）就打不开，
         * 要改走本地转发（127.0.0.1，由 [LanProxySelector] 直连源地址）。
         */
        fun isProxiedLan(url: String, system: ProxySelector? = ProxySelector.getDefault()): Boolean {
            val uri = runCatching { URI(url) }.getOrNull() ?: return false
            val host = uri.host ?: return false
            if (!isLanHost(host) || isLoopback(host)) return false
            val proxies = runCatching { system?.select(uri) }.getOrNull().orEmpty()
            return proxies.any { it.type() != Proxy.Type.DIRECT }
        }

        private fun isLoopback(host: String): Boolean {
            val h = host.removePrefix("[").removeSuffix("]").lowercase()
            return h == "localhost" || h == "::1" || ipv4(h)?.get(0) == 127
        }

        private fun ipv4(host: String): IntArray? {
            val parts = host.split('.')
            if (parts.size != 4) return null
            val out = IntArray(4)
            for (i in 0..3) {
                val p = parts[i]
                if (p.isEmpty() || p.length > 3 || !p.all(Char::isDigit)) return null
                out[i] = p.toInt().takeIf { it <= 255 } ?: return null
            }
            return out
        }

        private fun isLanIpv4(a: IntArray): Boolean = when {
            a[0] == 127 || a[0] == 10 -> true
            a[0] == 172 && a[1] in 16..31 -> true
            a[0] == 192 && a[1] == 168 -> true
            a[0] == 169 && a[1] == 254 -> true
            a[0] == 100 && a[1] in 64..127 -> true
            else -> false
        }

        private fun isLanIpv6(host: String): Boolean {
            val h = host.substringBefore('%')
            if (h == "::1") return true
            val first = h.substringBefore(':').ifEmpty { return false }.padStart(4, '0')
            val word = first.toIntOrNull(16) ?: return false
            return (word and 0xffc0) == 0xfe80 || (word and 0xfe00) == 0xfc00
        }
    }
}
