package io.github.melos.pulse.data

import io.github.melos.pulse.model.GotifyApplication
import io.github.melos.pulse.model.GotifyMessage
import io.github.melos.pulse.model.ServerInfo
import io.github.melos.pulse.net.GotifyClient
import io.github.melos.pulse.net.GotifyError
import io.github.melos.pulse.notify.FocusLog
import io.github.melos.pulse.notify.NotificationService
import java.time.LocalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface ConnectionState {
    data object Checking : ConnectionState
    data class Unconfigured(val hint: String) : ConnectionState
    data object Connected : ConnectionState
    data class Reconnecting(val hint: String) : ConnectionState
    data class Failed(val hint: String) : ConnectionState
}

data class UiState(
    val connection: ConnectionState = ConnectionState.Checking,
    val messages: List<GotifyMessage> = emptyList(),
    val apps: Map<Long, GotifyApplication> = emptyMap(),
    val config: AppConfig = AppConfig(),
    /** 服务器返回的当前用户名，设置页「当前状态」用；未连上时为 null */
    val userName: String? = null,
    /** 更旧的消息还能不能继续翻（列表滚到底自动加载） */
    val hasMore: Boolean = false,
    /** 正在加载下一页 */
    val loadingMore: Boolean = false,
    /** 本地库里累计缓存了多少条 */
    val totalMessages: Int = 0,
    /** 库里有消息的应用 id，通知页筛选弹层用 */
    val messageAppIds: List<Long> = emptyList()
) {
    val statusText: String
        get() = when (val c = connection) {
            is ConnectionState.Checking -> "检查中…"
            is ConnectionState.Unconfigured -> c.hint
            is ConnectionState.Connected -> "已连接"
            is ConnectionState.Reconnecting -> c.hint
            is ConnectionState.Failed -> c.hint
        }

    val hasUnread: Boolean
        get() = messages.any { isUnread(it) }

    /** 水位线以上、并且没被单独点开过，才算未读 */
    fun isUnread(message: GotifyMessage): Boolean =
        message.id > config.lastReadMessageID && message.id !in config.readMessageIds

    fun appName(appid: Long): String = apps[appid]?.name ?: "应用 $appid"
}

data class ApplicationMessagePage(
    val messages: List<GotifyMessage>,
    val nextSince: Long?,
    val hasMore: Boolean,
    val warning: String? = null
)

/**
 * 唯一数据源，Application 级单例。
 *
 * Android 上 Activity 会随转屏、退后台、内存回收而销毁重建，所以连接不能放在 UI 层：
 * WebSocketService 持有长连接，把流事件转发到这里；UI 只观察 [state]。
 *
 * 所有状态变更都在 [mutex] 内串行执行，流事件与手动刷新不会交错写状态。
 */
