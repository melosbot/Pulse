package io.github.melos.pulse.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.FloatingToolbar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 对话框外壳：API 33+ 且有 backdrop 时用玻璃对话框（HyperOS 启动器那种 DialogMotion），
 * 否则退回普通 [OverlayDialog]。
 *
 * 注意调用方必须把它放在有 `MiuixPopupHost` 的 Scaffold 里（两种实现都走 popup host），
 * 并且保持 `show` 与内容分离——退出动画要靠 show 翻 false 播放，不能直接 if(show) 拆掉。
 */
@Composable
fun GotifyDialog(
    show: Boolean,
    backdrop: LayerBackdrop?,
    title: String,
    onDismissRequest: () -> Unit,
    summary: String? = null,
    onDismissFinished: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    if (supportsGlass) {
        GlassDialog(
            onDismissRequest = onDismissRequest,
            show = show,
            backdrop = backdrop,
            title = title,
            summary = summary,
            onDismissFinished = onDismissFinished,
            content = content
        )
    } else {
        OverlayDialog(
            show = show,
            title = title,
            summary = summary,
            onDismissRequest = onDismissRequest,
            onDismissFinished = onDismissFinished,
            content = content
        )
    }
}

/** 对话框底部动作行：取消在左、确认在右，两个按钮等宽 */
@Composable
fun GotifyDialogActions(
    cancelText: String,
    confirmText: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    destructive: Boolean = false,
    confirmEnabled: Boolean = true
) {
    // guideline：普通对话框两个动作间隔 20.dp；玻璃对话框按 GlassDialogDemo 用 12.dp
    val gap = if (supportsGlass) 12.dp else 20.dp
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(gap)
    ) {
        DialogAction(text = cancelText, onClick = onCancel, role = GlassDialogButtonRole.Normal)
        DialogAction(
            text = confirmText,
            onClick = onConfirm,
            role = if (destructive) GlassDialogButtonRole.Destructive else GlassDialogButtonRole.Primary,
            enabled = confirmEnabled
        )
    }
}

@Composable
private fun RowScope.DialogAction(
    text: String,
    onClick: () -> Unit,
    role: GlassDialogButtonRole,
    enabled: Boolean = true
) {
    if (supportsGlass) {
        GlassDialogButton(
            onClick = onClick,
            modifier = Modifier.weight(1f),
            enabled = enabled,
            role = role
        ) {
            Text(text = text, style = MiuixTheme.textStyles.button)
        }
    } else {
        TextButton(
            text = text,
            onClick = onClick,
            modifier = Modifier.weight(1f),
            enabled = enabled,
            colors = when (role) {
                GlassDialogButtonRole.Primary -> top.yukonga.miuix.kmp.basic.ButtonDefaults.textButtonColorsPrimary()
                GlassDialogButtonRole.Destructive ->
                    top.yukonga.miuix.kmp.basic.ButtonDefaults.textButtonColors(
                        textColor = MiuixTheme.colorScheme.error
                    )
                GlassDialogButtonRole.Normal -> top.yukonga.miuix.kmp.basic.ButtonDefaults.textButtonColors()
            }
        )
    }
}


/**
 * 玻璃对话框里的输入框：按替换表用 Miuix 的 [GlassTextField]（state 版），
 * 低版本退回普通 [TextField] 的 state 重载——两者的参数集合一致，调用方不用分叉。
 */
@Composable
fun GotifyDialogTextField(
    state: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    if (supportsGlass) {
        GlassTextField(
            state = state,
            modifier = modifier.fillMaxWidth(),
            label = label,
            useLabelAsPlaceholder = true,
            enabled = enabled,
            lineLimits = TextFieldLineLimits.SingleLine
        )
    } else {
        TextField(
            state = state,
            modifier = modifier.fillMaxWidth(),
            label = label,
            useLabelAsPlaceholder = true,
            enabled = enabled,
            lineLimits = TextFieldLineLimits.SingleLine
        )
    }
}

/**
 * Miuix 的对话框是画在 Scaffold 的 popup host 里的，不是真正的平台 Dialog，
 * 所以返回键默认不会关它——会直接漏到导航层（表现为“按返回就退出桌面”）。
 * 该弹窗打开时把返回键接到 onDismiss 上。
 */
@Composable
fun DialogBackHandler(show: Boolean, onDismiss: () -> Unit) {
    BackHandler(enabled = show && LocalIsTopRoute.current, onBack = onDismiss)
}
