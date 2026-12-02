package io.github.melos.pulse.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import io.github.melos.pulse.data.ConnectionState
import io.github.melos.pulse.data.UiState
import io.github.melos.pulse.model.GotifyApplication
import io.github.melos.pulse.notify.FocusLog
import io.github.melos.pulse.ui.components.DialogBackHandler
import io.github.melos.pulse.ui.components.GotifyDialog
import io.github.melos.pulse.ui.components.GotifyDialogActions
import androidx.compose.ui.layout.onGloballyPositioned
import io.github.melos.pulse.ui.components.GotifyTopBar
import io.github.melos.pulse.ui.components.TopBarIconButton
import io.github.melos.pulse.ui.components.gotifyBackdrop
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.ListView
import top.yukonga.miuix.kmp.icon.symbol.Sort1
import top.yukonga.miuix.kmp.icon.symbol.Store
import top.yukonga.miuix.kmp.symbol.SymbolWeights
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.activity.compose.BackHandler
import androidx.compose.ui.text.font.FontWeight
import io.github.melos.pulse.ui.components.LocalIsTopRoute
import io.github.melos.pulse.ui.components.supportsGlass
import io.github.melos.pulse.R
import top.yukonga.miuix.kmp.glass.GlassPopupAnchor
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.GlassTransformPopup
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/** 编辑中的草稿：id 为 null 表示新建 */
private data class AppDraft(
    val id: Long? = null,
    val name: String = "",
    val description: String = "",
    val defaultPriority: Int = 0,
    val token: String = ""
)

/**
 * 「应用」页：一台手机上管理服务器里的 Gotify 应用。
 *
 * 卡片按 HyperOS「订阅管理」的排布：标题行 + 分隔线 + 元信息（描述 / 创建于 / 最近使用）；
 * 点头像上传新图，右下角提供消息列表与编辑入口。
 * 所有写操作都是 suspend 回调，界面只负责等结果，IO 在仓库层。
 */
