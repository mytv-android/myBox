package com.github.mytv.box.tvbox.danmaku

import com.github.mytv.box.tvbox.LenientJson
import com.github.mytv.box.tvbox.danmaku.DanmakuItem.Companion.DEFAULT_COLOR
import com.github.mytv.box.tvbox.danmaku.DanmakuItem.Companion.DEFAULT_SIZE
import com.github.mytv.box.tvbox.danmaku.DanmakuItem.Companion.MODE_BOTTOM
import com.github.mytv.box.tvbox.danmaku.DanmakuItem.Companion.MODE_SCROLL
import com.github.mytv.box.tvbox.danmaku.DanmakuItem.Companion.MODE_TOP
import com.github.mytv.box.tvbox.primitiveContent
import com.github.mytv.box.tvbox.str
import com.github.mytv.box.tvbox.subtitle.SubtitleCharset
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import java.nio.charset.Charset
import javax.xml.XMLConstants
import javax.xml.parsers.SAXParserFactory

/**
 * 文件型弹幕解析（规范 §5.12.2）。自动识别 XML 与 JSON，结果按时间稳定排序；坏输入一律返回空列表，不抛异常。
 *
 * **XML（bilibili `<d p="time,type,size,color,…">text</d>`）** 严格按 §5.12.2.2 的三级兜底，顺序不可乱：
 * 1. 起播位置 > 0 时先用正则快路径（`(?i)<d\s+[^>]*\bp\s*=\s*(['"])(.*?)\1[^>]*>(.*?)</d>`，DOTALL），有结果直接返回；
 * 2. [escapeIllegalEntities] 修复非法实体后走流式解析。规范原文用 XmlPull，纯 JVM 没有，这里用 SAX：
 *    关闭外部实体 / 外部 DTD 并挂空 `EntityResolver`（防 XXE），`<d>` 内出现子元素时与 XmlPull `nextText()`
 *    一样判失败；解析完且拿到至少一条即成功，**不再**跑第 3 级；
 * 3. 第 2 级失败（抛异常或一条没有）→ 丢弃半份数据，用**未修复**的原始 XML 再跑一遍正则。
 *
 * 起播位置过滤：只保留 `time >= startPositionMs` 的弹幕（续播跳过已看部分）。
 * 时间按规范 `(long)(Float.parseFloat(p.split(",")[0]) * 1000)` 换算，失败记为 `Long.MIN_VALUE`；
 * 这类条目（以及负时间、正文为空白的条目）最终从结果里去掉。
 *
 * 实体解码的取舍：正则路径的 `p` 属性按规范 `decodeXmlString` 的固定顺序（`&amp;` 最先）替换——`p` 只有数字和逗号，
 * 顺序无实际影响；正文则用**单遍**解码（[decodeEntities]），`&amp;lt;` 得到字面量 `&lt;` 而不是 `<`，
 * 与标准 XML 语义（也就是第 2 级 SAX 的结果）一致。M3 的连续 `replace` 会把它二次解码成 `<`，这里不照抄。
 *
 * **`p` 的四段**：第 3 段 > 100（或以 `#` / `0x` 开头）视为颜色，按 dandanplay `time,mode,color,user` 读、字号取默认 25；
 * 否则按 bilibili `time,mode,size,color` 读。M3 `normalizeDanmakuParam` 会把 bilibili 的字号 25 误当颜色，这里不照抄。
 * 段数不足 4 也不丢：缺的段取默认值（M3 底层解析器要求 ≥ 4 段，这里更宽松）。
 *
 * **JSON**：
 * - dandanplay：`{"count":…,"comments":[{"cid":…,"p":"time,mode,color,user","m":"文本"}]}`；
 * - `{"danmaku":[…]}`、`{"danmuku":[…]}`、`{"data":[…]}`、`{"list":[…]}` 等包装（最多下钻 3 层；值是 XML 字符串时按 XML 解析）；
 * - DPlayer v3：`{"code":0,"data":[[time,type,color,author,text],…]}`，type 0 滚动 / 1 顶部 / 2 底部（也认 `right/top/bottom`）；
 * - 对象数组：`p` 优先；否则 `progress`（毫秒）或 `time`/`stime`（秒），`mode`/`type`（bilibili 数值语义，0 视为滚动；
 *   也认 `scroll/right/top/bottom`），`color`（十进制整数、`#rrggbb`、`#rgb`、`0xrrggbb`、`rgb(r,g,b)`），
 *   `size`/`fontsize`，正文 `m`/`text`/`content`/`msg`。
 *
 * 三级兜底、非法实体修复与 `decodeXmlString` 移植自 TVBoxOS-M3 `Danmu.java`（AGPL-3.0）；
 * `p` → 颜色的位运算参考 FongMi/TV `DanmakuData.java`（GPL-3.0）。
 */
