package io.github.melos.pulse.ui

import io.github.melos.pulse.model.GotifyMessage
import io.github.melos.pulse.model.PriorityTier
import java.time.Duration
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

private val timeOfDay = DateTimeFormatter.ofPattern("HH:mm")
private val monthDayTime = DateTimeFormatter.ofPattern("MM-dd HH:mm")
private val fullStamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/**
 * date 里带的是服务端自己的时区偏移（官方镜像默认 UTC），显示前必须换算到设备时区。
 * 直接 format 原始 OffsetDateTime 会把服务器墙上时间当成本地时间，UTC 服务端就会慢 8 小时。
 */
private val GotifyMessage.localTime: ZonedDateTime?
    get() = dateTime?.atZoneSameInstant(ZoneId.systemDefault())

/** 列表行的时间：一小时内用相对说法，更早一律精确到分钟；日期解析失败时返回空串而不是崩溃 */
val GotifyMessage.relativeTime: String
    get() {
        val time = localTime ?: return ""
        val minutes = Duration.between(time, ZonedDateTime.now()).toMinutes()
        val today = LocalDate.now()
        return when {
            minutes < 1 -> "刚刚"
            minutes < 60 -> "$minutes 分钟前"
            time.toLocalDate() == today -> time.format(timeOfDay)
            time.toLocalDate().year == today.year -> time.format(monthDayTime)
            else -> time.format(fullStamp)
        }
    }

/**
 * 应用列表里的时间：服务端给 RFC3339（如 2026-11-29T17:58:00Z），换算到本机时区。
 * 解析失败就退化成「截到分钟」的原始串——宁可难看，也不要整行空掉。
 */
fun formatAppTime(raw: String): String? {
    if (raw.isBlank()) return null
    val parsed = runCatching {
        OffsetDateTime.parse(raw, DateTimeFormatter.ISO_OFFSET_DATE_TIME)
            .atZoneSameInstant(ZoneId.systemDefault())
            .format(fullStamp)
    }.getOrNull()
    return parsed ?: raw.take(16).replace('T', ' ').ifBlank { null }
}

/**
 * 应用头像地址。服务端给的 image 是相对路径（static/defaultapp.png），
 * 必须拼到服务器根上；空串表示没设置头像。
 */
fun appImageUrl(serverURL: String, image: String): String? {
    val path = image.trim()
    if (path.isEmpty()) return null
    if (path.startsWith("http://") || path.startsWith("https://")) return path
    val base = serverURL.trim().trimEnd('/')
    if (base.isEmpty()) return null
    return if (path.startsWith("/")) "$base$path" else "$base/$path"
}

/** 详情页的完整时间戳 */
val GotifyMessage.fullTime: String
    get() = localTime?.format(fullStamp) ?: date

/** 优先级分档的中文标签，辅助色条传达紧急程度 */
val PriorityTier.label: String
    get() = when (this) {
        PriorityTier.CRITICAL -> "紧急"
        PriorityTier.HIGH -> "高"
        PriorityTier.NORMAL -> "普通"
        PriorityTier.LOW -> "低"
    }

/**
 * 列表行两行摘要专用：去掉空白行与行首尾多余空白，避免多段落消息在第二行只留一个省略号。
 */
fun String.compactPreview(): String =
    lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
