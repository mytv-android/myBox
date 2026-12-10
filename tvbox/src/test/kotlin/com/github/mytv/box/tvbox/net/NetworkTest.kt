package com.github.mytv.box.tvbox.net

import com.github.mytv.box.tvbox.Doh
import com.github.mytv.box.tvbox.HostHeader
import com.github.mytv.box.tvbox.ProxyRule
import com.github.mytv.box.tvbox.RoutedServer
import com.github.mytv.box.tvbox.TvBoxConfig
import com.github.mytv.box.tvbox.notFound
import com.github.mytv.box.tvbox.testClient
import com.github.mytv.box.tvbox.textResponse
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.dnsoverhttps.DnsOverHttps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.URI
import java.net.UnknownHostException

class NetworkTest {

    /** 记录被委托解析的主机名，返回固定地址，不访问网络。 */
    private class RecordingDns : Dns {
        val asked = ArrayList<String>()
        override fun lookup(hostname: String): List<InetAddress> {
            asked += hostname
            if (hostname == "nx.example") throw UnknownHostException(hostname)
            return listOf(InetAddress.getByAddress(hostname, byteArrayOf(10, 0, 0, 9)))
        }
    }

    // ---------------------------------------------------------------- hosts（规范 §8.3）

    @Test
    fun hosts_exactThenContainsThenWildcardThenRegex() {
        val dns = HostsDns(
            listOf(
                "img1.wsyzy.org=1.2.3.4",
                "fiizvfck.top=fan.cloudflare.182682.xyz",
                "baidu.com=5.5.5.5",
                "*.cdn.example=6.6.6.6",
                "^v\\d+\\.video\\.cn$=7.7.7.7",
                "bad=",
                "noequals",
                "  =1.1.1.1",
            ),
        )
        assertEquals("1.2.3.4", dns.target("img1.wsyzy.org"))
        assertEquals("1.2.3.4", dns.target("IMG1.WSYZY.ORG"))
        assertEquals("fan.cloudflare.182682.xyz", dns.target("fiizvfck.top"))
        assertEquals("5.5.5.5", dns.target("hm.baidu.com")) // 包含
        assertEquals("6.6.6.6", dns.target("a.b.cdn.example")) // 通配符子域
        assertEquals("6.6.6.6", dns.target("cdn.example")) // 通配符覆盖裸域
        assertEquals("7.7.7.7", dns.target("v12.video.cn")) // 正则整串匹配
        assertEquals("other.org", dns.target("other.org"))
        assertFalse(dns.isEmpty)
        assertTrue(HostsDns(emptyList()).isEmpty)
    }

    @Test
    fun hosts_ipTargetResolvesLocallyDomainTargetGoesToDelegate() {
        val delegate = RecordingDns()
        val dns = HostsDns(listOf("a.test=1.2.3.4", "b.test=real.example", "c.test=[2001:db8::1]", "d.test=nx.example"), delegate)
        val a = dns.lookup("a.test").single()
        assertEquals("1.2.3.4", a.hostAddress)
        assertEquals("a.test", a.hostName)
        assertEquals("2001:db8:0:0:0:0:0:1", dns.lookup("c.test").single().hostAddress)
        assertTrue(delegate.asked.isEmpty())
        assertEquals("10.0.0.9", dns.lookup("b.test").single().hostAddress)
        assertEquals(listOf("real.example"), delegate.asked)
        dns.lookup("untouched.example")
        assertEquals("untouched.example", delegate.asked.last())
        try {
            dns.lookup("d.test")
            throw AssertionError("expected UnknownHostException")
        } catch (_: UnknownHostException) {
        }
    }

    @Test
    fun ipLiteral_doesNotResolveNames() {
        assertEquals("8.8.8.8", IpLiteral.parse("8.8.8.8")!!.hostAddress)
        assertNull(IpLiteral.parse("256.1.1.1"))
        assertNull(IpLiteral.parse("dns.google"))
        assertTrue(IpLiteral.parse("2606:4700:4700::1111") != null)
    }

    // ---------------------------------------------------------------- ads（规范 §8.4）