object DanmakuParser {

    /** 字节版：先识别编码（BOM → UTF-8 → XML 声明的编码 → GB18030/Big5 打分），再按文本解析。 */
    fun parse(bytes: ByteArray, startPositionMs: Long = 0L): List<DanmakuItem> {
        if (bytes.isEmpty()) return emptyList()
        return parse(decode(bytes), startPositionMs)
    }

    /** 文本版：首个非空白字符是 `{` / `[` 按 JSON 解析（JSON 解析失败或没结果、但含 `<d` 时再按 XML），否则按 XML。 */
    fun parse(text: String, startPositionMs: Long = 0L): List<DanmakuItem> {
        val body = text.removePrefix("\uFEFF").trimStart()
        if (body.isEmpty()) return emptyList()
        val start = maxOf(0L, startPositionMs)
        val items = if (body[0] == '{' || body[0] == '[') {
            val json = safely { parseJson(body, start) }
            if (json.isEmpty() && D_TAG_HINT.containsMatchIn(body)) safely { xmlItems(body, start) } else json
        } else {
            safely { xmlItems(body, start) }
        }
        return items.sortedBy { it.timeMs }
    }

    /** 解析过程中的任何异常（含超深嵌套导致的栈溢出）都当作「没有弹幕」。 */
    private inline fun safely(block: () -> List<DanmakuItem>): List<DanmakuItem> = try {
        block()
    } catch (_: Exception) {
        emptyList()
    } catch (_: StackOverflowError) {
        emptyList()
    }

    /**
     * 反向生成 bilibili XML（`p = 秒,mode,size,color`），正文与属性都做 XML 转义、去掉 XML 1.0 不允许的控制字符。
     * 给只认 bilibili XML 的渲染库（如 DanmakuFlameMaster 的 `BiliDanmukuParser`）用；对应规范 §5.12.2.4「JSON → XML 回填」。
     */
    fun toXml(items: List<DanmakuItem>): String {
        val sb = StringBuilder(64 + items.size * 48)
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<i>\n")
        for (item in items) {
            val ms = maxOf(0L, item.timeMs)
            val seconds = "${ms / 1000}.${(ms % 1000).toString().padStart(3, '0')}"
            val param = "$seconds,${item.mode},${item.size},${item.color and 0xFFFFFF}"
            sb.append("  <d p=\"").append(escapeXml(param)).append("\">").append(escapeXml(item.text)).append("</d>\n")
        }
        sb.append("</i>\n")
        return sb.toString()
    }

    // ---------------------------------------------------------------------------------------------
    // XML：三级兜底
    // ---------------------------------------------------------------------------------------------

    /** 实际生效的是哪一级（供测试断言兜底顺序）。 */
    internal enum class XmlLevel { FAST_REGEX, SAX, RAW_REGEX }

    /** 一条未换算的 `<d>`：[param] 是 `p` 属性原文（已解实体），[text] 是已解码的正文。 */
    internal class RawDanmaku(val param: String, val text: String)

    internal class XmlResult(val level: XmlLevel, val raw: List<RawDanmaku>)

    internal fun parseXml(xml: String, startPositionMs: Long): XmlResult {
        val position = maxOf(0L, startPositionMs)
        if (position > 0) { // ① 有起播位置：先走正则快路径
            val fast = parseByTag(xml, position)
            if (fast.isNotEmpty()) return XmlResult(XmlLevel.FAST_REGEX, fast)
        }
        val fixed = escapeIllegalEntities(xml) // ② 修复非法实体后走流式解析
        val parsed = ArrayList<RawDanmaku>()
        if (parseBySax(fixed, position, parsed)) return XmlResult(XmlLevel.SAX, parsed)
        // ② 失败：丢弃半份数据，③ 退回原始 XML 的正则
        return XmlResult(XmlLevel.RAW_REGEX, parseByTag(xml, position))
    }

