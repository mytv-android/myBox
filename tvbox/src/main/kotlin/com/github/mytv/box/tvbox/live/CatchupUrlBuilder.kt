package com.github.mytv.box.tvbox.live

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 回看地址生成（规范 §6.4）。时间模板同时兼容 FongMi 与 Kodi `pvr.iptvsimple` 两套占位符：
 *
 * | 占位符 | 取值 |
 * | --- | --- |
 * | `${(b)fmt}` / `{(b)fmt}` | 开始时间按 Java 日期模式 `fmt` 格式化；`fmt` 为 `timestamp` 时输出秒；`fmt|UTC` 用 UTC |
 * | `${(e)fmt}` / `{(e)fmt}` | 结束时间，同上 |
 * | `{utc}` `${start}` `{utc:}` | 开始的 Unix 秒 |
 * | `{utcend}` `${end}` `{utcend:}` | 结束的 Unix 秒 |
 * | `{lutc}` `${now}` `${timestamp}` | 当前 Unix 秒 |
 * | `{utc:Y-m-d H:M:S}` / `{utcend:…}` / `{lutc:…}` | Kodi 格式串：`Y` 年、`m` 月、`d` 日、`H` 时、`M` 分、`S` 秒（两位补零） |
 * | `{Y}` `{m}` `{d}` `{H}` `{M}` `{S}` | 开始时间的各字段 |
 * | `{duration}` `${duration}` / `{duration:X}` | 时长秒数 / 除以 X |
 * | `{offset:X}` / `${offset}` | `(now - start)` 秒数除以 X / 秒数 |
 *
 * 不认识的占位符替换成空串（FongMi 行为）。本地时间用 [zone]（默认系统时区，与 FongMi 一致）。
 */
object CatchupUrlBuilder {

    private val TOKEN = Regex("\\$?\\{[^}]*\\}")

    /** Kodi flussonic：`host/频道/列表类型(mpegts|.m3u8)?查询`。 */
    private val FLUSSONIC = Regex("^(https?://[^/]+)/(.*)/([^/]*)(mpegts|\\.m3u8)(\\?.+=.+)?$")

    /** Kodi Xtream Codes：`host/[live/]用户/密码/频道id[.m3u8|.ts]`。 */
    private val XC = Regex("^(https?://[^/]+)/(?:live/)?([^/]+)/([^/]+)/([^/.]+)(\\.m3u8?|\\.ts)?$")

    /**
     * 频道实际生效的回看配置（FongMi `Channel.hasCatchup`）：频道自己没有可用配置、地址又含 `/PLTV/` 时套用
     * [Catchup.PLTV]；配置了 [Catchup.regex] 的必须命中地址才启用。不可回看时返回 null。
     */
    fun effective(url: String, catchup: Catchup?): Catchup? {
        val candidate = when {
            catchup != null && isUsable(catchup) -> catchup
            url.contains("/PLTV/") -> Catchup.PLTV
            else -> return null
        }
        if (candidate.regex.isNotEmpty() && !matches(url, candidate.regex)) return null
        return candidate
    }

    /** 频道是否支持回看。 */
    fun supports(channel: LiveChannel, lineIndex: Int = 0): Boolean =
        effective(channel.sources.getOrNull(lineIndex)?.url ?: channel.url, channel.catchup) != null