    @Test
    fun adBlocker_containsMatchAndDefaults() {
        val blocker = AdBlocker(listOf("static-mozai.4gtv.tv", " S3T3D2Y8.afcdn.net ", ""))
        assertTrue(blocker.isAd("https://static-mozai.4gtv.tv/a.js"))
        assertTrue(blocker.isAd("HTTPS://s3t3d2y8.AFCDN.net/x"))
        assertFalse(blocker.isAd("https://4gtv.tv/a.js"))
        assertFalse(blocker.isAd(null))
        assertTrue(blocker.isAdHost("static-mozai.4gtv.tv"))

        assertEquals(57, AdBlocker.DEFAULT_HOSTS.size)
        val defaults = AdBlocker.from(TvBoxConfig())
        assertTrue(defaults.isAd("https://hm.baidu.com/hm.js?x"))
        assertEquals(56, defaults.hosts.size) // 默认表里有一条重复
        // 配置非空时只用配置的列表
        assertFalse(AdBlocker.from(TvBoxConfig(ads = listOf("ad.com"))).isAd("https://hm.baidu.com/hm.js"))
    }

    @Test
    fun client_blocksAdHostsAppliesHostHeadersAndHosts() {
        RoutedServer { req ->
            if (req.url.encodedPath == "/ok") textResponse("ok:" + req.headers["Referer"] + ":" + req.headers["User-Agent"]) else notFound()
        }.use { server ->
            val port = server.server.port
            val ip = InetAddress.getByName(server.server.hostName).hostAddress
            val config = TvBoxConfig(
                hosts = listOf("api.mybox.test=$ip"),
                ads = listOf("ads.mybox.test"),
                headers = listOf(HostHeader("api.mybox.test", mapOf("Referer" to "https://ref/", "User-Agent" to "PC_UA"))),
            )
            val client = TvBoxNetwork.client(testClient(), config)
            val ok = client.newCall(Request.Builder().url("http://api.mybox.test:$port/ok").build()).execute().use { it.body.string() }
            assertEquals("ok:https://ref/:" + UserAgents.PC_UA, ok)

            val blocked = client.newCall(Request.Builder().url("http://ads.mybox.test:$port/ok").build()).execute()
            blocked.use {
                assertEquals(200, it.code)
                assertEquals("1", it.header(AdBlockInterceptor.BLOCKED_HEADER))
                assertEquals("", it.body.string())
            }
            assertEquals(1, server.requests.size)

            // 关掉开关后不再拦截（广告主机解析不了 → 抛 UnknownHost）
            val plain = TvBoxNetwork.client(testClient(), config, NetworkOptions(blockAds = false, useHosts = false))
            try {
                plain.newCall(Request.Builder().url("http://ads.mybox.test:$port/ok").build()).execute().close()
                throw AssertionError("expected failure")
            } catch (_: java.io.IOException) {
            }
        }
    }

    @Test
    fun hostHeaders_macrosWildcardAndCookieUrl() {
        RoutedServer { req ->
            when (req.url.encodedPath) {
                "/cookie.txt" -> textResponse("﻿sid=abc\nuid=1\n")
                else -> notFound()
            }
        }.use { server ->
            val interceptor = HostHeaderInterceptor(
                listOf(
                    HostHeader("*", mapOf("X-All" to "1")),
                    HostHeader("127.0.0.1", mapOf("Cookie" to server.url("/cookie.txt"))),
                    HostHeader("^loc.*host$", mapOf("User-Agent" to "MOBILE_UA")),
                ),
                cookieClient = testClient(),
            )
            assertEquals(mapOf("X-All" to "1", "User-Agent" to UserAgents.MOBILE_UA), interceptor.headersFor("localhost"))
            assertEquals("sid=abc; uid=1", interceptor.resolveCookie(server.url("/cookie.txt")))
            assertEquals("plain=1", interceptor.resolveCookie("plain=1"))
            // Cookie 地址只拉一次（缓存）
            interceptor.resolveCookie(server.url("/cookie.txt"))
            assertEquals(1, server.requests.count { it.url.encodedPath == "/cookie.txt" })
        }
    }

