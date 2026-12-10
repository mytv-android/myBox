package com.github.mytv.box.vod

import com.github.mytv.box.tvbox.VodItem

/** 一个站点的一条搜索结果。 */
data class SearchHit(val siteKey: String, val siteName: String, val item: VodItem)

/** 「按影片」视图里合并后的一部片子：[hits] 按站点到达顺序排列。 */
data class MergedVod(val key: String, val title: String, val year: Int?, val hits: List<SearchHit>) {
    val pic: String? get() = hits.firstNotNullOfOrNull { it.item.vodPic?.takeIf(String::isNotBlank) }

    /** 默认进入的站点：集数（角标里的数字）最多的那个，相同时取先到的。 */
    val primary: SearchHit
        get() = hits.withIndex().maxWith(
            compareBy<IndexedValue<SearchHit>> { TitleMatcher.episodeNumber(it.value.item.vodRemarks) ?: -1 }.thenByDescending { it.index },
        ).value
}

/**
 * 聚合搜索结果合并（设计稿 S07）：片名归一化后相等、年份相差 1 以内视为同一部；
 * 没有年份的结果只在这个片名只有一组年份时并入，否则单独成组（拿不准时宁可不合并）。
 * 新结果只追加或并入已有分组，已显示的分组顺序不变。
 */
object SearchMerge {
    fun merge(hits: List<SearchHit>): List<MergedVod> {
        val groups = ArrayList<Group>()
        for (hit in hits) {
            val norm = TitleMatcher.normalize(hit.item.vodName)
            if (norm.isEmpty()) continue
            val year = TitleMatcher.yearOf(hit.item.vodYear)
            val sameTitle = groups.filter { it.norm == norm }
            val target = when {
                year == null -> sameTitle.singleOrNull()
                else -> sameTitle.firstOrNull { g -> g.years.isEmpty() || g.years.any { kotlin.math.abs(it - year) <= 1 } }
            }
            if (target != null && target.hits.none { it.siteKey == hit.siteKey && it.item.vodId == hit.item.vodId }) {
                target.hits += hit
                if (year != null) target.years += year
            } else if (target == null) {
                groups += Group(norm, hit.item.vodName.trim(), year?.let { mutableListOf(it) } ?: mutableListOf(), mutableListOf(hit))
            }
        }
        return groups.mapIndexed { index, g ->
            MergedVod(
                key = g.norm + "#" + index,
                title = g.title,
                year = g.years.minOrNull(),
                hits = g.hits.toList(),
            )
        }
    }

    private class Group(val norm: String, val title: String, val years: MutableList<Int>, val hits: MutableList<SearchHit>)
}