    /**
     * 生成回看地址；不可回看时返回 null。
     *
     * @param url 直播地址（当前线路）
     * @param startMs/endMs 节目开始/结束（Unix 毫秒）
     * @param nowMs 当前时间（`{lutc}`、`{offset}` 用）
     */
    fun build(
        url: String,
        catchup: Catchup?,
        startMs: Long,
        endMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String? {
        val rule = effective(url, catchup) ?: return null
        val correction = rule.correction * 1000
        val times = Times(startMs + correction, endMs + correction, nowMs, zone)
        val type = rule.type.trim().lowercase()
        return when (type) {
            "default", "vod" -> rule.source.takeIf(String::isNotBlank)?.let { format(it, times) }
            "shift", "timeshift" -> append(url, rule.copy(source = "?utc={utc}&lutc={lutc}"), times)
            "flussonic", "flussonic-hls", "flussonic-ts", "fs" -> flussonic(url, type, times)
            "xc" -> xc(url, times)
            else -> if (rule.source.isBlank()) null else append(url, rule, times)
        }
    }

    /** 频道级便捷入口：用 [lineIndex] 线路与频道的回看配置。 */
    fun build(channel: LiveChannel, programme: ProgrammeWindow, lineIndex: Int = 0, nowMs: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String? {
        val url = channel.sources.getOrNull(lineIndex)?.url ?: channel.url
        return build(url, channel.catchup, programme.startMs, programme.endMs, nowMs, zone)
    }

    /**
     * 节目能否回看：已经开始、开始时间在 [Catchup.effectiveDays] 天之内。
     * 正在播出的节目也算（从头看），未开始的不算。
     */
    fun isAvailable(catchup: Catchup?, startMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
        val days = catchup?.effectiveDays ?: Catchup.DEFAULT_DAYS
        return startMs <= nowMs && startMs >= nowMs - days * 86_400_000L
    }

    /** 替换模板里的所有占位符。 */
    fun format(template: String, startMs: Long, endMs: Long, nowMs: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String =
        format(template, Times(startMs, endMs, nowMs, zone))

    // ------------------------------------------------------------------------------------------

    /** 节目时间窗（与 EPG 模型解耦，app 传节目单里的开始/结束即可）。 */
    data class ProgrammeWindow(val startMs: Long, val endMs: Long)

    private class Times(val start: Long, val end: Long, val now: Long, val zone: ZoneId)

    private fun isUsable(catchup: Catchup): Boolean {
        val type = catchup.type.trim().lowercase()
        return catchup.source.isNotBlank() || type in AUTO_TYPES
    }

    private val AUTO_TYPES = setOf("shift", "timeshift", "flussonic", "flussonic-hls", "flussonic-ts", "fs", "xc")

    private fun matches(url: String, regex: String): Boolean {
        if (url.contains(regex)) return true
        return try {
            Regex(regex).containsMatchIn(url)
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    /**
     * `append`：先按 `旧正则,新串` 替换直播地址（与 Java `replaceAll` 一样支持 `$1` 分组引用），
     * 地址已有查询串时把模板里的 `?` 换成 `&`（FongMi `Catchup.append`）。
     * 地址以空查询 `?` 结尾（fanmingming 等源的常见写法）且模板以 `?` 开头时去掉一个 `?`，避免拼出 `??`。
     */
    private fun append(url: String, rule: Catchup, times: Times): String {
        var base = url
        val replace = rule.replace.split(',', limit = 2)
        if (replace.size == 2 && replace[0].isNotEmpty()) {
            base = try {
                base.replace(Regex(replace[0]), replace[1])
            } catch (_: RuntimeException) {
                base.replace(replace[0], replace[1])
            }
        }
        var result = format(rule.source, times)
        if (hasQuery(base)) result = result.replace('?', '&')
        if (base.endsWith('?') && result.startsWith('?')) result = result.substring(1)
        return base + result
    }

    private fun hasQuery(url: String): Boolean {
        val query = url.substringAfter('?', "").substringBefore('#')
        return query.isNotEmpty()
    }

    private fun flussonic(url: String, type: String, times: Times): String? {
        val m = FLUSSONIC.find(url) ?: return null
        val (host, channel, list, kind) = m.destructured
        val query = m.groupValues[5]
        val template = when {
            kind == "mpegts" || type == "flussonic-ts" -> "$host/$channel/timeshift_abs-\${start}.ts$query"
            list == "index" -> "$host/$channel/timeshift_rel-{offset:1}.m3u8$query"
            else -> "$host/$channel/$list-timeshift_rel-{offset:1}.m3u8$query"
        }
        return format(template, times)
    }

    private fun xc(url: String, times: Times): String? {
        val m = XC.find(url) ?: return null
        val (host, user, pass, id) = m.destructured
        val ext = if (m.groupValues[5].startsWith(".m3u")) ".m3u8" else ".ts"
        return format("$host/timeshift/$user/$pass/{duration:60}/{Y}-{m}-{d}:{H}-{M}/$id$ext", times)
    }

    private fun format(template: String, times: Times): String =
        TOKEN.replace(template) { match -> token(match.value, times) }

    private fun token(raw: String, t: Times): String {
        val inner = raw.removePrefix("$").removePrefix("{").removeSuffix("}")
        val seconds = { ms: Long -> (ms / 1000).toString() }
        when {
            inner.startsWith("(b") && inner.contains(')') -> return formatTime(t.start, inner.substringAfter(')'), t.zone)
            inner.startsWith("(e") && inner.contains(')') -> return formatTime(t.end, inner.substringAfter(')'), t.zone)
        }
        val name = inner.substringBefore(':')
        val arg = if (inner.contains(':')) inner.substringAfter(':') else null
        return when (name) {
            "utc", "start" -> if (arg.isNullOrEmpty()) seconds(t.start) else kodiFormat(t.start, arg, t.zone)
            "utcend", "end" -> if (arg.isNullOrEmpty()) seconds(t.end) else kodiFormat(t.end, arg, t.zone)
            "lutc", "now", "timestamp" -> if (arg.isNullOrEmpty()) seconds(t.now) else kodiFormat(t.now, arg, t.zone)
            "duration" -> divide((t.end - t.start) / 1000, arg)
            "offset" -> divide((t.now - t.start) / 1000, arg)
            "Y", "m", "d", "H", "M", "S" -> kodiFormat(t.start, name, t.zone)
            else -> ""
        }
    }

    private fun divide(value: Long, arg: String?): String {
        val divisor = arg?.trim()?.toLongOrNull()?.takeIf { it > 0 } ?: 1L
        return (value / divisor).toString()
    }

    /** FongMi `formatTime`：Java 日期模式；`timestamp` 输出秒；`|UTC` 后缀改用 UTC。 */
    private fun formatTime(millis: Long, pattern: String, zone: ZoneId): String {
        var fmt = pattern
        val utc = fmt.endsWith("|UTC")
        if (utc) fmt = fmt.removeSuffix("|UTC")
        if (fmt == "timestamp") return (millis / 1000).toString()
        return try {
            DateTimeFormatter.ofPattern(fmt, Locale.ROOT).format(Instant.ofEpochMilli(millis).atZone(if (utc) ZoneOffset.UTC else zone))
        } catch (_: IllegalArgumentException) {
            ""
        }
    }

    /** Kodi 格式串：`Y` `m` `d` `H` `M` `S` 逐字母替换，其它字符原样保留。 */
    private fun kodiFormat(millis: Long, spec: String, zone: ZoneId): String {
        val time = Instant.ofEpochMilli(millis).atZone(zone)
        val sb = StringBuilder()
        for (c in spec) {
            when (c) {
                'Y' -> sb.append(pad(time.year, 4))
                'm' -> sb.append(pad(time.monthValue, 2))
                'd' -> sb.append(pad(time.dayOfMonth, 2))
                'H' -> sb.append(pad(time.hour, 2))
                'M' -> sb.append(pad(time.minute, 2))
                'S' -> sb.append(pad(time.second, 2))
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    private fun pad(value: Int, width: Int): String = value.toString().padStart(width, '0')
}

/**
 * 爬虫回看（规范 §6.4 爬虫层）：`playerContent` 返回的 `timeshift:{url,start,window}`。
 * [url] 里保留 `{time}`，用目标时刻的 Unix 毫秒替换后请求；[startMs]/[windowMs] 是可拖动范围。
 */
data class Timeshift(val url: String, val startMs: Long = 0, val windowMs: Long = 0) {
    /** 目标时刻 [timeMs] 的播放地址。 */
    fun urlAt(timeMs: Long): String = url.replace("{time}", timeMs.toString())

    /** 拖动范围（毫秒）；[windowMs] 为 0 时没有上限。 */
    fun clamp(timeMs: Long, nowMs: Long = System.currentTimeMillis()): Long {
        val min = if (windowMs > 0) maxOf(startMs, nowMs - windowMs) else startMs
        return timeMs.coerceIn(min, maxOf(min, nowMs))
    }
}
