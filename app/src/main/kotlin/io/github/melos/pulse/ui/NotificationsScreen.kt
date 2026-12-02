package io.github.melos.pulse.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import io.github.melos.pulse.data.AppConfig
import io.github.melos.pulse.data.ConnectionState
import io.github.melos.pulse.data.UiState
import io.github.melos.pulse.model.GotifyMessage
import io.github.melos.pulse.model.PriorityTier
import io.github.melos.pulse.notify.FocusLog
import io.github.melos.pulse.ui.components.DialogBackHandler
import io.github.melos.pulse.ui.components.GotifyDialog
import io.github.melos.pulse.ui.components.GotifyDialogActions
import androidx.compose.foundation.layout.BoxScope
import top.yukonga.miuix.kmp.glass.GlassPopupAnchor
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.GlassTransformPopup
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import io.github.melos.pulse.ui.components.supportsGlass
import io.github.melos.pulse.ui.components.GotifyTopBar
import io.github.melos.pulse.ui.components.LocalIsTopRoute
import io.github.melos.pulse.ui.components.gotifyBackdrop
import io.github.melos.pulse.ui.components.TopBarIconButton
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Badge
import top.yukonga.miuix.kmp.basic.BadgedBox
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Filter
import top.yukonga.miuix.kmp.icon.symbol.MarkAllAsRead
import top.yukonga.miuix.kmp.icon.symbol.Messages
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.SelectAll
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.icon.symbol.Store
import top.yukonga.miuix.kmp.symbol.SymbolWeights
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * 通知页：可收起的大标题 + 搜索框 + 每行一张卡的消息列表。
 *
 * 页面不再显示连接状态（副标题、断线提示卡都去掉了）——状态只在设置页的
 * 「当前状态」里看，列表页专心做阅读。断线时列表为空仍由空状态给出去向。
 *
 * 右上角扫帚 = 全部标为已读；长按任意消息进入多选，多选时可以全选、批量已读、批量删除。
 */
