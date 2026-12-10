package com.github.mytv.box.tvbox.live

import com.github.mytv.box.tvbox.Http
import com.github.mytv.box.tvbox.fetch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.ByteArrayInputStream
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId

/**
 * 节目单加载器（规范 §6.5）：决定一个频道该用哪个 EPG 来源、拉取并解析，XMLTV 整包按地址缓存。
 *
 * 来源顺序（前一个拿不到节目才试下一个，同一地址一次加载里只请求一次）：
 * 1. 频道自己的 `epg`（已由列表解析器继承源级模板）：含 `{` 的模板按 [EpgTemplates.epgUrl] 展开后每频道请求一次；
 *    `.xml` / `.gz` 走 XMLTV 整包；其它 http 地址按模板兜底规则追加 `?ch=&date=` 后请求；不像地址的值（tvg-id）忽略；
 * 2. 直播源的 `epg`（[sourceEpg]，可以是逗号分隔的多个地址，FongMi `Live.getEpgApi` / `getEpgXml`），规则同上；
 * 3. 列表的 `x-tvg-url`（[LivePlaylist.epgUrls]），一律按 XMLTV 处理，依次尝试。
 *
 * 每频道接口的响应自动识别：`{` / `[` 开头按 [JsonEpgParser]，其余（含 gzip）按 XMLTV；XML 里频道名对不上、
 * 但整份只有一个频道时直接用它（FongMi `EpgParser.mapEpgChannels`）。结果都按日窗口（[EpgSchedule.forDay]）过滤；
 * 频道的 `tvg-shift` 只作用于 XMLTV 数据（它是 XMLTV 的属性），JSON 接口返回的时间原样使用。
 *
 * XMLTV 整包：下载并解析成 [XmlTvIndex] 后按「地址 + 时区」缓存（最多 [MAX_XMLTV_CACHE] 份，[XMLTV_TTL_MS] 后过期，
 * 索引覆盖请求日期前后 [INDEX_DAYS] 天），换台、换日期都不会重新下载；多个频道同时请求同一地址时共用一次下载。
 * 下载失败的地址 [FAILURE_TTL_MS] 内不再重试，免得节目网格里每个频道都撞一次。
 *
 * 取消：调用方协程取消会取消 HTTP 请求与 SAX 解析（共享下载只有在所有等待者都取消后才取消）；
 * 切换频道时 app 取消上一次加载即可，旧结果不会晚到。网络与解析错误一律返回空列表（界面显示「暂无节目信息」），
 * 只有 `CancellationException` 会抛出。
 */
