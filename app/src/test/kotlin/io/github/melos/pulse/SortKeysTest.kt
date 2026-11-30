package io.github.melos.pulse

import io.github.melos.pulse.data.SortKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 期望值全部来自服务端同款实现（gotify/server `fracdex/fracdex_test.go`，CC0-1.0），
 * 保证客户端与服务端算出同一套键。
 */
class SortKeysTest {

    private fun keyOf(a: String?, b: String?): String = SortKeys.between(a, b)

    @Test
    fun `与服务端一致的中间键`() {
        assertEquals("a0", keyOf(null, null))
        assertEquals("Zz", keyOf(null, "a0"))
        assertEquals("Zy", keyOf(null, "Zz"))
        assertEquals("a1", keyOf("a0", null))
        assertEquals("a2", keyOf("a1", null))
        assertEquals("a0V", keyOf("a0", "a1"))
        assertEquals("a1V", keyOf("a1", "a2"))
        assertEquals("a0l", keyOf("a0V", "a1"))
        assertEquals("ZzV", keyOf("Zz", "a0"))
        assertEquals("a0", keyOf("Zz", "a1"))
        assertEquals("Xzzz", keyOf(null, "Y00"))
        assertEquals("c000", keyOf("bzz", null))
        assertEquals("a0G", keyOf("a0", "a0V"))
        assertEquals("a08", keyOf("a0", "a0G"))
        assertEquals("b127", keyOf("b125", "b129"))
        assertEquals("a1", keyOf("a0", "a1V"))
        assertEquals("a0", keyOf("Zz", "a01"))
        assertEquals("a0", keyOf(null, "a0V"))
        assertEquals("b99", keyOf(null, "b999"))
        assertEquals("aV0G", keyOf("aV", "aV0V"))
        assertEquals("A000000000000000000000000000V", keyOf(null, "A000000000000000000000000001"))
        assertEquals("zzzzzzzzzzzzzzzzzzzzzzzzzzz", keyOf("zzzzzzzzzzzzzzzzzzzzzzzzzzy", null))
        assertEquals("zzzzzzzzzzzzzzzzzzzzzzzzzzzV", keyOf("zzzzzzzzzzzzzzzzzzzzzzzzzzz", null))
    }

    @Test
    fun `非法键与服务端一样报错`() {
        listOf("a00", "0", "1", "0000", "tmp-k3j4-0", "A00000000000000000000000000").forEach { bad ->
            try {
                keyOf(bad, null)
                fail("应当拒绝 $bad")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message!!.contains("invalid order key") || e.message!!.contains("invalid order key head"))
            }
        }
    }

    @Test
    fun `上下界反了要报错`() {
        try {
            keyOf("a1", "a0")
            fail("a1 >= a0 应当报错")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains(">="))
        }
    }

    @Test
    fun `键合法性判定`() {
        listOf("a0", "a1", "az", "b00", "bzz", "c000", "Zz", "a0V", "zzzzzzzzzzzzzzzzzzzzzzzzzzzV")
            .forEach { assertTrue("$it 应当合法", SortKeys.isValid(it)) }
        // 旧版 Pulse 写下的键、以及三种结构性错误
        listOf("", "0000", "tmp-k3j4-0", "a00", "b0", "A00000000000000000000000000")
            .forEach { assertFalse("$it 不应当合法", SortKeys.isValid(it)) }
    }

    @Test
    fun `连续生成一整张表的键始终合法且递增`() {
        // 62 个键之后要跨过整数部分变长的边界（az -> b00 -> bzz -> c000）
        val keys = SortKeys.sequence(300)
        assertEquals(300, keys.distinct().size)
        keys.forEach { assertTrue("$it 应当合法", SortKeys.isValid(it)) }
        keys.zipWithNext().forEach { (a, b) -> assertTrue("$a 应当小于 $b", a < b) }
        assertEquals("a0", keys.first())
        assertEquals("a1", keys[1])
        assertEquals("b00", keys[62])
    }

    @Test
    fun `从给定键之后继续生成`() {
        assertEquals(listOf("a5", "a6"), SortKeys.sequence(2, after = "a4"))
        assertEquals(listOf("a0"), SortKeys.sequence(1))
        assertEquals(emptyList<String>(), SortKeys.sequence(0))
        assertEquals(emptyList<String>(), SortKeys.sequence(-3))
    }

    @Test
    fun `临时占位键排在所有常规键之后且互不相同`() {
        val normal = SortKeys.sequence(200)
        val temps = SortKeys.tempKeys(5)
        assertEquals(5, temps.distinct().size)
        temps.forEach { temp ->
            assertTrue("$temp 应当合法", SortKeys.isValid(temp))
            assertTrue("$temp 应当排在常规键之后", temp > normal.last())
        }
        temps.zipWithNext().forEach { (a, b) -> assertTrue("$a 应当小于 $b", a < b) }
    }
}
