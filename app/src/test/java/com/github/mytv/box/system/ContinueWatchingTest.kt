package com.github.mytv.box.system

import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.github.mytv.box.data.db.VodRecord
import com.github.mytv.box.vod.db.VodPref
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 系统入口的「继续观看」规则：选哪几部、文字怎么写、点开的地址。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ContinueWatchingTest {
    private fun rec(
        id: String,
        time: Long,
        pos: Long = 10 * 60_000L,
        dur: Long = 45 * 60_000L,
        site: String = "site1",
        name: String = "片子$id",
        ep: Int = 0,
        epName: String = "",
        pic: String? = "https://img.example/$id.jpg",
        flag: String = "线路一",
    ) = VodRecord(
        sourceKey = site, vodId = id, updateTime = time, vodName = name, vodPic = pic,
        flag = flag, episodeIndex = ep, episodeName = epName, positionMs = pos, durationMs = dur,
    )

    // ---- 选哪几部 ----

    @Test
    fun `select drops finished records and keeps newest first`() {
        val records = listOf(
            rec("a", time = 100),
            rec("b", time = 300, pos = 44 * 60_000L), // 剩 1 分钟：看完了
            rec("c", time = 200),
            rec("d", time = 400),
        )
        val picked = ContinueWatching.select(records, emptyMap(), ContinueWatching.WIDGET_COUNT)
        assertEquals(listOf("d", "c"), picked.map { it.vodId })
    }

    @Test
    fun `select respects hidden time but brings back records watched after hiding`() {
        val records = listOf(rec("a", time = 500), rec("b", time = 400), rec("c", time = 300), rec("d", time = 200))
        val hidden = ContinueWatching.hiddenMap(
            listOf(
                VodPref("site1", "a", hiddenAt = 500), // 移出时间 = 更新时间：算移出
                VodPref("site1", "b", hiddenAt = 350), // 移出之后又看过：重新出现
                VodPref("other", "c", hiddenAt = 9_999), // 别的站点的同 id：不影响
            ),
        )
        val picked = ContinueWatching.select(records, hidden, 10)
        assertEquals(listOf("b", "c", "d"), picked.map { it.vodId })
    }

    @Test
    fun `select keeps records without known duration and honours limit`() {
        val records = (1..15).map { rec("v$it", time = it.toLong(), dur = 0, pos = 0) }
        val picked = ContinueWatching.select(records, emptyMap(), ContinueWatching.WATCH_NEXT_COUNT)
        assertEquals(10, picked.size)
        assertEquals("v15", picked.first().vodId)
        assertTrue(ContinueWatching.select(emptyList(), emptyMap(), 2).isEmpty())
    }

    // ---- 文字 ----

    @Test
    fun `remaining time is written in minutes and hours`() {
        assertEquals("剩 28 分", ContinueWatching.formatRemaining(28 * 60_000L))
        assertEquals("剩 28 分", ContinueWatching.formatRemaining(28 * 60_000L + 20_000))
        assertEquals("剩 29 分", ContinueWatching.formatRemaining(28 * 60_000L + 40_000))
        assertEquals("剩 1 小时 3 分", ContinueWatching.formatRemaining(63 * 60_000L))
        assertEquals("剩 2 小时", ContinueWatching.formatRemaining(120 * 60_000L))
        assertEquals("剩 1 分", ContinueWatching.formatRemaining(45_000))
        assertEquals("剩不到 1 分", ContinueWatching.formatRemaining(10_000))
        assertEquals("剩不到 1 分", ContinueWatching.formatRemaining(-5))
    }

    @Test
    fun `remaining text falls back to position or nothing`() {
        assertEquals("剩 35 分", ContinueWatching.remainingText(rec("a", 1)))
        assertEquals("看到 12:05", ContinueWatching.remainingText(rec("a", 1, pos = 725_000, dur = 0)))
        assertNull(ContinueWatching.remainingText(rec("a", 1, pos = 0, dur = 0)))
    }

    @Test
    fun `episode label only when it means something`() {
        assertEquals("第 3 集", ContinueWatching.episodeLabel(rec("a", 1, ep = 2, epName = "第03集")))
        assertEquals("第 3 集", ContinueWatching.episodeLabel(rec("a", 1, ep = 2, epName = "03")))
        assertEquals("第 12 集", ContinueWatching.episodeLabel(rec("a", 1, ep = 11, epName = "EP12")))
        assertEquals("第 5 期", ContinueWatching.episodeLabel(rec("a", 1, ep = 4, epName = "第5期 嘉宾")))
        assertEquals("第 7 话", ContinueWatching.episodeLabel(rec("a", 1, ep = 6, epName = "第七話").copy(episodeName = "第 7 話")))
        // 名字没给：按序号
        assertEquals("第 4 集", ContinueWatching.episodeLabel(rec("a", 1, ep = 3)))
        // 电影：「正片」「HD」或与片名相同，在第一集时不显示
        assertNull(ContinueWatching.episodeLabel(rec("a", 1, ep = 0)))
        assertNull(ContinueWatching.episodeLabel(rec("a", 1, ep = 0, epName = "正片")))
        assertNull(ContinueWatching.episodeLabel(rec("a", 1, ep = 0, epName = "HD")))
        assertNull(ContinueWatching.episodeLabel(rec("a", 1, ep = 0, name = "北纬零度", epName = "北纬零度")))
        assertEquals("第 2 集", ContinueWatching.episodeLabel(rec("a", 1, ep = 1, epName = "HD")))
        // 其它名字原样显示，太长时截断
        assertEquals("上", ContinueWatching.episodeLabel(rec("a", 1, ep = 0, epName = "上")))
        assertEquals("这是一个非常非常非常长的选集名…", ContinueWatching.episodeLabel(rec("a", 1, epName = "这是一个非常非常非常长的选集名字而且还没完")))
    }

    @Test
    fun `subtitle joins episode and remaining time`() {
        assertEquals("第 3 集 · 剩 28 分", ContinueWatching.subtitle(rec("a", 1, ep = 2, pos = 17 * 60_000L, dur = 45 * 60_000L)))
        assertEquals("剩 1 小时 3 分", ContinueWatching.subtitle(rec("a", 1, pos = 30 * 60_000L, dur = 93 * 60_000L)))
        assertEquals("接着看", ContinueWatching.subtitle(rec("a", 1, pos = 0, dur = 0)))
    }

    @Test
    fun `progress is per mille or hidden`() {
        assertEquals(400, ContinueWatching.progress(rec("a", 1, pos = 40, dur = 100)))
        assertEquals(1000, ContinueWatching.progress(rec("a", 1, pos = 150, dur = 100)))
        assertEquals(-1, ContinueWatching.progress(rec("a", 1, pos = 40, dur = 0)))
    }

    @Test
    fun `shortcut labels fit the launcher`() {
        val r = rec("a", 1, name = "霓虹不眠", ep = 2)
        assertEquals("继续看「霓虹不眠」", ContinueWatching.shortcutShortLabel(r))
        assertEquals("继续看「霓虹不眠」 第 3 集", ContinueWatching.shortcutLongLabel(r))
        val long = rec("a", 1, name = "一部名字特别特别特别特别特别特别长的电视剧", ep = 0)
        assertEquals("继续看「一部名字特别特…」", ContinueWatching.shortcutShortLabel(long))
        assertTrue(ContinueWatching.shortcutLongLabel(long).length <= 25)
        assertTrue(ContinueWatching.shortcutLongLabel(long).endsWith("…」"))
    }

    @Test
    fun `signatures ignore progress but not episode`() {
        val a = rec("a", 1, pos = 1_000, ep = 2)
        assertEquals(ContinueWatching.shortcutSignature(a), ContinueWatching.shortcutSignature(a.copy(positionMs = 9_000, updateTime = 9)))
        assertNotEquals(ContinueWatching.shortcutSignature(a), ContinueWatching.shortcutSignature(a.copy(episodeIndex = 3)))
        assertNotEquals(ContinueWatching.shortcutSignature(a), ContinueWatching.shortcutSignature(a.copy(vodName = "改名")))
        assertNull(ContinueWatching.shortcutSignature(null))
        assertEquals(
            ContinueWatching.displaySignature(listOf(a)),
            ContinueWatching.displaySignature(listOf(a.copy(positionMs = 5_000, durationMs = 9_000_000))),
        )
        assertNotEquals(ContinueWatching.displaySignature(listOf(a)), ContinueWatching.displaySignature(listOf(a, rec("b", 2))))
    }

    // ---- 点开的地址 ----

    @Test
    fun `play uri carries every field url-encoded`() {
        val r = rec(
            "vod/1?x=1&y=2", 1, site = "csp_Bili", name = "霓虹 不眠&第二季", ep = 2,
            pic = "https://img.example/a b.jpg?w=1&h=2", flag = "线路 #1",
        )
        val uri = ContinueWatching.playUri(r)
        assertEquals("mybox", uri.scheme)
        assertEquals("play", uri.authority)
        assertEquals("csp_Bili", uri.getQueryParameter("site"))
        assertEquals("vod/1?x=1&y=2", uri.getQueryParameter("id"))
        assertEquals("霓虹 不眠&第二季", uri.getQueryParameter("name"))
        assertEquals("https://img.example/a b.jpg?w=1&h=2", uri.getQueryParameter("pic"))
        assertEquals("线路 #1", uri.getQueryParameter("flag"))
        assertEquals("2", uri.getQueryParameter("ep"))
        // 编码后再解析回来不变；原始字符串里没有未编码的 & 或空格
        assertEquals(uri, Uri.parse(uri.toString()))
        assertFalse(uri.encodedQuery!!.contains(' '))
        assertEquals(listOf("site", "id", "name", "pic", "flag", "ep"), uri.queryParameterNames.toList())
    }

    @Test
    fun `play uri omits missing poster`() {
        assertNull(ContinueWatching.playUri(rec("a", 1, pic = null)).getQueryParameter("pic"))
        assertNull(ContinueWatching.playUri(rec("a", 1, pic = " ")).getQueryParameter("pic"))
        assertEquals("mybox://play?site=site1&id=a&name=x&flag=&ep=0", ContinueWatching.playUri(rec("a", 1, name = "x", pic = null, flag = "")).toString())
    }

    @Test
    fun `view intent targets this app's main activity`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val intent = ContinueWatching.viewIntent(context, ContinueWatching.historyUri)
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("mybox://history", intent.dataString)
        assertEquals(context.packageName, intent.component?.packageName)
        assertEquals("com.github.mytv.box.MainActivity", intent.component?.className)
    }
}
