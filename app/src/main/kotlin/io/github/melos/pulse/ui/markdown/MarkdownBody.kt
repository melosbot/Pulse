package io.github.melos.pulse.ui.markdown

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.symbol.SymbolWeights
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.max
import kotlin.math.min

/**
 * Miuix 风格的 Markdown 渲染层。
 *
 * 只负责「怎么画」：颜色全部来自 MiuixTheme.colorScheme，字号来自 textStyles；
 * 行内代码的圆角底色无法用 SpanStyle 表达，用 TextLayoutResult 在 drawBehind 里补画。
 */
@Composable
fun MarkdownBody(
    markdown: String,
    baseUrl: String?,
    modifier: Modifier = Modifier
) {
    val blocks = remember(markdown) { MarkdownParser.parse(markdown) }
    MarkdownBlocks(blocks = blocks, baseUrl = baseUrl, modifier = modifier)
}

@Composable
private fun MarkdownBlocks(
    blocks: List<MdBlock>,
    baseUrl: String?,
    modifier: Modifier = Modifier,
    spacing: Dp = 10.dp,
    topLevel: Boolean = true,
    textColor: Color? = null
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing)
    ) {
        blocks.forEach { block ->
            MarkdownBlock(block, baseUrl, topLevel, textColor)
        }
    }
}

@Composable
private fun MarkdownBlock(
    block: MdBlock,
    baseUrl: String?,
    topLevel: Boolean,
    textColor: Color?
) {
    val scheme = MiuixTheme.colorScheme
    when (block) {
        is MdBlock.Heading -> TextBlock(
            inlines = block.inlines,
            style = headingStyle(block.level),
            color = textColor ?: scheme.onSurface,
            baseUrl = baseUrl,
            modifier = Modifier.padding(top = if (topLevel) 6.dp else 0.dp)
        )

        is MdBlock.Paragraph -> ParagraphView(
            inlines = block.inlines,
            baseUrl = baseUrl,
            color = textColor ?: scheme.onSurface
        )

        is MdBlock.CodeBlock -> CodeBlockView(block)

        is MdBlock.Quote -> QuoteView(block, baseUrl)

        is MdBlock.BulletList -> ListView(
            items = block.items,
            ordered = false,
            start = 1,
            tight = block.tight,
            baseUrl = baseUrl,
            textColor = textColor
        )

        is MdBlock.OrderedList -> ListView(
            items = block.items,
            ordered = true,
            start = block.start,
            tight = block.tight,
            baseUrl = baseUrl,
            textColor = textColor
        )

        is MdBlock.Table -> TableView(block, baseUrl, textColor)

        is MdBlock.Rule -> HorizontalDivider(
            thickness = 0.5.dp,
            color = scheme.dividerLine,
            modifier = Modifier.padding(vertical = 4.dp)
        )

        is MdBlock.Html -> Text(
            text = block.literal,
            style = MiuixTheme.textStyles.body2.copy(lineHeight = 1.45.em),
            color = scheme.onSurfaceVariantSummary
        )
    }
}

@Composable
private fun headingStyle(level: Int): TextStyle {
    val styles = MiuixTheme.textStyles
    val base = when (level) {
        1 -> styles.title2
        2 -> styles.title3
        3 -> styles.title4
        4 -> styles.headline1
        else -> styles.headline2
    }
    return base.copy(fontWeight = FontWeight.SemiBold, lineHeight = 1.35.em)
}

// MARK: - 段落与行内文本

@Composable
private fun ParagraphView(inlines: List<MdInline>, baseUrl: String?, color: Color) {
    val chunks = remember(inlines) { splitImages(inlines) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        chunks.forEach { chunk ->
            if (chunk.size == 1 && chunk[0] is MdInline.Image) {
                MarkdownImageView(chunk[0] as MdInline.Image, baseUrl)
            } else {
                TextBlock(inlines = chunk, style = bodyStyle(), color = color, baseUrl = baseUrl)
            }
        }
    }
}

private fun splitImages(inlines: List<MdInline>): List<List<MdInline>> {
    val result = mutableListOf<List<MdInline>>()
    var current = mutableListOf<MdInline>()
    inlines.forEach { inline ->
        if (inline is MdInline.Image) {
            if (current.isNotEmpty()) {
                result += current
                current = mutableListOf()
            }
            result += listOf(inline)
        } else {
            current += inline
        }
    }
    if (current.isNotEmpty()) result += current
    return result
}

