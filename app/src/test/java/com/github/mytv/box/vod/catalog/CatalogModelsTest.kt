package com.github.mytv.box.vod.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class CatalogModelsTest {

    @Test
    fun airDateLabelsUseTodayTomorrowAndWeekdayNames() {
        val today = LocalDate.now()
        assertEquals("今天", airDateLabel(today.toString()))
        assertEquals("明天", airDateLabel(today.plusDays(1).toString()))
        assertEquals("昨天", airDateLabel(today.minusDays(1).toString()))
        val weekday = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")[today.plusDays(2).dayOfWeek.value - 1]
        assertEquals(weekday, airDateLabel(today.plusDays(2).toString()))
        assertNull(airDateLabel(null))
        assertNull(airDateLabel("  "))
    }

    @Test
    fun airDateLabelLeavesUnparseableValueAlone() {
        assertEquals("下周", airDateLabel("下周"))
    }

    @Test
    fun snapshotAgeLabelStaysQuietUnderTwoMinutes() {
        val now = 1_700_000_000_000L
        assertNull(snapshotAgeLabel(now - 30_000, now))
        assertEquals("3 小时前的数据", snapshotAgeLabel(now - 3 * 60 * 60_000L, now))
        assertEquals("2 天前的数据", snapshotAgeLabel(now - 2 * 24 * 60 * 60_000L, now))
    }

    @Test
    fun itemMetaAndScoreDoNotInventMissingData() {
        val item = CatalogItem(id = "tmdb:tv:1", mediaType = "tv", title = "长夜将尽", year = 2026)
        assertEquals("2026 · 剧集", item.metaLine)
        assertNull(item.scoreLabel)
        val rated = item.copy(rating = 8.7, ratingSource = "豆瓣")
        assertEquals("8.7", rated.scoreLabel)
        assertEquals("豆瓣", rated.ratingSource)
    }

    @Test
    fun sectionWithoutItemsIsNotContent() {
        val empty = CatalogSection("douban", "豆瓣热播剧集", fetchedAt = 0, error = "豆瓣返回 HTTP 403")
        assertEquals(false, empty.hasContent)
        val withItems = empty.copy(items = listOf(CatalogItem(id = "d:1", title = "片子")))
        assertEquals(true, withItems.hasContent)
        assertEquals(false, withItems.copy(items = emptyList()).hasContent)
    }

    @Test
    fun genreCardFallsBackToLoadedItemCount() {
        val card = CatalogGenreCard("9648", "悬疑推理", count = 0, items = listOf(
            CatalogItem(id = "a", title = "A"),
            CatalogItem(id = "b", title = "B"),
        ))
        assertEquals("2 部", card.countLabel)
        assertEquals("128 部", card.copy(count = 128).countLabel)
    }
}
