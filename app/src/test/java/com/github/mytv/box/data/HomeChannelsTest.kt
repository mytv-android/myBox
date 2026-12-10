package com.github.mytv.box.data

import com.github.mytv.box.vod.catalog.boardId
import com.github.mytv.box.vod.catalog.updatedAgoLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 首页频道条的存档（设计稿 S03「频道管理」）：推荐固定，片库可隐藏，片源分类自动排在推荐后面。 */
class HomeChannelsTest {

    @Test
    fun unsavedMeansDefaultOrder() {
        assertEquals(listOf("rec", "lib"), HomeChannels.parse(null))
    }

    @Test
    fun parseKeepsRecFirstAndDropsOldCatalogAndClassChannels() {
        val ids = HomeChannels.parse("lib\nunknown\ndb:tv\nrec\nsec:top\n cls:电影 \ncls:\n")
        assertEquals(listOf("rec", "lib"), ids)
    }

    @Test
    fun savedOnlyRecStaysOnlyRec() {
        assertEquals(listOf("rec"), HomeChannels.parse(""))
    }

    @Test
    fun formatRoundTrips() {
        val ids = listOf("rec", "lib")
        assertEquals(ids, HomeChannels.parse(HomeChannels.format(ids)))
        assertEquals(ids, HomeChannels.parse(HomeChannels.format(listOf("lib", "lib"))))
    }

    @Test
    fun recCannotBeRemovedLibCan() {
        val ids = HomeChannels.defaults
        assertEquals(ids, HomeChannels.remove(ids, "rec"))
        assertEquals(listOf("rec"), HomeChannels.remove(ids, "lib"))
    }

    @Test
    fun addAppendsOnceAndIgnoresUnknown() {
        val added = HomeChannels.add(listOf("rec"), "lib")
        assertEquals(listOf("rec", "lib"), added)
        assertEquals(added, HomeChannels.add(added, "lib"))
        assertEquals(added, HomeChannels.add(added, "db:movie"))
        assertEquals(added, HomeChannels.add(added, "cls:动漫"))
    }

    @Test
    fun recBoardsAreTheFourRecommendRowsInOrder() {
        assertEquals(
            listOf("db:movie", "db:tv", "db:variety", "db:anime"),
            HomeChannels.recBoards.map { it.id },
        )
        assertEquals(listOf("热门电影", "热门剧集", "综艺", "动漫"), HomeChannels.recBoards.map { it.title })
        assertTrue(HomeChannels.recBoards.all { it.tags.isNotEmpty() })
        assertEquals(HomeChannels.recBoards.first(), HomeChannels.catalogDef("db:movie"))
        assertNull(HomeChannels.catalogDef("sec:top"))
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
