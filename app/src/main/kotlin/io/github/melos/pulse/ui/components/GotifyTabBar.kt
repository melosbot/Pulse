package io.github.melos.pulse.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import io.github.melos.pulse.notify.FocusLog
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.AppSettings
import top.yukonga.miuix.kmp.icon.symbol.NotificationReminders
import top.yukonga.miuix.kmp.icon.symbol.OuterScreenApps
import top.yukonga.miuix.kmp.symbol.SymbolWeights
import top.yukonga.miuix.kmp.symbol.toImageVector

/** 首页的三个 tab；顺序就是 tab 栏的 selectedIndex */
enum class HomeTab(val label: String, val icon: ImageVector) {
    Notifications(
        "通知",
        MiuixIcons.Symbol.NotificationReminders.toImageVector(weight = SymbolWeights.Regular)
    ),
    Applications(
        "应用",
        MiuixIcons.Symbol.OuterScreenApps.toImageVector(weight = SymbolWeights.Regular)
    ),
    Settings(
        "设置",
        MiuixIcons.Symbol.AppSettings.toImageVector(weight = SymbolWeights.Regular)
    )
}

/**
 * 底部 tab 栏：API 33+ 用 Miuix 的 [GlassNavigationBar]（玻璃胶囊 + 图标 + 标签 + 滑动指示器），
 * 低版本回退普通的 [NavigationBar]（同样带标签），调用方不用关心差异。
 *
 * 玻璃栏**不铺满宽度**：胶囊按内容宽度居中，两侧留出边距，视觉上才是一颗悬浮的「岛」。
 * 两种写法都必须放在 `Scaffold` 的 bottomBar 槽位：栏自己处理底部导航栏/刘海内边距。
 */
@Composable
fun GotifyTabBar(
    selected: HomeTab,
    onSelect: (HomeTab) -> Unit,
    backdrop: LayerBackdrop?
) {
    remember(selected) {
        FocusLog.traceMark("ui", "tab 栏 selected=$selected 玻璃=$supportsGlass backdrop=${backdrop != null}")
    }
    if (supportsGlass) {
        val items = HomeTab.entries.map {
            GlassNavigationItem(icon = it.icon, label = it.label, contentDescription = it.label)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            GlassNavigationBar(
                // 组件内部强制 fillMaxWidth：用 widthIn 把上限压在「刚好放下三个 tab」的宽度，
                // 外面的 Box 负责居中，所以不会像以前那样几乎铺满屏幕
                modifier = Modifier.widthIn(max = (items.size * 76 + 20).dp),
                items = items,
                selectedIndex = selected.ordinal,
                onSelect = { index -> onSelect(HomeTab.entries[index]) },
                backdrop = backdrop
            )
        }
    } else {
        NavigationBar(modifier = Modifier.fillMaxWidth(), showDivider = false) {
            Row(horizontalArrangement = Arrangement.Center) {
                HomeTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = tab == selected,
                        onClick = { onSelect(tab) },
                        icon = tab.icon,
                        label = tab.label
                    )
                }
            }
        }
    }
}
