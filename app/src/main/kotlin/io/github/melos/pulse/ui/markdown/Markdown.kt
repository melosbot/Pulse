package io.github.melos.pulse.ui.markdown

import io.github.melos.pulse.data.UrlMatcher
import org.commonmark.Extension
import org.commonmark.ext.autolink.AutolinkExtension
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableBody
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableHead
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.task.list.items.TaskListItemMarker
import org.commonmark.ext.task.list.items.TaskListItemsExtension
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.LinkReferenceDefinition
import org.commonmark.node.ListBlock
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.Parser

/**
 * Markdown 的中间模型：解析与渲染彻底分开。
 *
 * 解析交给 commonmark-java（完整 CommonMark + GFM 扩展），它只负责语法正确；
 * 这里把 commonmark 的 Node 转成不依赖任何库的纯 Kotlin 模型，
 * 渲染层（MarkdownBody）只认这个模型——换解析器或单测都不需要 Compose。
 */
sealed interface MdBlock {
    data class Heading(val level: Int, val inlines: List<MdInline>) : MdBlock
    data class Paragraph(val inlines: List<MdInline>) : MdBlock
    data class CodeBlock(val language: String?, val code: String) : MdBlock
    data class Quote(val blocks: List<MdBlock>) : MdBlock
    data class BulletList(val items: List<MdListItem>, val tight: Boolean) : MdBlock
    data class OrderedList(
        val start: Int,
        val items: List<MdListItem>,
        val tight: Boolean
    ) : MdBlock
    data class Table(val header: List<MdCell>, val rows: List<List<MdCell>>) : MdBlock
    data class Html(val literal: String) : MdBlock
    data object Rule : MdBlock
}

data class MdListItem(val blocks: List<MdBlock>, val checked: Boolean? = null)

data class MdCell(val inlines: List<MdInline>, val alignment: MdAlign = MdAlign.None)

enum class MdAlign { None, Left, Center, Right }

sealed interface MdInline {
    data class Text(
        val text: String,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val strike: Boolean = false,
        val code: Boolean = false
    ) : MdInline

    data class Link(val children: List<MdInline>, val destination: String) : MdInline

    data class Image(val alt: List<MdInline>, val destination: String) : MdInline

    data class LineBreak(val hard: Boolean) : MdInline
}

private val HTML_TAG = Regex("<[^>]*>")
private val HTML_SPACE = Regex("\\s+")

/**
 * HTML 不做渲染也不展示源码：去掉标签、解几个常见实体，只留可读文字。
 * 不为 HTML 引入解析器——Gotify 消息里的 HTML 基本只是推送模板残留的 div/br。
 */
private fun htmlToPlain(html: String): String =
    html.replace(HTML_TAG, " ")
        .replace("&nbsp;", " ")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
        .replace(HTML_SPACE, " ")
        .trim()

object MarkdownParser {

    private val extensions: List<Extension> = listOf(
        TablesExtension.create(),
        StrikethroughExtension.create(),
        TaskListItemsExtension.create(),
        AutolinkExtension.create()
    )

    /** commonmark 的 Parser 是不可变且线程安全的，可以复用同一个实例 */
    private val parser: Parser = Parser.builder().extensions(extensions).build()

    fun parse(markdown: String): List<MdBlock> {
        if (markdown.isBlank()) return emptyList()
        return try {
            blocksOf(parser.parse(markdown))
        } catch (_: Exception) {
            // 解析器对病态输入（超深嵌套等）可能抛异常；消息内容不可控，
            // 失败时按纯文本段落降级，绝不让详情页崩掉
            listOf(MdBlock.Paragraph(listOf(MdInline.Text(markdown))))
        }
    }

    private fun blocksOf(parent: Node): List<MdBlock> {
        val result = mutableListOf<MdBlock>()
        var node = parent.firstChild
        while (node != null) {
            val block = blockOf(node)
            if (block != null) {
                result += block
            } else if (node.firstChild != null) {
                // 未知的容器节点（自定义扩展）至少不要吞掉其内容
                result += blocksOf(node)
            }
            node = node.next
        }
        return result
    }

