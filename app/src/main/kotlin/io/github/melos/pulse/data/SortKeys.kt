package io.github.melos.pulse.data

/**
 * 应用排序键（gotify 3.x 的 `sortKey`）。
 *
 * gotify 侧的键是 fractional indexing（`rocicorp/fracdex`，CC0-1.0，服务端把它 vendored 在
 * `gotify/server/fracdex`），形状是「整数部分 + base62 小数位」：整数部分的长度由首字符决定
 * （`a`→2 位、`b`→3 位 …… `z`→27 位、大写表示负数），小数位不能以 `0` 结尾。顺序就是纯字典序，
 * 所以数据库直接按字符串排序。
 *
 * 为什么客户端必须用同一套算法：
 * - `POST /application` 不带 sortKey 时，服务端取「当前最大的 sortKey」再调 `KeyBetween(max, "")`。
 *   最大键解析失败就直接 500（`invalid order key head: 0`），整台服务器都建不了应用。
 * - `PUT /application/{id}` 的 sortKey 服务端**不校验**，写进去什么都在 200 里默默接受，
 *   所以写错键不会有任何提示，只会在下一次新建应用时炸。
 *
 * 早期 Pulse 的拖拽排序写过 `0000`、`tmp-…` 这类键，正好踩中上面两点。因此这里的实现逐条对齐
 * 服务端行为，并且 [sequence] 产出的键保证是合法的。
 */
internal object SortKeys {

    private const val DIGITS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
    private const val SMALLEST_INT = "A00000000000000000000000000"
    private const val ZERO = "a0"

    /** 排在所有常规键之后的高位锚点：`'z'` 的整数部分正好是 27 位。 */
    private const val TOP = "zzzzzzzzzzzzzzzzzzzzzzzzzzz"

    /**
     * 返回字典序位于 [a] 与 [b] 之间的键；`null`/空串表示「无下界/无上界」，
     * 因此 `between(null, null)` 得到 `a0`、`between(last, null)` 得到「排在最后」的新键。
     */
    fun between(a: String?, b: String?): String {
        val lo = a.orEmpty()
        val hi = b.orEmpty()
        if (lo.isNotEmpty()) requireValid(lo)
        if (hi.isNotEmpty()) requireValid(hi)
        require(lo.isEmpty() || hi.isEmpty() || lo < hi) { "$lo >= $hi" }

        if (lo.isEmpty()) {
            if (hi.isEmpty()) return ZERO
            val ib = intPart(hi)
            val fb = hi.substring(ib.length)
            if (ib == SMALLEST_INT) return ib + midpoint("", fb)
            if (ib < hi) return ib
            val res = decrementInt(ib)
            require(res.isNotEmpty()) { "range underflow" }
            return res
        }

        val ia = intPart(lo)
        val fa = lo.substring(ia.length)
        if (hi.isEmpty()) {
            val i = incrementInt(ia)
            return if (i.isEmpty()) ia + midpoint(fa, "") else i
        }

        val ib = intPart(hi)
        val fb = hi.substring(ib.length)
        if (ia == ib) return ia + midpoint(fa, fb)
        val i = incrementInt(ia)
        require(i.isNotEmpty()) { "range overflow" }
        return if (i < hi) i else ia + midpoint(fa, "")
    }

    /**
     * 生成 [count] 个严格递增的合法键。
     *
     * [after] 为空时从最前面开始（`a0`、`a1`…）；给定键时从它后面开始，
     * 传入 [TOP] 可以得到一组「排在所有常规键之后」的临时占位键。
     */
    fun sequence(count: Int, after: String? = null): List<String> {
        if (count <= 0) return emptyList()
        val keys = ArrayList<String>(count)
        var cursor = after.orEmpty()
        repeat(count) {
            cursor = between(cursor, null)
            keys += cursor
        }
        return keys
    }

