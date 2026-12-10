package com.github.mytv.box.tvbox.live

import kotlinx.coroutines.CancellationException
import org.xml.sax.Attributes
import org.xml.sax.EntityResolver
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.SAXParseException
import org.xml.sax.helpers.DefaultHandler
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale
import java.util.zip.GZIPInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.SAXParserFactory

/**
 * XMLTV 批量解析结果（[XmlTvParser.parse]）。
 *
 * - [programmes]：直播频道的 [LiveChannel.epgKey] → 节目列表（按开始时间排序、去重，缺 `stop` 的已用下一条的开始补齐）；
 * - [icons]：[LiveChannel.epgKey] → XMLTV `<channel><icon src>`，频道没有台标时可用作兜底（FongMi `bindChannel`）。
 */
data class XmlTvResult(
    val programmes: Map<String, List<EpgProgramme>> = emptyMap(),
    val icons: Map<String, String> = emptyMap(),
) {
    fun programmesFor(channel: LiveChannel): List<EpgProgramme> = programmes[channel.epgKey].orEmpty()

    fun iconFor(channel: LiveChannel): String? = icons[channel.epgKey]
}

/**
 * 一份 XMLTV 的全量索引（[XmlTvParser.index]），按 XMLTV 频道 id 存节目，按原名与归一化名（规范 §6.5.1）建别名。
 * [EpgLoader] 把它按地址缓存，切换频道时直接查，不用重新下载和解析。
 *
 * 频道匹配（[resolve]）：依次用直播频道的 `tvgId` → `tvgName` → `name`，先找 `<channel id>` / `<display-name>` /
 * `<programme channel>` 原样相等的，再找归一化后相等的；同一优先级有多个 XMLTV 频道时取文档里第一个有节目的。
 * TVBoxOS-M3 把所有命中的频道合并，但归一化会碰撞（`CCTV4中文国际`、`CCTV4欧洲`、`CCTV4美洲` 都归一成 `CCTV4`），
 * 合并会得到互相重叠的节目，所以这里只取一个。
 */
class XmlTvIndex internal constructor(
    private val entries: Map<String, XmlTvChannel>,
    private val rawAliases: Map<String, List<String>>,
    private val normalizedAliases: Map<String, List<String>>,
) {
    /** XMLTV 里出现过的频道 id（`<channel id>` 与 `<programme channel>`），文档顺序。 */
    val channelIds: Set<String> get() = entries.keys

    val programmeCount: Int get() = entries.values.sumOf { it.programmes.size }

    val isEmpty: Boolean get() = entries.values.all { it.programmes.isEmpty() }

    /** 与 [channel] 匹配、且有节目的 XMLTV 频道 id；没有返回 null。 */
    fun resolve(channel: LiveChannel): String? = resolve(channel) { it.programmes.isNotEmpty() }

    /** [channel] 的全部节目（已按 [LiveChannel.tvgShift] 平移）；没匹配上为空。 */
    fun programmes(channel: LiveChannel): List<EpgProgramme> {
        val id = resolve(channel) ?: return emptyList()
        return shift(entries.getValue(id).programmes, channel.tvgShift)
    }

    /** [channel] 在 [date] 当天（[zone]）的节目：与 `[00:00, 次日 00:00)` 有交集的都保留（规范 §6.5.2）。 */
    fun programmes(channel: LiveChannel, date: LocalDate, zone: ZoneId = EpgSchedule.DEFAULT_ZONE): List<EpgProgramme> =
        EpgSchedule.forDay(programmes(channel), date, zone)

    /** 按 XMLTV 频道 id 取节目（未平移）。 */
    fun programmesOf(xmlTvId: String): List<EpgProgramme> = entries[xmlTvId]?.programmes.orEmpty()

    /** [channel] 对应 XMLTV 频道的 `<icon src>`。 */
    fun icon(channel: LiveChannel): String? = resolve(channel) { it.icon != null }?.let { entries.getValue(it).icon }

    /** 只有一个 XMLTV 频道有节目时返回它的 id（单频道接口的 XML 响应，频道名对不上时兜底，FongMi `mapEpgChannels`）。 */
    internal fun soleChannel(): String? = entries.values.filter { it.programmes.isNotEmpty() }.singleOrNull()?.id

    private inline fun resolve(channel: LiveChannel, usable: (XmlTvChannel) -> Boolean): String? {
        val keys = ChannelNames.keys(channel)
        for ((raw, _) in keys) {
            rawAliases[raw]?.firstOrNull { usable(entries.getValue(it)) }?.let { return it }
        }
        for ((_, normalized) in keys) {
            normalizedAliases[normalized]?.firstOrNull { usable(entries.getValue(it)) }?.let { return it }
        }
        return null
    }

    internal companion object {
        fun shift(programmes: List<EpgProgramme>, hours: Double?): List<EpgProgramme> {
            val ms = shiftMillis(hours)
            if (ms == 0L) return programmes
            return programmes.map { it.copy(startMs = it.startMs + ms, endMs = it.endMs + ms) }
        }

        fun shiftMillis(hours: Double?): Long =
            if (hours == null || hours.isNaN() || hours.isInfinite()) 0L else (hours * 3_600_000.0).toLong()
    }
}

