package com.github.mytv.box.ui.harness

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.BorderStroke

internal sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Paragraph(val text: String) : MdBlock
    data class Code(val lang: String, val code: String, val closed: Boolean) : MdBlock
    data class ListBlock(val items: List<MdListItem>) : MdBlock
    data class Quote(val text: String) : MdBlock
    data class TableBlock(val headers: List<String>, val rows: List<List<String>>) : MdBlock
    data object Rule : MdBlock
}

internal data class MdListItem(
    val marker: String,
    val ordered: Boolean,
    val indent: Int,
    val text: String,
)

private val FENCE_RE = Regex("^\\s{0,3}(`{3,}|~{3,})\\s*([^\\s`]*).*$")
private val HEADING_RE = Regex("^\\s{0,3}(#{1,6})\\s+(.*)$")
private val HR_RE = Regex("^\\s{0,3}([-*_])(?:\\s*\\1){2,}\\s*$")
private val LIST_RE = Regex("^([ \\t]*)([-*+]|\\d+[.)])[ \\t]+(.*)$")
private val CLOSING_HASHES_RE = Regex("\\s+#+\\s*$")
private val TABLE_DELIM_Cell_RE = Regex("^:?-{2,}:?$")

/** 轻量 Markdown 分块解析：标题、段落、围栏代码、列表、引用、表格与分隔线。 */
internal fun parseMarkdownBlocks(source: String): List<MdBlock> {
    val lines = source.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    val blocks = ArrayList<MdBlock>()
    var i = 0
    while (i < lines.size) {
        val line = lines[i].trimEnd()
        val trimmed = line.trimStart()
        if (trimmed.isEmpty()) {
            i++
            continue
        }
        val fence = FENCE_RE.matchEntire(line)
        if (fence != null) {
            val marker = fence.groupValues[1]
            val lang = fence.groupValues[2]
            val code = StringBuilder()
            i++
            var closed = false
            while (i < lines.size) {
                val candidate = lines[i]
                val trimmedCandidate = candidate.trim()
                if (trimmedCandidate.length >= marker.length && trimmedCandidate.all { it == marker[0] }) {
                    closed = true
                    i++
                    break
                }
                if (code.isNotEmpty()) code.append('\n')
                code.append(candidate)
                i++
            }
            blocks += MdBlock.Code(lang, code.toString(), closed)
            continue
        }
        val heading = HEADING_RE.matchEntire(line)
        if (heading != null) {
            val text = heading.groupValues[2].replace(CLOSING_HASHES_RE, "").trim()
            if (text.isNotEmpty()) blocks += MdBlock.Heading(heading.groupValues[1].length, text)
            i++
            continue
        }
        if (HR_RE.matches(line.trim())) {
            blocks += MdBlock.Rule
            i++
            continue
        }
        if (trimmed.startsWith(">")) {
            val quote = StringBuilder()
            while (i < lines.size && lines[i].trimStart().startsWith(">")) {
                var content = lines[i].trimStart().removePrefix(">")
                if (content.startsWith(" ")) content = content.substring(1)
                if (quote.isNotEmpty()) quote.append('\n')
                quote.append(content.trimEnd())
                i++
            }
            blocks += MdBlock.Quote(quote.toString().trimEnd())
            continue
        }
        val listMatch = LIST_RE.matchEntire(line)
        if (listMatch != null) {
            val items = ArrayList<MdListItem>()
            while (i < lines.size) {
                val current = lines[i]
                val m = LIST_RE.matchEntire(current.trimEnd())
                if (m != null) {
                    val leading = m.groupValues[1].replace("\t", "  ").length
                    val itemMarker = m.groupValues[2]
                    items += MdListItem(
                        marker = itemMarker,
                        ordered = itemMarker.first().isDigit(),
                        indent = (leading / 2).coerceAtMost(6),
                        text = m.groupValues[3].trim(),
                    )
                    i++
                } else if (current.isNotBlank() && current.firstOrNull()?.isWhitespace() == true && !startsBlock(lines, i)) {
                    // 列表项续行：缩进的非空白行并进上一项的正文
                    val last = items.removeAt(items.lastIndex)
                    items += last.copy(text = last.text + "\n" + current.trim())
                    i++
                } else {
                    break
                }
            }
            if (items.isNotEmpty()) blocks += MdBlock.ListBlock(items)
            continue
        }
        if (trimmed.contains("|") && i + 1 < lines.size && isTableDelimiter(lines[i + 1])) {
            val headers = splitTableRow(line)
            val rows = ArrayList<List<String>>()
            i += 2
            while (i < lines.size) {
                val rowLine = lines[i].trim()
                if (rowLine.isEmpty() || !rowLine.contains("|")) break
                rows += splitTableRow(lines[i])
                i++
            }
            if (headers.isNotEmpty()) blocks += MdBlock.TableBlock(headers, rows)
            continue
        }
        val paragraph = StringBuilder()
        while (i < lines.size) {
            val current = lines[i]
            if (current.isBlank()) break
            if (paragraph.isNotEmpty() && startsBlock(lines, i)) break
            if (paragraph.isNotEmpty()) paragraph.append('\n')
            paragraph.append(current.trim())
            i++
        }
        if (paragraph.isNotEmpty()) blocks += MdBlock.Paragraph(paragraph.toString())
    }
    return blocks
}