@Composable
private fun TextBlock(
    inlines: List<MdInline>,
    style: TextStyle,
    color: Color,
    baseUrl: String?,
    modifier: Modifier = Modifier,
    textAlign: TextAlign = TextAlign.Start
) {
    if (inlines.isEmpty()) return
    val scheme = MiuixTheme.colorScheme
    val uriHandler = LocalUriHandler.current
    val codeBackground = scheme.surfaceContainerHigh
    val content = remember(inlines, scheme.primary, baseUrl, uriHandler) {
        buildInlineContent(inlines, scheme.primary, baseUrl) { url ->
            runCatching { uriHandler.openUri(url) }
        }
    }
    var layout by remember(content) { mutableStateOf<TextLayoutResult?>(null) }

    Text(
        text = content.annotated,
        style = style,
        color = color,
        textAlign = textAlign,
        onTextLayout = { layout = it },
        modifier = modifier.drawBehind {
            drawInlineCodeBackgrounds(layout, content.codeRanges, codeBackground)
        }
    )
}

@Composable
private fun bodyStyle(): TextStyle =
    MiuixTheme.textStyles.paragraph.copy(lineHeight = 1.45.em)

private class InlineContent(
    val annotated: AnnotatedString,
    val codeRanges: List<IntRange>
)

private fun buildInlineContent(
    inlines: List<MdInline>,
    linkColor: Color,
    baseUrl: String?,
    onOpenUrl: (String) -> Unit
): InlineContent {
    val codeRanges = mutableListOf<IntRange>()
    val annotated = buildAnnotatedString {
        appendInlines(inlines, linkColor, codeRanges, baseUrl, onOpenUrl)
    }
    return InlineContent(annotated, codeRanges)
}

private fun AnnotatedString.Builder.appendInlines(
    inlines: List<MdInline>,
    linkColor: Color,
    codeRanges: MutableList<IntRange>,
    baseUrl: String?,
    onOpenUrl: (String) -> Unit
) {
    inlines.forEach { inline ->
        when (inline) {
            is MdInline.Text -> {
                if (inline.code) {
                    val start = length
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 0.92.em
                        )
                    ) {
                        append(inline.text)
                    }
                    if (length > start) codeRanges += start until length
                } else {
                    withStyle(
                        SpanStyle(
                            fontWeight = if (inline.bold) FontWeight.SemiBold else null,
                            fontStyle = if (inline.italic) FontStyle.Italic else null,
                            textDecoration = if (inline.strike) {
                                TextDecoration.LineThrough
                            } else {
                                null
                            }
                        )
                    ) {
                        append(inline.text)
                    }
                }
            }

            is MdInline.Link -> {
                val url = resolveUrl(inline.destination, baseUrl, allowMailto = true)
                if (url != null) {
                    withLink(
                        LinkAnnotation.Url(
                            url = url,
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = linkColor,
                                    textDecoration = TextDecoration.Underline
                                )
                            ),
                            linkInteractionListener = { onOpenUrl(url) }
                        )
                    ) {
                        appendInlines(inline.children, linkColor, codeRanges, baseUrl, onOpenUrl)
                    }
                } else {
                    appendInlines(inline.children, linkColor, codeRanges, baseUrl, onOpenUrl)
                }
            }

            is MdInline.Image -> appendInlines(inline.alt, linkColor, codeRanges, baseUrl, onOpenUrl)

            is MdInline.LineBreak -> append(if (inline.hard) '\n' else ' ')
        }
    }
}

/** 相对地址按消息服务器地址补全；只放行 http/https（以及链接的 mailto） */
private fun resolveUrl(destination: String, baseUrl: String?, allowMailto: Boolean): String? {
    val raw = destination.trim()
    if (raw.isEmpty()) return null
    if (raw.startsWith("http://", ignoreCase = true) ||
        raw.startsWith("https://", ignoreCase = true)
    ) {
        return raw
    }
    if (allowMailto && raw.startsWith("mailto:", ignoreCase = true)) return raw
    if (raw.startsWith("#")) return null
    val base = baseUrl?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: return null
    return when {
        raw.startsWith("//") -> "https:$raw"
        raw.startsWith("/") -> base + raw
        else -> "$base/$raw"
    }
}

/**
 * 行内代码的圆角底色：SpanStyle 的 background 是矩形，
 * 这里按 TextLayoutResult 的字符包围盒逐行画圆角矩形。
 */
