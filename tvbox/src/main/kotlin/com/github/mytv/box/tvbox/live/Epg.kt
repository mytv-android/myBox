package com.github.mytv.box.tvbox.live

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

// ---------------------------------------------------------------------------------------------
// 节目单的界面模型与时间轴工具（规范 §6.5）。数据来源：每频道模板（[JsonEpgParser] / [XmlTvParser]）
// 或 XMLTV 整包（[XmlTvParser]），统一由 [EpgLoader] 拉取。所有时间都是 Unix 毫秒。
// ---------------------------------------------------------------------------------------------

/**
 * 一条节目。
 *
 * - [startMs] / [endMs]：开始 / 结束时刻（Unix 毫秒，半开区间 `[start, end)`），保证 `end > start`；
 * - [title]：节目名，XMLTV 取第一个非空 `<title>`，可能为空串；
 * - [desc]：简介（XMLTV 第一个非空 `<desc>` / JSON `desc`），没有为 null；
 * - [channel]：数据源里的频道标识（XMLTV `programme@channel`、JSON `channel_name`），只用于排查，不参与匹配。
 */
data class EpgProgramme(
    val startMs: Long,
    val endMs: Long,
    val title: String,
    val desc: String? = null,
    val channel: String = "",
) {
    val durationMs: Long get() = endMs - startMs

    /** [atMs] 是否落在节目时间内（含开始、不含结束）。 */
    fun contains(atMs: Long): Boolean = atMs in startMs until endMs

    /** 已播放比例，钳制到 `0..1`；未开播为 0，已结束为 1。 */
    fun progress(atMs: Long): Float {
        if (endMs <= startMs || atMs <= startMs) return 0f
        if (atMs >= endMs) return 1f
        return ((atMs - startMs).toDouble() / (endMs - startMs)).toFloat()
    }

    /** 在 [atMs] 时已经播完（可回看的候选）。 */
    fun isEnded(atMs: Long): Boolean = endMs <= atMs

    /** 在 [atMs] 时尚未开播（可预约提醒）。 */
    fun isFuture(atMs: Long): Boolean = startMs > atMs

    /** 与 `[fromMs, toMs)` 有交集（规范 §6.5.2 日窗口：`start < dayEnd && end > dayStart`）。 */
    fun overlaps(fromMs: Long, toMs: Long): Boolean = startMs < toMs && endMs > fromMs
}

/**
 * 「正在播 / 下一个」。
 *
 * [now] 为空表示此刻没有节目（节目单有空档或已经播完）；此时 [next] 是 [EpgSchedule.nowNext] 给定时刻之后
 * 第一个开播的节目。两者都为空时界面显示「暂无节目信息」。
 */
data class EpgNowNext(val now: EpgProgramme? = null, val next: EpgProgramme? = null) {
    val isEmpty: Boolean get() = now == null && next == null

    companion object {
        val EMPTY = EpgNowNext()
    }
}

/** 节目单日期栏的「昨天 / 今天 / 明天」（界面 s13）；更早的日期用 [EpgSchedule.days] 生成。 */
enum class EpgDay(val offset: Int) {
    YESTERDAY(-1),
    TODAY(0),
    TOMORROW(1),
    ;

    /** 相对 [today] 的具体日期。 */
    fun date(today: LocalDate): LocalDate = today.plusDays(offset.toLong())

    /** 在 [zone] 里、[atMs] 那一刻对应的日期。 */
    fun date(atMs: Long, zone: ZoneId = EpgSchedule.DEFAULT_ZONE): LocalDate = date(EpgSchedule.dateOf(atMs, zone))

    companion object {
        /** [date] 相对 [today] 是昨天/今天/明天之一时返回对应项，否则 null（界面改显示「周三 11 日」）。 */
        fun of(date: LocalDate, today: LocalDate): EpgDay? {
            val diff = date.toEpochDay() - today.toEpochDay()
            return entries.firstOrNull { it.offset.toLong() == diff }
        }
    }
}

/** 节目列表的时间轴工具：日窗口、正在播/下一个、日期栏。 */
object EpgSchedule {
    /** 默认时区 GMT+8（规范 §6.5.2：XMLTV 无时区的时间按中国时区解释）。 */
    val DEFAULT_ZONE: ZoneId = ZoneOffset.ofHours(8)

    /**
     * 解析直播源的 `timeZone` 字段（`Asia/Shanghai`、`GMT+8`、`UTC+08:00`、`+0800`、`8`）。
     * 空或无法识别时返回 [fallback]（默认 GMT+8；FongMi 退回系统时区，这里按规范统一用中国时区）。
     */
    fun zoneOf(timeZone: String?, fallback: ZoneId = DEFAULT_ZONE): ZoneId {
        val raw = timeZone?.trim().orEmpty()
        if (raw.isEmpty()) return fallback
        try {
            return ZoneId.of(raw)
        } catch (_: DateTimeException) {
            // 继续尝试纯偏移写法
        }
        val offset = raw.removePrefix("GMT").removePrefix("UTC").trim()
        Regex("([+-]?)(\\d{1,2})(?::?(\\d{2}))?").matchEntire(offset)?.let { m ->
            val sign = if (m.groupValues[1] == "-") -1 else 1
            val hours = m.groupValues[2].toInt()
            val minutes = m.groupValues[3].ifEmpty { "0" }.toInt()
            if (hours <= 18 && minutes < 60) {
                return runCatching { ZoneOffset.ofHoursMinutes(sign * hours, sign * minutes) }.getOrDefault(fallback)
            }
        }
        return fallback
    }

