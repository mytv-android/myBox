package com.github.mytv.box.vod

import com.github.mytv.box.tvbox.VodItem
import kotlin.math.abs

/** 一个站点的一条搜索结果。 */
data class SearchHit(val siteKey: String, val siteName: String, val item: VodItem)

/**
 * 「按影片」视图里合并后的一部片子：[hits] 按站点到达顺序排列。
 * 下面几个值在构造时（后台线程）算好：结果网格滚动、刷新时每张卡片都要读，[primary] 还要对每条结果跑正则。
 */
data class MergedVod(val key: String, val title: String, val year: Int?, val hits: List<SearchHit>) {
    val pic: String? = hits.firstNotNullOfOrNull { it.item.vodPic?.takeIf(String::isNotBlank) }

    /** 默认进入的站点：集数（角标里的数字）最多的那个，相同时取先到的。 */
    val primary: SearchHit = hits.maxBy { TitleMatcher.episodeNumber(it.item.vodRemarks) ?: -1 }

    /** 网格里那张卡片的内容。 */
    val card: VodItem = VodItem(primary.item.vodId, title, pic, primary.item.vodRemarks, year?.toString())
}

/**
 * 聚合搜索结果合并（设计稿 S07）：片名归一化后相等、年份相差 1 以内视为同一部；
 * 没有年份的结果只在这个片名只有一组年份时并入，否则单独成组（拿不准时宁可不合并）。
 * 新结果只追加或并入已有分组，已显示的分组顺序不变。
 *
 * 增量合并：几十个站点陆续返回，每来一批只处理新的那几条；没变化的分组沿用同一个 [MergedVod] 实例，
 * 界面据此跳过没变的卡片。不是线程安全的，调用方自己排队。
 */
class SearchMerger {
    private val groups = ArrayList<Group>()
    private val byTitle = HashMap<String, MutableList<Group>>()

    fun add(hits: List<SearchHit>) {
        for (hit in hits) {
            val norm = TitleMatcher.normalize(hit.item.vodName)
            if (norm.isEmpty()) continue
            val year = TitleMatcher.yearOf(hit.item.vodYear)
            val sameTitle = byTitle.getOrPut(norm) { ArrayList(1) }
            val target = when (year) {
                null -> sameTitle.singleOrNull()
                else -> sameTitle.firstOrNull { g -> g.years.isEmpty() || g.years.any { abs(it - year) <= 1 } }
            }
            if (target == null) {
                val group = Group(norm + "#" + groups.size, hit.item.vodName.trim(), hit, year)
                groups += group
                sameTitle += group
            } else if (target.hits.none { it.siteKey == hit.siteKey && it.item.vodId == hit.item.vodId }) {
                target.add(hit, year)
            }
        }
    }

    fun snapshot(): List<MergedVod> = groups.map(Group::merged)

    private class Group(private val key: String, private val title: String, first: SearchHit, firstYear: Int?) {
        val hits = arrayListOf(first)
        val years = listOfNotNull(firstYear).toMutableList()
        private var merged: MergedVod? = null

        fun add(hit: SearchHit, year: Int?) {
            hits += hit
            if (year != null) years += year
            merged = null
        }

        fun merged(): MergedVod = merged ?: MergedVod(key, title, years.minOrNull(), hits.toList()).also { merged = it }
    }
}

object SearchMerge {
    /** 一次合并完（结果不多、不需要增量时用）。 */
    fun merge(hits: List<SearchHit>): List<MergedVod> = SearchMerger().apply { add(hits) }.snapshot()
}
