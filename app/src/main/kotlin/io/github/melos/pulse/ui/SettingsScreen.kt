package io.github.melos.pulse.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.melos.pulse.R
import io.github.melos.pulse.data.AppConfig
import io.github.melos.pulse.data.ConnectionState
import io.github.melos.pulse.data.ServerProfile
import io.github.melos.pulse.data.UiState
import io.github.melos.pulse.data.normalizeServerUrl
import io.github.melos.pulse.model.ServerInfo
import io.github.melos.pulse.notify.FocusLog
import io.github.melos.pulse.notify.XiaomiFocus
import io.github.melos.pulse.ui.components.DialogBackHandler
import io.github.melos.pulse.ui.components.GlassActionIconButton
import io.github.melos.pulse.ui.components.GotifyBottomSheet
import io.github.melos.pulse.ui.components.GotifyDialog
import io.github.melos.pulse.ui.components.GotifyDialogActions
import io.github.melos.pulse.ui.components.GotifyDialogTextField
import io.github.melos.pulse.ui.components.GotifyDropdownPreference
import io.github.melos.pulse.ui.components.GotifySheetActionButton
import io.github.melos.pulse.ui.components.GotifySheetCard
import io.github.melos.pulse.ui.components.GotifySheetCloseButton
import io.github.melos.pulse.ui.components.GotifySheetConfirmButton
import io.github.melos.pulse.ui.components.GotifySheetTextField
import io.github.melos.pulse.ui.components.GotifyTopBar
import io.github.melos.pulse.ui.components.gotifyBackdrop
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.NumberPicker
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.Hide
import top.yukonga.miuix.kmp.icon.symbol.Show
import top.yukonga.miuix.kmp.symbol.SymbolWeights
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

private data class TestResult(val message: String, val success: Boolean)

private sealed interface SettingsOverlay {
    data class ServerEditor(val server: ServerProfile?) : SettingsOverlay
    data object ClearAll : SettingsOverlay
    data class DeleteServer(val server: ServerProfile) : SettingsOverlay
    data class QuietTime(val isStart: Boolean) : SettingsOverlay
}

private const val REPO_URL = "https://github.com/melosbot/Pulse"
private const val ISSUES_URL = "$REPO_URL/issues"

/**
 * 设置页：每个卡片外均配 Miuix [SmallTitle]，分组为 服务器 / 通知 / 外观 / 数据 / 关于。
 *
 * 布局取舍：
 * - 卡片内不画分割线，靠 `SmallTitle` + `Card(12.dp)` 分组（HyperOS / Miuix guidelines）
 * - 服务器采用「服务器列表 + Miuix Glass Half BottomSheet 编辑器」，选中项以主色标题标识
 * - 通知卡片保持克制：声音与震动交给系统通知渠道设置，焦点通知与超级岛仅展示注册状态，
 *   点击「发送测试通知」直接回桌面并在后台发送含验证码的测试消息便于上岛
 */