@Composable
fun NotificationsScreen(
    state: UiState,
    backdrop: LayerBackdrop?,
    bottomInset: Dp = 0.dp,
    onSelect: (GotifyMessage) -> Unit,
    onOpenSettings: () -> Unit,
    onMarkAllRead: () -> Unit,
    onDelete: (GotifyMessage) -> Unit,
    onDeleteMany: (Set<Long>) -> Unit,
    onRefresh: suspend () -> Unit,
    onQueryChange: suspend (String) -> Unit = {},
    onFilterChange: suspend (Set<Long>) -> Unit = {},
    onLoadMore: suspend () -> Unit = {},
    /** 双击 tab/顶栏时由外壳递增；本页据此回到顶部 */
    scrollToTopSignal: Int = 0,
    onRequestScrollTop: () -> Unit = {},
) {
    remember {
        FocusLog.traceMark(
            "ui",
            "NotificationsScreen messages=${state.messages.size} 连接=${state.connection::class.simpleName} " +
                "应用=${state.apps.size} 玻璃backdrop=${backdrop != null}"
        )
    }
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()
    // 双击底部 tab / 顶栏标题 → 回到顶部
    LaunchedEffect(scrollToTopSignal) {
        if (scrollToTopSignal > 0) listState.animateScrollToItem(0)
    }
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    // 下拉刷新：指示器要等真正拉完再收，所以这里自己包一层，而不是让回调立即返回
    val requestRefresh: () -> Unit = {
        if (!refreshing) {
            refreshing = true
            scope.launch {
                try {
                    onRefresh()
                } finally {
                    refreshing = false
                }
            }
        }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    // 多选是显式进入的（顶栏有多选按钮），不是「选中了才叫多选」：
    // 全选后再全部取消时仍应停在多选态，所以单独一个开关
    var selectionMode by remember { mutableStateOf(false) }
    // 来源筛选：可多选，空集 = 全部
    var filterIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    // 筛选是从按钮本体展开的玻璃菜单，不是底部对话框
    var showFilter by remember { mutableStateOf(false) }
    val filterAnchor = rememberGlassPopupAnchor()
    // guideline：弹窗只维护「一个当前身份 + 可见性」，不要把每个弹窗拆成独立布尔
    var activeDialog by remember { mutableStateOf<NotifDialog?>(null) }
    var dialogVisible by remember { mutableStateOf(false) }
    val openDialog: (NotifDialog) -> Unit = { activeDialog = it; dialogVisible = true }
    val closeDialog: () -> Unit = { dialogVisible = false }
    // 返回键先退多选，再退筛选，最后才交给导航
    BackHandler(enabled = LocalIsTopRoute.current && selectionMode) {
        selectionMode = false
        selectedIds = emptySet()
    }
    // 返回键消费顺序：弹窗 → 多选 → 搜索 → 切 tab → 退出（后注册的优先）
    BackHandler(enabled = LocalIsTopRoute.current && dialogVisible.not() && !selectionMode && query.isNotBlank()) {
        query = ""
    }
    DialogBackHandler(show = dialogVisible, onDismiss = closeDialog)
    BackHandler(enabled = LocalIsTopRoute.current && showFilter) { showFilter = false }
    // 进多选时收起筛选弹层，避免两个态叠在一起
    LaunchedEffect(selectionMode) { if (selectionMode) showFilter = false }
    // 搜索/筛选都交给库（SQL 查全量缓存），界面只拿当前窗口；输入做个防抖
    val messages = state.messages
    LaunchedEffect(query, filterIds) {
        if (query.isNotBlank() || filterIds.isNotEmpty()) delay(180)
        onQueryChange(query)
        onFilterChange(filterIds)
    }
    // 滚到接近底部就再取一页（库里取，取不到再往服务器补拉）
    val shouldLoadMore by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf false
            last >= info.totalItemsCount - 4
        }
    }
    LaunchedEffect(shouldLoadMore, state.hasMore, state.loadingMore) {
        if (shouldLoadMore && state.hasMore && !state.loadingMore) onLoadMore()
    }
    // LazyColumn 用 key 锚定原首项：新消息插到顶部时内容会被顶到顶栏下面。
    // heightOffset == 0 说明顶栏仍是展开的（用户本来就在顶部），这时跟到新的顶部；
    // 用户翻旧消息时顶栏已收起，保持阅读位置不动。
    LaunchedEffect(state.messages.firstOrNull()?.id, selectionMode) {
        if (query.isBlank() && scrollBehavior.state.heightOffset == 0f) {
            listState.scrollToItem(0)
        }
    }
    val colorScheme = MiuixTheme.colorScheme


    // 外层只做叠放：玻璃筛选 popup 要压在整张 Scaffold（含顶栏）之上
    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        topBar = {
            GotifyTopBar(
                title = if (selectionMode) "已选 ${selectedIds.size} 条" else "通知",
                largeTitle = !selectionMode,
                backdrop = backdrop,
                scrollBehavior = scrollBehavior,
                isScrolled = listState.canScrollBackward || query.isNotBlank(),
                onDoubleTap = onRequestScrollTop,
                navigationIcon = if (selectionMode) {
                    {
                        TopBarIconButton(
                            onClick = {
                                selectionMode = false
                                selectedIds = emptySet()
                            },
                            icon = MiuixIcons.Symbol.Close1,
                            contentDescription = "退出多选"
                        )
                    }
                } else {
                    null
                },
                actions = {
                    if (selectionMode) {
                        TopBarIconButton(
                            onClick = {
                                selectedIds = if (selectedIds.size == messages.size) {
                                    emptySet()
                                } else {
                                    messages.map { it.id }.toSet()
                                }
                            },
                            icon = MiuixIcons.Symbol.SelectAll,
                            contentDescription = "全选"
                        )
                        Spacer(Modifier.width(8.dp))
                        TopBarIconButton(
                            onClick = { openDialog(NotifDialog.DeleteMany(selectedIds.size)) },
                            icon = MiuixIcons.Symbol.Delete,
                            contentDescription = "删除"
                        )
                    } else {
                        if (state.hasUnread) {
                            TopBarIconButton(
                                onClick = onMarkAllRead,
                                icon = MiuixIcons.Symbol.MarkAllAsRead,
                                contentDescription = "全部标为已读"
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        BadgedBox(
                            badge = {
                                if (filterIds.isNotEmpty() && !showFilter) {
                                    Badge()
                                }
                            }
                        ) {
                            TopBarIconButton(
                                onClick = { showFilter = !showFilter },
                                icon = MiuixIcons.Symbol.Filter,
                                contentDescription = "筛选来源",
                                modifier = Modifier.glassPopupAnchor(filterAnchor, cornerRadius = 20.dp)
                            )
                        }
                    }
                }
            )
        },
    ) { innerPadding ->
        // 只录制这一层内容；玻璃 popup 在它外面，既不会采样自己，也压在顶栏之上
        Box(
            modifier = Modifier
                .fillMaxSize()
                .gotifyBackdrop(backdrop)
                .background(colorScheme.surface)
        ) {
            PullToRefresh(
                isRefreshing = refreshing,
                onRefresh = requestRefresh,
                contentPadding = innerPadding,
                topAppBarScrollBehavior = scrollBehavior,
                refreshTexts = listOf("下拉刷新", "松开刷新", "正在刷新…", "刷新完成"),
                refreshTextStyle = MiuixTheme.textStyles.footnote1.copy(
                    color = colorScheme.onSurfaceVariantSummary
                )
            ) {
                AnimatedContent(
                    targetState = when {
                        state.messages.isEmpty() -> "empty"
                        messages.isEmpty() -> "noresult"
                        else -> "list"
                    },
                    transitionSpec = {
                        fadeIn(animationSpec = tween(180)) togetherWith fadeOut(animationSpec = tween(120))
                    },
                    label = "notificationsBody"
                ) { branch ->
                when (branch) {
                    "empty" -> EmptyState(
                        state = state,
                        onOpenSettings = onOpenSettings,
                        onRefresh = requestRefresh,
                        contentPadding = innerPadding,
                        modifier = Modifier.fillMaxSize()
                    )

                    "noresult" -> NoSearchResult(
                        byFilter = query.isBlank(),
                        onClear = {
                            query = ""
                            filterIds = emptySet()
                        },
                        contentPadding = innerPadding,
                        modifier = Modifier.fillMaxSize()
                    )

                    else -> MessageList(
                        state = state,
                        messages = messages,
                        query = query,
                        onQueryChange = { query = it },
                        selectionMode = selectionMode,
                        selectedIds = selectedIds,
                        onSelect = onSelect,
                        onLongPress = { message ->
                            if (selectionMode) {
                                selectedIds = selectedIds - message.id
                            } else {
                                selectionMode = true
                                selectedIds = setOf(message.id)
                            }
                        },
                        onToggle = { message ->
                            selectedIds = if (message.id in selectedIds) {
                                selectedIds - message.id
                            } else {
                                selectedIds + message.id
                            }
                        },
                        onDeleteRequest = { message -> openDialog(NotifDialog.Delete(message)) },
                        loadingMore = state.loadingMore,
                        hasMore = state.hasMore,
                        listState = listState,
                        contentPadding = PaddingValues(
                            start = 12.dp,
                            end = 12.dp,
                            top = innerPadding.calculateTopPadding() + 12.dp,
                            bottom = innerPadding.calculateBottomPadding() + bottomInset + 16.dp
                        )
                    )
                }
                }
            }

            FilterFallbackDialog(
                show = !supportsGlass && showFilter,
                backdrop = backdrop,
                entries = state.messageAppIds
                    .map { it to state.appName(it) }
                    .sortedBy { it.second.lowercase() },
                selected = filterIds,
                onToggle = { appId ->
                    filterIds = if (appId in filterIds) filterIds - appId else filterIds + appId
                },
                onReset = { filterIds = emptySet() },
                onDismiss = { showFilter = false }
            )

            // 弹层必须留在 Scaffold 内部：OverlayDialog 需要 Scaffold 的 MiuixPopupHost
            val deleteTarget = activeDialog as? NotifDialog.Delete
            GotifyDialog(
                show = dialogVisible && deleteTarget != null,
                backdrop = backdrop,
                title = "删除消息",
                summary = deleteTarget?.message?.displayTitle?.take(40)
                    ?.let { "「$it」 将从服务器和本机移除，且不可恢复。" }
                    ?: "这条消息将从服务器和本机移除，且不可恢复。",
                onDismissRequest = closeDialog,
                onDismissFinished = { if (!dialogVisible) activeDialog = null }
            ) {
                GotifyDialogActions(
                    cancelText = "取消",
                    confirmText = "删除",
                    destructive = true,
                    onCancel = closeDialog,
                    onConfirm = {
                        deleteTarget?.let { onDelete(it.message) }
                        closeDialog()
                    }
                )
            }
            val deleteMany = activeDialog as? NotifDialog.DeleteMany
            GotifyDialog(
                show = dialogVisible && deleteMany != null,
                backdrop = backdrop,
                title = "删除 ${deleteMany?.count ?: 0} 条消息",
                summary = "选中的 ${deleteMany?.count ?: 0} 条消息将从服务器和本机移除，且不可恢复。",
                onDismissRequest = closeDialog,
                onDismissFinished = { if (!dialogVisible) activeDialog = null }
            ) {
                GotifyDialogActions(
                    cancelText = "取消",
                    confirmText = "删除",
                    destructive = true,
                    onCancel = closeDialog,
                    onConfirm = {
                        val ids = selectedIds
                        selectionMode = false
                        selectedIds = emptySet()
                        closeDialog()
                        onDeleteMany(ids)
                    }
                )
            }
        }
    }

    // 玻璃筛选 popup：锚在筛选按钮下方，点外面/返回关闭；低版本走 FilterFallbackDialog
    if (supportsGlass) {
        FilterPopup(
            show = showFilter,
            anchor = filterAnchor,
            backdrop = backdrop,
            entries = state.messageAppIds
                .map { it to state.appName(it) }
                .sortedBy { it.second.lowercase() },
            selected = filterIds,
            onToggle = { appId ->
                filterIds = if (appId in filterIds) filterIds - appId else filterIds + appId
            },
            onReset = { filterIds = emptySet() },
            onDismiss = { showFilter = false }
        )
    }
    }
}

