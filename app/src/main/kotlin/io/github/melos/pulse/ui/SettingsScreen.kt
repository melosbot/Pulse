package io.github.melos.pulse.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import io.github.melos.pulse.R
import io.github.melos.pulse.data.AppConfig
import io.github.melos.pulse.data.ConnectionState
import io.github.melos.pulse.data.UiState
import io.github.melos.pulse.notify.FocusLog
import io.github.melos.pulse.notify.XiaomiFocus
import io.github.melos.pulse.ui.components.GotifyTopBar
import io.github.melos.pulse.ui.components.gotifyBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.heightIn
import io.github.melos.pulse.model.GotifyApplication
import io.github.melos.pulse.model.ServerInfo
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import io.github.melos.pulse.ui.components.DialogBackHandler
import io.github.melos.pulse.ui.components.GotifyDialog
import io.github.melos.pulse.ui.components.GotifyDialogActions
import top.yukonga.miuix.kmp.basic.Badge
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.glass.Hide
import top.yukonga.miuix.kmp.icon.glass.Show
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

private data class TestResult(val message: String, val success: Boolean)

private const val REPO_URL = "https://github.com/melosbot/Pulse"
private const val ISSUES_URL = "$REPO_URL/issues"

/**
 * 设置页：配置在最上面（最常改的就在手边），下面是通知 / 数据 / 外观 / 关于。
 *
 * 布局取舍：
 * - 卡片内不画分割线，靠留白分组（HyperOS 设置卡片的做法）
 * - 纯状态行用 [BasicComponent]，不带箭头；可跳转的才用 [ArrowPreference]
 * - 「测试 / 保存」常驻在页面底部并且并排：它们是一组动作，不该藏在滚动内容尽头
 * - 连接状态不做独立一行，而是配置卡片底部的一条状态带（圆点 + 文案），
 *   测试结果也刷在同一条带上——一个信息点只有一个位置
 */
