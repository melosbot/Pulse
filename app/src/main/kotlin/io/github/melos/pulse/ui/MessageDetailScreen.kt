package io.github.melos.pulse.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import io.github.melos.pulse.data.UrlMatcher
import io.github.melos.pulse.data.VerificationCode
import io.github.melos.pulse.model.GotifyApplication
import io.github.melos.pulse.model.GotifyMessage
import io.github.melos.pulse.model.MessageContentType
import io.github.melos.pulse.model.PriorityTier
import io.github.melos.pulse.notify.FocusLog
import io.github.melos.pulse.ui.components.DialogBackHandler
import io.github.melos.pulse.ui.components.GotifyDialog
import io.github.melos.pulse.ui.components.GotifyDialogActions
import io.github.melos.pulse.ui.components.GotifyTopBar
import io.github.melos.pulse.ui.components.TopBarIconButton
import io.github.melos.pulse.ui.components.gotifyBackdrop
import io.github.melos.pulse.ui.components.rememberGotifyBackdrop
import io.github.melos.pulse.ui.components.supportsGlass
import io.github.melos.pulse.ui.markdown.MarkdownBody
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassPopupAnchor
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.GlassTransformPopup
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.icon.symbol.Store
import top.yukonga.miuix.kmp.symbol.SymbolWeights
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * 正文超过这个长度就只渲染前半段。
 * 一次性排版几十万字会把主线程卡住（单个 Text 的布局代价与字符数线性相关），
 * 2 万字符对一条通知来说已经远超正常长度，足够当护栏。
 */
private const val MAX_BODY_CHARS = 20_000

/**
 * 消息详情。
 *
 * 排版遵循 miuix guidelines：
 * - 二级页 = Scaffold + 自适应顶栏 + 返回键 + 一个主滚动容器（重复/超长内容用 LazyColumn）；
 * - 头部（应用身份行 + 标题）留在页面底色上，不进 Card——它不属于任何分组；
 * - 分组卡片横向 12dp 外边距、下 12dp，由卡片自身给一次，不再叠 Spacer；
 * - 标题用 title3 角色 + Medium，未读/已读的区分不在这里（详情页就是阅读页）；
 * - 优先级只保留与列表同款的 3dp 竖条，不写数值与档位文字。
 */
