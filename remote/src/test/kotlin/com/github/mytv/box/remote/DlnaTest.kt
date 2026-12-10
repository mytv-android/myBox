package com.github.mytv.box.remote

import com.github.mytv.box.remote.dlna.DeviceDescription
import com.github.mytv.box.remote.dlna.Didl
import com.github.mytv.box.remote.dlna.DidlItem
import com.github.mytv.box.remote.dlna.DlnaController
import com.github.mytv.box.remote.dlna.DlnaRenderer
import com.github.mytv.box.remote.dlna.RendererCallback
import com.github.mytv.box.remote.dlna.SsdpAdvertiser
import com.github.mytv.box.remote.dlna.SsdpMessage
import com.github.mytv.box.remote.dlna.TransportState
import com.github.mytv.box.remote.dlna.Upnp
import com.github.mytv.box.server.LocalHttpServer
import com.github.mytv.box.tvbox.LocalEndpoint
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

class DlnaTest {
    private val client = OkHttpClient()

    @Test
    fun `time format and parse`() {
        assertEquals("01:02:03", Upnp.formatTime(3_723_000))
        assertEquals("00:00:00", Upnp.formatTime(-5))
        assertEquals(3_723_000L, Upnp.parseTime("1:02:03"))
        assertEquals(3_723_500L, Upnp.parseTime("01:02:03.500"))
        assertEquals(125_000L, Upnp.parseTime("02:05"))
        assertNull(Upnp.parseTime("NOT_IMPLEMENTED"))
        assertNull(Upnp.parseTime(""))
    }

    @Test
    fun `didl round trip keeps headers in description and escapes`() {
        val item = DidlItem(
            title = "长夜将尽 & <第7集>",
            url = "https://cdn.example/1.m3u8?a=1&b=2",
            headers = mapOf("User-Agent" to "okhttp", "Referer" to "https://x.com/\"q\""),
        )
        val xml = Didl.build(item)
        assertTrue(xml.contains("&amp;b=2"))
        assertTrue(xml.contains("<dc:description>{&quot;User-Agent&quot;"))
        assertTrue(xml.contains("protocolInfo=\"http-get:*:video/*:*\""))
        val back = Didl.parse(xml)!!
        assertEquals(item.title, back.title)
        assertEquals(item.url, back.url)
        assertEquals(item.headers, back.headers)
    }

    @Test
    fun `didl parse tolerates empty or broken metadata`() {
        assertEquals("a.mp4", Didl.parse("", "http://h/v/a.mp4?x=1")!!.title)
        assertEquals("http://h/a.mp4", Didl.parse("<broken", "http://h/a.mp4")!!.url)
        assertNull(Didl.parse(null, null))
    }

    @Test
    fun `ssdp message parsing and advertiser matching`() {
        val msg = SsdpMessage.parse(
            "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nLocation: http://192.168.1.5:49152/desc.xml\r\n" +
                "ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\nUSN: uuid:abc-123::urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n",
        )!!
        assertEquals("http://192.168.1.5:49152/desc.xml", msg.location)
        assertEquals("uuid:abc-123", msg.udn)
        assertEquals(Upnp.MEDIA_RENDERER, msg.target)

        val adv = SsdpAdvertiser("uuid:x", Upnp.MEDIA_RENDERER, listOf(Upnp.AV_TRANSPORT), { "http://h/d.xml" }, { null })
        // rootdevice、uuid、设备类型、一项服务
        assertEquals(4, adv.responsesFor("ssdp:all").size)
        assertEquals(listOf(Upnp.AV_TRANSPORT to "uuid:x::${Upnp.AV_TRANSPORT}"), adv.responsesFor(Upnp.AV_TRANSPORT))
        assertTrue(adv.responsesFor("urn:schemas-upnp-org:device:MediaServer:1").isEmpty())
        assertTrue(adv.response("upnp:rootdevice", "uuid:x::upnp:rootdevice", "http://h/d.xml").contains("LOCATION: http://h/d.xml\r\n"))
    }

    @Test
    fun `device description with embedded renderer and relative urls`() {
        val xml = """<?xml version="1.0"?>
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <device>
                <deviceType>urn:schemas-upnp-org:device:Basic:1</deviceType>
                <friendlyName>外壳</friendlyName><UDN>uuid:outer</UDN>
                <deviceList><device>
                  <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
                  <friendlyName>小米电视</friendlyName><manufacturer>Xiaomi</manufacturer>
                  <UDN>uuid:inner</UDN>
                  <iconList><icon><width>48</width><url>/i48.png</url></icon><icon><width>120</width><url>/i120.png</url></icon></iconList>
                  <serviceList>
                    <service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><serviceId>urn:upnp-org:serviceId:AVTransport</serviceId>
                      <controlURL>_urn:schemas-upnp-org:service:AVTransport_control</controlURL><eventSubURL>/evt/avt</eventSubURL><SCPDURL>/avt.xml</SCPDURL></service>
                    <service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType><serviceId>rc</serviceId>
                      <controlURL>http://192.168.1.9:8080/rc</controlURL></service>
                  </serviceList>
                </device></deviceList>
              </device>
            </root>"""
        val d = DeviceDescription.parse(xml, "http://192.168.1.9:49152/dev/desc.xml")!!
        assertEquals("uuid:inner", d.udn)
        assertEquals("小米电视", d.friendlyName)
        assertTrue(d.isRenderer)
        assertFalse(d.isMyBox)
        assertEquals("http://192.168.1.9:49152/dev/_urn:schemas-upnp-org:service:AVTransport_control", d.avTransport!!.controlUrl)
        assertEquals("http://192.168.1.9:49152/evt/avt", d.avTransport!!.eventSubUrl)
        assertEquals("http://192.168.1.9:8080/rc", d.renderingControl!!.controlUrl)
        assertEquals("http://192.168.1.9:49152/i120.png", d.iconUrl)
    }