    /** 服务端 `validateOrderKey` 的等价实现（空串不合法，`POST` 才是「让服务端自己生成」）。 */
    fun isValid(key: String): Boolean {
        if (key.isEmpty() || key == SMALLEST_INT) return false
        val head = key[0]
        val intLen = intLen(head) ?: return false
        if (intLen > key.length) return false
        val fraction = key.substring(intLen)
        return !fraction.endsWith("0")
    }

    /** 临时占位键的锚点：生成「排在所有常规键之后」的键序列时从它开始。 */
    fun tempKeys(count: Int): List<String> = sequence(count, after = TOP)

    private fun requireValid(key: String) {
        require(isValid(key)) { "invalid order key: $key" }
    }

    private fun intLen(head: Char): Int? = when {
        head in 'a'..'z' -> head - 'a' + 2
        head in 'A'..'Z' -> 'Z' - head + 2
        else -> null
    }

    private fun intPart(key: String): String {
        val len = requireNotNull(intLen(key[0])) { "invalid order key head: ${key[0]}" }
        require(len <= key.length) { "invalid order key: $key" }
        return key.substring(0, len)
    }

    /** `a < b`（b 非空，按字典序）；`a` 为空表示最小、`b` 为空表示最大。 */
    private fun midpoint(a: String, b: String): String {
        if (b.isNotEmpty()) {
            var i = 0
            while (i < b.length) {
                val c = if (a.length > i) a[i] else '0'
                if (c != b[i]) break
                i++
            }
            if (i > 0) {
                return if (i > a.length) {
                    b.substring(0, i) + midpoint("", b.substring(i))
                } else {
                    b.substring(0, i) + midpoint(a.substring(i), b.substring(i))
                }
            }
        }

        val digitA = if (a.isEmpty()) 0 else DIGITS.indexOf(a[0])
        val digitB = if (b.isEmpty()) DIGITS.length else DIGITS.indexOf(b[0])
        if (digitB - digitA > 1) {
            val midDigit = Math.round(0.5 * (digitA + digitB)).toInt()
            return DIGITS[midDigit].toString()
        }

        // 首字符相邻：如果 b 还有后续位，直接借 b 的首字符（它的后续位保证更大）
        if (b.length > 1) return b.substring(0, 1)

        val tail = if (a.isEmpty()) "" else a.substring(1)
        return DIGITS[digitA] + midpoint(tail, "")
    }

    private fun incrementInt(x: String): String {
        val head = x[0]
        val digits = x.substring(1).toCharArray()
        var carry = true
        for (i in digits.indices.reversed()) {
            if (!carry) break
            val d = DIGITS.indexOf(digits[i]) + 1
            if (d == DIGITS.length) {
                digits[i] = '0'
            } else {
                digits[i] = DIGITS[d]
                carry = false
            }
        }
        if (!carry) return head + String(digits)
        return when (head) {
            'Z' -> ZERO
            'z' -> ""
            else -> {
                val next = head + 1
                // 小写首字符进一位后整数部分变长一位；大写首字符（负数）变短一位
                val rest = if (next > 'a') String(digits) + "0" else String(digits).drop(1)
                next + rest
            }
        }
    }

    private fun decrementInt(x: String): String {
        val head = x[0]
        val digits = x.substring(1).toCharArray()
        var borrow = true
        for (i in digits.indices.reversed()) {
            if (!borrow) break
            val d = DIGITS.indexOf(digits[i]) - 1
            if (d == -1) {
                digits[i] = DIGITS[DIGITS.length - 1]
            } else {
                digits[i] = DIGITS[d]
                borrow = false
            }
        }
        if (!borrow) return head + String(digits)
        return when (head) {
            'a' -> "Z" + DIGITS[DIGITS.length - 1]
            'A' -> ""
            else -> {
                val prev = head - 1
                val rest = if (prev < 'Z') String(digits) + DIGITS[DIGITS.length - 1] else String(digits).drop(1)
                prev + rest
            }
        }
    }
}
