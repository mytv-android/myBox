package com.github.mytv.box.ui.remote

import android.view.KeyEvent
import com.github.mytv.box.data.LiveApiRepository
import com.github.mytv.box.playback.PlaybackInfo
import com.github.mytv.box.remote.control.DeviceInfo
import com.github.mytv.box.remote.control.RemoteDevice
import com.github.mytv.box.remote.control.RemoteKey
import com.github.mytv.box.remote.dlna.TransportState
import com.github.mytv.box.ui.cast.CastManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteLogicTest {

    @Test
    fun `最近收到按 id 更新状态，新的排最前，有上限`() {
        val a = ReceivedEntry(1, ReceivedKind.Push, "手机", "a", "等待确认")
        val b = ReceivedEntry(2, ReceivedKind.Search, "手机", "b")
        var list = RemoteLog.put(emptyList(), a, 2)
        list = RemoteLog.put(list, b, 2)
        assertEquals(listOf(2L, 1L), list.map { it.id })
        list = RemoteLog.put(list, a.copy(status = "已开始播放"), 2)
        assertEquals(listOf(2L, 1L), list.map { it.id })
        assertEquals("手机 推送了播放链接，已开始播放", list[1].text)
        list = RemoteLog.put(list, ReceivedEntry(3, ReceivedKind.File, "手机", "tv.json"), 2)
        assertEquals(listOf(3L, 2L), list.map { it.id })
        assertEquals("收到文件 tv.json", list[0].text)
    }

    @Test
    fun `最近推送同一内容不重复`() {
        val s = SentPush("search", "长夜将尽", "长夜将尽", time = 1)
        var list = RemoteLog.putSent(emptyList(), s, 10)
        list = RemoteLog.putSent(list, SentPush("api", "u", "tv", time = 2), 10)
        list = RemoteLog.putSent(list, s.copy(time = 3), 10)
        assertEquals(listOf("search", "api"), list.map { it.kind })
        assertEquals(3L, list[0].time)
        assertEquals("搜索", list[0].kindLabel)
        assertEquals("点播配置", list[1].kindLabel)
    }

    @Test
    fun `以前连过的电视：没报名字时保留以前的名字`() {
        val tv = KnownDevice("192.168.1.8", 9978, name = "客厅电视", app = "myBox", lastSeen = 1)
        var list = KnownDevices.merge(emptyList(), tv)
        list = KnownDevices.merge(list, KnownDevice("192.168.1.9", lastSeen = 2))
        list = KnownDevices.merge(list, KnownDevice("192.168.1.8", 9978, lastSeen = 3))
        assertEquals(listOf("192.168.1.8:9978", "192.168.1.9:9978"), list.map { it.address })
        assertEquals("客厅电视", list[0].name)
        assertTrue(list[0].isMyBox)
        assertEquals(3L, list[0].lastSeen)
        assertEquals("192.168.1.9", list[1].displayName)
        val many = (1..20).fold(emptyList<KnownDevice>()) { acc, i -> KnownDevices.merge(acc, KnownDevice("10.0.0.$i")) }
        assertEquals(12, many.size)
        assertEquals("10.0.0.20", many[0].host)
    }

    @Test
    fun `设备说明`() {
        val box = RemoteDevice("192.168.1.8", 9978, DeviceInfo(name = "客厅电视", id = "x", version = "1.0", versionCode = 128, port = 9978))
        assertEquals("myBox 1.0（128），192.168.1.8:9978", KnownDevices.describe(box))
        assertEquals("TVBox 类应用，端口 9978", KnownDevices.describe(RemoteDevice("192.168.1.9", 9978, null)))
        val known = KnownDevice.of(box, now = 5)
        assertEquals("客厅电视", known.name)
        assertEquals("客厅电视", known.toDevice().info?.name)
        assertNull(KnownDevice("192.168.1.9").toDevice().info)
    }

    @Test
    fun `DLNA 渲染端回报的状态`() {
        val base = PlaybackInfo(title = "a", ready = true)
        assertEquals(TransportState.PLAYING, DlnaStates.of(base.copy(playing = true)))
        assertEquals(TransportState.PAUSED_PLAYBACK, DlnaStates.of(base))
        assertEquals(TransportState.TRANSITIONING, DlnaStates.of(base.copy(buffering = true)))
        assertEquals(TransportState.TRANSITIONING, DlnaStates.of(base.copy(ready = false)))
        assertEquals(TransportState.STOPPED, DlnaStates.of(base.copy(ended = true, playing = true)))
        assertTrue(DlnaStates.isCast(base.copy(sourceUrl = "http://a/x.mp4"), "http://a/x.mp4"))
        assertTrue(DlnaStates.isCast(base.copy(url = "http://a/x.mp4"), "http://a/x.mp4"))
        assertFalse(DlnaStates.isCast(base.copy(url = "http://a/y.mp4"), "http://a/x.mp4"))
        assertFalse(DlnaStates.isCast(base, null))
    }

    @Test
    fun `遥控键对应系统按键码，各不相同`() {
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, RemoteKeys.keyCode(RemoteKey.OK))
        assertEquals(KeyEvent.KEYCODE_BACK, RemoteKeys.keyCode(RemoteKey.BACK))
        assertEquals(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, RemoteKeys.keyCode(RemoteKey.PLAY_PAUSE))
        assertEquals(RemoteKey.entries.size, RemoteKey.entries.map(RemoteKeys::keyCode).toSet().size)
    }

    @Test
    fun `推来的直播源名字`() {
        assertEquals("iptv", LiveApiRepository.nameOf("https://live.example.com/tv/iptv.m3u?t=1"))
        assertEquals("live.example.com", LiveApiRepository.nameOf("https://live.example.com/"))
        assertEquals("example.com", LiveApiRepository.nameOf("https://www.example.com"))
    }

    @Test
    fun `投屏时告诉渲染器的类型`() {
        assertEquals("application/x-mpegURL", CastManager.mimeOf("http://a/b/index.m3u8?x=1"))
        assertEquals("video/mp4", CastManager.mimeOf("http://a/b.MP4"))
        assertEquals("video/x-matroska", CastManager.mimeOf("http://a/b.mkv#t"))
        assertNull(CastManager.mimeOf("http://a/play?id=1"))
    }
}
