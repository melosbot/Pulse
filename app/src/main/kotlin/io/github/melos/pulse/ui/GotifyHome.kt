package io.github.melos.pulse.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.melos.pulse.data.AppConfig
import io.github.melos.pulse.data.UiState
import io.github.melos.pulse.model.GotifyApplication
import io.github.melos.pulse.model.ServerInfo
import io.github.melos.pulse.model.GotifyMessage
import io.github.melos.pulse.notify.FocusLog
import io.github.melos.pulse.ui.components.GotifyTabBar
import io.github.melos.pulse.ui.components.HomeTab
import io.github.melos.pulse.ui.components.LocalIsTopRoute
import io.github.melos.pulse.ui.components.rememberGotifyBackdrop
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.Scaffold

/**
 * 首页外壳：底部玻璃 tab 栏 + 一个 HorizontalPager。
 *
 * 三个 tab 是并列目的地，切换必须是整页左右滑动（Miuix 的 shell 约定：一个选择协调器 + 一个
 * pager，tab 点击改 pager 的页，不进返回栈）。顶栏仍由各页自己的 Scaffold 提供，
 * 这样通知页的多选态、应用页的 FAB、设置页的底部动作都不会互相干扰。
 *
 * backdrop 在外壳创建、背后只包一层内容 Box：玻璃顶栏与玻璃 tab 栏都采样同一层，
 * 且都必须画在这层**外面**（玻璃不能出现在自己的录制子树里，否则真机会崩）。
 */
