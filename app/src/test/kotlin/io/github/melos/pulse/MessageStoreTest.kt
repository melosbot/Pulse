package io.github.melos.pulse

import io.github.melos.pulse.data.MessageStore
import io.github.melos.pulse.model.GotifyMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 内存窗口的去重、排序与分页行为 */
class MessageStoreTest {

    private fun msg(id: Long) = GotifyMessage(id = id, appid = 1, title = "t$id", message = "m$id")

    @Test
    fun `乱序合并后按id降序`() {
        val store = MessageStore()
        store.merge(listOf(msg(3), msg(1), msg(5), msg(2)))
        assertEquals(listOf(5L, 3L, 2L, 1L), store.messages.map { it.id })
    }

    @Test
    fun `合并去重且只返回新增`() {
        val store = MessageStore()
        store.merge(listOf(msg(1), msg(2)))
        val added = store.merge(listOf(msg(2), msg(3), msg(3)))
        assertEquals(listOf(3L), added.map { it.id })
        assertEquals(listOf(3L, 2L, 1L), store.messages.map { it.id })
    }

    @Test
    fun `插入保持降序且重复返回false`() {
        val store = MessageStore()
        store.merge(listOf(msg(10), msg(5)))
        assertTrue(store.insert(msg(7)))
        assertEquals(listOf(10L, 7L, 5L), store.messages.map { it.id })
        assertFalse(store.insert(msg(7)))
        assertEquals(3, store.messages.size)
        assertTrue(store.insert(msg(20)))
        assertEquals(20L, store.messages.first().id)
    }

    @Test
    fun `超出上限裁剪最旧`() {
        val store = MessageStore(maxCount = 5)
        store.merge((1L..7L).map { msg(it) })
        assertEquals(listOf(7L, 6L, 5L, 4L, 3L), store.messages.map { it.id })
        // 被裁掉的旧 id 可以重新插入（不在 knownIDs 中），但会立即被再次裁剪
        assertTrue(store.insert(msg(1)))
        assertEquals(listOf(7L, 6L, 5L, 4L, 3L), store.messages.map { it.id })
    }

    @Test
    fun `maxKnownID取最新`() {
        val store = MessageStore()
        assertEquals(0L, store.maxKnownID)
        store.merge(listOf(msg(4), msg(9)))
        assertEquals(9L, store.maxKnownID)
    }

    @Test
    fun `清空后可重新接收同一批消息`() {
        val store = MessageStore()
        store.merge(listOf(msg(1), msg(2)))
        store.clear()
        assertEquals(0L, store.maxKnownID)
        assertEquals(listOf(2L, 1L), store.merge(listOf(msg(1), msg(2))).map { it.id }.sortedDescending())
    }

    @Test
    fun `删除单条后不可再见且可重新插入`() {
        val store = MessageStore()
        store.merge(listOf(msg(1), msg(2), msg(3)))
        assertTrue(store.remove(2))
        assertEquals(listOf(3L, 1L), store.messages.map { it.id })
        assertFalse(store.remove(2))
        assertTrue(store.insert(msg(2)))
        assertEquals(listOf(3L, 2L, 1L), store.messages.map { it.id })
    }

    @Test
    fun `删除最新一条后水位线回退`() {
        val store = MessageStore()
        store.merge(listOf(msg(1), msg(5)))
        assertEquals(5L, store.maxKnownID)
        store.remove(5)
        assertEquals(1L, store.maxKnownID)
        store.remove(1)
        assertEquals(0L, store.maxKnownID)
    }

    @Test
    fun `按应用删除只清掉该应用的消息`() {
        val store = MessageStore()
        store.merge(
            listOf(
                GotifyMessage(id = 1, appid = 1L, title = "a", message = "a"),
                GotifyMessage(id = 2, appid = 2L, title = "b", message = "b"),
                GotifyMessage(id = 3, appid = 1L, title = "c", message = "c")
            )
        )
        val removed = store.removeWhere { it.appid == 1L }
        assertEquals(2, removed)
        assertEquals(listOf(2L), store.messages.map { it.id })
        // 删掉的 id 要能被重新接收（服务器又推回来时不能当成重复）
        assertTrue(store.merge(listOf(GotifyMessage(id = 3, appid = 1L, title = "c", message = "c"))).isNotEmpty())
    }

    @Test
    fun `reset 整窗替换并更新最旧一条`() {
        val store = MessageStore()
        store.merge(listOf(msg(9), msg(8)))
        store.reset(listOf(msg(3), msg(2), msg(1)))
        assertEquals(listOf(3L, 2L, 1L), store.messages.map { it.id })
        assertEquals(1L, store.oldestID)
        // 换页后被换掉的 id 可以再次进来（库里重新查到同一批不会丢）
        assertTrue(store.merge(listOf(msg(9))).isNotEmpty())
    }

    @Test
    fun `appendOlder 追加更旧消息并保持降序`() {
        val store = MessageStore()
        store.reset(listOf(msg(10), msg(9)))
        store.appendOlder(listOf(msg(8), msg(7)))
        assertEquals(listOf(10L, 9L, 8L, 7L), store.messages.map { it.id })
        assertEquals(7L, store.oldestID)
    }

    @Test
    fun `appendOlder 不受窗口上限影响`() {
        val store = MessageStore(maxCount = 2)
        store.reset(listOf(msg(10), msg(9)))
        store.appendOlder(listOf(msg(8), msg(7)))
        // 分页时裁掉刚追加的旧消息会导致 oldestID 不动、反复请求同一页
        assertEquals(listOf(10L, 9L, 8L, 7L), store.messages.map { it.id })
        assertEquals(7L, store.oldestID)
    }
}
