package com.github.mytv.box.remote.dlna

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

/** UPnP / DLNA 常量（规范 §5.13）。 */
object Upnp {
    const val SSDP_HOST = "239.255.255.250"
    const val SSDP_PORT = 1900

    const val MEDIA_RENDERER = "urn:schemas-upnp-org:device:MediaRenderer:1"
    const val AV_TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1"
    const val RENDERING_CONTROL = "urn:schemas-upnp-org:service:RenderingControl:1"
    const val CONNECTION_MANAGER = "urn:schemas-upnp-org:service:ConnectionManager:1"

    /** 渲染端在 SSDP / SERVER 头里报的产品标识。部分渲染器按 UA 决定返回哪些信息（§5.13.4）。 */
    fun serverToken(osVersion: String = System.getProperty("os.version") ?: "1.0", product: String = "myBox/1.0") =
        "Android/$osVersion UPnP/1.0 $product"

    /** XML 转义（先 `&`），§5.13.3。 */
    fun escape(text: String): String {
        val sb = StringBuilder(text.length + 16)
        for (c in text) {
            when (c) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '\'' -> sb.append("&apos;")
                '"' -> sb.append("&quot;")
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    /** `HH:MM:SS`（REL_TIME / 时长）。 */
    fun formatTime(ms: Long): String {
        val total = (ms.coerceAtLeast(0)) / 1000
        return "%02d:%02d:%02d".format(total / 3600, (total / 60) % 60, total % 60)
    }

    /** 解析 `H+:MM:SS[.F+]`、`MM:SS`；`NOT_IMPLEMENTED` 等返回 null。 */
    fun parseTime(text: String?): Long? {
        val t = text?.trim().orEmpty()
        if (t.isEmpty() || !t[0].isDigit()) return null
        val main = t.substringBefore('.')
        val frac = t.substringAfter('.', "").takeWhile { it.isDigit() }
        val parts = main.split(':').map { it.toLongOrNull() ?: return null }
        val seconds = when (parts.size) {
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            2 -> parts[0] * 60 + parts[1]
            1 -> parts[0]
            else -> return null
        }
        val millis = if (frac.isEmpty()) 0 else (("0.$frac").toDoubleOrNull()?.times(1000))?.toLong() ?: 0
        return seconds * 1000 + millis
    }

    internal fun parseXml(bytes: ByteArray): Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            // 设备描述来自局域网，关掉外部实体，防 XXE
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            isExpandEntityReferences = false
        }
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
    }

    internal fun parseXml(text: String): Document = parseXml(text.toByteArray(Charsets.UTF_8))
}

/** 不看命名空间前缀，只按本地名找子元素（渲染器的 XML 前缀写法五花八门）。 */
internal fun Element.child(name: String): Element? {
    var n: Node? = firstChild
    while (n != null) {
        if (n is Element && n.localNameOrTag() == name) return n
        n = n.nextSibling
    }
    return null
}

internal fun Element.children(name: String): List<Element> {
    val out = ArrayList<Element>()
    var n: Node? = firstChild
    while (n != null) {
        if (n is Element && n.localNameOrTag() == name) out += n
        n = n.nextSibling
    }
    return out
}

internal fun Element.childText(name: String): String? = child(name)?.textContent?.trim()

/** 深度优先找第一个本地名匹配的后代。 */
internal fun Element.descendant(name: String): Element? {
    var n: Node? = firstChild
    while (n != null) {
        if (n is Element) {
            if (n.localNameOrTag() == name) return n
            n.descendant(name)?.let { return it }
        }
        n = n.nextSibling
    }
    return null
}

internal fun Node.localNameOrTag(): String = localName ?: nodeName.substringAfter(':')