    private fun xmlItems(xml: String, start: Long): List<DanmakuItem> =
        parseXml(xml, start).raw.mapNotNull { toItem(it.param, it.text) }

    private fun parseByTag(xml: String, start: Long): List<RawDanmaku> {
        val out = ArrayList<RawDanmaku>()
        for (match in D_TAG.findAll(xml)) {
            val param = decodeXmlString(match.groupValues[2])
            if (param.isEmpty() || (start > 0 && parseTime(param) < start)) continue
            val raw = match.groupValues[3]
            if (raw.isEmpty()) continue
            out += RawDanmaku(param, decodeText(raw))
        }
        return out
    }

    /** ② 流式解析：成功 = 解析到文档结尾且至少拿到一条。任何异常都算失败（调用方会丢弃 [out]）。 */
    internal fun parseBySax(xml: String, start: Long, out: MutableList<RawDanmaku>): Boolean = try {
        val parser = newSaxFactory().newSAXParser()
        val input = InputSource(StringReader(xml.removePrefix("\uFEFF").trimStart()))
        parser.parse(input, DHandler(start, out))
        out.isNotEmpty()
    } catch (_: Exception) {
        false
    } catch (_: StackOverflowError) {
        false
    }

    /**
     * 防 XXE：每个特性单独设置，不支持的实现（例如 Android 的 Expat SAX）跳过即可——
     * 真正的兜底是 [DHandler.resolveEntity] 对任何外部实体 / DTD 都返回空内容。
     */
    private fun newSaxFactory(): SAXParserFactory {
        val factory = SAXParserFactory.newInstance()
        factory.isNamespaceAware = false
        factory.isValidating = false
        for ((feature, value) in SAX_FEATURES) {
            try {
                factory.setFeature(feature, value)
            } catch (_: Exception) {
                // 该实现不认识这个特性
            }
        }
        return factory
    }

    private class DHandler(private val startMs: Long, private val out: MutableList<RawDanmaku>) : DefaultHandler() {
        private var param: String? = null
        private var text: StringBuilder? = null

        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
            // 与 XmlPull nextText() 一致：<d> 里出现子元素即失败，交给第 3 级
            if (text != null) throw SAXException("<d> 内出现子元素")
            if (qName == "d") {
                param = attributes?.getValue("p")
                text = StringBuilder()
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            text?.append(ch, start, length)
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            val body = text ?: return
            val p = param
            text = null
            param = null
            if (p.isNullOrEmpty() || body.isEmpty()) return
            if (startMs > 0 && parseTime(p) < startMs) return
            out += RawDanmaku(p, body.toString())
        }

        override fun resolveEntity(publicId: String?, systemId: String?): InputSource = InputSource(StringReader(""))
    }

    // ---------------------------------------------------------------------------------------------
    // 实体（§5.12.2.3）
    // ---------------------------------------------------------------------------------------------

    /** 只把**非法**的 `&` 换成 `&amp;`，合法实体原样保留（避免 `&amp;` → `&amp;amp;`）。没有非法 `&` 时返回原串。 */
    internal fun escapeIllegalEntities(xml: String): String {
        var first = -1
        for (i in xml.indices) {
            if (xml[i] == '&' && !isLegalEntity(xml, i + 1)) {
                first = i
                break
            }
        }
        if (first < 0) return xml
        val sb = StringBuilder(xml.length + 16)
        sb.append(xml, 0, first)
        for (i in first until xml.length) {
            val c = xml[i]
            if (c == '&' && !isLegalEntity(xml, i + 1)) sb.append("&amp;") else sb.append(c)
        }
        return sb.toString()
    }

    /**
     * `&` 之后（[start] 起）到第一个 `;` 之间（长度 ≤ 10）是否是合法实体：
     * `amp`/`lt`/`gt`/`quot`/`apos`、`#十进制`、`#x十六进制`（`#X` 亦可）。数字只认 ASCII。
     */
    internal fun isLegalEntity(text: String, start: Int): Boolean {
        val end = entityEnd(text, start)
        if (end < 0) return false
        val entity = text.substring(start, end)
        if (entity in NAMED_ENTITIES.keys) return true
        if (entity.startsWith("#x") || entity.startsWith("#X")) return entity.length > 2 && entity.substring(2).all(::isHexDigit)
        return entity.startsWith("#") && entity.length > 1 && entity.substring(1).all { it in '0'..'9' }
    }