@Composable
fun GotifyHome(
    state: UiState,
    onSelect: (GotifyMessage) -> Unit,
    onMarkAllRead: () -> Unit,
    onDelete: (GotifyMessage) -> Unit,
    onDeleteMany: (Set<Long>) -> Unit,
    onMessage: (String) -> Unit,
    onRefresh: suspend () -> Unit,
    onMessageQuery: suspend (String) -> Unit,
    onMessageFilter: suspend (Set<Long>) -> Unit,
    onLoadMoreMessages: suspend () -> Unit,
    onSave: (AppConfig) -> Unit,
    onTestConnection: suspend (String, String) -> Result<String>,
    onExport: () -> Unit,
    onClearAllMessages: suspend () -> Result<Int>,
    onLoadServerInfo: suspend () -> Result<ServerInfo>,
    onSendTest: suspend (Long) -> Result<Long>,
    onClearApplicationMessages: suspend (Long) -> Result<Int>,
    onCreateApplication: suspend (String, String, Int) -> Result<GotifyApplication>,
    onUpdateApplication: suspend (Long, String, String, Int) -> Result<Unit>,
    onReorderApplications: suspend (List<Long>) -> Result<Unit>,
    onUploadApplicationImage: suspend (Long, android.net.Uri) -> Result<Unit>
) {
    var tab by rememberSaveable { mutableStateOf(HomeTab.Notifications) }
    // 双击底部 tab / 顶栏标题 → 当前页回到顶部（用一个自增信号，页面自己持有滚动状态）
    var scrollTopSignal by remember { mutableIntStateOf(0) }
    var lastTabTap by remember { mutableStateOf<HomeTab?>(null) }
    var lastTabTapAt by remember { mutableLongStateOf(0L) }
    val pagerState = rememberPagerState(initialPage = tab.ordinal) { HomeTab.entries.size }
    val scope = rememberCoroutineScope()
    remember(tab) { FocusLog.traceMark("ui", "GotifyHome tab=$tab page=${pagerState.currentPage}") }

    // guideline 的 intent lock：点 tab 时先同步高亮，动画结束或用户滑动接管后再以 currentPage 为准
    var isNavigating by remember { mutableStateOf(false) }
    val select: (HomeTab) -> Unit = { target ->
        if (target != tab || isNavigating) {
            tab = target
            isNavigating = true
            scope.launch {
                try {
                    pagerState.animateScrollToPage(target.ordinal)
                } finally {
                    isNavigating = false
                    tab = HomeTab.entries[pagerState.settledPage]
                }
            }
        }
    }
    LaunchedEffect(pagerState.currentPage) {
        if (!isNavigating) tab = HomeTab.entries[pagerState.currentPage]
    }
    // 返回键：先回到第一个 tab，再交给导航（详情路由的返回由 NavDisplay 自己处理）
    BackHandler(enabled = LocalIsTopRoute.current && tab != HomeTab.Notifications) {
        select(HomeTab.Notifications)
    }


    // 每页一份 backdrop（LayerBackdrop 底层只有一层 GraphicsLayer，滑动时两页同时在场上）。
    // 外壳持有它们，是为了让 tab 栏能采样「当前页」的录制层——栏后面的内容是真的被模糊，
    // 而不是退回半透明填充
    val pageBackdrops = listOf(
        rememberGotifyBackdrop(),
        rememberGotifyBackdrop(),
        rememberGotifyBackdrop()
    )

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            GotifyTabBar(
                selected = tab,
                onSelect = { target ->
                    val now = System.currentTimeMillis()
                    if (target == tab && lastTabTap == target && now - lastTabTapAt < 350L) {
                        // 双击当前 tab：不切页，只回顶
                        scrollTopSignal++
                        lastTabTap = null
                    } else {
                        if (target != tab) select(target)
                        lastTabTap = target
                        lastTabTapAt = now
                    }
                },
                backdrop = pageBackdrops.getOrNull(pagerState.currentPage)
            )
        },
        // 顶栏与状态栏内边距交给每个页自己的 Scaffold，这里只负责让出底部 tab 栏
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MiuixTheme.colorScheme.surface)
        ) {
            // 页面内容铺满整屏（含 tab 栏后面），玻璃胶囊才有东西可采样；
            // 底部的安全距离通过 bottomInset 交给各页自己加在滚动内容末尾
            val bottomInset = innerPadding.calculateBottomPadding()
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxSize()
                    .consumeWindowInsets(innerPadding),
                // 页与页之间没有循环滚动，横向回弹交给页面纵向列表自己处理
                overscrollEffect = null,
                // 相邻页保活：滑动更顺，切回来时滚动位置/草稿还在（每页各有 backdrop，互不覆盖）
                beyondViewportPageCount = 1
            ) { page ->
                val pageBackdrop = pageBackdrops[page]
                when (HomeTab.entries[page]) {
                    HomeTab.Notifications -> NotificationsScreen(
                        state = state,
                        backdrop = pageBackdrop,
                        scrollToTopSignal = scrollTopSignal,
                        onRequestScrollTop = { scrollTopSignal++ },
                        bottomInset = bottomInset,
                        onSelect = onSelect,
                        onOpenSettings = { select(HomeTab.Settings) },
                        onMarkAllRead = onMarkAllRead,
                        onDelete = onDelete,
                        onDeleteMany = onDeleteMany,
                        onRefresh = onRefresh,
                        onQueryChange = onMessageQuery,
                        onFilterChange = onMessageFilter,
                        onLoadMore = onLoadMoreMessages
                    )

                    HomeTab.Applications -> ApplicationsScreen(
                        state = state,
                        backdrop = pageBackdrop,
                        scrollToTopSignal = scrollTopSignal,
                        onRequestScrollTop = { scrollTopSignal++ },
                        bottomInset = bottomInset,
                        onMessage = onMessage,
                        onRefresh = onRefresh,
                        onCreate = onCreateApplication,
                        onUpdate = onUpdateApplication,
                        onReorder = onReorderApplications,
                        onUploadImage = onUploadApplicationImage,
                        onClearMessages = onClearApplicationMessages,
                    )

                    HomeTab.Settings -> SettingsScreen(
                        state = state,
                        backdrop = pageBackdrop,
                        scrollToTopSignal = scrollTopSignal,
                        onRequestScrollTop = { scrollTopSignal++ },
                        bottomInset = bottomInset,
                        onSave = onSave,
                        onExport = onExport,
                        onClearAllMessages = onClearAllMessages,
                        onLoadServerInfo = onLoadServerInfo,
                        onSendTest = onSendTest,
                        onTestConnection = onTestConnection,
                        onMessage = onMessage
                    )
                }
            }
        }
    }
}
