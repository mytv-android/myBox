package com.github.mytv.box.ui.components

import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow

/**
 * 惰性列表的缓存窗口：屏幕外提前组合好、滚过去先不销毁的范围（按视口的比例算）。
 *
 * 默认窗口只在滚动时往前备一项、滚过即销毁。首页一行就是一整排卡片，首次组合在中端机上要几十毫秒，
 * 等它进屏幕才做必然掉帧；这里让它们在画面静止时就备好，来回滚动也不重新组合。
 * 窗口不能太大：屏幕外的内容同样占内存。一行里面的卡片怎么预取见 [rememberShelfState]。
 */
object ListWindows {
    /** 手机 / 平板首页、发现页竖向排列的内容行。往前备两屏：用力甩一下能滑过一屏半，备少了后面几行要在滚动里现做。 */
    private val TouchShelves = LazyLayoutCacheWindow(aheadFraction = 2f, behindFraction = 1f)

    /**
     * 电视的内容行：大字信息下面只剩一行多的高度，按一下就跳一整行，上下都要备好才不会现做。
     * 往前备两行：连着按时每按一下只有几百毫秒，还有一半要让给滚动动画，榜单那种「标签 + 海报」的行赶不完。
     */
    private val TvShelves = LazyLayoutCacheWindow(aheadFraction = 2.25f, behindFraction = 1.25f)

    fun shelves(tv: Boolean): LazyLayoutCacheWindow = if (tv) TvShelves else TouchShelves

    /**
     * 海报网格。只在滚动时往前备：静止时也备（库的默认参数）会在列数变化时闪退 —— 页面在共享元素作用域里，
     * 每次先预排一遍，那一遍补窗口用的还是上一次的列宽表，列数一变多（旋转、折叠屏展开）就越界。
     * foundation 1.14.0-alpha02 的 LazyGridState.scheduleLinePrefetch 仍是这样，升级后要重新验证才能改回去。
     */
    val Grid = LazyLayoutCacheWindow(aheadFraction = .5f, behindFraction = .35f, isNonScrollCachingEnabled = false)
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
