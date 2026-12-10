package com.github.mytv.box.tvbox.live

import com.github.mytv.box.tvbox.Drm
import com.github.mytv.box.tvbox.Headers
import com.github.mytv.box.tvbox.LenientJson
import com.github.mytv.box.tvbox.Live
import com.github.mytv.box.tvbox.UrlResolver
import com.github.mytv.box.tvbox.primitiveContent
import com.github.mytv.box.tvbox.putHeader
import com.github.mytv.box.tvbox.str
import com.github.mytv.box.tvbox.toHeaderMap
import com.github.mytv.box.tvbox.toLongLenient
import com.github.mytv.box.tvbox.toStringList
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.util.Base64

/**
 * 直播列表解析（规范 §6.2 / §6.3，行为对齐 FongMi `LiveParser`）。格式由**内容**决定，扩展名不可信：
 * - JSON 数组（或带 `groups`/`lives` 的对象）→ 分组 JSON（FongMi `[{"name","channel":[…]}]` 与经典 `[{"group","channels":[…]}]`）；
 * - 命中 `^(?!.*#genre#).*#EXTM3U.*`（多行）→ m3u；
 * - 其它 → txt。
 *
 * 共同规则：
 * - 同一分组里重名的频道合并成一个频道的多条线路；
 * - 线路地址后的 `|k=v&k2=v2` 是请求头，`$线路名` 是线路名（拆开后才交给播放器，规范 §6.2 的 `$LR—IPV4`）；
 * - 接受 `http(s)`/`rtp`/`rtsp`/`rtmp(s)`（规范 §6.2），另外放行 `udp`/`mms`/`srt`/`proxy`（播放器或本地代理能处理）；
 *   `./`、`../`、`/` 开头的相对地址按列表地址解析；其它协议丢弃；
 * - 分组名里的 `_` 分隔密码（[Live.pass] 为 true 时不当密码）；没有分组的频道归入 [DEFAULT_GROUP]；
 * - 没有频道号的频道按出现顺序 `%03d` 编号；
 * - 源级 [Live] 的请求头 / click / catchup / epg 模板 / logo 模板按 FongMi `Channel.live` 的规则继承。
 */
object LivePlaylistParser {

    const val DEFAULT_GROUP = "未分组"

    private val M3U = Regex("^(?!.*#genre#).*#EXTM3U.*", RegexOption.MULTILINE)
    private val SETTING = Regex("^(ua|parse|click|header|format|origin|referer|forceKey)=", RegexOption.IGNORE_CASE)
    private val ACCEPTED_SCHEMES = listOf("http://", "https://", "rtp://", "rtsp://", "rtmp://", "rtmps://", "udp://", "mms://", "mmsh://", "srt://", "proxy://")

    /** m3u 判定（规范 §6.3 硬规则）。 */
    fun isM3u(text: String): Boolean = M3U.containsMatchIn(text)

