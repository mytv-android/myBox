package com.github.mytv.box.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity

/**
 * 一页数据刚到时，看得见的卡片分几帧露出：返回这一帧最多放几张，几帧后等于 [total]。
 *
 * 惰性网格只组合看得见的条目，但一屏也有十几张，挤在一帧里做在中端机上要 60 ms，切频道、换筛选时会顿一下。
 * 每帧多放 [step] 张，几帧内从上到下铺满，看起来仍是一次出现的。一张要 5–7 ms，三张正好占满一帧；放多了总时间不变，只是变成几个长帧。
 * 进页面时数据就在（比如从详情返回）则一次放完：滚动位置和海报的共享元素过渡都要求条目第一帧就在。
 *
 * [key] 换了等于换了一批卡片（搜索结果按影片 / 按站点、电视换分类），重新铺一遍；[scrolled] 为 true 时不重铺，条目少了滚动位置会丢。
 */
@Composable
fun rememberStagedCount(total: Int, step: Int = 3, key: Any? = null, scrolled: () -> Boolean = { false }): Int {
    val entered = remember { BooleanArray(1) }
    var shown by remember(key) {
        val switched = entered[0] && !Snapshot.withoutReadObservation(scrolled)
        entered[0] = true
        mutableIntStateOf(if (total == 0 || switched) step else Int.MAX_VALUE)
    }
    LaunchedEffect(total == 0, key) {
        if (total == 0) {
            shown = step
        } else {
            while (shown < OneScreen) {
                withFrameNanos {}
                shown += step
            }
            shown = Int.MAX_VALUE
        }
    }
    return minOf(shown, total)
}

/**
 * 打开一页时分几帧搭：返回值从 1 开始每帧加一，页面按它一段一段往下放（第 1 帧先放最上面的，其余 `if (stage.intValue >= n)`）。
 *
 * 「我的」、搜索首页、详情这类页面一屏有二三十段字、十几个图标，全挤在点下去的那一帧里要 50–100 ms，点了像没反应。
 * 页面切换是淡入的，头几帧几乎看不见，分开搭看不出先后。
 *
 * [ready] 变成 true（数据到了）才开始数；[whole] 返回 true 时一次放完：回到已经往下滚过的页面，条目少了滚动位置会丢。
 * 它只在进页面时问一次，且不订阅：调用方读的是滚动位置，订阅了就会每滚一帧重组整页。
 */
@Composable
fun rememberStage(ready: Boolean = true, whole: () -> Boolean = { false }): IntState {
    val stage = remember { mutableIntStateOf(if (Snapshot.withoutReadObservation(whole)) Int.MAX_VALUE else 1) }
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        while (stage.intValue < LastStage) {
            withFrameNanos {}
            stage.intValue++
        }
    }
    return stage
}

private const val LastStage = 6

/**
 * 回到一页数据早就在的网格（从详情、搜索返回，切回底部标签）时，卡片分几帧补齐，见 [rememberReveal]。
 * [shows] 为假的位置先放一块等高的空白：条目数不能少，少了滚动位置会丢。
 */
@Stable
class Reveal internal constructor(limit: Int) {
    private var limit by mutableIntStateOf(limit)

    fun shows(index: Int): Boolean = index <= limit

    internal suspend fun run(step: Int) {
        if (limit == Int.MAX_VALUE) return
        val end = limit + OneScreen
        while (limit < end) {
            withFrameNanos {}
            limit += step
        }
        limit = Int.MAX_VALUE
    }
}

/**
 * 一屏十几张卡片挤在返回那一帧里要 80 ms，返回动画一开头就停住。第一帧先都占位，只组合点开的那一张
 * （海报要飞回它的位置，由调用方判断），随后每帧补 [step] 张：这时上一页还盖在上面，看不出先后。
 *
 * [whole] 为 true 时一次放完：数据还没到（到了以后由 [rememberStagedCount] 分帧），或者是电视（焦点要还给刚才那张卡片）。
 */
@Composable
fun rememberReveal(grid: LazyGridState, whole: Boolean, step: Int = 3): Reveal {
    val reveal = remember(grid) {
        Reveal(if (whole) Int.MAX_VALUE else Snapshot.withoutReadObservation { grid.firstVisibleItemIndex } - MaxHeaders - 1)
    }
    LaunchedEffect(reveal) { reveal.run(step) }
    return reveal
}

/**
 * 回到已经往下滚过的首页时，看得见的几行内容一帧补一行：一行就是一整排卡片，三四行挤在一帧里要 60 ms。
 * 还没轮到的行先放一块和上次一样高的空白，下面的内容不会移位；没记下高度的行直接放。
 */
@Stable
class RowReveal internal constructor(private val heights: HashMap<String, Int>, staged: Boolean) {
    private var frame by mutableIntStateOf(if (staged) 0 else Int.MAX_VALUE)
    private var turns = 0

    internal suspend fun run() {
        while (frame < LastStage) {
            withFrameNanos {}
            frame++
        }
        frame = Int.MAX_VALUE
    }

    @Composable
    fun Row(key: String, content: @Composable () -> Unit) {
        // 列表从上往下组合，先组合的先轮到；第 0 帧要搭整页的架子，一行都不放
        val turn = remember {
            val waits = Snapshot.withoutReadObservation { frame } < LastStage && key in heights
            if (waits) ++turns else 0
        }
        val shown by remember { derivedStateOf { frame >= turn } }
        if (shown) {
            Box(Modifier.onSizeChanged { heights[key] = it.height }, propagateMinConstraints = true) { content() }
        } else {
            Spacer(Modifier.height(with(LocalDensity.current) { (heights[key] ?: 0).toDp() }))
        }
    }
}

/** [staged] 只在进页面时问一次，返回 false 时整页一次放完。 */
@Composable
fun rememberRowReveal(staged: () -> Boolean): RowReveal {
    val heights = rememberSaveable { HashMap<String, Int>() }
    val rows = remember { RowReveal(heights, Snapshot.withoutReadObservation(staged)) }
    LaunchedEffect(rows) { rows.run() }
    return rows
}

/** 网格里卡片前面最多有几个整行的条目（面包屑、标题、筛选、刷新失败）：换算「第几张卡片」时要让出来。 */
private const val MaxHeaders = 4

/** 只取前 [count] 个；够数时原样返回。 */
internal fun <T> List<T>.firstItems(count: Int): List<T> = if (count < size) subList(0, count) else this

/** 再大的屏幕一屏也放不下这么多张，铺到这里就不必再分了。 */
private const val OneScreen = 42
