package com.github.mytv.box.data

import com.github.mytv.box.diag.AppLog
import com.github.mytv.box.tvbox.Doh
import com.github.mytv.box.tvbox.ProxyRule
import com.github.mytv.box.tvbox.TvBoxConfig
import com.github.mytv.box.tvbox.net.HostsDns
import com.github.mytv.box.tvbox.net.NetworkOptions
import com.github.mytv.box.tvbox.net.ProxyRuleSelector
import com.github.mytv.box.tvbox.net.TvBoxNetwork
import okhttp3.Authenticator
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

/**
 * 应用级网络开关（设计稿 S18「网络」，规范 §8.1 / §8.3）：DoH、配置的 hosts、代理、默认 User-Agent。
 * 基础 OkHttp 客户端在 [com.github.mytv.box.AppContainer] 里只建一次，这里提供「可替换的」DNS、代理选择器、代理认证和
 * UA 拦截器挂上去，设置或配置一变就换掉里面的实现：改完立即生效，不用重建客户端，连接池和缓存都保留。
 * 播放用的客户端（[MediaHttp]）也按 [options] 走同一套 DoH / hosts / 代理。
 */
class AppNetwork {
    @Volatile private var currentDns: Dns = Dns.SYSTEM
    @Volatile private var currentHosts: HostsDns? = null
    @Volatile private var currentProxy: ProxySelector? = null
    @Volatile private var currentAuth: Authenticator? = null
    @Volatile private var userAgent: String = ""

    /** 当前生效的选项（[MediaHttp] 构建播放客户端时用；值变了会重建它）。 */
    @Volatile var options: NetworkOptions = NetworkOptions()
        private set

    /** 只用系统 DNS 的客户端：访问 DoH 服务器本身（否则会递归解析）。 */
    private val bootstrap = OkHttpClient.Builder().build()

    val dns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> = currentDns.lookup(hostname)
    }

    val proxySelector: ProxySelector = object : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> =
            (currentProxy ?: getDefault())?.select(uri) ?: listOf(Proxy.NO_PROXY)

        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
            (currentProxy ?: getDefault())?.connectFailed(uri, sa, ioe)
        }
    }

    val proxyAuthenticator: Authenticator = object : Authenticator {
        override fun authenticate(route: Route?, response: Response): Request? = currentAuth?.authenticate(route, response)
    }

    /** 请求没带 User-Agent 时补上用户设置的（为空就交给 OkHttp 默认）。 */
    val userAgentInterceptor: Interceptor = Interceptor { chain ->
        val ua = userAgent
        val request = chain.request()
        if (ua.isEmpty() || request.header("User-Agent") != null) chain.proceed(request)
        else chain.proceed(request.newBuilder().header("User-Agent", ua).build())
    }

    /** 运行日志：方法、地址（参数已脱敏）、状态码、耗时。图片请求太多，不记。 */
    val logInterceptor: Interceptor = Interceptor { chain ->
        val request = chain.request()
        val start = System.nanoTime()
        try {
            val response = chain.proceed(request)
            val type = response.header("Content-Type").orEmpty()
            if (!type.startsWith("image/")) {
                val ms = (System.nanoTime() - start) / 1_000_000
                AppLog.add(if (response.isSuccessful) 'D' else 'W', "Http", "${request.method} ${request.url} → ${response.code}（$ms ms）")
            }
            response
        } catch (e: IOException) {
            AppLog.w("Http", "${request.method} ${request.url} 失败", e)
            throw e
        }
    }

    /** 设置或配置变化时调用。 */
    @Synchronized
    fun apply(settings: NetworkSettings, config: TvBoxConfig?) {
        val doh = settings.dohUrl.takeIf { it.isNotBlank() }?.let { url ->
            (TvBoxNetwork.dohCandidates(config).firstOrNull { it.url.trim() == url.trim() } ?: Doh(settings.dohName, url))
        }
        val next = NetworkOptions(
            doh = doh,
            useHosts = settings.useHosts,
            useProxy = settings.proxyMode == ProxyMode.Config,
        )
        currentDns = runCatching { TvBoxNetwork.dns(config, next, bootstrap) }.getOrDefault(Dns.SYSTEM)
        val hostLines = config?.hosts.orEmpty()
        currentHosts = if (next.useHosts && hostLines.isNotEmpty()) HostsDns(hostLines) else null
        val selector = proxyFor(settings, config)
        currentProxy = selector
        currentAuth = selector?.authenticator
        userAgent = settings.userAgent.trim()
        options = next
    }

    /** 「测试连接」用：这个地址实际怎么走（DoH、配置的 hosts 改写、代理、直连）。 */
    fun routeFor(url: String): String {
        val uri = runCatching { URI(url) }.getOrNull() ?: return "地址无效"
        val host = uri.host ?: return "地址无效"
        val mapped = currentHosts?.target(host)?.takeIf { it != host }
        val proxy = runCatching { (currentProxy ?: ProxySelector.getDefault())?.select(uri) }
            .getOrNull().orEmpty().firstOrNull { it.type() != Proxy.Type.DIRECT }
        val parts = buildList {
            options.doh?.takeIf { !it.isSystem }?.let { add("DNS 走 DoH ${it.name.ifBlank { "自定义" }}") }
            mapped?.let { add("配置的 hosts 解析到 $it") }
            proxy?.let { add("经代理 " + (it.address()?.let { a -> a.toString().removePrefix("/") } ?: it.type().name.lowercase())) }
        }
        return if (parts.isEmpty()) "直连" else parts.joinToString("，")
    }

    private fun proxyFor(settings: NetworkSettings, config: TvBoxConfig?): ProxyRuleSelector? = when (settings.proxyMode) {
        ProxyMode.Off -> null
        ProxyMode.Config -> config?.proxy?.takeIf { it.isNotEmpty() }?.let { ProxyRuleSelector(it) }?.takeIf { !it.isEmpty }
        ProxyMode.Custom -> settings.customProxy.trim().takeIf { isValidProxy(it) }
            ?.let { ProxyRuleSelector(listOf(ProxyRule("自定义", listOf("*"), listOf(it))), fallback = null) }
    }

    companion object {
        /** `http://[user:pass@]host:port` 或 `socks5://host:port`。 */
        fun isValidProxy(text: String): Boolean {
            val uri = runCatching { URI(text.trim()) }.getOrNull() ?: return false
            val scheme = uri.scheme?.lowercase() ?: return false
            return (scheme.startsWith("http") || scheme.startsWith("socks")) && !uri.host.isNullOrBlank() && uri.port in 1..65535
        }
    }
}
