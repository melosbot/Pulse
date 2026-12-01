package io.github.melos.pulse.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import io.github.melos.pulse.model.GotifyJson
import io.github.melos.pulse.model.GotifyMessage
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull

/**
 * 消息持久层。用系统自带的 SQLite（不引第三方 ORM）：
 * 一张 messages 表，按 id 降序取页，够用且零依赖。
 */
interface MessageDao {

    /** 批量写入，返回真正新增的消息（按 id 去重，已存在的跳过） */
    fun insertAll(messages: List<GotifyMessage>): List<GotifyMessage>

    /** 单条写入；返回 false 表示 id 已存在 */
    fun insert(message: GotifyMessage): Boolean

    /**
     * 取一页，按 id 降序。
     *
     * @param beforeId 只取 id 小于它的（往更旧翻页），null 表示从最新开始
     * @param appIds 非空时只取这些来源应用的消息
     * @param appSearchIds 关键词命中的应用 id（用于按应用名搜索）
     * @param query 关键词，命中标题/正文/上述应用 id
     */
    fun page(
        limit: Int,
        beforeId: Long? = null,
        appIds: Set<Long> = emptySet(),
        appSearchIds: Set<Long> = emptySet(),
        query: String? = null
    ): List<GotifyMessage>

    /** 详情页按 id 回读；消息可能已离开内存窗口但仍在 SQLite。 */
    fun message(id: Long): GotifyMessage?

    /** 清空应用消息后撤销对应的系统通知。 */
    fun idsByApp(appId: Long): List<Long>

    fun remove(id: Long): Boolean

    fun removeAll(): Int

    fun removeByApp(appId: Long): Int

    /** 库里最大的消息 id（空库为 0）；未读水位线、通知基线都用它 */
    fun maxId(): Long

    /** 库里最小的消息 id（空库为 0）；向服务器补拉更旧消息时当 since 用 */
    fun minId(): Long

    fun count(): Int

    /**
     * 这份缓存属于哪个 (服务器地址 + 令牌)。
     * 冷启动时先读它：同一身份就保留缓存直接上屏，身份换了才整个丢弃。
     */
    fun cachedIdentity(): String?

    fun setCachedIdentity(identity: String)

    /** 库里有消息的全部应用 id（通知页筛选弹层用） */
    fun appIds(): List<Long>

    /** 全量导出用，按 id 降序 */
    fun all(): List<GotifyMessage>
}

