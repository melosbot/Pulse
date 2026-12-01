package io.github.melos.pulse

import io.github.melos.pulse.data.AppConfig
import io.github.melos.pulse.data.ConnectionState
import io.github.melos.pulse.data.ServerProfile
import io.github.melos.pulse.data.UiState
import io.github.melos.pulse.data.VerificationCode
import io.github.melos.pulse.data.isInQuietHours
import io.github.melos.pulse.data.normalizeServerUrl
import io.github.melos.pulse.ui.effectiveThemeMode
import io.github.melos.pulse.ui.formatMinutes
import io.github.melos.pulse.ui.resolveColorSchemeMode
import io.github.melos.pulse.ui.serverStatusLine
import io.github.melos.pulse.ui.themeModeFollowingSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.yukonga.miuix.kmp.theme.ColorSchemeMode

class SettingsLogicTest {

    @Test
    fun normalizeServerUrlAddsSchemeAndTrimsTrailingSlash() {
        assertEquals("https://gotify.example.com", normalizeServerUrl("gotify.example.com/"))
        assertEquals("http://192.168.1.10:8080", normalizeServerUrl("  http://192.168.1.10:8080/// "))
        assertEquals("", normalizeServerUrl("   "))
    }

    @Test
    fun serverProfileDisplayLabelPrefersCustomNameThenHost() {
        val named = ServerProfile(id = "1", name = "家里 NAS", serverURL = "https://push.example.com", clientToken = "t")
        assertEquals("家里 NAS", named.displayLabel())

        val unnamed = ServerProfile(id = "2", name = "  ", serverURL = "https://push.example.com:8443/", clientToken = "t")
        assertEquals("push.example.com", unnamed.displayLabel())
    }

    @Test
    fun appConfigServerLifecycleAddSwitchEditAndDelete() {
        val s1 = ServerProfile(id = "s1", name = "Home", serverURL = "http://home.local:8080/", clientToken = "tok1")
        val s2 = ServerProfile(id = "s2", name = "Work", serverURL = "https://work.example.com", clientToken = "tok2")

        var config = AppConfig().withServerSaved(s1, activate = true)
        assertEquals("s1", config.activeServerId)
        assertEquals("http://home.local:8080", config.serverURL)
        assertEquals("tok1", config.clientToken)
        assertEquals(1, config.servers.size)

        config = config.withServerSaved(s2, activate = true)
        assertEquals("s2", config.activeServerId)
        assertEquals("https://work.example.com", config.serverURL)
        assertEquals(2, config.servers.size)

        config = config.withActiveServer("s1")
        assertEquals("s1", config.activeServerId)
        assertEquals("http://home.local:8080", config.serverURL)

        // 删除当前活跃服务器会自动切到剩余首个
        config = config.withServerDeleted("s1")
        assertEquals("s2", config.activeServerId)
        assertEquals("https://work.example.com", config.serverURL)
        assertEquals(1, config.servers.size)

        // 删除最后一个服务器回到未配置状态
        config = config.withServerDeleted("s2")
        assertNull(config.activeServerId)
        assertEquals("", config.serverURL)
        assertEquals("", config.clientToken)
        assertFalse(config.isConfigured)
    }

    @Test
    fun resolveServersMigratesLegacySingleServer() {
        val (servers, activeId, creds) = AppConfig.resolveServers(
            storedServers = emptyList(),
            storedActiveId = null,
            legacyUrl = "https://old.example.com/",
            legacyToken = "legacy-tok"
        )
        assertEquals(1, servers.size)
        assertEquals(AppConfig.LEGACY_SERVER_ID, activeId)
        assertEquals("https://old.example.com", creds.first)
        assertEquals("legacy-tok", creds.second)
    }

    @Test
    fun resolveServersDoesNotSynthesizeWhenTokenBlank() {
        val (servers, activeId, _) = AppConfig.resolveServers(
            storedServers = emptyList(),
            storedActiveId = null,
            legacyUrl = AppConfig.DEFAULT_SERVER_URL,
            legacyToken = ""
        )
        assertTrue(servers.isEmpty())
        assertNull(activeId)
    }

