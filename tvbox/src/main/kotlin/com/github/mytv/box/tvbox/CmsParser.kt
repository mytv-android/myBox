package com.github.mytv.box.tvbox

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.ErrorHandler
import org.xml.sax.InputSource
import org.xml.sax.SAXParseException
import java.io.StringReader
import java.nio.charset.Charset
import javax.xml.parsers.DocumentBuilderFactory

/** 采集站响应里的一部影片（列表项与详情共用）。 */
internal data class CmsVod(
    val id: String,
    val name: String,
    val pic: String? = null,
    val remarks: String? = null,
    val typeName: String? = null,
    val year: String? = null,
    val area: String? = null,
    val actor: String? = null,
    val director: String? = null,
    val content: String? = null,
    val lines: List<PlayLine> = emptyList(),
    /** 条目自带的 `parse`/`jx` 提示（部分 CMS 变体会给）；null = 没给。 */
    val parse: Int? = null,
) {
    fun toItem() = VodItem(
        vodId = id, vodName = name, vodPic = pic, vodRemarks = remarks,
        vodYear = year, typeName = typeName, vodArea = area, vodContent = content,
    )

    fun toDetail() = VodDetail(
        vodId = id, vodName = name, vodPic = pic, typeName = typeName, vodYear = year, vodArea = area,
        vodRemarks = remarks, vodActor = actor, vodDirector = director, vodContent = content, lines = lines,
    )
}

internal data class CmsResult(
    val classes: List<VodClass> = emptyList(),
    val list: List<CmsVod> = emptyList(),
    val page: Int? = null,
    val pageCount: Int? = null,
    /** 首页顶层 `filters`：typeId → 筛选组；采集站不给时为空（XML 响应没有 filters）。 */
    val filters: Map<String, List<VodFilter>> = emptyMap(),
    /** 响应顶层的 `parse`/`jx` 提示。 */
    val parse: Int? = null,
)

/**
 * MacCMS 采集站响应解析（规范 §4.2.2 XML / §4.2.3 JSON）。
 * 按**内容**嗅探 XML/JSON，而不是按站点 type（§3.4：「接口返回 XML 还是 JSON 与写 0 还是 1 无关」）。
 */
internal object CmsParser {

    fun parse(bytes: ByteArray, charset: Charset?, apiUrl: String): CmsResult {
        val head = String(bytes, 0, minOf(bytes.size, 1024), Charsets.ISO_8859_1)
            .trimStart('\u00EF', '\u00BB', '\u00BF', ' ', '\t', '\r', '\n')
        // XML \u524D\u9762\u53EF\u80FD\u6DF7\u7740 PHP \u8B66\u544A\uFF1A\u53EA\u8981 `<?xml`/`<rss` \u51FA\u73B0\u5728\u7B2C\u4E00\u4E2A `{` \u4E4B\u524D\u5C31\u6309 XML \u5904\u7406
        val xmlAt = listOf(head.indexOf("<?xml"), head.indexOf("<rss")).filter { it >= 0 }.minOrNull()
        val jsonAt = head.indexOf('{')
        val isXml = head.startsWith("<") || (xmlAt != null && (jsonAt < 0 || xmlAt < jsonAt))
        return if (isXml) {
            parseXml(decodeXml(bytes, charset), apiUrl)
        } else {
            parseJson(decodeText(bytes, charset), apiUrl)
        }
    }

    // ---- JSON ----------------------------------------------------------------------------

