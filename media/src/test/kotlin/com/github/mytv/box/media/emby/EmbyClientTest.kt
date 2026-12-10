package com.github.mytv.box.media.emby

import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.RouteDispatcher
import com.github.mytv.box.media.TestHttp
import com.github.mytv.box.media.TestHttp.json
import com.github.mytv.box.media.bodyText
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.net.InetAddress

class EmbyClientTest {

    private val server = MockWebServer()
    private val identity = ClientIdentity(version = "1.0.0", deviceId = "dev-1", deviceName = "客厅 电视")
    private lateinit var dispatcher: RouteDispatcher

    private var kind = ServerKind.Jellyfin
    private var version = "10.10.7"

    @Before
    fun setUp() {
        dispatcher = RouteDispatcher { r -> route(r.method, r.url.encodedPath, r) }
        server.dispatcher = dispatcher
        server.start()
    }

    @After
    fun tearDown() = server.close()

    private val base get() = server.url("/").toString().trimEnd('/')

    private fun route(method: String, path: String, r: mockwebserver3.RecordedRequest): mockwebserver3.MockResponse? = when {
        path == "/System/Info/Public" -> json(
            if (kind == ServerKind.Jellyfin) """{"LocalAddress":"$base","ServerName":"家里的 Jellyfin","Version":"$version","ProductName":"Jellyfin Server","Id":"srv1","StartupWizardCompleted":true}"""
            else """{"LocalAddress":"$base","ServerName":"Emby","Version":"$version","Id":"emby1"}""",
        )
        path == "/Users/AuthenticateByName" && method == "POST" -> {
            val body = Json.parseToJsonElement(r.bodyText()).jsonObject
            if (body["Pw"]?.jsonPrimitive?.content == "secret") {
                json("""{"User":{"Name":"demo","Id":"u1","PrimaryImageTag":"tag1"},"AccessToken":"tok123","ServerId":"srv1"}""")
            } else {
                TestHttp.status(401)
            }
        }
        path == "/UserViews" -> json("""{"Items":[{"Name":"电影","Id":"v1","Type":"CollectionFolder","CollectionType":"movies"}],"TotalRecordCount":1}""")
        path == "/Users/u1/Views" -> json("""{"Items":[{"Name":"Movies","Id":"v2","Type":"CollectionFolder","CollectionType":"movies"}],"TotalRecordCount":1}""")
        path == "/Items" || path == "/Users/u1/Items" -> json(
            """{"Items":[{"Name":"The Boy in the Plastic Bubble","Id":"m1","Type":"Movie","ProductionYear":1976,"RunTimeTicks":55842000000,
               "UserData":{"PlaybackPositionTicks":12000000000,"PlayedPercentage":21.4,"Played":false,"IsFavorite":true},
               "ImageTags":{"Primary":"p1"},"BackdropImageTags":["b1"],"ProviderIds":{"Tmdb":"20009","Imdb":"tt0075765"}}],
               "TotalRecordCount":42,"StartIndex":0}""",
        )
        path == "/Items/m1/PlaybackInfo" && method == "POST" -> json(PLAYBACK_INFO)
        path.startsWith("/Sessions/Playing") -> TestHttp.status(204)
        path == "/QuickConnect/Enabled" -> json("true")
        path == "/QuickConnect/Initiate" && method == "POST" -> json("""{"Authenticated":false,"Secret":"s3cr3t","Code":"123456","DeviceId":"dev-1"}""")
        path == "/QuickConnect/Connect" -> json("""{"Authenticated":true,"Secret":"s3cr3t","Code":"123456"}""")
        path == "/Users/AuthenticateWithQuickConnect" -> json("""{"User":{"Name":"demo","Id":"u1"},"AccessToken":"qc-token","ServerId":"srv1"}""")
        path == "/UserPlayedItems/m1" -> json("""{"Played":true,"PlayCount":1}""")
        path == "/Users/u1/PlayedItems/m1" -> json("""{"Played":true,"PlayCount":1}""")
        else -> null
    }

    private fun connector() = EmbyConnector(TestHttp.client, identity)

    private fun session(): EmbySession = runBlocking {
        val srv = connector().probeExact(base)
        connector().login(srv, "demo", "secret")
    }

    // ------------------------------------------------------------------ 授权头

