package com.github.mytv.box.ui.player.danmaku

import com.github.mytv.box.data.DanmakuArea
import com.github.mytv.box.tvbox.danmaku.DanmakuItem
import com.github.mytv.box.tvbox.danmaku.DanmakuSettings

/**
 * 弹幕排版（纯计算，不依赖 Android）：给定播放位置和画布尺寸，算出此刻每条可见弹幕的位置。
 *
 * - 滚动弹幕从右边缘进入，[Config.scrollDurationMs] 内匀速走完「画布宽 + 自身宽」，所以长弹幕走得快；
 * - 轨道分配（DanmakuFlameMaster 的做法）：一条新弹幕放进第一条「不会撞车」的轨道——上一条已经完全进场
 *   （尾部离右边缘至少 [Config.gapPx]），并且在上一条完全离场之前新弹幕的头部追不上它；
 *   所有轨道都放不下时丢弃这一条（这就是「密度」：行数越少丢得越多）；
 * - 顶部 / 底部弹幕居中停留 [Config.fixedDurationMs]，各自从上往下 / 从下往上占轨道；
 * - 拖动进度（位置后退，或一次前进超过 [SEEK_JUMP_MS]）时清空重排：从「当前位置 − 滚动时长」开始重新放，
 *   画面上立刻就是该有的那批弹幕，而不是空屏等新的出来。
 *
 * 只在一个线程（界面线程）上调用。
 */
class DanmakuEngine(items: List<DanmakuItem>) {
    /** 按时间排好序、去掉不支持类型（7 高级、8 代码弹幕）的弹幕。 */
    private val items: List<DanmakuItem> = items
        .filter { it.mode != 7 && it.mode != 8 && it.text.isNotBlank() }
        .sortedBy { it.timeMs }

    val size: Int get() = items.size

    data class Config(
        val width: Float,
        val height: Float,
        /** 每条轨道的高度（像素）。 */
        val lineHeight: Float,
        val area: DanmakuArea = DanmakuArea.Lines,
        val maxLines: Int = DanmakuSettings.DEFAULT_MAX_LINE,
        val scrollDurationMs: Long = 6_000,
        val fixedDurationMs: Long = 4_000,
        val gapPx: Float = 24f,
        /** 顶部留白（像素），避开状态栏 / 顶栏。 */
        val topPadding: Float = 0f,
    ) {
        /** 弹幕可用的高度：按行数 / 上半屏 / 满屏。 */
        val regionHeight: Float
            get() = when (area) {
                DanmakuArea.Lines -> minOf(height - topPadding, lineHeight * maxLines)
                DanmakuArea.Half -> (height - topPadding) / 2f
                DanmakuArea.Full -> height - topPadding
            }.coerceAtLeast(0f)

        val trackCount: Int get() = if (lineHeight <= 0f) 0 else (regionHeight / lineHeight).toInt().coerceAtLeast(if (regionHeight > 0) 1 else 0)
    }

    /** 一条在屏幕上的弹幕。[x] 是左边缘，[y] 是轨道顶边。 */
    class Placed(val item: DanmakuItem, val index: Int, val width: Float) {
        var x: Float = 0f
            internal set
        var y: Float = 0f
            internal set
        internal var track: Int = 0
        internal var fixed: Boolean = false
        internal var speed: Float = 0f
    }

    private val active = ArrayList<Placed>()
    private val visible = ArrayList<Placed>()
    private var scrollTracks: Array<Placed?> = emptyArray()
    private var topTracks: Array<Placed?> = emptyArray()
    private var bottomTracks: Array<Placed?> = emptyArray()
    private var cursor = 0
    private var lastPosition = Long.MIN_VALUE
    private var lastConfig: Config? = null

    /** 清空状态（换了弹幕源、改了字号等需要重新排版时调用）。 */
    fun reset() {
        active.clear()
        cursor = 0
        lastPosition = Long.MIN_VALUE
        lastConfig = null
    }

