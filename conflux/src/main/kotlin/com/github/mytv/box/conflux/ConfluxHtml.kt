package com.github.mytv.box.conflux

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.select.Elements

/**
 * `ctx.html.load` 的宿主侧实现：JS 里是一层 cheerio 风格的包装，真正的 DOM 操作由 Jsoup 完成。
 * 每次 handler 调用新建一份，句柄只在这一次调用内有效，避免长时间占着文档树。
 */
internal class ConfluxHtml {

    private val nodes = HashMap<Int, Elements>()
    private var nextId = 1

    fun parse(html: String): Int = put(Elements(listOf(Jsoup.parse(html))))

    /** `find`：只在后代里找，和 cheerio 一致（根节点自身不算命中）。 */
    fun select(id: Int, selector: String): Int {
        val roots = elements(id)
        val out = Elements()
        for (root in roots) {
            for (element in runCatching { root.select(selector) }.getOrDefault(Elements())) {
                if (element !== root) out.add(element)
            }
        }
        return put(out)
    }

    fun filter(id: Int, selector: String): Int =
        put(Elements(elements(id).filter { runCatching { it.`is`(selector) }.getOrDefault(false) }))

    fun text(id: Int): String = elements(id).joinToString("") { it.wholeText() }

    fun html(id: Int): String = elements(id).firstOrNull()?.html().orEmpty()

    fun attr(id: Int, name: String): String? = elements(id).firstOrNull()?.attr(name)?.takeIf { it.isNotEmpty() }

    fun attrSet(id: Int, name: String, value: String?) {
        elements(id).forEach { element -> if (value == null) element.removeAttr(name) else element.attr(name, value) }
    }

    fun value(id: Int): String? = elements(id).firstOrNull()?.let { element ->
        runCatching { element.`val`() }.getOrNull()?.takeIf { it.isNotEmpty() }
            ?: element.attr("value").takeIf { it.isNotEmpty() }
            ?: element.wholeText()
    }

    fun count(id: Int): Int = nodes[id]?.size ?: 0

    fun eq(id: Int, index: Int): Int {
        val list = elements(id)
        val i = if (index < 0) list.size + index else index
        return put(if (i in list.indices) Elements(listOf(list[i])) else Elements())
    }

    fun children(id: Int, selector: String?): Int {
        val out = Elements()
        for (element in elements(id)) {
            for (child in element.children()) {
                if (selector == null || runCatching { child.`is`(selector) }.getOrDefault(false)) out.add(child)
            }
        }
        return put(out)
    }

    fun parent(id: Int): Int = put(elements(id).mapNotNull { it.parent() }.let(::Elements))

    fun next(id: Int, selector: String?): Int = siblings(id, selector, forward = true)

    fun prev(id: Int, selector: String?): Int = siblings(id, selector, forward = false)

    private fun siblings(id: Int, selector: String?, forward: Boolean): Int {
        val out = Elements()
        for (element in elements(id)) {
            var sibling: Element? = if (forward) element.nextElementSibling() else element.previousElementSibling()
            while (sibling != null) {
                if (selector == null || runCatching { sibling.`is`(selector) }.getOrDefault(false)) {
                    out.add(sibling)
                    break
                }
                sibling = if (forward) sibling.nextElementSibling() else sibling.previousElementSibling()
            }
        }
        return put(out)
    }

    fun closest(id: Int, selector: String): Int {
        val out = Elements()
        for (element in elements(id)) {
            var current: Element? = element
            while (current != null) {
                if (runCatching { current.`is`(selector) }.getOrDefault(false)) {
                    out.add(current)
                    break
                }
                current = current.parent()
            }
        }
        return put(out)
    }

    fun isMatch(id: Int, selector: String): Boolean =
        elements(id).any { runCatching { it.`is`(selector) }.getOrDefault(false) }

    fun hasClass(id: Int, className: String): Boolean = elements(id).any { it.hasClass(className) }

    fun remove(id: Int) {
        elements(id).forEach { it.remove() }
    }

    private fun elements(id: Int): Elements = nodes[id] ?: Elements()

    private fun put(elements: Elements): Int {
        val id = nextId++
        nodes[id] = elements
        return id
    }
}
