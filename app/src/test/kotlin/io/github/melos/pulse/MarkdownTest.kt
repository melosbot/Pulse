package io.github.melos.pulse

import io.github.melos.pulse.model.GotifyMessage
import io.github.melos.pulse.ui.MarkdownRenderer
import io.github.melos.pulse.ui.markdown.MarkdownParser
import io.github.melos.pulse.ui.markdown.MarkdownText
import io.github.melos.pulse.ui.markdown.MdAlign
import io.github.melos.pulse.ui.markdown.MdBlock
import io.github.melos.pulse.ui.markdown.MdInline
import io.github.melos.pulse.ui.previewText
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Markdown 解析与纯文本化。
 * 渲染层是 Compose，没法在纯 JVM 里断言像素；这里锁的是解析模型与预览文本，
 * 也就是「语法支持范围」这一层——渲染颜色/字号属于界面评审。
 */
class MarkdownTest {

    private fun blocks(markdown: String): List<MdBlock> = MarkdownParser.parse(markdown)

    private fun paragraph(markdown: String): List<MdInline> {
        val block = blocks(markdown).filterIsInstance<MdBlock.Paragraph>().first()
        return block.inlines
    }

    private fun List<MdInline>.text(): String = MarkdownText.plain(
        listOf(MdBlock.Paragraph(this))
    )

    // MARK: - 块级

    @Test
    fun `ATX 标题解析层级并去掉井号`() {
        val result = blocks("# 一\n\n### 三")
        assertEquals(2, result.size)
        val first = result[0] as MdBlock.Heading
        assertEquals(1, first.level)
        assertEquals("一", first.inlines.text())
        assertEquals(3, (result[1] as MdBlock.Heading).level)
    }

    @Test
    fun `Setext 标题也算标题`() {
        val result = blocks("标题\n===\n\n副标题\n---")
        assertEquals(2, result.size)
        assertEquals(1, (result[0] as MdBlock.Heading).level)
        assertEquals(2, (result[1] as MdBlock.Heading).level)
    }

    @Test
    fun `标题闭合井号不残留`() {
        val heading = blocks("## 库存预警 ##")[0] as MdBlock.Heading
        assertEquals("库存预警", heading.inlines.text())
    }

    @Test
    fun `加粗斜体删除线进入同一个文本节点`() {
        val inlines = paragraph("**粗** *斜* ~~删~~")
        val texts = inlines.filterIsInstance<MdInline.Text>()
        assertTrue(texts.any { it.text == "粗" && it.bold })
        assertTrue(texts.any { it.text == "斜" && it.italic })
        assertTrue(texts.any { it.text == "删" && it.strike })
    }

    @Test
    fun `嵌套强调保留两层样式`() {
        val inlines = paragraph("**粗里带*斜*尾**")
        val texts = inlines.filterIsInstance<MdInline.Text>()
        assertTrue(texts.any { it.text == "斜" && it.bold && it.italic })
    }

    @Test
    fun `行内代码标记为 code 并去掉反引号`() {
        val texts = paragraph("用 `state.value` 读取").filterIsInstance<MdInline.Text>()
        assertTrue(texts.any { it.text == "state.value" && it.code })
        assertEquals(listOf("用 ", "state.value", " 读取"), texts.map { it.text })
    }

    @Test
    fun `链接保留地址与子节点`() {
        val link = paragraph("见 [官网](https://gotify.net)").filterIsInstance<MdInline.Link>().single()
        assertEquals("https://gotify.net", link.destination)
        assertEquals("官网", link.children.text())
    }

    @Test
    fun `引用式链接也能解析`() {
        val link = paragraph("[文档][ref]\n\n[ref]: https://example.com/doc")
            .filterIsInstance<MdInline.Link>()
            .single()
        assertEquals("https://example.com/doc", link.destination)
    }

    @Test
    fun `裸链接自动识别`() {
        val link = paragraph("访问 https://gotify.net 看看").filterIsInstance<MdInline.Link>().single()
        assertEquals("https://gotify.net", link.destination)
    }

    @Test
    fun `图片保留 alt 与地址`() {
        val image = paragraph("![结构图](https://a.com/a.png)").filterIsInstance<MdInline.Image>().single()
        assertEquals("https://a.com/a.png", image.destination)
        assertEquals("结构图", image.alt.text())
    }

    @Test
    fun `无序列表与嵌套列表`() {
        val list = blocks("- a\n- b\n  - b1\n  - b2")[0] as MdBlock.BulletList
        assertEquals(2, list.items.size)
        assertTrue(list.tight)
        val nested = list.items[1].blocks.filterIsInstance<MdBlock.BulletList>().single()
        assertEquals(2, nested.items.size)
    }

    @Test
    fun `有序列表保留起始编号`() {
        val list = blocks("3. c\n4. d")[0] as MdBlock.OrderedList
        assertEquals(3, list.start)
        assertEquals(2, list.items.size)
    }

    @Test
    fun `任务列表区分勾选状态`() {
        val list = blocks("- [x] 完成\n- [ ] 未完成")[0] as MdBlock.BulletList
        assertEquals(true, list.items[0].checked)
        assertEquals(false, list.items[1].checked)
        // 勾选标记不能作为正文漏出来
        assertNull(list.items[0].blocks.filterIsInstance<MdBlock.Paragraph>().firstOrNull()
            ?.inlines?.filterIsInstance<MdInline.Text>()?.firstOrNull { it.text.contains("[x]") })
    }

