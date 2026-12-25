package com.github.mytv.box.ui.theme

import android.os.SystemClock
import kotlinx.coroutines.delay

/**
 * 最近一次触摸或按键的时间，由 MainActivity 在分发输入事件时记下。
 * 换主题色要重组整棵界面树（M3 的配色是 static CompositionLocal），放在手停下来之后做，
 * 不和滚动、翻页、遥控器移焦点抢同一帧。
 */
object UserInput {
    @Volatile private var lastAt = 0L

    fun mark() {
        lastAt = SystemClock.uptimeMillis()
    }

    /** 挂起到连续 [quietMs] 毫秒没有触摸和按键；已经安静时立即返回。 */
    suspend fun awaitQuiet(quietMs: Long) {
        while (true) {
            val left = lastAt + quietMs - SystemClock.uptimeMillis()
            if (lastAt == 0L || left <= 0) return
            delay(left)
        }
    }
}
