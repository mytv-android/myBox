package com.github.mytv.box.sync

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** 同步界面上的时间和设备列表文字（「21:30」「昨天 21:30」「3 天前」「12 月 6 日」）。 */
object SyncText {

    private const val DAY_MS = 24 * 60 * 60 * 1000L

    /** 相对时间：今天只写时刻，昨天写「昨天 21:30」，一个月内写「3 天前」，再早写日期。 */
    fun clock(at: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val then = calendar(at, zone)
        val today = calendar(now, zone)
        val days = dayNumber(today) - dayNumber(then)
        val hm = String.format(Locale.ROOT, "%d:%02d", then.get(Calendar.HOUR_OF_DAY), then.get(Calendar.MINUTE))
        return when {
            days <= 0 -> hm
            days == 1L -> "昨天 $hm"
            days < 30 -> "$days 天前"
            else -> date(at, now, zone)
        }
    }

    /** 「12 月 6 日」；不是今年的带上年份。 */
    fun date(at: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val then = calendar(at, zone)
        val md = "${then.get(Calendar.MONTH) + 1} 月 ${then.get(Calendar.DAY_OF_MONTH)} 日"
        return if (then.get(Calendar.YEAR) == calendar(now, zone).get(Calendar.YEAR)) md else "${then.get(Calendar.YEAR)} 年 $md"
    }

    /** 状态卡片：「21:52 同步过」「3 天前同步过」。 */
    fun synced(at: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val c = clock(at, now, zone)
        return if (c.last().isDigit()) "$c 同步过" else "${c}同步过"
    }

    /**
     * 设备一行：「这台手机、客厅电视（21:30）、书房平板（3 天前）」。这台设备排第一、不带时间，
     * 其余按最近同步排序。
     */
    fun devices(selfLabel: String, selfId: String, devices: List<SyncDevice>, now: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val others = devices.filter { it.id != selfId }.sortedByDescending { it.lastSyncAt }
            .map { d -> if (d.lastSyncAt > 0) "${d.name}（${clock(d.lastSyncAt, now, zone)}）" else d.name }
        return (listOf(selfLabel) + others).joinToString("、")
    }

    private fun calendar(at: Long, zone: TimeZone): Calendar = Calendar.getInstance(zone, Locale.ROOT).apply { timeInMillis = at }

    /** 本地时区里的第几天（用来算相差几个日历日，不是几个 24 小时）。 */
    private fun dayNumber(c: Calendar): Long = (c.timeInMillis + c.get(Calendar.ZONE_OFFSET) + c.get(Calendar.DST_OFFSET)) / DAY_MS
}
