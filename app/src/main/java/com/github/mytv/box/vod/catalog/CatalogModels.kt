package com.github.mytv.box.vod.catalog

import kotlinx.serialization.Serializable
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * 发现页的一条目录元数据。它只描述「这部片子是什么」，没有播放地址；
 * 点「在已有源中查找」后才会搜索用户自己的站点（S24「从目录匹配到播放源」）。
 */
@Serializable
data class CatalogItem(
    /** 稳定 ID：`tmdb:movie:123` / `douban:tv:片名`。 */
    val id: String,
    /** movie / tv。 */
    val mediaType: String = "movie",
    val title: String,
    val originalTitle: String? = null,
    val year: Int? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val overview: String? = null,
    val genres: List<String> = emptyList(),
    val rating: Double? = null,
    /** 评分来源（TMDB / 豆瓣）；评分必须带来源，不能混排。 */
    val ratingSource: String? = null,
    /** 数据来源：tmdb / douban。 */
    val provider: String = "tmdb",
    /** ISO 日期（yyyy-MM-dd），播出日期按天显示，不编造钟点。 */
    val airDate: String? = null,
    val episodeLabel: String? = null,
    val remark: String? = null,
) {
    val typeLabel: String get() = if (mediaType == "tv") "剧集" else "电影"
    /** 一位小数。每张卡片都要用，不走 String.format（中端机上一次要零点几毫秒）。 */
    val scoreLabel: String? get() = rating?.let { val n = (it * 10).roundToInt(); "${n / 10}.${n % 10}" }
    val metaLine: String get() = listOfNotNull(year?.toString(), typeLabel).joinToString(" · ")
}

@Serializable
enum class CatalogLayout { Hero, Airing, Portrait, Landscape, Genre }

/** 题材扇面卡：三张海报 + 一个进入目录结果页的入口。 */
@Serializable
data class CatalogGenreCard(
    val id: String,
    val name: String,
    val count: Int = 0,
    val posters: List<String> = emptyList(),
    val items: List<CatalogItem> = emptyList(),
) {
    val countLabel: String get() = if (count > 0) "$count 部" else "${items.size} 部"
}

/** 一个内容区。每一行独立缓存、独立失败，失败的行只隐藏自己。 */
@Serializable
data class CatalogSection(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val layout: CatalogLayout = CatalogLayout.Portrait,
    val items: List<CatalogItem> = emptyList(),
    val genres: List<CatalogGenreCard> = emptyList(),
    /** 抓取时间；0 表示这一行没有成功过。 */
    val fetchedAt: Long = 0,
    /** 最近一次失败原因（有旧快照时仍保留旧条目）。 */
    val error: String? = null,
) {
    val hasContent: Boolean get() = items.isNotEmpty() || genres.isNotEmpty()
}

@Serializable
data class DiscoverSnapshot(
    val sections: List<CatalogSection> = emptyList(),
    val savedAt: Long = 0,
) {
    fun section(id: String): CatalogSection? = sections.firstOrNull { it.id == id }
    val newest: Long get() = sections.maxOfOrNull { it.fetchedAt } ?: 0
    val oldest: Long get() = sections.filter { it.fetchedAt > 0 }.minOfOrNull { it.fetchedAt } ?: 0
}

/** 播出日期的显示：只到「天 / 星期」，没有具体时刻。 */
fun airDateLabel(date: String?): String? {
    if (date.isNullOrBlank()) return null
    val d = runCatching { LocalDate.parse(date) }.getOrNull() ?: return date
    val today = LocalDate.now()
    return when {
        d == today -> "今天"
        d == today.plusDays(1) -> "明天"
        d == today.minusDays(1) -> "昨天"
        d.isAfter(today) && d.isBefore(today.plusDays(7)) ->
            listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")[d.dayOfWeek.value - 1]
        else -> "${d.monthValue}月${d.dayOfMonth}日"
    }
}

/** 页面顶部「3 小时前的数据」。 */
fun snapshotAgeLabel(savedAt: Long, now: Long = System.currentTimeMillis()): String? {
    if (savedAt <= 0) return null
    val minutes = (now - savedAt).coerceAtLeast(0) / 60_000
    return when {
        minutes < 2 -> null
        minutes < 60 -> "${minutes} 分钟前的数据"
        minutes < 24 * 60 -> "${minutes / 60} 小时前的数据"
        else -> "${minutes / (24 * 60)} 天前的数据"
    }
}

/** 豆瓣榜单在缓存里的 id（设计稿 S03 目录频道）：`board:movie:热门`。 */
fun boardId(type: String, tag: String): String = "board:$type:$tag"

/** 目录频道顶部「豆瓣 · 23 分钟前更新」里的时间部分；没成功过返回 null。 */
fun updatedAgoLabel(fetchedAt: Long, now: Long = System.currentTimeMillis()): String? {
    if (fetchedAt <= 0) return null
    val minutes = (now - fetchedAt).coerceAtLeast(0) / 60_000
    return when {
        minutes < 1 -> "刚刚更新"
        minutes < 60 -> "$minutes 分钟前更新"
        minutes < 24 * 60 -> "${minutes / 60} 小时前更新"
        else -> "${minutes / (24 * 60)} 天前更新"
    }
}
