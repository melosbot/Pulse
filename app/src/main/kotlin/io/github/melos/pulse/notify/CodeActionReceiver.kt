package io.github.melos.pulse.notify

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat

/**
 * 验证码通知上的「复制」动作。只做两件事：写剪贴板、收起通知。
 * 通知本身用 [android.app.Notification.Builder.setTimeoutAfter] 自动过期，
 * 不依赖进程存活，所以这里不需要处理过期。
 */
class CodeActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_COPY) return

        val notificationId = intent.getIntExtra(EXTRA_ID, -1)
        val code = intent.getStringExtra(EXTRA_CODE).orEmpty()
        if (code.isNotBlank()) {
            context.getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText("验证码", code))
            // Android 13 起系统自带复制提示，再弹 Toast 就是重复打扰
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                Toast.makeText(context, "已复制验证码", Toast.LENGTH_SHORT).show()
            }
        }
        if (notificationId >= 0) {
            runCatching { NotificationManagerCompat.from(context).cancel(notificationId) }
        }
    }

    companion object {
        private const val ACTION_COPY = "io.github.melos.pulse.action.COPY_CODE"
        private const val EXTRA_ID = "notification_id"
        private const val EXTRA_CODE = "code"

        fun copyIntent(context: Context, notificationId: Int, code: String): PendingIntent {
            val intent = Intent(context, CodeActionReceiver::class.java).apply {
                action = ACTION_COPY
                putExtra(EXTRA_ID, notificationId)
                putExtra(EXTRA_CODE, code)
            }
            return PendingIntent.getBroadcast(
                context,
                notificationId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
