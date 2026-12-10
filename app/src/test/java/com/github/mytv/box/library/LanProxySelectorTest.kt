package com.github.mytv.box.library

import com.github.mytv.box.library.net.LanProxySelector
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 局域网地址绕过系统代理，公网地址照旧走代理。 */
class LanProxySelectorTest {
    private val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("10.0.2.2", 7897))
    private val system = object : ProxySelector() {
        override fun select(uri: URI?) = listOf(proxy)
        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) = Unit
    }

    @Test
    fun lanHosts() {
        listOf(
            "192.168.1.10", "10.0.2.2", "172.16.0.5", "172.31.255.1", "127.0.0.1", "169.254.3.4", "100.101.102.103",
            "nas", "localhost", "DiskStation.local", "router.lan", "nas.home.arpa",
            "[::1]", "fe80::1%wlan0", "fd12:3456::1",
        ).forEach { assertTrue(it, LanProxySelector.isLanHost(it)) }
        listOf("demo.jellyfin.org", "api.themoviedb.org", "8.8.8.8", "172.32.0.1", "100.128.0.1", "192.169.1.1", "2001:db8::1", "1.2.3")
            .forEach { assertFalse(it, LanProxySelector.isLanHost(it)) }
    }

    @Test
    fun selectBypassesOnlyLan() {
        val selector = LanProxySelector { system }
        assertEquals(listOf(Proxy.NO_PROXY), selector.select(URI("http://192.168.1.10:5244/dav/")))
        assertEquals(listOf(proxy), selector.select(URI("https://demo.jellyfin.org/stable")))
    }

    @Test
    fun proxiedLanNeedsRelay() {
        assertTrue(LanProxySelector.isProxiedLan("http://10.0.2.2:8095/a.mkv", system))
        // 回环本来就是本地转发，公网地址交给代理没问题
        assertFalse(LanProxySelector.isProxiedLan("http://127.0.0.1:9978/smb/x", system))
        assertFalse(LanProxySelector.isProxiedLan("https://demo.jellyfin.org/Videos/1/stream", system))
        // 没设代理
        val none = object : ProxySelector() {
            override fun select(uri: URI?) = listOf(Proxy.NO_PROXY)
            override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) = Unit
        }
        assertFalse(LanProxySelector.isProxiedLan("http://10.0.2.2:8095/a.mkv", none))
    }
}