    /**
     * 解析任意格式的直播列表。
     * @param live 源描述符（继承请求头、模板等；可为 null）
     * @param baseUrl 列表自身地址，用于解析相对线路地址
     */
    fun parse(text: String, live: Live? = null, baseUrl: String = ""): LivePlaylist {
        val body = text.removePrefix("\uFEFF")
        val trimmed = body.trimStart()
        if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            val json = try {
                LenientJson.parse(trimmed)
            } catch (_: Exception) {
                null
            }
            val array = when (json) {
                is JsonArray -> json
                is JsonObject -> (json["groups"] ?: json["lives"] ?: json["channels"]?.let { JsonArray(listOf(json)) }) as? JsonArray
                else -> null
            }
            if (array != null) return parseGroups(array, live, baseUrl)
        }
        return if (isM3u(body)) parseM3u(body, live, baseUrl) else parseTxt(body, live, baseUrl)
    }

    // ------------------------------------------------------------------------------------------
    // txt
    // ------------------------------------------------------------------------------------------

    /**
     * txt（规范 §6.2）：`分组,#genre#` 切换分组；`频道,地址#地址`；`ua=`/`referer=`/`origin=`/`header=`/`click=`/
     * `parse=`/`format=` 与 `#EXTHTTP:`/`#EXTVLCOPT:`/`#KODIPROP:` 设置行一直生效到下一个 `#genre#`（FongMi 行为）。
     */
    fun parseTxt(text: String, live: Live? = null, baseUrl: String = ""): LivePlaylist {
        val builder = Builder(live, baseUrl)
        val settings = Settings()
        var group: GroupDraft? = null
        for (raw in lines(text)) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (settings.matches(line)) {
                settings.apply(line)
                continue
            }
            val split = line.split(',', limit = 2)
            if (line.contains("#genre#")) {
                settings.clear()
                group = builder.group(split[0].trim())
                continue
            }
            if (line.startsWith("#") || split.size < 2) continue
            val name = split[0].trim()
            val rest = split[1].trim()
            if (name.isEmpty() || rest.isEmpty()) continue
            val parts = rest.split('#').map(String::trim).filter(String::isNotEmpty)
            if (parts.none { isAcceptable(stripSuffixes(it)) }) continue
            val draft = (group ?: builder.group(DEFAULT_GROUP).also { group = it }).channel(name)
            for (part in parts) builder.addSource(draft, part, settings)
        }
        return builder.build(epgUrls = emptyList(), playlistCatchup = null)
    }

    // ------------------------------------------------------------------------------------------
    // m3u
    // ------------------------------------------------------------------------------------------

    /**
     * m3u（规范 §6.3）：`#EXTM3U` 的 `x-tvg-url`/`url-tvg`/`tvg-url`、`catchup*`、`tvg-shift`；`#EXTINF` 的
     * `tvg-id`/`tvg-name`/`tvg-logo`/`tvg-chno`/`group-title`/`http-user-agent`/`http-referrer`/`catchup*`/`tvg-shift`；
     * `#EXTGRP` 出现在 `#EXTINF` 之前时作用于下一个频道，之后（播放地址之前）作用于当前频道，优先于 `group-title`；
     * `#EXTVLCOPT`/`#KODIPROP`/`#EXTHTTP` 只作用于紧随其后的一条播放地址（FongMi 每条地址后清空设置）。
     */
    fun parseM3u(text: String, live: Live? = null, baseUrl: String = ""): LivePlaylist {
        val builder = Builder(live, baseUrl)
        val settings = Settings()
        var playlistCatchup: Catchup? = null
        var playlistShift: Double? = null
        val epgUrls = ArrayList<String>()
        var info: ExtInf? = null
        var nextGroup: String? = null
        var current: ChannelDraft? = null

        for (raw in lines(text)) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            when {
                settings.matches(line) -> settings.apply(line)
                line.startsWith("#EXTM3U", ignoreCase = true) -> {
                    val attrs = Attributes(line)
                    for (key in listOf("x-tvg-url", "url-tvg", "tvg-url")) {
                        attrs[key]?.split(',')?.map(String::trim)?.filter(String::isNotEmpty)?.forEach { url ->
                            val resolved = UrlResolver.resolve(baseUrl, url)
                            if (resolved !in epgUrls) epgUrls += resolved
                        }
                    }
                    playlistCatchup = catchupFrom(attrs) ?: playlistCatchup
                    playlistShift = attrs["tvg-shift"]?.toDoubleOrNull() ?: playlistShift
                }
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    val comma = firstUnquotedComma(line)
                    val head = if (comma < 0) line else line.substring(0, comma)
                    val name = if (comma < 0) "" else line.substring(comma + 1).trim()
                    val attrs = Attributes(head)
                    info = ExtInf(name, attrs, nextGroup ?: attrs["group-title"])
                    nextGroup = null
                    current = null
                }
                line.startsWith("#EXTGRP:", ignoreCase = true) -> {
                    val name = line.substringAfter(':').trim()
                    val pending = info
                    if (pending != null && current == null) pending.group = name else nextGroup = name
                }
                line.startsWith("#") -> Unit
                else -> {
                    val pending = info ?: continue
                    if (!isAcceptable(stripSuffixes(line))) {
                        settings.clear()
                        continue
                    }
                    val draft = current ?: builder.group(pending.group.orEmpty().ifBlank { DEFAULT_GROUP })
                        .channel(pending.name.ifBlank { pending.attrs["tvg-name"].orEmpty() })
                        .also { pending.applyTo(it, playlistCatchup, playlistShift) }
                    current = draft
                    builder.addSource(draft, line, settings, pending.headers())
                    settings.clear()
                }
            }
        }
        return builder.build(epgUrls = epgUrls, playlistCatchup = playlistCatchup)
    }

    private class ExtInf(val name: String, val attrs: Attributes, var group: String?) {
        fun applyTo(draft: ChannelDraft, playlistCatchup: Catchup?, playlistShift: Double?) {
            attrs["tvg-id"]?.takeIf(String::isNotBlank)?.let { if (draft.tvgId == null) draft.tvgId = it }
            attrs["tvg-name"]?.takeIf(String::isNotBlank)?.let { if (draft.tvgName == null) draft.tvgName = it }
            attrs["tvg-logo"]?.takeIf(String::isNotBlank)?.let { if (draft.logo == null) draft.logo = it }
            attrs["tvg-chno"]?.takeIf(String::isNotBlank)?.let { if (draft.number.isEmpty()) draft.number = it }
            (attrs["tvg-shift"]?.toDoubleOrNull() ?: playlistShift)?.let { if (draft.tvgShift == null) draft.tvgShift = it }
            if (draft.catchup == null) draft.catchup = decide(catchupFrom(attrs), playlistCatchup)
        }

        /** EXTINF 上的 `http-user-agent` / `http-referrer`（Kodi 扩展）。 */
        fun headers(): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            attrs["http-user-agent"]?.takeIf(String::isNotBlank)?.let { out["User-Agent"] = it }
            (attrs["http-referrer"] ?: attrs["http-referer"])?.takeIf(String::isNotBlank)?.let { out["Referer"] = it }
            return out
        }
    }

    /** `#EXTM3U` / `#EXTINF` 属性（规范 §6.3 的属性正则，大小写不敏感，支持双引号、单引号、裸值）。 */
    private class Attributes(private val text: String) {
        private val cache = HashMap<String, String?>()

        operator fun get(key: String): String? = cache.getOrPut(key) {
            val regex = Regex("(?:^|\\s)" + Regex.escape(key) + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s,]+))", RegexOption.IGNORE_CASE)
            val m = regex.find(text) ?: return@getOrPut null
            (m.groups[1] ?: m.groups[2] ?: m.groups[3])?.value?.trim()
        }
    }

    private fun firstUnquotedComma(line: String): Int {
        var quote = 0.toChar()
        for (i in line.indices) {
            val c = line[i]
            if (quote != 0.toChar()) {
                if (c == quote) quote = 0.toChar()
            } else if (c == '"' || c == '\'') {
                quote = c
            } else if (c == ',') {
                return i
            }
        }
        return -1
    }

    private fun catchupFrom(attrs: Attributes): Catchup? {
        val type = attrs["catchup"] ?: attrs["catchup-type"]
        val source = attrs["catchup-source"]
        val replace = attrs["catchup-replace"]
        val days = (attrs["catchup-days"] ?: attrs["timeshift"] ?: attrs["tvg-rec"])?.toDoubleOrNull()?.toInt()
        val correction = attrs["catchup-correction"]?.toDoubleOrNull()?.let { (it * 3600).toLong() }
        if (type.isNullOrBlank() && source.isNullOrBlank() && replace.isNullOrBlank() && days == null) return null
        return Catchup(
            type = type.orEmpty(),
            source = source.orEmpty(),
            replace = replace.orEmpty(),
            days = days ?: 0,
            correction = correction ?: 0,
        )
    }

    /** FongMi `Catchup.decide`：频道级可用就用频道级，否则用列表级（频道单独给的天数保留）。 */
    private fun decide(channel: Catchup?, playlist: Catchup?): Catchup? {
        if (channel != null && isUsable(channel)) return channel
        if (playlist != null && isUsable(playlist)) {
            return if (channel != null && channel.days > 0) playlist.copy(days = channel.days) else playlist
        }
        return channel?.takeIf { it.days > 0 || it.replace.isNotBlank() }
    }

    private fun isUsable(catchup: Catchup): Boolean =
        catchup.source.isNotBlank() || catchup.type.lowercase() in setOf("shift", "timeshift", "flussonic", "flussonic-hls", "flussonic-ts", "fs", "xc")

    // ------------------------------------------------------------------------------------------
    // JSON 分组（形态 B 与 FongMi JSON 列表）
    // ------------------------------------------------------------------------------------------

    /**
     * 分组 JSON（规范 §6.1 形态 B / FongMi `Group`）：
     * `[{"group"|"name":"央视_密码","pass":"…","channels"|"channel":[{"name","urls"|"url":[…],"number","logo",
     * "epg","tvgId","tvgName","ua","referer","origin","header","catchup","format","parse","click"}],"groups":[…]}]`。
     * 分组级 `header`/`ua`/`referer`/`origin`/`epg` 被子分组与频道继承；子分组递归。
     * 频道 `epg` 不含 `://`、`/`、`{` 且不以 `.xml` 结尾时视为 tvg-id。
     */
    fun parseGroups(element: JsonElement, live: Live? = null, baseUrl: String = ""): LivePlaylist {
        val builder = Builder(live, baseUrl)
        val array = element as? JsonArray ?: (element as? JsonObject)?.let { JsonArray(listOf(it)) } ?: JsonArray(emptyList())
        parseGroupArray(array, builder, Inherited(emptyMap(), null))
        return builder.build(epgUrls = emptyList(), playlistCatchup = null)
    }

    private class Inherited(val headers: Map<String, String>, val epg: String?)

    private fun parseGroupArray(array: JsonArray, builder: Builder, inherited: Inherited) {
        for (item in array) {
            val obj = item as? JsonObject ?: continue
            val headers = LinkedHashMap(inherited.headers)
            headers.putAll(Headers.canonical(obj["header"].toHeaderMap()))
            obj.str("ua")?.let { headers.putHeader("User-Agent", it) }
            obj.str("referer")?.let { headers.putHeader("Referer", it) }
            obj.str("origin")?.let { headers.putHeader("Origin", it) }
            val scope = Inherited(headers, obj.str("epg") ?: inherited.epg)
            val name = obj.str("group", "name").orEmpty()
            val channels = (obj["channels"] ?: obj["channel"]) as? JsonArray
            if (channels != null) {
                val group = builder.group(name.ifBlank { DEFAULT_GROUP }, obj.str("pass"))
                for (ch in channels) parseChannel(ch as? JsonObject ?: continue, group, builder, scope)
            }
            (obj["groups"] as? JsonArray)?.let { parseGroupArray(it, builder, scope) }
        }
    }

    private fun parseChannel(obj: JsonObject, group: GroupDraft, builder: Builder, scope: Inherited) {
        val name = obj.str("name") ?: return
        val urls = obj["urls"].toStringList().ifEmpty { obj["url"].toStringList() }
        if (urls.isEmpty()) return
        val settings = Settings()
        val headers = LinkedHashMap(scope.headers)
        headers.putAll(Headers.canonical(obj["header"].toHeaderMap()))
        obj.str("ua")?.let { headers.putHeader("User-Agent", it) }
        obj.str("referer")?.let { headers.putHeader("Referer", it) }
        obj.str("origin")?.let { headers.putHeader("Origin", it) }
        settings.click = obj.str("click")
        settings.format = obj.str("format")?.let(::formatMime)
        settings.parse = obj["parse"].toLongLenient()?.toInt()
        (obj["drm"] as? JsonObject)?.let { drm ->
            settings.drmType = drm.str("type")
            settings.drmKey = drm.str("key")
            settings.forceKey = drm["forceKey"].primitiveContent()?.toBoolean() ?: false
        }
        if (!urls.any { isAcceptable(builder.resolve(stripSuffixes(it))) }) return
        val draft = group.channel(name)
        obj.str("number")?.let { if (draft.number.isEmpty()) draft.number = it }
        obj.str("logo")?.let { if (draft.logo == null) draft.logo = it }
        obj.str("tvgId", "tvg-id", "tvgid")?.let { if (draft.tvgId == null) draft.tvgId = it }
        obj.str("tvgName", "tvg-name", "tvgname")?.let { if (draft.tvgName == null) draft.tvgName = it }
        (obj.str("epg") ?: scope.epg)?.let { if (draft.epg == null) draft.epg = it }
        (obj["catchup"] as? JsonObject)?.let { c ->
            if (draft.catchup == null) {
                draft.catchup = Catchup(
                    type = c.str("type").orEmpty(),
                    source = c.str("source").orEmpty(),
                    regex = c.str("regex").orEmpty(),
                    replace = c.str("replace").orEmpty(),
                    days = c["days"].toLongLenient()?.toInt() ?: 0,
                )
            }
        }
        for (url in urls) builder.addSource(draft, url, settings, headers)
    }

    // ------------------------------------------------------------------------------------------
    // 构建与继承
    // ------------------------------------------------------------------------------------------

    private class ChannelDraft(val name: String) {
        var number = ""
        var logo: String? = null
        var tvgId: String? = null
        var tvgName: String? = null
        var epg: String? = null
        var catchup: Catchup? = null
        var tvgShift: Double? = null
        val sources = ArrayList<LiveSource>()
    }

    private class GroupDraft(val name: String, var password: String?) {
        val channels = LinkedHashMap<String, ChannelDraft>()
        fun channel(name: String): ChannelDraft = channels.getOrPut(name) { ChannelDraft(name) }
    }

    private class Builder(val live: Live?, val baseUrl: String) {
        private val groups = LinkedHashMap<String, GroupDraft>()

        /** 分组名里的 `_` 拆出密码（FongMi `Group.parse`）；同名分组合并。 */
        fun group(rawName: String, explicitPassword: String? = null): GroupDraft {
            var name = rawName.trim()
            var password = explicitPassword?.takeIf(String::isNotBlank)
            if (name.contains('_')) {
                val split = name.split('_', limit = 2)
                name = split[0].trim()
                if (live?.pass != true && password == null) password = split[1].takeIf(String::isNotBlank)
            }
            if (live?.pass == true) password = null
            if (name.isEmpty()) name = DEFAULT_GROUP
            val group = groups.getOrPut(name) { GroupDraft(name, password) }
            if (group.password == null && password != null) group.password = password
            return group
        }

        fun resolve(url: String): String = if (UrlResolver.isRelative(url)) UrlResolver.resolve(baseUrl, url) else url

        /** `地址|头$线路名`：拆出请求头与线路名，合并设置行与 [extraHeaders]，丢弃不支持的协议与重复地址。 */
        fun addSource(draft: ChannelDraft, raw: String, settings: Settings, extraHeaders: Map<String, String> = emptyMap()) {
            var text = raw.trim()
            var lineName = ""
            val dollar = text.lastIndexOf('$')
            if (dollar > 0) {
                val suffix = text.substring(dollar + 1)
                if (!suffix.contains("://") && !suffix.contains('/') && text.substring(0, dollar).contains("://")) {
                    lineName = suffix.trim()
                    text = text.substring(0, dollar).trim()
                }
            }
            val pipe = text.indexOf('|')
            val inline = if (pipe >= 0) text.substring(pipe + 1) else ""
            val url = resolve((if (pipe >= 0) text.substring(0, pipe) else text).trim())
            if (!isAcceptable(url)) return
            if (draft.sources.any { it.url == url }) return

            val headers = LinkedHashMap<String, String>()
            headers.putAll(extraHeaders)
            settings.headers().forEach { (k, v) -> headers.putHeader(k, v) }
            val local = Settings()
            if (inline.isNotEmpty()) local.addHeaderPairs(inline)
            local.headers().forEach { (k, v) -> headers.putHeader(k, v) }
            draft.sources += LiveSource(
                url = url,
                name = lineName,
                headers = headers,
                format = local.format ?: settings.format,
                drm = local.drm() ?: settings.drm(),
                parse = (settings.parse ?: 0) == 1,
                click = settings.click,
            )
        }

        fun build(epgUrls: List<String>, playlistCatchup: Catchup?): LivePlaylist {
            var counter = 0
            val liveHeaders = live?.headers.orEmpty()
            val liveCatchup = live?.catchup?.takeIf { it.source.isNotBlank() || it.type.isNotBlank() }
            val liveEpg = live?.epg?.takeIf(String::isNotBlank)
            val liveLogo = live?.logo?.takeIf(String::isNotBlank)
            val out = ArrayList<LiveGroup>()
            for (group in groups.values) {
                val channels = ArrayList<LiveChannel>()
                for (draft in group.channels.values) {
                    if (draft.sources.isEmpty()) continue
                    val number = draft.number.ifBlank { (++counter).toString().padStart(3, '0') }
                    var tvgId = draft.tvgId
                    var epg = draft.epg
                    // 不像地址/模板/xml 的 epg 是 tvg-id（规范 §6.1）
                    if (epg != null && !looksLikeEpgUrl(epg)) {
                        if (tvgId == null) tvgId = epg
                        epg = null
                    }
                    val sources = draft.sources.map { source ->
                        val headers = LinkedHashMap(liveHeaders)
                        source.headers.forEach { (k, v) -> headers.putHeader(k, v) }
                        source.copy(headers = headers, click = source.click ?: live?.click?.takeIf(String::isNotBlank))
                    }
                    var channel = LiveChannel(
                        name = draft.name,
                        number = number,
                        logo = draft.logo,
                        sources = sources,
                        group = group.name,
                        tvgId = tvgId,
                        tvgName = draft.tvgName,
                        epg = epg,
                        catchup = draft.catchup ?: playlistCatchup ?: liveCatchup,
                        tvgShift = draft.tvgShift,
                    )
                    if (liveEpg != null && liveEpg.contains('{') && !(channel.epg ?: "").startsWith("http")) {
                        channel = channel.copy(epg = liveEpg)
                    }
                    if (liveLogo != null && liveLogo.contains('{') && !(channel.logo ?: "").startsWith("http")) {
                        channel = channel.copy(logo = EpgTemplates.logoUrl(liveLogo, channel))
                    }
                    channels += channel
                }
                if (channels.isNotEmpty()) out += LiveGroup(group.name, channels, group.password)
            }
            return LivePlaylist(out, epgUrls, playlistCatchup)
        }
    }

    private fun looksLikeEpgUrl(value: String): Boolean =
        value.contains("://") || value.contains('/') || value.contains('{') || value.lowercase().endsWith(".xml")

    private fun stripSuffixes(raw: String): String {
        var text = raw.trim()
        val pipe = text.indexOf('|')
        if (pipe >= 0) text = text.substring(0, pipe)
        val dollar = text.lastIndexOf('$')
        if (dollar > 0 && text.substring(0, dollar).contains("://")) text = text.substring(0, dollar)
        return text.trim()
    }

    private fun isAcceptable(url: String): Boolean {
        val lower = url.trim().lowercase()
        return ACCEPTED_SCHEMES.any(lower::startsWith) || UrlResolver.isRelative(url.trim())
    }

    private fun lines(text: String): List<String> = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')

    /** `hls` → HLS MIME，`mpd`/`dash` → DASH MIME，其它原样（FongMi `Setting.format`）。 */
    internal fun formatMime(value: String): String = when (value.trim().lowercase()) {
        "hls", "m3u8" -> "application/x-mpegURL"
        "mpd", "dash" -> "application/dash+xml"
        else -> value.trim()
    }

    // ------------------------------------------------------------------------------------------
    // 设置行（FongMi `LiveParser.Setting`）
    // ------------------------------------------------------------------------------------------

    private class Settings {
        var ua: String? = null
        var referer: String? = null
        var origin: String? = null
        var click: String? = null
        var format: String? = null
        var parse: Int? = null
        var drmType: String? = null
        var drmKey: String? = null
        var forceKey = false
        val header = LinkedHashMap<String, String>()
        val drmHeader = LinkedHashMap<String, String>()

        fun matches(line: String): Boolean =
            SETTING.containsMatchIn(line) || line.startsWith("#EXTHTTP:", true) || line.startsWith("#EXTVLCOPT:", true) ||
                line.startsWith("#KODIPROP:", true)

        fun apply(line: String) {
            val lower = line.lowercase()
            when {
                lower.startsWith("ua=") -> ua = value(line)
                lower.startsWith("parse=") -> parse = value(line).toIntOrNull()
                lower.startsWith("click=") -> click = line.substringAfter('=').trim()
                lower.startsWith("header=") -> json(line.substringAfter('='))
                lower.startsWith("format=") -> format = formatMime(value(line))
                lower.startsWith("origin=") -> origin = value(line)
                lower.startsWith("referer=") -> referer = value(line)
                lower.startsWith("forcekey=") -> forceKey = value(line).toBoolean()
                lower.startsWith("#exthttp:") -> json(line.substringAfter(':'))
                lower.startsWith("#extvlcopt:") -> vlc(line.substringAfter(':').trim())
                lower.startsWith("#kodiprop:") -> kodi(line.substringAfter(':').trim())
            }
        }

        private fun value(line: String): String = line.substringAfter('=').trim().trim('"', '\'')

        private fun json(text: String) {
            val obj = try {
                LenientJson.parse(text.trim()) as? JsonObject
            } catch (_: Exception) {
                null
            } ?: return
            obj.toHeaderMap().forEach { (k, v) -> header.putHeader(k, v) }
        }

        private fun vlc(option: String) {
            val key = option.substringBefore('=').trim().lowercase()
            val v = option.substringAfter('=', "").trim().trim('"', '\'')
            if (v.isEmpty()) return
            when (key) {
                "http-user-agent" -> ua = v
                "http-referrer", "http-referer" -> referer = v
                "http-origin" -> origin = v
                "http-cookie" -> header.putHeader("Cookie", v)
            }
        }

        private fun kodi(option: String) {
            val key = option.substringBefore('=').trim().lowercase()
            val v = option.substringAfter('=', "").trim()
            when (key) {
                "inputstream.adaptive.manifest_type" -> format = formatMime(v)
                "inputstream.adaptive.license_type" -> drmType = v
                "inputstream.adaptive.license_key" -> licenseKey(v)
                "inputstream.adaptive.drm_legacy" -> {
                    val split = v.split('|', limit = 2)
                    drmType = split[0].trim()
                    if (split.size > 1) licenseKey(split[1].trim())
                }
                "inputstream.adaptive.stream_headers", "inputstream.adaptive.common_headers" -> addHeaderPairs(v)
            }
        }

        /** `url|头|…`：第一段是许可证地址（或 ClearKey 的 `kid:key`），后面的 `k=v&…` 段是许可证请求头。 */
        private fun licenseKey(value: String) {
            val parts = value.split('|')
            drmKey = parts[0].trim()
            for (part in parts.drop(1)) if (part.contains('=')) pairs(part, drmHeader)
        }

        /** `k=v&k2=v2`（Kodi `stream_headers` 与地址后的 `|` 段）；`drmScheme`/`drmLicense` 是 DRM 参数。 */
        fun addHeaderPairs(text: String) {
            for (segment in text.split('|')) pairs(segment, header)
        }

        private fun pairs(text: String, target: MutableMap<String, String>) {
            for (param in text.split('&')) {
                val index = param.indexOf('=')
                if (index <= 0) continue
                val k = param.substring(0, index).trim().trim('"')
                val v = param.substring(index + 1).trim().trim('"')
                when (k) {
                    "drmScheme" -> drmType = v
                    "drmLicense" -> licenseKey(v)
                    else -> if (k.isNotEmpty()) target.putHeader(k, v)
                }
            }
        }

        fun headers(): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            header.forEach { (k, v) -> out.putHeader(k, v) }
            ua?.takeIf(String::isNotBlank)?.let { out.putHeader("User-Agent", it) }
            referer?.takeIf(String::isNotBlank)?.let { out.putHeader("Referer", it) }
            origin?.takeIf(String::isNotBlank)?.let { out.putHeader("Origin", it) }
            return out
        }

        fun drm(): Drm? {
            val type = drmType?.let(::drmType) ?: return null
            val key = drmKey?.takeIf(String::isNotBlank) ?: return null
            val resolvedKey = if (type == "clearkey") clearKey(key) else key
            return Drm(type = type, key = resolvedKey, forceKey = forceKey, headers = LinkedHashMap(drmHeader))
        }

        fun clear() {
            ua = null
            referer = null
            origin = null
            click = null
            format = null
            parse = null
            drmType = null
            drmKey = null
            forceKey = false
            header.clear()
            drmHeader.clear()
        }
    }

    /** Kodi / ExoPlayer DRM 方案名 → [Drm.type]。 */
    internal fun drmType(value: String): String? = when (value.trim().lowercase()) {
        "com.widevine.alpha", "widevine" -> "widevine"
        "com.microsoft.playready", "playready" -> "playready"
        "org.w3.clearkey", "clearkey", "com.clearkey.alpha" -> "clearkey"
        else -> null
    }

    /**
     * ClearKey：地址或 JSON 原样返回；`kid:key[,kid:key]`（十六进制）转成 W3C ClearKey JSON
     * （`{"keys":[{"kty":"oct","k","kid"}],"type":"temporary"}`，base64url 无填充），ExoPlayer 可以直接用作本地许可证。
     */
    internal fun clearKey(value: String): String {
        val text = value.trim().trim('"')
        if (text.startsWith("http", ignoreCase = true) || text.startsWith("{")) return text
        val pairs = text.removePrefix("{").removeSuffix("}").split(',').mapNotNull { pair ->
            val kv = pair.trim().trim('"').split(':').map { it.trim().trim('"') }
            if (kv.size != 2) return@mapNotNull null
            val kid = hex(kv[0]) ?: return@mapNotNull null
            val key = hex(kv[1]) ?: return@mapNotNull null
            kid to key
        }
        if (pairs.isEmpty()) return text
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val keys = pairs.joinToString(",") { (kid, key) ->
            "{\"kty\":\"oct\",\"k\":\"${encoder.encodeToString(key)}\",\"kid\":\"${encoder.encodeToString(kid)}\"}"
        }
        return "{\"keys\":[$keys],\"type\":\"temporary\"}"
    }

    private fun hex(text: String): ByteArray? {
        val clean = text.replace("-", "")
        if (clean.isEmpty() || clean.length % 2 != 0 || !clean.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
        return ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }
}