/** 索引里的一个 XMLTV 频道。 */
internal class XmlTvChannel(
    val id: String,
    val displayNames: List<String>,
    val icon: String?,
    val programmes: List<EpgProgramme>,
)

/**
 * XMLTV 解析器（规范 §6.5.2）：SAX 流式读取，不建 DOM，几十 MB 的节目单也只占结果本身的内存。
 *
 * 语义移植自 TVBoxOS-M3 `XmlTvParser`（AGPL-3.0）与 FongMi `EpgParser`（GPL-3.0），在 Kotlin 里重新实现：
 * - **时间**：`yyyyMMddHHmmss Z` 优先（偏移支持 `+0800` / `+08:00` / `+08` / `Z` / `UTC` / `GMT`）；没有偏移时按 [zone]
 *   （默认 GMT+8，可传直播源 `timeZone`）解释；日期非法或格式不对 → 丢弃该条节目，不报错。
 *   与 M3 的 `SimpleDateFormat` 宽松解析不同，`20241301…` 这类越界日期会被丢弃而不是滚动到下一年。
 * - **缺 `stop`**：用同频道下一条节目的开始补齐，补不上（最后一条）就丢弃（FongMi `setEndTimes`）；
 *   `stop` 存在但解析失败、或 `stop <= start` 的直接丢弃（规范「end.after(start) 必须成立」）。
 * - **标题 / 简介**：`<programme>` 内第一个非空（trim 后）的 `<title>` / `<desc>`；没有标题的节目保留为空串标题。
 * - **频道匹配**：`<channel id>`、全部 `<display-name>`、`<programme channel>` 都过 [ChannelNames.normalize]，
 *   与直播频道的 `tvgId` / `tvgName` / `name` 比较；结果按 `channel` 属性缓存。与 M3 相同，`<display-name>` 只有
 *   出现在该频道第一条 `<programme>` 之前才参与过滤（XMLTV 规定 `<channel>` 在前）。
 * - **tvg-shift**：频道的 [LiveChannel.tvgShift]（小时）加到开始与结束上，再做日窗口过滤。
 * - **安全**：关闭 `external-general-entities` / `external-parameter-entities` / `load-external-dtd`，并设置返回空内容的
 *   `EntityResolver`，`<!DOCTYPE tv SYSTEM "xmltv.dtd">` 之类的声明会被安全忽略；恶意外部实体读不到本地文件。
 * - **取消**：每个 SAX 回调检查一次 `isCancelled`，为 true 时抛 `CancellationException("EPG request superseded")`。
 * - **容错**：输入自动识别 gzip（魔数 `1f 8b`）；XML 在中途损坏（下载截断等）时返回已经解析出的部分，不抛异常。
 */
object XmlTvParser {
    /** 索引最多保留的节目条数；超过后停止解析，防止超大节目单撑爆内存。 */
    const val DEFAULT_MAX_PROGRAMMES = 300_000

    private const val DAY_MS = 86_400_000L
    private const val MAX_TEXT = 16 * 1024