    @Test
    fun quietHoursHandlesOvernightAndDaytimeWindows() {
        // 22:00 - 07:00 跨夜
        assertTrue(isInQuietHours(22 * 60, 22 * 60, 7 * 60))
        assertTrue(isInQuietHours(23 * 60 + 30, 22 * 60, 7 * 60))
        assertTrue(isInQuietHours(0, 22 * 60, 7 * 60))
        assertTrue(isInQuietHours(6 * 60 + 59, 22 * 60, 7 * 60))
        assertFalse(isInQuietHours(7 * 60, 22 * 60, 7 * 60))
        assertFalse(isInQuietHours(15 * 60, 22 * 60, 7 * 60))

        // 12:00 - 14:00 日间
        assertTrue(isInQuietHours(12 * 60, 12 * 60, 14 * 60))
        assertTrue(isInQuietHours(13 * 60 + 59, 12 * 60, 14 * 60))
        assertFalse(isInQuietHours(14 * 60, 12 * 60, 14 * 60))
        assertFalse(isInQuietHours(11 * 60 + 59, 12 * 60, 14 * 60))

        // 起止相等视为无效
        assertFalse(isInQuietHours(10 * 60, 10 * 60, 10 * 60))
    }

    @Test
    fun themeModeAndDynamicColorResolution() {
        assertEquals(ColorSchemeMode.System, resolveColorSchemeMode(AppConfig.THEME_SYSTEM, false, true))
        assertEquals(ColorSchemeMode.MonetSystem, resolveColorSchemeMode(AppConfig.THEME_SYSTEM, true, true))
        assertEquals(ColorSchemeMode.System, resolveColorSchemeMode(AppConfig.THEME_SYSTEM, true, false))
        assertEquals(ColorSchemeMode.MonetLight, resolveColorSchemeMode(AppConfig.THEME_LIGHT, true, true))
        assertEquals(ColorSchemeMode.MonetDark, resolveColorSchemeMode(AppConfig.THEME_DARK, true, true))
        assertEquals(ColorSchemeMode.Dark, resolveColorSchemeMode(AppConfig.THEME_DARK, false, true))

        assertEquals(AppConfig.THEME_DARK, effectiveThemeMode(AppConfig.THEME_SYSTEM, systemDark = true))
        assertEquals(AppConfig.THEME_LIGHT, effectiveThemeMode(AppConfig.THEME_SYSTEM, systemDark = false))
        assertEquals(AppConfig.THEME_SYSTEM, themeModeFollowingSystem(followSystem = true, systemDark = true))
        assertEquals(AppConfig.THEME_DARK, themeModeFollowingSystem(followSystem = false, systemDark = true))
        assertEquals(AppConfig.THEME_LIGHT, themeModeFollowingSystem(followSystem = false, systemDark = false))
    }

    @Test
    fun formatMinutesFormats24HourClock() {
        assertEquals("22:00", formatMinutes(22 * 60, is24Hour = true))
        assertEquals("07:05", formatMinutes(7 * 60 + 5, is24Hour = true))
    }

    @Test
    fun serverStatusLineShowsUserAndConnectionWithoutVersion() {
        assertEquals(
            "admin · 已连接",
            serverStatusLine(UiState(connection = ConnectionState.Connected, userName = "admin"))
        )
        assertEquals(
            "重连中",
            serverStatusLine(UiState(connection = ConnectionState.Reconnecting("wait"), userName = null))
        )
    }

    @Test
    fun testNotificationMessageContainsExtractableVerificationCode() {
        val code = "482916"
        val title = "验证码测试"
        val body = "您的 Pulse 测试验证码为 $code，用于验证通知与超级岛显示。"
        assertEquals(code, VerificationCode.extract(title, body))
    }
}
