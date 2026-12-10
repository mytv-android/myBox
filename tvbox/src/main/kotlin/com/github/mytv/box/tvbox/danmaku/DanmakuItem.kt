package com.github.mytv.box.tvbox.danmaku

/**
 * 一条弹幕（规范 §5.12.2.1，对应 bilibili `<d p="time,type,size,color,…">text</d>` 的前 4 段）。
 *
 * - [timeMs]：出现时间（毫秒，≥ 0）；
 * - [mode]：bilibili 语义，[MODE_SCROLL] 1（2、3 也是滚动）/ [MODE_BOTTOM] 4 / [MODE_TOP] 5，
 *   6 逆向、7 高级（[text] 是 JSON 数组）、8 代码弹幕原样保留，由渲染层决定是否支持；
 * - [color]：`0xRRGGBB`（不含 alpha）；
 * - [size]：bilibili 字号，默认 [DEFAULT_SIZE] 25，渲染时再乘缩放（见 [DanmakuSettings.KEY_SIZE_SCALE]）；
 * - [text]：已解码的正文（XML 实体已还原）。
 */
data class DanmakuItem(
    val timeMs: Long,
    val mode: Int = MODE_SCROLL,
    val color: Int = DEFAULT_COLOR,
    val size: Int = DEFAULT_SIZE,
    val text: String,
) {
    companion object {
        const val MODE_SCROLL = 1
        const val MODE_BOTTOM = 4
        const val MODE_TOP = 5
        const val DEFAULT_COLOR = 0xFFFFFF
        const val DEFAULT_SIZE = 25
    }
}