    /** 规范的 `decodeXmlString`：按 `&amp; &quot; &apos; &gt; &lt;` 顺序替换（只用于正则路径的 `p` 属性）。 */
    internal fun decodeXmlString(text: String): String {
        if (text.isEmpty()) return ""
        return text.replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&gt;", ">")
            .replace("&lt;", "<")
    }

    /**
     * 单遍实体解码：五个命名实体与十进制 / 十六进制字符引用（须是 XML 合法字符）；其它（如 `&nbsp;`）原样保留。
     * 一遍扫完不回头，所以 `&amp;lt;` → `&lt;`。
     */
    internal fun decodeEntities(text: String): String {
        if (text.indexOf('&') < 0) return text
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '&') {
                val end = entityEnd(text, i + 1)
                if (end > i + 1) {
                    val decoded = decodeEntity(text.substring(i + 1, end))
                    if (decoded != null) {
                        sb.append(decoded)
                        i = end + 1
                        continue
                    }
                }
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    /** [start] 起 [MAX_ENTITY_LENGTH] 个字符内第一个 `;` 的位置，没有返回 -1（只看这么远，避免大文件里 O(n²) 扫描）。 */
    private fun entityEnd(text: String, start: Int): Int {
        val limit = minOf(text.length, start + MAX_ENTITY_LENGTH + 1)
        for (i in start until limit) {
            if (text[i] == ';') return i
        }
        return -1
    }

    private fun decodeEntity(name: String): String? {
        NAMED_ENTITIES[name]?.let { return it }
        if (!name.startsWith("#") || name.length < 2) return null
        val code = if (name[1] == 'x' || name[1] == 'X') {
            name.substring(2).takeIf { it.isNotEmpty() && it.all(::isHexDigit) }?.toIntOrNull(16)
        } else {
            name.substring(1).takeIf { s -> s.all { it in '0'..'9' } }?.toIntOrNull()
        } ?: return null
        if (!isXmlChar(code)) return null
        return String(Character.toChars(code))
    }

    /** 正则路径的正文：`<![CDATA[…]]>` 去壳不解码，其余单遍解码。 */
    private fun decodeText(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("<![CDATA[") && trimmed.endsWith("]]>")) return trimmed.substring(9, trimmed.length - 3)
        return decodeEntities(raw)
    }

    private fun isHexDigit(c: Char) = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

    private fun isXmlChar(cp: Int) =
        cp == 0x9 || cp == 0xA || cp == 0xD || cp in 0x20..0xD7FF || cp in 0xE000..0xFFFD || cp in 0x10000..0x10FFFF

