package io.github.melos.pulse.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.github.melos.pulse.data.VerificationCode
import io.github.melos.pulse.R
import io.github.melos.pulse.model.GotifyMessage
import io.github.melos.pulse.ui.MainActivity
import io.github.melos.pulse.ui.previewText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 系统通知。通知是产品的一等公民（ADR-003），与前台服务、验证码上岛共用一条投递链路。
 *
 * 优先级到通知重要性的映射沿用 Gotify 的约定：
 *   0     无提示
 *   1-3   仅状态栏图标
 *   4-7   图标 + 声音
 *   8-10  图标 + 声音 + 震动
 */
class NotificationService(private val context: Context) {

    companion object {
        const val CHANNEL_FOREGROUND = "pulse_foreground"
        private const val CHANNEL_PRIORITY_MIN = "pulse_msg_min"
        private const val CHANNEL_PRIORITY_LOW = "pulse_msg_low"
        private const val CHANNEL_PRIORITY_DEFAULT = "pulse_msg_default"
        private const val CHANNEL_PRIORITY_HIGH = "pulse_msg_high"

        /** 关闭震动时高优先级消息改走无震动渠道（API 26+ 震动由渠道决定） */
        private const val CHANNEL_PRIORITY_HIGH_NO_VIBE = "pulse_msg_high_quiet_vibe"

        /** 验证码单独一个渠道：Live Update 要求渠道重要度不能是 MIN */
        private const val CHANNEL_CODE = "pulse_code"

        /** 关闭通知声音时验证码改走静音渠道——API 26+ 声音由渠道决定，单条通知压不住 */
        private const val CHANNEL_CODE_SILENT = "pulse_code_quiet"

        /** 验证码通知的存活时间；3 分钟后由系统回收，不依赖进程存活 */
        private const val CODE_TTL_MS = 3 * 60 * 1000L

        const val FOREGROUND_NOTIFICATION_ID = 1

        private const val TAG = "NotificationService"
    }

    private val manager: NotificationManager
        get() = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    /** 焦点通知能力探测要走 ContentProvider，放到后台线程，避免卡住消息分发 */
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun createChannels() {
        val channels = listOf(
            // 前台服务的常驻通知声明为 IMPORTANCE_MIN，但注意：系统会把前台服务通知
            // 强制提升到 IMPORTANCE_LOW（实测 dumpsys 显示 importance=2），
            // 所以状态栏仍会有一个常驻图标——这是 Android 的硬性要求，用户必须能看见前台服务。
            // 声明 MIN 仍有意义：它让通知排在通知栏底部且永不发声。
            NotificationChannel(
                CHANNEL_FOREGROUND, "连接状态", NotificationManager.IMPORTANCE_MIN
            ).apply { description = "显示与 Gotify 服务器的连接状态，可在系统设置中调整" },
            NotificationChannel(
                CHANNEL_PRIORITY_MIN, "消息（优先级 0）", NotificationManager.IMPORTANCE_MIN
            ),
            NotificationChannel(
                CHANNEL_PRIORITY_LOW, "消息（优先级 1-3）", NotificationManager.IMPORTANCE_LOW
            ),
            NotificationChannel(
                CHANNEL_PRIORITY_DEFAULT, "消息（优先级 4-7）", NotificationManager.IMPORTANCE_DEFAULT
            ),
            NotificationChannel(
                CHANNEL_PRIORITY_HIGH, "消息（优先级 8-10）", NotificationManager.IMPORTANCE_HIGH
            ).apply { enableVibration(true) },
            NotificationChannel(
                CHANNEL_PRIORITY_HIGH_NO_VIBE, "消息（优先级 8-10 · 无震动）", NotificationManager.IMPORTANCE_HIGH
            ).apply {
                enableVibration(false)
                description = "关闭高优先级震动后，优先级 8-10 的消息走这个渠道"
            },
            NotificationChannel(
                CHANNEL_CODE, "验证码提醒", NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "识别到验证码的消息，可在通知上直接复制" },
            NotificationChannel(
                CHANNEL_CODE_SILENT, "验证码提醒（静音）", NotificationManager.IMPORTANCE_LOW
            ).apply { description = "关闭通知声音后，验证码消息走这个渠道" }
        )
        manager.createNotificationChannels(channels)
    }

