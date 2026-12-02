package io.github.melos.pulse.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.melos.pulse.R
import io.github.melos.pulse.data.ApplicationMessagePage
import io.github.melos.pulse.data.UiState
import io.github.melos.pulse.model.GotifyMessage
import io.github.melos.pulse.ui.components.DialogBackHandler
import io.github.melos.pulse.ui.components.GotifyDialog
import io.github.melos.pulse.ui.components.GotifyDialogActions
import io.github.melos.pulse.ui.components.GotifyTopBar
import io.github.melos.pulse.ui.components.TopBarIconButton
import io.github.melos.pulse.ui.components.gotifyBackdrop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

private const val APPLICATION_MESSAGES_PAGE_SIZE = 50

private sealed interface ApplicationMessagesDialog {
    data object Clear : ApplicationMessagesDialog
}

/** 二级页：SQLite 首屏秒开 + 后台增量同步，列表不会影响通知 tab 的筛选状态。 */
@Composable
fun ApplicationMessagesScreen(
    state: UiState,
    appId: Long,
    backdrop: LayerBackdrop?,
    onBack: () -> Unit,
    onSelect: (GotifyMessage) -> Unit,
    onLoadCachedPage: suspend (Long, Long?, Int) -> ApplicationMessagePage,
    onLoadPage: suspend (Long, Long?, Int) -> Result<ApplicationMessagePage>,
    onClearMessages: suspend (Long) -> Result<Unit>,
    onMessage: (String) -> Unit
) {
    val resources by rememberUpdatedState(LocalResources.current)
    val appName = state.appName(appId)
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    var messages by remember(appId) { mutableStateOf(emptyList<GotifyMessage>()) }
    var nextSince by remember(appId) { mutableStateOf<Long?>(null) }
    var hasMore by remember(appId) { mutableStateOf(false) }
    var loading by remember(appId) { mutableStateOf(false) }
    var loadingOlder by remember(appId) { mutableStateOf(false) }
    var initialLoadCompleted by remember(appId) { mutableStateOf(false) }
    var refreshing by remember(appId) { mutableStateOf(false) }
    var loadError by remember(appId) { mutableStateOf<String?>(null) }
    var loadWarning by remember(appId) { mutableStateOf<String?>(null) }

    var activeDialog by remember(appId) { mutableStateOf<ApplicationMessagesDialog?>(null) }
    var dialogVisible by remember(appId) { mutableStateOf(false) }
    var clearing by remember(appId) { mutableStateOf(false) }
    val openClearDialog = { activeDialog = ApplicationMessagesDialog.Clear; dialogVisible = true }
    val closeDialog = { if (!clearing) dialogVisible = false }

    suspend fun loadPage(
        reset: Boolean,
        force: Boolean = false,
        replaceExisting: Boolean = false
    ) {
        if (loading || (!reset && !hasMore && !force)) return
        val cursor = if (reset) null else nextSince
        loading = true
        if (!reset) loadingOlder = true
        loadError = null
        loadWarning = null
        try {
            onLoadPage(appId, cursor, APPLICATION_MESSAGES_PAGE_SIZE)
                .onSuccess { page ->
                    val merged = if (replaceExisting || messages.isEmpty()) {
                        page.messages
                    } else {
                        (page.messages + messages).distinctBy { it.id }.sortedByDescending { it.id }
                    }
                    messages = merged
                    nextSince = if (replaceExisting || !reset) {
                        page.nextSince ?: merged.lastOrNull()?.id
                    } else {
                        merged.lastOrNull()?.id
                    }
                    hasMore = if (reset && !replaceExisting && merged.size > page.messages.size) {
                        hasMore || page.hasMore
                    } else {
                        page.hasMore
                    }
                    loadWarning = page.warning?.let {
                        resources.getString(R.string.application_messages_load_failed_detail, it)
                    }
                    if (replaceExisting || (reset && listState.firstVisibleItemIndex == 0)) {
                        listState.scrollToItem(0)
                    }
                }
                .onFailure { error ->
                    loadError = error.message
                        ?.takeIf(String::isNotBlank)
                        ?.let { resources.getString(R.string.application_messages_load_failed_detail, it) }
                        ?: resources.getString(R.string.application_messages_load_failed)
                    if (reset && messages.isEmpty()) hasMore = false
                }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = e.message
                ?.takeIf(String::isNotBlank)
                ?.let { resources.getString(R.string.application_messages_load_failed_detail, it) }
                ?: resources.getString(R.string.application_messages_load_failed)
            if (reset && messages.isEmpty()) hasMore = false
        } finally {
            loading = false
            loadingOlder = false
        }
    }

    LaunchedEffect(appId) {
        try {
            // 1. 先读 SQLite 缓存首屏秒开，无需转圈等网络
            val cached = onLoadCachedPage(appId, null, APPLICATION_MESSAGES_PAGE_SIZE)
            if (cached.messages.isNotEmpty()) {
                messages = cached.messages
                nextSince = cached.nextSince
                hasMore = cached.hasMore
                initialLoadCompleted = true
            }
            // 2. 后台增量同步线上最新消息并写回 SQLite
            loadPage(reset = true, replaceExisting = false)
        } finally {
            initialLoadCompleted = true
        }
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            if (!hasMore || loading || loadError != null) return@derivedStateOf false
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf false
            lastVisible >= listState.layoutInfo.totalItemsCount - 4
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) loadPage(reset = false)
    }

    val requestRefresh: () -> Unit = {
        if (!loading && !refreshing) {
            scope.launch {
                refreshing = true
                try {
                    loadPage(reset = true, force = true, replaceExisting = true)
                } finally {
                    refreshing = false
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                GotifyTopBar(
                    title = appName,
                    largeTitle = true,
                    backdrop = backdrop,
                    scrollBehavior = scrollBehavior,
                    isScrolled = listState.canScrollBackward,
                    navigationIcon = {
                        TopBarIconButton(
                            onClick = onBack,
                            icon = MiuixIcons.Symbol.Back,
                            contentDescription = stringResource(R.string.navigate_back)
                        )
                    },
                    actions = {
                        TopBarIconButton(
                            onClick = { if (!clearing) openClearDialog() },
                            icon = MiuixIcons.Symbol.Delete,
                            contentDescription = stringResource(R.string.clear_application_messages)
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
                    refreshTexts = listOf(
                        stringResource(R.string.pull_to_refresh),
                        stringResource(R.string.release_to_refresh),
                        stringResource(R.string.refreshing),
                        stringResource(R.string.refresh_complete)
                    ),
                    refreshTextStyle = MiuixTheme.textStyles.footnote1.copy(
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .scrollEndHaptic(),
                        contentPadding = PaddingValues(
                            start = 12.dp,
                            end = 12.dp,
                            top = innerPadding.calculateTopPadding() + 12.dp,
                            bottom = innerPadding.calculateBottomPadding() + 16.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        overscrollEffect = null
                    ) {
                        if (messages.isEmpty()) {
                            item(key = "empty") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 56.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    if (!initialLoadCompleted || loading) {
                                        CircularProgressIndicator(size = 28.dp, strokeWidth = 3.dp)
                                    } else if (loadError != null || loadWarning != null) {
                                        Text(
                                            text = loadError ?: loadWarning.orEmpty(),
                                            style = MiuixTheme.textStyles.body2,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                        )
                                        TextButton(
                                            text = stringResource(R.string.retry),
                                            onClick = { scope.launch { loadPage(reset = true, force = true) } },
                                            colors = ButtonDefaults.textButtonColorsPrimary()
                                        )
                                    } else {
                                        Text(
                                            text = stringResource(R.string.application_messages_empty),
                                            style = MiuixTheme.textStyles.body2,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                        )
                                    }
                                }
                            }
                        }

                        items(messages, key = { it.id }) { message ->
                            MessageCard(
                                message = message,
                                appName = state.appName(message.appid),
                                appImage = state.apps[message.appid]?.image,
                                serverURL = state.config.serverURL,
                                sourceBadgeStyle = state.config.sourceBadgeStyle,
                                isUnread = state.isUnread(message),
                                selectionMode = false,
                                selected = false,
                                onClick = { onSelect(message) },
                                onLongPress = null,
                                modifier = Modifier.animateItem()
                            )
                        }

                        if (messages.isNotEmpty() && (loadError != null || loadWarning != null)) {
                            item(key = "load-error") {
                                ApplicationMessageLoadError(
                                    error = loadError ?: loadWarning.orEmpty(),
                                    onRetry = { scope.launch { loadPage(reset = true, force = true) } }
                                )
                            }
                        } else if (messages.isNotEmpty() && hasMore) {
                            item(key = "load-more") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (loadingOlder) {
                                        CircularProgressIndicator(size = 20.dp, strokeWidth = 2.dp)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val clearDialog = activeDialog as? ApplicationMessagesDialog.Clear
            GotifyDialog(
                show = dialogVisible && clearDialog != null,
                backdrop = backdrop,
                title = stringResource(R.string.clear_application_messages_title),
                summary = stringResource(R.string.clear_application_messages_summary, appName),
                onDismissRequest = closeDialog,
                onDismissFinished = { if (!dialogVisible) activeDialog = null }
            ) {
                GotifyDialogActions(
                    cancelText = stringResource(R.string.cancel),
                    confirmText = if (clearing) {
                        stringResource(R.string.clear_application_messages_in_progress)
                    } else {
                        stringResource(R.string.clear_messages_confirm)
                    },
                    onCancel = closeDialog,
                    onConfirm = {
                        if (!clearing) {
                            clearing = true
                            scope.launch {
                                val result = onClearMessages(appId)
                                clearing = false
                                result
                                    .onSuccess {
                                        messages = emptyList()
                                        nextSince = null
                                        hasMore = false
                                        loadError = null
                                        loadWarning = null
                                        dialogVisible = false
                                        onMessage(resources.getString(R.string.clear_application_messages_success))
                                    }
                                    .onFailure { error ->
                                        onMessage(
                                            resources.getString(
                                                R.string.clear_application_messages_failure,
                                                error.message ?: resources.getString(R.string.unknown_error)
                                            )
                                        )
                                    }
                            }
                        }
                    },
                    destructive = true,
                    confirmEnabled = !clearing
                )
            }
            DialogBackHandler(show = dialogVisible && !clearing, onDismiss = closeDialog)
        }
    }
}

@Composable
private fun ApplicationMessageLoadError(error: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = error,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.error
        )
        Spacer(Modifier.height(8.dp))
        TextButton(
            text = stringResource(R.string.retry),
            onClick = onRetry,
            colors = ButtonDefaults.textButtonColorsPrimary()
        )
    }
}
