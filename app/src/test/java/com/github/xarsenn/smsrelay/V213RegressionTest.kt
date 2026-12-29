package com.github.xarsenn.smsrelay

import com.github.xarsenn.smsrelay.data.ConfigBackup
import com.github.xarsenn.smsrelay.data.ErrorSanitizer
import com.github.xarsenn.smsrelay.data.Preferences
import com.github.xarsenn.smsrelay.data.RuleSchedule
import com.github.xarsenn.smsrelay.data.SafeRegex
import com.github.xarsenn.smsrelay.data.UrlValidator
import com.github.xarsenn.smsrelay.forwarder.VerificationCodeMasker
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** v2.1.3 全量修复的回归测试：消息格式、规则时段、正则安全、输入校验、备份脱敏。 */
class V213RegressionTest {
    private val china = TimeZone.getTimeZone("Asia/Shanghai")

    private fun timeAt(hour: Int, minute: Int, dayOffset: Int = 0): Long =
        Calendar.getInstance(china).apply {
            set(2026, Calendar.DECEMBER, 27, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, dayOffset)
        }.timeInMillis

    @Test
    fun defaultTemplatePutsBodyFirst() {
        val t = Preferences.DEFAULT_TEMPLATE
        assertTrue(t.startsWith("{body}"))
        assertTrue(t.indexOf("{body}") < t.indexOf("{sender}"))
        assertTrue(t.indexOf("{sender}") < t.indexOf("{time}"))
        assertTrue(t.contains("{device}") && t.contains("{sim}"))
        assertFalse(Preferences.LEGACY_DEFAULT_TEMPLATE.startsWith("{body}"))
    }

    @Test
    fun overnightRuleUsesStartDayForWeekday() {
        // 2026-12-27 为周日（iso 7），次日凌晨 01:00 仍属于周日 23:00-02:00 的窗口
        assertTrue(RuleSchedule.isActive(timeAt(23, 30), "23:00", "02:00", "7", china))
        assertTrue(RuleSchedule.isActive(timeAt(1, 0, 1), "23:00", "02:00", "7", china))
        assertFalse(RuleSchedule.isActive(timeAt(1, 0, 1), "23:00", "02:00", "1", china))
        assertFalse(RuleSchedule.isActive(timeAt(3, 0, 1), "23:00", "02:00", "7", china))
    }

    @Test
    fun safeRegexBoundsCatastrophicBacktracking() {
        assertTrue(SafeRegex.containsMatchIn("验证码\\s*(\\d{6})", "验证码 123456"))
        assertFalse(SafeRegex.containsMatchIn("[unclosed", "任何内容"))
        assertFalse(SafeRegex.containsMatchIn("a".repeat(SafeRegex.MAX_PATTERN_LENGTH + 1), "aaaa"))
        val start = System.nanoTime()
        val matched = SafeRegex.containsMatchIn("(a+)+$", "a".repeat(200) + "!")
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        assertFalse(matched)
        assertTrue("灾难性回溯未被限制：耗时 ${elapsedMs}ms", elapsedMs < 3_000)
    }

    @Test
    fun literalReplacementDoesNotInterpretDollar() {
        assertEquals("验证码 $0-***", SafeRegex.literalReplace("\\d{6}", "验证码 123456", "$0-***"))
        assertTrue(VerificationCodeMasker.maskCustom("卡号 622202123456", "\\d{6}=>\$1-***").contains("$1-***"))
        assertEquals("原样", VerificationCodeMasker.maskCustom("原样", "[unclosed=>x"))
    }

