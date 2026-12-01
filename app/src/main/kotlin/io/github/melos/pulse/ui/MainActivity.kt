package io.github.melos.pulse.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.melos.pulse.data.AppConfig
import io.github.melos.pulse.data.ConnectionState
import io.github.melos.pulse.data.MessageExporter
import io.github.melos.pulse.gotifyApp
import io.github.melos.pulse.model.GotifyMessage
import io.github.melos.pulse.notify.FocusLog
import io.github.melos.pulse.ui.components.LocalIsTopRoute
import io.github.melos.pulse.ui.components.rememberGotifyBackdrop
import io.github.melos.pulse.service.WebSocketService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavDisplayEffects
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.nav.core.rememberNavBackStack
import top.yukonga.miuix.kmp.nav.core.rememberNavSystemCornerRadius
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 路由。用 miuix-nav 的 [NavKey] 而不是一个 state 变量：
 * 页面滑动转场、被覆盖页面的视差、系统预测式返回都由 NavDisplay 统一驱动。
 * @Serializable 让返回栈能扛住进程被杀后重建。
 */
@Serializable
private sealed interface Route : NavKey {
    @Serializable
    data object Home : Route

    @Serializable
    data class Detail(val messageId: Long) : Route

    @Serializable
    data class ApplicationMessages(val appId: Long) : Route

    @Serializable
    data object ThemeSettings : Route
}

class MainActivity : ComponentActivity() {

    /** 点通知进来时要打开的消息；冷启动时列表还没拉到，先存着等消息出现 */
    private var pendingMessageId by mutableStateOf<Long?>(null)

