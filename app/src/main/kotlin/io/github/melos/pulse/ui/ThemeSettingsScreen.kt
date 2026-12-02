package io.github.melos.pulse.ui

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.melos.pulse.R
import io.github.melos.pulse.data.AppConfig
import io.github.melos.pulse.ui.components.GotifyTopBar
import io.github.melos.pulse.ui.components.TopBarIconButton
import io.github.melos.pulse.ui.components.gotifyBackdrop
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * 主题设置二级页（复刻 melox-music 的主题设置视觉与交互）：
 * 顶部浅色 / 深色预览卡片 + 跟随系统开关 + Android 12+ 动态取色开关。
 */
@Composable
fun ThemeSettingsScreen(
    config: AppConfig,
    backdrop: LayerBackdrop?,
    onBack: () -> Unit,
    onSave: (AppConfig) -> Unit
) {
    val scrollBehavior = MiuixScrollBehavior()
    val scrollState = rememberScrollState()
    val isScrolled by remember { derivedStateOf { scrollState.value > 0 } }
    val systemDark = isSystemInDarkTheme()
    val dynamicColorSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val configuration = LocalConfiguration.current
    val widthDp = configuration.screenWidthDp
    val heightDp = configuration.screenHeightDp
    // 遵循 miuix-guidelines page-shell 宽屏判定：width >= 840dp 或 width >= 600dp 且 height/width < 1.2
    val wide = widthDp >= 840 || (widthDp >= 600 && heightDp > 0 && heightDp.toFloat() / widthDp < 1.2f)

    Scaffold(
        topBar = {
            GotifyTopBar(
                title = stringResource(R.string.settings_theme_title),
                backdrop = backdrop,
                largeTitle = !wide,
                scrollBehavior = scrollBehavior,
                isScrolled = isScrolled,
                navigationIcon = {
                    TopBarIconButton(
                        onClick = onBack,
                        icon = MiuixIcons.Symbol.Back,
                        contentDescription = stringResource(R.string.navigate_back)
                    )
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .gotifyBackdrop(backdrop)
                .background(MiuixTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .consumeWindowInsets(innerPadding)
                    .scrollEndHaptic()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .verticalScroll(scrollState)
                    .padding(top = innerPadding.calculateTopPadding())
            ) {
                ThemeModeSelector(
                    themeMode = config.themeMode,
                    systemDark = systemDark,
                    wide = wide,
                    onThemeModeChange = { mode ->
                        if (mode != config.themeMode) {
                            onSave(config.copy(themeMode = mode))
                        }
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
                )

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                ) {
                    SwitchPreference(
                        title = stringResource(R.string.theme_mode_system),
                        checked = config.themeMode == AppConfig.THEME_SYSTEM,
                        onCheckedChange = { checked ->
                            val mode = themeModeFollowingSystem(checked, systemDark)
                            onSave(config.copy(themeMode = mode))
                        }
                    )
                }

                SmallTitle(text = stringResource(R.string.settings_theme_section_color))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                ) {
                    SwitchPreference(
                        title = stringResource(R.string.settings_dynamic_color_title),
                        summary = stringResource(
                            if (dynamicColorSupported) {
                                R.string.settings_dynamic_color_summary
                            } else {
                                R.string.settings_dynamic_color_unsupported
                            }
                        ),
                        checked = config.dynamicColorEnabled && dynamicColorSupported,
                        enabled = dynamicColorSupported,
                        onCheckedChange = { checked ->
                            onSave(config.copy(dynamicColorEnabled = checked))
                        }
                    )
                }

                Spacer(Modifier.height(innerPadding.calculateBottomPadding() + 16.dp))
            }
        }
    }
}

@Composable
private fun ThemeModeSelector(
    themeMode: String,
    systemDark: Boolean,
    wide: Boolean,
    onThemeModeChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val effectiveMode = effectiveThemeMode(themeMode, systemDark)
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (mode in listOf(AppConfig.THEME_LIGHT, AppConfig.THEME_DARK)) {
                ThemeModePreview(
                    dark = mode == AppConfig.THEME_DARK,
                    wide = wide,
                    isSelected = effectiveMode == mode,
                    onClick = { onThemeModeChange(mode) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun ThemeModePreview(
    dark: Boolean,
    wide: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.semantics(mergeDescendants = true) {
            role = Role.RadioButton
            selected = isSelected
        },
        cornerRadius = 26.dp,
        insideMargin = PaddingValues(vertical = 6.dp),
        colors = CardDefaults.defaultColors(color = Color.Transparent),
        onClick = onClick
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .squircleBorder(
                    width = 3.dp,
                    color = if (isSelected) MiuixTheme.colorScheme.primary else Color.Transparent,
                    cornerRadius = 26.dp
                )
                .padding(6.dp)
        ) {
            ThemeModeIllustration(dark = dark, wide = wide)
        }
        Text(
            text = stringResource(if (dark) R.string.theme_mode_dark else R.string.theme_mode_light),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            color = if (isSelected) {
                MiuixTheme.colorScheme.primary
            } else {
                MiuixTheme.colorScheme.onSurfaceSecondary
            },
            style = MiuixTheme.textStyles.body2,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun ThemeModeIllustration(
    dark: Boolean,
    wide: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(if (wide) 2f else 1f)
            .squircleClip(20.dp)
    ) {
        drawRect(
            brush = Brush.verticalGradient(listOf(Color(0xFF406EFF), Color(0xFF55B9FA)))
        )
        val illustrationWidth = size.width * if (wide) 0.7f else 1f
        val start = (size.width - illustrationWidth) / 2f
        val unitX = illustrationWidth / 680f
        val unitY = size.height / 680f
        val cornerUnit = minOf(unitX, unitY)
        val panelColor = if (dark) {
            Color.Black.copy(alpha = 0.2f)
        } else {
            Color.White.copy(alpha = 0.2f)
        }
        val lineColor = if (dark) {
            Color.White.copy(alpha = 0.35f)
        } else {
            Color(0xFF285ABC).copy(alpha = 0.6f)
        }
        for (top in listOf(148f, 356f)) {
            drawRoundRect(
                color = panelColor,
                topLeft = Offset(start + 48f * unitX, top * unitY),
                size = Size(584f * unitX, 176f * unitY),
                cornerRadius = CornerRadius(44f * cornerUnit)
            )
            for ((offset, width) in listOf(52f to 460f, 100f to 312f)) {
                drawRoundRect(
                    color = lineColor,
                    topLeft = Offset(start + 112f * unitX, (top + offset) * unitY),
                    size = Size(width * unitX, 24f * unitY),
                    cornerRadius = CornerRadius(12f * cornerUnit)
                )
            }
        }
    }
}
