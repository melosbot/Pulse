package io.github.melos.pulse

import io.github.melos.pulse.data.VerificationCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VerificationCodeTest {

    @Test
    fun `中文短信里的六位验证码`() {
        val code = VerificationCode.extract("【某银行】您的验证码是 123456，5 分钟内有效，请勿泄露。")
        assertEquals("123456", code)
    }

    @Test
    fun `验证码在关键词前面`() {
        assertEquals("8888", VerificationCode.extract("8888 是您的登录验证码"))
    }

    @Test
    fun `四位与六位都能识别`() {
        assertEquals("6668", VerificationCode.extract("验证码：6668"))
        assertEquals("123456", VerificationCode.extract("验证码：123456"))
    }

    @Test
    fun `字母数字混合验证码`() {
        assertEquals("A1B2C3", VerificationCode.extract("Your verification code is A1B2C3."))
    }

    @Test
    fun `英文 code 话术`() {
        assertEquals("778899", VerificationCode.extract("Use code 778899 to sign in, it expires in 10 minutes."))
    }

    @Test
    fun `OTP 前缀`() {
        assertEquals("4321", VerificationCode.extract("OTP: 4321"))
    }

    @Test
    fun `没有关键词时不做识别`() {
        assertNull(VerificationCode.extract("订单 123456 已发货，请注意查收"))
    }

    @Test
    fun `手机号不会被当成验证码`() {
        assertEquals("8899", VerificationCode.extract("手机号 13800138000，验证码 8899"))
        assertNull(VerificationCode.extract("客服电话 4001234567"))
    }

    @Test
    fun `多个候选时取离关键词最近的`() {
        val text = "验证码 111111，客服 400-123-4567，订单 2025 年发货"
        assertEquals("111111", VerificationCode.extract(text))
    }

    @Test
    fun `全角数字归一化`() {
        assertEquals("123456", VerificationCode.extract("验证码：１２３４５６"))
    }

    @Test
    fun `金额与小数不算验证码`() {
        assertNull(VerificationCode.extract("验证码说明：消费满 1234.56 元可用"))
    }

    @Test
    fun `年份不算验证码`() {
        assertNull(VerificationCode.extract("验证码有效期至 2025 年 12 月"))
    }

    @Test
    fun `URL 里的片段不算验证码`() {
        assertNull(VerificationCode.extract("验证码见 https://example.com/a123456"))
    }

    @Test
    fun `标题与正文一起参与识别`() {
        val code = VerificationCode.extract("登录提醒", "您的动态码为 568923，10 分钟内有效")
        assertEquals("568923", code)
    }

    @Test
    fun `纯正文没有关键词时返回空`() {
        assertNull(VerificationCode.extract("服务器已重启", ""))
        assertNull(VerificationCode.extract(null, null))
    }
}
