package io.github.melos.pulse.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import io.github.melos.pulse.model.GotifyMessage
import io.github.melos.pulse.model.PriorityTier
import java.io.File
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 把当前设备上的消息导出成一份纯文本。
 *
 * 只导出用户能读的东西（时间 / 来源 / 优先级 / 标题 / 正文），
 * 不导出 extras、token、服务器地址这些跟"看消息"无关的东西。
 *
 * 文件写入「下载」目录：API 29+ 走 MediaStore（不需要任何权限），
 * 26-28 落到应用自己的外部目录（不想为了导出去要存储权限）。
 */
object MessageExporter {

    private val TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val FILE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

    /** 导出的文件名，如 gotify-messages-20260101-153000.txt */
    fun fileName(now: OffsetDateTime = OffsetDateTime.now()): String =
        "gotify-messages-${FILE_FORMAT.format(now.atZoneSameInstant(ZoneId.systemDefault()))}.txt"

    /** 纯文本内容：与 UI 解耦，可单测 */
    fun buildText(
        messages: List<GotifyMessage>,
        appName: (Long) -> String,
        exportedAt: OffsetDateTime = OffsetDateTime.now()
    ): String {
        val zone = ZoneId.systemDefault()
        val time = TIME_FORMAT.format(exportedAt.atZoneSameInstant(zone))
        val builder = StringBuilder()
        builder.appendLine("Pulse 消息导出")
        builder.appendLine("导出时间：$time")
        builder.appendLine("消息条数：${messages.size}")
        messages.forEachIndexed { index, message ->
            builder.appendLine(SEPARATOR)
            val tier = PriorityTier.of(message.displayPriority)
            val sentAt = message.dateTime
                ?.let { TIME_FORMAT.format(it.atZoneSameInstant(zone)) }
                ?: message.date
            builder.appendLine(
                "#${index + 1}（id ${message.id}）· $sentAt · ${appName(message.appid)} · " +
                    "优先级 ${message.displayPriority}（${tierLabel(tier)}）"
            )
            builder.appendLine("标题：${message.displayTitle}")
            builder.appendLine("正文：")
            builder.appendLine(message.message.ifBlank { "（无正文）" })
        }
        builder.appendLine(SEPARATOR)
        return builder.toString()
    }

    /**
     * 写入「下载」目录。成功时返回给用户看的路径说明（Toast 用），失败返回异常。
     */
    fun write(context: Context, fileName: String, text: String): Result<String> = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            writeToDownloads(context, fileName, text)
        } else {
            writeToAppDownloads(context, fileName, text)
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun writeToDownloads(context: Context, fileName: String, text: String): String {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, MIME_TYPE)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("无法在下载目录创建文件")
        try {
            resolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                ?: error("无法写入文件")
            val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        return "${Environment.DIRECTORY_DOWNLOADS}/$fileName"
    }

    private fun writeToAppDownloads(context: Context, fileName: String, text: String): String {
        // API 26-28 写系统下载目录要 WRITE_EXTERNAL_STORAGE 权限，本应用一个存储权限都不要；
        // 退化到应用自己的外部目录，用户可以从文件管理器的 Android/data 下取
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.filesDir, "downloads")
        dir.mkdirs()
        val target = File(dir, fileName)
        target.writeText(text)
        return target.absolutePath
    }

    /** 与 UI 的 PriorityTier.label 同一套文案；data 层不反向依赖 ui，所以在这里再列一次 */
    private fun tierLabel(tier: PriorityTier): String = when (tier) {
        PriorityTier.CRITICAL -> "紧急"
        PriorityTier.HIGH -> "高"
        PriorityTier.NORMAL -> "普通"
        PriorityTier.LOW -> "低"
    }

    private const val MIME_TYPE = "text/plain"
    private val SEPARATOR = "-".repeat(48)
}