private fun DrawScope.drawInlineCodeBackgrounds(
    layout: TextLayoutResult?,
    ranges: List<IntRange>,
    color: Color
) {
    if (layout == null) return
    val padH = 3.dp.toPx()
    val radius = 4.dp.toPx()
    // 底色高度只比字身高一点点（≈1.06em）：再高就会把 1.45em 的行距吃掉，
    // 两行都有行内代码时看起来像行距被压缩。这里以字符盒中心为基准对齐。
    val chipHeight = layout.layoutInput.style.fontSize.toPx() * 1.06f

    ranges.forEach { range ->
        if (range.isEmpty()) return@forEach
        var index = range.first
        while (index <= range.last) {
            val line = layout.getLineForOffset(index)
            val lineEnd = min(range.last, layout.getLineEnd(line, visibleEnd = true) - 1)
            if (lineEnd < index) {
                index++
                continue
            }
            val startBox = layout.getBoundingBox(index)
            val endBox = layout.getBoundingBox(lineEnd)
            val left = startBox.left - padH
            val right = endBox.right + padH
            val centerY = (min(startBox.top, endBox.top) + max(startBox.bottom, endBox.bottom)) / 2f
            val top = centerY - chipHeight / 2f
            val bottom = centerY + chipHeight / 2f
            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(right - left, bottom - top),
                cornerRadius = CornerRadius(radius, radius)
            )
            index = lineEnd + 1
        }
    }
}

// MARK: - 代码块

@Composable
private fun CodeBlockView(block: MdBlock.CodeBlock) {
    val scheme = MiuixTheme.colorScheme
    val context = LocalContext.current
    var copied by remember(block.code) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(scheme.surfaceContainerHigh)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = block.language.orEmpty(),
                style = MiuixTheme.textStyles.footnote2,
                color = scheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                text = if (copied) "已复制" else "复制",
                onClick = {
                    copyToClipboard(context, "代码", block.code)
                    copied = true
                },
                minWidth = 0.dp,
                minHeight = 28.dp,
                insideMargin = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                textStyle = MiuixTheme.textStyles.footnote1
            )
        }
        Text(
            text = block.code,
            style = MiuixTheme.textStyles.body2.copy(
                fontFamily = FontFamily.Monospace,
                lineHeight = 1.5.em
            ),
            color = scheme.onSurface,
            modifier = Modifier
                .padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 12.dp)
                .horizontalScroll(rememberScrollState())
        )
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}

// MARK: - 引用

@Composable
private fun QuoteView(block: MdBlock.Quote, baseUrl: String?) {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(2.dp))
                .background(scheme.primary.copy(alpha = 0.45f))
        )
        MarkdownBlocks(
            blocks = block.blocks,
            baseUrl = baseUrl,
            modifier = Modifier.weight(1f),
            spacing = 6.dp,
            topLevel = false,
            textColor = scheme.onSurfaceVariantSummary
        )
    }
}

// MARK: - 列表

@Composable
private fun ListView(
    items: List<MdListItem>,
    ordered: Boolean,
    start: Int,
    tight: Boolean,
    baseUrl: String?,
    textColor: Color?
) {
    val scheme = MiuixTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if (tight) 4.dp else 8.dp)
    ) {
        items.forEachIndexed { index, item ->
            Row(modifier = Modifier.fillMaxWidth()) {
                when {
                    item.checked != null -> TaskMarker(item.checked)
                    ordered -> Text(
                        text = "${start + index}.",
                        style = bodyStyle(),
                        color = scheme.onSurfaceVariantSummary,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(24.dp)
                    )

                    else -> Text(
                        text = "•",
                        style = bodyStyle(),
                        color = scheme.onSurfaceVariantSummary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(18.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                MarkdownBlocks(
                    blocks = item.blocks,
                    baseUrl = baseUrl,
                    modifier = Modifier.weight(1f),
                    spacing = 6.dp,
                    topLevel = false,
                    textColor = textColor
                )
            }
        }
    }
}

@Composable
private fun TaskMarker(checked: Boolean) {
    val scheme = MiuixTheme.colorScheme
    val shape = RoundedCornerShape(5.dp)
    Box(
        modifier = Modifier
            .padding(top = 3.dp)
            .size(18.dp)
            .clip(shape)
            .background(if (checked) scheme.primary else Color.Transparent)
            .border(1.5.dp, if (checked) scheme.primary else scheme.outline, shape),
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Ok, weight = SymbolWeights.Regular),
                contentDescription = null,
                tint = scheme.onPrimary,
                modifier = Modifier.size(12.dp)
            )
        }
    }
}