    fun parseJson(text: String, apiUrl: String): CmsResult {
        val root = runCatching { LenientJson.parse(text) }.getOrNull() as? JsonObject
            // JSON 前面混了 PHP 警告之类的杂质：从第一个 '{' 再试一次
            ?: text.indexOf('{').takeIf { it > 0 }?.let { LenientJson.parse(text.substring(it)) as? JsonObject }
            ?: throw IllegalArgumentException("不是 JSON 对象")
        // 少数变体把数据包在 data 里
        val data = (root["data"] as? JsonObject)?.takeIf { it["list"] is JsonArray || it["class"] is JsonArray } ?: root
        val classes = ((data["class"] ?: root["class"]) as? JsonArray).orEmpty().mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = obj.str("type_id", "id", "tid") ?: return@mapNotNull null
            val name = obj.str("type_name", "name") ?: return@mapNotNull null
            VodClass(id, name, parentId = obj.str("type_pid", "typePid", "pid")?.takeIf { it != "0" })
        }
        val list = (data["list"] as? JsonArray).orEmpty().mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            jsonVod(obj, apiUrl)
        }
        return CmsResult(
            classes = classes,
            list = list,
            filters = parseFilters(data, root),
            page = data.int("page") ?: root.int("page"),
            pageCount = data.int("pagecount", "pageCount", "page_count") ?: root.int("pagecount", "pageCount"),
            parse = parseHint(root),
        )
    }

    /**
     * 首页顶层 `filters`：typeId → 筛选组数组，每组 `{key, name, init?, value: [{n, v}]}`。
     * 苹果 CMS 的 cate/year/area 就长这样；`data` 包了一层时同样认。
     * XML 响应没有 filters，走 CmsResult 的默认值空 Map。
     */
    private fun parseFilters(data: JsonObject, root: JsonObject): Map<String, List<VodFilter>> {
        val raw = ((data["filters"] ?: root["filters"]) as? JsonObject) ?: return emptyMap()
        val out = LinkedHashMap<String, List<VodFilter>>()
        for ((typeId, element) in raw) {
            val groups = (element as? JsonArray).orEmpty().mapNotNull { item ->
                val o = item as? JsonObject ?: return@mapNotNull null
                val key = o.str("key") ?: return@mapNotNull null
                val values = (o["value"] as? JsonArray).orEmpty().mapNotNull { v ->
                    val vo = v as? JsonObject ?: return@mapNotNull null
                    VodFilterValue(name = vo.str("n").orEmpty(), value = vo.str("v").orEmpty())
                }
                VodFilter(key = key, name = o.str("name") ?: key, init = o.str("init"), values = values)
            }
            if (groups.isNotEmpty()) out[typeId] = groups
        }
        return out
    }

    private fun jsonVod(obj: JsonObject, apiUrl: String): CmsVod? {
        val id = obj.str("vod_id", "id") ?: return null
        val name = obj.str("vod_name", "name", "title") ?: return null
        return CmsVod(
            id = id,
            name = HtmlText.clean(name) ?: name,
            pic = fixPic(obj.str("vod_pic", "pic", "img"), apiUrl),
            remarks = obj.str("vod_remarks", "remarks", "note"),
            typeName = obj.str("type_name", "vod_class"),
            year = obj.str("vod_year", "year"),
            area = obj.str("vod_area", "area"),
            actor = obj.str("vod_actor", "actor"),
            director = obj.str("vod_director", "director"),
            content = HtmlText.clean(obj.str("vod_content", "content", "des", "vod_blurb")),
            lines = PlayUrlParser.parse(obj.str("vod_play_from"), obj.str("vod_play_url")),
            parse = parseHint(obj),
        )
    }

    /** `jx=1` 强制解析；否则取 `parse`（0/1）。 */
    private fun parseHint(obj: JsonObject): Int? = if (obj.int("jx") == 1) 1 else obj.int("parse")

    // ---- XML -----------------------------------------------------------------------------

    fun parseXml(text: String, apiUrl: String): CmsResult {
        val document = parseDom(text) ?: parseDom(repairXml(text)) ?: throw IllegalArgumentException("XML 无法解析")
        val root = document.documentElement
        val listEl = root.descendants("list").firstOrNull()
        val classes = root.descendants("ty").mapNotNull { ty ->
            val id = ty.getAttribute("id").trim()
            val name = ty.textContent?.trim().orEmpty()
            if (id.isEmpty() || name.isEmpty()) {
                null
            } else {
                val parent = listOf(ty.getAttribute("pid"), ty.getAttribute("type_pid"))
                    .map(String::trim).firstOrNull { it.isNotEmpty() && it != "0" }
                VodClass(id, name, parentId = parent)
            }
        }
        val videos = (listEl ?: root).descendants("video")
        return CmsResult(
            classes = classes,
            list = videos.mapNotNull { xmlVod(it, apiUrl) },
            page = listEl?.getAttribute("page")?.trim()?.toIntOrNull(),
            pageCount = listEl?.getAttribute("pagecount")?.trim()?.toIntOrNull(),
        )
    }

    private fun xmlVod(video: Element, apiUrl: String): CmsVod? {
        fun child(tag: String): String? =
            video.children(tag).firstOrNull()?.textContent?.trim()?.takeIf(String::isNotEmpty)

        val id = child("id") ?: return null
        val name = child("name") ?: return null
        val lines = video.children("dl").flatMap { it.children("dd") }.mapIndexedNotNull { index, dd ->
            val episodes = PlayUrlParser.parseEpisodes(dd.textContent)
            if (episodes.isEmpty()) return@mapIndexedNotNull null
            PlayLine(dd.getAttribute("flag").trim().ifEmpty { "线路${index + 1}" }, episodes)
        }
        return CmsVod(
            id = id,
            name = HtmlText.clean(name) ?: name,
            pic = fixPic(child("pic"), apiUrl),
            remarks = child("note"),
            typeName = child("type"),
            year = child("year"),
            area = child("area"),
            actor = child("actor"),
            director = child("director"),
            content = HtmlText.clean(child("des")),
            lines = lines,
        )
    }

    private fun parseDom(text: String): org.w3c.dom.Document? = runCatching {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isValidating = false
            isExpandEntityReferences = false
            isIgnoringComments = true
            // 关 XXE（规范 §9.3 第 26 条）；Android 的实现不认识某些特性，逐个容错
            trySetFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            trySetFeature("http://xml.org/sax/features/external-general-entities", false)
            trySetFeature("http://xml.org/sax/features/external-parameter-entities", false)
            trySetFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        }
        val builder = factory.newDocumentBuilder()
        builder.setEntityResolver { _, _ -> InputSource(StringReader("")) }
        builder.setErrorHandler(SilentErrors)
        builder.parse(InputSource(StringReader(text)))
    }.getOrNull()

    private fun DocumentBuilderFactory.trySetFeature(name: String, value: Boolean) {
        try {
            setFeature(name, value)
        } catch (_: Exception) {
            // 该实现不支持这个特性
        }
    }

    private object SilentErrors : ErrorHandler {
        override fun warning(e: SAXParseException) = Unit
        override fun error(e: SAXParseException) = throw e
        override fun fatalError(e: SAXParseException) = throw e
    }

    private val CDATA = Regex("<!\\[CDATA\\[.*?]]>", RegexOption.DOT_MATCHES_ALL)
    private val BARE_AMP = Regex("&(?!(?:amp|lt|gt|quot|apos|#[0-9]+|#[xX][0-9A-Fa-f]+);)")
    private val INVALID_CHARS = Regex("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]")
    private val DOCTYPE = Regex("<!DOCTYPE[^>]*>", RegexOption.IGNORE_CASE)

    /** 采集站常见的坏 XML：裸 `&`、HTML 实体、控制字符、DOCTYPE。CDATA 内部原样保留。 */
    fun repairXml(text: String): String {
        val sb = StringBuilder(text.length + 64)
        var last = 0
        fun fix(part: String) = BARE_AMP.replace(INVALID_CHARS.replace(DOCTYPE.replace(part, ""), ""), "&amp;")
        for (m in CDATA.findAll(text)) {
            sb.append(fix(text.substring(last, m.range.first)))
            sb.append(INVALID_CHARS.replace(m.value, ""))
            last = m.range.last + 1
        }
        sb.append(fix(text.substring(last)))
        return sb.toString()
    }

    private fun Element.descendants(tag: String): List<Element> {
        val nodes = getElementsByTagName(tag)
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
    }

    private fun Element.children(tag: String): List<Element> {
        val out = ArrayList<Element>()
        var node: Node? = firstChild
        while (node != null) {
            if (node is Element && node.tagName.equals(tag, ignoreCase = true)) out += node
            node = node.nextSibling
        }
        return out
    }

    // ---- 编码与杂项 -------------------------------------------------------------------------

    private val XML_ENCODING = Regex("<\\?xml[^>]*encoding\\s*=\\s*[\"']([A-Za-z0-9._\\-]+)[\"']", RegexOption.IGNORE_CASE)

    /** XML 以声明里的 encoding 为准（GBK 站点仍有），其次 Content-Type，最后 UTF-8；跳过 XML 前面的 PHP 警告等杂质。 */
    private fun decodeXml(bytes: ByteArray, charset: Charset?): String {
        val head = String(bytes, 0, minOf(bytes.size, 256), Charsets.ISO_8859_1)
        val declared = XML_ENCODING.find(head)?.groupValues?.get(1)?.let { runCatching { Charset.forName(it) }.getOrNull() }
        val text = decodeText(bytes, declared ?: charset)
        val start = listOf(text.indexOf("<?xml"), text.indexOf("<rss")).filter { it >= 0 }.minOrNull() ?: 0
        return text.substring(start)
    }

    private fun decodeText(bytes: ByteArray, charset: Charset?): String {
        val hasBom = bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        return if (hasBom) String(bytes, 3, bytes.size - 3, Charsets.UTF_8) else String(bytes, charset ?: Charsets.UTF_8)
    }

    /** 相对封面（`/upload/x.jpg`、`//cdn/x.jpg`）按接口地址补全。 */
    private fun fixPic(pic: String?, apiUrl: String): String? {
        if (pic.isNullOrBlank()) return null
        return if (UrlResolver.isRelative(pic)) UrlResolver.resolve(apiUrl, pic) else pic
    }
}
