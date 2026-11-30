package io.github.melos.pulse.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

/** 正文渲染方式，由 extras 的 client::display.contentType 决定 */
enum class MessageContentType { PLAIN, MARKDOWN }

/**
 * Gotify 消息（GET /message 与 WebSocket /stream 共用同一 JSON 结构）。
 *
 * date 保留原始字符串而非解析成时间类型：日期格式异常时只影响显示，
 * 绝不能让整条消息解码失败——WebSocket 解码失败会导致实时消息被静默丢弃。
 * extras 是任意嵌套 JSON，用 JsonObject 原样接住，只在读取时定向解析约定键。
 */
@Serializable
data class GotifyMessage(
    val id: Long,
    val appid: Long = 0,
    val title: String? = null,
    val message: String = "",
    val priority: Int? = null,
    val date: String = "",
    // 必须是 JsonElement 而非 JsonObject：服务端/插件可能塞进数字、字符串甚至数组，
    // 声明成 JsonObject 会让整条消息解码抛异常，WebSocket 那条消息就被静默丢弃了
    val extras: JsonElement? = null
) {
    val displayTitle: String
        get() = title?.takeIf { it.isNotEmpty() } ?: "（无标题）"

    val displayPriority: Int
        get() = priority ?: 0

    /** 未声明或声明为其它类型时一律按纯文本处理，保证旧消息行为不变 */
    val contentType: MessageContentType
        get() {
            // 每一层都用 as? 安全转换：任意一层类型不符都降级为纯文本，绝不抛错
            val display = (extras as? JsonObject)?.get("client::display") as? JsonObject
            val raw = (display?.get("contentType") as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.content
                ?.trim()
                ?.lowercase()
            return if (raw == "text/markdown") MessageContentType.MARKDOWN else MessageContentType.PLAIN
        }

    /** 解析失败返回 null，由 UI 决定降级显示 */
    val dateTime: OffsetDateTime?
        get() = try {
            OffsetDateTime.parse(date, DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        } catch (_: Exception) {
            null
        }
}

/** Gotify 应用（GET /application） */
@Serializable
data class GotifyApplication(
    val id: Long,
    val name: String = "",
    val description: String = "",
    val image: String = "",
    /** 客户端 Token 请求时会带上应用 Token，可用于向该应用推送；用户级 Token 下可能为空 */
    val token: String = "",
    /** RFC3339 时间串，解析失败只影响显示，不进构造逻辑 */
    val createdAt: String = "",
    /** 这个应用的 Token 最近一次用来推送的时间；从未用过时服务端给零值 */
    val lastUsed: String = "",
    val defaultPriority: Int = 0,
    /** true 表示插件/系统内置应用，删不掉也不该改 */
    val internal: Boolean = false,
    /** 排序键（字符串，服务端按它升序排列）；应用列表的手动次序就存在这里 */
    val sortKey: String = ""
)

/** POST /application 与 PUT /application/{id} 的请求体 */
@Serializable
data class ApplicationPayload(
    val name: String,
    val defaultPriority: Int = 0,
    val description: String = "",
    val sortKey: String? = null
)

@Serializable
data class PagedMessages(
    val messages: List<GotifyMessage> = emptyList(),
    val paging: Paging = Paging()
)

@Serializable
data class Paging(
    val size: Int = 0,
    val limit: Int = 0,
    val since: Long? = null,
    val next: String? = null
)

@Serializable
data class CurrentUser(
    val name: String = "",
    @SerialName("admin") val isAdmin: Boolean = false
)

/** 优先级分档：>=8 红、4-7 橙、1-3 蓝、0 灰（沿用 Gotify 的语义） */
enum class PriorityTier {
    CRITICAL, HIGH, NORMAL, LOW;

    companion object {
        fun of(priority: Int): PriorityTier = when {
            priority >= 8 -> CRITICAL
            priority >= 4 -> HIGH
            priority >= 1 -> NORMAL
            else -> LOW
        }
    }
}

/** 服务端可能随时加字段，ignoreUnknownKeys 必开 */
val GotifyJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
}

/** GET /version：服务端版本信息（公开接口） */
@Serializable
data class ServerVersion(
    val version: String = "",
    val commit: String = "",
    @SerialName("buildDate") val buildDate: String = ""
)

/** GET /gotifyinfo：注册与认证能力（公开接口） */
@Serializable
data class GotifyInfo(
    val version: String = "",
    val register: Boolean = false,
    val localAuth: Boolean = true,
    val oidc: Boolean = false,
    val oidcIdpName: String = "OIDC",
    val oidcAutoRedirect: Boolean = false
)

/** GET /health：整体与数据库健康度（green / orange / red） */
@Serializable
data class ServerHealth(
    val health: String = "",
    val database: String = ""
)

/** POST /message 的请求体（发送测试通知） */
@Serializable
data class MessagePayload(
    val appid: Long? = null,
    val title: String,
    val message: String,
    val priority: Int = 4
)

/** 服务器概览：把三个公开接口合成一次给设置页用 */
data class ServerInfo(
    val version: String = "",
    val buildDate: String = "",
    val localAuth: Boolean = true,
    val oidc: Boolean = false,
    val health: String = "",
    val database: String = ""
)