/** 顶栏下沿的搜索胶囊：Miuix 原生 InputField（含放大镜与清除按钮），标题/正文/来源都参与匹配 */
@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    InputField(
        query = query,
        onQueryChange = onQueryChange,
        onSearch = { keyboard?.hide() },
        // 有内容时也要算展开，否则 label 会盖在文字上
        expanded = expanded || query.isNotEmpty(),
        onExpandedChange = { expanded = it },
        modifier = modifier,
        label = "搜索标题、内容或来源"
    )
}

@Composable
private fun MessageList(
    state: UiState,
    messages: List<GotifyMessage>,
    query: String,
    onQueryChange: (String) -> Unit,
    selectionMode: Boolean,
    selectedIds: Set<Long>,
    onSelect: (GotifyMessage) -> Unit,
    onLongPress: (GotifyMessage) -> Unit,
    onToggle: (GotifyMessage) -> Unit,
    onDeleteRequest: (GotifyMessage) -> Unit,
    loadingMore: Boolean,
    hasMore: Boolean,
    listState: LazyListState,
    contentPadding: PaddingValues
) {
    LazyColumn(
        state = listState,
        // 下拉刷新由外层 PullToRefresh 统一接管（含顶栏折叠），列表不再自己接 nestedScroll
        modifier = Modifier
            .fillMaxSize()
            .scrollEndHaptic(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        overscrollEffect = null
    ) {
        // 搜索胶囊是列表第一项：往下滚时它跟着滑到顶栏下面藏起来，不常驻占高度
        item(key = "search") {
            SearchField(
                query = query,
                onQueryChange = onQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .animateItem()
            )
        }
        items(messages, key = { it.id }) { message ->
            MessageCard(
                message = message,
                appName = state.appName(message.appid),
                appImage = state.apps[message.appid]?.image,
                serverURL = state.config.serverURL,
                sourceBadgeStyle = state.config.sourceBadgeStyle,
                isUnread = state.isUnread(message),
                selectionMode = selectionMode,
                selected = message.id in selectedIds,
                onClick = { if (selectionMode) onToggle(message) else onSelect(message) },
                onLongPress = {
                    if (selectionMode) onToggle(message) else onLongPress(message)
                },
                modifier = Modifier.animateItem()
            )
        }
        if (loadingMore || hasMore) {
            item(key = "loading-more") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (loadingMore) {
                        CircularProgressIndicator(size = 20.dp, strokeWidth = 2.dp)
                    }
                }
            }
        }
    }
}