private fun startsBlock(lines: List<String>, index: Int): Boolean {
    val line = lines[index].trimEnd()
    val trimmed = line.trimStart()
    if (trimmed.isEmpty()) return true
    if (FENCE_RE.matches(line) || HEADING_RE.matches(line) || HR_RE.matches(line.trim())) return true
    if (trimmed.startsWith(">") || LIST_RE.matches(line)) return true
    return trimmed.contains("|") && index + 1 < lines.size && isTableDelimiter(lines[index + 1])
}

private fun isTableDelimiter(line: String): Boolean {
    val compact = line.trim()
    if (!compact.contains("|") || !compact.contains('-')) return false
    val cells = splitTableRow(line)
    return cells.isNotEmpty() && cells.all { TABLE_DELIM_Cell_RE.matches(it) }
}

private fun splitTableRow(line: String): List<String> {
    var s = line.trim()
    if (s.startsWith("|")) s = s.substring(1)
    if (s.endsWith("|") && !s.endsWith("\\|")) s = s.dropLast(1)
    val cells = ArrayList<String>()
    val current = StringBuilder()
    var escaped = false
    for (ch in s) {
        when {
            escaped -> {
                current.append(ch)
                escaped = false
            }
            ch == '\\' -> escaped = true
            ch == '|' -> {
                cells += current.toString().trim()
                current.setLength(0)
            }
            else -> current.append(ch)
        }
    }
    cells += current.toString().trim()
    return cells
}

internal data class InlineContext(
    val code: SpanStyle,
    val link: SpanStyle,
    val linkStyles: TextLinkStyles?,
)

internal fun markdownInline(text: String, ctx: InlineContext): AnnotatedString =
    buildAnnotatedString {
        appendMarkdownInline(
            text = text,
            base = SpanStyle(),
            ctx = ctx,
            depth = 0,
        )
    }

