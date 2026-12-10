package com.github.mytv.box.ui.live

import com.github.mytv.box.tvbox.live.LiveChannel

// ---------------------------------------------------------------------------------------------
// 直播里和界面无关的小算法（有单元测试）：数字键选台、上下键换台、频道号显示。
// ---------------------------------------------------------------------------------------------

/** 频道在分组列表里的位置。 */
data class ChannelRef(val group: Int, val channel: Int)

/**
 * 数字键选台（设计稿 tv.html：直播中输入频道号，停顿 1.5 秒后跳转）。
 * 只负责攒数字和判断什么时候提交；按频道号找频道见 [ChannelNavigator.findByNumber]。
 */
class ChannelNumberInput(private val maxDigits: Int = 4) {
    var text: String = ""
        private set
    private var lastInputAt = 0L

    /** 输入一位数字，返回当前已输入的内容。超过 [maxDigits] 位时从头开始。 */
    fun input(digit: Int, nowMs: Long): String {
        require(digit in 0..9)
        if (text.length >= maxDigits) text = ""
        text += digit
        lastInputAt = nowMs
        return text
    }

    /** 删掉最后一位（返回键 / 退格）。 */
    fun backspace(nowMs: Long): String {
        text = text.dropLast(1)
        lastInputAt = nowMs
        return text
    }

    /** 是否到了该跳转的时候。 */
    fun isDue(nowMs: Long): Boolean = text.isNotEmpty() && nowMs - lastInputAt >= DELAY_MS

    /** 取走输入（清空）。 */
    fun commit(): String? = text.takeIf(String::isNotEmpty).also { text = "" }

    fun clear() {
        text = ""
    }

    /** 还要等多久才提交（毫秒，用来安排定时器）。 */
    fun remaining(nowMs: Long): Long = if (text.isEmpty()) 0 else (DELAY_MS - (nowMs - lastInputAt)).coerceAtLeast(0)

    companion object {
        const val DELAY_MS = 1_500L
    }
}

object ChannelNavigator {
    /**
     * 上下键换台（设计稿 S12）：[delta] = +1 是下一个频道。
     * - [reverse]（`live_channel_reverse`）反转方向；
     * - [crossGroup]（`live_cross_group`）打开时到组尾进入下一组的第一个（组头进入上一组的最后一个），
     *   跳过空组和不可进入的组（[accessible] 返回 false，如未解锁的加锁分组）；关闭时在组内循环。
     * 找不到时返回 null。
     */
    fun step(
        sizes: List<Int>,
        from: ChannelRef,
        delta: Int,
        reverse: Boolean,
        crossGroup: Boolean,
        accessible: (Int) -> Boolean = { true },
    ): ChannelRef? {
        if (sizes.isEmpty() || delta == 0) return null
        val d = if (reverse) -delta else delta
        val size = sizes.getOrNull(from.group) ?: return null
        if (size <= 0) return null
        val next = from.channel + d
        if (next in 0 until size) return ChannelRef(from.group, next)
        if (!crossGroup) return ChannelRef(from.group, Math.floorMod(next, size))
        // 跨组：沿方向找下一个非空且可进入的组，转一圈回到自己也行
        var g = from.group
        repeat(sizes.size) {
            g = Math.floorMod(g + if (d > 0) 1 else -1, sizes.size)
            if (sizes[g] > 0 && (g == from.group || accessible(g))) {
                return ChannelRef(g, if (d > 0) 0 else sizes[g] - 1)
            }
        }
        return null
    }

    /**
     * 按频道号找频道（数字键选台）：先比较数值相等（`001` = `1`），再比较原文；都找不到时按全局序号（第 N 个）。
     * 只在 [accessible] 的组里找。
     */
    fun findByNumber(groups: List<List<LiveChannel>>, number: String, accessible: (Int) -> Boolean = { true }): ChannelRef? {
        val value = number.trim().toIntOrNull()
        for ((g, channels) in groups.withIndex()) {
            if (!accessible(g)) continue
            channels.forEachIndexed { c, ch ->
                val n = ch.number.trim()
                if (n.isNotEmpty() && (n == number.trim() || (value != null && n.toIntOrNull() == value))) return ChannelRef(g, c)
            }
        }
        if (value == null || value <= 0) return null
        var index = 0
        for ((g, channels) in groups.withIndex()) {
            if (!accessible(g)) {
                continue
            }
            for (c in channels.indices) {
                index++
                if (index == value) return ChannelRef(g, c)
            }
        }
        return null
    }

    /** 频道号显示：有号用号（数字补齐 3 位），没有用全局序号。 */
    fun displayNumber(channel: LiveChannel, fallbackIndex: Int): String {
        val n = channel.number.trim()
        val v = n.toIntOrNull()
        return when {
            v != null -> v.toString().padStart(3, '0')
            n.isNotEmpty() -> n
            else -> (fallbackIndex + 1).toString().padStart(3, '0')
        }
    }
}

/** 网速显示：`2.4 MB/s`、`640 KB/s`。 */
fun formatNetSpeed(bytesPerSecond: Long): String = when {
    bytesPerSecond >= 1024L * 1024 -> String.format(java.util.Locale.ROOT, "%.1f MB/s", bytesPerSecond / 1024f / 1024f)
    bytesPerSecond >= 1024 -> "${bytesPerSecond / 1024} KB/s"
    else -> "$bytesPerSecond B/s"
}