    private fun channelFor(priority: Int, vibrate: Boolean): String = when {
        priority >= 8 -> if (vibrate) CHANNEL_PRIORITY_HIGH else CHANNEL_PRIORITY_HIGH_NO_VIBE
        priority >= 4 -> CHANNEL_PRIORITY_DEFAULT
        priority >= 1 -> CHANNEL_PRIORITY_LOW
        else -> CHANNEL_PRIORITY_MIN
    }

    /** 消息被删除后撤掉对应通知：消息通知 id 就是消息 id */
    fun cancelMessage(messageId: Long) {
        manager.cancel(messageId.toInt())
    }

    /** 调用方保证只对真正新增的消息调用（MessageStore.insert 返回 true） */
    fun notifyMessage(
        message: GotifyMessage,
        appName: String,
        sound: Boolean,
        vibrate: Boolean = true,
        silent: Boolean = false
    ) {
        if (!hasPermission()) return

        // 验证码走单独通道：Live Update / 超级岛都只对这类消息生效，普通通知保持原样
        val looksLikeCode = message.displayTitle.contains("验证码") || message.message.contains("验证码")
        val code = VerificationCode.extract(message.displayTitle, message.message)
        if (code != null) {
            ioScope.launch { notifyVerificationCode(message, appName, code, sound) }
            return
        }

        val builder = NotificationCompat.Builder(
            context,
            channelFor(message.displayPriority, vibrate = vibrate && !silent)
        )
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("$appName: ${message.displayTitle}")
            .setContentText(message.previewText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.previewText))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(message.id))

        if (!sound || silent) builder.setSilent(true)

        if (looksLikeCode) {
            // 含「验证码」字样却没识别出码：把 id 记下来，便于对照日志调整识别规则（不写正文）
            FocusLog.log(context, "疑似验证码但未识别 id=${message.id}")
        }

        // 用消息 id 作为通知 id：同一条消息重复投递时覆盖而非叠加
        manager.notify(message.id.toInt(), builder.build())
    }

    /**
     * 验证码通知。两条上岛路径二选一：
     * 1. 系统放行小米焦点通知时，挂 miui.focus.param（HyperOS 大岛/小岛 + 复制按钮）；
     * 2. 否则用 Android 16 的 Live Update（promoted ongoing），HyperOS 3.1+ 会显示为胶囊。
     * 两者都不可用时就是一条普通的高优先级通知，不影响收消息。
     */
    private fun notifyVerificationCode(
        message: GotifyMessage,
        appName: String,
        code: String,
        sound: Boolean
    ) {
        val notificationId = message.id.toInt()
        val copyIntent = CodeActionReceiver.copyIntent(context, notificationId, code)
        FocusLog.log(context, "识别到验证码 id=$notificationId code=${FocusLog.masked(code)}")
        try {
            val focus = XiaomiFocus.status(context)
            val canPromote = canPostPromotedNotifications()
            val channel = if (sound) CHANNEL_CODE else CHANNEL_CODE_SILENT
            FocusLog.log(
                context,
                "焦点能力: available=${focus.available} protocol=${focus.protocol} " +
                    "island=${focus.islandSupported} allowed=${focus.focusAllowed} canPromote=$canPromote " +
                    "channel=$channel/${runCatching { manager.getNotificationChannel(channel)?.importance }.getOrNull()} " +
                    "notificationsEnabled=${manager.areNotificationsEnabled()}"
            )
            val builder = Notification.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("$appName 验证码")
                .setContentText("验证码 $code")
                .setStyle(Notification.BigTextStyle().bigText("验证码 $code\n\n${message.previewText}"))
                .setContentIntent(openAppIntent(message.id))
                .setAutoCancel(true)
                .setTimeoutAfter(CODE_TTL_MS)
                .addAction(
                    Notification.Action.Builder(
                        Icon.createWithResource(context, R.drawable.ic_code_copy),
                        "复制验证码",
                        copyIntent
                    ).build()
                )

            when {
                focus.available -> {
                    // 和短信应用保持一致：只挂焦点参数，不叠加 promoted ongoing，
                    // 否则系统可能按「实时动态」处理而不走超级岛
                    val param = XiaomiFocus.paramJson(code, appName)
                    FocusLog.log(context, "焦点模式: focus.param=${FocusLog.maskedJson(param, code)}")
                    XiaomiFocus.applyVerificationCode(builder, context, code, appName, copyIntent)
                }

                canPromote -> {
                    FocusLog.log(context, "胶囊模式: 焦点通知未放行，改用 Live Update")
                    builder.setOngoing(true)
                    // canPromote 里已要求 SDK_INT >= 36，这里无需重复判断
                    builder.setShortCriticalText(code)
                    // 常量 EXTRA_REQUEST_PROMOTED_ONGOING 是 API 36.1 才公开的，
                    // 直接写字符串键，避免在 36.0 上调用不存在的方法。
                    builder.addExtras(Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
                }

                else -> FocusLog.log(context, "普通模式: 焦点通知与实时动态都不可用")
            }

            val notification = builder.build()
            FocusLog.log(
                context,
                "提交通知 id=$notificationId flags=0x${notification.flags.toString(16)} " +
                    "extras=${notification.extras.keySet().sorted().joinToString(",")}"
            )
            manager.notify(notificationId, notification)
            logActiveState(notificationId)
        } catch (t: Throwable) {
            // 小米私有模板 / 新 API 在个别 ROM 上可能直接抛错（NoSuchMethodError 等）。
            // 这里必须兜住，验证码提醒不能因为上岛失败而丢通知。
            Log.w(TAG, "验证码上岛失败，降级为普通通知", t)
            FocusLog.error(context, "验证码上岛失败，降级为普通通知", t)
            val fallback = NotificationCompat.Builder(
                context,
                if (sound) CHANNEL_CODE else CHANNEL_CODE_SILENT
            )
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("$appName 验证码")
                .setContentText("验证码 $code")
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .bigText("验证码 $code\n\n${message.previewText}")
                )
                .setContentIntent(openAppIntent(message.id))
                .setAutoCancel(true)
                .setTimeoutAfter(CODE_TTL_MS)
                .addAction(R.drawable.ic_code_copy, "复制验证码", copyIntent)
                .build()
            runCatching { manager.notify(notificationId, fallback) }
        }
    }

    /** 提交 1 秒后回查，确认系统没有把通知直接丢掉（焦点通知失败时很常见） */
    private fun logActiveState(notificationId: Int) {
        ioScope.launch {
            delay(1200)
            runCatching {
                val active = manager.activeNotifications
                    .firstOrNull { it.id == notificationId && it.packageName == context.packageName }
                FocusLog.log(
                    context,
                    "1.2s 后: active=${active != null} " +
                        "flags=0x${active?.notification?.flags?.toString(16) ?: "-"}"
                )
            }
        }
    }

    private fun canPostPromotedNotifications(): Boolean =
        Build.VERSION.SDK_INT >= 36 &&
            runCatching { manager.canPostPromotedNotifications() }.getOrDefault(false)

    fun foregroundNotification(title: String, text: String? = null): Notification =
        NotificationCompat.Builder(context, CHANNEL_FOREGROUND)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .apply { text?.let { setContentText(it) } }
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(openAppIntent())
            .build()

    fun updateForeground(title: String, text: String? = null) {
        if (!hasPermission()) return
        manager.notify(FOREGROUND_NOTIFICATION_ID, foregroundNotification(title, text))
    }

    /** 带消息 id 时点通知直接进详情；没有 id（前台服务通知）就只是打开首页 */
    private fun openAppIntent(messageId: Long? = null): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (messageId != null) putExtra(MainActivity.EXTRA_MESSAGE_ID, messageId)
        }
        // requestCode 必须区分开，否则 FLAG_UPDATE_CURRENT 会让所有通知共用同一个
        // PendingIntent，extras 只剩最后一条消息的 id
        return PendingIntent.getActivity(
            context,
            messageId?.toInt() ?: 0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** Android 13+ 需要运行时授权；未授权时静默跳过而不是崩溃 */
    private fun hasPermission(): Boolean =
        android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
}
