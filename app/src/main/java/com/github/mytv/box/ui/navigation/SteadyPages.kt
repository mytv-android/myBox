package com.github.mytv.box.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.ui.components.LocalBottomBarInset

/**
 * 页面离开时维持原来的大小和底部留白，不跟着导航栏的收起重排。
 *
 * 导航栏（手机底栏、平板的导航轨、电视侧栏）只在一级页面显示，跟着栈顶立刻出现、消失，内容区随之变宽变窄。
 * 正在淡出的那一页要是也跟着变，就得在切换动画最忙的头一帧里把整页重排一遍（电视的网格从 4 列变成 5 列），
 * 画面横跳一下，记下来的滚动位置也会差一行。
 *
 * 是不是要离开，看它还在不在 [backStack] 栈顶，不看切换动画：动画比导航栏的变化晚一帧才开始，那一帧已经重排完了。
 * [barInset] 是手机底栏的高度（没有底栏的窗口为 0），只有 [withBar] 里的页面要让出来。
 */
@Composable
internal fun rememberSteadyPages(backStack: List<NavKey>, barInset: Dp, withBar: List<NavKey>): NavEntryDecorator<NavKey> {
    val inset by rememberUpdatedState(barInset)
    return remember(backStack, withBar) {
        val names = withBar.map(::contentKeyOf)
        val top by derivedStateOf { backStack.lastOrNull()?.let(::contentKeyOf) }
        NavEntryDecorator(decorate = { entry ->
            SteadyPage(entry, if (entry.contentKey in names) inset else 0.dp) { entry.contentKey != top }
        })
    }
}

/** NavEntry 不公开自己的 key，只能比 contentKey：登记页面时都没有另外指定，用的是库按 key 生成的默认值。 */
private fun contentKeyOf(key: NavKey): Any = NavEntry(key) {}.contentKey

@Composable
private fun SteadyPage(entry: NavEntry<NavKey>, barInset: Dp, leaving: () -> Boolean) {
    val kept = remember { KeptConstraints() }
    CompositionLocalProvider(LocalBottomBarInset provides barInset) {
        Box(
            Modifier.layout { measurable, now ->
                if (!leaving()) kept.value = now
                // 高度也变了就不是导航栏收起，而是转屏（退出全屏播放）、分屏，照新的排
                val own = kept.value?.takeIf { it.maxHeight == now.maxHeight } ?: now
                val page = measurable.measure(own)
                // 导航轨在左边：它一收起，内容区的左边界就左移，往右补回来，页面在屏幕上才不动
                val shift = now.maxWidth - own.maxWidth
                layout(page.width + shift, page.height) { page.place(shift, 0) }
            }.then(if (barInset > 0.dp) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier),
            propagateMinConstraints = true,
        ) { entry.Content() }
    }
}

/** 页面还在栈顶时最后一次量它用的约束。只在测量里读写，不需要是可观察状态。 */
private class KeptConstraints {
    var value: Constraints? = null
}