    private val TIME = Regex("^(\\d{8}|\\d{10}|\\d{12}|\\d{14})(?:\\s*(Z|UTC|GMT|[+-]\\d{2}(?::?\\d{2})?))?(?:\\s.*)?$", RegexOption.IGNORE_CASE)
    private val XML_DATE: DateTimeFormatter =
        DateTimeFormatter.ofPattern("uuuuMMddHHmmss", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT)

    /**
     * 单频道、单日（规范 §6.5.2 原始语义）：只保留与 [date] 当天 `[00:00, 次日 00:00)`（[zone]）有交集的节目，
     * 跨午夜节目保留；结果按开始时间排序。
     */
    fun parseDay(
        input: InputStream,
        channel: LiveChannel,
        date: LocalDate,
        zone: ZoneId = EpgSchedule.DEFAULT_ZONE,
        isCancelled: () -> Boolean = { false },
    ): List<EpgProgramme> {
        val from = EpgSchedule.dayStart(date, zone)
        val to = EpgSchedule.dayEnd(date, zone)
        return parse(input, listOf(channel), from, to, zone, isCancelled).programmesFor(channel)
    }

    /** [parseDay] 的单名字版本（TVBoxOS-M3 `XmlTvParser.parse(reader, channel, day, cancellation)`）。 */
    fun parseDay(
        input: InputStream,
        channelName: String,
        date: LocalDate,
        zone: ZoneId = EpgSchedule.DEFAULT_ZONE,
        isCancelled: () -> Boolean = { false },
    ): List<EpgProgramme> = parseDay(input, LiveChannel(name = channelName), date, zone, isCancelled)

    /**
     * 批量：一次解析出整个直播列表的节目（FongMi `EpgParser.start`）。只收集能匹配上 [channels] 的 XMLTV 频道；
     * 给了 `[fromMs, toMs)` 时只保留与之有交集的节目（按频道 tvg-shift 平移之后判断）。
     */
    fun parse(
        input: InputStream,
        channels: List<LiveChannel>,
        fromMs: Long? = null,
        toMs: Long? = null,
        zone: ZoneId = EpgSchedule.DEFAULT_ZONE,
        isCancelled: () -> Boolean = { false },
    ): XmlTvResult {
        if (channels.isEmpty()) return XmlTvResult()
        val rawKeys = HashSet<String>()
        val normalizedKeys = HashSet<String>()
        var slack = 0L
        for (channel in channels) {
            for ((raw, normalized) in ChannelNames.keys(channel)) {
                rawKeys += raw
                normalizedKeys += normalized
            }
            slack = maxOf(slack, kotlin.math.abs(XmlTvIndex.shiftMillis(channel.tvgShift)))
        }
        val accept = { id: String, displayNames: List<String> ->
            matches(id, rawKeys, normalizedKeys) || displayNames.any { matches(it, rawKeys, normalizedKeys) }
        }
        val index = buildIndex(
            input = input,
            fromMs = fromMs?.let { it - slack },
            toMs = toMs?.let { it + slack },
            zone = zone,
            isCancelled = isCancelled,
            maxProgrammes = Int.MAX_VALUE,
            accept = accept,
        )
        val programmes = LinkedHashMap<String, List<EpgProgramme>>()
        val icons = LinkedHashMap<String, String>()
        for (channel in channels) {
            val key = channel.epgKey
            if (key !in programmes) {
                var list = index.programmes(channel)
                if (fromMs != null || toMs != null) {
                    list = EpgSchedule.between(list, fromMs ?: Long.MIN_VALUE, toMs ?: Long.MAX_VALUE)
                }
                if (list.isNotEmpty()) programmes[key] = list
            }
            if (key !in icons) index.icon(channel)?.let { icons[key] = it }
        }
        return XmlTvResult(programmes, icons)
    }

    /**
     * 全量索引：收集所有 XMLTV 频道的节目（可用 `[fromMs, toMs)` 限定时间窗，超过 [maxProgrammes] 条后停止），
     * 之后用 [XmlTvIndex.programmes] 按直播频道查询。tvg-shift 在查询时按频道应用。
     */
    fun index(
        input: InputStream,
        fromMs: Long? = null,
        toMs: Long? = null,
        zone: ZoneId = EpgSchedule.DEFAULT_ZONE,
        isCancelled: () -> Boolean = { false },
        maxProgrammes: Int = DEFAULT_MAX_PROGRAMMES,
    ): XmlTvIndex = buildIndex(input, fromMs, toMs, zone, isCancelled, maxProgrammes, accept = null)