    /** 全局反馈走 Miuix 的 Snackbar（页面 Scaffold 的 snackbarHost 槽位），不再用系统 Toast */

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FocusLog.trace("ui", "MainActivity.onCreate savedState=${savedInstanceState != null}")
        pendingMessageId = intent?.consumeMessageId()
        // 让内容延伸到状态栏/导航栏后面，内边距统一交给 Miuix Scaffold/TopAppBar 计算
        enableEdgeToEdge()
        setContent { AppRoot() }
    }

    override fun onStop() {
        super.onStop()
        FocusLog.markSessionHealthy(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        FocusLog.trace("ui", "MainActivity.onNewIntent")
        setIntent(intent)
        intent.consumeMessageId()?.let { pendingMessageId = it }
    }

    /** 读一次就删掉，避免旋转屏幕等重建时又跳一遍 */
    private fun Intent.consumeMessageId(): Long? {
        val id = getLongExtra(EXTRA_MESSAGE_ID, -1L)
        removeExtra(EXTRA_MESSAGE_ID)
        return id.takeIf { it > 0 }
    }

    @Composable
    private fun AppRoot() {
        val app = gotifyApp
        val state by app.repository.state.collectAsState()
        remember {
            FocusLog.traceMark(
                "ui",
                "AppRoot 首帧 连接=${state.connection::class.simpleName} 消息=${state.messages.size} " +
                    "应用=${state.apps.size} 主题=${state.config.themeMode} 已配置=${state.config.isConfigured}"
            )
        }
        // 主题模式与动态取色来自设置，要在最外层就生效
        GotifyTheme(
            mode = state.config.themeMode,
            dynamicColorEnabled = state.config.dynamicColorEnabled
        ) {
            val scope = rememberCoroutineScope()
            val backStack = rememberNavBackStack<Route>(Route.Home)

            // 通知点击 → 消息详情。冷启动时消息可能还没到，等它出现再跳；
            // 已经拉过一轮却没有这条（超过 200 条上限被淘汰）就放弃，正常进列表
            LaunchedEffect(pendingMessageId, state.messages, state.connection) {
                val id = pendingMessageId ?: return@LaunchedEffect
                if (state.messages.any { it.id == id }) {
                    val route = Route.Detail(id)
                    if (backStack.lastOrNull() != route) backStack.add(route)
                    app.repository.markRead(id)
                    pendingMessageId = null
                } else if (state.messages.isNotEmpty() || state.connection is ConnectionState.Connected) {
                    pendingMessageId = null
                }
            }

            // Android 13+ 不给权限就收不到任何通知，进来先要
            val permissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { }

            LaunchedEffect(Unit) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                app.repository.reloadConfig()
                if (app.settings.current().isConfigured) {
                    WebSocketService.start(this@MainActivity)
                } else {
                    // 未配置时服务不会启动，没人把状态从初始的「检查中」推进到「未配置」，
                    // 首页会一直显示正在连接。refresh() 在未配置时只发布状态、不发请求
                    app.repository.refresh()
                }
            }

            // 页面转场交给 NavDisplay：默认 NavTransitions.MiuixDefault 就是整页从右侧滑入、
            // 被覆盖页面向左视差 1/4 并轻微压暗；返回手势（预测式返回）也由它接管
            remember(backStack.size) {
                FocusLog.traceMark("ui", "返回栈 depth=${backStack.size} top=${backStack.lastOrNull()?.let { it::class.simpleName }}")
            }
            NavDisplay(
                backStack = backStack,
                modifier = Modifier.fillMaxSize(),
                effects = NavDisplayEffects(
                    cornerClipRadius = rememberNavSystemCornerRadius(),
                    backdropColor = MiuixTheme.colorScheme.surface
                )
            ) {
                entry<Route.Home> {
                    remember { FocusLog.traceMark("ui", "组合 Route.Home") }
                    CompositionLocalProvider(
                        LocalIsTopRoute provides (backStack.lastOrNull() == Route.Home)
                    ) {
                    GotifyHome(
                        state = state,
                        onMessage = ::notify,
                        onSelect = { message ->
                            val route = Route.Detail(message.id)
                            if (backStack.lastOrNull() != route) backStack.add(route)
                            scope.launch { app.repository.markRead(message.id) }
                        },
                        onMarkAllRead = { scope.launch { app.repository.markAllRead() } },
                        onDelete = { message ->
                            scope.launch {
                                app.repository.deleteMessage(message.id).onFailure { error ->
                                    notify("删除失败：${error.message ?: "网络错误"}")
                                }
                            }
                        },
                        onDeleteMany = { ids ->
                            scope.launch {
                                var failed = 0
                                ids.forEach { id ->
                                    if (app.repository.deleteMessage(id).isFailure) failed++
                                }
                                if (failed > 0) notify("有 $failed 条删除失败，请稍后重试")
                            }
                        },
                        onRefresh = {
                            app.repository.refresh()
                            WebSocketService.reconnect(this@MainActivity)
                        },
                        onMessageQuery = { query -> app.repository.setMessageQuery(query) },
                        onMessageFilter = { ids -> app.repository.setMessageFilter(ids) },
                        onLoadMoreMessages = { app.repository.loadOlder() },
                        onSave = { updated -> saveConfig(updated) },
                        onTestConnection = { url, token -> app.repository.testConnection(url, token) },
                        onExport = { exportMessages() },
                        onClearAllMessages = { app.repository.clearAllMessages() },
                        onLoadServerInfo = { app.repository.serverInfo() },
                        onSendTest = { appId ->
                            // 先回到桌面，等 Activity 退到后台后再推送验证码消息，确保 HyperOS 能正常上岛
                            goHomeScreen()
                            app.appScope.launch {
                                kotlinx.coroutines.delay(800L)
                                app.repository.sendTestMessage(appId)
                                    .onFailure { notify("发送失败：${it.message ?: "未知错误"}") }
                            }
                            Result.success(0L)
                        },
                        onCreateApplication = { name, description, priority ->
                            app.repository.createApplication(name, description, priority)
                        },
                        onUpdateApplication = { id, name, description, priority ->
                            app.repository.updateApplication(id, name, description, priority)
                        },
                        onReorderApplications = { order -> app.repository.reorderApplications(order) },
                        onUploadApplicationImage = { id, uri ->
                            withContext(Dispatchers.IO) {
                                runCatching {
                                    // 原样上传：不缩放、不转码，用户自己挑符合 gotify 要求的图
                                    val resolver = contentResolver
                                    val mime = resolver.getType(uri) ?: "image/png"
                                    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                                        ?: error("读取图片失败")
                                    app.repository.uploadApplicationImage(id, bytes, mime).getOrThrow()
                                }
                            }
                        },
                        onOpenApplicationMessages = { appId ->
                            val route = Route.ApplicationMessages(appId)
                            if (backStack.lastOrNull() != route) backStack.add(route)
                        },
                        onOpenThemeSettings = {
                            if (backStack.lastOrNull() != Route.ThemeSettings) {
                                backStack.add(Route.ThemeSettings)
                            }
                        }
                    )
                    }
                }

                entry<Route.ThemeSettings> { route ->
                    CompositionLocalProvider(
                        LocalIsTopRoute provides (backStack.lastOrNull() == route)
                    ) {
                        ThemeSettingsScreen(
                            config = state.config,
                            backdrop = rememberGotifyBackdrop(),
                            onBack = { if (backStack.lastOrNull() == route) backStack.removeLastOrNull() },
                            onSave = { updated -> saveConfig(updated) }
                        )
                    }
                }

                entry<Route.ApplicationMessages> { route ->
                    CompositionLocalProvider(
                        LocalIsTopRoute provides (backStack.lastOrNull() == route)
                    ) {
                        ApplicationMessagesScreen(
                            state = state,
                            appId = route.appId,
                            backdrop = rememberGotifyBackdrop(),
                            onBack = { if (backStack.lastOrNull() == route) backStack.removeLastOrNull() },
                            onSelect = { message ->
                                val detail = Route.Detail(message.id)
                                if (backStack.lastOrNull() != detail) backStack.add(detail)
                                scope.launch { app.repository.markRead(message.id) }
                            },
                            onLoadCachedPage = { appId, since, limit ->
                                app.repository.cachedApplicationMessages(appId, since, limit)
                            },
                            onLoadPage = { appId, since, limit ->
                                app.repository.applicationMessagePage(appId, since, limit)
                            },
                            onClearMessages = { appId -> app.repository.clearApplicationMessages(appId) },
                            onMessage = ::notify
                        )
                    }
                }

                entry<Route.Detail> { route ->
                    var cachedMessage by remember(route.messageId) { mutableStateOf<GotifyMessage?>(null) }
                    var lookupFinished by remember(route.messageId) { mutableStateOf(false) }
                    LaunchedEffect(route.messageId) {
                        if (state.messages.none { it.id == route.messageId }) {
                            cachedMessage = app.repository.findMessage(route.messageId)
                        }
                        lookupFinished = true
                    }
                    val message = state.messages.firstOrNull { it.id == route.messageId } ?: cachedMessage
                    if (message == null) {
                        if (lookupFinished) {
                            LaunchedEffect(route.messageId) {
                                if (backStack.lastOrNull() == route) backStack.removeLastOrNull()
                            }
                        } else {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(size = 28.dp, strokeWidth = 3.dp)
                            }
                        }
                    } else {
                        MessageDetailScreen(
                            message = message,
                            app = state.apps[message.appid],
                            appName = state.appName(message.appid),
                            baseUrl = state.config.serverURL,
                            onMessage = ::notify,
                            onDelete = { target ->
                                scope.launch {
                                    app.repository.deleteMessage(target.id)
                                        .onFailure { notify("删除失败：${it.message ?: "未知错误"}") }
                                }
                            },
                            onBack = { if (backStack.lastOrNull() == route) backStack.removeLastOrNull() }
                        )
                    }
                }
            }
        }
    }

    /** 把仓库里现存的消息导出成 txt，写进「下载」目录 */
    private fun exportMessages() {
        val state = gotifyApp.repository.state.value
        val fileName = MessageExporter.fileName()
        gotifyApp.appScope.launch {
            // 导出的是库里的全量历史，不是屏幕上这一页
            val all = gotifyApp.repository.exportMessages()
            if (all.isEmpty()) {
                runOnUiThread { notify("暂无可导出的消息") }
                return@launch
            }
            val text = MessageExporter.buildText(all, state::appName)
            val result = MessageExporter.write(this@MainActivity, fileName, text)
            runOnUiThread {
                result.fold(
                    onSuccess = { path -> notify("已导出到 $path") },
                    onFailure = { error -> notify("导出失败：${error.message ?: "未知错误"}") }
                )
            }
        }
    }

    /** 切回系统桌面，便于后台接收测试验证码并触发焦点通知/超级岛 */
    private fun goHomeScreen() {
        runCatching {
            startActivity(
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /** 统一提示入口：短 Toast（用户明确要求用 Toast，不用 Snackbar） */
    private fun notify(message: String) {
        runOnUiThread { Toast.makeText(this, message, Toast.LENGTH_SHORT).show() }
    }

    companion object {
        /** 通知点击时带的消息 id；NotificationService 用它拼 PendingIntent */
        const val EXTRA_MESSAGE_ID = "io.github.melos.pulse.extra.MESSAGE_ID"
    }

    private fun saveConfig(updated: AppConfig, onDone: () -> Unit = {}) {
        val app = gotifyApp
        app.appScope.launch {
            val previous = app.settings.current()
            app.settings.update { updated }
            app.repository.reloadConfig()
            runOnUiThread {
                onDone()
                // 地址或 Token 变了必须重建连接；删空服务器时停掉前台服务并刷新为未配置态
                val identityChanged = previous.serverURL != updated.serverURL ||
                    previous.clientToken != updated.clientToken
                if (updated.isConfigured && (identityChanged || !previous.isConfigured)) {
                    WebSocketService.reconnect(this@MainActivity)
                } else if (!updated.isConfigured && (previous.isConfigured || identityChanged)) {
                    WebSocketService.stop(this@MainActivity)
                    app.appScope.launch { app.repository.refresh() }
                }
            }
        }
    }

}