    @Test
    fun `seek support is read from scpd`() {
        val yes = """<scpd xmlns="urn:schemas-upnp-org:service-1-0"><actionList><action><name>Seek</name></action></actionList>
            <serviceStateTable><stateVariable><name>A_ARG_TYPE_SeekMode</name><allowedValueList><allowedValue>REL_TIME</allowedValue></allowedValueList></stateVariable></serviceStateTable></scpd>"""
        val trackOnly = yes.replace("REL_TIME", "TRACK_NR")
        val noSeek = """<scpd xmlns="urn:schemas-upnp-org:service-1-0"><actionList><action><name>Play</name></action></actionList></scpd>"""
        assertTrue(DlnaController.parseSeekSupport(yes))
        assertFalse(DlnaController.parseSeekSupport(trackOnly))
        assertFalse(DlnaController.parseSeekSupport(noSeek))
    }

    // ---------------------------------------------------------------- 控制端 ↔ 渲染端，走真实 HTTP

    private lateinit var server: LocalHttpServer
    private lateinit var renderer: DlnaRenderer
    private val events = CopyOnWriteArrayList<String>()

    @Before
    fun setUp() {
        server = LocalHttpServer(preferredPort = 0)
        server.start()
        LocalEndpoint.lanHost = "127.0.0.1"
        renderer = DlnaRenderer(client, "uuid:test-renderer", "客厅电视")
        renderer.callback = object : RendererCallback {
            override fun onSetUri(item: DidlItem, controller: String?) { events += "uri:${item.title}|${item.url}|${item.headers["Referer"]}" }
            override fun onPlay() { events += "play"; renderer.update(TransportState.PLAYING, 0, 3_600_000) }
            override fun onPause() { events += "pause" }
            override fun onStop() { events += "stop" }
            override fun onSeek(positionMs: Long) { events += "seek:$positionMs"; renderer.update(TransportState.PLAYING, positionMs, 3_600_000) }
            override fun onSetVolume(volume: Int) { events += "vol:$volume" }
            override fun onSetMute(mute: Boolean) { events += "mute:$mute" }
        }
        server.register(renderer)
    }

    @After
    fun tearDown() {
        server.stop()
        LocalEndpoint.lanHost = null
    }

    @Test
    fun `controller casts to renderer over soap`() = runBlocking {
        val controller = DlnaController(client)
        val device = controller.describe(renderer.location()!!)
        assertNotNull(device)
        device!!
        assertTrue(device.isRenderer)
        assertTrue(device.isMyBox)
        assertEquals("客厅电视", device.friendlyName)
        assertTrue(controller.supportsSeek(device))

        val seeked = controller.cast(device, DidlItem("第 7 集", "https://cdn/7.m3u8", mapOf("Referer" to "https://x.com")), positionMs = 1_122_000)
        assertTrue(seeked)
        assertEquals(listOf("uri:第 7 集|https://cdn/7.m3u8|https://x.com", "play", "seek:1122000"), events.toList())

        val pos = controller.position(device)
        assertEquals(1_122_000L, pos.positionMs)
        assertEquals(3_600_000L, pos.durationMs)
        assertEquals("https://cdn/7.m3u8", pos.trackUri)
        assertEquals("PLAYING", controller.transportState(device))

        controller.setVolume(device, 30)
        assertEquals(30, controller.volume(device))
        controller.pause(device)
        controller.stop(device)
        assertTrue(events.containsAll(listOf("vol:30", "pause", "stop")))
    }

    @Test
    fun `unknown soap action returns upnp error`() = runBlocking {
        val controller = DlnaController(client)
        val device = controller.describe(renderer.location()!!)!!
        val e = runCatching { controller.invoke(device.avTransport!!, "Record", listOf("InstanceID" to "0")) }.exceptionOrNull()
        assertTrue(e is com.github.mytv.box.remote.dlna.DlnaException)
        assertEquals(401, (e as com.github.mytv.box.remote.dlna.DlnaException).code)
    }

    @Test
    fun `gena subscription sends initial and change events`() {
        val callback = MockWebServer()
        repeat(3) { callback.enqueue(MockResponse.Builder().build()) }
        callback.start()
        try {
            val sub = Request.Builder().url(LocalEndpoint.baseUrl() + "/dlna/event/AVTransport")
                .method("SUBSCRIBE", null)
                .header("CALLBACK", "<${callback.url("/cb")}>")
                .header("NT", "upnp:event")
                .header("TIMEOUT", "Second-300")
                .build()
            val sid = client.newCall(sub).execute().use {
                assertEquals(200, it.code)
                assertEquals("Second-300", it.header("TIMEOUT"))
                it.header("SID")
            }
            assertNotNull(sid)
            val first = callback.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals("NOTIFY", first.method)
            assertEquals("0", first.headers["SEQ"])
            assertTrue(first.body!!.utf8().contains("TransportState val=&quot;NO_MEDIA_PRESENT&quot;"))

            renderer.update(TransportState.PLAYING, 1000, 2000)
            val second = callback.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals("1", second.headers["SEQ"])
            assertTrue(second.body!!.utf8().contains("PLAYING"))

            val unsub = Request.Builder().url(LocalEndpoint.baseUrl() + "/dlna/event/AVTransport")
                .method("UNSUBSCRIBE", null).header("SID", sid!!).build()
            client.newCall(unsub).execute().use { assertEquals(200, it.code) }
        } finally {
            callback.close()
        }
    }
}
