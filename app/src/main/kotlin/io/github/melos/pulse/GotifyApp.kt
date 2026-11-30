package io.github.melos.pulse

import android.app.Application
import android.content.Context
import io.github.melos.pulse.data.AppSettings
import io.github.melos.pulse.data.GotifyRepository
import io.github.melos.pulse.data.MessageDb
import io.github.melos.pulse.data.SqliteMessageDao
import io.github.melos.pulse.notify.FocusLog
import io.github.melos.pulse.notify.NotificationService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * 持有 Application 级单例。Activity 会随转屏/退后台销毁重建，
 * 消息仓库与连接状态必须活在这一层，否则每次重建都会丢失。
 */
class GotifyApp : Application() {

    lateinit var settings: AppSettings
        private set
    lateinit var notifier: NotificationService
        private set
    lateinit var repository: GotifyRepository
        private set

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        FocusLog.init(this)
        FocusLog.installCrashHandler(this)
        FocusLog.markSessionStart(this)
        FocusLog.trace("app", "onCreate 开始 ${FocusLog.deviceInfo(this)}")
        settings = AppSettings(this)
        FocusLog.trace("app", "AppSettings 就绪")
        notifier = NotificationService(this)
        notifier.createChannels()
        FocusLog.trace("app", "通知渠道就绪")
        val messageDao = SqliteMessageDao(MessageDb(this))
        repository = GotifyRepository(settings, notifier, messageDao)
        FocusLog.trace("app", "仓库就绪")
        // release 包不导出诊断日志，连设备信息都不必读
        if (FocusLog.isEnabled(this)) {
            FocusLog.log(this, "App 启动 ${FocusLog.deviceInfo(this)}")
        }
    }
}

val Context.gotifyApp: GotifyApp
    get() = applicationContext as GotifyApp