@Composable
fun SettingsScreen(
    state: UiState,
    backdrop: LayerBackdrop?,
    bottomInset: Dp = 0.dp,
    onSave: (AppConfig) -> Unit,
    onOpenThemeSettings: () -> Unit,
    onExport: () -> Unit,
    onClearAllMessages: suspend () -> Result<Int>,
    @Suppress("UNUSED_PARAMETER") onLoadServerInfo: suspend () -> Result<ServerInfo>,
    onSendTest: suspend (Long) -> Result<Long>,
    onTestConnection: suspend (String, String) -> Result<String>,
    onMessage: (String) -> Unit,
    /** 双击 tab/顶栏时由外壳递增；本页据此回到顶部 */
    scrollToTopSignal: Int = 0,
    onRequestScrollTop: () -> Unit = {},
) {
    val config = state.config
    val context = LocalContext.current
    val resources by rememberUpdatedState(LocalResources.current)
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val is24Hour = remember(context) { DateFormat.is24HourFormat(context) }
    val scrollState = rememberScrollState()
    LaunchedEffect(scrollToTopSignal) {
        if (scrollToTopSignal > 0) scrollState.animateScrollTo(0)
    }
    val scrollBehavior = MiuixScrollBehavior()
    val isScrolled by remember { derivedStateOf { scrollState.value > 0 } }

    remember {
        FocusLog.traceMark("ui", "SettingsScreen 连接=${state.connection::class.simpleName} 主题=${state.config.themeMode}")
    }

    var permissionGranted by remember { mutableStateOf(true) }
    var ignoringBatteryOptimization by remember { mutableStateOf(false) }
    var focusRegistered by remember { mutableStateOf(false) }
    var islandRegistered by remember { mutableStateOf(false) }
    var focusProtocol by remember { mutableIntStateOf(0) }
    var resumeTick by remember { mutableIntStateOf(0) }

    // guideline：页内所有弹层（BottomSheet 与 Dialog）统一由 1 个活跃身份 + 可见性 + 会话令牌管理
    var activeOverlay by remember { mutableStateOf<SettingsOverlay?>(null) }
    var overlayVisible by remember { mutableStateOf(false) }
    var overlaySession by remember { mutableIntStateOf(0) }
    var pendingOverlay by remember { mutableStateOf<SettingsOverlay?>(null) }
    var clearing by remember { mutableStateOf(false) }
    val openOverlay: (SettingsOverlay) -> Unit = { target ->
        overlaySession++
        pendingOverlay = null
        activeOverlay = target
        overlayVisible = true
    }
    val closeOverlay: () -> Unit = {
        if (!clearing) overlayVisible = false
    }
    val finishOverlaySession: (Int) -> Unit = { session ->
        if (!overlayVisible && overlaySession == session) {
            val next = pendingOverlay
            pendingOverlay = null
            if (next != null) {
                overlaySession++
                activeOverlay = next
                overlayVisible = true
            } else {
                activeOverlay = null
            }
        }
    }

    // 从系统通知/电池优化页返回后自动刷新状态
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 系统能力探测会走 ContentProvider 与反射，放到 IO 线程
    LaunchedEffect(state.connection, resumeTick) {
        withContext(Dispatchers.IO) {
            val granted = NotificationManagerCompat.from(context).areNotificationsEnabled()
            val batteryIgnored = context.isIgnoringBatteryOptimizationsCompat()
            val focus = XiaomiFocus.status(context, forceRefresh = true)
            FocusLog.log(
                context,
                "设置页探测: canPromote=${XiaomiFocus.canPromote(context)} " +
                    "protocol=${focus.protocol} island=${focus.islandSupported} allowed=${focus.focusAllowed} " +
                    "batteryIgnored=$batteryIgnored"
            )
            withContext(Dispatchers.Main) {
                permissionGranted = granted
                ignoringBatteryOptimization = batteryIgnored
                focusRegistered = focus.focusAllowed
                islandRegistered = focus.islandSupported && focus.protocol >= 3
                focusProtocol = focus.protocol
            }
        }
    }

    // 对话框沿用项目约定接管返回键；BottomSheet 交由 Miuix 原生预测式返回处理，不额外拦截
    val isDialogOverlay = activeOverlay != null && activeOverlay !is SettingsOverlay.ServerEditor
    DialogBackHandler(show = overlayVisible && isDialogOverlay) { closeOverlay() }

    val activeServer = config.activeServer
    val badgeLabels = listOf(
        stringResource(R.string.settings_source_badge_text),
        stringResource(R.string.settings_source_badge_icon)
    )
    val badgeIndex = if (config.sourceBadgeStyle == AppConfig.SOURCE_BADGE_ICON) 1 else 0
    val themeSummary = themeSummaryText(config)

    Scaffold(
        topBar = {
            GotifyTopBar(
                title = "设置",
                backdrop = backdrop,
                largeTitle = true,
                scrollBehavior = scrollBehavior,
                isScrolled = isScrolled,
                onDoubleTap = onRequestScrollTop
            )
        }
    ) { innerPadding ->
        // 外层不参与背景录制：弹窗 / 底部弹层必须画在录制层之外，避免采样反馈环
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .gotifyBackdrop(backdrop)
                    .background(MiuixTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding()
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .consumeWindowInsets(innerPadding)
                            .scrollEndHaptic()
                            .nestedScroll(scrollBehavior.nestedScrollConnection)
                            .verticalScroll(scrollState)
                            .padding(top = innerPadding.calculateTopPadding())
                    ) {
                        // 1. 服务器
                        SmallTitle(text = stringResource(R.string.settings_section_server))
                        SettingsCard {
                            config.servers.forEach { server ->
                                val isActive = server.id == activeServer?.id
                                ServerProfileRow(
                                    server = server,
                                    active = isActive,
                                    statusSuffix = if (isActive) serverStatusLine(state) else null,
                                    onSelect = {
                                        if (!isActive) {
                                            onSave(config.withActiveServer(server.id))
                                        }
                                    },
                                    onEdit = {
                                        openOverlay(SettingsOverlay.ServerEditor(server))
                                    },
                                    onLongClick = {
                                        openOverlay(SettingsOverlay.DeleteServer(server))
                                    }
                                )
                            }
                            ArrowPreference(
                                title = stringResource(R.string.server_add),
                                summary = if (config.servers.isEmpty()) {
                                    stringResource(R.string.server_add_empty_summary)
                                } else {
                                    null
                                },
                                onClick = {
                                    openOverlay(SettingsOverlay.ServerEditor(null))
                                }
                            )
                        }

                        // 2. 通知
                        SmallTitle(text = stringResource(R.string.settings_section_notifications))
                        SettingsCard {
                            SwitchPreference(
                                title = stringResource(R.string.settings_notifications_enable_title),
                                summary = stringResource(R.string.settings_notifications_enable_summary),
                                checked = config.notificationsEnabled,
                                onCheckedChange = { onSave(config.copy(notificationsEnabled = it)) }
                            )
                            SwitchPreference(
                                title = stringResource(R.string.settings_quiet_hours_title),
                                summary = if (config.quietHoursEnabled && config.notificationsEnabled) {
                                    stringResource(
                                        R.string.settings_quiet_hours_summary_on,
                                        formatMinutes(config.quietStartMinutes, is24Hour),
                                        formatMinutes(config.quietEndMinutes, is24Hour)
                                    )
                                } else {
                                    stringResource(R.string.settings_quiet_hours_summary_off)
                                },
                                checked = config.quietHoursEnabled,
                                onCheckedChange = { onSave(config.copy(quietHoursEnabled = it)) },
                                enabled = config.notificationsEnabled
                            )
                            AnimatedVisibility(
                                visible = config.quietHoursEnabled && config.notificationsEnabled,
                                enter = fadeIn(tween(200)) + expandVertically(tween(240)),
                                exit = fadeOut(tween(150)) + shrinkVertically(tween(200))
                            ) {
                                Column {
                                    ArrowPreference(
                                        title = stringResource(R.string.settings_quiet_hours_start),
                                        summary = formatMinutes(config.quietStartMinutes, is24Hour),
                                        onClick = { openOverlay(SettingsOverlay.QuietTime(isStart = true)) }
                                    )
                                    ArrowPreference(
                                        title = stringResource(R.string.settings_quiet_hours_end),
                                        summary = formatMinutes(config.quietEndMinutes, is24Hour),
                                        onClick = { openOverlay(SettingsOverlay.QuietTime(isStart = false)) }
                                    )
                                }
                            }
                            ArrowPreference(
                                title = stringResource(R.string.settings_notification_channels_title),
                                summary = stringResource(
                                    if (permissionGranted) {
                                        R.string.settings_notification_channels_granted
                                    } else {
                                        R.string.settings_notification_channels_denied
                                    }
                                ),
                                onClick = { context.openAppNotificationSettings() }
                            )
                            ArrowPreference(
                                title = stringResource(R.string.settings_battery_optimization_title),
                                summary = stringResource(
                                    if (ignoringBatteryOptimization) {
                                        R.string.settings_battery_optimization_ignored
                                    } else {
                                        R.string.settings_battery_optimization_restricted
                                    }
                                ),
                                onClick = { context.openBatteryOptimizationSettings() }
                            )
                            val focusStatus = stringResource(
                                if (focusRegistered) {
                                    R.string.settings_status_registered
                                } else {
                                    R.string.settings_status_unregistered
                                }
                            )
                            val islandStatus = if (islandRegistered) {
                                stringResource(R.string.settings_island_registered_protocol, focusProtocol)
                            } else {
                                stringResource(R.string.settings_status_unregistered)
                            }
                            BasicComponent(
                                title = stringResource(R.string.settings_focus_island_title),
                                summary = stringResource(
                                    R.string.settings_focus_island_summary,
                                    focusStatus,
                                    islandStatus
                                )
                            )
                            ArrowPreference(
                                title = stringResource(R.string.settings_send_test_title),
                                summary = stringResource(R.string.settings_send_test_summary),
                                onClick = {
                                    val targetApp = state.apps.values
                                        .sortedWith(compareBy({ it.sortKey }, { it.id }))
                                        .firstOrNull()
                                    if (state.connection != ConnectionState.Connected || targetApp == null) {
                                        onMessage(resources.getString(R.string.settings_send_test_requires_connection))
                                    } else {
                                        scope.launch {
                                            onSendTest(targetApp.id)
                                        }
                                    }
                                }
                            )
                        }

                        // 3. 外观
                        SmallTitle(text = stringResource(R.string.settings_section_appearance))
                        SettingsCard {
                            ArrowPreference(
                                title = stringResource(R.string.settings_theme_title),
                                summary = themeSummary,
                                onClick = onOpenThemeSettings
                            )
                            GotifyDropdownPreference(
                                title = stringResource(R.string.settings_source_badge_title),
                                summary = stringResource(R.string.settings_source_badge_summary),
                                items = badgeLabels,
                                selectedIndex = badgeIndex,
                                backdrop = backdrop,
                                onSelectedIndexChange = { idx ->
                                    val style = if (idx == 1) {
                                        AppConfig.SOURCE_BADGE_ICON
                                    } else {
                                        AppConfig.SOURCE_BADGE_TEXT
                                    }
                                    if (style != config.sourceBadgeStyle) {
                                        onSave(config.copy(sourceBadgeStyle = style))
                                    }
                                }
                            )
                        }

                        // 4. 数据
                        SmallTitle(text = stringResource(R.string.settings_section_data))
                        SettingsCard {
                            BasicComponent(
                                title = "已缓存消息",
                                summary = "${state.totalMessages} 条（本地 SQLite，滑动无上限）"
                            )
                            ArrowPreference(
                                title = "导出消息",
                                summary = "把库里全部消息导出成 txt，存到「下载」",
                                onClick = onExport
                            )
                            ArrowPreference(
                                title = "清空全部消息",
                                summary = "服务器与本机一起清空，不可恢复",
                                onClick = { openOverlay(SettingsOverlay.ClearAll) }
                            )
                        }

                        // 5. 关于
                        SmallTitle(text = stringResource(R.string.settings_section_about))
                        SettingsCard {
                            BasicComponent(
                                title = "当前版本",
                                summary = "v${appVersion(context)}"
                            )
                            ArrowPreference(
                                title = "项目源码",
                                summary = "github.com/melosbot/Pulse",
                                onClick = { runCatching { uriHandler.openUri(REPO_URL) } }
                            )
                            ArrowPreference(
                                title = "问题反馈",
                                onClick = { runCatching { uriHandler.openUri(ISSUES_URL) } }
                            )
                        }

                        // 底部让位放在滚动内容里：内容才能从玻璃 tab 栏下面滚过
                        Spacer(Modifier.height(innerPadding.calculateBottomPadding() + bottomInset + 12.dp))
                    }
                }
            }

            val sessionToken = overlaySession
            val serverEditorOverlay = activeOverlay as? SettingsOverlay.ServerEditor
            ServerEditorSheet(
                show = overlayVisible && serverEditorOverlay != null,
                backdrop = backdrop,
                initialServer = serverEditorOverlay?.server,
                onDismiss = closeOverlay,
                onDismissFinished = { finishOverlaySession(sessionToken) },
                onTestConnection = onTestConnection,
                onSave = { profile ->
                    overlayVisible = false
                    onSave(config.withServerSaved(profile, activate = true))
                },
                onDelete = serverEditorOverlay?.server?.let { server ->
                    {
                        pendingOverlay = SettingsOverlay.DeleteServer(server)
                        overlayVisible = false
                    }
                }
            )

            val clearDialog = activeOverlay as? SettingsOverlay.ClearAll
            ClearAllDialog(
                show = overlayVisible && clearDialog != null,
                backdrop = backdrop,
                clearing = clearing,
                count = state.totalMessages,
                onDismiss = closeOverlay,
                onDismissFinished = { finishOverlaySession(sessionToken) },
                onConfirm = {
                    clearing = true
                    scope.launch {
                        onClearAllMessages()
                            .onSuccess { onMessage("已清空 $it 条消息") }
                            .onFailure { onMessage("清空失败：${it.message}") }
                        clearing = false
                        overlayVisible = false
                    }
                }
            )

            val deleteServerDialog = activeOverlay as? SettingsOverlay.DeleteServer
            DeleteServerDialog(
                show = overlayVisible && deleteServerDialog != null,
                backdrop = backdrop,
                serverLabel = deleteServerDialog?.server?.displayLabel().orEmpty(),
                onDismiss = closeOverlay,
                onDismissFinished = { finishOverlaySession(sessionToken) },
                onConfirm = {
                    deleteServerDialog?.server?.id?.let { id ->
                        onSave(config.withServerDeleted(id))
                    }
                    overlayVisible = false
                }
            )

            val quietTimeDialog = activeOverlay as? SettingsOverlay.QuietTime
            QuietTimePickerDialog(
                show = overlayVisible && quietTimeDialog != null,
                backdrop = backdrop,
                isStart = quietTimeDialog?.isStart ?: true,
                initialMinutes = if (quietTimeDialog?.isStart != false) {
                    config.quietStartMinutes
                } else {
                    config.quietEndMinutes
                },
                onDismiss = closeOverlay,
                onDismissFinished = { finishOverlaySession(sessionToken) },
                onConfirm = { pickedMinutes ->
                    val updated = if (quietTimeDialog?.isStart != false) {
                        config.copy(quietStartMinutes = pickedMinutes)
                    } else {
                        config.copy(quietEndMinutes = pickedMinutes)
                    }
                    onSave(updated)
                    overlayVisible = false
                }
            )
        }
    }
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
        content = { content() }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ServerProfileRow(
    server: ServerProfile,
    active: Boolean,
    statusSuffix: String?,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onLongClick: () -> Unit
) {
    val summary = remember(server.serverURL, statusSuffix) {
        val url = server.normalizedUrl()
        if (statusSuffix.isNullOrBlank()) url else "$url · $statusSuffix"
    }
    BasicComponent(
        modifier = Modifier.combinedClickable(
            onClick = onSelect,
            onLongClick = onLongClick
        ),
        endActions = {
            GlassActionIconButton(
                icon = MiuixIcons.Symbol.Edit,
                contentDescription = stringResource(R.string.server_edit),
                onClick = onEdit
            )
        }
    ) {
        Text(
            text = server.displayLabel(),
            style = MiuixTheme.textStyles.body1,
            fontWeight = FontWeight.Medium,
            color = if (active) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = summary,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 服务器编辑弹层：对照 Miuix `GlassHalfBottomSheetDemo` 结构：
 * 顶栏左关闭 (`Close`) + 右确认 (`Ok`) 玻璃图标按钮，主体采用 `GlassTextField` + `GlassCard` + `GlassDialogButton`。
 * 名称与地址使用 Miuix 规范的 `TextFieldState` 重载；Token 保留 `value` 重载以维持 `PasswordVisualTransformation` 安全语义。
 */
@Suppress("DEPRECATION")
@Composable
private fun ServerEditorSheet(
    show: Boolean,
    backdrop: LayerBackdrop?,
    initialServer: ServerProfile?,
    onDismiss: () -> Unit,
    onDismissFinished: () -> Unit,
    onTestConnection: suspend (String, String) -> Result<String>,
    onSave: (ServerProfile) -> Unit,
    onDelete: (() -> Unit)?
) {
    val scope = rememberCoroutineScope()
    val resources by rememberUpdatedState(LocalResources.current)
    val nameState = rememberTextFieldState()
    val urlState = rememberTextFieldState()
    var token by remember { mutableStateOf("") }
    var tokenVisible by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<TestResult?>(null) }

    LaunchedEffect(show, initialServer) {
        if (show) {
            nameState.setTextAndPlaceCursorAtEnd(initialServer?.name.orEmpty())
            urlState.setTextAndPlaceCursorAtEnd(initialServer?.serverURL.orEmpty())
            token = initialServer?.clientToken.orEmpty()
            tokenVisible = false
            testing = false
            testResult = null
        }
    }

    val normalizedUrl = normalizeServerUrl(urlState.text.toString())
    val canSubmit = normalizedUrl.isNotBlank() && token.isNotBlank()
    val submitServer: () -> Unit = {
        if (canSubmit && !testing) {
            onSave(
                ServerProfile(
                    id = initialServer?.id ?: UUID.randomUUID().toString(),
                    name = nameState.text.toString().trim(),
                    serverURL = normalizedUrl,
                    clientToken = token.trim()
                )
            )
        }
    }

    GotifyBottomSheet(
        show = show,
        backdrop = backdrop,
        title = stringResource(
            if (initialServer == null) R.string.server_add else R.string.server_edit
        ),
        startAction = {
            GotifySheetCloseButton(
                contentDescription = stringResource(R.string.close),
                onClick = onDismiss
            )
        },
        endAction = {
            GotifySheetConfirmButton(
                contentDescription = stringResource(R.string.server_save_and_connect),
                enabled = canSubmit && !testing,
                onClick = submitServer
            )
        },
        onDismissRequest = onDismiss,
        onDismissFinished = onDismissFinished
    ) { headerPadding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(headerPadding)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GotifyDialogTextField(
                state = nameState,
                label = stringResource(R.string.server_name_hint),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
            )
            GotifyDialogTextField(
                state = urlState,
                label = stringResource(R.string.server_url_hint),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next,
                    autoCorrectEnabled = false
                )
            )
            GotifySheetTextField(
                value = token,
                onValueChange = { token = it },
                label = stringResource(R.string.server_token_hint),
                visualTransformation = if (tokenVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done
                ),
                trailingIcon = if (token.isEmpty()) {
                    null
                } else {
                    {
                        IconButton(onClick = { tokenVisible = !tokenVisible }) {
                            Icon(
                                painter = rememberSymbolPainter(
                                    if (tokenVisible) MiuixIcons.Symbol.Hide else MiuixIcons.Symbol.Show,
                                    weight = SymbolWeights.Regular
                                ),
                                contentDescription = stringResource(
                                    if (tokenVisible) R.string.hide_client_token else R.string.show_client_token
                                ),
                                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            )
            Text(
                text = stringResource(R.string.server_token_helper),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 4.dp)
            )

            GotifySheetCard {
                val summaryText = when {
                    testing -> stringResource(R.string.server_testing_connection)
                    testResult != null -> testResult!!.message
                    else -> stringResource(R.string.server_test_connection_summary)
                }
                val summaryColor = when {
                    testing -> MiuixTheme.colorScheme.onSurfaceVariantSummary
                    testResult?.success == true -> GotifyThemeTokens.colors.statusConnected
                    testResult?.success == false -> MiuixTheme.colorScheme.error
                    else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
                }
                BasicComponent(
                    title = stringResource(R.string.server_test_connection),
                    summary = summaryText,
                    summaryColor = BasicComponentDefaults.summaryColor(color = summaryColor),
                    enabled = canSubmit && !testing,
                    onClick = {
                        if (!canSubmit || testing) return@BasicComponent
                        testing = true
                        testResult = null
                        scope.launch {
                            testResult = onTestConnection(normalizedUrl, token.trim()).fold(
                                onSuccess = {
                                    TestResult(
                                        resources.getString(R.string.server_test_connected, it),
                                        true
                                    )
                                },
                                onFailure = {
                                    TestResult(
                                        it.message ?: resources.getString(R.string.server_test_failed),
                                        false
                                    )
                                }
                            )
                            testing = false
                        }
                    }
                )
            }

            if (onDelete != null) {
                GotifySheetActionButton(
                    text = stringResource(R.string.server_delete),
                    onClick = onDelete,
                    role = GlassDialogButtonRole.Destructive,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun DeleteServerDialog(
    show: Boolean,
    backdrop: LayerBackdrop?,
    serverLabel: String,
    onDismiss: () -> Unit,
    onDismissFinished: () -> Unit,
    onConfirm: () -> Unit
) {
    GotifyDialog(
        show = show,
        backdrop = backdrop,
        title = stringResource(R.string.server_delete_title),
        summary = stringResource(R.string.server_delete_message, serverLabel),
        onDismissRequest = onDismiss,
        onDismissFinished = onDismissFinished
    ) {
        GotifyDialogActions(
            cancelText = stringResource(R.string.cancel),
            confirmText = stringResource(R.string.server_delete),
            destructive = true,
            onCancel = onDismiss,
            onConfirm = onConfirm
        )
    }
}

@Composable
private fun QuietTimePickerDialog(
    show: Boolean,
    backdrop: LayerBackdrop?,
    isStart: Boolean,
    initialMinutes: Int,
    onDismiss: () -> Unit,
    onDismissFinished: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var hour by remember(show, initialMinutes) { mutableIntStateOf((initialMinutes / 60).coerceIn(0, 23)) }
    var minute by remember(show, initialMinutes) { mutableIntStateOf((initialMinutes % 60).coerceIn(0, 59)) }

    GotifyDialog(
        show = show,
        backdrop = backdrop,
        title = stringResource(
            if (isStart) R.string.settings_quiet_hours_start_dialog
            else R.string.settings_quiet_hours_end_dialog
        ),
        onDismissRequest = onDismiss,
        onDismissFinished = onDismissFinished
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                NumberPicker(
                    value = hour,
                    onValueChange = { hour = it },
                    range = 0..23,
                    label = { it.toString().padStart(2, '0') },
                    visibleItemCount = 3,
                    wrapAround = true,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = ":",
                    style = MiuixTheme.textStyles.title2,
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.onSurface
                )
                NumberPicker(
                    value = minute,
                    onValueChange = { minute = it },
                    range = 0..59,
                    label = { it.toString().padStart(2, '0') },
                    visibleItemCount = 3,
                    wrapAround = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(16.dp))
            GotifyDialogActions(
                cancelText = stringResource(R.string.cancel),
                confirmText = stringResource(R.string.confirm),
                onCancel = onDismiss,
                onConfirm = { onConfirm(hour * 60 + minute) }
            )
        }
    }
}

@Composable
private fun ClearAllDialog(
    show: Boolean,
    backdrop: LayerBackdrop?,
    clearing: Boolean,
    count: Int,
    onDismiss: () -> Unit,
    onDismissFinished: () -> Unit,
    onConfirm: () -> Unit
) {
    GotifyDialog(
        show = show,
        backdrop = backdrop,
        title = "清空全部消息？",
        summary = "服务器上的消息会全部删除（本机 $count 条一起清掉），且不可恢复。",
        onDismissRequest = onDismiss,
        onDismissFinished = onDismissFinished
    ) {
        GotifyDialogActions(
            cancelText = "取消",
            confirmText = if (clearing) "清空中…" else "清空",
            destructive = true,
            confirmEnabled = !clearing,
            onCancel = onDismiss,
            onConfirm = onConfirm
        )
    }
}

@Composable
private fun themeSummaryText(config: AppConfig): String {
    val modeLabel = when (config.themeMode) {
        AppConfig.THEME_LIGHT -> stringResource(R.string.theme_mode_light)
        AppConfig.THEME_DARK -> stringResource(R.string.theme_mode_dark)
        else -> stringResource(R.string.theme_mode_system)
    }
    return if (config.dynamicColorEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        "$modeLabel · ${stringResource(R.string.settings_dynamic_color_title)}"
    } else {
        modeLabel
    }
}

internal fun formatMinutes(minutes: Int, is24Hour: Boolean): String {
    val clamped = minutes.coerceIn(0, 24 * 60 - 1)
    return LocalTime.of(clamped / 60, clamped % 60)
        .format(DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h:mm a"))
}

internal fun appVersion(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName
}.getOrNull() ?: "2.0.2"

private fun Context.isIgnoringBatteryOptimizationsCompat(): Boolean {
    val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
    return runCatching { pm.isIgnoringBatteryOptimizations(packageName) }.getOrDefault(false)
}

private fun Context.openAppDetailsSettings() {
    runCatching {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData("package:$packageName".toUri())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

private fun Context.openAppNotificationSettings() {
    runCatching {
        startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        openAppDetailsSettings()
    }
}

private fun Context.openBatteryOptimizationSettings() {
    runCatching {
        startActivity(
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        openAppDetailsSettings()
    }
}

/** 服务器状态一句话：<用户名> · <连接状态>（不展示版本号，缺段自动跳过） */
internal fun serverStatusLine(state: UiState): String {
    val parts = buildList {
        state.userName?.takeIf { it.isNotBlank() }?.let { add(it) }
        add(
            when (state.connection) {
                ConnectionState.Checking -> "连接中…"
                is ConnectionState.Unconfigured -> "未配置"
                ConnectionState.Connected -> "已连接"
                is ConnectionState.Reconnecting -> "重连中"
                is ConnectionState.Failed -> "连接失败"
            }
        )
    }
    return parts.joinToString(" · ")
}
