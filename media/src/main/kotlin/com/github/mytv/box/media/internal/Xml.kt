package com.github.mytv.box.media.internal

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.StringReader
import javax.xml.XMLConstants
import javax.xml.parsers.SAXParserFactory

// ---------------------------------------------------------------------------------------------
// 极简 XML 树：WebDAV 的 multistatus 与 Kodi NFO 都用它。
// 用 SAX 解析（JVM 与 Android 都自带），不依赖 javax.xml.transform；序列化自己写，
// 这样重写 NFO 时能原样保留不认识的标签和它们的顺序。
// 安全：关闭外部实体与外部 DTD（XXE），实体解析器一律返回空。
// ---------------------------------------------------------------------------------------------

internal sealed interface XmlNode

internal class XmlText(var text: String) : XmlNode

internal class XmlElement(
    /** 带前缀的原始名（如 `d:href`）；命名空间模式下序列化用它。 */
    var name: String,
    /** 不带前缀的本地名。 */
    val localName: String = name.substringAfter(':'),
    /** 命名空间 URI；非命名空间模式为空串。 */
    val namespace: String = "",
    val attributes: LinkedHashMap<String, String> = LinkedHashMap(),
    val children: MutableList<XmlNode> = mutableListOf(),
) : XmlNode {

    val elements: List<XmlElement> get() = children.filterIsInstance<XmlElement>()

    /** 直接子文本拼接（不含子元素里的文本）。 */
    val text: String get() = children.filterIsInstance<XmlText>().joinToString("") { it.text }

    fun child(localName: String): XmlElement? = children.firstOrNull { it is XmlElement && it.localName.equals(localName, ignoreCase = true) } as XmlElement?

    fun childrenNamed(localName: String): List<XmlElement> = elements.filter { it.localName.equals(localName, ignoreCase = true) }

    /** 子元素文本（trim 后空串视为 null）。 */
    fun childText(localName: String): String? = child(localName)?.text?.trim()?.takeIf(String::isNotEmpty)

    fun attr(name: String): String? = attributes.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

    /** 深度优先遍历所有后代元素。 */
    fun descendants(): Sequence<XmlElement> = sequence {
        for (child in elements) {
            yield(child)
            yieldAll(child.descendants())
        }
    }

    fun setText(value: String) {
        children.clear()
        children += XmlText(value)
    }

    fun addElement(name: String, text: String? = null, attrs: Map<String, String> = emptyMap()): XmlElement {
        val element = XmlElement(name, attributes = LinkedHashMap(attrs))
        if (text != null) element.children += XmlText(text)
        children += element
        return element
    }

    fun removeChildren(localName: String) {
        children.removeAll { it is XmlElement && it.localName.equals(localName, ignoreCase = true) }
    }
}

internal object Xml {

    /** 解析失败抛 [org.xml.sax.SAXException] / [java.io.IOException]。 */
    fun parse(bytes: ByteArray, namespaceAware: Boolean): XmlElement = parse(InputSource(ByteArrayInputStream(bytes)), namespaceAware)

    fun parse(text: String, namespaceAware: Boolean): XmlElement = parse(InputSource(StringReader(text)), namespaceAware)

    private fun parse(source: InputSource, namespaceAware: Boolean): XmlElement {
        val factory = SAXParserFactory.newInstance()
        factory.isNamespaceAware = namespaceAware
        factory.isValidating = false
        for ((feature, value) in SAFE_FEATURES) {
            runCatching { factory.setFeature(feature, value) }
        }
        val parser = factory.newSAXParser()
        val reader = parser.xmlReader
        reader.setEntityResolver { _, _ -> InputSource(StringReader("")) }
        val handler = TreeHandler(namespaceAware)
        reader.contentHandler = handler
        reader.errorHandler = handler
        reader.parse(source)
        return handler.root ?: throw org.xml.sax.SAXException("空文档")
    }

    private val SAFE_FEATURES = listOf(
        XMLConstants.FEATURE_SECURE_PROCESSING to true,
        "http://xml.org/sax/features/external-general-entities" to false,
        "http://xml.org/sax/features/external-parameter-entities" to false,
        "http://apache.org/xml/features/nonvalidating/load-external-dtd" to false,
    )

    private class TreeHandler(private val namespaceAware: Boolean) : DefaultHandler() {
        var root: XmlElement? = null
        private val stack = ArrayDeque<XmlElement>()
        private val text = StringBuilder()

        private fun flushText() {
            if (text.isEmpty()) return
            stack.lastOrNull()?.children?.add(XmlText(text.toString()))
            text.setLength(0)
        }

        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
            flushText()
            val q = qName?.takeIf(String::isNotEmpty) ?: localName.orEmpty()
            val local = if (namespaceAware) localName?.takeIf(String::isNotEmpty) ?: q.substringAfter(':') else q
            val attrs = LinkedHashMap<String, String>()
            for (i in 0 until attributes.length) {
                val name = attributes.getQName(i)?.takeIf(String::isNotEmpty) ?: attributes.getLocalName(i)
                attrs[name] = attributes.getValue(i)
            }
            val element = XmlElement(q, local, if (namespaceAware) uri.orEmpty() else "", attrs)
            stack.lastOrNull()?.children?.add(element) ?: run { root = element }
            stack.addLast(element)
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            flushText()
            val element = stack.removeLastOrNull() ?: return
            // 有子元素时丢掉纯空白的缩进文本，序列化时重新缩进
            if (element.children.any { it is XmlElement }) {
                element.children.removeAll { it is XmlText && it.text.isBlank() }
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (stack.isNotEmpty()) text.appendRange(ch, start, start + length)
        }
    }

    /** 序列化为带 XML 声明、两空格缩进的文本（非命名空间模式）。 */
    fun write(root: XmlElement, standalone: Boolean = true): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"")
        if (standalone) append(" standalone=\"yes\"")
        append("?>\n")
        writeElement(root, 0, this)
    }

    private fun writeElement(element: XmlElement, depth: Int, out: StringBuilder) {
        val indent = "  ".repeat(depth)
        out.append(indent).append('<').append(element.name)
        for ((k, v) in element.attributes) out.append(' ').append(k).append("=\"").append(escape(v, attribute = true)).append('"')
        val hasElements = element.children.any { it is XmlElement }
        when {
            element.children.isEmpty() -> out.append(" />\n")
            !hasElements -> out.append('>').append(escape(element.text)).append("</").append(element.name).append(">\n")
            else -> {
                out.append(">\n")
                for (child in element.children) {
                    when (child) {
                        is XmlElement -> writeElement(child, depth + 1, out)
                        is XmlText -> if (child.text.isNotBlank()) out.append("  ".repeat(depth + 1)).append(escape(child.text.trim())).append('\n')
                    }
                }
                out.append(indent).append("</").append(element.name).append(">\n")
            }
        }
    }

    fun escape(text: String, attribute: Boolean = false): String {
        val sb = StringBuilder(text.length + 16)
        for (c in text) {
            when {
                c == '&' -> sb.append("&amp;")
                c == '<' -> sb.append("&lt;")
                c == '>' -> sb.append("&gt;")
                attribute && c == '"' -> sb.append("&quot;")
                // XML 1.0 不允许的控制字符直接丢弃
                c < ' ' && c != '\n' && c != '\r' && c != '\t' -> {}
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }
}
