package com.github.mytv.box.spider

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.github.mytv.box.tvbox.Drm
import com.github.mytv.box.tvbox.LocalEndpoint
import com.github.mytv.box.tvbox.PlayTarget
import com.github.mytv.box.tvbox.PlayUrlParser
import com.github.mytv.box.tvbox.Quality
import com.github.mytv.box.tvbox.SkipSegment
import com.github.mytv.box.tvbox.SUB_TYPE_FILTER_KEY
import com.github.mytv.box.tvbox.Subtitle
import com.github.mytv.box.tvbox.VodClass
import com.github.mytv.box.tvbox.VodDetail
import com.github.mytv.box.tvbox.VodFilter
import com.github.mytv.box.tvbox.VodFilterValue
import com.github.mytv.box.tvbox.VodHome
import com.github.mytv.box.tvbox.VodItem
import com.github.mytv.box.tvbox.VodPage
import com.github.mytv.box.tvbox.VodStyle
import org.jsoup.Jsoup
import java.io.StringReader
import java.util.Locale

/**
 * 爬虫（type 3 jar / JS / Python）与 type 4 接口返回 JSON 的统一解析（规范 §4.3.5、§5.1）。
 *
 * 容错原则：字段缺失给默认值，数字/字符串混用都认，单个条目坏了只丢该条；整体不是 JSON 时按空结果处理
 * （爬虫失败常见返回 `""` 或 HTML 错误页）。
 */
object SpiderResultParser {

    /**
     * 首页：`homeContent` 给分类、筛选与推荐；`homeVideoContent` 的 `list` 非空时覆盖推荐（规范 §4.3.4）。
     * [categories] 是站点的 `categories`：非空时按它的顺序过滤分类（一个都对不上则保留全部）。
     */
    fun home(home: String?, homeVideo: String?, categories: List<String> = emptyList()): VodHome {
        val root = obj(home)
        val parsed = array(root?.get("class")).mapNotNull { (it as? JsonObject)?.let(::toClass) }
        val rawFilters = LinkedHashMap<String, List<VodFilter>>()
        (root?.get("filters") as? JsonObject)?.entrySet()?.forEach { (typeId, value) ->
            val groups = array(value).mapNotNull { (it as? JsonObject)?.let(::toFilter) }
            if (groups.isNotEmpty()) rawFilters[typeId] = groups
        }
        val (classes, filters) = foldSubTypes(parsed, rawFilters)
        val videoItems = items(obj(homeVideo)?.get("list"))
        val items = videoItems.ifEmpty { items(root?.get("list")) }
        return VodHome(classes = filterClasses(classes, categories), items = items, filters = filters)
    }

    /** 分类 / 文件夹下一级：`{page, pagecount, list}`；没给总页数时有数据就假定还有下一页。 */
    fun page(json: String?, requestedPage: Int): VodPage {
        val root = obj(json)
        val items = items(root?.get("list"))
        val current = int(root?.get("page"))?.takeIf { it > 0 } ?: requestedPage.coerceAtLeast(1)
        val pageCount = int(root?.get("pagecount"))?.takeIf { it > 0 }
            ?: if (items.isEmpty()) current else current + 1
        return VodPage(page = current, pageCount = pageCount, items = items)
    }

    fun search(json: String?): List<VodItem> = items(obj(json)?.get("list"))

    /** 详情：取 `list` 里 `vod_id` 与请求一致的那条，没有则取第一条。 */
    fun detail(json: String?, vodId: String): VodDetail? {
        val list = array(obj(json)?.get("list")).mapNotNull { it as? JsonObject }
        val vod = list.firstOrNull { str(it, "vod_id") == vodId } ?: list.firstOrNull() ?: return null
        return VodDetail(
            vodId = str(vod, "vod_id") ?: vodId,
            vodName = str(vod, "vod_name").orEmpty(),
            vodPic = str(vod, "vod_pic")?.let { proxyUrl(it) },
            typeName = str(vod, "type_name"),
            vodYear = str(vod, "vod_year"),
            vodArea = str(vod, "vod_area"),
            vodRemarks = str(vod, "vod_remarks"),
            vodActor = str(vod, "vod_actor")?.let(::cleanText),
            vodDirector = str(vod, "vod_director")?.let(::cleanText),
            vodContent = str(vod, "vod_content")?.let(::cleanText),
            lines = PlayUrlParser.parse(str(vod, "vod_play_from"), str(vod, "vod_play_url")),
        )
    }

