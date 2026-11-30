package io.github.melos.pulse.data

import io.github.melos.pulse.model.GotifyMessage

/**
 * 内存里的消息**窗口**（库在 SQLite，见 [MessageDao]）。纯逻辑，无网络无 UI。
 * 按 id 降序、去重；maxCount 只是「一次滑动最多在内存里压多少条」的兜底。
 */
class MessageStore(private val maxCount: Int = 5000) {

    private val _messages = mutableListOf<GotifyMessage>()
    private val knownIDs = mutableSetOf<Long>()

    val messages: List<GotifyMessage>
        get() = _messages.toList()

    /** 当前最大消息 id；空仓库为 0 */
    val maxKnownID: Long
        get() = _messages.firstOrNull()?.id ?: 0L

    /** 窗口里最旧的一条；向更旧翻页时当游标 */
    val oldestID: Long
        get() = _messages.lastOrNull()?.id ?: 0L

    /** 换一页（搜索/筛选/刷新时整窗替换） */
    fun reset(messages: List<GotifyMessage>) {
        _messages.clear()
        knownIDs.clear()
        addAll(messages, trimAfter = false)
    }

    /**
     * 往窗口尾部追加更旧的消息（滚动加载）。
     *
     * 这里刻意不 trim：分页时被裁掉的正好是刚追加的旧消息，会导致
     * 「oldestID 不变 → 又请求同一页 → 死循环」。
     */
    fun appendOlder(messages: List<GotifyMessage>) {
        addAll(messages, trimAfter = false)
    }

    private fun addAll(incoming: List<GotifyMessage>, trimAfter: Boolean = true) {
        val fresh = incoming.filter { knownIDs.add(it.id) }
        if (fresh.isEmpty()) return
        _messages.addAll(fresh)
        _messages.sortByDescending { it.id }
        if (trimAfter) trim()
    }

    /** 批量合并（初次加载/重连补拉），返回真正新增的消息（供通知判断） */
    fun merge(incoming: List<GotifyMessage>): List<GotifyMessage> {
        val fresh = incoming.filter { knownIDs.add(it.id) }
        if (fresh.isEmpty()) return emptyList()
        _messages.addAll(fresh)
        _messages.sortByDescending { it.id }
        trim()
        return fresh
    }

    /** WebSocket 单条插入；返回 false 表示 id 已存在（去重） */
    fun insert(message: GotifyMessage): Boolean {
        if (!knownIDs.add(message.id)) return false
        val index = _messages.indexOfFirst { it.id < message.id }
        if (index >= 0) _messages.add(index, message) else _messages.add(message)
        trim()
        return true
    }

    /** 删除单条消息；返回它是否存在于仓库。maxKnownID 随首条消息自动回退 */
    fun remove(id: Long): Boolean {
        val index = _messages.indexOfFirst { it.id == id }
        if (index < 0) return false
        _messages.removeAt(index)
        knownIDs.remove(id)
        return true
    }

    /** 按条件删除（清空某个应用的消息用），返回删掉的条数 */
    fun removeWhere(predicate: (GotifyMessage) -> Boolean): Int {
        val removed = _messages.filter(predicate)
        if (removed.isEmpty()) return 0
        _messages.removeAll(removed.toSet())
        knownIDs.removeAll(removed.map { it.id }.toSet())
        return removed.size
    }

    fun clear() {
        _messages.clear()
        knownIDs.clear()
    }

    private fun trim() {
        if (_messages.size > maxCount) {
            // 淘汰尾部（最旧）的消息，knownIDs 必须同步收缩，
            // 否则被淘汰的 id 永远无法再次进入仓库
            while (_messages.size > maxCount) {
                val removed = _messages.removeAt(_messages.size - 1)
                knownIDs.remove(removed.id)
            }
        }
    }
}
