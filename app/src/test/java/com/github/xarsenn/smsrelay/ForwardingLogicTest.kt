package com.github.xarsenn.smsrelay

import com.github.xarsenn.smsrelay.data.PermissionWatchdog
import com.github.xarsenn.smsrelay.data.Preferences
import com.github.xarsenn.smsrelay.data.QuietHours
import com.github.xarsenn.smsrelay.data.WatchdogAction
import com.github.xarsenn.smsrelay.data.RuleEntity
import com.github.xarsenn.smsrelay.data.RuleLogic
import com.github.xarsenn.smsrelay.data.RuleMode
import com.github.xarsenn.smsrelay.data.RuleSchedule
import com.github.xarsenn.smsrelay.data.SimSlotMapper
import com.github.xarsenn.smsrelay.forwarder.ForwardPayload
import com.github.xarsenn.smsrelay.forwarder.VerificationCodeMasker
import com.github.xarsenn.smsrelay.worker.PendingQueueDrainer
import com.github.xarsenn.smsrelay.worker.SmsScanPolicy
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

    @Test
    fun customMaskRulesAndCombined() {
        val rules = "\\d{17}[\\dX]=>身份证已打码\n1[3-9]\\d{9}=>手机号已打码"
        val text = "【银行】验证码 654321，身份证 110101199001011234，联系 13800138000"
        assertEquals(
            "【银行】验证码 ******，身份证 身份证已打码，联系 手机号已打码",
            VerificationCodeMasker.apply(text, maskCode = true, customRules = rules)
        )
        assertEquals(text, VerificationCodeMasker.maskCustom(text, "非法正则[=>x"))
    }

    @Test
    fun simCardRuleCondition() {
        val rule = RuleEntity(name = "dual", simPattern = "卡 1,卡 2", matchMode = RuleMode.CONTAINS, bodyPattern = "验证码")
        assertTrue(rule.matches("10086", "验证码 123456", "卡 1"))
        assertTrue(rule.matches("10086", "验证码 123456", "卡 2"))
        assertFalse(rule.matches("10086", "验证码 123456", ""))

        val simOnly = RuleEntity(name = "sim1", simPattern = "卡 1")
        assertTrue(simOnly.matches("任意", "任意", "卡 1"))
        assertFalse(simOnly.matches("任意", "任意", "卡 2"))
    }

    @Test
    fun simCardConditionIgnoresWhitespace() {
        val c1 = RuleEntity(name = "c1", simPattern = "卡1")
        assertTrue(c1.matches("10688341112366", "验证码 605155", "卡 1 Annie"))
        assertTrue(c1.matches("10688341112366", "验证码 605155", "卡1 Annie"))
        assertFalse(c1.matches("10688341112366", "验证码 605155", "卡 2 JJ"))

        val c2 = RuleEntity(name = "c2", simPattern = "卡2 JJ")
        assertTrue(c2.matches("95555", "到账通知", "卡 2 JJ"))
        assertFalse(c2.matches("95555", "到账通知", "卡 1 Annie"))
    }

    @Test
    fun dedupKeyIsolatedPerTargetChannel() {
        val keyWecom = Preferences.dedupKeyForTarget("10688341112366", "验证码 605155", 1L)
        val keyEmail = Preferences.dedupKeyForTarget("10688341112366", "验证码 605155", 2L)
        assertFalse(keyWecom == keyEmail)
        assertEquals(keyWecom, Preferences.dedupKeyForTarget("10688341112366", "验证码 605155", 1L))
        assertFalse(keyWecom == Preferences.dedupKeyForTarget("10688341112366", "验证码 605156", 1L))
    }

    @Test
    fun ruleExcludeAndOrLogic() {
        val andRule = RuleEntity(
            name = "and", senderPattern = "10086", bodyPattern = "验证码",
            matchMode = RuleMode.CONTAINS, matchLogic = RuleLogic.AND
        )
        assertTrue(andRule.matches("10086", "您的验证码是 123456"))
        assertFalse(andRule.matches("10086", "本月账单已出"))
        assertFalse(andRule.matches("10010", "您的验证码是 123456"))

        val orRule = andRule.copy(matchLogic = RuleLogic.OR)
        assertTrue(orRule.matches("10086", "本月账单已出"))
        assertTrue(orRule.matches("10010", "您的验证码是 123456"))
        assertFalse(orRule.matches("10010", "本月账单已出"))

        val excludedRegex = RuleEntity(
            name = "ex-regex", senderPattern = "^10086$", bodyPattern = "验证码",
            matchMode = RuleMode.REGEX, excludePattern = "退订|广告"
        )
        assertFalse(excludedRegex.matches("10086", "验证码 123456，回复退订"))
        assertTrue(excludedRegex.matches("10086", "验证码 123456"))
        assertFalse(excludedRegex.matches("1069广告", "验证码 123456"))

        val excludedContains = andRule.copy(excludePattern = "退订")
        assertFalse(excludedContains.matches("10086", "验证码 123456，回复退订"))
        assertTrue(excludedContains.matches("10086", "验证码 123456"))
    }

    @Test
    fun ruleTimeWindowAndWeekdays() {
        assertEquals(setOf(1, 3, 5), RuleSchedule.parseWeekdays("1,3,5"))
        assertEquals(setOf(1, 2, 3, 4, 5, 6, 7), RuleSchedule.parseWeekdays("1，2;3；4,5,6,7"))
        assertEquals(emptySet<Int>(), RuleSchedule.parseWeekdays("0,8,abc"))
    }

    @Test
    fun ruleScheduleActiveWindow() {
        // 2026-12-27 是周日，dayOffset=1 为周一，dayOffset=6 为周六
        val mondayNoon = timeAt(12, 0, 1)
        val rule = RuleEntity(
            name = "workday", timeStart = "09:00", timeEnd = "18:00", weekdays = "1,2,3,4,5"
        )
        assertTrue(rule.matches("10086", "内容", now = mondayNoon, timeZone = china))
        assertFalse(rule.matches("10086", "内容", now = timeAt(20, 0, 1), timeZone = china))
        assertFalse(rule.matches("10086", "内容", now = timeAt(12, 0, 6), timeZone = china))

        val overnight = RuleEntity(name = "night", timeStart = "23:00", timeEnd = "07:00")
        assertTrue(overnight.matches("10086", "内容", now = timeAt(23, 30), timeZone = china))
        assertTrue(overnight.matches("10086", "内容", now = timeAt(2, 0), timeZone = china))
        assertFalse(overnight.matches("10086", "内容", now = timeAt(12, 0), timeZone = china))
    }

    @Test
    fun payloadRenderForSubjectAndCustomTemplate() {
        val payload = ForwardPayload(
            sender = "95588",
            body = "余额变动",
            timestamp = timeAt(9, 30),
            deviceLabel = "备用机",
            simLabel = "卡 2",
            template = "{sender}|{body}"
        )
        assertEquals("【银行】95588 · 卡 2", payload.render("【银行】{sender} · {sim}"))
        assertEquals("95588|余额变动", payload.formatted())
    }

    @Test
    fun retryBackoffIncreases() {
        assertTrue(PendingQueueDrainer.backoffMillis(1) < PendingQueueDrainer.backoffMillis(2))
        assertTrue(PendingQueueDrainer.backoffMillis(2) < PendingQueueDrainer.backoffMillis(3))
        assertEquals(600_000L, PendingQueueDrainer.backoffMillis(4)) // 退避上限
        assertEquals(30_000L, PendingQueueDrainer.backoffMillis(1))
    }

    @Test
    fun smsScanPolicyAcceptsFreshSmsAndNeverAdvancesBaselineOnSkipped() {
        val now = timeAt(16, 12)
        // 刚收到的新短信与服务重启时间无关，必须可处理
        assertTrue(SmsScanPolicy.shouldProcess("10688341112366", "验证码 875130", now - 2_000L, now))
        assertTrue(SmsScanPolicy.shouldProcess("10688341112366", "验证码 875130", now - 14 * 60_000L, now))
        assertFalse(SmsScanPolicy.shouldProcess("10688341112366", "验证码 875130", now - 16 * 60_000L, now))
        assertFalse(SmsScanPolicy.shouldProcess("", "验证码 875130", now, now))
        assertFalse(SmsScanPolicy.shouldProcess("10688341112366", "验证码 875130", now + 120_000L, now))
        // 基线只由真正处理过的 _id 推进，跳过的不计入
        assertEquals(1503L, SmsScanPolicy.advanceBaseline(1503L, emptyList()))
        assertEquals(1504L, SmsScanPolicy.advanceBaseline(1503L, listOf(1504L)))
    }

    @Test
    fun simSlotMapperCalibratesAndNeverDependsOnSorting() {
        // 广播校准 subId=1 → 卡槽 2（index 1）
        val step1 = SimSlotMapper.resolve(emptyMap(), 1, 1)
        assertEquals(1, step1.second)
        assertEquals(mapOf(1 to 1), step1.first)
        // 新 subId=3 出现时占用唯一空槽 0，而不是按排序挤掉已有映射
        val step2 = SimSlotMapper.resolve(step1.first, 3)
        assertEquals(0, step2.second)
        assertEquals(mapOf(1 to 1, 3 to 0), step2.first)
        // 再次校准把 subId=3 归到槽 1，旧的 1 自动释放
        val step3 = SimSlotMapper.resolve(step2.first, 3, 1)
        assertEquals(1, step3.second)
        assertEquals(mapOf(3 to 1), step3.first)
        // 两个槽都占满后，未知 subId 返回 -1，不硬塞进已有卡槽
        val full = mapOf(1 to 0, 3 to 1)
        assertEquals(-1, SimSlotMapper.resolve(full, 9).second)
        assertEquals(-1, SimSlotMapper.resolve(emptyMap(), -1).second)
    }

    @Test
    fun realSlotAlwaysOverridesLegacySortedGuess() {
        // 现场：slot0 = subId 3（卡 1 Annie），slot1 = subId 1（卡 2 JJ）
        // 旧版按 subId 排序把 1→卡1、3→卡2 存进了错误映射，必须能被真实槽位一次性纠正
        val legacyWrong = mapOf(1 to 0, 3 to 1)
        val corrected = SimSlotMapper.resolve(legacyWrong, 1, 1)
        assertEquals(1, corrected.second)
        assertEquals(mapOf(1 to 1), corrected.first)
        val calibratedBoth = SimSlotMapper.resolve(corrected.first, 3, 0)
        assertEquals(0, calibratedBoth.second)
        assertEquals(mapOf(1 to 1, 3 to 0), calibratedBoth.first)
        assertEquals(1, SimSlotMapper.resolve(calibratedBoth.first, 1, 1).second)
    }

    @Test
    fun permissionWatchdogAlertsOnlyOnTransition() {
        // 首次检查（prev=null）且权限正常：清掉可能残留的旧告警通知，无副作用
        assertEquals(WatchdogAction.CLEAR, PermissionWatchdog.transition(null, true))
        // 允许 → 允许 / 受限 → 受限：每 30 秒一轮，绝不能重复告警
        assertEquals(WatchdogAction.NONE, PermissionWatchdog.transition(true, true))
        assertEquals(WatchdogAction.NONE, PermissionWatchdog.transition(false, false))
        // 允许 → 受限：立即告警（本次要防住的核心场景）
        assertEquals(WatchdogAction.ALERT, PermissionWatchdog.transition(true, false))
        assertEquals(WatchdogAction.ALERT, PermissionWatchdog.transition(null, false))
        // 受限 → 允许：自动撤通知
        assertEquals(WatchdogAction.CLEAR, PermissionWatchdog.transition(false, true))
    }
}
