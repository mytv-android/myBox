package com.github.mytv.box.data

import com.github.mytv.box.vod.catalog.boardId
import com.github.mytv.box.vod.catalog.updatedAgoLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 首页频道条（设计稿 S03）：推荐固定，片源自带分类频道按用户管理保存。 */
class HomeChannelsTest {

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
    fun unsavedMeansDefaultAllClasses() {
        assertNull(HomeChannels.parse(null))
    }

    @Test
    fun parseKeepsRecFirstAndDropsUnknownAndDuplicates() {
        val ids = HomeChannels.parse("cls:剧集\nunknown\nrec\n cls:电影 \ncls:\ncls:剧集")
        assertEquals(listOf("rec", "cls:剧集", "cls:电影"), ids)
    }

    @Test
    fun legacyArchiveWithoutClassChannelsFallsBackToDefault() {
        assertNull(HomeChannels.parse("rec\nlib"))
        assertNull(HomeChannels.parse("rec\nlib\ndb:movie\nsec:top\ngenre:16"))
    }

    @Test
    fun legacyArchiveWithClassChannelsKeepsThem() {
        assertEquals(listOf("rec", "cls:电影"), HomeChannels.parse("rec\nlib\ndb:movie\ncls:电影"))
    }

    @Test
    fun savedOnlyRecStaysOnlyRec() {
        assertEquals(listOf("rec"), HomeChannels.parse(""))
        assertEquals(listOf("rec"), HomeChannels.parse("rec"))
    }

    @Test
    fun formatRoundTripsClassNamesWithCommas() {
        val ids = listOf("rec", "cls:欧美,日韩", "cls:电影")
        assertEquals(ids, HomeChannels.parse(HomeChannels.format(ids)))
    }

    @Test
    fun addRemoveAndMoveKeepRecFirst() {
        val ids = listOf("rec", "cls:电影", "cls:剧集")
        assertEquals(ids, HomeChannels.remove(ids, "rec"))
        assertEquals(listOf("rec", "cls:剧集"), HomeChannels.remove(ids, "cls:电影"))
        val added = HomeChannels.add(listOf("rec", "cls:电影"), HomeChannels.classChannel(" 动漫 "))
        assertEquals(listOf("rec", "cls:电影", "cls:动漫"), added)
        assertEquals(added, HomeChannels.add(added, "cls:动漫"))
        assertEquals(added, HomeChannels.add(added, "db:movie"))
        assertEquals(listOf("rec", "cls:剧集", "cls:电影"), HomeChannels.moveTo(ids, "cls:剧集", 0))
        assertEquals(listOf("rec", "cls:剧集", "cls:电影"), HomeChannels.moveTo(ids, "cls:电影", 99))
        assertEquals(ids, HomeChannels.moveTo(ids, "rec", 2))
        assertEquals(ids, HomeChannels.moveTo(ids, "cls:missing", 1))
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
