package com.github.mytv.box.vod

import com.github.mytv.box.data.db.VodRecord
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

/** 观看历史的日期分组（设计稿 S14）：今天、昨天、本周早些时候、更早。 */
enum class DateGroup(val label: String) { Today("今天"), Yesterday("昨天"), ThisWeek("本周早些时候"), Earlier("更早") }

object RecordGroups {
    fun groupOf(time: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): DateGroup {
        val day = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return when {
            !day.isBefore(today) -> DateGroup.Today
            day == today.minusDays(1) -> DateGroup.Yesterday
            !day.isBefore(weekStart) -> DateGroup.ThisWeek
            else -> DateGroup.Earlier
        }
    }

    /** 按更新时间倒序分组；组的顺序固定，空组不出现。 */
    fun group(records: List<VodRecord>, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<Pair<DateGroup, List<VodRecord>>> =
        records.sortedByDescending { it.updateTime }
            .groupBy { groupOf(it.updateTime, now, zone) }
            .toSortedMap(compareBy { it.ordinal })
            .map { (g, list) -> g to list }

    /** 行尾时间：今天、昨天显示「21:36」，本周显示「周二」，更早显示「11月3日」。 */
    fun timeLabel(time: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val at = Instant.ofEpochMilli(time).atZone(zone)
        return when (groupOf(time, now, zone)) {
            DateGroup.Today, DateGroup.Yesterday -> at.format(DateTimeFormatter.ofPattern("HH:mm"))
            DateGroup.ThisWeek -> "周" + "一二三四五六日"[at.dayOfWeek.value - 1]
            DateGroup.Earlier -> {
                val sameYear = at.year == Instant.ofEpochMilli(now).atZone(zone).year
                at.format(DateTimeFormatter.ofPattern(if (sameYear) "M月d日" else "yyyy年M月d日"))
            }
        }
    }

    /** 「第 7 集，剩 18 分钟」「第 9 集，已看完」「第 2 集，看到 26:10」。 */
    fun progressLine(r: VodRecord): String {
        val ep = r.episodeName.takeIf(String::isNotBlank) ?: "第 ${r.episodeIndex + 1} 集"
        val tail = when {
            r.finished -> "已看完"
            r.durationMs > 0 -> {
                val min = (r.remainingMs / 60_000).toInt()
                if (min <= 0) "快看完了" else "剩 $min 分钟"
            }
            r.positionMs > 0 -> "看到 " + clock(r.positionMs)
            else -> null
        }
        return listOfNotNull(ep, tail).joinToString("，")
    }

    fun clock(ms: Long): String {
        val s = ms / 1000
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    /** 「移出继续观看」写在 vod_extras 的 VodPref.hiddenAt 上，键与历史一致。 */
    fun key(sourceKey: String, vodId: String): String = "$sourceKey|$vodId"

    /** 媒体库（Emby / Jellyfin / WebDAV / SMB…）的记录 sourceKey 带前缀冒号，不在点播站点里找。 */
    fun isLibrary(sourceKey: String): Boolean = sourceKey.contains(':')

    /** 下载列表里播放的记录（播放页用 `download` 作为 sourceKey）。 */
    fun isDownload(sourceKey: String): Boolean = sourceKey == "download"
}