    private fun blockOf(node: Node): MdBlock? = when (node) {
        is Heading -> MdBlock.Heading(node.level, inlinesOf(node))
        is Paragraph -> MdBlock.Paragraph(inlinesOf(node))
        is FencedCodeBlock -> MdBlock.CodeBlock(
            language = node.info?.trim()?.substringBefore(' ')?.takeIf { it.isNotEmpty() },
            code = node.literal.trimEnd('\n')
        )
        is IndentedCodeBlock -> MdBlock.CodeBlock(null, node.literal.trimEnd('\n'))
        is BlockQuote -> MdBlock.Quote(blocksOf(node))
        is BulletList -> MdBlock.BulletList(node.listItems(), node.isTight)
        is OrderedList -> MdBlock.OrderedList(node.startNumber, node.listItems(), node.isTight)
        is ThematicBreak -> MdBlock.Rule
        is TableBlock -> tableOf(node)
        is HtmlBlock -> htmlToPlain(node.literal)
            .takeIf { it.isNotEmpty() }
            ?.let { MdBlock.Html(it) }
        is LinkReferenceDefinition -> null
        else -> null
    }

    private fun ListBlock.listItems(): List<MdListItem> {
        val items = mutableListOf<MdListItem>()
        var child = firstChild
        while (child != null) {
            if (child is ListItem) {
                val marker = child.firstChild as? TaskListItemMarker
                items += MdListItem(
                    blocks = blocksOf(child),
                    checked = marker?.isChecked
                )
            }
            child = child.next
        }
        return items
    }

    private fun tableOf(node: TableBlock): MdBlock.Table {
        var header: List<MdCell> = emptyList()
        val rows = mutableListOf<List<MdCell>>()

        var child = node.firstChild
        while (child != null) {
            when (child) {
                is TableHead -> child.firstChild?.let { header = cellsOf(it) }
                is TableBody -> {
                    var row = child.firstChild
                    while (row != null) {
                        rows += cellsOf(row)
                        row = row.next
                    }
                }
            }
            child = child.next
        }
        return MdBlock.Table(header, rows)
    }

    private fun cellsOf(row: Node): List<MdCell> {
        val cells = mutableListOf<MdCell>()
        var child = row.firstChild
        while (child != null) {
            if (child is TableCell) {
                cells += MdCell(
                    inlines = inlinesOf(child),
                    alignment = when (child.alignment) {
                        TableCell.Alignment.CENTER -> MdAlign.Center
                        TableCell.Alignment.RIGHT -> MdAlign.Right
                        TableCell.Alignment.LEFT -> MdAlign.Left
                        else -> MdAlign.None
                    }
                )
            }
            child = child.next
        }
        return cells
    }

    // MARK: - 行内

    private fun inlinesOf(parent: Node): List<MdInline> {
        val result = mutableListOf<MdInline>()
        collectInlines(parent, result, InlineStyle())
        return result
    }

    private data class InlineStyle(
        val bold: Boolean = false,
        val italic: Boolean = false,
        val strike: Boolean = false
    )

    private fun collectInlines(
        parent: Node,
        out: MutableList<MdInline>,
        style: InlineStyle,
        insideLink: Boolean = false
    ) {
        var node = parent.firstChild
        while (node != null) {
            when (node) {
                is Text -> appendTextWithUrls(node.literal, style, insideLink, out)
                is Code -> out += MdInline.Text(
                    node.literal,
                    bold = style.bold,
                    italic = style.italic,
                    strike = style.strike,
                    code = true
                )
                is StrongEmphasis -> collectInlines(node, out, style.copy(bold = true), insideLink)
                is Emphasis -> collectInlines(node, out, style.copy(italic = true), insideLink)
                is Strikethrough -> collectInlines(node, out, style.copy(strike = true), insideLink)
                is Link -> {
                    val onlyText = node.firstChild as? Text
                    val isBareHttpAutolink = onlyText != null &&
                        onlyText.next == null &&
                        onlyText.literal == node.destination &&
                        (node.destination.startsWith("http://", ignoreCase = true) ||
                            node.destination.startsWith("https://", ignoreCase = true))
                    if (isBareHttpAutolink) {
                        // AutolinkExtension 会把紧邻的中文/标点一并吞进 URL，用 UrlMatcher 重新精准切分
                        appendTextWithUrls(onlyText.literal, style, insideLink = false, out)
                    } else {
                        val children = mutableListOf<MdInline>()
                        collectInlines(node, children, style, insideLink = true)
                        out += MdInline.Link(children, node.destination)
                    }
                }
                is Image -> {
                    val alt = mutableListOf<MdInline>()
                    collectInlines(node, alt, style, insideLink = true)
                    out += MdInline.Image(alt, node.destination)
                }
                is SoftLineBreak -> out += MdInline.LineBreak(hard = false)
                is HardLineBreak -> out += MdInline.LineBreak(hard = true)
                is HtmlInline -> htmlToPlain(node.literal)
                    .takeIf { it.isNotEmpty() }
                    ?.let { appendTextWithUrls(it, style, insideLink, out) }
                is TaskListItemMarker -> Unit
                else -> if (node.firstChild != null) collectInlines(node, out, style, insideLink)
            }
            node = node.next
        }
    }

