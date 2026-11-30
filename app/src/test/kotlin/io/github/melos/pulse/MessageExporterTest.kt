package io.github.melos.pulse

import io.github.melos.pulse.data.MessageExporter
import io.github.melos.pulse.model.GotifyMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime
import java.time.ZoneOffset

class MessageExporterTest {

    private fun msg(
        id: Long,
        appid: Long = 1,
        title: String? = "标题$id",
        body: String = "正文$id",
        priority: Int = 4,
        date: String = "2026-11-29T08:00:00.123456789+08:00"
    ) = GotifyMessage(
        id = id,
        appid = appid,
        title = title,
        message = body,
        priority = priority,
        date = date
    )

    private val exportedAt = OffsetDateTime.of(2026, 11, 29, 8, 30, 0, 0, ZoneOffset.ofHours(8))

    @Test
    fun `导出头部包含时间与条数`() {
        val text = MessageExporter.buildText(listOf(msg(1), msg(2)), { "app" }, exportedAt)
        val lines = text.lineSequence().toList()
        assertEquals("Pulse 消息导出", lines[0])
        assertTrue(lines[1].startsWith("导出时间："))
        assertEquals("消息条数：2", lines[2])
    }

    @Test
    fun `每条消息带序号 id 来源 优先级与正文`() {
        val text = MessageExporter.buildText(listOf(msg(7, appid = 3, priority = 8)), { "磁盘告警" }, exportedAt)
        assertTrue(text.contains("#1（id 7）"))
        assertTrue(text.contains("磁盘告警"))
        assertTrue(text.contains("优先级 8（紧急）"))
        assertTrue(text.contains("标题：标题7"))
        assertTrue(text.contains("正文：\n正文7"))
    }

    @Test
    fun `保持传入顺序，不重新排序`() {
        val text = MessageExporter.buildText(listOf(msg(3), msg(1), msg(2)), { "app" }, exportedAt)
        val ids = Regex("#\\d+（id (\\d+)）").findAll(text).map { it.groupValues[1] }.toList()
        assertEquals(listOf("3", "1", "2"), ids)
    }

    @Test
    fun `空正文写成占位文案`() {
        val text = MessageExporter.buildText(listOf(msg(1, body = "   ")), { "app" }, exportedAt)
        assertTrue(text.contains("（无正文）"))
    }

    @Test
    fun `无标题时用默认标题`() {
        val text = MessageExporter.buildText(listOf(msg(1, title = null)), { "app" }, exportedAt)
        assertTrue(text.contains("标题：（无标题）"))
    }
}
