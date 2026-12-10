package com.github.mytv.box.tvbox.net

import com.github.mytv.box.tvbox.Doh
import com.github.mytv.box.tvbox.TvBoxConfig
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress

/**
 * 网络层开关。
 *
 * - [doh]：用户选中的 DoH（来自 [TvBoxNetwork.dohCandidates]）；null 或 [Doh.isSystem] = 系统 DNS。
 *   规范 §8.1 指出原版其实只用「用户设置」的 DoH、配置里的 `doh` 只进候选列表 —— 这里同样由调用方决定用哪个；
 * - [useHosts]：启用配置的 `hosts` 覆盖表；
 * - [blockAds]：网络层拦截 `ads` 域名（[AdBlockInterceptor]）；
 * - [useHostHeaders]：按域名附加 `headers`；
 * - [useProxy]：按域名走 `proxy`。
 */
data class NetworkOptions(
    val doh: Doh? = null,
    val useHosts: Boolean = true,
    val blockAds: Boolean = true,
    val useHostHeaders: Boolean = true,
    val useProxy: Boolean = true,
)

/**
 * TVBox 配置驱动的 OkHttpClient 工厂（规范 §8.1 / §8.3 / §8.4 / §8.6）。
 *
 * ```kotlin
 * val client = TvBoxNetwork.client(baseClient, config, NetworkOptions(doh = selectedDoh))
 * ```
 * 返回的 client 与 [base] 共享连接池和调度器（`newBuilder()`），可以随配置切换反复构建。
 */
object TvBoxNetwork {

    /** 「系统 DNS」占位项（url 为空）。 */
    val SYSTEM_DOH = Doh(name = "System")

    /** 内置 DoH 候选（规范 §3.6：腾讯 / 阿里 / 360），附带各自的 bootstrap IP。 */
    val BUILTIN_DOH: List<Doh> = listOf(
        Doh("Tencent", "https://doh.pub/dns-query", listOf("1.12.12.12", "120.53.53.53")),
        Doh("Alibaba", "https://dns.alidns.com/dns-query", listOf("223.5.5.5", "223.6.6.6")),
        Doh("360", "https://doh.360.cn/dns-query", listOf("101.226.4.6", "218.30.118.6")),
    )

    /** 设置页的 DoH 候选：系统 + 内置 + 配置里的 `doh`（按 url 去重，先出现的保留）。 */
    fun dohCandidates(config: TvBoxConfig?): List<Doh> {
        val seen = HashSet<String>()
        return (listOf(SYSTEM_DOH) + BUILTIN_DOH + config?.doh.orEmpty())
            .filter { seen.add(it.url.trim().lowercase()) }
    }

    /**
     * 构造 DoH 解析器；[doh] 为空、是系统项或地址无效时返回 null。
     * [bootstrap] 用来访问 DoH 服务器本身，必须使用系统 DNS（这里会强制设置），否则会递归解析。
     */
    fun dohDns(doh: Doh?, bootstrap: OkHttpClient): Dns? {
        if (doh == null || doh.isSystem) return null
        val url = doh.url.trim().toHttpUrlOrNull() ?: return null
        val ips: List<InetAddress> = doh.ips.mapNotNull { IpLiteral.parse(it) }
        return DnsOverHttps.Builder()
            .client(bootstrap.newBuilder().dns(Dns.SYSTEM).build())
            .url(url)
            .includeIPv6(true)
            .apply { if (ips.isNotEmpty()) bootstrapDnsHosts(ips) }
            .build()
    }

    /** DNS 链：`hosts` 覆盖表 → DoH（或系统 DNS）。 */
    fun dns(config: TvBoxConfig?, options: NetworkOptions, bootstrap: OkHttpClient): Dns {
        val upstream = dohDns(options.doh, bootstrap) ?: Dns.SYSTEM
        val hosts = if (options.useHosts) config?.hosts.orEmpty() else emptyList()
        return if (hosts.isEmpty()) upstream else HostsDns(hosts, upstream)
    }

    /** 配置的广告拦截器（`ads` 为空时用内置默认表）。WebView 与播放器侧用 [AdBlocker.isAd]。 */
    fun adBlocker(config: TvBoxConfig?): AdBlocker = AdBlocker.from(config)

    /**
     * 在 [base] 的基础上装配：DNS（hosts + DoH）、按域名代理、按域名请求头、广告拦截。
     * 拦截器加在 [base] 已有拦截器之后（应用层拦截器），对所有请求生效。
     */
    fun client(base: OkHttpClient, config: TvBoxConfig?, options: NetworkOptions = NetworkOptions()): OkHttpClient {
        val builder = base.newBuilder()
        builder.dns(dns(config, options, base))
        if (options.useProxy && !config?.proxy.isNullOrEmpty()) {
            val selector = ProxyRuleSelector(config!!.proxy)
            if (!selector.isEmpty) {
                builder.proxySelector(selector)
                builder.proxyAuthenticator(selector.authenticator)
            }
        }
        if (options.useHostHeaders && !config?.headers.isNullOrEmpty()) {
            builder.addInterceptor(HostHeaderInterceptor(config!!.headers, cookieClient = base))
        }
        if (options.blockAds) builder.addInterceptor(AdBlockInterceptor(adBlocker(config)))
        return builder.build()
    }
}
