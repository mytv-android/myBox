package com.github.mytv.box.vod

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.update

/**
 * 有没有播放页开着。
 *
 * 详情页的「另有 N 个站点」和留在返回栈里的搜索页会在后台问几十个站点，每个都要加载插件、解析结果，有的插件还要做大量计算；
 * 播放时会和解码、弹幕抢 CPU、内存与网速（真机上多占近一个核）。所以播放页开着时，还没轮到的站点先等着，关掉以后接着问。
 */
class PlaybackPresence {
    private val open = MutableStateFlow(0)

    fun enter() = open.update { it + 1 }

    fun leave() = open.update { it - 1 }

    /** 没有播放页时立即返回；有的话等它关掉，再让返回的动画先走完。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun awaitClosed() {
        if (open.value == 0) return
        open.mapLatest { if (it == 0) delay(SettleMs) else awaitCancellation() }.first()
    }

    private companion object {
        const val SettleMs = 1_500L
    }
}