@Composable
fun ApplicationsScreen(
    state: UiState,
    backdrop: LayerBackdrop?,
    bottomInset: Dp = 0.dp,
    onRefresh: suspend () -> Unit,
    onMessage: (String) -> Unit,
    onCreate: suspend (String, String, Int) -> Result<GotifyApplication>,
    onUpdate: suspend (Long, String, String, Int) -> Result<Unit>,
    onUploadImage: suspend (Long, Uri) -> Result<Unit>,
    onOpenMessages: (Long) -> Unit,
    onReorder: suspend (List<Long>) -> Result<Unit>,
    /** 双击 tab/顶栏时由外壳递增；本页据此回到顶部 */
    scrollToTopSignal: Int = 0,
    onRequestScrollTop: () -> Unit = {},
) {
    val context = LocalContext.current
    val clipboard = remember(context) { context.getSystemService(ClipboardManager::class.java) }
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()
    // 双击底部 tab / 顶栏标题 → 回到顶部
    LaunchedEffect(scrollToTopSignal) {
        if (scrollToTopSignal > 0) listState.animateScrollToItem(0)
    }
    val isScrolled by remember { derivedStateOf { listState.canScrollBackward } }
    val scope = rememberCoroutineScope()

    // 排序方式：默认排序 = 服务端 sortKey（可拖拽自定义），其余按指标排
    var sortName by rememberSaveable { mutableStateOf(AppSort.Default.name) }
    val sort = AppSort.entries.firstOrNull { it.name == sortName } ?: AppSort.Default
    var showSort by remember { mutableStateOf(false) }
    val sortAnchor = rememberGlassPopupAnchor()
    val apps = remember(state.apps, sort) {
        val list = state.apps.values
        when (sort) {
            AppSort.Default -> list.sortedWith(compareBy({ it.sortKey }, { it.name.lowercase() }))
            AppSort.CreatedAt -> list.sortedWith(
                compareByDescending<GotifyApplication> { it.createdAt }
                    .thenBy { it.name.lowercase() }
            )
            AppSort.LastUsed -> list.sortedWith(
                compareByDescending<GotifyApplication> { it.lastUsed }
                    .thenBy { it.name.lowercase() }
            )
            AppSort.Name -> list.sortedBy { it.name.lowercase() }
        }
    }
    remember {
        FocusLog.traceMark("ui", "ApplicationsScreen 应用=${state.apps.size} 连接=${state.connection::class.simpleName}")
    }

    var refreshing by remember { mutableStateOf(false) }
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

    var saving by remember { mutableStateOf(false) }
    // guideline：只维护一个弹窗身份 + 可见性
    var activeDialog by remember { mutableStateOf<AppDialog?>(null) }
    var dialogVisible by remember { mutableStateOf(false) }
    val openDialog: (AppDialog) -> Unit = { activeDialog = it; dialogVisible = true }
    val closeDialog: () -> Unit = { if (!saving) dialogVisible = false }
    var uploading by remember { mutableStateOf<Long?>(null) }
    // 头像换过之后同一个 URL 会被 Coil 缓存，用版本号把缓存键顶掉
    var imageRevision by remember { mutableIntStateOf(0) }

    // 目标应用在点击「上传头像」时就记下来：选完图这一路异步回来时，draft 可能已变
    var uploadTargetId by remember { mutableStateOf<Long?>(null) }
    // 长按拖拽排序：拖拽过程中只在本地换位（其他卡片跟着让位），松手才写服务端
    var draggingId by remember { mutableStateOf<Long?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val cardHeights = remember { mutableStateMapOf<Long, Int>() }
    // 拖拽期间的临时顺序；null = 跟随服务端
    var localOrder by remember { mutableStateOf<List<Long>?>(null) }
    val density = LocalDensity.current
    val cardSpacingPx = with(density) { 12.dp.toPx() }
    val haptic = LocalHapticFeedback.current
    // 非「默认排序」不允许拖拽，切走时把临时顺序丢掉
    LaunchedEffect(sort) { if (sort != AppSort.Default) localOrder = null }
    BackHandler(enabled = LocalIsTopRoute.current && showSort) { showSort = false }
    // 服务端顺序变了（上传成功后的 reload）就丢掉本地临时顺序
    val appsSignature = apps.joinToString("|") { "${it.id}:${it.sortKey}" }
    LaunchedEffect(appsSignature) {
        if (draggingId == null) localOrder = null
    }
    val displayApps = remember(apps, localOrder) {
        val order = localOrder
        if (order == null) {
            apps
        } else {
            val byId = apps.associateBy { it.id }
            order.mapNotNull { byId[it] } + apps.filter { it.id !in order }
        }
    }

    /**
     * 拖一格就换一格：手指越过相邻卡片中心时交换，并把 dragOffset 补偿掉这一格的
     * 布局位移，卡片才会稳稳跟着手指走、其余卡片平滑让位。
     */
    fun swapWhileDragging(id: Long) {
        val ids = (localOrder ?: apps.map { it.id }).toMutableList()
        var index = ids.indexOf(id)
        if (index < 0) return
        val selfHeight = (cardHeights[id] ?: 0).toFloat()
        var moved = false
        while (index < ids.lastIndex) {
            val nextHeight = (cardHeights[ids[index + 1]] ?: 0).toFloat()
            if (dragOffset <= (selfHeight + nextHeight) / 2f + cardSpacingPx) break
            dragOffset -= nextHeight + cardSpacingPx
            ids.add(index + 1, ids.removeAt(index))
            index++
            moved = true
        }
        while (index > 0) {
            val prevHeight = (cardHeights[ids[index - 1]] ?: 0).toFloat()
            if (dragOffset >= -(selfHeight + prevHeight) / 2f - cardSpacingPx) break
            dragOffset += prevHeight + cardSpacingPx
            ids.add(index - 1, ids.removeAt(index))
            index--
            moved = true
        }
        if (moved) {
            localOrder = ids
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    // 新建后服务端只在那一次回包里给 Token，必须立刻摆给用户复制
    var newToken by remember { mutableStateOf<String?>(null) }
    var showToken by remember { mutableStateOf(false) }
    // 松手：本地顺序已经摆好，这时候才上传；服务端失败就退回原顺序
    val commitDrag: () -> Unit = {
        val id = draggingId
        draggingId = null
        dragOffset = 0f
        val order = localOrder
        if (id == null || order == null || order == apps.map { it.id }) {
            localOrder = null
        } else {
            scope.launch {
                onReorder(order).onFailure {
                    localOrder = null
                    onMessage("排序失败：${it.message ?: "未知错误"}")
                }
            }
        }
    }
    val pickImage = rememberImagePickerLauncher { uri ->
        val target = uploadTargetId ?: return@rememberImagePickerLauncher
        uploading = target
        scope.launch {
            val result = onUploadImage(target, uri)
            uploading = null
            result
                .onSuccess {
                    imageRevision++
                    onMessage("头像已更新")
                }
                .onFailure { onMessage("上传失败：${it.message ?: "未知错误"}") }
        }
    }

    // 外层只做叠放：玻璃排序弹层要压在顶栏之上
    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        topBar = {
            GotifyTopBar(
                title = "应用",
                backdrop = backdrop,
                largeTitle = true,
                scrollBehavior = scrollBehavior,
                isScrolled = isScrolled,
                onDoubleTap = onRequestScrollTop,
                actions = {
                    TopBarIconButton(
                        onClick = { showSort = true },
                        icon = MiuixIcons.Symbol.Sort1,
                        contentDescription = "排序方式",
                        modifier = Modifier.glassPopupAnchor(sortAnchor, cornerRadius = 20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    TopBarIconButton(
                        onClick = {
                            if (state.connection is ConnectionState.Connected) {
                                openDialog(AppDialog.Edit(AppDraft()))
                            } else {
                                onMessage("连上服务器后才能新建应用")
                            }
                        },
                        icon = MiuixIcons.Symbol.Add,
                        contentDescription = "新建应用"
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
            PullToRefresh(
                isRefreshing = refreshing,
                onRefresh = requestRefresh,
                contentPadding = innerPadding,
                topAppBarScrollBehavior = scrollBehavior,
                refreshTexts = listOf("下拉刷新", "松开刷新", "正在刷新…", "刷新完成"),
                refreshTextStyle = MiuixTheme.textStyles.footnote1.copy(
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            ) {
                when {
                    apps.isEmpty() && state.connection is ConnectionState.Connected ->
                        EmptyApplications(contentPadding = innerPadding)

                    apps.isEmpty() ->
                        ApplicationsHint(
                            connection = state.connection,
                            contentPadding = innerPadding
                        )

                    else -> LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .scrollEndHaptic(),
                        contentPadding = PaddingValues(
                            start = 12.dp,
                            end = 12.dp,
                            top = innerPadding.calculateTopPadding() + 8.dp,
                            // 让开悬浮的 tab 栏与右下角的添加按钮
                            bottom = innerPadding.calculateBottomPadding() + bottomInset + 16.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        overscrollEffect = null
                    ) {
                        items(displayApps, key = { it.id }) { app ->
                            ApplicationCard(
                                app = app,
                                serverURL = state.config.serverURL,
                                imageRevision = imageRevision,
                                uploading = uploading == app.id,
                                modifier = Modifier
                                    // 被拖的那张自己跟手，其余卡片用位移动画让位
                                    .then(if (draggingId == app.id) Modifier else Modifier.animateItem())
                                    .zIndex(if (draggingId == app.id) 1f else 0f)
                                    .onGloballyPositioned { cardHeights[app.id] = it.size.height }
                                    .graphicsLayer {
                                        if (draggingId == app.id) {
                                            translationY = dragOffset
                                            scaleX = 1.02f
                                            scaleY = 1.02f
                                            alpha = 0.96f
                                        }
                                    }
                                    // 只在「默认排序」下可拖拽，其余排序方式是只读视图
                                    .then(
                                        if (sort == AppSort.Default) {
                                            Modifier.pointerInput(app.id, displayApps.size) {
                                                detectDragGesturesAfterLongPress(
                                                    onDragStart = {
                                                        draggingId = app.id
                                                        dragOffset = 0f
                                                    },
                                                    onDrag = { change, amount ->
                                                        change.consume()
                                                        dragOffset += amount.y
                                                        swapWhileDragging(app.id)
                                                    },
                                                    onDragEnd = { commitDrag() },
                                                    onDragCancel = {
                                                        draggingId = null
                                                        dragOffset = 0f
                                                        localOrder = null
                                                    }
                                                )
                                            }
                                        } else {
                                            Modifier
                                        }
                                    ),
                                onEdit = { openDialog(AppDialog.Edit(AppDraft(app.id, app.name, app.description, app.defaultPriority, app.token))) },
                                onUploadImage = {
                                    uploadTargetId = app.id
                                    pickImage()
                                },
                                onOpenMessages = { onOpenMessages(app.id) },
                            )
                        }
                    }
                }
            }
        }

        DialogBackHandler(show = dialogVisible && !saving, onDismiss = closeDialog)

        // 对话框挂在 Scaffold 内容里，用这个 Scaffold 的 popup host 渲染
        val editDraft = (activeDialog as? AppDialog.Edit)?.draft
        editDraft?.let { current ->
            AppEditDialog(
                show = dialogVisible,
                draft = current,
                saving = saving,
                backdrop = backdrop,
                onDismiss = closeDialog,
                onDismissFinished = { if (!dialogVisible) activeDialog = null },
                onCopyToken = {
                    clipboard?.setPrimaryClip(ClipData.newPlainText("应用 Token", current.token))
                    onMessage("已复制应用 Token")
                },
                onConfirm = { name, description, priority ->
                    saving = true
                    scope.launch {
                        if (current.id == null) {
                            val created = onCreate(name, description, priority)
                            saving = false
                            created
                                .onSuccess { app ->
                                    closeDialog()
                                    // Token 只有这一次能拿到
                                    app.token.takeIf { it.isNotBlank() }?.let {
                                        newToken = it
                                        showToken = true
                                    } ?: onMessage("应用已创建，但服务端没返回 Token")
                                }
                                .onFailure { onMessage("创建失败：${it.message ?: "未知错误"}") }
                        } else {
                            val updated = onUpdate(current.id, name, description, priority)
                            saving = false
                            updated
                                .onSuccess {
                                    closeDialog()
                                    onMessage("已保存")
                                }
                                .onFailure { onMessage("保存失败：${it.message ?: "未知错误"}") }
                        }
                    }
                }
            )
        }
    }


    // 新建成功后把 Token 摆出来：服务端之后再也不会返回它
    val token = newToken
    if (token != null) {
        GotifyDialog(
            show = showToken,
            backdrop = backdrop,
            title = "应用已创建",
            summary = "这是该应用的 Token，只有这一次能拿到，复制后填到推送方。",
            onDismissRequest = { showToken = false },
            onDismissFinished = { if (!showToken) newToken = null }
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = token,
                    style = MiuixTheme.textStyles.footnote1.copy(fontFeatureSettings = "tnum"),
                    color = MiuixTheme.colorScheme.onSurfaceContainer,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        clipboard?.setPrimaryClip(ClipData.newPlainText("应用 Token", token))
                        onMessage("已复制应用 Token")
                    }
                ) {
                    Icon(
                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Copy, weight = SymbolWeights.Regular),
                        contentDescription = "复制 Token",
                        tint = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            GotifyDialogActions(
                cancelText = "关闭",
                confirmText = "复制",
                onCancel = { showToken = false },
                onConfirm = {
                    clipboard?.setPrimaryClip(ClipData.newPlainText("应用 Token", token))
                    showToken = false
                    onMessage("已复制应用 Token")
                }
            )
        }
        DialogBackHandler(show = showToken) { showToken = false }
    }

    // 低版本兜底：普通对话框（用这个 Scaffold 的 popup host 渲染）
    if (!supportsGlass) {
        GotifyDialog(
            show = showSort,
            backdrop = backdrop,
            title = "排序方式",
            summary = "默认排序可以在列表里长按拖动自定义",
            onDismissRequest = { showSort = false }
        ) {
            Column {
                AppSort.entries.forEach { mode ->
                    RadioButtonPreference(
                        title = mode.label,
                        selected = mode == sort,
                        onClick = { sortName = mode.name; showSort = false }
                    )
                }
            }
        }
    }

    if (supportsGlass) {
        // 挂在 Scaffold 外面（BoxScope），否则会被顶栏压住；常驻组合以保留退场动画
        AppSortPopup(
            show = showSort,
            anchor = sortAnchor,
            backdrop = backdrop,
            current = sort,
            onSelect = { sortName = it.name; showSort = false },
            onDismiss = { showSort = false }
        )
    }
    }
}

/** 打开系统图片选择器（只挑图片）；拿到 Uri 后由仓库层读字节上传 */
@Composable
private fun rememberImagePickerLauncher(onPicked: (Uri) -> Unit): () -> Unit {
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri -> if (uri != null) onPicked(uri) }
    return remember(launcher) { { launcher.launch("image/*") } }
}

/**
 * 单个应用卡片。结构对齐 HyperOS「订阅管理」：标题行 / 分隔线 / 元信息 + 圆形动作。
 * 头像用应用图片，没有就用占位图标；点头像换图，列表按钮查看消息，编辑走显式按钮。
 */
@Composable
private fun ApplicationCard(
    app: GotifyApplication,
    serverURL: String,
    imageRevision: Int,
    uploading: Boolean,
    modifier: Modifier = Modifier,
    onEdit: () -> Unit,
    onUploadImage: () -> Unit,
    onOpenMessages: () -> Unit
) {
    val createdAt = remember(app.createdAt) { formatAppTime(app.createdAt) }
    val lastUsed = remember(app.lastUsed) { formatAppTime(app.lastUsed) }

    // 只有按钮可点：整卡点击容易误触，编辑走显式按钮；长按进排序
    Card(
        modifier = modifier.fillMaxWidth(),
        insideMargin = PaddingValues(0.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppAvatar(
                    app = app,
                    serverURL = serverURL,
                    revision = imageRevision,
                    uploading = uploading,
                    onClick = onUploadImage
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = app.name.ifBlank { "应用 ${app.id}" },
                            style = MiuixTheme.textStyles.main.copy(fontWeight = FontWeight.Medium),
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (app.internal) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "内置",
                                style = MiuixTheme.textStyles.footnote2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier
                                    .background(
                                        MiuixTheme.colorScheme.secondaryContainerVariant,
                                        RoundedCornerShape(6.dp)
                                    )
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (app.description.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = app.description,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MiuixTheme.colorScheme.dividerLine
            )
            Spacer(Modifier.height(10.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = createdAt?.let { "创建：$it" } ?: "创建：未知",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = lastUsed?.let { "最近：$it" } ?: "最近：从未使用",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoundActionButton(
                        icon = MiuixIcons.Symbol.ListView,
                        description = stringResource(R.string.view_application_messages),
                        onClick = onOpenMessages
                    )
                    RoundActionButton(
                        icon = MiuixIcons.Symbol.Edit,
                        description = "编辑",
                        onClick = onEdit
                    )
                }
            }
        }
    }
}

/** 应用头像：40.dp 圆角缩略图，加载失败退回图标占位 */
@Composable
private fun AppAvatar(
    app: GotifyApplication,
    serverURL: String,
    revision: Int,
    uploading: Boolean,
    onClick: () -> Unit
) {
    val url = remember(app.image, serverURL, revision) {
        appImageUrl(serverURL, app.image)?.let { "$it#v$revision" }
    }
    val avatarDescription = stringResource(R.string.change_application_avatar)
    IconButton(
        onClick = { if (!uploading) onClick() },
        modifier = Modifier.semantics {
            contentDescription = avatarDescription
            if (uploading) disabled()
        },
        backgroundColor = Color.Transparent,
        cornerRadius = 8.dp,
        minWidth = 40.dp,
        minHeight = 40.dp
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MiuixTheme.colorScheme.secondaryContainerVariant),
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
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(22.dp)
                )
            }
            if (uploading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MiuixTheme.colorScheme.surface.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center
                ) {
                    top.yukonga.miuix.kmp.basic.CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                }
            }
        }
    }
}

/** 圆形动作按钮：Miuix IconButton 撑到 40.dp，底色用容器色，指针按压自带缩放反馈 */
@Composable
private fun RoundActionButton(
    icon: VariableSymbol,
    description: String,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        backgroundColor = MiuixTheme.colorScheme.secondaryContainerVariant,
        cornerRadius = 20.dp,
        minWidth = 40.dp,
        minHeight = 40.dp
    ) {
        Icon(
            painter = rememberSymbolPainter(icon, weight = SymbolWeights.Regular),
            contentDescription = description,
            tint = MiuixTheme.colorScheme.onSurfaceSecondary,
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * 新建 / 编辑应用；Token 只在编辑已有应用时出现，可一键复制。
 *
 * 有意保留 value/onValueChange 版 TextField：状态版只提供 OutputTransformation（纯显示脱敏），
 * 拿不到 InputTransformation 之外的原生输入保护，Miuix 自己的密码示例也是 value 版。
 */
@Suppress("DEPRECATION")
@Composable
private fun AppEditDialog(
    show: Boolean,
    draft: AppDraft,
    saving: Boolean,
    backdrop: LayerBackdrop?,
    onDismiss: () -> Unit,
    onDismissFinished: () -> Unit,
    onCopyToken: () -> Unit,
    onConfirm: (String, String, Int) -> Unit
) {
    val nameFocus = remember { FocusRequester() }
    // 新建时把焦点给名称，省一次点击（guideline：单/首字段输入框打开后主动取焦）
    LaunchedEffect(show) { if (show && draft.id == null) runCatching { nameFocus.requestFocus() } }
    var name by rememberSaveable(draft.id) { mutableStateOf(draft.name) }
    var description by rememberSaveable(draft.id) { mutableStateOf(draft.description) }
    var priority by rememberSaveable(draft.id) { mutableStateOf(draft.defaultPriority.toString()) }

    GotifyDialog(
        backdrop = backdrop,
        show = show,
        title = if (draft.id == null) "新建应用" else "编辑应用",
        onDismissRequest = onDismiss,
        onDismissFinished = onDismissFinished
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            TextField(
                value = name,
                onValueChange = { name = it },
                label = "应用名称",
                useLabelAsPlaceholder = false,
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(nameFocus)
            )
            Spacer(Modifier.height(12.dp))
            TextField(
                value = description,
                onValueChange = { description = it },
                label = "描述",
                useLabelAsPlaceholder = false,
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            TextField(
                value = priority,
                onValueChange = { input -> priority = input.filter { it.isDigit() }.take(2) },
                label = "默认优先级",
                useLabelAsPlaceholder = false,
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (draft.id != null && draft.token.isBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "应用 Token 只在创建时显示一次；这里看不到的话，需要到网页端重建应用。",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
            // 只有本机本次创建过的应用才拿得到私钥形式的 Token（服务端之后只返回公钥形式）
            if (draft.token.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = draft.token,
                        style = MiuixTheme.textStyles.footnote1.copy(fontFeatureSettings = "tnum"),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onCopyToken) {
                        Icon(
                            painter = rememberSymbolPainter(MiuixIcons.Symbol.Copy, weight = SymbolWeights.Regular),
                            contentDescription = "复制 Token",
                            tint = MiuixTheme.colorScheme.onSurfaceSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            GotifyDialogActions(
                cancelText = "取消",
                confirmText = if (saving) "保存中…" else "保存",
                confirmEnabled = !saving && name.isNotBlank(),
                onCancel = onDismiss,
                onConfirm = { onConfirm(name.trim(), description.trim(), priority.toIntOrNull() ?: 0) }
            )
        }
    }
}

/** 没有应用：给入口而不是空白 */
@Composable
private fun EmptyApplications(contentPadding: PaddingValues) {
    Box(
        modifier = Modifier
            .padding(contentPadding)
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 32.dp, vertical = 24.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(32.dp))
                    .background(MiuixTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Store, weight = SymbolWeights.Regular),
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.size(30.dp)
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = "还没有应用",
                style = MiuixTheme.textStyles.title4,
                color = MiuixTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "用右下角的加号新建一个，拿到 Token 后就能往这台服务器推送",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                lineHeight = 20.sp
            )
        }
    }
}

/** 未连接时的说明：别让人对着空列表猜 */
@Composable
private fun ApplicationsHint(connection: ConnectionState, contentPadding: PaddingValues) {
    val message = when (connection) {
        is ConnectionState.Checking -> "正在连接服务器…"
        is ConnectionState.Unconfigured -> "还没配置服务器，先去设置填地址与 Client Token"
        is ConnectionState.Reconnecting -> connection.hint
        is ConnectionState.Failed -> connection.hint
        is ConnectionState.Connected -> ""
    }
    Box(
        modifier = Modifier
            .padding(contentPadding)
            .fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 32.dp)
        ) {
            if (connection is ConnectionState.Checking) {
                top.yukonga.miuix.kmp.basic.CircularProgressIndicator(size = 32.dp, strokeWidth = 3.dp)
            } else {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Store, weight = SymbolWeights.Regular),
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(40.dp)
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = message,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

/** 应用页的弹窗身份：新建或编辑（带草稿） */
private sealed interface AppDialog {
    data class Edit(val draft: AppDraft) : AppDialog
}

/** 应用列表排序方式；只有「默认排序」是可拖动自定义的顺序 */
private enum class AppSort(val label: String) {
    Default("默认排序"),
    CreatedAt("创建时间"),
    LastUsed("最近推送"),
    Name("应用名称")
}

/** 排序方式菜单：从顶栏排序按钮展开（玻璃版；低版本用对话框） */
@Composable
private fun BoxScope.AppSortPopup(
    show: Boolean,
    anchor: GlassPopupAnchor,
    backdrop: LayerBackdrop?,
    current: AppSort,
    onSelect: (AppSort) -> Unit,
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
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Sort1, weight = SymbolWeights.Regular),
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurface
                )
            }
        },
        gap = 6.dp
    ) {
        AppSort.entries.forEach { mode ->
            GlassPopupItem(
                text = mode.label,
                onClick = { onSelect(mode) },
                selected = mode == current
            )
        }
    }
}