    /** [atMs] 在 [zone] 里的日期。 */
    fun dateOf(atMs: Long, zone: ZoneId = DEFAULT_ZONE): LocalDate = Instant.ofEpochMilli(atMs).atZone(zone).toLocalDate()

    /** [date] 当天 00:00（[zone]）的 Unix 毫秒。 */
    fun dayStart(date: LocalDate, zone: ZoneId = DEFAULT_ZONE): Long = date.atStartOfDay(zone).toInstant().toEpochMilli()

    /** [date] 次日 00:00（[zone]）的 Unix 毫秒；有夏令时的时区一天不一定是 24 小时，所以不直接加 86_400_000。 */
    fun dayEnd(date: LocalDate, zone: ZoneId = DEFAULT_ZONE): Long = dayStart(date.plusDays(1), zone)

    /** [date] 当天的时间窗 `[00:00, 次日 00:00)`，`last` 是次日 00:00 前 1 毫秒。 */
    fun dayRange(date: LocalDate, zone: ZoneId = DEFAULT_ZONE): LongRange = dayStart(date, zone) until dayEnd(date, zone)

    /**
     * 日期栏要显示的日期：往前 [pastDays] 天（回看天数），往后 [futureDays] 天（界面 s13：「往前最多到当前直播源
     * 可回看的天数，往后一天」），按时间先后排列，包含 [today]。
     */
    fun days(today: LocalDate, pastDays: Int = 1, futureDays: Int = 1): List<LocalDate> =
        (-pastDays.coerceAtLeast(0)..futureDays.coerceAtLeast(0)).map { today.plusDays(it.toLong()) }

    /**
     * 整理节目列表：按开始时间排序，去掉 `end <= start` 的条目，并去重（开始、结束、标题都相同）。
     * 解析器的输出已经整理过；合并多个来源时再调用一次。
     */
    fun normalize(programmes: List<EpgProgramme>): List<EpgProgramme> {
        if (programmes.isEmpty()) return emptyList()
        val seen = HashSet<Triple<Long, Long, String>>()
        return programmes
            .filter { it.endMs > it.startMs }
            .sortedWith(compareBy<EpgProgramme> { it.startMs }.thenBy { it.endMs })
            .filter { seen.add(Triple(it.startMs, it.endMs, it.title)) }
    }

    /** 与 [date] 当天（[zone]）有交集的节目，保持原顺序；跨午夜的节目只要与当天有交集就保留（规范 §6.5.2）。 */
    fun forDay(programmes: List<EpgProgramme>, date: LocalDate, zone: ZoneId = DEFAULT_ZONE): List<EpgProgramme> {
        val from = dayStart(date, zone)
        val to = dayEnd(date, zone)
        return programmes.filter { it.overlaps(from, to) }
    }

    /** 与 `[fromMs, toMs)` 有交集的节目。 */
    fun between(programmes: List<EpgProgramme>, fromMs: Long, toMs: Long): List<EpgProgramme> =
        programmes.filter { it.overlaps(fromMs, toMs) }

    /** [atMs] 时正在播的节目下标；没有返回 -1。列表需按开始时间排序（有重叠时取最后开播的那条）。 */
    fun indexAt(programmes: List<EpgProgramme>, atMs: Long): Int {
        // 二分找最后一个 start <= atMs 的位置，再向前找第一个仍在播的
        var lo = 0
        var hi = programmes.size - 1
        var last = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (programmes[mid].startMs <= atMs) {
                last = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        var i = last
        while (i >= 0) {
            if (programmes[i].contains(atMs)) return i
            // 排序后更早开播的节目一般结束得也更早；只回看少量条目以容忍个别重叠
            if (last - i >= 8) break
            i--
        }
        return -1
    }

    /**
     * 正在播与下一个。[programmes] 需按开始时间排序（解析器输出已排序）。
     *
     * - 有节目在播：`now` = 该节目，`next` = 它之后第一个开播的节目；
     * - 空档（此刻没有节目）：`now = null`，`next` = [atMs] 之后第一个开播的节目；
     * - 全部播完：两者都为 null。
     */
    fun nowNext(programmes: List<EpgProgramme>, atMs: Long): EpgNowNext {
        if (programmes.isEmpty()) return EpgNowNext.EMPTY
        val index = indexAt(programmes, atMs)
        val now = programmes.getOrNull(index)
        var next: EpgProgramme? = null
        for (i in (index + 1).coerceAtLeast(0) until programmes.size) {
            if (programmes[i].startMs > atMs) {
                next = programmes[i]
                break
            }
        }
        return EpgNowNext(now, next)
    }
}