    @Test
    fun authorizationHeaderGolden() {
        // jellyfin-sdk-kotlin 的格式：固定顺序、值 URL 编码、无令牌时省略 Token
        assertEquals(
            """MediaBrowser Client="myBox", Version="1.0.0", DeviceId="dev-1", Device="%E5%AE%A2%E5%8E%85%20%E7%94%B5%E8%A7%86"""",
            EmbyAuthorization.header(identity, null),
        )
        assertEquals(
            """MediaBrowser Client="myBox", Version="1.0.0", DeviceId="dev-1", Device="%E5%AE%A2%E5%8E%85%20%E7%94%B5%E8%A7%86", Token="abc"""",
            EmbyAuthorization.header(identity, "abc"),
        )
    }

    @Test
    fun probeAddressCandidates() {
        val c = connector()
        assertEquals(listOf("http://192.168.1.2:8096", "https://192.168.1.2:8920"), c.candidates("192.168.1.2"))
        assertEquals(listOf("http://nas.local:8097", "https://nas.local:8097"), c.candidates("nas.local:8097"))
        assertEquals(listOf("https://jf.example.com"), c.candidates("https://jf.example.com/web/index.html#!/home"))
        assertEquals(listOf("http://h:8096/jellyfin", "https://h:8920/jellyfin"), c.candidates("h/jellyfin"))
    }

    // ------------------------------------------------------------------ 探测与登录

    @Test
    fun probeDetectsJellyfin() = runBlocking {
        val srv = connector().probeExact(base)
        assertEquals(ServerKind.Jellyfin, srv.kind)
        assertEquals("10.10.7", srv.version)
        assertEquals("家里的 Jellyfin", srv.name)
        assertTrue(srv.usesModernJellyfinApi)
        assertEquals("ApiKey", srv.tokenQueryName)
    }

    @Test
    fun probeDetectsEmby() = runBlocking {
        kind = ServerKind.Emby
        version = "4.8.10.0"
        val srv = connector().probeExact(base)
        assertEquals(ServerKind.Emby, srv.kind)
        assertEquals("api_key", srv.tokenQueryName)
    }

    @Test
    fun loginSendsAuthorizationAndBody() = runBlocking {
        val s = session()
        assertEquals("tok123", s.accessToken)
        assertEquals("u1", s.userId)
        val req = dispatcher.find("POST", "/Users/AuthenticateByName")!!
        assertEquals(EmbyAuthorization.header(identity, null), req.headers["Authorization"])
        // Jellyfin 只发标准头，不发旧式 X-Emby-*
        assertNull(req.headers["X-Emby-Authorization"])
        val body = Json.parseToJsonElement(req.bodyText()).jsonObject
        assertEquals("demo", body["Username"]!!.jsonPrimitive.content)
        assertEquals("secret", body["Pw"]!!.jsonPrimitive.content)
    }

    @Test
    fun wrongPasswordIsUnauthorized() = runBlocking {
        val srv = connector().probeExact(base)
        try {
            connector().login(srv, "demo", "nope")
            fail()
        } catch (e: MediaException) {
            assertEquals(MediaErrorKind.Unauthorized, e.kind)
            assertEquals("用户名或密码错误", e.message)
        }
    }

