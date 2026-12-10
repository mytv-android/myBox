package com.github.mytv.box.tvbox.live

import com.github.mytv.box.tvbox.LenientJson
import com.github.mytv.box.tvbox.primitiveContent
import com.github.mytv.box.tvbox.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * 每频道 JSON 节目单（DIYP / 112114 / 51zmt 等接口的通用格式；语义参考 FongMi `Epg.objectFrom` / `EpgData`（GPL-3.0），用 Kotlin 重新实现）：
 *
 * ```json
 * {"date":"2024-01-01","channel_name":"CCTV1","epg_data":[{"title":"新闻","start":"12:00","end":"13:00","desc":""}]}
 * ```
 *
 * 宽松读取：
 * - 节目数组可以叫 `epg_data` / `data` / `list` / `programs` / `programmes` / `epg` / `items`，也可以包在 `data` / `result`
 *   对象里，或者整个响应就是数组；
 * - `start` / `end` 可以是 `HH:mm[:ss]`（拼上日期）、`yyyy-MM-dd HH:mm[:ss]`（`/` 或 `T` 分隔、可带偏移）、
 *   `yyyyMMddHHmm[ss]`、Unix 秒或毫秒（字符串或数字）；
 * - 日期优先用 JSON 里的 `date`，没有时用请求的日期；只有时刻的列表跨过午夜（下一条比上一条早 12 小时以上）时顺延一天；
 * - `end < start` 时结束时间加一天（FongMi `EpgData.checkDay`），`24:00` 视为次日 00:00；
 * - 缺 `end` 的用下一条的开始补齐，最后一条补到当天结束；开始时间无法解析的条目丢弃；
 * - 任何错误都返回空列表，不抛异常。
 */
object JsonEpgParser {
    private val LIST_KEYS = listOf("epg_data", "epgData", "data", "list", "programs", "programmes", "program", "epg", "items")
    private val WRAPPER_KEYS = listOf("data", "result", "epg")
    private val DATE_FORMATS = listOf(
        DateTimeFormatter.ISO_LOCAL_DATE,
        DateTimeFormatter.ofPattern("yyyy/M/d"),
        DateTimeFormatter.ofPattern("yyyyMMdd"),
        DateTimeFormatter.ofPattern("yyyy-M-d"),
    )
    private val CLOCK = Regex("^(\\d{1,2}):(\\d{2})(?::(\\d{2}))?$")
    private val DATE_TIME = Regex("^(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})[ T]+(\\d{1,2}):(\\d{2})(?::(\\d{2})(?:\\.\\d+)?)?\\s*(Z|[+-]\\d{2}:?\\d{2})?$")
    private val DIGITS = Regex("^\\d+$")
    private const val HALF_DAY_MS = 12 * 3_600_000L
    private const val BOM = "\uFEFF"

    fun parse(text: String, date: LocalDate, zone: ZoneId = EpgSchedule.DEFAULT_ZONE): List<EpgProgramme> =
        try {
            parseOrThrow(text, date, zone)
        } catch (_: Exception) {
            emptyList()
        } catch (_: StackOverflowError) {
            emptyList()
        }

    private fun parseOrThrow(text: String, requested: LocalDate, zone: ZoneId): List<EpgProgramme> {
        val trimmed = text.removePrefix(BOM).trim()
        if (trimmed.isEmpty()) return emptyList()
        val root = LenientJson.parse(trimmed)
        val found = locate(root, null, 0) ?: return emptyList()
        val baseDate = found.date?.let(::parseDate) ?: requested
        val items = found.items.mapNotNull { it as? JsonObject }
        if (items.isEmpty()) return emptyList()

        val parsed = ArrayList<Item>(items.size)
        var dayOffset = 0L
        var previousClockStart: Long? = null
        for (obj in items) {
            val startValue = timeValue(obj, "start", "startTime", "start_time", "starttime", "begin", "st", "beginTime") ?: continue
            val endValue = timeValue(obj, "end", "endTime", "end_time", "endtime", "stop", "et", "finish")
            val itemDate = obj.str("date", "day")?.let(::parseDate)
            var day = itemDate ?: baseDate.plusDays(dayOffset)
            var start = resolve(startValue, day, zone) ?: continue
            if (startValue.isClock && itemDate == null) {
                // 只有时刻的列表跨过午夜：比上一条早 12 小时以上视为第二天
                val previous = previousClockStart
                if (previous != null && start < previous - HALF_DAY_MS) {
                    dayOffset++
                    day = baseDate.plusDays(dayOffset)
                    start = resolve(startValue, day, zone) ?: continue
                }
                previousClockStart = start
            }
            var end = endValue?.let { resolve(it, day, zone) }
            if (end != null && end < start) {
                end = Instant.ofEpochMilli(end).atZone(zone).plusDays(1).toInstant().toEpochMilli()
            }
            val title = obj.str("title", "name", "programName", "program_name", "programme", "program", "text", "t").orEmpty()
            val desc = obj.str("desc", "description", "intro", "summary", "content")
            parsed += Item(start, end, title, desc)
        }
        if (parsed.isEmpty()) return emptyList()
        parsed.sortBy { it.start }

        val channel = (root as? JsonObject)?.str("channel_name", "channelName", "channel", "name").orEmpty()
        val out = ArrayList<EpgProgramme>(parsed.size)
        var nextStart: Long? = null
        for (i in parsed.indices.reversed()) {
            val item = parsed[i]
            if (i + 1 < parsed.size && parsed[i + 1].start > item.start) nextStart = parsed[i + 1].start
            val end = item.end ?: nextStart ?: EpgSchedule.dayEnd(EpgSchedule.dateOf(item.start, zone), zone)
            if (end > item.start) out += EpgProgramme(item.start, end, item.title, item.desc, channel)
        }
        return EpgSchedule.normalize(out)
    }

