package com.github.mytv.box.data

import com.github.mytv.box.vod.catalog.boardId
import com.github.mytv.box.vod.catalog.updatedAgoLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 首页频道条的存档与增删排序（设计稿 S03「频道管理」）。 */
class HomeChannelsTest {

    @Test
    fun unsavedMeansDefaultOrder() {
        assertEquals(listOf("rec", "db:movie", "db:tv", "db:variety", "db:anime", "lib"), HomeChannels.parse(null))
    }

    @Test
    fun parseKeepsRecFirstAndDropsUnknownAndDuplicates() {
        val ids = HomeChannels.parse("lib\nunknown\ndb:tv\nrec\ndb:tv\n cls:电影 \ncls:\n")
        assertEquals(listOf("rec", "lib", "db:tv", "cls:电影"), ids)
    }

    @Test
    fun savedOnlyRecStaysOnlyRec() {
        assertEquals(listOf("rec"), HomeChannels.parse(""))
    }

    @Test
    fun formatRoundTripsClassNamesWithCommas() {
        val ids = listOf("rec", "cls:欧美,日韩", "lib")
        assertEquals(ids, HomeChannels.parse(HomeChannels.format(ids)))
    }

    @Test
    fun recCannotBeRemovedOthersCan() {
        val ids = HomeChannels.defaults
        assertEquals(ids, HomeChannels.remove(ids, "rec"))
        assertEquals(listOf("rec", "db:movie", "db:tv", "db:variety", "lib"), HomeChannels.remove(ids, "db:anime"))
    }

    @Test
    fun addAppendsOnceAndIgnoresUnknown() {
        val added = HomeChannels.add(listOf("rec", "lib"), "sec:top")
        assertEquals(listOf("rec", "lib", "sec:top"), added)
        assertEquals(added, HomeChannels.add(added, "sec:top"))
        assertEquals(added, HomeChannels.add(added, "nope"))
        assertEquals(listOf("rec", "lib", "sec:top", "cls:动漫"), HomeChannels.add(added, HomeChannels.classChannel(" 动漫 ")))
    }

    @Test
    fun moveNeverPassesRec() {
        val ids = listOf("rec", "db:movie", "db:tv", "lib")
        assertEquals(listOf("rec", "lib", "db:movie", "db:tv"), HomeChannels.moveTo(ids, "lib", 0))
        assertEquals(listOf("rec", "db:tv", "lib", "db:movie"), HomeChannels.moveTo(ids, "db:movie", 99))
        assertEquals(ids, HomeChannels.moveTo(ids, "rec", 2))
        assertEquals(ids, HomeChannels.moveTo(ids, "missing", 1))
    }

    @Test
    fun visibleFollowsCatalogSwitchesAndSiteClasses() {
        val ids = listOf("rec", "db:movie", "sec:top", "cls:电影", "cls:纪录片", "lib")
        val all = DiscoverPrefs()
        assertEquals(listOf("rec", "db:movie", "sec:top", "cls:电影", "lib"), HomeChannels.visible(ids, all, listOf("电影", "剧集")))
        // 关掉 TMDB：TMDB 频道消失，豆瓣频道还在
        val noTmdb = all.copy(providers = setOf(DiscoverProvider.Douban))
        assertEquals(listOf("rec", "db:movie", "cls:电影", "lib"), HomeChannels.visible(ids, noTmdb, listOf("电影")))
        // 关掉目录：只剩推荐、片库和站点分类频道
        assertEquals(listOf("rec", "cls:电影", "lib"), HomeChannels.visible(ids, all.copy(enabled = false), listOf("电影")))
    }

    @Test
    fun addableListsSkipWhatIsAlreadyThere() {
        val ids = HomeChannels.defaults
        val catalog = HomeChannels.addableCatalog(ids, DiscoverPrefs()).map { it.id }
        assertTrue("db:doc" in catalog)
        assertTrue(ids.none { it in catalog })
        assertTrue(HomeChannels.addableCatalog(ids, DiscoverPrefs(enabled = false)).isEmpty())
        assertTrue(HomeChannels.addableCatalog(ids, DiscoverPrefs(providers = setOf(DiscoverProvider.Douban))).all { it.provider == DiscoverProvider.Douban })
        assertEquals(listOf("剧集"), HomeChannels.addableClasses(ids + "cls:电影", listOf("电影", " 剧集 ", "", "剧集")))
    }

    @Test
    fun boardIdAndUpdatedLabel() {
        assertEquals("board:movie:热门", boardId("movie", "热门"))
        val now = 10L * 24 * 60 * 60_000
        assertNull(updatedAgoLabel(0, now))
        assertEquals("刚刚更新", updatedAgoLabel(now - 30_000, now))
        assertEquals("23 分钟前更新", updatedAgoLabel(now - 23 * 60_000, now))
        assertEquals("2 小时前更新", updatedAgoLabel(now - 125 * 60_000, now))
        assertEquals("3 天前更新", updatedAgoLabel(now - 3L * 24 * 60 * 60_000, now))
    }
}
