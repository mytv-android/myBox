package com.github.mytv.box.tvbox

/**
 * 简介 HTML → 纯文本（规范 §4.8.3，等价于 Jsoup `document.text()`）：先删 script/style，再去标签、
 * 解码实体、NBSP 转空格、折叠空白；结果为空返回 null。
 */
internal object HtmlText {
    private val SCRIPT_STYLE = Regex("<(script|style)\\b[^>]*>.*?</\\1\\s*>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val BLOCK_TAG = Regex(
        "</?(?:p|br|div|li|ul|ol|h[1-6]|tr|td|th|table|section|article|blockquote|pre|hr)\\b[^>]*>",
        RegexOption.IGNORE_CASE,
    )
    private val TAG = Regex("</?[A-Za-z][^>]*>|<![^>]*>")
    private val ENTITY = Regex("&(#[0-9]+|#[xX][0-9A-Fa-f]+|[A-Za-z][A-Za-z0-9]*);")
    private val WHITESPACE = Regex("\\s+")

    private val NAMED = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "ldquo" to "“", "rdquo" to "”", "lsquo" to "‘", "rsquo" to "’", "hellip" to "…",
        "mdash" to "—", "ndash" to "–", "middot" to "·", "bull" to "•", "copy" to "©", "reg" to "®",
        "times" to "×", "laquo" to "«", "raquo" to "»", "emsp" to " ", "ensp" to " ", "thinsp" to " ",
    )

    fun clean(html: String?): String? {
        if (html.isNullOrBlank()) return null
        var s = SCRIPT_STYLE.replace(html, " ")
        s = COMMENT.replace(s, " ")
        s = BLOCK_TAG.replace(s, " ")
        s = TAG.replace(s, "")
        s = ENTITY.replace(s) { m -> decodeEntity(m.groupValues[1]) ?: m.value }
        s = WHITESPACE.replace(s.replace(' ', ' ').replace('　', ' '), " ").trim()
        return s.ifEmpty { null }
    }

    private fun decodeEntity(body: String): String? = when {
        body.startsWith("#x") || body.startsWith("#X") -> body.substring(2).toIntOrNull(16)?.let(::codePoint)
        body.startsWith("#") -> body.substring(1).toIntOrNull()?.let(::codePoint)
        else -> NAMED[body]
    }

    private fun codePoint(cp: Int): String? =
        if (Character.isValidCodePoint(cp) && cp != 0) String(Character.toChars(cp)) else null
}
