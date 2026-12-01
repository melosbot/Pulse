package io.github.melos.pulse.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.melos.pulse.model.GotifyJson
import java.net.URI
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 单个 Gotify 服务器配置条目（参考 melox-music 的服务器列表方式）。
 * URL 规范化与展示标签放在模型上，保证列表行、编辑器与存储语义一致。
 */
@Serializable
data class ServerProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val serverURL: String,
    val clientToken: String
) {
    fun normalizedUrl(): String = normalizeServerUrl(serverURL)

    fun displayLabel(): String {
        val custom = name.trim()
        if (custom.isNotEmpty()) return custom
        val normalized = normalizedUrl()
        val host = runCatching { URI(normalized).host }.getOrNull()?.takeIf(String::isNotBlank)
        return host ?: normalized
    }

    val isConfigured: Boolean
        get() = normalizedUrl().isNotBlank() && clientToken.isNotBlank()
}

internal fun normalizeServerUrl(raw: String): String {
    var trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    if (!trimmed.startsWith("http://", ignoreCase = true) &&
        !trimmed.startsWith("https://", ignoreCase = true)
    ) {
        trimmed = "https://$trimmed"
    }
    return trimmed.trimEnd('/')
}

/** 判断当前分钟数（0..1439）是否落在免打扰时段内；起止相同视作未生效 */
fun isInQuietHours(nowMinutes: Int, startMinutes: Int, endMinutes: Int): Boolean {
    if (startMinutes == endMinutes) return false
    return if (startMinutes < endMinutes) {
        nowMinutes in startMinutes until endMinutes
    } else {
        nowMinutes >= startMinutes || nowMinutes < endMinutes
    }
}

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
    val servers: List<ServerProfile> = emptyList(),
    val activeServerId: String? = null,
    val notificationsEnabled: Boolean = true,
    val soundEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val quietHoursEnabled: Boolean = false,
    val quietStartMinutes: Int = DEFAULT_QUIET_START_MINUTES,
    val quietEndMinutes: Int = DEFAULT_QUIET_END_MINUTES,
    val lastReadMessageID: Long = 0L,
    val readMessageIds: Set<Long> = emptySet(),
    /** 主题模式：system / light / dark，Miuix 的 ColorSchemeMode 由它决定 */
    val themeMode: String = THEME_SYSTEM,
    /** Android 12+ 动态取色（跟随壁纸 Monet 调色板） */
    val dynamicColorEnabled: Boolean = false,
    /** 消息列表来源徽标样式：text（文字）/ icon（同等大小的图标） */
    val sourceBadgeStyle: String = SOURCE_BADGE_TEXT
) {
    val activeServer: ServerProfile?
        get() = activeServerId
            ?.let { id -> servers.firstOrNull { it.id == id } }
            ?: servers.firstOrNull()

    val isConfigured: Boolean
        get() = clientToken.isNotBlank() && serverURL.isNotBlank()

    /** 身份标识：变化时旧服务器的消息与水位线全部作废 */
    val identity: String
        get() = "$serverURL|$clientToken"

    /** 新增或更新服务器，并可选择立即切换为当前活跃服务器 */
    fun withServerSaved(profile: ServerProfile, activate: Boolean = true): AppConfig {
        val cleaned = profile.copy(
            name = profile.name.trim(),
            serverURL = profile.normalizedUrl(),
            clientToken = profile.clientToken.trim()
        )
        val existingIndex = servers.indexOfFirst { it.id == cleaned.id }
        val updatedServers = if (existingIndex >= 0) {
            servers.toMutableList().apply { this[existingIndex] = cleaned }
        } else {
            servers + cleaned
        }
        val nextActiveId = if (activate || activeServerId == null) cleaned.id else activeServerId
        return syncActiveServer(updatedServers, nextActiveId)
    }

    /** 切换当前活跃服务器 */
    fun withActiveServer(serverId: String): AppConfig {
        if (servers.none { it.id == serverId }) return this
        return syncActiveServer(servers, serverId)
    }

    /** 移除服务器；若删的是当前活跃项，自动落到列表首个或回到未配置状态 */
    fun withServerDeleted(serverId: String): AppConfig {
        val remaining = servers.filterNot { it.id == serverId }
        val nextActiveId = when {
            remaining.isEmpty() -> null
            activeServerId == serverId -> remaining.first().id
            else -> activeServerId
        }
        return syncActiveServer(remaining, nextActiveId)
    }

    private fun syncActiveServer(
        updatedServers: List<ServerProfile>,
        targetActiveId: String?
    ): AppConfig {
        val active = targetActiveId
            ?.let { id -> updatedServers.firstOrNull { it.id == id } }
            ?: updatedServers.firstOrNull()
        return copy(
            servers = updatedServers,
            activeServerId = active?.id,
            serverURL = active?.serverURL ?: "",
            clientToken = active?.clientToken ?: ""
        )
    }

    companion object {
        /** 模拟器访问宿主机固定用 10.0.2.2；真机需改成局域网地址 */
        const val DEFAULT_SERVER_URL = "http://10.0.2.2:18080"
        const val LEGACY_SERVER_ID = "legacy-default"

        const val THEME_SYSTEM = "system"
        const val THEME_LIGHT = "light"
        const val THEME_DARK = "dark"

        const val SOURCE_BADGE_TEXT = "text"
        const val SOURCE_BADGE_ICON = "icon"

        const val DEFAULT_QUIET_START_MINUTES = 22 * 60
        const val DEFAULT_QUIET_END_MINUTES = 7 * 60

        /** 兼容旧版单服务器配置：若列表为空但旧键有完整地址与 Token，自动迁移为一条记录 */
        internal fun resolveServers(
            storedServers: List<ServerProfile>,
            storedActiveId: String?,
            legacyUrl: String,
            legacyToken: String
        ): Triple<List<ServerProfile>, String?, Pair<String, String>> {
            val servers = if (storedServers.isNotEmpty()) {
                storedServers
            } else if (legacyUrl.isNotBlank() && legacyToken.isNotBlank()) {
                listOf(
                    ServerProfile(
                        id = LEGACY_SERVER_ID,
                        name = "",
                        serverURL = legacyUrl.trim().trimEnd('/'),
                        clientToken = legacyToken.trim()
                    )
                )
            } else {
                emptyList()
            }
            val active = storedActiveId
                ?.let { id -> servers.firstOrNull { it.id == id } }
                ?: servers.firstOrNull()
            val effectiveUrl = active?.serverURL ?: legacyUrl
            val effectiveToken = active?.clientToken ?: legacyToken
            return Triple(servers, active?.id, effectiveUrl to effectiveToken)
        }
    }
}

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "pulse_config")