    private class Item(val start: Long, val end: Long?, val title: String, val desc: String?)

    private class Found(val items: JsonArray, val date: String?)

    /** 找节目数组：顶层数组，或对象里的 `epg_data` 等键；`data` / `result` 是对象时再往里找一层。 */
    private fun locate(element: JsonElement, date: String?, depth: Int): Found? {
        if (depth > 3) return null
        return when (element) {
            is JsonArray -> {
                // 数组的元素本身是「某天的节目单」对象（如 [{"date":..,"epg_data":[..]}]）时取第一个有内容的
                if (element.isNotEmpty() && element.all { it is JsonObject && hasList(it) }) {
                    element.firstNotNullOfOrNull { locate(it, date, depth + 1)?.takeIf { f -> f.items.isNotEmpty() } }
                } else {
                    Found(element, date)
                }
            }
            is JsonObject -> {
                val ownDate = element.str("date", "day") ?: date
                for (key in LIST_KEYS) {
                    val value = element[key]
                    if (value is JsonArray) return Found(value, ownDate)
                }
                for (key in WRAPPER_KEYS) {
                    val value = element[key]
                    if (value is JsonObject || value is JsonArray) locate(value, ownDate, depth + 1)?.let { return it }
                }
                null
            }
            else -> null
        }
    }

    private fun hasList(obj: JsonObject): Boolean = LIST_KEYS.any { obj[it] is JsonArray }

    /** 一个时间字段的原始值。 */
    private class TimeValue(val text: String, val numeric: Boolean) {
        val isClock: Boolean get() = !numeric && CLOCK.matches(text)
    }

    private fun timeValue(obj: JsonObject, vararg keys: String): TimeValue? {
        for (key in keys) {
            val element = obj[key] ?: continue
            if (element is JsonNull || element !is JsonPrimitive) continue
            val content = element.primitiveContent()?.trim().orEmpty()
            if (content.isEmpty()) continue
            return TimeValue(content, !element.isString)
        }
        return null
    }

    private fun resolve(value: TimeValue, day: LocalDate, zone: ZoneId): Long? {
        val text = value.text
        if (value.numeric || DIGITS.matches(text)) return digits(text, zone)
        CLOCK.matchEntire(text)?.let { m ->
            val hour = m.groupValues[1].toInt()
            val minute = m.groupValues[2].toInt()
            val second = m.groupValues[3].ifEmpty { "0" }.toInt()
            if (minute > 59 || second > 59) return null
            if (hour == 24 && minute == 0 && second == 0) return EpgSchedule.dayStart(day.plusDays(1), zone)
            if (hour > 23) return null
            return day.atTime(LocalTime.of(hour, minute, second)).atZone(zone).toInstant().toEpochMilli()
        }
        DATE_TIME.matchEntire(text)?.let { m ->
            return try {
                val local = LocalDateTime.of(
                    m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt(),
                    m.groupValues[4].toInt(), m.groupValues[5].toInt(), m.groupValues[6].ifEmpty { "0" }.toInt(),
                )
                val offset = m.groupValues[7]
                if (offset.isEmpty()) {
                    local.atZone(zone).toInstant().toEpochMilli()
                } else {
                    OffsetDateTime.of(local, ZoneOffset.of(offset)).toInstant().toEpochMilli()
                }
            } catch (_: DateTimeException) {
                null
            }
        }
        return XmlTvParser.parseTime(text, zone)
    }

    /** 纯数字：14/12 位是 `yyyyMMddHHmm[ss]`，否则按 Unix 时间（< 10^11 视为秒）。 */
    private fun digits(text: String, zone: ZoneId): Long? {
        val integer = text.substringBefore('.')
        if (integer.isEmpty() || !DIGITS.matches(integer)) return null
        if ((integer.length == 14 || integer.length == 12) && (integer.startsWith("19") || integer.startsWith("20"))) {
            return XmlTvParser.parseTime(integer, zone)
        }
        val n = integer.toLongOrNull() ?: return null
        if (n <= 0) return null
        return if (n < 100_000_000_000L) n * 1000 else n
    }

    private fun parseDate(value: String): LocalDate? {
        val text = value.trim().substringBefore(' ').substringBefore('T')
        for (format in DATE_FORMATS) {
            try {
                return LocalDate.parse(text, format)
            } catch (_: DateTimeException) {
                // 试下一种
            }
        }
        return null
    }
}