class EpgLoader(
    private val client: OkHttpClient,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val cache = object : LinkedHashMap<String, CacheEntry>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry>): Boolean = size > MAX_XMLTV_CACHE
    }
    private val failures = HashMap<String, Long>()
    private val inflight = HashMap<String, Flight>()

    /**
     * 加载 [channel] 在 [date] 当天（[zone]）的节目，按开始时间排序；拿不到时返回空列表。
     *
     * @param sourceEpg 直播源的 `epg` 字段（`Live.epg`），模板或 XMLTV 地址，逗号分隔多个
     * @param playlistEpgUrls 列表的 `x-tvg-url`（[LivePlaylist.epgUrls]）
     * @param zone 时间换算时区（直播源 `timeZone`，见 [EpgSchedule.zoneOf]），默认 GMT+8
     * @param headers 请求 EPG 时附带的请求头（如直播源的 UA）
     */
    suspend fun load(
        channel: LiveChannel,
        date: LocalDate,
        sourceEpg: String? = null,
        playlistEpgUrls: List<String> = emptyList(),
        zone: ZoneId = EpgSchedule.DEFAULT_ZONE,
        headers: Map<String, String> = emptyMap(),
    ): List<EpgProgramme> = withContext(Dispatchers.Default) {
        // 解析放到后台线程：app 可能在主线程协程里直接调用
        val tried = HashSet<String>()
        for (source in sources(channel, sourceEpg, playlistEpgUrls)) {
            ensureActive()
            val programmes = when (source) {
                is EpgSource.PerChannel -> {
                    val url = EpgTemplates.epgUrl(source.template, channel, date)
                    if (!tried.add(url)) continue
                    perChannel(url, channel, date, zone, headers)
                }
                is EpgSource.XmlTv -> {
                    if (!tried.add(source.url)) continue
                    xmlTv(source.url, date, zone, headers)?.programmes(channel, date, zone).orEmpty()
                }
            }
            if (programmes.isNotEmpty()) return@withContext programmes
        }
        emptyList()
    }

    /**
     * [atMs] 时刻的「正在播 / 下一个」。当天的最后一个节目正在播、需要「下一个」时会再取次日的节目单。
     */
    suspend fun nowNext(
        channel: LiveChannel,
        atMs: Long = clock(),
        sourceEpg: String? = null,
        playlistEpgUrls: List<String> = emptyList(),
        zone: ZoneId = EpgSchedule.DEFAULT_ZONE,
        headers: Map<String, String> = emptyMap(),
    ): EpgNowNext {
        val today = EpgSchedule.dateOf(atMs, zone)
        val programmes = load(channel, today, sourceEpg, playlistEpgUrls, zone, headers)
        val result = EpgSchedule.nowNext(programmes, atMs)
        if (programmes.isEmpty() || result.next != null) return result
        val tomorrow = load(channel, today.plusDays(1), sourceEpg, playlistEpgUrls, zone, headers)
        return EpgSchedule.nowNext(EpgSchedule.normalize(programmes + tomorrow), atMs)
    }

    /**
     * 已缓存的 XMLTV 里 [channel] 的台标（`<channel><icon src>`），频道没有台标时用作兜底；只查缓存，不发请求。
     */
    fun cachedIcon(channel: LiveChannel, playlistEpgUrls: List<String> = emptyList()): String? {
        val now = clock()
        val entries = synchronized(lock) { cache.values.filter { now - it.loadedAt < XMLTV_TTL_MS } }
        val preferred = entries.sortedBy { entry -> playlistEpgUrls.indexOf(entry.url).let { if (it < 0) Int.MAX_VALUE else it } }
        return preferred.firstNotNullOfOrNull { it.index?.icon(channel) }
    }

    /** 清空 XMLTV 缓存（换配置 / 手动刷新时调用）；正在进行的下载不受影响。 */
    fun clearCache() {
        synchronized(lock) {
            cache.clear()
            failures.clear()
        }
    }

    // ---- 来源 ----

    internal sealed interface EpgSource {
        /** 每频道请求的模板或地址。 */
        data class PerChannel(val template: String) : EpgSource

        /** XMLTV 整包地址。 */
        data class XmlTv(val url: String) : EpgSource
    }

    internal fun sources(channel: LiveChannel, sourceEpg: String?, playlistEpgUrls: List<String>): List<EpgSource> {
        val out = ArrayList<EpgSource>()
        for (value in splitUrls(channel.epg) + splitUrls(sourceEpg)) {
            when {
                EpgTemplates.isTemplate(value) -> out += EpgSource.PerChannel(value)
                EpgTemplates.isXmlTv(value) -> out += EpgSource.XmlTv(value)
                EpgTemplates.isHttp(value) -> out += EpgSource.PerChannel(value)
                // 其余是 tvg-id 之类的映射值，不是地址
            }
        }
        for (url in playlistEpgUrls) {
            val value = url.trim()
            if (EpgTemplates.isHttp(value)) out += EpgSource.XmlTv(value)
        }
        return out.distinct()
    }

    /** 逗号分隔的多个地址：只在逗号后紧跟 `http(s)://` 时切分，避免切坏查询串里的逗号。 */
    private fun splitUrls(value: String?): List<String> {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) return emptyList()
        return text.split(URL_SEPARATOR).map(String::trim).filter(String::isNotEmpty)
    }

    // ---- 每频道接口 ----

    private suspend fun perChannel(
        url: String,
        channel: LiveChannel,
        date: LocalDate,
        zone: ZoneId,
        headers: Map<String, String>,
    ): List<EpgProgramme> {
        val httpUrl = url.toHttpUrlOrNull() ?: return emptyList()
        val body = try {
            client.fetch(Http.request(httpUrl, headers))
        } catch (_: IOException) {
            return emptyList()
        }
        if (!body.isSuccessful || body.bytes.isEmpty()) return emptyList()
        val bytes = body.bytes
        val gzip = bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()
        if (!gzip) {
            val text = body.text().trimStart { it.isWhitespace() || it == BOM }
            if (text.startsWith("{") || text.startsWith("[")) {
                return EpgSchedule.forDay(JsonEpgParser.parse(text, date, zone), date, zone)
            }
            if (!text.startsWith("<")) return emptyList()
        }
        val context = currentCoroutineContext()
        val index = try {
            parseIndex(bytes, null, null, zone) { !context.isActive }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return emptyList()
        val programmes = index.programmes(channel, date, zone)
        if (programmes.isNotEmpty()) return programmes
        val sole = index.soleChannel() ?: return emptyList()
        return EpgSchedule.forDay(XmlTvIndex.shift(index.programmesOf(sole), channel.tvgShift), date, zone)
    }

    // ---- XMLTV 整包 ----

    private class CacheEntry(
        val url: String,
        val index: XmlTvIndex?,
        val loadedAt: Long,
        val fromMs: Long,
        val toMs: Long,
    )

    private class Flight(val deferred: Deferred<CacheEntry?>, val fromMs: Long, val toMs: Long) {
        var waiters = 0
    }

    /** 取（必要时下载并解析）XMLTV 索引；失败返回 null。 */
    private suspend fun xmlTv(url: String, date: LocalDate, zone: ZoneId, headers: Map<String, String>): XmlTvIndex? {
        val key = "$url|${zone.id}"
        val dayFrom = EpgSchedule.dayStart(date, zone)
        val dayTo = EpgSchedule.dayEnd(date, zone)
        val flight: Flight = synchronized(lock) {
            val now = clock()
            failures[key]?.let { failedAt ->
                if (now - failedAt < FAILURE_TTL_MS) return null
                failures.remove(key)
            }
            cache[key]?.let { entry ->
                if (now - entry.loadedAt < XMLTV_TTL_MS && dayFrom >= entry.fromMs && dayTo <= entry.toMs) return entry.index
            }
            val running = inflight[key]
            if (running != null && dayFrom >= running.fromMs && dayTo <= running.toMs) {
                running
            } else {
                val from = EpgSchedule.dayStart(date.minusDays(INDEX_DAYS), zone)
                val to = EpgSchedule.dayEnd(date.plusDays(INDEX_DAYS), zone)
                val deferred = scope.async { download(url, key, from, to, zone, headers) }
                Flight(deferred, from, to).also { inflight[key] = it }
            }.also { it.waiters++ }
        }
        try {
            return flight.deferred.await()?.index
        } finally {
            synchronized(lock) {
                flight.waiters--
                if (flight.waiters == 0 && !flight.deferred.isCompleted) {
                    // 所有等待者都取消了：取消共享下载（HTTP 请求与 SAX 解析）
                    flight.deferred.cancel(CancellationException(XmlTvParser.SUPERSEDED))
                }
                if ((flight.waiters == 0 || flight.deferred.isCompleted) && inflight[key] === flight) inflight.remove(key)
            }
        }
    }

    /** 在共享作用域里下载并解析；结果写进缓存（失败记入 [failures]），取消时原样抛出。 */
    private suspend fun download(
        url: String,
        key: String,
        fromMs: Long,
        toMs: Long,
        zone: ZoneId,
        headers: Map<String, String>,
    ): CacheEntry? {
        val index = try {
            val httpUrl = url.toHttpUrlOrNull() ?: throw IOException("地址无效")
            val body = client.fetch(Http.request(httpUrl, headers))
            if (!body.isSuccessful) throw IOException("HTTP ${body.code}")
            val context = currentCoroutineContext()
            parseIndex(body.bytes, fromMs, toMs, zone) { !context.isActive } ?: throw IOException("不是 XMLTV")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            synchronized(lock) { failures[key] = clock() }
            return null
        }
        val entry = CacheEntry(url, index, clock(), fromMs, toMs)
        synchronized(lock) { cache[key] = entry }
        return entry
    }

    /** 解析 XMLTV 字节；取消时抛 `CancellationException`，内容不是 XMLTV（一个频道都没有）时返回 null。 */
    private fun parseIndex(bytes: ByteArray, fromMs: Long?, toMs: Long?, zone: ZoneId, isCancelled: () -> Boolean): XmlTvIndex? {
        val index = XmlTvParser.index(ByteArrayInputStream(bytes), fromMs, toMs, zone, isCancelled)
        return index.takeIf { it.channelIds.isNotEmpty() }
    }

    companion object {
        /** 内存里最多缓存几份 XMLTV 索引。 */
        const val MAX_XMLTV_CACHE = 3

        /** XMLTV 索引的有效期。 */
        const val XMLTV_TTL_MS = 3 * 3_600_000L

        /** 下载失败后多久内不再重试同一地址。 */
        const val FAILURE_TTL_MS = 5 * 60_000L

        /** XMLTV 索引覆盖请求日期前后的天数（回看默认 7 天）。 */
        const val INDEX_DAYS = 7L

        private val URL_SEPARATOR = Regex(",\\s*(?=https?://)", RegexOption.IGNORE_CASE)
        private const val BOM = '\uFEFF'
    }
}