    @Test
    fun embySendsLegacyHeadersToo() = runBlocking {
        kind = ServerKind.Emby
        version = "4.8.10.0"
        val s = session()
        val client = EmbyClient(s, identity, TestHttp.client)
        val views = client.userViews()
        assertEquals("v2", views.single().id)
        val req = dispatcher.find("GET", "/Users/u1/Views")!!
        assertEquals("tok123", req.headers["X-Emby-Token"])
        assertNotNull(req.headers["X-Emby-Authorization"])
        assertTrue(req.headers["Authorization"]!!.endsWith("""Token="tok123""""))
    }

    @Test
    fun quickConnectFlow() = runBlocking {
        val srv = connector().probeExact(base)
        val c = connector()
        assertTrue(c.isQuickConnectEnabled(srv))
        val state = c.initiateQuickConnect(srv)
        assertEquals("123456", state.code)
        val s = c.awaitQuickConnect(srv, state, intervalMillis = 10, timeoutMillis = 2000)
        assertEquals("qc-token", s!!.accessToken)
    }

    // ------------------------------------------------------------------ 浏览

    @Test
    fun modernJellyfinRoutes() = runBlocking {
        val client = EmbyClient(session(), identity, TestHttp.client)
        assertEquals("v1", client.userViews().single().id)
        assertEquals("u1", dispatcher.find("GET", "/UserViews")!!.url.queryParameter("userId"))

        val page = client.items(
            EmbyItemQuery(parentId = "v1", includeItemTypes = listOf(EmbyItemTypes.MOVIE), sortBy = listOf(EmbySortBy.DATE_CREATED), sortOrder = SortOrder.Descending, startIndex = 20, limit = 20, filters = listOf(ItemFilter.IsUnplayed)),
        )
        assertEquals(42, page.totalRecordCount)
        val item = page.items.single()
        assertEquals("The Boy in the Plastic Bubble", item.name)
        assertEquals(1976, item.productionYear)
        assertEquals("20009", item.providerId("Tmdb"))
        assertTrue(item.userData!!.isFavorite)
        val req = dispatcher.find("GET", "/Items")!!
        assertEquals("v1", req.url.queryParameter("parentId"))
        assertEquals("u1", req.url.queryParameter("userId"))
        assertEquals("20", req.url.queryParameter("startIndex"))
        assertEquals("Descending", req.url.queryParameter("sortOrder"))
        assertEquals("Movie", req.url.queryParameter("includeItemTypes"))
        assertEquals("IsUnplayed", req.url.queryParameter("filters"))
        // 令牌只在头里，不在 URL 里
        assertNull(req.url.queryParameter("ApiKey"))
        assertTrue(req.headers["Authorization"]!!.contains("Token=\"tok123\""))
    }

    @Test
    fun imageUrlBuilder() = runBlocking {
        val client = EmbyClient(session(), identity, TestHttp.client)
        val url = client.imageUrl("m1", EmbyImageType.Primary, ImageOptions(maxWidth = 400, tag = "p1"), withToken = true)
        assertTrue(url, url.startsWith("$base/Items/m1/Images/Primary?"))
        assertTrue(url, url.contains("maxWidth=400"))
        assertTrue(url, url.contains("tag=p1"))
        assertTrue(url, url.contains("ApiKey=tok123"))
    }

    // ------------------------------------------------------------------ 播放

    @Test
    fun playbackInfoDirectPlay() = runBlocking {
        val client = EmbyClient(session(), identity, TestHttp.client)
        val info = client.playbackInfo(PlaybackRequest("m1", startPositionMillis = 60_000, maxStreamingBitrate = 20_000_000))
        assertEquals("26928f3cb9444fffb3220fecc24c4f8c", info.playSessionId)
        assertEquals(2, info.versions.size)
        val req = dispatcher.find("POST", "/Items/m1/PlaybackInfo")!!
        val body = Json.parseToJsonElement(req.bodyText()).jsonObject
        assertEquals(600_000_000L, body["StartTimeTicks"]!!.jsonPrimitive.long)
        assertEquals(20_000_000L, body["MaxStreamingBitrate"]!!.jsonPrimitive.long)
        val profile = body["DeviceProfile"]!!.jsonObject
        assertEquals("hls", profile["TranscodingProfiles"]!!.jsonArray[0].jsonObject["Protocol"]!!.jsonPrimitive.content)

        // 默认版本：能直接播放的那个
        val preferred = info.preferred!!
        assertEquals(PlayMethod.DirectPlay, preferred.playMethod)
        assertEquals("edb39341c5039551a5157e51fe4a3364", preferred.source.id)
        assertTrue(preferred.label, preferred.label.startsWith("480P H.264"))

        val stream = client.resolve(info)
        assertEquals(PlayMethod.DirectPlay, stream.playMethod)
        assertTrue(stream.url, stream.url.startsWith("$base/Videos/m1/stream.mp4?static=true"))
        assertTrue(stream.url, stream.url.contains("mediaSourceId=edb39341c5039551a5157e51fe4a3364"))
        assertTrue(stream.url, stream.url.contains("ApiKey=tok123"))
        assertFalse(stream.url, stream.url.contains("api_key"))
        assertEquals("video/mp4", stream.mimeType)
        assertEquals(1, stream.defaultAudioIndex)
        assertNull(stream.defaultSubtitleIndex)
        // 外挂字幕给出可直接加载的地址
        val sub = stream.subtitles.single()
        assertEquals("External", sub.delivery)
        assertTrue(sub.url!!, sub.url.endsWith("/Videos/m1/edb39341c5039551a5157e51fe4a3364/Subtitles/2/Stream.srt?ApiKey=tok123"))
        assertEquals("application/x-subrip", sub.mimeType)
    }

    @Test
    fun transcodeVersionUsesServerUrlWithToken() = runBlocking {
        val client = EmbyClient(session(), identity, TestHttp.client)
        val info = client.playbackInfo(PlaybackRequest("m1"))
        val transcode = info.versions.first { it.playMethod == PlayMethod.Transcode }
        val stream = client.resolve(info, transcode)
        assertTrue(stream.isHls)
        assertEquals("application/x-mpegURL", stream.mimeType)
        assertTrue(stream.url, stream.url.startsWith("$base/videos/m2/master.m3u8?"))
        // 服务端地址里只有旧名字 api_key 时，仍补上新版本要的 ApiKey
        assertTrue(stream.url, stream.url.contains("ApiKey=tok123"))
    }

    @Test
    fun progressReportsCarryPlaySessionId() = runBlocking {
        val client = EmbyClient(session(), identity, TestHttp.client)
        val stream = client.play(PlaybackRequest("m1"))
        client.reportPlaybackStart(stream, 0)
        client.reportPlaybackProgress(stream, 90_000, isPaused = true)
        client.reportPlaybackStopped(stream, 120_000)
        for (path in listOf("/Sessions/Playing", "/Sessions/Playing/Progress", "/Sessions/Playing/Stopped")) {
            val body = Json.parseToJsonElement(dispatcher.find("POST", path)!!.bodyText()).jsonObject
            assertEquals(path, "26928f3cb9444fffb3220fecc24c4f8c", body["PlaySessionId"]!!.jsonPrimitive.content)
            assertEquals(path, "m1", body["ItemId"]!!.jsonPrimitive.content)
        }
        val progress = Json.parseToJsonElement(dispatcher.find("POST", "/Sessions/Playing/Progress")!!.bodyText()).jsonObject
        assertEquals(900_000_000L, progress["PositionTicks"]!!.jsonPrimitive.long)
        assertEquals("true", progress["IsPaused"]!!.jsonPrimitive.content)
        assertEquals("DirectPlay", progress["PlayMethod"]!!.jsonPrimitive.content)
        val stopped = Json.parseToJsonElement(dispatcher.find("POST", "/Sessions/Playing/Stopped")!!.bodyText()).jsonObject
        assertEquals(1_200_000_000L, stopped["PositionTicks"]!!.jsonPrimitive.long)
    }

    @Test
    fun markPlayedUsesVersionSpecificRoute() = runBlocking {
        val modern = EmbyClient(session(), identity, TestHttp.client)
        assertEquals(true, modern.setPlayed("m1", true)?.played)
        assertNotNull(dispatcher.find("POST", "/UserPlayedItems/m1"))
        version = "10.8.13"
        val legacy = EmbyClient(session(), identity, TestHttp.client)
        assertFalse(legacy.server.usesModernJellyfinApi)
        legacy.setPlayed("m1", true)
        assertNotNull(dispatcher.find("POST", "/Users/u1/PlayedItems/m1"))
    }

    // ------------------------------------------------------------------ 纯函数

    @Test
    fun withTokenOnlyChecksSameName() {
        assertEquals("http://h/a.m3u8?x=1&ApiKey=t", EmbyPlayback.withToken("http://h/a.m3u8?x=1", "ApiKey", "t"))
        assertEquals("http://h/a.m3u8?api_key=t&ApiKey=t", EmbyPlayback.withToken("http://h/a.m3u8?api_key=t", "ApiKey", "t"))
        assertEquals("http://h/a.m3u8?ApiKey=t", EmbyPlayback.withToken("http://h/a.m3u8?ApiKey=t", "ApiKey", "t"))
        assertEquals("http://h/a?api_key=a%2Bb", EmbyPlayback.withToken("http://h/a", "api_key", "a+b"))
    }

    @Test
    fun labelsAndTicks() {
        assertEquals("4K", EmbyPlayback.resolutionLabel(3840, 1606))
        assertEquals("1080P", EmbyPlayback.resolutionLabel(1920, 800))
        assertEquals("22 Mbps", EmbyPlayback.formatBitrate(21_600_000))
        assertEquals("mp4", EmbyPlayback.containerExtension("mov,mp4,m4a,3gp,3g2,mj2"))
        assertEquals("mkv", EmbyPlayback.containerExtension("mkv"))
        assertEquals(60_000L, EmbyTicks.toMillis(600_000_000))
        assertEquals("srt", EmbyPlayback.subtitleFormat("subrip"))
        assertEquals("vtt", EmbyPlayback.subtitleFormat("webvtt"))
    }

    @Test
    fun deviceProfileDeclaresHdrOnlyForJellyfin() {
        val caps = PlaybackCapabilities(supportsHdr10 = true)
        val jf = DeviceProfiles.exoPlayer(caps, ServerKind.Jellyfin).toString()
        val emby = DeviceProfiles.exoPlayer(caps, ServerKind.Emby).toString()
        assertTrue(jf.contains("VideoRangeType"))
        assertTrue(jf.contains("HDR10"))
        assertFalse(emby.contains("VideoRangeType"))
        assertEquals(listOf("SDR", "DOVIWithSDR"), DeviceProfiles.videoRangeTypes(PlaybackCapabilities()))
    }

    @Test
    fun discoveryReplyParsing() {
        val sender = InetAddress.getByName("192.168.1.20")
        val jf = EmbyDiscovery.parseReply("""{"Address":"http://192.168.1.20:8096/","Id":"abc","Name":"NAS","EndpointAddress":null}""", sender, ServerKind.Jellyfin)!!
        assertEquals("http://192.168.1.20:8096", jf.address)
        assertEquals("NAS", jf.name)
        assertEquals(ServerKind.Jellyfin, jf.kind)
        // 没有地址时用来源 IP
        val bare = EmbyDiscovery.parseReply("""{"Id":"e1","Name":"Emby"}""", sender, ServerKind.Emby)!!
        assertEquals("http://192.168.1.20:8096", bare.address)
        // 自己的广播被回环收到时忽略
        assertNull(EmbyDiscovery.parseReply("who is JellyfinServer?", sender, ServerKind.Jellyfin))
    }

    companion object {
        /** 取自 demo.jellyfin.org（12.x）真实响应，删减字段，另加一个转码版本和外挂字幕。 */
        private val PLAYBACK_INFO = """
            {"MediaSources":[
              {"Protocol":"File","Id":"edb39341c5039551a5157e51fe4a3364","Path":"/media/Movies/The Boy in the Plastic Bubble (1976).mp4",
               "Type":"Default","Container":"mov,mp4,m4a,3gp,3g2,mj2","Size":580255636,"Name":"The Boy in the Plastic Bubble (1976)",
               "IsRemote":false,"ETag":"d8c6e3318f153dc7d2f4b0760b63352c","RunTimeTicks":55842000000,
               "SupportsTranscoding":true,"SupportsDirectStream":true,"SupportsDirectPlay":true,"IsInfiniteStream":false,
               "RequiresOpening":false,"RequiresClosing":false,"TranscodingSubProtocol":"http","Bitrate":831282,
               "DefaultAudioStreamIndex":1,"DefaultSubtitleStreamIndex":-1,
               "MediaStreams":[
                 {"Codec":"h264","Language":"und","DisplayTitle":"480p H264 SDR","Index":0,"Type":"Video","IsDefault":true,"Height":480,"Width":640,
                  "BitRate":697509,"VideoRange":"SDR","VideoRangeType":"SDR","Profile":"Constrained Baseline"},
                 {"Codec":"aac","Language":"und","DisplayTitle":"AAC - Stereo - Default","Index":1,"Type":"Audio","IsDefault":true,"Channels":2},
                 {"Codec":"subrip","Language":"chi","DisplayTitle":"Chinese - SUBRIP - External","Index":2,"Type":"Subtitle","IsExternal":true,
                  "IsTextSubtitleStream":true,"SupportsExternalStream":true}
               ]},
              {"Protocol":"File","Id":"m2src","Container":"mkv","Name":"4K HDR","SupportsDirectPlay":false,"SupportsDirectStream":false,"SupportsTranscoding":true,
               "TranscodingUrl":"/videos/m2/master.m3u8?DeviceId=dev-1&MediaSourceId=m2src&api_key=tok123","TranscodingSubProtocol":"hls","TranscodingContainer":"ts",
               "MediaStreams":[{"Codec":"hevc","Index":0,"Type":"Video","Height":2160,"Width":3840,"VideoRangeType":"DOVI"}]}
            ],"PlaySessionId":"26928f3cb9444fffb3220fecc24c4f8c"}
        """.trimIndent()
    }
}