/**
 * 单条消息卡片：标题在左、来源徽标在右；预览最多两行，消息里的换行折成空格后
 * 在同一行继续排版，时间沉在右下角。优先级仍然只靠左侧色条表达。
 */
@Composable
internal fun MessageCard(
    message: GotifyMessage,
    appName: String,
    isUnread: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)?,
    modifier: Modifier = Modifier,
    appImage: String? = null,
    serverURL: String = "",
    sourceBadgeStyle: String = AppConfig.SOURCE_BADGE_TEXT
) {
    val gotifyColors = GotifyThemeTokens.colors
    val tier = PriorityTier.of(message.displayPriority)
    val scheme = MiuixTheme.colorScheme
    val preview = remember(message.id, message.message) {
        message.previewText
            .replace(Regex("(?m)^\\s*(?:•|\\d+\\.)\\s+"), "")
            .replace(Regex("\\s*\\n+\\s*"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
    }

    // 预览最后一行要给时间让位：量时间文本的真实宽度，比拍一个固定值稳
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val timeStyle = MiuixTheme.textStyles.footnote2.copy(fontFeatureSettings = "tnum")
    val timeText = message.relativeTime
    val timeWidth = remember(timeText, timeStyle, density) {
        with(density) { measurer.measure(timeText, timeStyle).size.width.toDp() }
    }
    val previewEndPadding = timeWidth + 10.dp + (if (isUnread) 12.dp else 0.dp)

    Card(
        modifier = modifier.fillMaxWidth(),
        onClick = onClick,
        onLongPress = onLongPress,
        // Miuix 的按压反馈：按下去整张卡轻微收缩（大卡片会自动减弱），比水波纹更接近 HyperOS
        pressFeedbackType = PressFeedbackType.Sink,
        showIndication = true
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectionMode) {
                SelectionIndicator(selected = selected)
                Spacer(Modifier.width(10.dp))
            }

            // 不使用 IntrinsicSize.Min + fillMaxHeight：卡片内容包含 BoxWithConstraints，
            // Compose 会因此向 SubcomposeLayout 请求 intrinsic measurement，运行时直接崩溃。
            // 把优先级竖条画在内容列的背景层，既保持整卡高度，又不触发 intrinsic 测量。
            Column(
                modifier = Modifier
                    .weight(1f)
                    .drawBehind {
                        val inset = 1.dp.toPx()
                        drawRoundRect(
                            color = tier.accentColor(gotifyColors)
                                .copy(alpha = if (isUnread) 1f else 0.45f),
                            topLeft = Offset(0f, inset),
                            size = Size(3.dp.toPx(), (size.height - inset * 2).coerceAtLeast(0f)),
                            cornerRadius = CornerRadius(2.dp.toPx())
                        )
                    }
                    .padding(start = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = message.displayTitle,
                        // 卡片内部标题统一加粗：未读/已读只靠颜色与圆点区分
                        style = MiuixTheme.textStyles.main.copy(fontWeight = FontWeight.Medium),
                        color = if (isUnread) scheme.onSurface else scheme.onSurfaceSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(10.dp))
                    SourceBadge(
                        appName = appName,
                        appImage = appImage,
                        serverURL = serverURL,
                        style = sourceBadgeStyle
                    )
                }

                Spacer(Modifier.height(6.dp))

                val previewStyle = MiuixTheme.textStyles.body2
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val previewLayout = remember(preview, previewStyle, constraints.maxWidth, measurer) {
                        measurer.measure(
                            text = preview,
                            style = previewStyle,
                            constraints = Constraints(maxWidth = constraints.maxWidth),
                            maxLines = 2,
                            overflow = TextOverflow.Clip
                        )
                    }
                    val firstLineEnd = if (previewLayout.lineCount > 1) {
                        previewLayout.getLineEnd(0, visibleEnd = false).coerceIn(0, preview.length)
                    } else {
                        preview.length
                    }
                    val firstLine = preview.substring(0, firstLineEnd).trimEnd()
                    val secondLine = preview.substring(firstLineEnd).trimStart()

                    Column(Modifier.fillMaxWidth()) {
                        if (secondLine.isNotEmpty()) {
                            Text(
                                text = firstLine,
                                style = previewStyle,
                                color = scheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Clip,
                                modifier = Modifier.fillMaxWidth()
                            )
                            MessagePreviewLine(
                                text = secondLine,
                                timeText = timeText,
                                isUnread = isUnread,
                                previewEndPadding = previewEndPadding,
                                timeStyle = timeStyle
                            )
                        } else {
                            MessagePreviewLine(
                                text = preview,
                                timeText = timeText,
                                isUnread = isUnread,
                                previewEndPadding = previewEndPadding,
                                timeStyle = timeStyle
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MessagePreviewLine(
    text: String,
    timeText: String,
    isUnread: Boolean,
    previewEndPadding: Dp,
    timeStyle: TextStyle
) {
    val scheme = MiuixTheme.colorScheme
    Box(Modifier.fillMaxWidth()) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.body2,
            color = scheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = previewEndPadding)
        )
        Row(
            modifier = Modifier.align(Alignment.BottomEnd),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isUnread) {
                Box(
                    Modifier
                        .size(6.dp)
                        .background(scheme.primary, CircleShape)
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = timeText,
                style = timeStyle,
                color = scheme.onSurfaceVariantSummary,
                maxLines = 1
            )
        }
    }
}

/** 多选状态下的圆形选择指示：选中填 primary 并打勾，未选中只描一圈 */
/** 多选态：直接用 Miuix 的 Checkbox，不再手写圆形对勾 */
@Composable
private fun SelectionIndicator(selected: Boolean) {
    Checkbox(
        state = if (selected) ToggleableState.On else ToggleableState.Off,
        onClick = null
    )
}

/** 来源应用徽标：支持文字标签或同等高度（22.dp）的应用图标 */
@Composable
private fun SourceBadge(
    appName: String,
    appImage: String?,
    serverURL: String,
    style: String,
    modifier: Modifier = Modifier
) {
    if (style == AppConfig.SOURCE_BADGE_ICON) {
        val url = remember(appImage, serverURL) { appImageUrl(serverURL, appImage.orEmpty()) }
        var loadFailed by remember(url) { mutableStateOf(false) }
        Box(
            modifier = modifier
                .size(22.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(MiuixTheme.colorScheme.secondaryContainerVariant)
                .semantics { contentDescription = appName },
            contentAlignment = Alignment.Center
        ) {
            if (url != null && !loadFailed) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current).data(url).build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    onError = { loadFailed = true },
                    onSuccess = { loadFailed = false },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Store, weight = SymbolWeights.Regular),
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceContainerVariant,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
        return
    }
    Box(
        modifier = modifier
            .heightIn(min = 22.dp)
            .widthIn(max = 140.dp)
            .background(
                color = MiuixTheme.colorScheme.secondaryContainerVariant,
                shape = RoundedCornerShape(6.dp)
            )
            .padding(horizontal = 7.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = appName,
            // 来源徽标要小：它只是标签，不该跟标题抢注意力
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceContainerVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** 搜索没有命中：给一句结论和一个出口，不要让人以为列表挂了 */
@Composable
private fun NoSearchResult(
    byFilter: Boolean,
    onClear: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.padding(contentPadding).fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            EmptyStateIcon(MiuixIcons.Symbol.Search, tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            Spacer(Modifier.height(20.dp))
            EmptyStateText(
                title = if (byFilter) "该来源没有消息" else "没有匹配的消息",
                summary = if (byFilter) {
                    "筛掉这些来源之后就没有消息了"
                } else {
                    "换个关键词，或者换一个来源"
                }
            )
            Spacer(Modifier.height(12.dp))
            TextButton(
                text = if (byFilter) "清除筛选" else "清除搜索",
                onClick = onClear,
                colors = ButtonDefaults.textButtonColorsPrimary()
            )
        }
    }
}

/**
 * 空状态：图标 + 一句结论 + 一句解释 + 一个主操作。
 * 外层 Box 负责居中，内层 Column 只负责溢出时可滚动——直接在 Column 上用
 * fillMaxSize + verticalScroll 时子项测得的 minHeight 为 0，内容不足一屏时不会居中。
 */
@Composable
private fun EmptyState(
    state: UiState,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues()
) {
    val gotifyColors = GotifyThemeTokens.colors
    Box(
        modifier = modifier.padding(contentPadding).fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 32.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            when (val connection = state.connection) {
                ConnectionState.Checking -> {
                    CircularProgressIndicator(size = 32.dp, strokeWidth = 3.dp)
                    Spacer(Modifier.height(20.dp))
                    EmptyStateText(
                        title = "正在连接服务器…",
                        summary = "正在验证连接并拉取最新消息"
                    )
                }

                ConnectionState.Connected -> {
                    EmptyStateIcon(MiuixIcons.Symbol.Messages)
                    Spacer(Modifier.height(20.dp))
                    EmptyStateText(
                        title = "暂无消息",
                        summary = "新消息到达时会显示在这里，也会弹出通知"
                    )
                    Spacer(Modifier.height(12.dp))
                    TextButton(
                        text = "刷新",
                        onClick = onRefresh,
                        colors = ButtonDefaults.textButtonColorsPrimary()
                    )
                }

                is ConnectionState.Unconfigured -> {
                    EmptyStateIcon(MiuixIcons.Symbol.Settings)
                    Spacer(Modifier.height(20.dp))
                    EmptyStateText(
                        title = "欢迎使用 Pulse",
                        summary = "在设置里填好服务器地址与 Client Token 就能收消息了"
                    )
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = onOpenSettings,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        insideMargin = PaddingValues(horizontal = 28.dp, vertical = 12.dp)
                    ) {
                        Text(text = "前往设置")
                    }
                }

                is ConnectionState.Reconnecting -> {
                    EmptyStateIcon(MiuixIcons.Symbol.Messages, tint = gotifyColors.statusReconnecting)
                    Spacer(Modifier.height(20.dp))
                    EmptyStateText(title = "正在重连", summary = connection.hint)
                    Spacer(Modifier.height(12.dp))
                    TextButton(
                        text = "立即重试",
                        onClick = onRefresh,
                        colors = ButtonDefaults.textButtonColorsPrimary()
                    )
                }

                is ConnectionState.Failed -> {
                    EmptyStateIcon(MiuixIcons.Symbol.Settings, tint = MiuixTheme.colorScheme.error)
                    Spacer(Modifier.height(20.dp))
                    EmptyStateText(title = "连不上服务器", summary = connection.hint)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextButton(
                            text = "重试",
                            onClick = onRefresh,
                            colors = ButtonDefaults.textButtonColorsPrimary()
                        )
                        TextButton(
                            text = "检查设置",
                            onClick = onOpenSettings,
                            colors = ButtonDefaults.textButtonColors()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyStateIcon(
    icon: VariableSymbol,
    tint: Color = MiuixTheme.colorScheme.onSurfaceVariantSummary
) {
    Box(
        modifier = Modifier
            .size(64.dp)
            .background(MiuixTheme.colorScheme.surfaceContainerHigh, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = rememberSymbolPainter(icon, weight = SymbolWeights.Regular),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(30.dp)
        )
    }
}

@Composable
private fun EmptyStateText(title: String, summary: String) {
    Text(
        text = title,
        style = MiuixTheme.textStyles.title4,
        color = MiuixTheme.colorScheme.onSurface
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = summary,
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center
    )
}

/** 来源筛选：可多选，勾选的应用才显示在列表里；空集等于不过滤 */
@Composable
private fun FilterFallbackDialog(
    show: Boolean,
    backdrop: LayerBackdrop?,
    entries: List<Pair<Long, String>>,
    selected: Set<Long>,
    onToggle: (Long) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    GotifyDialog(
        show = show,
        backdrop = backdrop,
        title = "筛选来源",
        summary = if (selected.isEmpty()) "可多选，未选时显示全部" else "已选 ${selected.size} 个应用",
        onDismissRequest = onDismiss
    ) {
        Column(Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                entries.forEach { (appId, name) ->
                    CheckboxPreference(
                        title = name,
                        checked = appId in selected,
                        onCheckedChange = { onToggle(appId) }
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            GotifyDialogActions(
                cancelText = "重置",
                confirmText = "完成",
                onCancel = onReset,
                onConfirm = onDismiss
            )
        }
    }
}

/** 通知页只有一个弹窗身份，避免多个布尔互相打架，也避免弹窗切换时误触发 */
private sealed interface NotifDialog {
    data class Delete(val message: GotifyMessage) : NotifDialog
    data class DeleteMany(val count: Int) : NotifDialog
}

/** 玻璃筛选 popup：多选来源，点一项即时生效（不关闭），空集 = 全部 */
@Composable
private fun BoxScope.FilterPopup(
    show: Boolean,
    anchor: GlassPopupAnchor,
    backdrop: LayerBackdrop?,
    entries: List<Pair<Long, String>>,
    selected: Set<Long>,
    onToggle: (Long) -> Unit,
    onReset: () -> Unit,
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
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Filter, weight = SymbolWeights.Regular),
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurface
                )
            }
        },
        gap = 6.dp
    ) {
        GlassPopupItem(
            text = "全部来源",
            onClick = onReset,
            selected = selected.isEmpty()
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 300.dp)
                .verticalScroll(rememberScrollState())
        ) {
            if (entries.isEmpty()) {
                GlassPopupItem(text = "还没有来源", onClick = {}, enabled = false)
            }
            entries.forEach { (appId, name) ->
                GlassPopupItem(
                    text = name,
                    onClick = { onToggle(appId) },
                    selected = appId in selected
                )
            }
        }
    }
}
