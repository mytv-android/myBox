package com.github.mytv.box.remote

import com.github.mytv.box.remote.control.ActionRoute
import com.github.mytv.box.remote.control.DeviceInfo
import com.github.mytv.box.remote.control.DeviceRoute
import com.github.mytv.box.remote.control.LanGate
import com.github.mytv.box.remote.control.LocalUrls
import com.github.mytv.box.remote.control.NowPlaying
import com.github.mytv.box.remote.control.PanelRoute
import com.github.mytv.box.remote.control.PushResult
import com.github.mytv.box.remote.control.PushUrl
import com.github.mytv.box.remote.control.RemoteClient
import com.github.mytv.box.remote.control.RemoteDevice
import com.github.mytv.box.remote.control.RemoteKey
import com.github.mytv.box.remote.control.RemoteReceiver
import com.github.mytv.box.remote.control.RemoteResult
import com.github.mytv.box.remote.control.RemoteSender
import com.github.mytv.box.remote.control.VodPush
import com.github.mytv.box.server.LocalHttpServer
import com.github.mytv.box.tvbox.LocalEndpoint
import com.github.mytv.box.tvbox.LocalRequest
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class RemoteControlTest {
    private val client = OkHttpClient()
    private lateinit var server: LocalHttpServer
    private val received = CopyOnWriteArrayList<String>()
    @Volatile private var lanAllowed = true

    private val receiver = object : RemoteReceiver {
        override fun onSearch(word: String, from: RemoteSender) = record("search:$word:${from.label}")
        override fun onApi(url: String, from: RemoteSender) = record("api:$url")
        override fun onLiveApi(url: String, from: RemoteSender) = record("live:$url")
        override fun onDanmuApi(url: String, from: RemoteSender) = record("danmu:$url")
        override fun onPush(url: String, headers: Map<String, String>, from: RemoteSender) = record("push:$url:$headers")
        override fun onVod(push: VodPush, from: RemoteSender) = record("vod:${push.siteKey}/${push.vodId}#${push.episodeIndex}@${push.positionMs}")
        override fun onKey(key: RemoteKey, from: RemoteSender) = record("key:$key")
        override fun onControl(command: String, value: Long?, from: RemoteSender) =
            if (command == "explode") RemoteResult(false, "不会") else record("control:$command:$value")
        override fun nowPlaying() = NowPlaying("长夜将尽", "第 7 集", positionMs = 1000, durationMs = 2000, playing = true)
        private fun record(s: String): RemoteResult { received += s; return RemoteResult.OK }
    }

    private val gate = LanGate { lanAllowed }
    private val info = DeviceInfo(name = "客厅电视", id = "dev-1", version = "1.0")

    @Before
    fun setUp() {
        server = LocalHttpServer(preferredPort = 0)
        server.start()
        server.register(ActionRoute({ receiver }, gate))
        server.register(DeviceRoute({ info.copy(port = LocalEndpoint.port) }, gate))
        server.register(PanelRoute(gate))
    }

    @After
    fun tearDown() = server.stop()

    private fun post(params: Map<String, String>): String {
        val form = FormBody.Builder().apply { params.forEach { (k, v) -> add(k, v) } }.build()
        return client.newCall(Request.Builder().url(LocalEndpoint.baseUrl() + "/action").post(form).build()).execute().use { it.body.string() }
    }

    @Test
    fun `classic actions always answer ok`() {
        assertEquals("ok", post(emptyMap()))
        assertEquals("ok", post(mapOf("do" to "search", "word" to " 山河故梦 ")))
        assertEquals("ok", post(mapOf("do" to "push", "url" to "https://v.cn/a.m3u8|Referer=https://v.cn/&User-Agent=UA 1")))
        assertEquals("ok", post(mapOf("do" to "liveApi", "url" to "http://x/live.m3u")))
        assertEquals("ok", post(mapOf("do" to "danmuApi", "url" to "http://x/danmu")))
        assertEquals("ok", post(mapOf("do" to "nonsense")))
        assertEquals(
            listOf(
                "search:山河故梦:127.0.0.1",
                "push:https://v.cn/a.m3u8:{Referer=https://v.cn/, User-Agent=UA 1}",
                "live:http://x/live.m3u",
                "danmu:http://x/danmu",
            ),
            received.toList(),
        )
    }

    @Test
    fun `file urls are kept for local files`() {
        post(mapOf("do" to "api", "url" to "file:///storage/emulated/0/TVBox/star.json"))
        post(mapOf("do" to "liveApi", "url" to "file:///sdcard/Download/家用 精选.m3u"))
        post(mapOf("do" to "push", "url" to "file:///sdcard/Movies/a.mp4"))
        assertEquals(
            listOf(
                "api:file:///storage/emulated/0/TVBox/star.json",
                "live:file:///sdcard/Download/家用 精选.m3u",
                "push:file:///sdcard/Movies/a.mp4:{}",
            ),
            received.toList(),
        )
        assertEquals("${LocalEndpoint.baseUrl()}/proxy?do=js&x=1", LocalUrls.normalize("proxy://do=js&x=1"))
        assertEquals("${LocalEndpoint.baseUrl()}/proxy?do=js", LocalUrls.normalize("proxy://?do=js"))
        assertEquals("http://a/b", LocalUrls.normalize("http://a/b"))
    }

    @Test
    fun `push url headers split and join`() {
        assertEquals("u" to mapOf("A" to "1", "B" to "2", "C" to "3"), PushUrl.parse("u|A=1&B=2|C=3"))
        assertEquals("u" to emptyMap<String, String>(), PushUrl.parse(" u "))
        assertEquals("u|A=1&B=2", PushUrl.format("u", linkedMapOf("A" to "1", "B" to "2")))
    }

    @Test
    fun `mybox client gets receipts, device info and status`() = runBlocking {
        val remote = RemoteClient(client, { "林的手机" }, { "phone-1" })
        assertTrue(remote.probe("127.0.0.1", LocalEndpoint.port))
        val device = remote.connect("127.0.0.1:${LocalEndpoint.port}")!!
        assertTrue(device.isMyBox)
        assertEquals("客厅电视", device.displayName)

        assertEquals(PushResult.Accepted, remote.vod(device, VodPush("site1", "v9", "长夜将尽", episodeIndex = 6, positionMs = 1_122_000)))
        assertEquals(PushResult.Accepted, remote.key(device, RemoteKey.UP))
        assertEquals(PushResult.Accepted, remote.control(device, "seek", 5000))
        assertEquals(PushResult.Rejected("不会"), remote.control(device, "explode"))
        assertEquals(PushResult.Accepted, remote.search(device, "山河"))
        assertEquals(
            listOf("vod:site1/v9#6@1122000", "key:UP", "control:seek:5000", "search:山河:林的手机"),
            received.toList(),
        )
        val now = remote.status(device)!!
        assertEquals("长夜将尽", now.title)
        assertTrue(now.playing)
    }

    @Test
    fun `classic tvbox target falls back to pushing the url`() = runBlocking {
        val remote = RemoteClient(client, { "手机" }, { "p" })
        val classic = RemoteDevice("127.0.0.1", LocalEndpoint.port, info = null)
        assertEquals(PushResult.Delivered, remote.vod(classic, VodPush("s", "v", "片", url = "http://a/b.m3u8", headers = mapOf("Referer" to "r"))))
        assertEquals("push:http://a/b.m3u8:{Referer=r}", received.single())
        assertTrue(remote.vod(classic, VodPush("s", "v", "片")) is PushResult.Failed)
    }

    @Test
    fun `lan gate blocks remote addresses but not loopback`() {
        lanAllowed = false
        val route = ActionRoute({ receiver }, gate)
        val lan = LocalRequest("POST", "/action", mapOf("do" to "search", "word" to "x"), emptyMap(), remoteAddress = "192.168.1.20")
        assertEquals(403, route.handle(lan)!!.status)
        val local = lan.copy(remoteAddress = "127.0.0.1")
        assertEquals(200, route.handle(local)!!.status)
        // 经过真实服务端的本机请求照常可用
        assertEquals("ok", post(mapOf("do" to "search", "word" to "y")))
    }

    @Test
    fun `panel page is served`() {
        client.newCall(Request.Builder().url(LocalEndpoint.baseUrl() + "/").build()).execute().use {
            assertEquals(200, it.code)
            assertTrue(it.header("Content-Type")!!.startsWith("text/html"))
            assertTrue(it.body.string().contains("myBox 远程管理"))
        }
        client.newCall(Request.Builder().url(LocalEndpoint.baseUrl() + "/nothing").build()).execute().use {
            assertEquals(404, it.code)
        }
    }

    @Test
    fun `scanner finds devices in the subnet and skips itself`() = runBlocking {
        val remote = RemoteClient(client, { "手机" }, { "p" })
        // 127.0.0.0/24 全都回环到本机服务：每个地址都会被找到，用来检查跳过自己、优先地址与计数
        val events = remote.scan("127.0.0.200", LocalEndpoint.port, preferred = listOf("127.0.0.1"), parallelism = 32, timeoutMs = 2000).toList()
        val found = events.filterIsInstance<RemoteClient.ScanEvent.Found>().map { it.device }
        val last = events.filterIsInstance<RemoteClient.ScanEvent.Progress>().last()
        assertEquals(253, last.total)
        assertEquals(253, last.checked)
        assertTrue(found.none { it.host == "127.0.0.200" })
        val first = found.firstOrNull { it.host == "127.0.0.1" }
        assertNotNull(first)
        assertEquals("客厅电视", first!!.info?.name)
        assertEquals(last.found, found.size)
    }

    @Test
    fun `unknown host probe fails quickly`() = runBlocking {
        val remote = RemoteClient(client, { "手机" }, { "p" })
        assertNull(remote.connect("127.0.0.1:1"))
    }

    @Test
    fun `scanner probes the port remembered for a known device`() = runBlocking {
        val remote = RemoteClient(client, { "手机" }, { "p" })
        val remembered = LocalEndpoint.port
        // 默认端口填一个没人监听的端口：只有记住的那个端口能找到设备（端口不固定，不能只认默认端口）
        val events = remote.scan(
            "127.0.0.200", port = 1, preferred = listOf("127.0.0.1:$remembered"),
            parallelism = 64, timeoutMs = 500,
        ).toList()
        val found = events.filterIsInstance<RemoteClient.ScanEvent.Found>().map { it.device }
        assertEquals(1, found.size)
        assertEquals("127.0.0.1", found.single().host)
        assertEquals(remembered, found.single().port)
    }
}