private fun AnnotatedString.Builder.appendMarkdownInline(
    text: String,
    base: SpanStyle,
    ctx: InlineContext,
    depth: Int,
) {
    if (depth > 8) {
        pushStyle(base)
        append(text)
        pop()
        return
    }
    val plain = StringBuilder()
    fun appendStyled(value: String, style: SpanStyle) {
        pushStyle(style)
        append(value)
        pop()
    }
    fun flush() {
        if (plain.isNotEmpty()) {
            appendStyled(plain.toString(), base)
            plain.setLength(0)
        }
    }
    var i = 0
    val len = text.length
    while (i < len) {
        val c = text[i]
        when {
            c == '\\' && i + 1 < len && text[i + 1] in "\\`*_[]~#" -> {
                plain.append(text[i + 1])
                i += 2
            }
            c == '`' -> {
                var n = 1
                while (i + n < len && text[i + n] == '`') n++
                val delimiter = "`".repeat(n)
                val close = text.indexOf(delimiter, i + n)
                if (close > i + n) {
                    flush()
                    var code = text.substring(i + n, close)
                    if (code.length >= 2 && code.startsWith(' ') && code.endsWith(' ') && code.isNotBlank()) {
                        code = code.substring(1, code.length - 1)
                    }
                    appendStyled(code, base.merge(ctx.code))
                    i = close + n
                } else {
                    plain.append(delimiter)
                    i += n
                }
            }
            text.startsWith("**", i) || text.startsWith("__", i) -> {
                val delimiter = text.substring(i, i + 2)
                if (delimiter == "__" && isIntraWord(text, i)) {
                    plain.append(c)
                    i++
                    continue
                }
                val close = findClosing(text, delimiter, i + 2)
                if (close > i + 2) {
                    flush()
                    appendMarkdownInline(
                        text.substring(i + 2, close),
                        base.merge(SpanStyle(fontWeight = FontWeight.Bold)),
                        ctx,
                        depth + 1,
                    )
                    i = close + 2
                } else {
                    plain.append(delimiter)
                    i += 2
                }
            }
            text.startsWith("~~", i) -> {
                val close = findClosing(text, "~~", i + 2)
                if (close > i + 2) {
                    flush()
                    appendMarkdownInline(
                        text.substring(i + 2, close),
                        base.merge(SpanStyle(textDecoration = TextDecoration.LineThrough)),
                        ctx,
                        depth + 1,
                    )
                    i = close + 2
                } else {
                    plain.append("~~")
                    i += 2
                }
            }
            c == '*' || c == '_' -> {
                if (c == '_' && isIntraWord(text, i)) {
                    plain.append(c)
                    i++
                    continue
                }
                val close = findItalicClose(text, c, i + 1)
                if (close > i + 1 && text[i + 1] != ' ') {
                    flush()
                    appendMarkdownInline(
                        text.substring(i + 1, close),
                        base.merge(SpanStyle(fontStyle = FontStyle.Italic)),
                        ctx,
                        depth + 1,
                    )
                    i = close + 1
                } else {
                    plain.append(c)
                    i++
                }
            }
            c == '[' -> {
                val closeBracket = text.indexOf(']', i + 1)
                if (
                    closeBracket > i + 1 &&
                    closeBracket + 1 < len &&
                    text[closeBracket + 1] == '('
                ) {
                    val closeParen = text.indexOf(')', closeBracket + 2)
                    if (closeParen > closeBracket + 2) {
                        val label = text.substring(i + 1, closeBracket)
                        val rawUrl = text.substring(closeBracket + 2, closeParen).trim()
                        val url = rawUrl.substringBefore(' ')
                        if (url.isNotEmpty()) {
                            flush()
                            appendLink(label, url, base, ctx, depth)
                            i = closeParen + 1
                            continue
                        }
                    }
                }
                plain.append(c)
                i++
            }
            (text.startsWith("https://", i) || text.startsWith("http://", i)) &&
                (i == 0 || !text[i - 1].isLetterOrDigit()) -> {
                var end = i
                while (end < len && !text[end].isWhitespace() && text[end] !in "<>\"'") end++
                var url = text.substring(i, end)
                while (url.isNotEmpty() && url.last() in ".,;:!?)]}") url = url.dropLast(1)
                if (url.length > 8) {
                    flush()
                    appendLink(url, url, base, ctx, depth)
                    i += url.length
                } else {
                    plain.append(c)
                    i++
                }
            }
            else -> {
                plain.append(c)
                i++
            }
        }
    }
    flush()
}

private fun isIntraWord(text: String, index: Int): Boolean {
    val before = text.getOrNull(index - 1)
    val after = text.getOrNull(index + 1)
    return (before?.isLetterOrDigit() == true) && (after?.isLetterOrDigit() == true)
}

private fun findClosing(text: String, delimiter: String, from: Int): Int {
    var index = text.indexOf(delimiter, from)
    while (index >= 0) {
        if (index == 0 || text[index - 1] != '\\') return index
        index = text.indexOf(delimiter, index + delimiter.length)
    }
    return -1
}

