package com.github.mytv.box.ui.navigation

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey

/**
 * 返回栈操作的统一入口。各功能的界面只拿 `open` / `back` 两个函数；
 * 一级页面切换走 [switchTo]：返回栈收成「首页 → 目标页」，从任何一级页面按返回都先回首页，再退出（设计稿 2.7）。
 */
class Navigator(val backStack: NavBackStack<NavKey>) {
    fun open(key: NavKey) {
        backStack.add(key)
    }

    fun back() {
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }

    /** 用 [key] 替换当前页（播放页里换集、换源后的详情页）。 */
    fun replace(key: NavKey) {
        if (backStack.isNotEmpty()) backStack.removeAt(backStack.lastIndex)
        backStack.add(key)
    }

    fun switchTo(key: NavKey) {
        if (backStack.lastOrNull() == key) return
        backStack.clear()
        backStack.add(HomeRoute)
        if (key != HomeRoute) backStack.add(key)
    }
}
