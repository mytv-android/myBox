package com.github.mytv.box.ui.components

import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow

/**
 * 惰性列表的缓存窗口：屏幕外提前组合好、滚过去先不销毁的范围（按视口的比例算）。
 *
 * 默认窗口只在滚动时往前备一项、滚过即销毁。首页一行就是一整排卡片，首次组合在中端机上要几十毫秒，
 * 等它进屏幕才做必然掉帧；这里让它们在画面静止时就备好，来回滚动也不重新组合。
 * 窗口不能太大：屏幕外的内容同样占内存，换主题色时也要跟着重组。
 */
object ListWindows {
    /** 手机 / 平板首页、发现页竖向排列的内容行。 */
    private val TouchShelves = LazyLayoutCacheWindow(aheadFraction = .75f, behindFraction = .5f)

    /** 电视的内容行：大字信息下面只剩一行多的高度，按一下就跳一整行，上下各备好一行才不会现做。 */
    private val TvShelves = LazyLayoutCacheWindow(aheadFraction = 1.25f, behindFraction = 1.25f)

    fun shelves(tv: Boolean): LazyLayoutCacheWindow = if (tv) TvShelves else TouchShelves

    /** 海报网格。 */
    val Grid = LazyLayoutCacheWindow(aheadFraction = .5f, behindFraction = .35f)

    /** 手机上一行里的卡片：横滑时才备，静止时不为没人看的卡片花时间。 */
    private val TouchRow = LazyLayoutCacheWindow(aheadFraction = .5f, behindFraction = .5f, isNonScrollCachingEnabled = false)

    /** 电视上一行里的卡片：按一下方向键就要露出下一张，停着的时候就得备好。 */
    private val TvRow = LazyLayoutCacheWindow(aheadFraction = .35f, behindFraction = .35f)

    fun row(tv: Boolean): LazyLayoutCacheWindow = if (tv) TvRow else TouchRow
}

/** 内容行与卡片的 contentType：同类的条目复用布局节点，预取也按类型学会一行要先备几张卡片。 */
object ListTypes {
    const val Hero = "hero"
    const val CardRow = "cards"
    const val PosterCard = "poster"
    const val LandscapeCard = "landscape"
    const val VodCard = "vod"
    const val Chip = "chip"
}
