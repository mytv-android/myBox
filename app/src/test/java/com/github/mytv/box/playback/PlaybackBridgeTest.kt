package com.github.mytv.box.playback

import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class PlaybackBridgeTest {
    private open class Player : PlaybackControl {
        var played = 0
        override fun play() {
            played++
        }

        override fun pause() = Unit
        override fun stop() = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun seekBy(deltaMs: Long) = Unit
        override fun next() = false
        override fun previous() = false
        override fun showPanel(panel: PlaybackPanel) = false
    }

    @Test
    fun `没有播放页时什么都不做`() {
        val bridge = PlaybackBridge { it.run() }
        assertNull(bridge.current())
        assertNull(bridge.call { it.play(); true })
    }

    @Test
    fun `命令切到主线程执行并拿到结果`() {
        val main = Executors.newSingleThreadExecutor { r -> Thread(r, "main") }
        try {
            val bridge = PlaybackBridge { main.execute(it) }
            val player = object : Player() {
                var thread: String? = null
                override fun next(): Boolean {
                    thread = Thread.currentThread().name
                    return true
                }
            }
            bridge.attach(player, MutableStateFlow(PlaybackInfo(title = "a")))
            assertEquals(true, bridge.call { it.next() })
            assertEquals("main", player.thread)
        } finally {
            main.shutdown()
            main.awaitTermination(1, TimeUnit.SECONDS)
        }
    }

    @Test
    fun `主线程不响应时超时返回 null`() {
        val bridge = PlaybackBridge { /* 丢掉，模拟主线程卡住 */ }
        bridge.attach(Player(), MutableStateFlow(PlaybackInfo(title = "a")))
        val start = System.nanoTime()
        assertNull(bridge.call(timeoutMs = 50) { it.play(); true })
        assertTrue(System.nanoTime() - start >= TimeUnit.MILLISECONDS.toNanos(45))
    }

    @Test
    fun `后登记的覆盖先登记的，离开时只注销自己`() {
        val bridge = PlaybackBridge { it.run() }
        val first = Player()
        val second = Player()
        val s1 = bridge.attach(first, MutableStateFlow(PlaybackInfo(title = "第一部")))
        val s2 = bridge.attach(second, MutableStateFlow(PlaybackInfo(title = "第二部")))
        assertTrue(s2.id > s1.id)
        // 旧播放页晚一步离开，不能把新的注销掉
        bridge.detach(s1)
        assertSame(s2, bridge.session.value)
        bridge.call { it.play(); true }
        assertEquals(0, first.played)
        assertEquals(1, second.played)

        bridge.detach(s2)
        assertNull(bridge.session.value)
        assertEquals("第二部", bridge.last.value?.title)
    }

    @Test
    fun `排队期间换了播放页，不对新的执行旧命令`() {
        val queued = java.util.concurrent.CopyOnWriteArrayList<Runnable>()
        val bridge = PlaybackBridge { queued += it }
        val old = Player()
        bridge.attach(old, MutableStateFlow(PlaybackInfo(title = "a")))
        val t = Thread { bridge.call(timeoutMs = 2_000) { it.play(); true } }
        t.start()
        while (queued.isEmpty()) Thread.sleep(5)
        val fresh = Player()
        bridge.attach(fresh, MutableStateFlow(PlaybackInfo(title = "b")))
        queued.single().run()
        t.join()
        assertEquals(0, old.played)
        assertEquals(0, fresh.played)
    }

    @Test
    fun `完整标题只在多集时带集名`() {
        assertEquals("长夜将尽 第 7 集", PlaybackInfo(title = "长夜将尽", episodeName = "第 7 集", episodeCount = 12).fullTitle)
        assertEquals("电影", PlaybackInfo(title = "电影", episodeName = "正片", episodeCount = 1).fullTitle)
    }
}