private fun findItalicClose(text: String, marker: Char, from: Int): Int {
    var j = from
    while (j < text.length) {
        val ch = text[j]
        if (ch == marker && (j == 0 || text[j - 1] != '\\')) {
            if (j + 1 < text.length && text[j + 1] == marker) {
                j += 2
                continue
            }
            if (marker == '_' && j + 1 < text.length && text[j + 1].isLetterOrDigit()) {
                j++
                continue
            }
            if (j > from && text[j - 1] != ' ') return j
        }
        j++
    }
    return -1
}

private fun AnnotatedString.Builder.appendLink(
    label: String,
    url: String,
    base: SpanStyle,
    ctx: InlineContext,
    depth: Int,
) {
    val clickable = url.startsWith("http://") || url.startsWith("https://") || url.startsWith("mailto:")
    if (clickable && ctx.linkStyles != null) {
        withLink(LinkAnnotation.Url(url = url, styles = ctx.linkStyles)) {
            appendMarkdownInline(label, base.merge(ctx.link), ctx, depth + 1)
        }
    } else {
        appendMarkdownInline(label, base.merge(ctx.link), ctx, depth + 1)
    }
}

/**
 * 对话回答的 Markdown 富文本渲染。支持标题、段落、粗体/斜体/删除线、行内代码、
 * 围栏代码块、有序/无序列表、引用、表格、分隔线与可点击链接；流式输出时末尾带光标。
 */
@Composable
fun HarnessMarkdown(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = Color.Unspecified,
    streaming: Boolean = false,
    compact: Boolean = false,
) {
    val blocks = remember(text) { parseMarkdownBlocks(text) }
    val scheme = MaterialTheme.colorScheme
    val contentColor = if (color == Color.Unspecified) LocalContentColor.current else color
    val baseSize = if (style.fontSize.isSpecified) style.fontSize.value else 15f
    val lineHeight = if (style.lineHeight.isSpecified) style.lineHeight.value else (baseSize * 1.5f)
    val ctx = InlineContext(
        code = SpanStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = (baseSize * 0.9f).sp,
            background = scheme.surfaceContainerHighest.copy(alpha = 0.78f),
            color = contentColor,
        ),
        link = SpanStyle(
            color = scheme.primary,
            textDecoration = TextDecoration.Underline,
        ),
        linkStyles = TextLinkStyles(
            style = SpanStyle(
                color = scheme.primary,
                textDecoration = TextDecoration.Underline,
            ),
        ),
    )
    val spacing = if (compact) 5.dp else 8.dp
    val tableBorder = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.55f))

    if (blocks.isEmpty()) {
        if (streaming) Text("▍", style = style, color = contentColor, modifier = modifier)
        return
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing)) {
        blocks.forEachIndexed { index, block ->
            val isLast = index == blocks.lastIndex
            val cursor = isLast && streaming
            when (block) {
                is MdBlock.Paragraph -> Text(
                    text = markdownInline(block.text + if (cursor) " ▍" else "", ctx),
                    style = style,
                    color = contentColor,
                    modifier = Modifier.fillMaxWidth(),
                )
                is MdBlock.Heading -> {
                    val factor = when (block.level) {
                        1 -> 1.45f
                        2 -> 1.32f
                        3 -> 1.20f
                        4 -> 1.10f
                        else -> 1.04f
                    }
                    val headingStyle = style.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = (baseSize * factor).sp,
                        lineHeight = (lineHeight * 1.12f).sp,
                    )
                    Text(
                        text = markdownInline(block.text + if (cursor) " ▍" else "", ctx),
                        style = headingStyle,
                        color = contentColor,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                is MdBlock.Code -> MarkdownCodeBlock(block, contentColor, baseSize, compact, cursor)
                is MdBlock.ListBlock -> MarkdownList(block, ctx, style, contentColor, baseSize, compact, cursor)
                is MdBlock.Quote -> MarkdownQuote(block, ctx, style, contentColor, cursor)
                is MdBlock.TableBlock -> MarkdownTable(block, ctx, style, contentColor, baseSize, compact, tableBorder)
                MdBlock.Rule -> HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.65f))
            }
        }
    }
}

