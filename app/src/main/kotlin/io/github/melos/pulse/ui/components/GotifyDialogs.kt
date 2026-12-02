package io.github.melos.pulse.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassBottomSheetDefaults
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.symbol.SymbolWeights
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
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
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default
) {
    if (supportsGlass) {
        GlassTextField(
            state = state,
            modifier = modifier.fillMaxWidth(),
            label = label,
            useLabelAsPlaceholder = true,
            enabled = enabled,
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions = keyboardOptions
        )
    } else {
        TextField(
            state = state,
            modifier = modifier.fillMaxWidth(),
            label = label,
            useLabelAsPlaceholder = true,
            enabled = enabled,
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions = keyboardOptions
        )
    }
}

/**
 * 底部弹层外壳：API 33+ 用 [GlassBottomSheet]，低版本回退普通 [OverlayBottomSheet]（ADR-011）。
 * 保持常驻组合，靠 [show] 驱动进出场动画；不要放进 [backdrop] 录制子树内部。
 */
@Composable
fun GotifyBottomSheet(
    show: Boolean,
    backdrop: LayerBackdrop?,
    title: String? = null,
    startAction: (@Composable () -> Unit)? = null,
    endAction: (@Composable () -> Unit)? = null,
    onDismissRequest: () -> Unit,
    onDismissFinished: (() -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit
) {
    if (supportsGlass) {
        GlassBottomSheet(
            show = show,
            backdrop = backdrop,
            title = title,
            startAction = startAction,
            endAction = endAction,
            onDismissRequest = onDismissRequest,
            onDismissFinished = onDismissFinished,
            content = content
        )
    } else {
        OverlayBottomSheet(
            show = show,
            title = title,
            startAction = startAction,
            endAction = endAction,
            onDismissRequest = onDismissRequest,
            onDismissFinished = onDismissFinished,
            content = { content(PaddingValues(0.dp)) }
        )
    }
}

/** 半高底部弹层顶栏左侧关闭按钮：使用普通 IconButton（不加玻璃底/阴影，与 Half BottomSheet 顶栏保持简洁） */
@Composable
fun GotifySheetCloseButton(
    contentDescription: String,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        minWidth = GlassBottomSheetDefaults.ButtonSize,
        minHeight = GlassBottomSheetDefaults.ButtonSize
    ) {
        Icon(
            painter = rememberSymbolPainter(MiuixIcons.Symbol.Close1, weight = SymbolWeights.Regular),
            contentDescription = contentDescription,
            tint = MiuixTheme.colorScheme.onSurface
        )
    }
}

/** 半高底部弹层顶栏右侧确认按钮：使用普通 IconButton，禁用时切为 disabledOnSurface */
@Composable
fun GotifySheetConfirmButton(
    contentDescription: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        minWidth = GlassBottomSheetDefaults.ButtonSize,
        minHeight = GlassBottomSheetDefaults.ButtonSize
    ) {
        Icon(
            painter = rememberSymbolPainter(MiuixIcons.Symbol.Ok, weight = SymbolWeights.Regular),
            contentDescription = contentDescription,
            tint = if (enabled) {
                MiuixTheme.colorScheme.onSurface
            } else {
                MiuixTheme.colorScheme.disabledOnSurface
            }
        )
    }
}

/** 半高玻璃弹层内的分组卡片：API 33+ 用 [GlassCard]，低版本用高对比度 [Card] */
@Composable
fun GotifySheetCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    if (supportsGlass) {
        GlassCard(modifier = modifier.fillMaxWidth(), content = content)
    } else {
        Card(
            modifier = modifier.fillMaxWidth(),
            colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.secondaryContainer),
            content = content
        )
    }
}

/** 半高玻璃弹层内的动作按钮：API 33+ 用 [GlassDialogButton]，低版本回退 [TextButton] */
@Composable
fun GotifySheetActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    role: GlassDialogButtonRole = GlassDialogButtonRole.Normal,
    enabled: Boolean = true
) {
    if (supportsGlass) {
        GlassDialogButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            role = role
        ) {
            Text(text = text, style = MiuixTheme.textStyles.button)
        }
    } else {
        TextButton(
            text = text,
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            colors = when (role) {
                GlassDialogButtonRole.Primary -> ButtonDefaults.textButtonColorsPrimary()
                GlassDialogButtonRole.Destructive -> ButtonDefaults.textButtonColors(
                    textColor = MiuixTheme.colorScheme.error
                )
                GlassDialogButtonRole.Normal -> ButtonDefaults.textButtonColors()
            }
        )
    }
}

/**
 * 卡片行内的玻璃风格图标按钮：刻意传 `backdrop = null`，不采样外层页面 backdrop，
 * 避免卡片处于 backdrop 录制子树内形成采样反馈环（ADR-011），同时保留玻璃圆形填充、描边、阴影与按压缩放。
 */
@Composable
fun GlassActionIconButton(
    icon: VariableSymbol,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 18.dp
) {
    val painter = rememberSymbolPainter(icon, weight = SymbolWeights.Regular)
    if (supportsGlass) {
        GlassIconButton(
            onClick = onClick,
            modifier = modifier,
            backdrop = null,
            size = size
        ) {
            Icon(
                painter = painter,
                contentDescription = contentDescription,
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                modifier = Modifier.size(iconSize)
            )
        }
    } else {
        IconButton(
            onClick = onClick,
            modifier = modifier,
            backgroundColor = MiuixTheme.colorScheme.secondaryContainerVariant,
            cornerRadius = size / 2,
            minWidth = size,
            minHeight = size
        ) {
            Icon(
                painter = painter,
                contentDescription = contentDescription,
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

/**
 * 弹层里的字符串版输入框（保留 PasswordVisualTransformation 的安全语义）：
 * API 33+ 走 [GlassTextField]，低版本走普通 [TextField]。
 */
@Suppress("DEPRECATION")
@Composable
fun GotifySheetTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    useLabelAsPlaceholder: Boolean = true,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    trailingIcon: (@Composable () -> Unit)? = null
) {
    if (supportsGlass) {
        GlassTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier.fillMaxWidth(),
            enabled = enabled,
            label = label,
            useLabelAsPlaceholder = useLabelAsPlaceholder,
            singleLine = true,
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            trailingIcon = trailingIcon
        )
    } else {
        TextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier.fillMaxWidth(),
            enabled = enabled,
            label = label,
            useLabelAsPlaceholder = useLabelAsPlaceholder,
            singleLine = true,
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            trailingIcon = trailingIcon
        )
    }
}

/**
 * 设置页下拉选择行：API 33+ 用 [GlassDropdownPreference]，低版本回退 [OverlayDropdownPreference]。
 * 宿主弹窗挂在 Scaffold 的 MiuixPopupHost（backdrop 之外），无采样环风险。
 */
@Composable
fun GotifyDropdownPreference(
    title: String,
    items: List<String>,
    selectedIndex: Int,
    backdrop: LayerBackdrop?,
    onSelectedIndexChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true
) {
    if (supportsGlass) {
        GlassDropdownPreference(
            title = title,
            summary = summary,
            items = items,
            selectedIndex = selectedIndex,
            onSelectedIndexChange = onSelectedIndexChange,
            backdrop = backdrop,
            modifier = modifier,
            enabled = enabled
        )
    } else {
        OverlayDropdownPreference(
            title = title,
            summary = summary,
            items = items,
            selectedIndex = selectedIndex,
            onSelectedIndexChange = onSelectedIndexChange,
            modifier = modifier,
            enabled = enabled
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