    /**
     * 解析一个 XMLTV 时间，返回 Unix 毫秒；无法解析返回 null。
     * 接受 8/10/12/14 位数字（不足 14 位的补 `01 01 00 00 00`），后面可跟时区偏移；没有偏移时按 [zone] 解释。
     */
    fun parseTime(value: String?, zone: ZoneId = EpgSchedule.DEFAULT_ZONE): Long? {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) return null
        val match = TIME.matchEntire(text) ?: return null
        val digits = match.groupValues[1]
        val padded = digits + "0101000000".substring(digits.length - 4)
        return try {
            val local = LocalDateTime.parse(padded, XML_DATE)
            val offset = match.groupValues[2].uppercase(Locale.ROOT)
            val zoned = when {
                offset.isEmpty() -> local.atZone(zone)
                offset == "Z" || offset == "UTC" || offset == "GMT" -> local.atZone(ZoneOffset.UTC)
                else -> local.atZone(ZoneOffset.of(offset))
            }
            zoned.toInstant().toEpochMilli()
        } catch (_: DateTimeException) {
            null
        }
    }

    /** 输入以 gzip 魔数 `1f 8b` 开头时自动解压。 */
    internal fun maybeGunzip(input: InputStream): InputStream {
        val buffered = if (input.markSupported()) input else BufferedInputStream(input, 64 * 1024)
        buffered.mark(2)
        val b0 = buffered.read()
        val b1 = buffered.read()
        buffered.reset()
        return if (b0 == 0x1f && b1 == 0x8b) BufferedInputStream(GZIPInputStream(buffered, 64 * 1024), 64 * 1024) else buffered
    }

    private fun matches(name: String, rawKeys: Set<String>, normalizedKeys: Set<String>): Boolean {
        val trimmed = name.trim { it <= ' ' }
        return trimmed in rawKeys || ChannelNames.normalize(trimmed) in normalizedKeys
    }

    private fun buildIndex(
        input: InputStream,
        fromMs: Long?,
        toMs: Long?,
        zone: ZoneId,
        isCancelled: () -> Boolean,
        maxProgrammes: Int,
        accept: ((String, List<String>) -> Boolean)?,
    ): XmlTvIndex {
        val handler = IndexHandler(fromMs, toMs, zone, isCancelled, maxProgrammes, accept)
        try {
            val factory = SAXParserFactory.newInstance().apply {
                isNamespaceAware = false
                isValidating = false
                try {
                    setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
                } catch (_: Exception) {
                    // Android 的 Expat 实现不认这个特性，下面的三项与 EntityResolver 已经足够
                }
            }
            val reader = factory.newSAXParser().xmlReader
            for (feature in SAFE_FEATURES) {
                try {
                    reader.setFeature(feature, false)
                } catch (_: SAXException) {
                    // 不同 Android 版本支持的特性不同；EntityResolver 仍会挡住外部读取
                }
            }
            reader.entityResolver = EMPTY_RESOLVER
            reader.contentHandler = handler
            reader.errorHandler = handler
            reader.parse(InputSource(maybeGunzip(input)))
        } catch (e: CancellationException) {
            throw e
        } catch (_: StopParsing) {
            // 达到条数上限，保留已解析的部分
        } catch (e: SAXException) {
            rethrowCancellation(e, isCancelled)
        } catch (e: IOException) {
            rethrowCancellation(e, isCancelled)
        } catch (e: Exception) {
            // 某些解析器实现会把回调里的异常包一层；创建解析器失败等也按「没有更多数据」处理
            rethrowCancellation(e, isCancelled)
        }
        if (isCancelled()) throw CancellationException(SUPERSEDED)
        return handler.build()
    }

    private fun rethrowCancellation(e: Throwable, isCancelled: () -> Boolean) {
        var cause: Throwable? = e
        var depth = 0
        while (cause != null && depth < 8) {
            if (cause is CancellationException) throw cause
            if (cause is StopParsing) return
            cause = (cause as? SAXException)?.exception ?: cause.cause
            depth++
        }
        if (isCancelled()) throw CancellationException(SUPERSEDED)
        // 其余错误（XML 损坏、gzip 截断）：保留已解析的部分
    }

    internal const val SUPERSEDED = "EPG request superseded"

    private val SAFE_FEATURES = listOf(
        "http://xml.org/sax/features/external-general-entities",
        "http://xml.org/sax/features/external-parameter-entities",
        "http://apache.org/xml/features/nonvalidating/load-external-dtd",
    )

    private val EMPTY_RESOLVER = EntityResolver { _, _ -> InputSource(StringReader("")) }

    /** 达到条数上限时用来提前结束 SAX 解析。 */
    private class StopParsing : RuntimeException() {
        override fun fillInStackTrace(): Throwable = this
    }

    /** 解析中的一条节目；[end] 为 null 表示缺 `stop`，稍后用下一条的开始补。 */
    private class RawProgramme(val start: Long, val end: Long?, val title: String, val desc: String?)

    private class ChannelBuilder(val id: String) {
        val displayNames = ArrayList<String>(1)
        var icon: String? = null
        val programmes = ArrayList<RawProgramme>()

        /** 窗口右侧被丢掉的节目里最早的开始时间，用来补窗口内最后一条节目缺的 `stop`。 */
        var firstStartAfterWindow = Long.MAX_VALUE
    }

    private enum class Text { NONE, DISPLAY_NAME, TITLE, DESC }

    private class IndexHandler(
        private val fromMs: Long?,
        private val toMs: Long?,
        private val zone: ZoneId,
        private val isCancelled: () -> Boolean,
        private val maxProgrammes: Int,
        private val accept: ((String, List<String>) -> Boolean)?,
    ) : DefaultHandler() {
        private val channels = LinkedHashMap<String, ChannelBuilder>()
        private val matchCache = HashMap<String, Boolean>()
        private val strings = HashMap<String, String>()
        private var kept = 0

        private var currentChannel: ChannelBuilder? = null
        private var programmeChannel: ChannelBuilder? = null
        private var start: Long? = null
        private var end: Long? = null
        private var endInvalid = false
        private var title: String? = null
        private var desc: String? = null

        private var text = Text.NONE
        private var textTag = ""
        private val buffer = StringBuilder()

        private fun checkCancelled() {
            if (isCancelled()) throw CancellationException(SUPERSEDED)
        }

        private fun channel(id: String): ChannelBuilder = channels.getOrPut(id) { ChannelBuilder(id) }

        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
            checkCancelled()
            val name = elementName(localName, qName)
            when {
                name.equals("channel", ignoreCase = true) && programmeChannel == null -> {
                    val id = attributes.getValue("id")?.trim().orEmpty()
                    currentChannel = if (id.isEmpty()) null else channel(id)
                }
                name.equals("programme", ignoreCase = true) -> startProgramme(attributes)
                name.equals("display-name", ignoreCase = true) && currentChannel != null -> beginText(Text.DISPLAY_NAME, name)
                name.equals("icon", ignoreCase = true) -> currentChannel?.let { channel ->
                    if (channel.icon == null) channel.icon = attributes.getValue("src")?.trim()?.takeIf(String::isNotEmpty)
                }
                name.equals("title", ignoreCase = true) && programmeChannel != null && title == null -> beginText(Text.TITLE, name)
                name.equals("desc", ignoreCase = true) && programmeChannel != null && desc == null -> beginText(Text.DESC, name)
            }
        }

        private fun startProgramme(attributes: Attributes) {
            programmeChannel = null
            title = null
            desc = null
            val id = attributes.getValue("channel")?.trim().orEmpty()
            if (id.isEmpty()) return
            val channel = channel(id)
            val accepted = accept == null || matchCache.getOrPut(id) { accept.invoke(id, channel.displayNames) }
            if (!accepted) return
            val s = parseTime(attributes.getValue("start"), zone) ?: return
            val stopValue = attributes.getValue("stop")
            val e = if (stopValue.isNullOrBlank()) null else parseTime(stopValue, zone)
            endInvalid = !stopValue.isNullOrBlank() && (e == null || e <= s)
            start = s
            end = e
            programmeChannel = channel
        }

        private fun beginText(kind: Text, tag: String) {
            text = kind
            textTag = tag
            buffer.setLength(0)
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            checkCancelled()
            if (text != Text.NONE && buffer.length < MAX_TEXT) {
                buffer.append(ch, start, minOf(length, MAX_TEXT - buffer.length))
            }
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            checkCancelled()
            val name = elementName(localName, qName)
            if (text != Text.NONE && name == textTag) {
                val value = buffer.toString().trim()
                when (text) {
                    Text.DISPLAY_NAME -> if (value.isNotEmpty()) currentChannel?.displayNames?.add(value)
                    Text.TITLE -> if (value.isNotEmpty()) title = intern(value)
                    Text.DESC -> if (value.isNotEmpty()) desc = intern(value)
                    Text.NONE -> Unit
                }
                text = Text.NONE
                buffer.setLength(0)
            }
            when {
                name.equals("programme", ignoreCase = true) -> endProgramme()
                name.equals("channel", ignoreCase = true) && programmeChannel == null -> currentChannel = null
            }
        }

        private fun endProgramme() {
            val channel = programmeChannel ?: return
            programmeChannel = null
            val s = start ?: return
            if (endInvalid) return
            val e = end
            val to = toMs
            val from = fromMs
            if (to != null && s >= to) {
                if (s < channel.firstStartAfterWindow) channel.firstStartAfterWindow = s
                return
            }
            if (from != null) {
                // 缺 stop 的节目要等下一条补齐，左侧多留一天余量，补齐后再精确过滤
                if (e != null && e <= from - DAY_MS) return
                if (e == null && s < from - DAY_MS) return
            }
            if (kept >= maxProgrammes) throw StopParsing()
            channel.programmes += RawProgramme(s, e, title.orEmpty(), desc)
            kept++
        }

        private fun intern(value: String): String = strings.getOrPut(value) { value }

        override fun fatalError(e: SAXParseException) {
            throw e
        }

        fun build(): XmlTvIndex {
            val entries = LinkedHashMap<String, XmlTvChannel>(channels.size)
            val rawAliases = HashMap<String, MutableList<String>>()
            val normalizedAliases = HashMap<String, MutableList<String>>()
            for ((id, builder) in channels) {
                entries[id] = XmlTvChannel(id, builder.displayNames.toList(), builder.icon, finish(builder))
                for (name in listOf(id) + builder.displayNames) {
                    val raw = name.trim { it <= ' ' }
                    if (raw.isEmpty()) continue
                    rawAliases.getOrPut(raw) { ArrayList(1) }.addIfAbsent(id)
                    normalizedAliases.getOrPut(ChannelNames.normalize(raw)) { ArrayList(1) }.addIfAbsent(id)
                }
            }
            return XmlTvIndex(entries, rawAliases, normalizedAliases)
        }

        /** 排序 → 补缺失的结束时间 → 去掉 `end <= start` → 去重 → 按时间窗精确过滤（FongMi `getProgrammeData`）。 */
        private fun finish(builder: ChannelBuilder): List<EpgProgramme> {
            val raw = builder.programmes
            if (raw.isEmpty()) return emptyList()
            raw.sortBy { it.start }
            val out = ArrayList<EpgProgramme>(raw.size)
            val seen = HashSet<Triple<Long, Long, String>>()
            var nextStart = builder.firstStartAfterWindow
            for (i in raw.indices.reversed()) {
                val p = raw[i]
                if (i + 1 < raw.size && raw[i + 1].start > p.start) nextStart = raw[i + 1].start
                val e = p.end ?: nextStart.takeIf { it != Long.MAX_VALUE } ?: continue
                if (e <= p.start) continue
                if (toMs != null && p.start >= toMs) continue
                if (fromMs != null && e <= fromMs) continue
                if (!seen.add(Triple(p.start, e, p.title))) continue
                out += EpgProgramme(p.start, e, p.title, p.desc, builder.id)
            }
            out.reverse()
            raw.clear()
            return out
        }

        private fun MutableList<String>.addIfAbsent(value: String) {
            if (value !in this) add(value)
        }

        private fun elementName(localName: String?, qName: String?): String =
            localName?.takeIf(String::isNotEmpty) ?: qName.orEmpty()
    }
}
