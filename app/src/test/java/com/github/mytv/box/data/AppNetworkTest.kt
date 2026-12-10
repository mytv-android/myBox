package com.github.mytv.box.data

import com.github.mytv.box.tvbox.ProxyRule
import com.github.mytv.box.tvbox.TvBoxConfig
import com.github.mytv.box.ui.theme.CoverColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI

class AppNetworkTest {
    @Test
    fun `自定义代理地址校验`() {
        assertTrue(AppNetwork.isValidProxy("socks5://192.168.1.2:1080"))
        assertTrue(AppNetwork.isValidProxy("http://user:pass@proxy.lan:8080"))
        assertTrue(AppNetwork.isValidProxy(" https://p.example.com:443 "))
        assertFalse(AppNetwork.isValidProxy("192.168.1.2:1080"))
        assertFalse(AppNetwork.isValidProxy("socks5://host"))
        assertFalse(AppNetwork.isValidProxy("ftp://host:21"))
        assertFalse(AppNetwork.isValidProxy(""))
    }

    @Test
    fun `自定义代理让所有请求都走它，不走代理时直连`() {
        val net = AppNetwork()
        net.apply(NetworkSettings(proxyMode = ProxyMode.Custom, customProxy = "socks5://10.0.0.2:1080"), null)
        val proxies = net.proxySelector.select(URI("https://api.example.com/x"))
        assertEquals(Proxy.Type.SOCKS, proxies.first().type())
        assertEquals(1080, (proxies.first().address() as InetSocketAddress).port)

        net.apply(NetworkSettings(proxyMode = ProxyMode.Off), null)
        val direct = net.proxySelector.select(URI("https://api.example.com/x"))
        assertTrue(direct.all { it.type() == Proxy.Type.DIRECT })
    }

    @Test
    fun `按配置的规则只代理命中的域名`() {
        val net = AppNetwork()
        val config = TvBoxConfig(proxy = listOf(ProxyRule("墙外", listOf("*.example.com"), listOf("http://10.0.0.3:8080"))))
        net.apply(NetworkSettings(proxyMode = ProxyMode.Config), config)
        assertEquals(Proxy.Type.HTTP, net.proxySelector.select(URI("https://a.example.com/")).first().type())
        assertTrue(net.options.useProxy)
    }

    @Test
    fun `DoH 选项跟着设置走`() {
        val net = AppNetwork()
        net.apply(NetworkSettings(dohName = "腾讯", dohUrl = "https://doh.pub/dns-query"), null)
        assertNotNull(net.options.doh)
        assertEquals("https://doh.pub/dns-query", net.options.doh?.url)
        net.apply(NetworkSettings(), null)
        assertNull(net.options.doh)
    }

    @Test
    fun `封面取色挑出饱和的主色，灰图返回空`() {
        val red = IntArray(32 * 32) { if (it % 5 == 0) 0xFF202020.toInt() else 0xFFC0392B.toInt() }
        val seed = CoverColor.seedFrom(red)
        assertNotNull(seed)
        val r = (seed!! shr 16) and 0xFF
        val b = seed and 0xFF
        assertTrue("应偏红：${Integer.toHexString(seed)}", r > b)
        val gray = IntArray(32 * 32) { 0xFF808080.toInt() }
        assertNull(CoverColor.seedFrom(gray))
        assertNull(CoverColor.seedFrom(IntArray(4) { 0xFFFF0000.toInt() }))
    }
}
