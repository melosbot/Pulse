package io.github.melos.pulse.ui.components

import android.os.Build
import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.SymbolWeights
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.glass.glassPanel
import io.github.melos.pulse.notify.FocusLog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 顶栏是直角条状栏，玻璃面板用直角轮廓 */
private val TopBarShape = GlassShape(CornerSize(0.dp), CornerSize(0.dp), CornerSize(0.dp), CornerSize(0.dp))

/** 玻璃材质依赖运行时 shader（API 33+），低版本整条链路降级为普通顶栏 */
internal val supportsGlass: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/**
 * 记录一份可被顶栏采样的背景层。返回 null 表示当前系统不支持玻璃，调用方按普通顶栏处理。
 * backgroundColor 让这一层先铺一层不透明底色，玻璃采样时不会透出后面的空白。
 */
@Composable
fun rememberGotifyBackdrop(): LayerBackdrop? =
    if (supportsGlass) {
        rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
    } else {
        null
    }

/** 只有 backdrop 非空（API 33+）时才记录，低版本不触碰 miuix-blur 的运行时 */
fun Modifier.gotifyBackdrop(backdrop: LayerBackdrop?): Modifier =
    if (backdrop != null) this.layerBackdrop(backdrop) else this

/**
 * 统一顶栏：API 33+ 用 Miuix 的 GlassTopAppBar（内容滚到下方时顶部模糊），
 * 低版本回退普通 TopAppBar / SmallTopAppBar，调用方不用关心差异。
 */
@Composable
fun GotifyTopBar(
    title: String,
    backdrop: LayerBackdrop?,
    largeTitle: Boolean,
    subtitle: String = "",
    scrollBehavior: ScrollBehavior? = null,
    isScrolled: Boolean = false,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    /** 顶栏下沿的附属内容（通知页的搜索框就放这里，跟着顶栏一起模糊） */
    bottomContent: @Composable () -> Unit = {},
    /** 双击标题区域（不含按钮）时回调，用来「回到顶部」 */
    onDoubleTap: (() -> Unit)? = null
) {
    // 按钮自己的孩子会消费点击，这里只接住标题/空白区域的双击
    val doubleTap = if (onDoubleTap == null) {
        Modifier
    } else {
        Modifier.pointerInput(onDoubleTap) {
            detectTapGestures(onDoubleTap = { onDoubleTap() })
        }
    }
    Box(doubleTap) {
    remember(title, largeTitle) {
        FocusLog.traceMark(
            "ui",
            "顶栏 $title 玻璃=${supportsGlass && backdrop != null} 大标题=$largeTitle 滚动行为=${scrollBehavior != null}"
        )
    }
    if (supportsGlass && backdrop != null) {
        Box {
            // 指南里的「标准模糊栏」：一块常驻的背景兄弟层，自己采样页面内容做磨砂，
            // 不包前景控件、也不进入被录制的子树。
            // 光靠 GlassTopAppBar 自带的带子不够——它的透明度 = 大标题收起比例，
            // 列表在顶部时就是 0，等于整条栏完全透明（换排序、回到顶部后看不到磨砂就是这个原因）。
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .glassPanel(
                        backdrop = backdrop,
                        shape = TopBarShape,
                        alpha = 1f,
                        stroke = null,
                        shadow = null,
                        // 条状栏不做折射，只取模糊与底色
                        shading = false,
                        // 没有运行时 shader 时退回指南给的数值：surface 0.8 半透明底
                        fallback = Modifier.background(
                            MiuixTheme.colorScheme.surface.copy(alpha = 0.8f)
                        )
                    )
            )
            GlassTopAppBar(
                title = title,
                isContentScrolled = isScrolled,
                expandable = largeTitle,
                // rc02 默认 false：顶栏只画一层渐变底色，不会真的模糊下面的内容
                progressiveBlur = true,
                backdrop = backdrop,
                subtitle = subtitle,
                scrollBehavior = scrollBehavior,
                navigationIcon = navigationIcon ?: {},
                actions = actions,
                bottomContent = bottomContent
            )
        }
    } else if (largeTitle) {
        TopAppBar(
            title = title,
            subtitle = subtitle,
            scrollBehavior = scrollBehavior,
            navigationIcon = navigationIcon ?: {},
            actions = actions,
            bottomContent = bottomContent
        )
    } else {
        SmallTopAppBar(
            title = title,
            navigationIcon = navigationIcon ?: {},
            actions = actions,
            bottomContent = bottomContent
        )
    }
    }
}

/** 顶栏按钮：玻璃顶栏里用 GlassIconButton 继承玻璃材质，普通顶栏里用 IconButton */
@Composable
fun TopBarIconButton(
    onClick: () -> Unit,
    icon: VariableSymbol,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    val painter = rememberSymbolPainter(icon, weight = SymbolWeights.Regular)
    if (supportsGlass) {
        GlassIconButton(onClick = onClick, modifier = modifier) {
            Icon(painter = painter, contentDescription = contentDescription)
        }
    } else {
        IconButton(onClick = onClick, modifier = modifier) {
            Icon(painter = painter, contentDescription = contentDescription)
        }
    }
}