    /**
     * 播放（规范 §5.1 / §5.2）。
     * - `needsParse = parse == 1 || jx == 1`（`parse` 数字或字符串都认）；
     * - `jx = jx == 1 || (playUrl 为空 && flag ∈ vipFlags)`；
     * - `playUrl`：爬虫给的优先，否则站点的；
     * - 请求头：站点头为底，爬虫 `header` 覆盖。
     */
    fun play(
        json: String?,
        flag: String,
        episodeUrl: String,
        vipFlags: List<String> = emptyList(),
        sitePlayUrl: String? = null,
        siteHeaders: Map<String, String> = emptyMap(),
    ): PlayTarget {
        val root = obj(json) ?: JsonObject()
        val parse = int(root.get("parse")) ?: 0
        val jxFlag = int(root.get("jx")) ?: 0
        val playUrl = str(root, "playUrl") ?: sitePlayUrl?.trim().orEmpty()
        val realFlag = str(root, "flag") ?: flag
        val (qualities, selected) = urls(root.get("url"))
        val needsParse = parse == 1 || jxFlag == 1
        // url 为空 + parse=1：把原始剧集地址交给解析/嗅探（§5.2「sniff_url 场景」）；parse=0 + 空 url 由调用方报错
        val url = proxyUrl(selected?.takeIf(String::isNotEmpty) ?: if (needsParse) episodeUrl else "")
        val headers = LinkedHashMap(siteHeaders).apply { putAll(headerMap(root.get("header") ?: root.get("headers"))) }
        return PlayTarget(
            url = url,
            headers = headers,
            needsParse = needsParse,
            flag = realFlag,
            playUrl = playUrl,
            jx = jxFlag == 1 || (playUrl.isEmpty() && vipFlags.contains(realFlag)),
            qualities = qualities.map { Quality(it.name, proxyUrl(it.url)) },
            subtitles = array(root.get("subs")).mapNotNull { (it as? JsonObject)?.let(::toSubtitle) },
            danmaku = danmaku(root.get("danmaku")),
            drm = (root.get("drm") as? JsonObject)?.let(::toDrm),
            skips = array(root.get("skips")).mapNotNull { (it as? JsonObject)?.let(::toSkip) },
            positionMs = long(root.get("position"))?.takeIf { it > 0 },
            format = str(root, "format"),
            click = str(root, "click"),
            message = str(root, "msg"),
        )
    }

    /** `action` 返回原 JSON 文本；空串 / 非 JSON 返回 null。 */
    fun action(json: String?): String? {
        val text = json?.trim().orEmpty()
        if (text.isEmpty()) return null
        return if (parse(text) != null) text else null
    }

    /** `proxy://do=xx&...` → `http://127.0.0.1:<port>/proxy?do=xx&...`；Python 的 `127.0.0.1:UndCover` 占位符同理替换。 */
    fun proxyUrl(url: String): String = when {
        url.startsWith("proxy://") -> LocalEndpoint.proxyUrl() + "?" + url.removePrefix("proxy://").removePrefix("?")
        url.contains("127.0.0.1:UndCover") -> url.replace("127.0.0.1:UndCover", "127.0.0.1:" + LocalEndpoint.port)
        else -> url
    }

    // ------------------------------------------------------------------------------------------

    fun parse(text: String?): JsonElement? {
        val t = text?.trim()?.removePrefix("﻿").orEmpty()
        if (t.isEmpty() || (t[0] != '{' && t[0] != '[')) return null
        return try {
            val reader = JsonReader(StringReader(t)).apply { strictness = Strictness.LENIENT }
            JsonParser.parseReader(reader)
        } catch (_: Exception) {
            null
        }
    }

    private fun obj(text: String?): JsonObject? = parse(text) as? JsonObject

    internal fun items(element: JsonElement?): List<VodItem> = array(element).mapNotNull { (it as? JsonObject)?.let(::toItem) }

    private fun toItem(o: JsonObject): VodItem? {
        val id = str(o, "vod_id") ?: return null
        val style = (o.get("style") as? JsonObject)?.let { s ->
            VodStyle(type = str(s, "type") ?: "rect", ratio = float(s.get("ratio"))?.takeIf { it > 0 }?.coerceAtMost(4f))
        }
        return VodItem(
            vodId = id,
            vodName = str(o, "vod_name").orEmpty(),
            vodPic = str(o, "vod_pic")?.let { proxyUrl(it) },
            vodRemarks = str(o, "vod_remarks"),
            vodYear = str(o, "vod_year"),
            vodTag = str(o, "vod_tag"),
            action = str(o, "action"),
            style = style,
            typeName = str(o, "vod_class") ?: str(o, "type_name"),
            vodArea = str(o, "vod_area"),
            vodContent = str(o, "vod_content") ?: str(o, "vod_blurb"),
        )
    }

