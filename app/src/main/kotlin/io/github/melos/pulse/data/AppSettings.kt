package io.github.melos.pulse.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking

/**
 * 应用配置（ADR-004）。Android 沙箱下用户无法手工编辑应用私有目录，配置统一走 DataStore；
 * 缺字段时逐项回默认值，不能因为一个字段损坏就把地址/Token 整体清空。
 *
 * lastReadMessageID 是已读水位线：id 大于它的消息视为未读。
 * readMessageIds 记录水位线以下被单独点开过的消息——水位线只能表达“某个 id 以前全读了”，
 * 表达不了“最新两条里我读的是旧的那条”，所以需要这个集合补位（ADR-009）。
 */
data class AppConfig(
    val serverURL: String = DEFAULT_SERVER_URL,
    val clientToken: String = "",
    val notificationsEnabled: Boolean = true,
    val soundEnabled: Boolean = true,
    val lastReadMessageID: Long = 0L,
    val readMessageIds: Set<Long> = emptySet(),
    /** 主题模式：system / light / dark，Miuix 的 ColorSchemeMode 由它决定 */
    val themeMode: String = THEME_SYSTEM
) {
    val isConfigured: Boolean
        get() = clientToken.isNotBlank() && serverURL.isNotBlank()

    /** 身份标识：变化时旧服务器的消息与水位线全部作废 */
    val identity: String
        get() = "$serverURL|$clientToken"

    companion object {
        /** 模拟器访问宿主机固定用 10.0.2.2；真机需改成局域网地址 */
        const val DEFAULT_SERVER_URL = "http://10.0.2.2:18080"

        const val THEME_SYSTEM = "system"
        const val THEME_LIGHT = "light"
        const val THEME_DARK = "dark"
    }
}

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "pulse_config")

class AppSettings(private val context: Context) {

    private object Keys {
        val SERVER_URL = stringPreferencesKey("server_url")
        val CLIENT_TOKEN = stringPreferencesKey("client_token")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val SOUND_ENABLED = booleanPreferencesKey("sound_enabled")
        val LAST_READ_MESSAGE_ID = longPreferencesKey("last_read_message_id")
        val READ_MESSAGE_IDS = stringSetPreferencesKey("read_message_ids")
        val THEME_MODE = stringPreferencesKey("theme_mode")
    }

    val flow: Flow<AppConfig> = context.dataStore.data.map { it.toConfig() }

    suspend fun current(): AppConfig = flow.first()

    /** 供 Service 在非协程上下文启动时读取；调用点已在后台线程 */
    fun currentBlocking(): AppConfig = runBlocking { current() }

    suspend fun update(transform: (AppConfig) -> AppConfig) {
        context.dataStore.edit { prefs ->
            val updated = transform(prefs.toConfig())
            prefs[Keys.SERVER_URL] = updated.serverURL
            prefs[Keys.CLIENT_TOKEN] = updated.clientToken
            prefs[Keys.NOTIFICATIONS_ENABLED] = updated.notificationsEnabled
            prefs[Keys.SOUND_ENABLED] = updated.soundEnabled
            prefs[Keys.LAST_READ_MESSAGE_ID] = updated.lastReadMessageID
            prefs[Keys.READ_MESSAGE_IDS] = updated.readMessageIds.map { it.toString() }.toSet()
            prefs[Keys.THEME_MODE] = updated.themeMode
        }
    }

    /** 缺字段时逐个回默认值，绝不整体降级——否则用户已配置的地址/Token 看起来像"丢失" */
    private fun Preferences.toConfig() = AppConfig(
        serverURL = this[Keys.SERVER_URL] ?: AppConfig.DEFAULT_SERVER_URL,
        clientToken = this[Keys.CLIENT_TOKEN] ?: "",
        notificationsEnabled = this[Keys.NOTIFICATIONS_ENABLED] ?: true,
        soundEnabled = this[Keys.SOUND_ENABLED] ?: true,
        lastReadMessageID = this[Keys.LAST_READ_MESSAGE_ID] ?: 0L,
        readMessageIds = this[Keys.READ_MESSAGE_IDS]
            ?.mapNotNull { it.toLongOrNull() }
            ?.toSet()
            ?: emptySet(),
        themeMode = this[Keys.THEME_MODE] ?: AppConfig.THEME_SYSTEM
    )
}