@Composable
fun MessageDetailScreen(
    message: GotifyMessage,
    app: GotifyApplication?,
    appName: String,
    baseUrl: String?,
    onMessage: (String) -> Unit,
    onDelete: (GotifyMessage) -> Unit,
    onBack: () -> Unit
) {
    val scheme = MiuixTheme.colorScheme
    val backdrop = rememberGotifyBackdrop()
    val listState = rememberLazyListState()
    val isScrolled by remember { derivedStateOf { listState.canScrollBackward } }
    val context = LocalContext.current

    remember(message.id) {
        FocusLog.traceMark("ui", "MessageDetailScreen id=${message.id} 优先级=${message.displayPriority}")
    }

    val verificationCode = remember(message.id, message.message) {
        VerificationCode.extract(message.displayTitle, message.message)
    }

    val moreAnchor = rememberGlassPopupAnchor()
    var showMore by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                GotifyTopBar(
                    title = "消息详情",
                    largeTitle = false,
                    backdrop = backdrop,
                    isScrolled = isScrolled,
                    navigationIcon = {
                        TopBarIconButton(
                            onClick = onBack,
                            icon = MiuixIcons.Symbol.Back,
                            contentDescription = "返回"
                        )
                    },
                    actions = {
                        TopBarIconButton(
                            onClick = { showMore = true },
                            icon = MiuixIcons.Symbol.More,
                            contentDescription = "更多",
                            modifier = Modifier.glassPopupAnchor(moreAnchor, cornerRadius = 20.dp)
                        )
                    }
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .gotifyBackdrop(backdrop)
                    .background(scheme.surface)
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .scrollEndHaptic(),
                    contentPadding = PaddingValues(
                        start = 12.dp,
                        end = 12.dp,
                        top = innerPadding.calculateTopPadding() + 12.dp,
                        bottom = innerPadding.calculateBottomPadding() + 24.dp
                    )
                ) {
                    item(key = "header") {
                        DetailHeader(
                            message = message,
                            app = app,
                            appName = appName,
                            baseUrl = baseUrl,
                            modifier = Modifier.padding(bottom = 12.dp)
                        )
                    }

                    // 验证码与正文同一张卡：码是这条消息的一部分，不该再单独占一张卡
                    item(key = "body") {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            insideMargin = PaddingValues(16.dp)
                        ) {
                            if (verificationCode != null) {
                                VerificationCodeRow(
                                    code = verificationCode,
                                    onCopy = {
                                        copyToClipboard(context, verificationCode)
                                        onMessage("已复制验证码")
                                    }
                                )
                                if (message.message.isNotBlank()) {
                                    Spacer(Modifier.height(14.dp))
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = MiuixTheme.colorScheme.dividerLine
                                    )
                                    Spacer(Modifier.height(14.dp))
                                }
                            }
                            MessageBody(message = message, baseUrl = baseUrl)
                        }
                    }
                }
            }

            // 低版本没有玻璃弹层，退回普通对话框（必须在 content 里才拿得到 popup host）
            if (!supportsGlass) {
                GotifyDialog(
                    show = showMore,
                    backdrop = backdrop,
                    title = "更多",
                    onDismissRequest = { showMore = false }
                ) {
                    Column {
                        TextButton(
                            text = "复制全文",
                            onClick = {
                                showMore = false
                                copyToClipboard(context, message.message)
                                onMessage("已复制全文")
                            },
                            colors = ButtonDefaults.textButtonColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        TextButton(
                            text = "删除消息",
                            onClick = { showMore = false; showDelete = true },
                            colors = ButtonDefaults.textButtonColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            GotifyDialog(
                show = showDelete,
                backdrop = backdrop,
                title = "删除消息",
                summary = "「${message.displayTitle.take(40)}」将从服务器和本机移除，且不可恢复。",
                onDismissRequest = { showDelete = false }
            ) {
                GotifyDialogActions(
                    cancelText = "取消",
                    confirmText = "删除",
                    onCancel = { showDelete = false },
                    onConfirm = {
                        showDelete = false
                        onDelete(message)
                        onBack()
                    },
                    destructive = true
                )
            }

            DialogBackHandler(show = showDelete) { showDelete = false }
            DialogBackHandler(show = showMore) { showMore = false }
        }

        // 玻璃弹层挂在 Scaffold 外层 BoxScope，否则会被顶栏压住
        if (supportsGlass) {
            MorePopup(
                show = showMore,
                anchor = moreAnchor,
                backdrop = backdrop,
                onCopy = {
                    showMore = false
                    copyToClipboard(context, message.message)
                    onMessage("已复制全文")
                },
                onDelete = { showMore = false; showDelete = true },
                onDismiss = { showMore = false }
            )
        }
    }
}

/** 头部：应用身份行（40dp 头像 + 应用名 + 时间）+ 竖条标题 */
@Composable
private fun DetailHeader(
    message: GotifyMessage,
    app: GotifyApplication?,
    appName: String,
    baseUrl: String?,
    modifier: Modifier = Modifier
) {
    val scheme = MiuixTheme.colorScheme
    val gotifyColors = GotifyThemeTokens.colors
    val tier = PriorityTier.of(message.displayPriority)

    // V2：一根竖条统管「标题 + 来源行」，整块只有一个左边缘，读起来是一个整体
    Row(modifier = modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(
            modifier = Modifier
                .padding(vertical = 1.dp)
                .width(3.dp)
                .fillMaxHeight()
                .background(tier.accentColor(gotifyColors), RoundedCornerShape(2.dp))
        )
        Spacer(Modifier.width(10.dp))

        Column {
            Text(
                text = message.displayTitle,
                style = MiuixTheme.textStyles.title3.copy(fontWeight = FontWeight.Medium),
                color = scheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(8.dp))

            // 来源行：图标 20dp，应用名与时间同为 footnote1（13sp），时间只用更淡的颜色区分
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppAvatarSmall(app = app, baseUrl = baseUrl)
                Spacer(Modifier.width(6.dp))
                Text(
                    text = appName,
                    style = MiuixTheme.textStyles.footnote1,
                    color = scheme.onSurfaceSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (message.fullTime.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = message.fullTime,
                        style = MiuixTheme.textStyles.footnote1.copy(fontFeatureSettings = "tnum"),
                        color = scheme.onSurfaceVariantSummary
                    )
                }
            }
        }
    }
}

/** 应用头像：20dp 盒 + 5dp 圆角，和 13sp 的来源文字配比 */
@Composable
private fun AppAvatarSmall(app: GotifyApplication?, baseUrl: String?) {
    val scheme = MiuixTheme.colorScheme
    val url = remember(app?.image, baseUrl) {
        app?.image?.let { appImageUrl(baseUrl.orEmpty(), it) }
    }
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(scheme.secondaryContainerVariant),
        contentAlignment = Alignment.Center
    ) {
        if (url != null) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current).data(url).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Store, weight = SymbolWeights.Regular),
                contentDescription = null,
                tint = scheme.onSurfaceVariantSummary,
                modifier = Modifier.size(12.dp)
            )
        }
    }
}