// 地址 / Token 用带 value 的 TextField 重载：Miuix 的 state 版只提供 OutputTransformation
//（显示层掩码），没有 PasswordVisualTransformation 的安全语义（autofill、截屏保护），
// Miuix 官方的密码示例同样用 value 版
@Suppress("DEPRECATION")
@Composable
fun SettingsScreen(
    state: UiState,
    backdrop: LayerBackdrop?,
    bottomInset: Dp = 0.dp,
    onSave: (AppConfig) -> Unit,
    onExport: () -> Unit,
    onClearAllMessages: suspend () -> Result<Int>,
    onLoadServerInfo: suspend () -> Result<ServerInfo>,
    onSendTest: suspend (Long) -> Result<Long>,
    onTestConnection: suspend (String, String) -> Result<String>,
    onMessage: (String) -> Unit,
    /** 双击 tab/顶栏时由外壳递增；本页据此回到顶部 */
    scrollToTopSignal: Int = 0,
    onRequestScrollTop: () -> Unit = {},
) {
    val config = state.config
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val scrollState = rememberScrollState()
    // 双击底部 tab / 顶栏标题 → 回到顶部
    LaunchedEffect(scrollToTopSignal) {
        if (scrollToTopSignal > 0) scrollState.animateScrollTo(0)
    }
    // 大标题要跟滚动联动收起（玻璃带也靠 collapsedFraction 显形），所以接上 Miuix 的 scroll behavior
    val scrollBehavior = MiuixScrollBehavior()
    val isScrolled by remember { derivedStateOf { scrollState.value > 0 } }

    remember {
        FocusLog.traceMark("ui", "SettingsScreen 连接=${state.connection::class.simpleName} 主题=${state.config.themeMode}")
    }
    var serverURL by rememberSaveable(config.serverURL) { mutableStateOf(config.serverURL) }
    var token by rememberSaveable(config.clientToken) { mutableStateOf(config.clientToken) }
    var tokenVisible by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<TestResult?>(null) }
    var showClearAll by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var showTestSend by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var serverInfo by remember { mutableStateOf<ServerInfo?>(null) }
    var permissionGranted by remember { mutableStateOf(true) }
    var focusRegistered by remember { mutableStateOf(false) }
    var islandRegistered by remember { mutableStateOf(false) }
    var focusProtocol by remember { mutableStateOf(0) }

    // 服务器概览：连上就拉一次；刚保存/测试通过后靠 connection 变化再触发
    LaunchedEffect(state.connection, state.userName) {
        serverInfo = if (state.connection == ConnectionState.Connected) {
            withContext(Dispatchers.IO) { onLoadServerInfo() }.getOrNull()
        } else {
            null
        }
    }

    DialogBackHandler(show = showClearAll) { if (!clearing) showClearAll = false }
    DialogBackHandler(show = showTestSend) { if (!sending) showTestSend = false }

    // 系统能力探测会走 ContentProvider 与反射，放到 IO 线程，别拿主线程赌
    LaunchedEffect(state.connection) {
        withContext(Dispatchers.IO) {
            val granted = NotificationManagerCompat.from(context).areNotificationsEnabled()
            val focus = XiaomiFocus.status(context, forceRefresh = true)
            FocusLog.log(
                context,
                "设置页探测: canPromote=${XiaomiFocus.canPromote(context)} " +
                    "protocol=${focus.protocol} island=${focus.islandSupported} allowed=${focus.focusAllowed}"
            )
            withContext(Dispatchers.Main) {
                permissionGranted = granted
                focusRegistered = focus.focusAllowed
                islandRegistered = focus.islandSupported && focus.protocol >= 3
                focusProtocol = focus.protocol
            }
        }
    }

    val dirty = serverURL.trim() != config.serverURL || token.trim() != config.clientToken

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
        },
    ) { innerPadding ->
        // 外层不参与背景录制：玻璃动作条必须画在录制层之外，否则会采样到自己
        // （Miuix 的约定：采样面不能出现在它自己的 Backdrop 里，真机上会直接崩）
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
                            // nestedScroll 要在 verticalScroll 之外：滚动节点只向上层分发，
                            // 放里面顶栏收不到滚动事件，大标题不收起、玻璃带也不会显形
                            .nestedScroll(scrollBehavior.nestedScrollConnection)
                            .verticalScroll(scrollState)
                            .padding(top = innerPadding.calculateTopPadding())
                    ) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                            // 行自带 16dp 内边距，Card 不再加，否则状态行比输入框多缩进一层
                            insideMargin = PaddingValues(0.dp)
                        ) {
                            // 一条状态行说清「谁 · 哪个版本 · 通没通」，连上后自动刷新
                            BasicComponent(
                                title = "服务器",
                                summary = serverStatusLine(state, serverInfo)
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)
                            ) {
                            TextField(
                                value = serverURL,
                                onValueChange = { serverURL = it },
                                modifier = Modifier.fillMaxWidth(),
                                insideMargin = DpSize(14.dp, 14.dp),
                                label = "服务器地址",
                                useLabelAsPlaceholder = false,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Uri,
                                    imeAction = ImeAction.Next,
                                    autoCorrectEnabled = false
                                )
                            )
                            Spacer(Modifier.height(12.dp))
                            TextField(
                                value = token,
                                onValueChange = { token = it },
                                modifier = Modifier.fillMaxWidth(),
                                insideMargin = DpSize(14.dp, 14.dp),
                                label = "客户端 Token",
                                useLabelAsPlaceholder = false,
                                singleLine = true,
                                visualTransformation = if (tokenVisible) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                trailingIcon = if (token.isEmpty()) {
                                    null
                                } else {
                                    {
                                        IconButton(onClick = { tokenVisible = !tokenVisible }) {
                                            Icon(
                                                imageVector = if (tokenVisible) MiuixIcons.Glass.Hide else MiuixIcons.Glass.Show,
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
                                text = "在 Gotify 网页端的 CLIENTS 页创建，不是 App Token",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                            Spacer(Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Button(
                                    onClick = {
                                        testing = true
                                        testResult = null
                                        scope.launch {
                                            testResult = onTestConnection(serverURL, token).fold(
                                                onSuccess = { TestResult("连接正常 · $it", true) },
                                                onFailure = { TestResult(it.message ?: "连接失败", false) }
                                            )
                                            testing = false
                                        }
                                    },
                                    enabled = !testing && serverURL.isNotBlank() && token.isNotBlank(),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (testing) "测试中…" else "测试")
                                }
                                Button(
                                    onClick = {
                                        onSave(
                                            config.copy(
                                                serverURL = serverURL.trim(),
                                                clientToken = token.trim()
                                            )
                                        )
                                        testResult = null
                                    },
                                    enabled = dirty,
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColorsPrimary()
                                ) {
                                    Text("保存")
                                }
                            }
                            // 状态文字直接挂在按钮下面：连上/失败只有一个位置说同一件事
                            val result = when {
                                testing -> TestResult("正在测试连接…", true)
                                else -> testResult
                            }
                            result?.let {
                                Text(
                                    text = it.message,
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = if (it.success) {
                                        GotifyThemeTokens.colors.statusConnected
                                    } else {
                                        MiuixTheme.colorScheme.error
                                    },
                                    modifier = Modifier.padding(top = 10.dp)
                                )
                            }
                            }
                        }

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                        ) {
                            SwitchPreference(
                                title = "开启应用订阅通知",
                                checked = config.notificationsEnabled,
                                onCheckedChange = { onSave(config.copy(notificationsEnabled = it)) }
                            )
                            SwitchPreference(
                                title = "通知声音",
                                checked = config.soundEnabled,
                                onCheckedChange = { onSave(config.copy(soundEnabled = it)) },
                                enabled = config.notificationsEnabled
                            )
                            ArrowPreference(
                                title = "通知权限设置",
                                summary = if (permissionGranted) "已开启" else "未开启，点击前往系统设置",
                                onClick = { context.openAppNotificationSettings() }
                            )
                            BasicComponent(
                                title = "焦点通知",
                                summary = if (focusRegistered) {
                                    "已注册：验证码会带绿色高亮、复制按钮与浮窗"
                                } else {
                                    "未注册：验证码按普通通知显示"
                                },
                                endActions = if (focusRegistered) {
                                    null
                                } else {
                                    {
                                        TextButton(
                                            text = "去开启",
                                            onClick = { context.openPromotedNotificationSettings() },
                                            minWidth = 0.dp,
                                            colors = ButtonDefaults.textButtonColorsPrimary()
                                        )
                                    }
                                }
                            )
                            BasicComponent(
                                title = "超级岛",
                                summary = if (islandRegistered) {
                                    "已注册：验证码可上岛（协议 $focusProtocol）"
                                } else {
                                    "未注册：只有焦点通知浮窗，不会进岛"
                                }
                            )
                            ArrowPreference(
                                title = "发送测试通知",
                                summary = "验证 推送 → 通知 → 上岛 全链路",
                                onClick = { if (state.apps.isNotEmpty()) showTestSend = true }
                            )
                        }

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                        ) {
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
                                onClick = { showClearAll = true }
                            )
                        }

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                        ) {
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
            ClearAllDialog(
                show = showClearAll,
                backdrop = backdrop,
                clearing = clearing,
                count = state.messages.size,
                onDismiss = { if (!clearing) showClearAll = false },
                onConfirm = {
                    clearing = true
                    scope.launch {
                        onClearAllMessages()
                            .onSuccess { onMessage("已清空 $it 条消息") }
                            .onFailure { onMessage("清空失败：${it.message}") }
                        clearing = false
                        showClearAll = false
                    }
                }
            )
            TestSendDialog(
                show = showTestSend,
                backdrop = backdrop,
                apps = state.apps.values.sortedBy { it.name.lowercase() },
                sending = sending,
                onDismiss = { if (!sending) showTestSend = false },
                onSend = { appId ->
                    sending = true
                    scope.launch {
                        onSendTest(appId)
                            .onSuccess { onMessage("已发送测试通知") }
                            .onFailure { onMessage("发送失败：${it.message}") }
                        sending = false
                        showTestSend = false
                    }
                }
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
    onConfirm: () -> Unit
) {
    GotifyDialog(
        show = show,
        backdrop = backdrop,
        title = "清空全部消息？",
        summary = "服务器上的消息会全部删除（本机 $count 条一起清掉），且不可恢复。",
        onDismissRequest = onDismiss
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
private fun TestSendDialog(
    show: Boolean,
    backdrop: LayerBackdrop?,
    apps: List<GotifyApplication>,
    sending: Boolean,
    onDismiss: () -> Unit,
    onSend: (Long) -> Unit
) {
    var selectedAppId by rememberSaveable(show) { mutableStateOf(apps.firstOrNull()?.id) }
    GotifyDialog(
        show = show,
        backdrop = backdrop,
        title = "发送测试通知",
        summary = "以所选应用的身份发一条消息",
        onDismissRequest = onDismiss
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (apps.isEmpty()) {
                Text(
                    text = "还没有应用。先去「应用」页新建一个，再用它发测试通知。",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    apps.forEach { app ->
                        RadioButtonPreference(
                            title = app.name,
                            summary = app.description.takeIf { it.isNotBlank() },
                            selected = selectedAppId == app.id,
                            onClick = { selectedAppId = app.id }
                        )
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            GotifyDialogActions(
                cancelText = "取消",
                confirmText = if (sending) "发送中…" else "发送",
                confirmEnabled = !sending && selectedAppId != null,
                onCancel = onDismiss,
                onConfirm = { selectedAppId?.let(onSend) }
            )
        }
    }
}


internal fun appVersion(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName
}.getOrNull() ?: "2.0.2"

private fun Context.openAppNotificationSettings() {
    runCatching {
        startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        runCatching {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData("package:$packageName".toUri())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}

/**
 * 打开「实时通知」权限页。这个 Action 在 android.jar 里没有常量，
 * 依次退到应用通知设置、应用详情页，避免在个别 ROM 上点了没反应。
 */
private fun Context.openPromotedNotificationSettings() {
    runCatching {
        startActivity(
            Intent("android.settings.MANAGE_APP_PROMOTED_NOTIFICATIONS")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        openAppNotificationSettings()
    }
}

/** 服务器状态一句话：<用户名> · v<版本> · <连接状态>（缺哪段就跳过，不留空档） */
private fun serverStatusLine(state: UiState, info: ServerInfo?): String {
    val parts = buildList {
        state.userName?.takeIf { it.isNotBlank() }?.let { add(it) }
        info?.version?.takeIf { it.isNotBlank() }?.let { add("v$it") }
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
