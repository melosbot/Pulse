package io.github.melos.pulse

import io.github.melos.pulse.data.UrlMatcher
import io.github.melos.pulse.ui.markdown.MarkdownParser
import io.github.melos.pulse.ui.markdown.MdBlock
import io.github.melos.pulse.ui.markdown.MdInline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlMatcherTest {

    @Test
    fun matchesUrlsAdjacentToChineseCharactersAndPunctuation() {
        val sms = "尊敬的183****9995客户：您好！截止2026年12月01日，您本月数据流量已收费，" +
            "详情查询https://dx.10086.cn/A/J0eSFQ。登录http://dx.10086.cn/D/TAjeEV可订购更多优惠流量套餐，" +
            "如需取消提醒，请回复QXGTX。【中国移动】"
        val matches = UrlMatcher.findAll(sms)
        assertEquals(
            listOf(
                "https://dx.10086.cn/A/J0eSFQ",
                "http://dx.10086.cn/D/TAjeEV"
            ),
            matches.map { it.url }
        )
        matches.forEach { assertEquals(it.url, sms.substring(it.range)) }
    }

    @Test
    fun matchesSpaHashRouteUrlWithQueryString() {
        val sms = "【中国海洋石油集团】您申请的电子发票已开出，可点击链接查看发票信息，感谢使用！" +
            "https://mobile-zzslg.cnooc.com.cn/eetb/protrapp/index.html#/pages/issuingInvoice/index?d=eae3ce9f453657b0fd95c7feeeed18570ba45e71836b5448146988a631695ebf"
        val matches = UrlMatcher.findAll(sms)
        assertEquals(
            listOf(
                "https://mobile-zzslg.cnooc.com.cn/eetb/protrapp/index.html#/pages/issuingInvoice/index?d=eae3ce9f453657b0fd95c7feeeed18570ba45e71836b5448146988a631695ebf"
            ),
            matches.map { it.url }
        )
    }

    @Test
    fun trimsTrailingPunctuationWhilePreservingBalancedParentheses() {
        val text = "见 (https://example.com/path), 以及 https://en.wikipedia.org/wiki/Foo_(bar)."
        assertEquals(
            listOf(
                "https://example.com/path",
                "https://en.wikipedia.org/wiki/Foo_(bar)"
            ),
            UrlMatcher.findAll(text).map { it.url }
        )
    }

    @Test
    fun matchesBareDomainUrlAdjacentToChineseAndIgnoresNonUrls() {
        val sms = "【中国银联】美国手机Pay绑卡报名单笔最高减5$，活动期享20次优惠dw.cup.com.cn/mhSOEH。拒收请回复R"
        val matches = UrlMatcher.findAll(sms)
        assertEquals(1, matches.size)
        assertEquals("dw.cup.com.cn/mhSOEH", matches[0].text)
        assertEquals("https://dw.cup.com.cn/mhSOEH", matches[0].url)
        assertEquals("dw.cup.com.cn/mhSOEH", sms.substring(matches[0].range))

        val nonUrls = "按0.29元/M收费，版本 v1.5.0，文件 index.html 和 SettingsScreen.kt，邮箱 test@cup.com.cn，标识 pulse.app"
        assertTrue(UrlMatcher.findAll(nonUrls).isEmpty())

        val bareWithPath = "打开 t.me/pulse_news 或 www.gotify.net"
        assertEquals(
            listOf("https://t.me/pulse_news", "https://www.gotify.net"),
            UrlMatcher.findAll(bareWithPath).map { it.url }
        )

        val volcSms = "【火山引擎】模型表现不及预期？任何方舟 Agent Plan/Coding Plan 真实模型反馈都可随时提交。" +
            "立即订阅：szacq.cn/je5WS/ 拒收请回复R"
        val volcMatches = UrlMatcher.findAll(volcSms)
        assertEquals(1, volcMatches.size)
        assertEquals("szacq.cn/je5WS/", volcMatches[0].text)
        assertEquals("https://szacq.cn/je5WS/", volcMatches[0].url)
    }

    @Test
    fun markdownParserLinksChineseAdjacentBareUrlsWithoutTouchingInlineCode() {
        val blocks = MarkdownParser.parse("详情查询https://dx.10086.cn/A/J0eSFQ。优惠dw.cup.com.cn/mhSOEH。代码 `https://ignore.me`")
        val inlines = (blocks.single() as MdBlock.Paragraph).inlines
        val links = inlines.filterIsInstance<MdInline.Link>()
        assertEquals(
            listOf("https://dx.10086.cn/A/J0eSFQ", "https://dw.cup.com.cn/mhSOEH"),
            links.map { it.destination }
        )
        assertTrue(inlines.any { it is MdInline.Text && it.code && it.text == "https://ignore.me" })
    }
}