/** 正文：Markdown 全量渲染，纯文本自动匹配可点击 URL 并按段落排版；超长只渲染前 MAX_BODY_CHARS */
@Composable
private fun MessageBody(message: GotifyMessage, baseUrl: String?) {
    val scheme = MiuixTheme.colorScheme
    val uriHandler = LocalUriHandler.current
    val truncated = message.message.length > MAX_BODY_CHARS
    val text = if (truncated) message.message.take(MAX_BODY_CHARS) else message.message

    SelectionContainer {
        Column {
            when {
                message.message.isBlank() -> Text(
                    text = "（无正文内容）",
                    style = MiuixTheme.textStyles.main,
                    color = scheme.onSurfaceVariantSummary
                )

                message.contentType == MessageContentType.MARKDOWN -> MarkdownBody(
                    markdown = text,
                    baseUrl = baseUrl,
                    modifier = Modifier.fillMaxWidth()
                )

                else -> {
                    val linked = remember(text, scheme.primary, uriHandler) {
                        buildLinkedPlainText(text, scheme.primary) { url ->
                            runCatching { uriHandler.openUri(url) }
                        }
                    }
                    Text(
                        text = linked,
                        // 1.2em 行高对中文长文偏挤，正文单独放宽到 1.45em（仍随字号缩放）
                        style = MiuixTheme.textStyles.paragraph.copy(lineHeight = 1.45.em),
                        color = scheme.onSurface,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (truncated) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "消息过长，已截断显示 · 用右上角「更多 → 复制全文」取完整内容",
                    style = MiuixTheme.textStyles.footnote2,
                    color = scheme.onSurfaceVariantSummary
                )
            }
        }
    }
}

private fun buildLinkedPlainText(
    text: String,
    linkColor: Color,
    onOpenUrl: (String) -> Unit
): AnnotatedString {
    val matches = UrlMatcher.findAll(text)
    if (matches.isEmpty()) return AnnotatedString(text)
    val linkStyles = TextLinkStyles(
        style = SpanStyle(
            color = linkColor,
            textDecoration = TextDecoration.Underline
        )
    )
    return buildAnnotatedString {
        var cursor = 0
        for (match in matches) {
            if (match.range.first > cursor) {
                append(text.substring(cursor, match.range.first))
            }
            withLink(
                LinkAnnotation.Url(
                    url = match.url,
                    styles = linkStyles,
                    linkInteractionListener = { onOpenUrl(match.url) }
                )
            ) {
                append(match.text)
            }
            cursor = match.range.last + 1
        }
        if (cursor < text.length) {
            append(text.substring(cursor))
        }
    }
}

/**
 * 验证码行：等宽数字 + 灰底复制按钮。
 * 不再写「验证码」三个字——这条消息的标题/正文里本来就在说验证码，再标一遍是重复。
 */
@Composable
private fun VerificationCodeRow(code: String, onCopy: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = code,
            style = MiuixTheme.textStyles.title2.copy(fontFeatureSettings = "tnum"),
            color = MiuixTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        IconButton(
            onClick = onCopy,
            backgroundColor = MiuixTheme.colorScheme.secondaryContainerVariant,
            cornerRadius = 20.dp,
            minWidth = 40.dp,
            minHeight = 40.dp
        ) {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Copy, weight = SymbolWeights.Regular),
                contentDescription = "复制验证码",
                modifier = Modifier.size(18.dp),
                tint = MiuixTheme.colorScheme.onSurfaceSecondary
            )
        }
    }
}

/** 顶栏「更多」弹层：复制全文 / 删除消息 */
@Composable
private fun BoxScope.MorePopup(
    show: Boolean,
    anchor: GlassPopupAnchor,
    backdrop: LayerBackdrop?,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    GlassTransformPopup(
        show = show,
        onDismissRequest = onDismiss,
        anchor = anchor,
        backdrop = backdrop,
        anchorContent = {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.More, weight = SymbolWeights.Regular),
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurface
                )
            }
        },
        gap = 6.dp
    ) {
        GlassPopupItem(text = "复制全文", onClick = onCopy)
        GlassPopupItem(text = "删除消息", onClick = onDelete)
    }
}

private fun copyToClipboard(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)
        ?.setPrimaryClip(ClipData.newPlainText("消息", text))
}
