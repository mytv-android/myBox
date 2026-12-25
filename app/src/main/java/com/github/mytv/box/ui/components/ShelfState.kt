@file:Suppress("DEPRECATION") // LazyListPrefetchStrategy：缓存窗口还不能指定嵌套预取的张数，也不会提前测量，见 ShelfPrefetch

package com.github.mytv.box.ui.components

import androidx.collection.mutableIntObjectMapOf
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListPrefetchScope
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutPrefetchState.PrefetchHandle
import androidx.compose.foundation.lazy.layout.NestedPrefetchScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp

/**
 * 竖向列表里一行横排卡片的状态：这一行还在屏幕外时，把进屏就能看到的那几张卡片一张一张地组合并量好。
 *
 * [step] 是一张卡片加间距的宽度，用来估一屏能看到几张。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun rememberShelfState(step: Dp, tv: Boolean): LazyListState {
    val width = LocalWindowInfo.current.containerSize.width
    val stepPx = with(LocalDensity.current) { step.toPx() }
    val visible = shelfVisibleCount(width, stepPx)
    // 策略换一个对象，列表状态就会重建、滚动位置归零，所以窗口变宽变窄（旋转、折叠屏展开）时只改张数
    val strategy = remember(tv) { ShelfPrefetch(visible, tv) }
    SideEffect { strategy.visible = visible }
    return rememberLazyListState(prefetchStrategy = strategy)
}

/** 一屏宽 [width] px 里最多能看到几张步长 [step] px 的卡片（露出一点边的也算）。 */
internal fun shelfVisibleCount(width: Int, step: Float): Int =
    if (width <= 0 || step <= 0f) 2 else (width / step).toInt().plus(1).coerceIn(2, 14)

/**
 * 横排卡片的预取策略。
 *
 * Compose 默认只替嵌套的横排列表提前组合两张卡片，而且不测量；要见过同类的行才会学到更多，首页的行大多只出现
 * 一次，学不到。剩下的卡片连同全部文字排版会挤在「测量这一行」这一步里一次做完，中端机上要 50 ms 以上，
 * 滚动和遥控器按键都得等它。这里直接给出张数，每张卡片单独预取（组合 + 测量），一张几毫秒，能塞进每帧的空隙。
 *
 * 行内横滑时往前备 [Ahead] 张；电视上按方向键会来回走，身后也留一张。
 */
@OptIn(ExperimentalFoundationApi::class)
internal class ShelfPrefetch(var visible: Int, private val tv: Boolean) : LazyListPrefetchStrategy {
    private val handles = mutableIntObjectMapOf<PrefetchHandle>()
    private var first = -1
    private var last = -1
    private var total = -1
    private var forward = true
    private var scrolled = false

    // 竖向列表里的横排卡片，宽高都不受限（LazyRow 量条目时就是这个约束），和真正测量时一致才不会白量一遍
    override fun NestedPrefetchScope.onNestedPrefetch(firstVisibleItemIndex: Int) =
        repeat(visible) { schedulePrecompositionAndPremeasure(firstVisibleItemIndex + it, Constraints()) }

    override fun LazyListPrefetchScope.onScroll(delta: Float, layoutInfo: LazyListLayoutInfo) {
        val turned = forward != delta < 0
        forward = delta < 0
        update(layoutInfo, force = turned || !scrolled)
        scrolled = true
        val items = layoutInfo.visibleItemsInfo
        if (items.isEmpty()) return
        // 照现在的速度下一帧就要露出来：有空就做，不再看平均耗时
        if (forward) {
            val edge = items.last()
            if (edge.offset + edge.size + layoutInfo.mainAxisItemSpacing - layoutInfo.viewportEndOffset < -delta) handles[last + 1]?.markAsUrgent()
        } else {
            if (layoutInfo.viewportStartOffset - items.first().offset < delta) handles[first - 1]?.markAsUrgent()
        }
    }

    override fun LazyListPrefetchScope.onVisibleItemsUpdated(layoutInfo: LazyListLayoutInfo) {
        if (scrolled) update(layoutInfo, force = false)
    }

    private fun LazyListPrefetchScope.update(layoutInfo: LazyListLayoutInfo, force: Boolean) {
        val items = layoutInfo.visibleItemsInfo
        val count = layoutInfo.totalItemsCount
        val from = items.firstOrNull()?.index ?: -1
        val to = items.lastOrNull()?.index ?: -1
        if (!force && from == first && to == last && count == total) return
        if (count != total) clear()
        first = from
        last = to
        total = count
        if (from < 0) return clear()
        val before = if (!forward) Ahead else if (tv) 1 else 0
        val after = if (forward) Ahead else if (tv) 1 else 0
        handles.removeIf { index, handle ->
            val keep = index in from - before until from || index in to + 1..to + after
            if (!keep) handle.cancel() // 已经进屏的条目由列表自己持有，取消不影响它
            !keep
        }
        for (d in 1..Ahead) {
            // 滚动方向上的先排队
            val near = if (forward) to + d else from - d
            val far = if (forward) from - d else to + d
            request(near)
            if (d <= if (forward) before else after) request(far)
        }
    }

    private fun LazyListPrefetchScope.request(index: Int) {
        if (index in 0 until total && index !in handles) handles[index] = schedulePrefetch(index)
    }

    private fun clear() {
        handles.forEachValue { it.cancel() }
        handles.clear()
    }

    private companion object {
        const val Ahead = 2
    }
}