    /** 补齐 CommonMark AutolinkExtension 漏掉的中文紧邻裸链接（不在已有 Link / Code 内部时才切分） */
    private fun appendTextWithUrls(
        literal: String,
        style: InlineStyle,
        insideLink: Boolean,
        out: MutableList<MdInline>
    ) {
        if (insideLink) {
            out += MdInline.Text(literal, bold = style.bold, italic = style.italic, strike = style.strike)
            return
        }
        val matches = UrlMatcher.findAll(literal)
        if (matches.isEmpty()) {
            out += MdInline.Text(literal, bold = style.bold, italic = style.italic, strike = style.strike)
            return
        }
        var cursor = 0
        for (match in matches) {
            if (match.range.first > cursor) {
                out += MdInline.Text(
                    literal.substring(cursor, match.range.first),
                    bold = style.bold,
                    italic = style.italic,
                    strike = style.strike
                )
            }
            out += MdInline.Link(
                children = listOf(
                    MdInline.Text(
                        match.text,
                        bold = style.bold,
                        italic = style.italic,
                        strike = style.strike
                    )
                ),
                destination = match.url
            )
            cursor = match.range.last + 1
        }
        if (cursor < literal.length) {
            out += MdInline.Text(
                literal.substring(cursor),
                bold = style.bold,
                italic = style.italic,
                strike = style.strike
            )
        }
    }
}

/**
 * 纯文本化：列表/通知横幅与 Markdown 详情共用同一条解析路径，
 * 因此这里也必须是「解析后的文本」而不是正则剥符号。
 */
object MarkdownText {

    fun plain(markdown: String): String = plain(MarkdownParser.parse(markdown))

    fun plain(blocks: List<MdBlock>): String = buildString {
        appendBlocks(blocks, indent = "")
    }.trim()

    private fun StringBuilder.appendBlocks(blocks: List<MdBlock>, indent: String) {
        blocks.forEachIndexed { index, block ->
            if (index > 0) append('\n')
            appendBlock(block, indent)
        }
    }

    private fun StringBuilder.appendBlock(block: MdBlock, indent: String) {
        when (block) {
            is MdBlock.Heading -> append(indent).append(inlineText(block.inlines))
            is MdBlock.Paragraph -> append(indent).append(inlineText(block.inlines))
            is MdBlock.CodeBlock -> append(block.code)
            is MdBlock.Quote -> appendBlocks(block.blocks, indent)
            is MdBlock.Rule -> append(indent).append("———")
            is MdBlock.Html -> append(indent).append(block.literal)
            is MdBlock.BulletList -> block.items.forEachIndexed { index, item ->
                if (index > 0) append('\n')
                append(indent).append("• ")
                appendBlocks(item.blocks, "")
            }
            is MdBlock.OrderedList -> block.items.forEachIndexed { index, item ->
                if (index > 0) append('\n')
                append(indent).append(block.start + index).append(". ")
                appendBlocks(item.blocks, "")
            }
            is MdBlock.Table -> {
                val rows = listOf(block.header) + block.rows
                rows.forEachIndexed { index, row ->
                    if (index > 0) append('\n')
                    append(indent)
                    append(row.joinToString("  ") { inlineText(it.inlines) })
                }
            }
        }
    }

    private fun inlineText(inlines: List<MdInline>): String = buildString {
        inlines.forEach { inline ->
            when (inline) {
                is MdInline.Text -> append(inline.text)
                is MdInline.Link -> append(inlineText(inline.children))
                is MdInline.Image -> append(inlineText(inline.alt))
                is MdInline.LineBreak -> if (inline.hard) append('\n') else append(' ')
            }
        }
    }
}
