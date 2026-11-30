package io.github.melos.pulse

import io.github.melos.pulse.notify.XiaomiFocus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 模板字段与 HyperOS 短信逐字段对齐：外层 protocol/scene/title/desc1/desc2/enableFloat，
 * 内层 param_v2 才是岛模板。少一层包装系统会静默忽略，退回普通通知。
 */
class XiaomiFocusTest {

    private val json = Json.parseToJsonElement(XiaomiFocus.paramJson("123456", "某应用")).jsonObject

    @Test
    fun `外层必须带 param_v2 包装`() {
        assertEquals(1, json["protocol"]!!.jsonPrimitive.int)
        assertEquals("verifyCode", json["scene"]!!.jsonPrimitive.content)
        assertEquals("某应用", json["title"]!!.jsonPrimitive.content)
        assertEquals("验证码", json["desc2"]!!.jsonPrimitive.content)
        assertTrue(json.containsKey("param_v2"))
    }

    @Test
    fun `param_v2 保留验证码模板的关键字段`() {
        val v2 = json["param_v2"]!!.jsonObject

        assertEquals(1, v2["protocol"]!!.jsonPrimitive.int)
        assertEquals("verificationCode", v2["business"]!!.jsonPrimitive.content)
        assertEquals(3, v2["timeout"]!!.jsonPrimitive.int)

        val island = v2["param_island"]!!.jsonObject
        assertEquals(1, island["islandProperty"]!!.jsonPrimitive.int)
        assertEquals(60, island["islandTimeout"]!!.jsonPrimitive.int)
        assertEquals("#1DCD3A", island["highlightColor"]!!.jsonPrimitive.content)
        assertTrue(island.containsKey("bigIslandArea"))
        assertTrue(island.containsKey("smallIslandArea"))

        val area = island["bigIslandArea"]!!.jsonObject
        assertEquals(
            "验证码",
            area["imageTextInfoLeft"]!!.jsonObject["textInfo"]!!.jsonObject["title"]!!.jsonPrimitive.content
        )
        assertEquals("123456", area["textInfo"]!!.jsonObject["title"]!!.jsonPrimitive.content)

        val action = v2["actions"]!!.jsonArray.first().jsonObject
        assertEquals("miui.focus.action_1", action["action"]!!.jsonPrimitive.content)
        assertEquals("miui.focus.ic_version_code_copy", action["actionIcon"]!!.jsonPrimitive.content)
    }
}