class MessageDb(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE messages (
                id INTEGER PRIMARY KEY,
                appid INTEGER NOT NULL,
                title TEXT,
                message TEXT NOT NULL,
                priority INTEGER NOT NULL,
                date TEXT NOT NULL,
                extras TEXT
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_messages_appid ON messages(appid, id DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // 只有 v1，重建即可；消息是可重新拉取的缓存，不做迁移
        db.execSQL("DROP TABLE IF EXISTS messages")
        onCreate(db)
    }

    private companion object {
        const val DB_NAME = "pulse_messages.db"
        const val DB_VERSION = 1
    }
}

class SqliteMessageDao(private val helper: MessageDb) : MessageDao {

    override fun insertAll(messages: List<GotifyMessage>): List<GotifyMessage> {
        if (messages.isEmpty()) return emptyList()
        val fresh = mutableListOf<GotifyMessage>()
        helper.writableDatabase.inTransaction {
            messages.forEach { message ->
                if (insertRow(message) != -1L) fresh += message
            }
        }
        return fresh
    }

    override fun insert(message: GotifyMessage): Boolean = insertRow(message) != -1L

    private fun insertRow(message: GotifyMessage): Long = helper.writableDatabase.insertWithOnConflict(
        "messages",
        null,
        message.toValues(),
        SQLiteDatabase.CONFLICT_IGNORE
    )

    override fun page(
        limit: Int,
        beforeId: Long?,
        appIds: Set<Long>,
        appSearchIds: Set<Long>,
        query: String?
    ): List<GotifyMessage> {
        val where = mutableListOf<String>()
        val args = mutableListOf<String>()

        beforeId?.let {
            where += "id < ?"
            args += it.toString()
        }
        if (appIds.isNotEmpty()) {
            where += "appid IN (${appIds.joinToString(",")})"
        }
        val keyword = query?.trim().orEmpty()
        if (keyword.isNotEmpty()) {
            val like = "%$keyword%"
            val clauses = mutableListOf("title LIKE ?", "message LIKE ?")
            args += like
            args += like
            if (appSearchIds.isNotEmpty()) {
                clauses += "appid IN (${appSearchIds.joinToString(",")})"
            }
            where += "(${clauses.joinToString(" OR ")})"
        }

        val sql = buildString {
            append("SELECT id, appid, title, message, priority, date, extras FROM messages")
            if (where.isNotEmpty()) append(" WHERE ").append(where.joinToString(" AND "))
            append(" ORDER BY id DESC LIMIT ?")
        }
        args += limit.toString()

        val out = mutableListOf<GotifyMessage>()
        helper.readableDatabase.rawQuery(sql, args.toTypedArray()).use { cursor ->
            while (cursor.moveToNext()) {
                out += cursor.toMessage()
            }
        }
        return out
    }

    override fun message(id: Long): GotifyMessage? =
        helper.readableDatabase.rawQuery(
            "SELECT id, appid, title, message, priority, date, extras FROM messages WHERE id = ?",
            arrayOf(id.toString())
        ).use { cursor -> if (cursor.moveToFirst()) cursor.toMessage() else null }

    override fun idsByApp(appId: Long): List<Long> {
        val ids = mutableListOf<Long>()
        helper.readableDatabase
            .rawQuery("SELECT id FROM messages WHERE appid = ?", arrayOf(appId.toString()))
            .use { cursor -> while (cursor.moveToNext()) ids += cursor.getLong(0) }
        return ids
    }

    override fun remove(id: Long): Boolean =
        helper.writableDatabase.delete("messages", "id = ?", arrayOf(id.toString())) > 0

    override fun removeAll(): Int = helper.writableDatabase.delete("messages", null, null)

    override fun removeByApp(appId: Long): Int =
        helper.writableDatabase.delete("messages", "appid = ?", arrayOf(appId.toString()))

    override fun maxId(): Long = scalar("SELECT MAX(id) FROM messages")

    override fun minId(): Long = scalar("SELECT MIN(id) FROM messages")

    override fun count(): Int = scalar("SELECT COUNT(*) FROM messages").toInt()

    override fun cachedIdentity(): String? =
        metaDb().rawQuery("SELECT value FROM meta WHERE key = ?", arrayOf(KEY_IDENTITY)).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    override fun setCachedIdentity(identity: String) {
        // 用 insertWithOnConflict 而不是 UPSERT 语法：API 26-29 自带 SQLite 太老，不认识 ON CONFLICT DO UPDATE
        val values = ContentValues().apply {
            put("key", KEY_IDENTITY)
            put("value", identity)
        }
        metaDb().insertWithOnConflict("meta", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** meta 表懒建：不动版本号，避免升级时把已有的消息缓存一起丢掉 */
    private fun metaDb(): SQLiteDatabase = helper.writableDatabase.also {
        it.execSQL("CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
    }

    override fun appIds(): List<Long> {
        val out = mutableListOf<Long>()
        helper.readableDatabase.rawQuery("SELECT DISTINCT appid FROM messages", null).use { cursor ->
            while (cursor.moveToNext()) out += cursor.getLong(0)
        }
        return out
    }

    override fun all(): List<GotifyMessage> {
        val out = mutableListOf<GotifyMessage>()
        helper.readableDatabase
            .rawQuery(
                "SELECT id, appid, title, message, priority, date, extras FROM messages ORDER BY id DESC",
                null
            )
            .use { cursor ->
                while (cursor.moveToNext()) out += cursor.toMessage()
            }
        return out
    }

    private fun scalar(sql: String): Long =
        helper.readableDatabase.rawQuery(sql, null).use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else 0L
        }

    private fun GotifyMessage.toValues() = ContentValues().apply {
        put("id", id)
        put("appid", appid)
        put("title", title)
        put("message", message)
        put("priority", displayPriority)
        put("date", date)
        put("extras", extras?.let { GotifyJson.encodeToString(JsonElement.serializer(), it) })
    }

    private fun android.database.Cursor.toMessage(): GotifyMessage {
        val extrasText = getString(6)
        return GotifyMessage(
            id = getLong(0),
            appid = getLong(1),
            title = getString(2),
            message = getString(3),
            priority = getInt(4),
            date = getString(5) ?: "",
            extras = extrasText?.let {
                runCatching { GotifyJson.parseToJsonElement(it) }.getOrNull()
                    ?.takeUnless { parsed -> parsed is JsonNull }
            }
        )
    }
}

private inline fun SQLiteDatabase.inTransaction(block: () -> Unit) {
    beginTransaction()
    try {
        block()
        setTransactionSuccessful()
    } finally {
        endTransaction()
    }
}

private const val KEY_IDENTITY = "cache_identity"
