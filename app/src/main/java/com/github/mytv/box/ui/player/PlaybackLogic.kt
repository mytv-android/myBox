package com.github.mytv.box.ui.player

import com.github.mytv.box.data.SkipTimes
import com.github.mytv.box.tvbox.SkipSegment
import java.util.Locale

// ---------------------------------------------------------------------------------------------
// 播放器里和界面无关的小算法：片头片尾、遥控器快进加速、时间格式。都是纯函数，有单元测试。
// ---------------------------------------------------------------------------------------------

/**
 * 一集实际生效的跳过区间（毫秒）。
 * - [opening]：片头 `[start, end)`；
 * - [endingStartMs]：片尾从这里开始（到片尾）；
 * - [middles]：中段（如插播的广告）；
 * - [fromUser]：片头或片尾来自用户为这部剧设的时间（而不是站点给的）。
 */
data class SkipPlan(
    val opening: LongRange? = null,
    val endingStartMs: Long? = null,
    val middles: List<LongRange> = emptyList(),
    val fromUser: Boolean = false,
) {
    val isEmpty: Boolean get() = opening == null && endingStartMs == null && middles.isEmpty()

    /** 进度条上要标出的区间（片头、中段、片尾）。 */
    fun markers(durationMs: Long): List<LongRange> = buildList {
        opening?.let(::add)
        addAll(middles)
        if (endingStartMs != null && durationMs > endingStartMs) add(endingStartMs until durationMs)
    }
}

object SkipLogic {
    /** 跳到区间结束前至少要剩这么多，否则不跳（快到结尾了，跳了也没意义）。 */
    private const val MIN_REMAINING_MS = 1_500L

    /**
     * 合并站点的 `skips`（规范 §5.1）和用户设的时间：用户设了片头 / 片尾就以用户为准，没设的用站点的。
     * [durationMs] 未知（≤ 0）时用户的片尾无法换算成开始时刻，此时只用站点的片尾。
     */
    fun plan(site: List<SkipSegment>, user: SkipTimes, durationMs: Long): SkipPlan {
        val siteOpening = site.firstOrNull { it.type.equals("opening", ignoreCase = true) && it.endMs != null && it.endMs!! > it.startMs }
        val siteEnding = site.firstOrNull { it.type.equals("ending", ignoreCase = true) }
        val opening = when {
            user.openingEndMs > 0 -> 0L until user.openingEndMs
            siteOpening != null -> siteOpening.startMs until siteOpening.endMs!!
            else -> null
        }
        val userEnding = if (user.endingLengthMs > 0 && durationMs > user.endingLengthMs) durationMs - user.endingLengthMs else null
        val ending = userEnding ?: siteEnding?.startMs?.takeIf { durationMs <= 0 || it < durationMs }
        val middles = site.filter { it.type.equals("middle", ignoreCase = true) && it.endMs != null && it.endMs!! > it.startMs }
            .map { it.startMs until it.endMs!! }
        return SkipPlan(opening, ending, middles, fromUser = user.openingEndMs > 0 || userEnding != null)
    }

    /** 播放到 [positionMs] 时应该跳到哪里（在片头或中段里时返回区间结束点），不需要跳时返回 null。 */
    fun skipTarget(plan: SkipPlan, positionMs: Long): Long? {
        for (range in listOfNotNull(plan.opening) + plan.middles) {
            val end = range.last + 1
            if (positionMs >= range.first && positionMs < end - MIN_REMAINING_MS) return end
        }
        return null
    }

    /** 是否已经进入片尾（自动连播的提示从这里开始）。 */
    fun inEnding(plan: SkipPlan, positionMs: Long, durationMs: Long): Boolean {
        val start = plan.endingStartMs ?: return false
        return positionMs >= start && (durationMs <= 0 || start < durationMs)
    }
}

/**
 * 遥控器按住左右键快进的加速（设计稿 S10「左右键每次 10 秒，按住后加速」）：
 * [repeatCount] 是按键的重复次数（KeyEvent.repeatCount），返回这一下的步长倍数。
 */
object SeekAccel {
    fun factor(repeatCount: Int): Int = when {
        repeatCount < 6 -> 1
        repeatCount < 16 -> 3
        repeatCount < 30 -> 6
        else -> 12
    }

    fun stepMs(baseStepMs: Long, repeatCount: Int): Long = baseStepMs * factor(repeatCount)

    /** 把预览位置限制在 `[0, duration]`（duration 未知时只限下界）。 */
    fun clamp(positionMs: Long, durationMs: Long): Long =
        if (durationMs > 0) positionMs.coerceIn(0, durationMs) else positionMs.coerceAtLeast(0)
}

/**
 * 遥控器确认键：播放中控制条没显示时，第一下只把控制条叫出来，第二下才暂停。
 * 没在播（暂停、播完、出错）时不用按两下，直接继续播。
 */
object ConfirmKey {
    fun toggles(controlsVisible: Boolean, playing: Boolean): Boolean = controlsVisible || !playing
}

/** `1:02:03` / `12:34`。负数取绝对值并带上 `-`。 */
fun formatTime(ms: Long): String {
    if (ms < 0) return "-" + formatTime(-ms)
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
}

/** 回看条上的落后时长：`-00:42:10`。 */
fun formatBehind(ms: Long): String {
    val total = (ms.coerceAtLeast(0)) / 1000
    return String.format(Locale.ROOT, "-%02d:%02d:%02d", total / 3600, (total % 3600) / 60, total % 60)
}

/** 倍速显示：`1.0×`、`1.25×`。 */
fun formatSpeed(speed: Float): String {
    val cents = Math.round(speed * 100)
    val text = if (cents % 10 == 0) String.format(Locale.ROOT, "%.1f", cents / 100f) else String.format(Locale.ROOT, "%.2f", cents / 100f)
    return "$text×"
}
