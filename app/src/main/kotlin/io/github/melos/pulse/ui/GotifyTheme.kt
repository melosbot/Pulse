package io.github.melos.pulse.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import io.github.melos.pulse.data.AppConfig
import io.github.melos.pulse.notify.FocusLog
import io.github.melos.pulse.model.PriorityTier
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/**
 * 扩展语义色：连接状态与四档优先级。
 *
 * Miuix 的主题只有 primary/secondary/tertiary/error 一族，没有 success / warning，
 * 也不该用 error 冒充「已连接」。所以这里保留一层应用语义色，只承载 Miuix 表达不了的含义；
 * 页面底色、卡片、文字、分割线等一律取自 [MiuixTheme.colorScheme]，不在这里重复定义。
 */
@Immutable
data class GotifyColors(
    val statusConnected: Color,
    val statusConnectedContainer: Color,
    val statusReconnecting: Color,
    val statusReconnectingContainer: Color,
    val statusOnReconnectingContainer: Color,
    val priorityCritical: Color,
    val priorityCriticalContainer: Color,
    val priorityCriticalText: Color,
    val priorityHigh: Color,
    val priorityHighContainer: Color,
    val priorityHighText: Color,
    val priorityNormal: Color,
    val priorityNormalContainer: Color,
    val priorityNormalText: Color,
    val priorityLow: Color,
    val priorityLowContainer: Color,
    val priorityLowText: Color
)

private val LightGotifyColors = GotifyColors(
    statusConnected = Color(0xFF15803D),
    statusConnectedContainer = Color(0xFFE7F6EC),
    statusReconnecting = Color(0xFFB45309),
    statusReconnectingContainer = Color(0xFFFEF3C7),
    statusOnReconnectingContainer = Color(0xFF78350F),
    priorityCritical = Color(0xFFC62828),
    priorityCriticalContainer = Color(0xFFFDECEC),
    priorityCriticalText = Color(0xFF991B1B),
    priorityHigh = Color(0xFFD96B00),
    priorityHighContainer = Color(0xFFFFF3E0),
    priorityHighText = Color(0xFF9A4A00),
    priorityNormal = Color(0xFF1D63B8),
    priorityNormalContainer = Color(0xFFE8F1FC),
    priorityNormalText = Color(0xFF1D569E),
    priorityLow = Color(0xFF75808E),
    priorityLowContainer = Color(0xFFF1F3F6),
    priorityLowText = Color(0xFF4B5563)
)

private val DarkGotifyColors = GotifyColors(
    statusConnected = Color(0xFF4ADE80),
    statusConnectedContainer = Color(0xFF132E1E),
    statusReconnecting = Color(0xFFFBBF24),
    statusReconnectingContainer = Color(0xFF33240C),
    statusOnReconnectingContainer = Color(0xFFFDE68A),
    priorityCritical = Color(0xFFF87171),
    priorityCriticalContainer = Color(0xFF3B181A),
    priorityCriticalText = Color(0xFFFCA5A5),
    priorityHigh = Color(0xFFFB923C),
    priorityHighContainer = Color(0xFF38220D),
    priorityHighText = Color(0xFFFDBA74),
    priorityNormal = Color(0xFF60A5FA),
    priorityNormalContainer = Color(0xFF16273E),
    priorityNormalText = Color(0xFF93C5FD),
    priorityLow = Color(0xFF9CA3AF),
    priorityLowContainer = Color(0xFF252A32),
    priorityLowText = Color(0xFFD1D5DB)
)

val LocalGotifyColors = staticCompositionLocalOf { LightGotifyColors }

object GotifyThemeTokens {
    val colors: GotifyColors
        @Composable get() = LocalGotifyColors.current
}

/**
 * 全应用唯一的主题入口：MiuixTheme + 应用语义色。
 *
 * 配色、字阶、圆角全部交给 Miuix，不再自己维护 Typography 与 Material ColorScheme。
 * 默认跟随系统（ColorSchemeMode.System，ADR-001），用户可在设置里强制浅色/深色与开启 Android 12+ 动态取色。
 */
@Composable
fun GotifyTheme(
    mode: String = AppConfig.THEME_SYSTEM,
    dynamicColorEnabled: Boolean = false,
    content: @Composable () -> Unit
) {
    val schemeMode = resolveColorSchemeMode(
        mode = mode,
        dynamicColorEnabled = dynamicColorEnabled,
        dynamicColorSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    )
    // 深浅判断要跟着「实际生效的」模式走，否则强制浅色时状态栏图标仍是白的
    val darkTheme = effectiveThemeMode(mode, isSystemInDarkTheme()) == AppConfig.THEME_DARK
    val controller = remember(schemeMode) { ThemeController(schemeMode) }

    // Miuix 只处理裁切区域，不管系统栏图标明暗；这里跟随实际主题切换，
    // 否则浅色模式下白色状态栏图标会看不见
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(
        LocalGotifyColors provides if (darkTheme) DarkGotifyColors else LightGotifyColors
    ) {
        MiuixTheme(controller = controller, content = content)
    }
}

internal fun resolveColorSchemeMode(
    mode: String,
    dynamicColorEnabled: Boolean,
    dynamicColorSupported: Boolean
): ColorSchemeMode {
    val monet = dynamicColorEnabled && dynamicColorSupported
    return when (mode) {
        AppConfig.THEME_LIGHT -> if (monet) ColorSchemeMode.MonetLight else ColorSchemeMode.Light
        AppConfig.THEME_DARK -> if (monet) ColorSchemeMode.MonetDark else ColorSchemeMode.Dark
        else -> if (monet) ColorSchemeMode.MonetSystem else ColorSchemeMode.System
    }
}

internal fun effectiveThemeMode(mode: String, systemDark: Boolean): String =
    if (mode == AppConfig.THEME_SYSTEM) {
        if (systemDark) AppConfig.THEME_DARK else AppConfig.THEME_LIGHT
    } else {
        mode
    }

internal fun themeModeFollowingSystem(followSystem: Boolean, systemDark: Boolean): String =
    if (followSystem) AppConfig.THEME_SYSTEM else effectiveThemeMode(AppConfig.THEME_SYSTEM, systemDark)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** 随深浅色主题适配的优先级指示色 */
fun PriorityTier.accentColor(colors: GotifyColors): Color = when (this) {
    PriorityTier.CRITICAL -> colors.priorityCritical
    PriorityTier.HIGH -> colors.priorityHigh
    PriorityTier.NORMAL -> colors.priorityNormal
    PriorityTier.LOW -> colors.priorityLow
}

/** 优先级徽章底色 */
fun PriorityTier.containerColor(colors: GotifyColors): Color = when (this) {
    PriorityTier.CRITICAL -> colors.priorityCriticalContainer
    PriorityTier.HIGH -> colors.priorityHighContainer
    PriorityTier.NORMAL -> colors.priorityNormalContainer
    PriorityTier.LOW -> colors.priorityLowContainer
}

/** 优先级徽章前景色 */
fun PriorityTier.textColor(colors: GotifyColors): Color = when (this) {
    PriorityTier.CRITICAL -> colors.priorityCriticalText
    PriorityTier.HIGH -> colors.priorityHighText
    PriorityTier.NORMAL -> colors.priorityNormalText
    PriorityTier.LOW -> colors.priorityLowText
}
