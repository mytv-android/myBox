package com.github.mytv.box.ui.home

import com.github.mytv.box.tvbox.VodClass
import org.junit.Assert.assertEquals
import org.junit.Test

/** 频道条：推荐固定第一，后面是当前片源返回的分类。 */
class HomeChannelStripTest {

    private val classes = listOf(
        VodClass("1", "电影"),
        VodClass("2", "剧集"),
        VodClass("3", "综艺"),
        VodClass("4", "动漫"),
    )

    @Test
    fun recFirstThenSiteClasses() {
        val channels = buildChannels(classes)
        assertEquals(listOf("rec", "cls:电影", "cls:剧集", "cls:综艺", "cls:动漫"), channels.map { it.id })
        assertEquals(listOf("推荐", "电影", "剧集", "综艺", "动漫"), channels.map { it.title })
    }

    @Test
    fun siteWithoutClassesOnlyHasRec() {
        assertEquals(listOf("rec"), buildChannels(emptyList()).map { it.id })
    }

    @Test
    fun duplicateAndBlankClassNamesCollapse() {
        val dup = listOf(VodClass("1", "电影"), VodClass("9", " 电影 "), VodClass("2", " "), VodClass("3", "剧集"))
        assertEquals(listOf("rec", "cls:电影", "cls:剧集"), buildChannels(dup).map { it.id })
    }
}
