package io.github.melos.pulse.ui

import io.github.melos.pulse.model.GotifyMessage
import io.github.melos.pulse.model.MessageContentType
import io.github.melos.pulse.ui.markdown.MarkdownText

/** 列表预览与系统通知横幅用的纯文本渲染（无法显示样式的两处） */
object MarkdownRenderer {
    fun plainPreview(text: String): String = MarkdownText.plain(text)
}

/** 列表行与通知横幅共用的正文摘要。纯文本消息原样返回。 */
val GotifyMessage.previewText: String
    get() = if (contentType == MessageContentType.MARKDOWN) {
        MarkdownRenderer.plainPreview(message)
    } else {
        message
    }
