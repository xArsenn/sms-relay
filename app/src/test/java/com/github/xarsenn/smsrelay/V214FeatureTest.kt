package com.github.xarsenn.smsrelay

import com.github.xarsenn.smsrelay.data.PendingEntity
import com.github.xarsenn.smsrelay.data.PendingMerger
import com.github.xarsenn.smsrelay.data.VerificationCodeExtractor
import com.github.xarsenn.smsrelay.forwarder.ForwardPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.1.4 新功能回归：{code} 变量、同发件人短时合并、可配置重试相关纯逻辑。 */
class V214FeatureTest {

    private fun payload(body: String, code: String = "") = ForwardPayload(
        sender = "95588",
        body = body,
        timestamp = 1_700_000_000_000L,
        deviceLabel = "Pixel",
        simLabel = "SIM 1",
        template = "验证码 {code} | {body}",
        code = code
    )

    @Test
    fun codeVariableIsRenderedOnceAndDoesNotAffectBodyPlaceholders() {
        val p = payload("您的验证码是 483920，5 分钟内有效", "483920")
        assertEquals("验证码 483920 | 您的验证码是 483920，5 分钟内有效", p.formatted())
        // 正文里出现 {code} 字面量时不应被二次替换
        val tricky = payload("正文里出现 {code} 字样", "123456")
        assertEquals("验证码 123456 | 正文里出现 {code} 字样", tricky.formatted())
        assertEquals("", payload("无验证码", "").render("{code}").trim())
    }

    @Test
    fun codeExtractionHandlesLabeledReversedAndMaskedBodies() {
        assertEquals("483920", VerificationCodeExtractor.extract("【银行】您的验证码是 483920，5 分钟内有效"))
        assertEquals("654321", VerificationCodeExtractor.extract("654321 为您的动态码，请勿泄露"))
        assertEquals("1234", VerificationCodeExtractor.extract("Your OTP is 1234. Do not share."))
        // 已打码的正文不应还原出验证码
        assertEquals("", VerificationCodeExtractor.extract("【银行】您的验证码是 ******，5 分钟内有效"))
        // 多个数字串时不做猜测
        assertEquals("", VerificationCodeExtractor.extract("订单 12345678，金额 2026 元"))
        assertEquals("", VerificationCodeExtractor.extract(""))
    }

    @Test
    fun mergeIsDisabledByZeroWindowAndKeepsOrder() {
        val items = listOf(
            PendingEntity(id = 1, sender = "10086", body = "A", smsTimestamp = 1_000L),
            PendingEntity(id = 2, sender = "10086", body = "B", smsTimestamp = 2_000L)
        )
        val groups = PendingMerger.merge(items, 0)
        assertEquals(2, groups.size)
        assertTrue(groups.all { it.extras.isEmpty() })
        assertEquals("A", groups[0].item.body)
        assertEquals("B", groups[1].item.body)
    }

    @Test
    fun mergeCombinesSameSenderInsideWindowInChronologicalOrder() {
        val items = listOf(
            PendingEntity(id = 3, sender = "10086", body = "B", smsTimestamp = 2_000L, simLabel = "SIM 1"),
            PendingEntity(id = 1, sender = "10086", body = "A", smsTimestamp = 1_000L, simLabel = "SIM 1"),
            PendingEntity(id = 2, sender = "95588", body = "OTHER", smsTimestamp = 1_500L, simLabel = "SIM 1"),
            PendingEntity(id = 4, sender = "10086", body = "FAR", smsTimestamp = 30_000L, simLabel = "SIM 1"),
            PendingEntity(id = 5, sender = "10086", body = "SIM2", smsTimestamp = 1_200L, simLabel = "SIM 2")
        )
        val groups = PendingMerger.merge(items, 10)
        assertEquals(4, groups.size)
        val merged = groups.first { it.extras.isNotEmpty() }
        assertEquals("A\nB", merged.item.body)
        assertEquals(2_000L, merged.item.smsTimestamp)
        assertEquals(1L, merged.item.id)
        assertEquals(1, merged.extras.size)
        assertEquals(3L, merged.extras.first().id)
        // 其它发件人 / 超出窗口 / 不同 SIM 均不被合并
        assertTrue(groups.filter { it.extras.isEmpty() }.map { it.item.body }
            .containsAll(listOf("OTHER", "FAR", "SIM2")))
    }

    @Test
    fun mergeNeverTouchesRetryingItems() {
        val retrying = PendingEntity(
            id = 1, sender = "10086", body = "A", smsTimestamp = 1_000L,
            retryCount = 1, retryTargetIdsJson = "[7]"
        )
        val fresh = PendingEntity(id = 2, sender = "10086", body = "B", smsTimestamp = 2_000L)
        val groups = PendingMerger.merge(listOf(retrying, fresh), 10)
        assertEquals(2, groups.size)
        assertTrue(groups.all { it.extras.isEmpty() })
        assertEquals("A", groups[0].item.body)
        assertEquals("B", groups[1].item.body)
    }

    @Test
    fun mergeWindowIsBoundedAndNoDuplicatesAreProduced() {
        val items = (1L..8L).map { i ->
            PendingEntity(id = i, sender = "10086", body = "M$i", smsTimestamp = i * 1_000L)
        }
        val groups = PendingMerger.merge(items, 600)
        val allIds = groups.flatMap { listOf(it.item.id) + it.extras.map { e -> e.id } }
        assertEquals(8, allIds.size)
        assertEquals(8, allIds.distinct().size)
        assertTrue(groups.all { it.item.body.startsWith("M") })
        assertFalse(groups.any { it.extras.size > 7 })
    }
}