    /**
     * 计算 [positionMs] 时刻的可见弹幕。[measure] 返回一条弹幕的文字宽度（像素），每条只在进场时量一次。
     * 返回的列表在下一次调用前有效（内部复用）。
     */
    fun layout(positionMs: Long, config: Config, measure: (DanmakuItem) -> Float): List<Placed> {
        visible.clear()
        if (items.isEmpty() || config.width <= 0f || config.trackCount <= 0) return visible
        val jumped = lastPosition == Long.MIN_VALUE || positionMs < lastPosition - BACKWARD_TOLERANCE_MS ||
            positionMs > lastPosition + SEEK_JUMP_MS
        if (jumped || !sameGeometry(config, lastConfig)) restart(positionMs, config)
        lastPosition = positionMs
        lastConfig = config

        // 离场
        active.removeAll { p ->
            if (p.fixed) positionMs >= p.item.timeMs + config.fixedDurationMs
            else config.width - (positionMs - p.item.timeMs) * p.speed + p.width < 0f
        }
        // 进场
        while (cursor < items.size && items[cursor].timeMs <= positionMs) {
            val item = items[cursor]
            admit(item, cursor, positionMs, config, measure)
            cursor++
        }
        // 位置
        val regionBottom = config.topPadding + config.regionHeight
        for (p in active) {
            if (p.fixed) {
                p.x = (config.width - p.width) / 2f
                p.y = if (p.item.mode == DanmakuItem.MODE_BOTTOM) regionBottom - (p.track + 1) * config.lineHeight
                else config.topPadding + p.track * config.lineHeight
            } else {
                p.x = config.width - (positionMs - p.item.timeMs) * p.speed
                p.y = config.topPadding + p.track * config.lineHeight
            }
            if (positionMs >= p.item.timeMs) visible += p
        }
        return visible
    }

    private fun restart(positionMs: Long, config: Config) {
        active.clear()
        val tracks = config.trackCount
        scrollTracks = arrayOfNulls(tracks)
        topTracks = arrayOfNulls(tracks)
        bottomTracks = arrayOfNulls(tracks)
        cursor = lowerBound(positionMs - maxOf(config.scrollDurationMs, config.fixedDurationMs))
    }

    private fun admit(item: DanmakuItem, index: Int, positionMs: Long, config: Config, measure: (DanmakuItem) -> Float) {
        val fixed = item.mode == DanmakuItem.MODE_TOP || item.mode == DanmakuItem.MODE_BOTTOM
        // 重排时补进来的、此刻其实已经结束的固定弹幕不再放
        if (fixed && positionMs >= item.timeMs + config.fixedDurationMs) return
        val width = measure(item).coerceAtLeast(1f)
        val placed = Placed(item, index, width)
        placed.fixed = fixed
        if (fixed) {
            val tracks = if (item.mode == DanmakuItem.MODE_BOTTOM) bottomTracks else topTracks
            val track = tracks.indices.firstOrNull { k ->
                val last = tracks[k]
                last == null || item.timeMs >= last.item.timeMs + config.fixedDurationMs
            } ?: return
            tracks[track] = placed
            placed.track = track
        } else {
            placed.speed = (config.width + width) / config.scrollDurationMs.toFloat()
            if (config.width - (positionMs - item.timeMs) * placed.speed + width < 0f) return
            val track = scrollTracks.indices.firstOrNull { k -> fits(scrollTracks[k], placed, config) } ?: return
            scrollTracks[track] = placed
            placed.track = track
        }
        active += placed
    }

    /** 新弹幕 [next] 能否跟在 [last] 后面走同一条轨道。 */
    private fun fits(last: Placed?, next: Placed, config: Config): Boolean {
        if (last == null) return true
        val t = next.item.timeMs
        val lastTail = config.width - (t - last.item.timeMs) * last.speed + last.width
        if (lastTail + config.gapPx > config.width) return false // 上一条还没完全进场
        // 上一条完全离场的时刻，新弹幕的头部不能已经越过左边缘（否则中途会追尾）
        val lastExit = last.item.timeMs + ((config.width + last.width) / last.speed).toLong()
        val nextHeadAtExit = config.width - (lastExit - t) * next.speed
        return nextHeadAtExit >= 0f
    }

    private fun lowerBound(timeMs: Long): Int {
        var lo = 0
        var hi = items.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (items[mid].timeMs < timeMs) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun sameGeometry(a: Config, b: Config?): Boolean =
        b != null && a.width == b.width && a.height == b.height && a.lineHeight == b.lineHeight && a.trackCount == b.trackCount &&
            a.scrollDurationMs == b.scrollDurationMs && a.topPadding == b.topPadding

    companion object {
        /** 一帧之间位置前进超过这么多就当作拖了进度。 */
        const val SEEK_JUMP_MS = 2_000L

        /** 播放位置偶尔会因时钟估算往回抖几十毫秒，不当作拖动。 */
        const val BACKWARD_TOLERANCE_MS = 300L

        /** 滚动时长：DanmakuFlameMaster 默认 3.8 秒 × 速度倍率（`danmu_speed`，越大越慢）。 */
        fun scrollDurationMs(speedFactor: Float): Long = (3_800 * speedFactor.coerceIn(0.5f, 4f)).toLong().coerceAtLeast(1_500)
    }
}