@Composable
private fun MarkdownCodeBlock(
    block: MdBlock.Code,
    contentColor: Color,
    baseSize: Float,
    compact: Boolean,
    cursor: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(if (compact) 10.dp else 12.dp),
        color = scheme.surfaceContainerHighest.copy(alpha = 0.62f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(horizontal = 12.dp, vertical = if (compact) 8.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (block.lang.isNotBlank()) {
                Text(
                    block.lang,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.primary,
                    fontWeight = FontWeight.Medium,
                )
            }
            Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                Text(
                    text = block.code + if (cursor) " ▍" else "",
                    fontFamily = FontFamily.Monospace,
                    fontSize = (baseSize * 0.88f).sp,
                    lineHeight = (baseSize * 1.45f).sp,
                    color = contentColor,
                    softWrap = false,
                    modifier = Modifier.padding(end = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun MarkdownList(
    block: MdBlock.ListBlock,
    ctx: InlineContext,
    style: TextStyle,
    contentColor: Color,
    baseSize: Float,
    compact: Boolean,
    trailingCursor: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
    ) {
        block.items.forEachIndexed { index, item ->
            var content = item.text
            var marker = if (item.ordered) item.marker else "•"
            if (!item.ordered) {
                when {
                    content.startsWith("[ ] ") -> {
                        marker = "☐"
                        content = content.removePrefix("[ ] ")
                    }
                    content.startsWith("[x] ", ignoreCase = true) || content.startsWith("[X] ", ignoreCase = true) -> {
                        marker = "☑"
                        content = content.substring(4)
                    }
                }
            }
            val cursor = trailingCursor && index == block.items.lastIndex
            Row(
                Modifier.fillMaxWidth().padding(start = (item.indent * 14).dp),
                verticalAlignment = androidx.compose.ui.Alignment.Top,
            ) {
                Text(
                    marker,
                    style = style.copy(fontWeight = FontWeight.Medium),
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .widthIn(min = if (item.ordered) (baseSize * 1.5f).dp else (baseSize * 1.05f).dp)
                        .padding(end = 4.dp),
                )
                Text(
                    text = markdownInline(content + if (cursor) " ▍" else "", ctx),
                    style = style,
                    color = contentColor,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun MarkdownQuote(
    block: MdBlock.Quote,
    ctx: InlineContext,
    style: TextStyle,
    contentColor: Color,
    cursor: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = scheme.surfaceContainerHigh.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(
                Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(scheme.primary.copy(alpha = 0.65f)),
            )
            Text(
                text = markdownInline(block.text + if (cursor) " ▍" else "", ctx),
                style = style.copy(fontStyle = FontStyle.Italic),
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun MarkdownTable(
    block: MdBlock.TableBlock,
    ctx: InlineContext,
    style: TextStyle,
    contentColor: Color,
    baseSize: Float,
    compact: Boolean,
    border: BorderStroke,
) {
    val scheme = MaterialTheme.colorScheme
    val columns = maxOf(block.headers.size, block.rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = scheme.surfaceContainerHigh.copy(alpha = 0.42f),
        border = border,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth()) {
            MarkdownTableRow(block.headers, columns, true, ctx, style, contentColor, baseSize, compact)
            block.rows.forEachIndexed { index, row ->
                if (index > 0) HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))
                else HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.65f))
                MarkdownTableRow(row, columns, false, ctx, style, contentColor, baseSize, compact)
            }
        }
    }
}

@Composable
private fun MarkdownTableRow(
    cells: List<String>,
    columns: Int,
    header: Boolean,
    ctx: InlineContext,
    style: TextStyle,
    contentColor: Color,
    baseSize: Float,
    compact: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth()) {
        for (column in 0 until columns) {
            val cell = cells.getOrNull(column).orEmpty()
            Box(
                Modifier
                    .weight(1f)
                    .padding(
                        horizontal = if (compact) 6.dp else 8.dp,
                        vertical = if (compact) 5.dp else 7.dp,
                    ),
            ) {
                Text(
                    text = markdownInline(cell, ctx),
                    style = style.copy(
                        fontSize = (baseSize * if (compact) 0.86f else 0.9f).sp,
                        lineHeight = (baseSize * 1.45f).sp,
                    ),
                    fontWeight = if (header) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (header) scheme.onSurface else contentColor,
                )
            }
        }
    }
}
