package io.github.melos.pulse.data

/**
 * 从消息正文中识别可点击的链接（纯 Kotlin、无 Android 依赖）。
 *
 * 同时支持：
 * 1. 带协议头的 `http://` / `https://` 链接（含中文/中文标点紧邻、SPA `#` 路由与查询参数）；
 * 2. 国内短信常见的无协议头短链/域名链接（如 `优惠dw.cup.com.cn/mhSOEH。`、`t.cn/xxx`、`www.10086.cn`），
 *    通过常见 TLD 白名单与前导边界校验避免误匹配小数、版本号、文件名和邮箱。
 */
object UrlMatcher {

    /** [text] 是原文中的展示片段，[url] 是补齐协议头后的可打开地址 */
    data class Match(val range: IntRange, val text: String, val url: String)

    private val CANDIDATE_REGEX = Regex(
        """(?:https?://(?:[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)+|localhost)|(?<![A-Za-z0-9._%+\-@:/])(?:[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?\.)+[A-Za-z]{2,12})(?::\d{1,5})?(?:[/?#][A-Za-z0-9\-._~:/?#\[\]@!$&'()*+,;=%]*)?""",
        RegexOption.IGNORE_CASE
    )

    /** 无需路径也可高置信识别的顶级域名 */
    private val STANDALONE_TLDS = setOf(
        "com", "cn", "net", "org", "gov", "edu", "co", "cc", "tv", "xyz",
        "info", "biz", "vip", "shop", "site", "cloud", "link", "top", "ly", "gg",
        "hk", "tw", "jp", "uk", "de", "us"
    )

    /** 需带路径或 `www.` 前缀才识别的顶级域名，避免误伤代码标识（如 `pulse.app`、`foo.io`） */
    private val PATH_OR_WWW_TLDS = setOf(
        "io", "me", "ai", "app", "dev", "im", "to", "tech", "online", "store",
        "pro", "icu", "pub", "fun", "work", "ltd", "group", "bank", "xin"
    )

    fun findAll(text: String): List<Match> {
        if (text.isEmpty() || (!text.contains('.') && !text.contains("://"))) return emptyList()
        val results = mutableListOf<Match>()
        for (found in CANDIDATE_REGEX.findAll(text)) {
            val trimmed = trimTrailing(found.value)
            val hasScheme = trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            val withoutScheme = if (hasScheme) trimmed.substringAfter("://") else trimmed
            val host = withoutScheme
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
                .substringBefore(':')
            if (host.isEmpty() || host.startsWith('.') || host.endsWith('.')) continue

            val valid = if (hasScheme) {
                host.equals("localhost", ignoreCase = true) || host.contains('.')
            } else {
                isValidBareDomain(host, withoutScheme)
            }
            if (!valid) continue

            val start = found.range.first
            val endExclusive = start + trimmed.length
            // 邮箱本地部分之后（如 foo@bar.com）已在正则前导排除；若紧跟 `@` 说明是邮箱前半段（如 a.cn@x.com）
            if (!hasScheme && endExclusive < text.length && text[endExclusive] == '@') continue

            val url = if (hasScheme) trimmed else "https://$trimmed"
            results += Match(range = start until endExclusive, text = trimmed, url = url)
        }
        return results
    }

    private fun isValidBareDomain(host: String, withoutScheme: String): Boolean {
        val labels = host.split('.')
        if (labels.size < 2 || labels.any { it.isEmpty() }) return false
        val tld = labels.last().lowercase()
        val hasPath = withoutScheme.indexOf('/').let { it in 1 until withoutScheme.length - 1 }
        val hasWww = labels.first().equals("www", ignoreCase = true)
        return when {
            tld in STANDALONE_TLDS -> true
            tld in PATH_OR_WWW_TLDS -> hasPath || hasWww
            else -> false
        }
    }

    private fun trimTrailing(candidate: String): String {
        var end = candidate.length
        while (end > 0) {
            val last = candidate[end - 1]
            when {
                last in ".,;:!?'\"*" -> end--
                last == ')' && countChar(candidate, end, ')') > countChar(candidate, end, '(') -> end--
                last == ']' && countChar(candidate, end, ']') > countChar(candidate, end, '[') -> end--
                else -> break
            }
        }
        return candidate.substring(0, end)
    }

    private fun countChar(text: String, endExclusive: Int, target: Char): Int {
        var count = 0
        for (i in 0 until endExclusive) {
            if (text[i] == target) count++
        }
        return count
    }
}