    private fun toClass(o: JsonObject): VodClass? {
        val id = str(o, "type_id") ?: return null
        val parent = (str(o, "type_pid") ?: str(o, "typePid"))?.takeIf { it != "0" }
        return VodClass(
            typeId = id, typeName = str(o, "type_name") ?: id,
            folder = str(o, "type_flag") == "1", parentId = parent,
        )
    }

    /**
     * `type_pid` 给出的二级分类折进「分类」筛选组：一级分类留作 Tab，二级分类成为对应 Tab 下的选项，
     * 原有筛选组接在它后面。没有二级分类时行为不变。
     */
    private fun foldSubTypes(
        classes: List<VodClass>,
        filters: Map<String, List<VodFilter>>,
    ): Pair<List<VodClass>, Map<String, List<VodFilter>>> {
        val ids = classes.mapTo(HashSet()) { it.typeId }
        val byParent = classes.filter { it.parentId != null }.groupBy { it.parentId!! }
        val roots = classes.filter { it.parentId == null || it.parentId !in ids }
        if (roots.isEmpty()) return classes to filters
        val merged = LinkedHashMap(filters)
        roots.forEach { root ->
            val children = ArrayList<VodClass>()
            val seen = HashSet<String>()
            fun collect(parent: String) {
                byParent[parent].orEmpty().forEach { child ->
                    if (seen.add(child.typeId)) {
                        children += child
                        collect(child.typeId)
                    }
                }
            }
            collect(root.typeId)
            if (children.isNotEmpty()) {
                val values = listOf(VodFilterValue("全部", root.typeId)) +
                    children.map { VodFilterValue(it.typeName, it.typeId) }
                val group = VodFilter(key = SUB_TYPE_FILTER_KEY, name = "分类", init = root.typeId, values = values)
                merged[root.typeId] = listOf(group) + filters[root.typeId].orEmpty()
            }
        }
        return roots to merged
    }

    private fun toFilter(o: JsonObject): VodFilter? {
        val key = str(o, "key") ?: return null
        val values = array(o.get("value")).mapNotNull { v ->
            (v as? JsonObject)?.let { VodFilterValue(name = str(it, "n").orEmpty(), value = rawStr(it, "v").orEmpty()) }
        }
        return VodFilter(key = key, name = str(o, "name") ?: key, init = rawStr(o, "init"), values = values)
    }

    private fun filterClasses(classes: List<VodClass>, categories: List<String>): List<VodClass> {
        val wanted = categories.map(String::trim).filter(String::isNotEmpty)
        if (wanted.isEmpty()) return classes
        val filtered = wanted.mapNotNull { name -> classes.firstOrNull { it.typeName.trim() == name } }
        return filtered.ifEmpty { classes }
    }

    private class Q(val name: String, val url: String)

    /**
     * `url` 的三种形态（§5.1）：字符串；数组（每两个一组 name,url）；对象 `{values:[{n,v}], position}`。
     * 返回（全部画质, 选中的地址）。字符串里装着 JSON 数组/对象的也认。
     */
    private fun urls(element: JsonElement?): Pair<List<Q>, String?> {
        val value = when {
            element == null || element is JsonNull -> return emptyList<Q>() to null
            element is JsonPrimitive -> {
                val text = element.asString.trim()
                if (text.startsWith("[") || text.startsWith("{")) parse(text) ?: return emptyList<Q>() to text else return emptyList<Q>() to text
            }
            else -> element
        }
        val list = ArrayList<Q>()
        var position = 0
        when (value) {
            is JsonArray -> {
                var i = 0
                while (i + 1 < value.size()) {
                    val name = prim(value[i]).orEmpty()
                    val url = prim(value[i + 1]).orEmpty()
                    if (url.isNotEmpty()) list += Q(name.ifEmpty { "画质${list.size + 1}" }, url)
                    i += 2
                }
            }
            is JsonObject -> {
                array(value.get("values")).forEach { v ->
                    val o = v as? JsonObject ?: return@forEach
                    val url = rawStr(o, "v").orEmpty()
                    if (url.isNotEmpty()) list += Q(str(o, "n") ?: "画质${list.size + 1}", url)
                }
                position = int(value.get("position")) ?: 0
            }
            else -> Unit
        }
        if (list.isEmpty()) return emptyList<Q>() to ""
        val selected = list[position.coerceIn(0, list.lastIndex)].url
        return (if (list.size > 1) list else emptyList()) to selected
    }

