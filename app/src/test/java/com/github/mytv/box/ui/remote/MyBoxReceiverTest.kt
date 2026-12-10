package com.github.mytv.box.ui.remote

import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.playback.PlaybackBridge
import com.github.mytv.box.playback.PlaybackControl
import com.github.mytv.box.playback.PlaybackInfo
import com.github.mytv.box.playback.PlaybackPanel
import com.github.mytv.box.remote.control.RemoteCommands
import com.github.mytv.box.remote.control.RemoteKey
import com.github.mytv.box.remote.control.RemoteResult
import com.github.mytv.box.remote.control.RemoteSender
import com.github.mytv.box.remote.control.VodPush
import com.github.mytv.box.ui.navigation.SearchQueryRoute
import com.github.mytv.box.ui.navigation.UrlPlayerRoute
import com.github.mytv.box.ui.navigation.VodPlayerRoute
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MyBoxReceiverTest {
    private class FakeHost : ReceiverHost {
        override var config = RemoteConfig(loaded = true)
        override var isTv = true
        var sites = setOf("gy")
        var configured = true
        var time = 1_000L
        val logs = mutableListOf<ReceivedEntry>()
        val shown = mutableListOf<Incoming>()
        val opened = mutableListOf<NavKey>()
        val applied = mutableListOf<ConfigChange>()
        val keys = mutableListOf<RemoteKey>()
        var homes = 0
        var keyDelivered = true

        override fun siteExists(siteKey: String) = siteKey in sites
        override fun hasConfig() = configured
        override fun now() = time
        override fun log(entry: ReceivedEntry) {
            logs += entry
        }

        override fun show(incoming: Incoming) {
            shown += incoming
        }

        override fun navigate(target: NavKey) {
            opened += target
        }

        override fun home() {
            homes++
        }

        override fun apply(change: ConfigChange) {
            applied += change
        }

        override fun key(key: RemoteKey): Boolean {
            keys += key
            return keyDelivered
        }
    }

    private class FakePlayer : PlaybackControl {
        val calls = mutableListOf<String>()
        var hasNext = true
        override fun play() {
            calls += "play"
        }

        override fun pause() {
            calls += "pause"
        }

        override fun stop() {
            calls += "stop"
        }

        override fun seekTo(positionMs: Long) {
            calls += "seekTo $positionMs"
        }

        override fun seekBy(deltaMs: Long) {
            calls += "seekBy $deltaMs"
        }

        override fun next(): Boolean = hasNext.also { calls += "next" }
        override fun previous(): Boolean = false.also { calls += "previous" }
        override fun showPanel(panel: PlaybackPanel): Boolean = true.also { calls += "panel $panel" }
    }

    private val host = FakeHost()
    private val bridge = PlaybackBridge { it.run() }
    private val receiver = MyBoxReceiver(host, bridge)
    private val phone = RemoteSender("192.168.1.20", name = "林的手机")

    private fun startPlaying(playing: Boolean = true): FakePlayer {
        val player = FakePlayer()
        bridge.attach(player, MutableStateFlow(PlaybackInfo(title = "长夜将尽", playing = playing, episodeCount = 12, episodeIndex = 3)))
        return player
    }

    @Test
    fun `搜索词直接打开搜索并记一条`() {
        assertEquals(RemoteResult.OK, receiver.onSearch("长夜将尽", phone))
        assertEquals(listOf<NavKey>(SearchQueryRoute("长夜将尽")), host.opened)
        assertEquals("林的手机 发来搜索词「长夜将尽」", host.logs.single().text)
    }

    @Test
    fun `收到推送时先询问：电视上浮出卡片，8 秒后自动播放`() {
        val r = receiver.onPush("https://cdn.example.com/a/movie.mp4", mapOf("Referer" to "x"), phone)
        assertTrue(r.handled)
        assertTrue(host.opened.isEmpty())
        val card = host.shown.single() as Incoming.Play
        assertTrue(card.autoPlay)
        assertEquals("林的手机", card.from)
        assertEquals("movie", card.request.title)
        assertEquals("等待确认", host.logs.single().status)
        assertEquals("https://cdn.example.com/a/movie.mp4|Referer=x", host.logs.single().payload)
    }

    @Test
    fun `手机上收到推送不自动播放`() {
        host.isTv = false
        receiver.onPush("https://cdn.example.com/a/movie.mp4", emptyMap(), phone)
        assertFalse((host.shown.single() as Incoming.Play).autoPlay)
    }

    @Test
    fun `关掉先询问后直接播放`() {
        host.config = host.config.copy(askBeforePlay = false)
        receiver.onPush("https://cdn.example.com/a/movie.mp4", emptyMap(), phone)
        assertTrue(host.shown.isEmpty())
        assertTrue(host.opened.single() is UrlPlayerRoute)
        assertEquals("林的手机 推送了播放链接，已开始播放", host.logs.single().text)
    }

    @Test
    fun `整部片：有站点打开点播播放页，没有站点按片名搜索`() {
        host.config = host.config.copy(askBeforePlay = false)
        val push = VodPush(siteKey = "gy", vodId = "42", vodName = "长夜将尽", flag = "量子", episodeIndex = 6, positionMs = 1_000)
        receiver.onVod(push, phone)
        assertEquals(VodPlayerRoute("gy", "42", "长夜将尽", null, "量子", 6, 1_000), host.opened.last())
        receiver.onVod(push.copy(siteKey = "other"), phone)
        assertEquals(SearchQueryRoute("长夜将尽"), host.opened.last())
    }

    @Test
    fun `换配置前在电视上确认`() {
        val r = receiver.onApi("https://cfg.example.com/tv.json", phone)
        assertTrue(r.handled)
        assertEquals("已发到电视，等电视上确认", r.message)
        assertTrue(host.applied.isEmpty())
        val confirm = host.shown.single() as Incoming.Confirm
        assertEquals(ConfigChange(ConfigKind.Vod, "https://cfg.example.com/tv.json"), confirm.change)
        assertEquals("点播配置换成「tv」，等待确认", host.logs.single().text)
    }

    @Test
    fun `还没有配置的新电视直接用推来的点播配置`() {
        host.configured = false
        receiver.onApi("https://cfg.example.com/tv.json", phone)
        assertTrue(host.shown.isEmpty())
        assertEquals(ConfigChange(ConfigKind.Vod, "https://cfg.example.com/tv.json"), host.applied.single())
        assertEquals("已生效", host.logs.single().status)
        // 直播源仍然要确认
        receiver.onLiveApi("https://live.example.com/iptv.m3u", phone)
        assertEquals(ConfigKind.Live, (host.shown.single() as Incoming.Confirm).change.kind)
    }

    @Test
    fun `关掉确认后直播源、弹幕源直接生效`() {
        host.config = host.config.copy(confirmConfig = false)
        receiver.onLiveApi("https://live.example.com/iptv.m3u", phone)
        receiver.onDanmuApi("https://dm.example.com/api", phone)
        assertEquals(listOf(ConfigKind.Live, ConfigKind.Danmaku), host.applied.map { it.kind })
        assertEquals("弹幕源已生效", host.logs.last().text)
    }

    @Test
    fun `方向键送进界面，主页键回首页`() {
        assertEquals(RemoteResult.OK, receiver.onKey(RemoteKey.UP, phone))
        assertEquals(listOf(RemoteKey.UP), host.keys)
        receiver.onKey(RemoteKey.HOME, phone)
        assertEquals(1, host.homes)
        host.keyDelivered = false
        val r = receiver.onKey(RemoteKey.OK, phone)
        assertFalse(r.handled)
        assertEquals("电视上的 myBox 不在前台", r.message)
    }

    @Test
    fun `媒体键在播放时交给播放器`() {
        val player = startPlaying(playing = true)
        receiver.onKey(RemoteKey.PLAY_PAUSE, phone)
        receiver.onKey(RemoteKey.FAST_FORWARD, phone)
        assertEquals(listOf("pause", "seekBy 10000"), player.calls)
        assertTrue(host.keys.isEmpty())
    }

    @Test
    fun `没有在播放时媒体键当普通按键`() {
        receiver.onKey(RemoteKey.PLAY_PAUSE, phone)
        assertEquals(listOf(RemoteKey.PLAY_PAUSE), host.keys)
    }

    @Test
    fun `播放控制`() {
        val player = startPlaying(playing = false)
        assertEquals(RemoteResult.OK, receiver.onControl(RemoteCommands.TOGGLE, null, phone))
        assertEquals(RemoteResult.OK, receiver.onControl(RemoteCommands.SEEK, -5, phone))
        assertEquals(RemoteResult.OK, receiver.onControl(RemoteCommands.EPISODES, null, phone))
        assertEquals(RemoteResult.OK, receiver.onControl(RemoteCommands.NEXT, null, phone))
        assertEquals(listOf("play", "seekTo 0", "panel Episodes", "next"), player.calls)
        player.hasNext = false
        assertEquals("已经是最后一集", receiver.onControl(RemoteCommands.NEXT, null, phone).message)
        assertEquals("已经是第一集", receiver.onControl(RemoteCommands.PREVIOUS, null, phone).message)
        assertEquals("不支持的操作：fly", receiver.onControl("fly", null, phone).message)
    }

    @Test
    fun `没有在播放时控制回明确的原因`() {
        val r = receiver.onControl(RemoteCommands.PAUSE, null, phone)
        assertFalse(r.handled)
        assertEquals("电视上没有在播放", r.message)
        assertNull(receiver.nowPlaying())
    }

    @Test
    fun `正在播放`() {
        startPlaying()
        val n = receiver.nowPlaying()!!
        assertEquals("长夜将尽", n.title)
        assertEquals(3, n.episodeIndex)
    }

    @Test
    fun `最近收到里再来一次`() {
        host.config = host.config.copy(askBeforePlay = true)
        receiver.onPush("https://cdn.example.com/a/movie.mp4", mapOf("Referer" to "x"), phone)
        val push = MyBoxReceiver.replay(host.logs.last()) { true } as UrlPlayerRoute
        assertEquals(mapOf("Referer" to "x"), push.headers)

        receiver.onVod(VodPush(siteKey = "gy", vodId = "42", vodName = "长夜将尽", flag = "量子"), phone)
        assertTrue(MyBoxReceiver.replay(host.logs.last()) { true } is VodPlayerRoute)
        assertEquals(SearchQueryRoute("长夜将尽"), MyBoxReceiver.replay(host.logs.last()) { false })

        receiver.onLiveApi("https://live.example.com/iptv.m3u", phone)
        assertNull(MyBoxReceiver.replay(host.logs.last()) { true })
        assertEquals(ConfigChange(ConfigKind.Live, "https://live.example.com/iptv.m3u"), MyBoxReceiver.replayConfig(host.logs.last()))

        receiver.onSearch("长夜", phone)
        assertTrue(MyBoxReceiver.canReplay(host.logs.last()))
        assertEquals(SearchQueryRoute("长夜"), MyBoxReceiver.replay(host.logs.last()) { true })

        val file = ReceivedEntry(9, ReceivedKind.File, "192.168.1.20", "tv.json", payload = "/sdcard/myBox/tv.json")
        assertEquals(ConfigChange(ConfigKind.Vod, "file:///sdcard/myBox/tv.json"), MyBoxReceiver.replayConfig(file))
        assertTrue(MyBoxReceiver.canReplay(file))
        assertFalse(MyBoxReceiver.canReplay(file.copy(content = "movie.mp4", payload = "/sdcard/myBox/movie.mp4")))
    }

    @Test
    fun `每条记录的 id 不重复`() {
        receiver.onSearch("a", phone)
        receiver.onSearch("b", phone)
        assertEquals(2, host.logs.map { it.id }.toSet().size)
    }
}
