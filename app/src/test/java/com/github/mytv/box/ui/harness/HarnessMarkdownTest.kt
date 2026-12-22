package com.github.mytv.box.ui.harness

import android.app.Application
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class HarnessMarkdownTest {
    private val ctx = InlineContext(
        code = SpanStyle(background = Color.LightGray),
        link = SpanStyle(textDecoration = TextDecoration.Underline),
        linkStyles = TextLinkStyles(),
    )

    @Test
    fun `分块解析标题列表引用表格与未闭合代码块`() {
        val blocks = parseMarkdownBlocks(
            """
            # 标题

            - 第一项
            - [x] 已完成
            1. 有序项

            > 引用行

            | 列一 | 列二 |
            | --- | --- |
            | A | B |
            | C | D |

            ```python
            print(1)
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                MdBlock.Heading(1, "标题"),
                MdBlock.ListBlock(
                    listOf(
                        MdListItem("-", false, 0, "第一项"),
                        MdListItem("-", false, 0, "[x] 已完成"),
                        MdListItem("1.", true, 0, "有序项"),
                    ),
                ),
                MdBlock.Quote("引用行"),
                MdBlock.TableBlock(listOf("列一", "列二"), listOf(listOf("A", "B"), listOf("C", "D"))),
            ),
            blocks.subList(0, 4),
        )
        val code = blocks.last() as MdBlock.Code
        assertEquals("python", code.lang)
        assertEquals("print(1)", code.code)
        assertTrue(!code.closed)
    }

    @Test
    fun `四点反引号围栏内的三点围栏按原始代码保留`() {
        val blocks = parseMarkdownBlocks(
            """
            ````markdown
            # 示例
            ```javascript
            console.log(1)
            ```
            ````
            后面的段落
            """.trimIndent(),
        )
        assertEquals(2, blocks.size)
        val code = blocks[0] as MdBlock.Code
        assertEquals("markdown", code.lang)
        assertTrue(code.closed)
        assertTrue(code.code.contains("```javascript"))
        assertEquals(MdBlock.Paragraph("后面的段落"), blocks[1])
    }

    @Test
    fun `行内解析生成粗体斜体删除线行内代码与链接`() {
        val inline = markdownInline(
            "这是 **粗体** 和 *斜体* 还有 ~~删除~~ 与 `代码` 以及 [链接](https://example.com)",
            ctx,
        )
        assertEquals("这是 粗体 和 斜体 还有 删除 与 代码 以及 链接", inline.text)
        val spans = inline.spanStyles
        assertTrue(spans.any { it.item.fontWeight == FontWeight.Bold && inline.text.substring(it.start, it.end) == "粗体" })
        assertTrue(spans.any { it.item.fontStyle == FontStyle.Italic && inline.text.substring(it.start, it.end) == "斜体" })
        assertTrue(spans.any { it.item.textDecoration == TextDecoration.LineThrough && inline.text.substring(it.start, it.end) == "删除" })
        assertTrue(spans.any { inline.text.substring(it.start, it.end) == "代码" })
        val link = inline.getLinkAnnotations(0, inline.length).singleOrNull()?.item
        assertNotNull(link)
        assertTrue(link is LinkAnnotation.Url && link.url == "https://example.com")
    }

    @Test
    fun `普通星号与未闭合标记原样保留`() {
        val inline = markdownInline("2 * 3 = 6，**未闭合，`未闭合", ctx)
        assertEquals("2 * 3 = 6，**未闭合，`未闭合", inline.text)
        assertTrue(inline.spanStyles.none { it.item.fontWeight != null || it.item.fontStyle != null || it.item.textDecoration != null })
    }
}