// MARK: - 表格

@Composable
private fun TableView(table: MdBlock.Table, baseUrl: String?, textColor: Color?) {
    val scheme = MiuixTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    val columns = maxOf(table.header.size, table.rows.maxOfOrNull { it.size } ?: 0)
    if (columns == 0) return
    // 列宽按内容长度分配（有上下限），比等宽更接近表格本来的样子；
    // 每行都用同一组权重，列边界才对得齐
    val weights = List(columns) { column ->
        val cells = listOfNotNull(table.header.getOrNull(column)) +
            table.rows.mapNotNull { it.getOrNull(column) }
        val length = cells.maxOfOrNull { inlineLength(it.inlines) } ?: 0
        length.coerceIn(6, 40).toFloat()
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(0.5.dp, scheme.dividerLine, shape)
    ) {
        TableRowView(table.header, columns, weights, header = true, baseUrl = baseUrl, textColor = textColor)
        table.rows.forEach { row ->
            HorizontalDivider(thickness = 0.5.dp, color = scheme.dividerLine)
            TableRowView(row, columns, weights, header = false, baseUrl = baseUrl, textColor = textColor)
        }
    }
}

private fun inlineLength(inlines: List<MdInline>): Int = inlines.sumOf { inline ->
    when (inline) {
        is MdInline.Text -> inline.text.length
        is MdInline.Link -> inlineLength(inline.children)
        is MdInline.Image -> inlineLength(inline.alt)
        is MdInline.LineBreak -> 1
    }
}

@Composable
private fun TableRowView(
    cells: List<MdCell>,
    columns: Int,
    weights: List<Float>,
    header: Boolean,
    baseUrl: String?,
    textColor: Color?
) {
    val scheme = MiuixTheme.colorScheme
    // 表头用 Miuix subtitle（14sp Bold），正文用 body2，字号一致、靠字重与底色分层
    val style = if (header) MiuixTheme.textStyles.subtitle else MiuixTheme.textStyles.body2
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (header) scheme.secondaryContainerVariant else Color.Transparent)
    ) {
        repeat(columns) { column ->
            val cell = cells.getOrNull(column)
            Box(
                modifier = Modifier
                    .weight(weights.getOrElse(column) { 1f })
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                if (cell != null) {
                    TextBlock(
                        inlines = cell.inlines,
                        style = style,
                        color = if (header) scheme.onSurface else textColor ?: scheme.onSurface,
                        baseUrl = baseUrl,
                        textAlign = when (cell.alignment) {
                            MdAlign.Center -> TextAlign.Center
                            MdAlign.Right -> TextAlign.End
                            else -> TextAlign.Start
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

// MARK: - 图片

@Composable
private fun MarkdownImageView(image: MdInline.Image, baseUrl: String?) {
    val scheme = MiuixTheme.colorScheme
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val alt = remember(image.alt) { MarkdownText.plain(listOf(MdBlock.Paragraph(image.alt))) }
    val url = remember(image.destination, baseUrl) {
        resolveUrl(image.destination, baseUrl, allowMailto = false)
    }

    if (url == null) {
        Text(
            text = if (alt.isBlank()) "（图片）" else "（图片：$alt）",
            style = MiuixTheme.textStyles.footnote1,
            color = scheme.onSurfaceVariantSummary
        )
        return
    }

    val painter = rememberAsyncImagePainter(
        model = ImageRequest.Builder(context).data(url).crossfade(true).build()
    )
    val state by painter.state.collectAsState()
    val intrinsic = painter.intrinsicSize
    val ratio = if (intrinsic.width > 0f && intrinsic.height > 0f) {
        intrinsic.width / intrinsic.height
    } else {
        16f / 9f
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 380.dp)
            .aspectRatio(ratio.coerceIn(0.35f, 3f))
            .clip(RoundedCornerShape(10.dp))
            .background(scheme.surfaceContainerHigh)
            .clickable { runCatching { uriHandler.openUri(url) } },
        contentAlignment = Alignment.Center
    ) {
        when (state) {
            is AsyncImagePainter.State.Success -> Image(
                painter = painter,
                contentDescription = alt,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit
            )

            is AsyncImagePainter.State.Error -> Text(
                text = "图片加载失败",
                style = MiuixTheme.textStyles.footnote1,
                color = scheme.onSurfaceVariantSummary
            )

            else -> CircularProgressIndicator(size = 22.dp)
        }
    }
}