class AppSettings(private val context: Context) {

    private object Keys {
        val SERVER_URL = stringPreferencesKey("server_url")
        val CLIENT_TOKEN = stringPreferencesKey("client_token")
        val SERVERS_JSON = stringPreferencesKey("servers_json")
        val ACTIVE_SERVER_ID = stringPreferencesKey("active_server_id")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val SOUND_ENABLED = booleanPreferencesKey("sound_enabled")
        val VIBRATION_ENABLED = booleanPreferencesKey("vibration_enabled")
        val QUIET_HOURS_ENABLED = booleanPreferencesKey("quiet_hours_enabled")
        val QUIET_START_MINUTES = intPreferencesKey("quiet_start_minutes")
        val QUIET_END_MINUTES = intPreferencesKey("quiet_end_minutes")
        val LAST_READ_MESSAGE_ID = longPreferencesKey("last_read_message_id")
        val READ_MESSAGE_IDS = stringSetPreferencesKey("read_message_ids")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR_ENABLED = booleanPreferencesKey("dynamic_color_enabled")
        val SOURCE_BADGE_STYLE = stringPreferencesKey("source_badge_style")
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
            prefs[Keys.SERVERS_JSON] = GotifyJson.encodeToString(updated.servers)
            if (updated.activeServerId != null) {
                prefs[Keys.ACTIVE_SERVER_ID] = updated.activeServerId
            } else {
                prefs.remove(Keys.ACTIVE_SERVER_ID)
            }
            prefs[Keys.NOTIFICATIONS_ENABLED] = updated.notificationsEnabled
            prefs[Keys.SOUND_ENABLED] = updated.soundEnabled
            prefs[Keys.VIBRATION_ENABLED] = updated.vibrationEnabled
            prefs[Keys.QUIET_HOURS_ENABLED] = updated.quietHoursEnabled
            prefs[Keys.QUIET_START_MINUTES] = updated.quietStartMinutes.coerceIn(0, 24 * 60 - 1)
            prefs[Keys.QUIET_END_MINUTES] = updated.quietEndMinutes.coerceIn(0, 24 * 60 - 1)
            prefs[Keys.LAST_READ_MESSAGE_ID] = updated.lastReadMessageID
            prefs[Keys.READ_MESSAGE_IDS] = updated.readMessageIds.map { it.toString() }.toSet()
            prefs[Keys.THEME_MODE] = updated.themeMode
            prefs[Keys.DYNAMIC_COLOR_ENABLED] = updated.dynamicColorEnabled
            prefs[Keys.SOURCE_BADGE_STYLE] = updated.sourceBadgeStyle
        }
    }

    /** 缺字段时逐个回默认值，绝不整体降级——否则用户已配置的地址/Token 看起来像"丢失" */
    private fun Preferences.toConfig(): AppConfig {
        val storedServers = this[Keys.SERVERS_JSON]
            ?.takeIf { it.isNotBlank() }
            ?.let { raw -> runCatching { GotifyJson.decodeFromString<List<ServerProfile>>(raw) }.getOrNull() }
            .orEmpty()
        val legacyUrl = this[Keys.SERVER_URL] ?: AppConfig.DEFAULT_SERVER_URL
        val legacyToken = this[Keys.CLIENT_TOKEN] ?: ""
        val (servers, activeId, activeCreds) = AppConfig.resolveServers(
            storedServers = storedServers,
            storedActiveId = this[Keys.ACTIVE_SERVER_ID],
            legacyUrl = legacyUrl,
            legacyToken = legacyToken
        )
        val rawBadgeStyle = this[Keys.SOURCE_BADGE_STYLE]
        val badgeStyle = if (rawBadgeStyle == AppConfig.SOURCE_BADGE_ICON) {
            AppConfig.SOURCE_BADGE_ICON
        } else {
            AppConfig.SOURCE_BADGE_TEXT
        }
        return AppConfig(
            serverURL = activeCreds.first,
            clientToken = activeCreds.second,
            servers = servers,
            activeServerId = activeId,
            notificationsEnabled = this[Keys.NOTIFICATIONS_ENABLED] ?: true,
            soundEnabled = this[Keys.SOUND_ENABLED] ?: true,
            vibrationEnabled = this[Keys.VIBRATION_ENABLED] ?: true,
            quietHoursEnabled = this[Keys.QUIET_HOURS_ENABLED] ?: false,
            quietStartMinutes = (this[Keys.QUIET_START_MINUTES] ?: AppConfig.DEFAULT_QUIET_START_MINUTES)
                .coerceIn(0, 24 * 60 - 1),
            quietEndMinutes = (this[Keys.QUIET_END_MINUTES] ?: AppConfig.DEFAULT_QUIET_END_MINUTES)
                .coerceIn(0, 24 * 60 - 1),
            lastReadMessageID = this[Keys.LAST_READ_MESSAGE_ID] ?: 0L,
            readMessageIds = this[Keys.READ_MESSAGE_IDS]
                ?.mapNotNull { it.toLongOrNull() }
                ?.toSet()
                ?: emptySet(),
            themeMode = this[Keys.THEME_MODE] ?: AppConfig.THEME_SYSTEM,
            dynamicColorEnabled = this[Keys.DYNAMIC_COLOR_ENABLED] ?: false,
            sourceBadgeStyle = badgeStyle
        )
    }
}