class GotifyRepository(
    private val settings: AppSettings,
    private val notifier: NotificationService,
    private val messageDao: MessageDao
) {
    private val mutex = Mutex()

    /**
     * 本机创建过、且还记得私钥形式的应用 Token。
     *
     * gotify 的应用 Token 是一对 ED25519 密钥：创建时返回的是**私钥形式**（能推送），
     * 之后 `GET` / `PUT` / 换头像回包里带的是**公钥形式**（拿它推送会 401）。
     * 也就是说 Token 只在创建那一刻能拿到，写操作并不会重置它。
     * 所以这里只缓存创建回包里的值，其它路径一律不覆盖。
     */
    private val knownTokens = mutableMapOf<Long, String>()
    /** 内存窗口：库里是全量，这里只放当前这一屏能看到的 */
    private val store = MessageStore()
    private var hasMore = false
    private var loadingMore = false
    private var totalMessages = 0
    private var messageAppIds: List<Long> = emptyList()
    private var messageQuery = ""
    private var messageFilter: Set<Long> = emptySet()

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    @Volatile
    private var client: GotifyClient? = null
    private var lastIdentity: String? = null

    /**
     * 通知基线：id 大于基线的补拉消息都是新消息，要通知。
     * null = 初始加载失败、基线未知，此时退化为 pendingStreamNotifyIDs 补偿。
     */
    private var notifyBaseline: Long? = null

    /**
     * 空仓库补拉合并进来的消息 id：按历史消息处理不通知，但其中随后出现
     * 缓冲流事件的（说明是补拉期间刚到达的新消息）须补发通知恰好一次。
     */
    private val pendingStreamNotifyIDs = mutableSetOf<Long>()

    val currentClient: GotifyClient?
        get() = client

    /**
     * 重读配置、验证连接、加载应用与消息。返回 true 表示可以启动实时流。
     */
    suspend fun refresh(): Boolean = mutex.withLock {
        val config = settings.current()
        FocusLog.trace("repo", "refresh 开始 url=${config.serverURL} 已配置=${config.isConfigured}")
        // 进程刚起来时 lastIdentity 是空的：先把缓存记着的身份读回来，
        // 否则下面会误判成「换了服务器」，每次冷启动都把本地缓存清掉
        if (lastIdentity == null) {
            lastIdentity = messageDao.cachedIdentity()
        }
        publish(config = config, connection = ConnectionState.Checking)

        if (config.identity != lastIdentity) {
            // 旧服务器的消息/应用/水位线对新服务器毫无意义，全部作废。
            // 首次启动 lastIdentity 为 null 也走本分支，须跳过归零，
            // 否则每次启动都会清掉持久化的已读水位线
            store.clear()
            messageDao.removeAll()
            pendingStreamNotifyIDs.clear()
            notifyBaseline = null
            var effective = config
            if (lastIdentity != null &&
                (config.lastReadMessageID != 0L || config.readMessageIds.isNotEmpty())
            ) {
                settings.update { it.copy(lastReadMessageID = 0L, readMessageIds = emptySet()) }
                effective = config.copy(lastReadMessageID = 0L, readMessageIds = emptySet())
            }
            lastIdentity = config.identity
            messageDao.setCachedIdentity(config.identity)
            publish(config = effective, apps = emptyMap(), userName = null)
        } else if (store.messages.isEmpty() && messageDao.count() > 0) {
            // 身份没变：先用本地缓存把窗口填上再发请求，
            // 冷启动不该先白屏等网络
            reloadWindow()
            publish()
        }

        if (!config.isConfigured) {
            client = null
            publish(
                connection = ConnectionState.Unconfigured("未配置：请先填写服务器地址与 Client Token"),
                userName = null
            )
            return@withLock false
        }

        val newClient = GotifyClient(config.serverURL, config.clientToken)
        client = newClient

        val user = try {
            newClient.currentUser()
        } catch (e: GotifyError.Unauthorized) {
            publish(connection = ConnectionState.Failed("Token 无效（401）"), userName = null)
            return@withLock false
        } catch (e: GotifyError.Http) {
            publish(connection = ConnectionState.Failed("连接失败：HTTP ${e.code}，稍后自动重试"))
            return@withLock true // 5xx 等瞬时错误交给流的重连退避
        } catch (e: Exception) {
            publish(connection = ConnectionState.Failed("无法连接服务器，稍后自动重试"))
            return@withLock true
        }
        publish(connection = ConnectionState.Connected, userName = user.name)

        // 同一身份重复 refresh 时保留旧基线：流取消间隙到达的消息也要通知
        val priorBaseline = notifyBaseline
        val fresh = loadInitial(newClient)
        if (fresh != null) {
            if (priorBaseline != null) {
                fresh.filter { it.id > priorBaseline }.sortedBy { it.id }.forEach { notifyIfEnabled(it) }
            }
            // 加载成功即知道服务器此刻的消息上界（空历史时为 0）
            notifyBaseline = messageDao.maxId()
        } else {
            notifyBaseline = null
            publish(connection = ConnectionState.Reconnecting("消息加载失败，等待实时流补拉"))
        }
        true
    }

    /** 实时流连上：REST 补拉断线期间遗漏的消息 */
    suspend fun onStreamConnected() = mutex.withLock {
        val client = this.client ?: return@withLock
        publish(connection = ConnectionState.Connected)

        val maxID = messageDao.maxId()
        var backfill: List<GotifyMessage>? = null
        // 瞬时失败重试三次；空仓库时直接拉最新页，否则从最新页回翻
        for (attempt in 0 until 3) {
            backfill = try {
                if (maxID > 0) client.messagesNewer(maxID) else client.messages(limit = 100).messages
            } catch (_: Exception) {
                null
            }
            if (backfill != null) break
            delay(2000L * (attempt + 1))
        }

        if (state.value.apps.isEmpty()) reloadApps(client)

        if (backfill == null) {
            // 实时流仍在，仅补拉失败：提示手动刷新，不中断连接
            publish(connection = ConnectionState.Reconnecting("消息补拉失败，可下拉刷新"))
            return@withLock
        }

        val fresh = messageDao.insertAll(backfill)
        reloadWindow()
        // 补拉中出现未知 appid（断线期间新建的应用）先重拉元数据，列表和通知才有正确应用名
        if (fresh.any { state.value.apps[it.appid] == null }) reloadApps(client)

        val baseline = notifyBaseline
        if (baseline != null) {
            // 基线已知：id 大于基线的都是新消息，补发通知；与缓冲流事件互斥恰好一次
            fresh.filter { it.id > baseline }.sortedBy { it.id }.forEach { notifyIfEnabled(it) }
        } else {
            // 基线未知（初始加载失败）：补拉内容新旧莫辨，不直接通知；
            // 其中随后出现缓冲流事件的由 onStreamMessage 补发
            pendingStreamNotifyIDs.clear()
            pendingStreamNotifyIDs.addAll(fresh.map { it.id })
        }
        notifyBaseline = messageDao.maxId()
        publish()
    }

    /** 收到实时消息 */
    suspend fun onStreamMessage(message: GotifyMessage) = mutex.withLock {
        val isNew = messageDao.insert(message)
        if (isNew && matchesCurrentView(message)) {
            store.insert(message)
            totalMessages = messageDao.count()
        }
        val compensate = !isNew && pendingStreamNotifyIDs.remove(message.id)
        if (isNew || compensate) {
            if (state.value.apps[message.appid] == null) {
                client?.let { reloadApps(it) }
            }
            notifyIfEnabled(message)
        }
        // 刻意不在这里更新 notifyBaseline：null 表示"基线未知"，是 pendingStreamNotifyIDs
        // 补偿机制的开关，在这里赋值会把它关掉。基线只由 onStreamConnected 末尾统一推进。
        publish()
    }

    suspend fun onStreamDisconnected(reason: String) = mutex.withLock {
        publish(connection = ConnectionState.Reconnecting(reason))
    }

    /** 把水位线推到当前最大消息 id：之后到达的消息才算未读（ADR-009） */
    suspend fun markAllRead() = mutex.withLock {
        val newest = messageDao.maxId()
        settings.update { it.copy(lastReadMessageID = newest, readMessageIds = emptySet()) }
        publish(config = settings.current())
    }

    /**
     * 打开详情即已读。水位线不动，只在 readMessageIds 里记一笔，
     * 让「读过旧消息、更新的仍未读」可以被表达。
     */
    suspend fun markRead(messageId: Long) = mutex.withLock {
        val config = settings.current()
        if (messageId <= config.lastReadMessageID || messageId in config.readMessageIds) {
            return@withLock
        }
        val ids = (config.readMessageIds + messageId)
            .filter { it > config.lastReadMessageID }
            .takeLast(MAX_READ_IDS)
            .toSet()
        settings.update { it.copy(readMessageIds = ids) }
        publish(config = settings.current())
    }

    /**
     * 删除一条消息：先删服务器，再清本地缓存与通知。
     * 服务器删除失败（离线、5xx）时保留本地消息，让用户能重试，
     * 而不是删完本地、服务器上却还在、下次刷新又冒出来。
     */
    suspend fun deleteMessage(messageId: Long): Result<Unit> = mutex.withLock {
        val api = client ?: return@withLock Result.failure(IllegalStateException("未连接到服务器"))
        try {
            api.deleteMessage(messageId)
        } catch (e: Exception) {
            return@withLock Result.failure(e)
        }
        messageDao.remove(messageId)
        store.remove(messageId)
        totalMessages = messageDao.count()
        messageAppIds = messageDao.appIds()
        notifier.cancelMessage(messageId)
        publish()
        Result.success(Unit)
    }

    /** 通知页搜索：改关键词后重载第一页（库是唯一真相，窗口只放一页） */
    suspend fun setMessageQuery(query: String) = mutex.withLock {
        if (query == messageQuery) return@withLock
        messageQuery = query
        reloadWindow()
        publish()
    }

    /** 通知页按来源筛选（多选）；空集合表示不筛 */
    suspend fun setMessageFilter(appIds: Set<Long>) = mutex.withLock {
        if (appIds == messageFilter) return@withLock
        messageFilter = appIds
        reloadWindow()
        publish()
    }

    /** 滚到底：从库里取更旧的一页；库里没有了就往服务器补拉一次 */
    suspend fun loadOlder() = mutex.withLock {
        if (!hasMore || loadingMore) return@withLock
        loadingMore = true
        publish()
        try {
            val before = store.oldestID
            if (before <= 0) {
                hasMore = false
                return@withLock
            }
            var page = pageFor(beforeId = before)
            if (page.isEmpty() && messageQuery.isBlank() && messageFilter.isEmpty()) {
                val api = client
                if (api != null) {
                    val older = runCatching {
                        api.messages(limit = 100, since = before).messages
                    }.getOrNull().orEmpty()
                    if (older.isNotEmpty()) {
                        messageDao.insertAll(older)
                        page = pageFor(beforeId = before)
                    }
                }
            }
            store.appendOlder(page.take(PAGE_SIZE))
            // 只有「最旧一条真的往前挪了」才继续翻，否则说明库里已经到底，
            // 再请求也是同一页（筛选/搜索状态下尤其容易空转）
            hasMore = page.size > PAGE_SIZE && store.oldestID < before
            totalMessages = messageDao.count()
        } finally {
            loadingMore = false
            publish()
        }
    }

    /**
     * 立即从本地 SQLite 读取指定应用的一页缓存消息（不发网络、不排队等网络锁），
     * 供应用消息页首屏秒开与离线翻页使用。
     */
    suspend fun cachedApplicationMessages(
        appId: Long,
        since: Long? = null,
        limit: Int = PAGE_SIZE
    ): ApplicationMessagePage = withContext(Dispatchers.IO) {
        val page = cachedApplicationMessagePage(appId, since, limit)
        page.copy(hasMore = page.hasMore || (client != null && page.messages.isNotEmpty()))
    }

    /**
     * 按应用分页读取消息（SQLite 优先 + 后台增量同步）：
     * - 首屏同步（`since == null`）：在 `mutex` 之外向服务器增量补拉最新消息（最多回翻 3 页以填平
     *   与本地最大 id 之间的空洞），入库后再回读本地第一页；网络失败时保留已有缓存。
     * - 往更旧翻页（`since != null`）：先查 SQLite，有本地数据直接秒返回；本地翻空才请求服务器补拉。
     */
    suspend fun applicationMessagePage(
        appId: Long,
        since: Long?,
        limit: Int = PAGE_SIZE
    ): Result<ApplicationMessagePage> {
        val cached = withContext(Dispatchers.IO) {
            cachedApplicationMessagePage(appId, since, limit)
        }
        val api = client ?: return Result.success(cached)

        // 翻更旧页时优先消费本地 SQLite 缓存，库里翻到底再向服务器补拉
        if (since != null && cached.messages.isNotEmpty()) {
            return Result.success(cached.copy(hasMore = cached.hasMore || true))
        }

        val localMaxId = if (since == null) cached.messages.firstOrNull()?.id ?: 0L else 0L
        return try {
            val fetched = mutableListOf<GotifyMessage>()
            var cursor = since
            var serverHasMore = false
            val maxPages = if (since == null && localMaxId > 0L) APP_SYNC_MAX_PAGES else 1
            for (pageIndex in 0 until maxPages) {
                val response = api.applicationMessages(appId = appId, limit = limit, since = cursor)
                fetched += response.messages
                val nextCursor = response.paging.since ?: response.messages.lastOrNull()?.id
                serverHasMore = response.messages.size >= limit && nextCursor != null && nextCursor != cursor
                if (!serverHasMore) break
                val oldestFetched = response.messages.lastOrNull()?.id ?: break
                if (since == null && localMaxId > 0L && oldestFetched <= localMaxId) break
                cursor = nextCursor
            }

            val resultPage = mutex.withLock {
                if (client !== api) {
                    return@withLock cachedApplicationMessagePage(appId, since, limit)
                }
                if (fetched.isNotEmpty()) {
                    messageDao.insertAll(fetched)
                    totalMessages = messageDao.count()
                    messageAppIds = messageDao.appIds()
                    publish()
                }
                if (since == null) {
                    val refreshed = cachedApplicationMessagePage(appId, null, limit)
                    refreshed.copy(hasMore = refreshed.hasMore || serverHasMore)
                } else {
                    val nextSince = fetched.lastOrNull()?.id
                    ApplicationMessagePage(
                        messages = fetched,
                        nextSince = nextSince,
                        hasMore = serverHasMore
                    )
                }
            }
            Result.success(resultPage)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FocusLog.trace("repo", "应用消息加载失败 app=$appId")
            if (cached.messages.isNotEmpty()) {
                Result.success(cached.copy(warning = e.message ?: "网络错误"))
            } else {
                Result.failure(e)
            }
        }
    }

    /** 详情页使用：优先命中内存窗口，否则从消息库读取完整缓存消息。 */
    suspend fun findMessage(messageId: Long): GotifyMessage? = mutex.withLock {
        store.messages.firstOrNull { it.id == messageId } ?: messageDao.message(messageId)
    }

    private fun cachedApplicationMessagePage(
        appId: Long,
        since: Long?,
        limit: Int
    ): ApplicationMessagePage {
        val cached = messageDao.page(limit = limit + 1, beforeId = since, appIds = setOf(appId))
        val messages = cached.take(limit)
        return ApplicationMessagePage(
            messages = messages,
            nextSince = messages.lastOrNull()?.id,
            hasMore = cached.size > limit
        )
    }

    /** 导出用：库里的全部消息（按 id 降序） */
    suspend fun exportMessages(): List<GotifyMessage> = messageDao.all()

    /**
     * 只验证一组地址/Token 能不能连上，不改动已保存的配置（设置页的「测试」）。
     * IO 留在仓库层，UI 只拿结果文案。
     */
    suspend fun testConnection(serverURL: String, clientToken: String): Result<String> {
        if (serverURL.isBlank() || clientToken.isBlank()) {
            return Result.failure(IllegalStateException("请先填写服务器地址与 Client Token"))
        }
        return try {
            Result.success(GotifyClient(serverURL, clientToken).currentUser().name)
        } catch (e: GotifyError.Unauthorized) {
            Result.failure(IllegalStateException("Token 无效（401）"))
        } catch (e: GotifyError.Http) {
            Result.failure(IllegalStateException("连接失败：HTTP ${e.code}"))
        } catch (e: Exception) {
            Result.failure(IllegalStateException("无法连接服务器，请检查地址与网络"))
        }
    }

    /**
     * 应用管理（POST/PUT/DELETE /application）。改完立刻重拉一次列表，
     * 让首页的「来源应用名」和设置页的应用列表同时刷新。
     */
    suspend fun createApplication(
        name: String,
        description: String,
        defaultPriority: Int = 0
    ): Result<GotifyApplication> = mutex.withLock {
        val client = client ?: return@withLock Result.failure(IllegalStateException("请先配置服务器"))
        runCatching {
            // sortKey 必须由客户端显式给出：服务端自己算键时会先解析「表里最大的 sortKey」，
            // 遇到历史遗留的坏键就直接 500（旧版本拖拽排序留下的 0000 / tmp-…）。
            val existing = repairSortKeysIfNeeded(client, client.applications())
            val created = client.createApplication(
                name = name.trim(),
                description = description.trim(),
                defaultPriority = defaultPriority,
                sortKey = SortKeys.between(existing.maxOfOrNull { it.sortKey }, null)
            )
            created.token.takeIf { it.isNotBlank() }?.let { knownTokens[created.id] = it }
            reloadApps(client)
            created
        }
    }

    suspend fun updateApplication(
        id: Long,
        name: String,
        description: String,
        defaultPriority: Int = 0
    ): Result<Unit> = mutex.withLock {
        val client = client ?: return@withLock Result.failure(IllegalStateException("请先配置服务器"))
        runCatching {
            client.updateApplication(
                id = id,
                name = name.trim(),
                description = description.trim(),
                defaultPriority = defaultPriority
            )
            // 回包里的 token 是公钥形式，不能推送也不能展示，直接丢弃
            reloadApps(client)
        }
    }

    /**
     * 上传应用头像（multipart，字段名 file）。
     * 图片原样上传，不做缩放/转码；服务端只接受 .png/.jpg/.jpeg 的文件名后缀。
     */
    suspend fun uploadApplicationImage(id: Long, bytes: ByteArray, mime: String): Result<Unit> =
        mutex.withLock {
            val client = client ?: return@withLock Result.failure(IllegalStateException("请先配置服务器"))
            runCatching {
                client.uploadApplicationImage(id = id, bytes = bytes, mime = mime)
                // 同上：回包 token 是公钥形式，丢弃
                reloadApps(client)
            }
        }

    suspend fun reloadConfig() = mutex.withLock {
        publish(config = settings.current())
    }

    /** 返回本次真正新入库的消息（供通知判断）；null 表示消息列表加载失败 */
    private suspend fun loadInitial(client: GotifyClient): List<GotifyMessage>? {
        reloadApps(client)
        val page = try {
            client.messages(limit = 100)
        } catch (_: Exception) {
            return null
        }
        val fresh = messageDao.insertAll(page.messages)
        reloadWindow()
        publish()
        return fresh
    }

    /** 当前搜索/筛选下的一页（多取一条用来判断还有没有更旧的） */
    private fun pageFor(beforeId: Long? = null): List<GotifyMessage> {
        val keyword = messageQuery.takeIf { it.isNotBlank() }
        val appSearchIds = keyword
            ?.let { q -> _state.value.apps.values.filter { it.name.contains(q, true) }.map { it.id } }
            ?.toSet()
            .orEmpty()
        return messageDao.page(
            limit = PAGE_SIZE + 1,
            beforeId = beforeId,
            appIds = messageFilter,
            appSearchIds = appSearchIds,
            query = keyword
        )
    }

    /** 重新取第一页，替换内存窗口 */
    private fun reloadWindow() {
        val page = pageFor()
        store.reset(page.take(PAGE_SIZE))
        hasMore = page.size > PAGE_SIZE
        totalMessages = messageDao.count()
        messageAppIds = messageDao.appIds()
    }

    /** 实时消息是否落在当前搜索/筛选里（落在里面才需要进窗口） */
    private fun matchesCurrentView(message: GotifyMessage): Boolean {
        if (messageFilter.isNotEmpty() && message.appid !in messageFilter) return false
        val keyword = messageQuery
        if (keyword.isBlank()) return true
        if ((message.title ?: "").contains(keyword, true)) return true
        if (message.message.contains(keyword, true)) return true
        return _state.value.appName(message.appid).contains(keyword, true)
    }

    private suspend fun reloadApps(client: GotifyClient) {
        val list = try {
            client.applications()
        } catch (e: Exception) {
            FocusLog.trace("repo", "应用列表加载失败 ${e::class.simpleName}: ${e.message}")
            return
        }
        FocusLog.trace("repo", "应用列表 ${list.size} 个")
        // 服务端返回的 token 是公钥形式（推送会 401），只保留本机创建时拿到的私钥形式
        publish(apps = list.associate { app -> app.id to app.copy(token = knownTokens[app.id].orEmpty()) })
    }

    private fun describe(state: ConnectionState): String = when (state) {
        is ConnectionState.Unconfigured -> state.hint
        is ConnectionState.Reconnecting -> state.hint
        is ConnectionState.Failed -> state.hint
        ConnectionState.Checking, ConnectionState.Connected -> ""
    }

    private companion object {
        /** 一次滑动的分页大小 */
        const val PAGE_SIZE = 50

        /** 应用消息首屏增量同步最多回翻的页数，避免久未打开时拉取过多历史阻塞 */
        const val APP_SYNC_MAX_PAGES = 3

        /** 水位线以上单独读过的 id 最多记这么多 */
        const val MAX_READ_IDS = 200
    }

    /** 所有新消息通知的统一出口：总开关与免打扰时段在此生效，声音与震动交给系统渠道管理 */
    private fun notifyIfEnabled(message: GotifyMessage) {
        val config = _state.value.config
        if (!config.notificationsEnabled) return
        val now = LocalTime.now()
        val nowMinutes = now.hour * 60 + now.minute
        // 免打扰时段内普通/低优先级静音送达；高优先级（8+）仍正常提醒（借鉴 gotify-plus）
        val quietSilent = config.quietHoursEnabled &&
            message.displayPriority < 8 &&
            isInQuietHours(nowMinutes, config.quietStartMinutes, config.quietEndMinutes)
        notifier.notifyMessage(
            message = message,
            appName = _state.value.appName(message.appid),
            sound = true,
            vibrate = true,
            silent = quietSilent
        )
    }

    private fun publish(
        connection: ConnectionState? = null,
        config: AppConfig? = null,
        apps: Map<Long, GotifyApplication>? = null,
        userName: String? = _state.value.userName
    ) {
        if (connection != null && connection != _state.value.connection) {
            FocusLog.trace("repo", "连接状态 -> ${connection::class.simpleName} ${describe(connection)}")
        }
        _state.value = _state.value.copy(
            connection = connection ?: _state.value.connection,
            config = config ?: _state.value.config,
            apps = apps ?: _state.value.apps,
            userName = userName,
            messages = store.messages,
            hasMore = hasMore,
            loadingMore = loadingMore,
            totalMessages = totalMessages,
            messageAppIds = messageAppIds
        )
    }

    /**
     * 清空全部消息（DELETE /message）。服务器优先：删不掉就保留本地，
     * 免得「本地空了、服务器还在」，下次刷新又全部冒出来。
     */
    suspend fun clearAllMessages(): Result<Int> = mutex.withLock {
        val api = client ?: return@withLock Result.failure(IllegalStateException("未连接到服务器"))
        val windowIds = store.messages.map { it.id }
        try {
            api.deleteAllMessages()
        } catch (e: Exception) {
            return@withLock Result.failure(e)
        }
        val removed = messageDao.removeAll()
        store.clear()
        totalMessages = 0
        messageAppIds = emptyList()
        hasMore = false
        windowIds.forEach { notifier.cancelMessage(it) }
        publish()
        Result.success(removed)
    }

    /** 清空某个应用下的全部消息（DELETE /application/{id}/message） */
    suspend fun clearApplicationMessages(appId: Long): Result<Unit> = mutex.withLock {
        val api = client ?: return@withLock Result.failure(IllegalStateException("未连接到服务器"))
        val notificationIds = messageDao.idsByApp(appId)
        try {
            api.deleteApplicationMessages(appId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withLock Result.failure(e)
        }
        messageDao.removeByApp(appId)
        notificationIds.forEach(notifier::cancelMessage)
        reloadWindow()
        publish()
        Result.success(Unit)
    }

    /**
     * 手动排序（长按拖拽）：按给定 id 顺序重排。
     *
     * 服务端的 `sortKey` 是 fractional indexing 键（顺序 = 字典序），没有「算中间值」的接口，
     * 所以把整张表重编号成 a0、a1…（[SortKeys] 保证每个键都是服务端能解析的）。
     * 只写真的变了的那些（写完全量 reload 一次，保证与服务端一致）。
     */
    suspend fun reorderApplications(orderedIds: List<Long>): Result<Unit> = mutex.withLock {
        val api = client ?: return@withLock Result.failure(IllegalStateException("请先配置服务器"))
        // 用服务器上的全量应用列表来重编号：sort_key 上有 (user_id, sort_key) 唯一索引，
        // 只重排界面上这几个应用，会把「别人」的 key 留在地雷位置，
        // 第一次写入就 400 sort key is not unique。
        val serverApps = try {
            api.applications()
        } catch (e: Exception) {
            return@withLock Result.failure(e)
        }
        val byId = serverApps.associateBy { it.id }
        val ordered = orderedIds.mapNotNull { byId[it] } +
            serverApps.filter { it.id !in orderedIds }.sortedWith(compareBy({ it.sortKey }, { it.id }))
        if (ordered.size < 2) return@withLock Result.success(Unit)
        try {
            renumberSortKeys(api, ordered)
        } catch (e: Exception) {
            return@withLock Result.failure(e)
        }
        reloadApps(api)
        Result.success(Unit)
    }

    /**
     * 修复历史遗留的非法 sortKey。
     *
     * `PUT /application/{id}` 的 sortKey 服务端**不校验**，旧版本写下的 `0000`、`tmp-…`
     * 会被原样存进库；但 `POST /application` 会拿「最大的 sortKey」去解析，解析失败就是
     * 整台服务器都建不了应用（500 `invalid order key head`）。这里按服务端同一种排序
     * （sort_key, id）把整张表重编号成合法键，界面上的顺序不变。
     */
    private suspend fun repairSortKeysIfNeeded(
        api: GotifyClient,
        apps: List<GotifyApplication>
    ): List<GotifyApplication> {
        if (apps.isEmpty()) return apps
        val broken = apps.count { !SortKeys.isValid(it.sortKey) }
        if (broken == 0) return apps
        FocusLog.trace("apps", "$broken 个应用的 sortKey 不合法，按现有顺序重编号")
        return renumberSortKeys(api, apps.sortedWith(compareBy({ it.sortKey }, { it.id })))
    }

    /**
     * 按给定顺序把整张表的 sortKey 重编号成 a0、a1…，返回带新键的列表。
     *
     * (user_id, sort_key) 是唯一索引，直接按目标顺序写会撞上「还没改掉」的旧键，
     * 所以先用 [SortKeys.tempKeys] 挪到一组高位临时键，再写最终键。
     */
    private suspend fun renumberSortKeys(
        api: GotifyClient,
        ordered: List<GotifyApplication>
    ): List<GotifyApplication> {
        val keys = SortKeys.sequence(ordered.size)
        val targets = ordered.mapIndexed { index, app -> app.id to keys[index] }.toMap()
        val changes = ordered.filter { targets.getValue(it.id) != it.sortKey }
        if (changes.isEmpty()) return ordered
        val temps = SortKeys.tempKeys(changes.size)
        changes.forEachIndexed { index, app ->
            api.updateApplication(app.id, app.name, app.description, app.defaultPriority, temps[index])
        }
        changes.forEach { app ->
            api.updateApplication(app.id, app.name, app.description, app.defaultPriority, targets.getValue(app.id))
        }
        return ordered.map { it.copy(sortKey = targets.getValue(it.id)) }
    }

    /** 服务器概览：合并 version / gotifyinfo / health 三个公开接口 */
    suspend fun serverInfo(): Result<ServerInfo> {
        val api = client ?: return Result.failure(IllegalStateException("未连接到服务器"))
        return try {
            val version = api.version()
            val info = api.gotifyInfo()
            val health = api.health()
            Result.success(
                ServerInfo(
                    version = version.version,
                    buildDate = version.buildDate,
                    localAuth = info.localAuth,
                    oidc = info.oidc,
                    health = health.health,
                    database = health.database
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 发送一条包含验证码的测试通知：用当前客户端 Token + 目标 appid POST /message。
     * 包含 6 位随机验证码，便于返回桌面后直接验证「推送 → 通知 → 焦点/超级岛」整条链路。
     */
    suspend fun sendTestMessage(appId: Long): Result<Long> {
        val api = client ?: return Result.failure(IllegalStateException("未连接到服务器"))
        val code = generateTestVerificationCode()
        val (title, body) = buildTestMessageContent(code)
        return try {
            val message = api.postMessage(
                appId = appId,
                title = title,
                message = body
            )
            Result.success(message.id)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    internal fun generateTestVerificationCode(): String =
        kotlin.random.Random.nextInt(100_000, 1_000_000).toString()

    internal fun buildTestMessageContent(code: String): Pair<String, String> =
        "验证码测试" to "您的 Pulse 测试验证码为 $code，用于验证通知与超级岛显示。"
}