    private fun toSubtitle(o: JsonObject): Subtitle? {
        val url = rawStr(o, "url")?.takeIf(String::isNotEmpty) ?: return null
        val format = str(o, "format") ?: mimeOf(url)
        return Subtitle(url = proxyUrl(url), name = str(o, "name").orEmpty(), lang = str(o, "lang"), mimeType = format, flag = int(o.get("flag")) ?: 0)
    }

    /** 字幕 MIME 由扩展名推断（SDK 的 `Sub.format` 规则）。 */
    fun mimeOf(url: String): String? {
        val path = url.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
        return when {
            path.endsWith(".srt") -> "application/x-subrip"
            path.endsWith(".vtt") -> "text/vtt"
            path.endsWith(".ass") || path.endsWith(".ssa") -> "text/x-ssa"
            path.endsWith(".ttml") || path.endsWith(".xml") || path.endsWith(".dfxp") -> "application/ttml+xml"
            else -> null
        }
    }

    private fun danmaku(element: JsonElement?): String? = when (element) {
        is JsonPrimitive -> element.asString.trim().takeIf(String::isNotEmpty)?.let(::proxyUrl)
        is JsonArray -> element.firstNotNullOfOrNull { (it as? JsonObject)?.let { o -> rawStr(o, "url")?.takeIf(String::isNotEmpty) } ?: prim(it) }?.let(::proxyUrl)
        is JsonObject -> rawStr(element, "url")?.takeIf(String::isNotEmpty)?.let(::proxyUrl)
        else -> null
    }

    private fun toDrm(o: JsonObject): Drm? {
        val type = str(o, "type")?.lowercase(Locale.ROOT) ?: return null
        return Drm(type = type, key = rawStr(o, "key").orEmpty(), forceKey = bool(o.get("forceKey")), headers = headerMap(o.get("header")))
    }

    private fun toSkip(o: JsonObject): SkipSegment? {
        val type = str(o, "type") ?: return null
        val start = long(o.get("start")) ?: return null
        return SkipSegment(type = type, startMs = start, endMs = long(o.get("end")))
    }

    /** 请求头：对象，或字符串化的 JSON 对象。 */
    fun headerMap(element: JsonElement?): Map<String, String> {
        val o = when (element) {
            is JsonObject -> element
            is JsonPrimitive -> parse(element.asString) as? JsonObject
            else -> null
        } ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        for ((k, v) in o.entrySet()) {
            val value = prim(v) ?: continue
            if (k.isNotBlank()) out[k.trim()] = value.trim()
        }
        return out
    }

    /** 简介等字段可能带 HTML：去标签与实体（等价 Jsoup `text()`）；纯文本原样 trim。 */
    private fun cleanText(text: String): String? {
        val t = text.trim()
        if (t.isEmpty()) return null
        if (!t.contains('<') && !t.contains('&')) return t
        return Jsoup.parse(t).text().trim().ifEmpty { null }
    }

    private fun array(element: JsonElement?): List<JsonElement> = when (element) {
        is JsonArray -> element.toList()
        is JsonPrimitive -> (parse(element.asString) as? JsonArray)?.toList().orEmpty()
        else -> emptyList()
    }

    private fun prim(element: JsonElement?): String? =
        (element as? JsonPrimitive)?.asString ?: (element as? JsonObject)?.toString() ?: (element as? JsonArray)?.toString()

    /** trim 后非空的原始值。 */
    private fun str(o: JsonObject, key: String): String? = (o.get(key) as? JsonPrimitive)?.asString?.trim()?.takeIf(String::isNotEmpty)

    /** 不 trim（筛选值、地址等保持原样）。 */
    private fun rawStr(o: JsonObject, key: String): String? = (o.get(key) as? JsonPrimitive)?.asString

    private fun int(element: JsonElement?): Int? = long(element)?.let { if (it in Int.MIN_VALUE..Int.MAX_VALUE) it.toInt() else null }

    private fun long(element: JsonElement?): Long? {
        val p = element as? JsonPrimitive ?: return null
        if (p.isBoolean) return if (p.asBoolean) 1 else 0
        val text = p.asString.trim()
        return text.toLongOrNull() ?: text.toDoubleOrNull()?.takeIf { it.isFinite() }?.toLong()
    }

    private fun float(element: JsonElement?): Float? = (element as? JsonPrimitive)?.asString?.trim()?.toFloatOrNull()

    private fun bool(element: JsonElement?): Boolean {
        val p = element as? JsonPrimitive ?: return false
        return if (p.isBoolean) p.asBoolean else p.asString.trim().let { it == "1" || it.equals("true", true) }
    }
}
