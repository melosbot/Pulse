package io.github.melos.pulse.data

/**
 * 从消息文本里挑出一次性验证码。纯 Kotlin、无 Android 依赖，便于单测。
 *
 * 规则刻意保守：必须出现「验证码/校验码/动态码/verification code/OTP…」这类关键词，
 * 且关键词附近（[WINDOW] 字符内）存在 4-8 位、至少含一个数字的字母数字串。
 * 宁可漏报也不误报——误报会把订单号、金额、年份做成岛上的验证码。
 *
 * 关键词命中多个时取距离最近的一个；同为 6 位纯数字时优先。
 */
object VerificationCode {

    /** 关键词越长越特异；同时含中英文，覆盖常见服务端话术 */
    private val KEYWORDS = listOf(
        "验证码", "校验码", "动态码", "动态密码", "确认码", "安全码", "授权码", "登录码",
        "verification code", "security code", "one-time code", "one time code",
        "verification pin", "verification number", "otp", "passcode", "code"
    )

    /** 候选串：4-8 位字母数字，前后不能紧贴字母数字（避免从长串里截一段） */
    private val TOKEN = Regex("(?<![A-Za-z0-9])([A-Za-z0-9]{4,8})(?![A-Za-z0-9])")

    /** 关键词与候选串的最大距离；超过这个距离就不认为是同一条验证码 */
    private const val WINDOW = 40

    fun extract(vararg texts: String?): String? {
        val text = normalize(texts.filterNotNull().joinToString("\n"))
        if (text.isEmpty()) return null

        val haystack = text.lowercase()
        val hits = mutableListOf<IntRange>()
        for (keyword in KEYWORDS) {
            var from = 0
            while (true) {
                val index = haystack.indexOf(keyword, from)
                if (index < 0) break
                hits += index..(index + keyword.length - 1)
                from = index + keyword.length
            }
        }
        if (hits.isEmpty()) return null

        var best: String? = null
        var bestScore = Int.MAX_VALUE
        for (match in TOKEN.findAll(text)) {
            val token = match.value
            if (token.none(Char::isDigit)) continue
            if (isNoise(text, match.range, token)) continue

            val distance = hits.minOf { range ->
                when {
                    range.last < match.range.first -> match.range.first - range.last - 1
                    match.range.last < range.first -> range.first - match.range.last - 1
                    else -> 0
                }
            }
            if (distance > WINDOW) continue

            // 6 位纯数字是绝大多数验证码的形态，同距离时优先
            val sixDigits = token.length == 6 && token.all(Char::isDigit)
            val score = distance * 2 + if (sixDigits) 0 else 1
            if (score < bestScore) {
                bestScore = score
                best = token
            }
        }
        return best
    }

    /** 排除金额、小数、年份、手机号/订单号残片、URL 与邮箱里的片段 */
    private fun isNoise(text: String, range: IntRange, token: String): Boolean {
        val before1 = text.getOrNull(range.first - 1) ?: ' '
        val after1 = text.getOrNull(range.last + 1) ?: ' '

        // 1234.56 / 1.234
        if (after1 == '.' && text.getOrNull(range.last + 2)?.isDigit() == true) return true
        if (before1 == '.' && text.getOrNull(range.first - 2)?.isDigit() == true) return true

        // ¥1234 / $1234 / 1234 元 / 12%
        if (before1 == '¥' || before1 == '$') return true
        if (after1 == '元' || after1 == '%') return true

        // URL / 邮箱：向前 16 个字符内出现协议头或 @
        val prefix = text.substring(maxOf(0, range.first - 16), range.first)
        if (prefix.contains("://") || prefix.contains('@')) return true

        // 年份：2025 年 / 2025年
        if (token.length == 4 && (token.startsWith("19") || token.startsWith("20"))) {
            val tail = text.substring(range.last + 1).trimStart()
            if (tail.startsWith("年") || tail.startsWith("月") || tail.startsWith("日")) return true
        }
        return false
    }

    /** 全角数字/字母/空格转半角：不少短信模板用的是全角 */
    private fun normalize(source: String): String = buildString(source.length) {
        for (char in source) {
            when {
                char in '０'..'９' -> append('0' + (char - '０'))
                char in 'Ａ'..'Ｚ' -> append('A' + (char - 'Ａ'))
                char in 'ａ'..'ｚ' -> append('a' + (char - 'ａ'))
                char == '\u00A0' || char == '\u3000' -> append(' ')
                else -> append(char)
            }
        }
    }
}