    @Test
    fun urlValidatorRejectsMalformedInputs() {
        assertTrue(UrlValidator.isHttpUrl("https://example.com/hook?key=abc"))
        assertTrue(UrlValidator.isHttpUrl("http://192.168.1.10:8080/notify"))
        assertFalse(UrlValidator.isHttpUrl("http"))
        assertFalse(UrlValidator.isHttpUrl("https://"))
        assertFalse(UrlValidator.isHttpUrl("ftp://example.com/x"))
        assertFalse(UrlValidator.isHttpUrl("https://user:pwd@example.com/hook"))
        assertFalse(UrlValidator.isHttpUrl("https://example.com:99999/hook"))
        assertEquals(465, UrlValidator.validPort(" 465 "))
        assertEquals(65535, UrlValidator.validPort("65535"))
        assertEquals(null, UrlValidator.validPort("0"))
        assertEquals(null, UrlValidator.validPort("70000"))
        assertEquals(null, UrlValidator.validPort("abc"))
    }

    @Test
    fun redactionCoversCustomAuthFieldsQueryParamsAndPathSecrets() {
        val original = """{"webhookUrl":"https://example.com/hook?auth=tok999&foo=bar","headers":"X-Notify-Key: sk-live-abc\nApiToken: bearer-xyz\nX-Tag: keep","serverUrl":"https://api.day.app/ABCDEFGHIJKLMNOPQRSTUVWXYZ123456","topic":"private-topic-ABCDEFGHIJKLMNOPQRST","appKey":"AK-9988"}"""
        val redacted = ConfigBackup.redact(original)
        listOf("tok999", "sk-live-abc", "bearer-xyz", "ABCDEFGHIJKLMNOPQRSTUVWXYZ123456",
            "private-topic-ABCDEFGHIJKLMNOPQRST", "AK-9988").forEach {
            assertFalse("密钥未脱敏: $it", redacted.contains(it))
        }
        assertTrue(redacted.contains("foo=bar"))
        assertTrue(redacted.contains("X-Tag: keep"))
        assertTrue(redacted.contains("api.day.app"))

        val restored = JSONObject(redacted)
        ConfigBackup.restoreSecrets(restored, JSONObject(original))
        assertEquals("AK-9988", restored.getString("appKey"))
        assertTrue(restored.getString("headers").contains("sk-live-abc"))
        assertTrue(restored.getString("webhookUrl").contains("auth=tok999"))
        assertEquals("https://api.day.app/ABCDEFGHIJKLMNOPQRSTUVWXYZ123456", restored.getString("serverUrl"))
        assertEquals("private-topic-ABCDEFGHIJKLMNOPQRST", restored.getString("topic"))
    }

    @Test
    fun errorTextIsSanitizedBeforeLogging() {
        val json = ErrorSanitizer.sanitize("""{"errcode":40014,"errmsg":"invalid token","echo":"您的验证码 123456"}""")
        assertTrue(json.contains("40014"))
        assertTrue(json.contains("invalid token"))
        assertFalse(json.contains("123456"))
        val plain = ErrorSanitizer.sanitize("请求失败 https://hook.example.com?key=SECRETVALUE1234567890\n回显正文：验证码 123456")
        assertFalse(plain.contains("SECRETVALUE1234567890"))
        assertFalse(plain.contains("验证码 123456"))
        assertFalse(plain.contains("hook.example.com"))
        assertEquals("无响应内容", ErrorSanitizer.sanitize("   "))
        assertTrue(ErrorSanitizer.sanitize("""{"data":{"content":"短信正文"}}""").contains("内容已隐藏"))
        val body = "【银行】您的余额变动 1234.56 元"
        assertFalse(ErrorSanitizer.scrub("网关回显：$body 请检查", body).contains(body))
    }

    @Test
    fun urlRestoreKeepsUserChangedNonSecretParams() {
        val original = """{"webhookUrl":"https://example.com/hook?key=secret-abc&foo=old"}"""
        val exported = JSONObject(ConfigBackup.redact(original))
        val changed = exported.getString("webhookUrl").replace("foo=old", "foo=new")
        val target = JSONObject().put("webhookUrl", changed)
        ConfigBackup.restoreSecrets(target, JSONObject(original))
        assertEquals("https://example.com/hook?key=secret-abc&foo=new", target.getString("webhookUrl"))
    }
}
