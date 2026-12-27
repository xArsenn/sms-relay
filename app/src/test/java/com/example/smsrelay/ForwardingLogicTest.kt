package com.example.smsrelay

import com.example.smsrelay.data.QuietHours
import com.example.smsrelay.data.RuleEntity
import com.example.smsrelay.data.RuleMode
import com.example.smsrelay.forwarder.ForwardPayload
import com.example.smsrelay.forwarder.VerificationCodeMasker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class ForwardingLogicTest {
    private val china = TimeZone.getTimeZone("Asia/Shanghai")

    private fun timeAt(hour: Int, minute: Int, dayOffset: Int = 0): Long =
        Calendar.getInstance(china).apply {
            set(2026, Calendar.DECEMBER, 27, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, dayOffset)
        }.timeInMillis

    @Test
    fun quietHoursOvernight() {
        assertTrue(QuietHours.isQuiet(timeAt(23, 30), "23:00", "07:00", true, china))
        assertTrue(QuietHours.isQuiet(timeAt(2, 0), "23:00", "07:00", true, china))
        assertFalse(QuietHours.isQuiet(timeAt(7, 0), "23:00", "07:00", true, china))
        assertFalse(QuietHours.isQuiet(timeAt(22, 59), "23:00", "07:00", true, china))
        assertFalse(QuietHours.isQuiet(timeAt(2, 0), "23:00", "07:00", false, china))
    }

    @Test
    fun quietHoursNextEndCrossesMidnight() {
        val end = QuietHours.nextEndMillis(timeAt(1, 15), "23:00", "07:00", china)
        assertEquals(timeAt(7, 0), end)
        val endBeforeMidnight = QuietHours.nextEndMillis(timeAt(23, 30), "23:00", "07:00", china)
        assertEquals(timeAt(7, 0, 1), endBeforeMidnight)
        assertEquals(0L, QuietHours.nextEndMillis(timeAt(12, 0), "23:00", "07:00", china))
    }

    @Test
    fun ruleMatchingModes() {
        val regex = RuleEntity(name = "r", senderPattern = "^10086$", bodyPattern = "余额|流量", matchMode = RuleMode.REGEX)
        assertTrue(regex.matches("10086", "您的余额不足"))
        assertFalse(regex.matches("1008611", "您的余额不足"))

        val contains = RuleEntity(name = "r", bodyPattern = "验证码", matchMode = RuleMode.CONTAINS)
        assertTrue(contains.matches("任何发件人", "您的【验证码】是 123456"))

        val invalid = RuleEntity(name = "r", bodyPattern = "[unclosed", matchMode = RuleMode.REGEX)
        assertFalse(invalid.matches("10086", "anything"))
    }

    @Test
    fun templateReplacesOnce() {
        val payload = ForwardPayload(
            sender = "10086",
            body = "正文里出现 {sender} 字样",
            timestamp = timeAt(12, 0),
            deviceLabel = "Pixel",
            simLabel = "卡 2",
            template = "{device}|{sim}|{sender}|{body}"
        )
        assertEquals("Pixel|卡 2|10086|正文里出现 {sender} 字样", payload.formatted())
    }

    @Test
    fun masksVerificationCodes() {
        val sms = "【某某银行】您的验证码是 483920，5 分钟内有效，请勿泄露。"
        assertEquals("【某某银行】您的验证码是 ******，5 分钟内有效，请勿泄露。", VerificationCodeMasker.mask(sms))
        assertTrue(VerificationCodeMasker.containsCode(sms))
        val normal = "【中国移动】您本月消费 128.50 元，余额 100 元。"
        assertEquals(normal, VerificationCodeMasker.mask(normal))
        assertFalse(VerificationCodeMasker.containsCode(normal))
    }
}