    @Test
    fun userAgentMacrosAndImageSuffix() {
        assertEquals(UserAgents.IOS_UA, UserAgents.expand(" IOS_UA "))
        assertEquals(UserAgents.UC_UA, UserAgents.expand("UC_UA"))
        assertEquals("Mozilla/5.0", UserAgents.expand("UA"))
        assertEquals("custom", UserAgents.expand("custom"))
        val parsed = ImageUrls.parse("http://img/a.jpg@Referer=http://y.com/@User-Agent=PC_UA")
        assertEquals("http://img/a.jpg", parsed.url)
        assertEquals(mapOf("Referer" to "http://y.com/", "User-Agent" to UserAgents.PC_UA), parsed.headers)
        assertEquals(ImageUrls.Parsed("http://u@host/a.jpg", emptyMap()), ImageUrls.parse("http://u@host/a.jpg"))
        // 豆瓣爬虫（csp_NewDouBanGuard）的实际后缀：整体地址仍要能被 OkHttp 解析
        val douban = ImageUrls.parse(
            "https://img2.doubanio.com/view/photo/s_ratio_poster/public/p2937582871.jpg" +
                "@Referer=https://movie.douban.com/@User-Agent=Mozilla%2F5.0%20X",
        )
        assertEquals("https://img2.doubanio.com/view/photo/s_ratio_poster/public/p2937582871.jpg", douban.url)
        assertEquals("https://movie.douban.com/", douban.headers["Referer"])
        // 爬虫按 encodeURIComponent 编码，和 TVBox 一样按原样发出去（豆瓣只看 Referer）
        assertEquals("Mozilla%2F5.0%20X", douban.headers["User-Agent"])
        assertNotNull(douban.url.toHttpUrlOrNull())
    }

    @Test
    fun imageUrlHeadersInterceptor_stripsSuffixAndSendsHeaders() {
        RoutedServer { textResponse("img") }.use { server ->
            val client = OkHttpClient.Builder().addInterceptor(ImageUrlHeadersInterceptor()).build()
            val url = server.url("/cover.jpg") + "@Referer=https://movie.douban.com/@User-Agent=UA1"
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                assertTrue(response.isSuccessful)
            }
            val request = server.requests.first()
            assertEquals("/cover.jpg", request.url.encodedPath)
            assertEquals("https://movie.douban.com/", request.headers["Referer"])
            assertEquals("UA1", request.headers["User-Agent"])
        }
    }

    // ---------------------------------------------------------------- proxy

    @Test
    fun proxySelector_nonWildcardFirstAndFallback() {
        val fallback = object : ProxySelector() {
            override fun select(uri: URI?): List<Proxy> = listOf(Proxy.NO_PROXY)
            override fun connectFailed(uri: URI?, sa: java.net.SocketAddress?, ioe: java.io.IOException?) = Unit
        }
        val selector = ProxyRuleSelector(
            listOf(
                ProxyRule("all", listOf("*"), listOf("socks5://10.0.0.2:1080")),
                ProxyRule("g", listOf("google.com"), listOf("http://user:p%40ss@10.0.0.1:8080", "ftp://x:21", "bad url")),
            ),
            fallback,
        )
        assertEquals("g", selector.find("www.google.com")?.name)
        assertEquals("all", selector.find("example.org")?.name)
        assertNull(selector.find("127.0.0.1"))
        val g = selector.select(URI("https://www.google.com/")).single()
        assertEquals(Proxy.Type.HTTP, g.type())
        assertEquals("10.0.0.1:8080", (g.address() as java.net.InetSocketAddress).let { it.hostString + ":" + it.port })
        assertEquals(Proxy.Type.SOCKS, selector.select(URI("http://example.org/")).single().type())
        assertSame(Proxy.NO_PROXY, selector.select(URI("http://127.0.0.1:9978/proxy")).single())
        assertFalse(selector.isEmpty)
    }

    // ---------------------------------------------------------------- DoH（规范 §8.1）

    @Test
    fun doh_candidatesAndFactory() {
        val config = TvBoxConfig(doh = listOf(Doh("Google", "https://dns.google/dns-query", listOf("8.8.8.8")), Doh("dup", "https://doh.pub/dns-query")))
        val candidates = TvBoxNetwork.dohCandidates(config)
        assertEquals(listOf("System", "Tencent", "Alibaba", "360", "Google"), candidates.map { it.name })
        assertTrue(candidates[0].isSystem)
        assertNull(TvBoxNetwork.dohDns(null, OkHttpClient()))
        assertNull(TvBoxNetwork.dohDns(TvBoxNetwork.SYSTEM_DOH, OkHttpClient()))
        assertNull(TvBoxNetwork.dohDns(Doh("bad", "not a url"), OkHttpClient()))
        val doh = TvBoxNetwork.dohDns(candidates[4], OkHttpClient()) as DnsOverHttps
        assertEquals("https://dns.google/dns-query", doh.url.toString())
        // hosts 在 DoH 之前
        assertTrue(TvBoxNetwork.dns(TvBoxConfig(hosts = listOf("a=1.1.1.1")), NetworkOptions(doh = candidates[1]), OkHttpClient()) is HostsDns)
        assertSame(Dns.SYSTEM, TvBoxNetwork.dns(TvBoxConfig(), NetworkOptions(), OkHttpClient()))
    }
}