    private fun escapeXml(text: String): String {
        val sb = StringBuilder(text.length + 8)
        for (c in text) {
            when {
                c == '&' -> sb.append("&amp;")
                c == '<' -> sb.append("&lt;")
                c == '>' -> sb.append("&gt;")
                c == '"' -> sb.append("&quot;")
                c == '\'' -> sb.append("&apos;")
                c < ' ' && c != '\t' && c != '\n' && c != '\r' -> Unit // XML 1.0 不允许的控制字符
                c == '\uFFFE' || c == '\uFFFF' -> Unit
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    // ---------------------------------------------------------------------------------------------
    // p → DanmakuItem
    // ---------------------------------------------------------------------------------------------

    /** 规范的时间换算：`p` 第 1 段（秒，float）× 1000 → 毫秒；失败（含 NaN/∞）返回 `Long.MIN_VALUE`。 */
    internal fun parseTime(param: String): Long = secondsToMs(param.substringBefore(','))

    internal fun toItem(param: String, text: String): DanmakuItem? {
        if (text.isBlank()) return null
        val time = parseTime(param)
        if (time == Long.MIN_VALUE || time < 0) return null
        val fields = param.split(',')
        val mode = parseMode(fields.getOrNull(1), dplayer = false)
        val third = fields.getOrNull(2)?.trim().orEmpty()
        return if (looksLikeColor(third)) {
            DanmakuItem(time, mode, parseColor(third) ?: DEFAULT_COLOR, DEFAULT_SIZE, text)
        } else {
            DanmakuItem(time, mode, parseColor(fields.getOrNull(3)) ?: DEFAULT_COLOR, parseSize(third), text)
        }
    }

    private fun secondsToMs(value: String?): Long {
        val seconds = value?.trim()?.toFloatOrNull() ?: return Long.MIN_VALUE
        if (seconds.isNaN() || seconds.isInfinite()) return Long.MIN_VALUE
        return (seconds * 1000f).toLong()
    }

    private fun looksLikeColor(field: String): Boolean {
        if (field.startsWith("#") || field.startsWith("0x", ignoreCase = true)) return true
        val number = field.toLongOrNull() ?: field.toDoubleOrNull()?.takeIf { it.isFinite() }?.toLong() ?: return false
        return number > 100
    }

    /**
     * bilibili 数值语义（1 滚动 / 4 底部 / 5 顶部…，≤ 0 视为滚动）；[dplayer] 为 true 时 0/1/2 按 DPlayer 读
     * （滚动 / 顶部 / 底部）。也认 `scroll`/`right`/`rtl`/`top`/`bottom` 等名字。认不出 → 滚动。
     */
    private fun parseMode(raw: String?, dplayer: Boolean): Int {
        val value = raw?.trim()?.lowercase().orEmpty()
        if (value.isEmpty()) return MODE_SCROLL
        MODE_NAMES[value]?.let { return it }
        val number = value.toIntOrNull() ?: value.toDoubleOrNull()?.takeIf { it.isFinite() }?.toInt() ?: return MODE_SCROLL
        if (dplayer) {
            when (number) {
                0 -> return MODE_SCROLL
                1 -> return MODE_TOP
                2 -> return MODE_BOTTOM
            }
        }
        return if (number <= 0) MODE_SCROLL else number
    }

    private fun parseSize(raw: String?): Int {
        val value = raw?.trim().orEmpty()
        val size = value.toIntOrNull() ?: value.toDoubleOrNull()?.takeIf { it.isFinite() }?.toInt() ?: return DEFAULT_SIZE
        return if (size > 0) size else DEFAULT_SIZE
    }

    /** 十进制（可为负的有符号 ARGB）、`#rgb`、`#rrggbb`、`#aarrggbb`、`0xrrggbb`、`rgb(r,g,b)` → `0xRRGGBB`；认不出返回 null。 */
    internal fun parseColor(raw: String?): Int? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        val hex = when {
            value.startsWith("#") -> value.substring(1)
            value.startsWith("0x", ignoreCase = true) -> value.substring(2)
            else -> null
        }
        if (hex != null) {
            if (hex.isEmpty() || !hex.all(::isHexDigit)) return null
            val full = if (hex.length == 3) hex.map { "$it$it" }.joinToString("") else hex
            if (full.length > 8) return null
            return (full.toLong(16) and 0xFFFFFF).toInt()
        }
        RGB.matchEntire(value)?.let { m ->
            val (r, g, b) = m.destructured
            return ((r.toInt().coerceIn(0, 255) shl 16) or (g.toInt().coerceIn(0, 255) shl 8) or b.toInt().coerceIn(0, 255))
        }
        val number = value.toLongOrNull() ?: value.toDoubleOrNull()?.takeIf { it.isFinite() }?.toLong() ?: return null
        return (number and 0xFFFFFF).toInt()
    }

    // ---------------------------------------------------------------------------------------------
    // JSON
    // ---------------------------------------------------------------------------------------------

    private fun parseJson(text: String, start: Long): List<DanmakuItem> {
        val root = LenientJson.parse(text)
        val out = ArrayList<DanmakuItem>()
        collect(root, 0, start, out)
        return out
    }

    private fun collect(element: JsonElement, depth: Int, start: Long, out: MutableList<DanmakuItem>) {
        when (element) {
            is JsonArray -> for (child in element) {
                val item = when (child) {
                    is JsonArray -> arrayItem(child)
                    is JsonObject -> objectItem(child)
                    else -> null
                }
                if (item != null && (start <= 0 || item.timeMs >= start)) out += item
            }
            is JsonObject -> {
                if (depth >= MAX_JSON_DEPTH) return
                for (key in LIST_KEYS) {
                    val value = element[key] ?: continue
                    when (value) {
                        is JsonPrimitive -> value.primitiveContent()?.trim()?.takeIf { it.startsWith("<") }?.let { xml ->
                            out += xmlItems(xml, start)
                        }
                        else -> collect(value, depth + 1, start, out)
                    }
                    if (out.isNotEmpty()) return
                }
            }
            else -> Unit
        }
    }

    /** DPlayer v3：`[time(秒), type, color, author, text]`。 */
    private fun arrayItem(array: JsonArray): DanmakuItem? {
        if (array.size < 5) return null
        val text = array[4].primitiveContent()?.trim().orEmpty()
        if (text.isEmpty()) return null
        val time = secondsToMs(array[0].primitiveContent())
        if (time == Long.MIN_VALUE || time < 0) return null
        val mode = parseMode(array[1].primitiveContent(), dplayer = true)
        val color = parseColor(array[2].primitiveContent()) ?: DEFAULT_COLOR
        return DanmakuItem(time, mode, color, DEFAULT_SIZE, text)
    }

    private fun objectItem(obj: JsonObject): DanmakuItem? {
        val text = obj.str("m", "text", "content", "msg") ?: return null
        obj.str("p")?.let { return toItem(it, text) }
        val time = obj.str("progress", "progressMs", "timeMs")?.let { ms ->
            ms.toLongOrNull() ?: ms.toDoubleOrNull()?.takeIf { it.isFinite() }?.toLong()
        } ?: secondsToMs(obj.str("time", "stime", "timepoint"))
        if (time == Long.MIN_VALUE || time < 0) return null
        return DanmakuItem(
            timeMs = time,
            mode = parseMode(obj.str("mode", "type", "position"), dplayer = false),
            color = parseColor(obj.str("color", "colour")) ?: DEFAULT_COLOR,
            size = parseSize(obj.str("size", "fontsize", "fontSize", "font_size")),
            text = text,
        )
    }

    // ---------------------------------------------------------------------------------------------
    // 编码
    // ---------------------------------------------------------------------------------------------

    private fun decode(bytes: ByteArray): String {
        if (SubtitleCharset.bom(bytes) == null && !SubtitleCharset.isUtf8(bytes)) {
            declaredCharset(bytes)?.let { return String(bytes, it) }
        }
        return SubtitleCharset.decode(bytes)
    }

    /** 不是合法 UTF-8 时才参考 `<?xml … encoding="GBK"?>`；声明为 UTF-* 的显然是错的，忽略。 */
    private fun declaredCharset(bytes: ByteArray): Charset? {
        val head = String(bytes, 0, minOf(bytes.size, 256), Charsets.ISO_8859_1)
        val name = XML_ENCODING.find(head)?.groupValues?.get(1) ?: return null
        if (name.startsWith("utf", ignoreCase = true)) return null
        return try {
            Charset.forName(name)
        } catch (_: Exception) {
            null
        }
    }

    // ---------------------------------------------------------------------------------------------

    private const val MAX_ENTITY_LENGTH = 10
    private const val MAX_JSON_DEPTH = 3

    private val D_TAG = Regex(
        "<d\\s+[^>]*\\bp\\s*=\\s*(['\"])(.*?)\\1[^>]*>(.*?)</d>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val D_TAG_HINT = Regex("<d\\s", RegexOption.IGNORE_CASE)
    private val XML_ENCODING = Regex("<\\?xml[^>]*?encoding\\s*=\\s*[\"']([A-Za-z0-9._-]+)[\"']")
    private val RGB = Regex("(?i)rgba?\\(\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})\\s*(?:,[^)]*)?\\)")

    private val NAMED_ENTITIES = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'")

    private val MODE_NAMES = mapOf(
        "scroll" to MODE_SCROLL,
        "right" to MODE_SCROLL,
        "rtl" to MODE_SCROLL,
        "roll" to MODE_SCROLL,
        "top" to MODE_TOP,
        "bottom" to MODE_BOTTOM,
    )

    private val LIST_KEYS = listOf("comments", "danmaku", "danmuku", "danmu", "data", "list", "items", "result")

    private val SAX_FEATURES = listOf(
        XMLConstants.FEATURE_SECURE_PROCESSING to true,
        "http://xml.org/sax/features/external-general-entities" to false,
        "http://xml.org/sax/features/external-parameter-entities" to false,
        "http://apache.org/xml/features/nonvalidating/load-external-dtd" to false,
    )
}
