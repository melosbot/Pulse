package io.github.melos.pulse

import io.github.melos.pulse.data.AppConfig
import io.github.melos.pulse.data.UiState
import io.github.melos.pulse.model.GotifyMessage
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 已读语义：水位线（lastReadMessageID）+ 单独读过的 id 集合。
 * 后者是为了表达「最新两条里，我点开的是旧的那条」。
 */
class ReadStateTest {

    private fun message(id: Long) = GotifyMessage(id = id, message = "m")

    @Test
    fun `水位线以下视为已读`() {
        val state = UiState(
            messages = listOf(message(12), message(11)),
            config = AppConfig(lastReadMessageID = 12)
        )
        assertFalse(state.isUnread(message(12)))
        assertFalse(state.isUnread(message(11)))
        assertFalse(state.hasUnread)
    }

    @Test
    fun `水位线以上默认未读`() {
        val state = UiState(
            messages = listOf(message(13), message(12)),
            config = AppConfig(lastReadMessageID = 11)
        )
        assertTrue(state.isUnread(message(13)))
        assertTrue(state.isUnread(message(12)))
        assertTrue(state.hasUnread)
    }

    @Test
    fun `单独点开的旧消息不再算未读`() {
        val state = UiState(
            messages = listOf(message(15), message(14)),
            config = AppConfig(lastReadMessageID = 0, readMessageIds = setOf(14))
        )
        assertFalse(state.isUnread(message(14)))
        assertTrue(state.isUnread(message(15)))
        assertTrue(state.hasUnread)
    }

    @Test
    fun `单独读过的消息不影响更新的消息`() {
        val state = UiState(
            messages = listOf(message(20), message(15)),
            config = AppConfig(lastReadMessageID = 10, readMessageIds = setOf(15))
        )
        assertFalse(state.isUnread(message(15)))
        assertTrue(state.isUnread(message(20)))
    }

    @Test
    fun `全部读完时没有未读`() {
        val state = UiState(
            messages = listOf(message(15), message(14)),
            config = AppConfig(lastReadMessageID = 0, readMessageIds = setOf(14, 15))
        )
        assertFalse(state.hasUnread)
    }
}