    @Test
    fun `围栏代码块保留语言与内容`() {
        val code = blocks("```kotlin\nval x = \"**不解析**\"\n```")[0] as MdBlock.CodeBlock
        assertEquals("kotlin", code.language)
        assertEquals("val x = \"**不解析**\"", code.code)
    }

    @Test
    fun `缩进代码块没有语言`() {
        val code = blocks("    val y = 1")[0] as MdBlock.CodeBlock
        assertNull(code.language)
        assertEquals("val y = 1", code.code)
    }

    @Test
    fun `引用块保留内部块结构`() {
        val quote = blocks("> 引用\n>\n> - q1")[0] as MdBlock.Quote
        assertEquals(2, quote.blocks.size)
        assertTrue(quote.blocks[1] is MdBlock.BulletList)
    }

    @Test
    fun `表格解析表头行与对齐`() {
        val table = blocks("| 左 | 中 | 右 |\n|:--|:-:|--:|\n| 1 | 2 | 3 |")[0] as MdBlock.Table
        assertEquals(3, table.header.size)
        assertEquals(MdAlign.Left, table.header[0].alignment)
        assertEquals(MdAlign.Center, table.header[1].alignment)
        assertEquals(MdAlign.Right, table.header[2].alignment)
        assertEquals(1, table.rows.size)
        assertEquals("1", table.rows[0][0].inlines.text())
    }

    @Test
    fun `分割线识别为 Rule`() {
        assertTrue(blocks("---")[0] is MdBlock.Rule)
    }

    @Test
    fun `硬换行与软换行分开`() {
        val inlines = paragraph("软\n换  \n硬")
        assertTrue(inlines.any { it is MdInline.LineBreak && !it.hard })
        assertTrue(inlines.any { it is MdInline.LineBreak && it.hard })
    }

    @Test
    fun `HTML 块去掉标签只留文字`() {
        val html = blocks("<div>raw</div>")[0] as MdBlock.Html
        assertEquals("raw", html.literal)
    }

    @Test
    fun `行内 HTML 去掉标签并解实体`() {
        val texts = paragraph("a <b>bold</b> &amp; b").filterIsInstance<MdInline.Text>()
            .joinToString("") { it.text }
        assertTrue(texts.contains("bold"))
        assertTrue(texts.contains("&"))
        assertFalse(texts.contains("<b>"))
        assertFalse(texts.contains("&amp;"))
    }

    @Test
    fun `转义标记输出字面量`() {
        val texts = paragraph("\\*不斜体\\*").filterIsInstance<MdInline.Text>()
        assertEquals("*不斜体*", texts.joinToString("") { it.text })
        assertTrue(texts.none { it.italic })
    }

    @Test
    fun `空文本解析为空列表`() {
        assertTrue(MarkdownParser.parse("").isEmpty())
        assertTrue(MarkdownParser.parse("   \n\n").isEmpty())
    }

    // MARK: - 纯文本

    @Test
    fun `纯文本剥掉标记只留内容`() {
        val text = MarkdownText.plain("# 标题\n\n**粗** 和 *斜*、`code`、[链接](https://a.com)")
        assertEquals("标题\n粗 和 斜、code、链接", text)
    }

    @Test
    fun `纯文本列表保留项目符号与编号`() {
        assertEquals("• a\n• b", MarkdownText.plain("- a\n- b"))
        assertEquals("1. a\n2. b", MarkdownText.plain("1. a\n2. b"))
        assertEquals("3. c", MarkdownText.plain("3. c"))
    }

    @Test
    fun `纯文本图片用 alt`() {
        assertEquals("结构图", MarkdownText.plain("![结构图](https://a.com/a.png)"))
    }

    @Test
    fun `纯文本代码块保留内容`() {
        assertEquals("val x = 1", MarkdownText.plain("```kotlin\nval x = 1\n```"))
    }

    @Test
    fun `纯文本表格按行拼接`() {
        assertEquals("A  B\n1  2", MarkdownText.plain("| A | B |\n| - | - |\n| 1 | 2 |"))
    }

    // MARK: - 与消息模型的衔接

    @Test
    fun `纯文本消息的 previewText 原样返回`() {
        val message = GotifyMessage(id = 1, message = "**原样** 保留")
        assertEquals("**原样** 保留", message.previewText)
    }

    @Test
    fun `markdown 消息的 previewText 走解析`() {
        val message = GotifyMessage(
            id = 1,
            message = "**粗体** 和 `code`",
            extras = buildJsonObject {
                putJsonObject("client::display") {
                    put("contentType", JsonPrimitive("text/markdown"))
                }
            }
        )
        assertEquals("粗体 和 code", message.previewText)
    }

    @Test
    fun `MarkdownRenderer 的外观与纯文本保持一致`() {
        val sample = "## 标题\n\n- [官网](https://gotify.net)\n- `code`"
        assertEquals(MarkdownText.plain(sample), MarkdownRenderer.plainPreview(sample))
    }
}
