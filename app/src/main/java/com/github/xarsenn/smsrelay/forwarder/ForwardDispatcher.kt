package com.github.xarsenn.smsrelay.forwarder

import android.content.Context
import com.github.xarsenn.smsrelay.data.ErrorSanitizer
import com.github.xarsenn.smsrelay.data.LogEntity
import com.github.xarsenn.smsrelay.data.PendingEntity
import com.github.xarsenn.smsrelay.data.Preferences
import com.github.xarsenn.smsrelay.data.SmsRelayDatabase
import com.github.xarsenn.smsrelay.data.TargetConfig
import com.github.xarsenn.smsrelay.data.TargetEntity
import com.github.xarsenn.smsrelay.data.TargetStore
import com.github.xarsenn.smsrelay.data.TargetType
import com.github.xarsenn.smsrelay.data.VerificationCodeExtractor
import com.github.xarsenn.smsrelay.worker.PendingQueueDrainer
import kotlinx.coroutines.flow.first
import java.io.IOException
import com.github.xarsenn.smsrelay.ui.I18n

sealed interface DispatchOutcome {
    data object Done : DispatchOutcome
    data object DeferredQuiet : DispatchOutcome
    data class RetryableFailure(val error: String, val failedTargetIds: Set<Long>) : DispatchOutcome
}

private data class SendOutcome(val error: String?, val retryable: Boolean, val logId: Long)

class ForwardDispatcher(context: Context) {
    private val appContext = context.applicationContext
    private val db = SmsRelayDatabase.get(context)
    private val store = TargetStore(context)
    private val prefs = Preferences(context)

    private fun forwarderFor(type: String): MessageForwarder? = when (type) {
        TargetType.EMAIL -> SmtpForwarder
        TargetType.WECOM -> WecomForwarder
        TargetType.WECOM_APP -> WecomAppForwarder
        TargetType.DINGTALK -> DingtalkForwarder
        TargetType.FEISHU -> FeishuForwarder
        TargetType.GENERIC -> GenericWebhookForwarder
        TargetType.NTFY -> NtfyForwarder
        TargetType.TELEGRAM -> TelegramForwarder
        TargetType.SERVERCHAN -> ServerchanForwarder
        TargetType.PUSHPLUS -> PushplusForwarder
        TargetType.BARK -> BarkForwarder
        TargetType.PUSHDEER -> PushDeerForwarder
        else -> null
    }

    /** 规则试跑：只计算命中结果，不真正发送 */
    suspend fun previewRules(sender: String, body: String, simLabel: String = ""): String {
        val rules = db.ruleDao().observeAll().first()
        val targets = store.observeAll().first().associateBy { it.id }
        val matched = mutableListOf<String>()
        val targetIds = LinkedHashSet<Long>()
        val now = System.currentTimeMillis()
        for (rule in rules) {
            if (!rule.enabled || !rule.matches(sender, body, simLabel, now)) continue
            matched += rule.name
            rule.targetIds().forEach { id ->
                if (targets[id]?.enabled == true) targetIds.add(id)
            }
            if (rule.stopOnMatch) break
        }
        val names = targetIds.mapNotNull { targets[it]?.name }
        return when {
            matched.isEmpty() -> I18n.t("未命中任何启用规则，不会转发", "No enabled rules matched; nothing will be forwarded")
            names.isEmpty() -> I18n.t(
                "命中规则：${matched.joinToString("、")}\n但未勾选可用通道，不会转发",
                "Matched rules: ${matched.joinToString(", ")}\nNo usable channels selected; nothing will be forwarded"
            )
            else -> I18n.t(
                "命中规则：${matched.joinToString("、")}\n将转发到：${names.joinToString("、")}",
                "Matched rules: ${matched.joinToString(", ")}\nWill forward to: ${names.joinToString(", ")}"
            )
        }
    }

    /** onlyTargetIds 非空时仅重发这些通道；isRetry 为 true 时不重复消耗去重与限流配额 */
    suspend fun dispatch(
        sender: String,
        body: String,
        timestamp: Long,
        simLabel: String = "",
        onlyTargetIds: Set<Long> = emptySet(),
        isRetry: Boolean = false
    ): DispatchOutcome {
        if (!prefs.masterEnabled) {
            logSkipped(I18n.t("总开关已关闭", "Master switch is off"), sender, body, timestamp, simLabel)
            return DispatchOutcome.Done
        }
        if (!prefs.isSenderAllowed(sender)) {
            logSkipped(I18n.t("发件人被白名单/黑名单过滤", "Sender filtered by allow/block list"), sender, body, timestamp, simLabel)
            return DispatchOutcome.Done
        }

        val rules = db.ruleDao().observeAll().first()
        val targets = store.observeAll().first().associateBy { it.id }
        val now = System.currentTimeMillis()
        val targetIds = LinkedHashSet<Long>()
        for (rule in rules) {
            if (!rule.enabled) continue
            // 规则时段按短信到达时间判断，避免免打扰/断网积压的短信在补发时因时段变化被误判
            if (rule.matches(sender, body, simLabel, timestamp)) {
                rule.targetIds().forEach { id ->
                    if (targets[id]?.enabled == true) targetIds.add(id)
                }
                if (rule.stopOnMatch) break
            }
        }
        if (onlyTargetIds.isNotEmpty()) targetIds.retainAll(onlyTargetIds)
        if (targetIds.isEmpty()) {
            logSkipped(I18n.t("未命中启用规则或没有可用通道", "No enabled rule matched or no usable channel"), sender, body, timestamp, simLabel)
            return DispatchOutcome.Done
        }

        if (prefs.isQuietNow(now)) return DispatchOutcome.DeferredQuiet

        val safeBody = VerificationCodeMasker.apply(
            body,
            prefs.maskVerificationCode,
            prefs.customMaskRules
        )
        val visibleBody = if (prefs.includeBody) safeBody else
            I18n.t("（已隐藏正文，仅转发发件人与时间）", "(body hidden; only sender and time forwarded)")
        val preview = if (prefs.storeBodyInLogs && prefs.includeBody) visibleBody.take(60)
            else I18n.t("（已隐藏）", "(hidden)")
        val logBody = if (prefs.storeBodyInLogs) safeBody else ""
        val payload = ForwardPayload(
            sender = sender,
            body = visibleBody,
            timestamp = timestamp,
            deviceLabel = prefs.deviceLabel,
            simLabel = simLabel,
            template = prefs.messageTemplate,
            code = VerificationCodeExtractor.extract(safeBody)
        )
        val retryableFailures = mutableListOf<Pair<Long, String>>()
        var attempted = 0
        var dedupSkipped = 0
        for (id in targetIds) {
            val target = targets[id] ?: continue
            // 去重按「发件人+正文+目标通道」计算：双卡收到同一短信时已发过的通道不重复发，未发过的通道照常发
            if (!isRetry && prefs.isDuplicate(sender, body, now, id)) {
                dedupSkipped++
                continue
            }
            if (!isRetry && !prefs.checkHourlyLimit(now)) {
                logSkipped(I18n.t("达到每小时转发上限（${prefs.hourlyLimit} 条）",
                    "Hourly forwarding limit reached (${prefs.hourlyLimit})"), sender, body, timestamp, simLabel)
                return DispatchOutcome.Done
            }
            if (!isRetry) prefs.recordDedup(sender, body, now, id)
            attempted++
            val outcome = sendTo(
                target = target,
                payload = payload.copy(template = target.template.ifBlank { prefs.messageTemplate }),
                sender = sender,
                preview = preview,
                smsTimestamp = timestamp,
                simLabel = simLabel,
                logBody = logBody
            )
            if (outcome.retryable && outcome.error != null) {
                retryableFailures += id to outcome.error
            }
        }
        if (attempted == 0 && dedupSkipped > 0) {
            logSkipped(I18n.t("命中去重窗口（${prefs.dedupSeconds} 秒内已转发到相同通道）",
                "Duplicate within ${prefs.dedupSeconds}s dedup window for all target channels"),
                sender, body, timestamp, simLabel)
        }
        return if (retryableFailures.isNotEmpty()) {
            DispatchOutcome.RetryableFailure(
                error = retryableFailures.first().second,
                failedTargetIds = retryableFailures.map { it.first }.toSet()
            )
        } else {
            DispatchOutcome.Done
        }
    }

    suspend fun sendTest(target: TargetEntity) {
        val payload = ForwardPayload(
            sender = "10086",
            body = I18n.t("【测试】这是一条来自短信转发器的测试消息，说明通道配置正常。",
                "[Test] This is a test message from SMS Relay; the channel is configured correctly."),
            timestamp = System.currentTimeMillis(),
            deviceLabel = prefs.deviceLabel,
            simLabel = "",
            template = target.template.ifBlank { prefs.messageTemplate },
            code = ""
        )
        sendTo(target, payload, "TEST", I18n.t("测试消息", "Test message"), payload.timestamp, "")
    }

    /** 从历史日志手动重发，不改变原失败记录 */
    suspend fun resend(log: LogEntity): String? {
        if (log.body.isBlank()) return I18n.t("该日志未保存正文，无法重发", "This log has no saved body; cannot resend")

        // 系统记录（未命中规则 / 去重 / 限流等）没有绑定通道，按当前规则重新匹配并派发
        if (log.targetId == 0L || log.targetType == "SYSTEM") {
            val rules = db.ruleDao().observeAll().first()
            val targets = store.observeAll().first()
            val usable = targets.filter { it.enabled }.associateBy { it.id }
            val hasMatch = rules.any { rule ->
                rule.enabled && rule.matches(log.sender, log.body, log.simLabel, log.smsTimestamp) &&
                    rule.targetIds().any { usable.containsKey(it) }
            }
            if (!hasMatch) {
                return I18n.t("当前没有匹配的启用规则或可用通道，无法重发",
                    "No enabled rule or usable channel matches; cannot resend")
            }
            return when (val outcome = dispatch(
                sender = log.sender,
                body = log.body,
                timestamp = log.smsTimestamp,
                simLabel = log.simLabel,
                isRetry = true
            )) {
                is DispatchOutcome.RetryableFailure -> outcome.error
                is DispatchOutcome.DeferredQuiet -> I18n.t("当前处于免打扰时段，暂未发送",
                    "Quiet hours active; not sent yet")
                else -> null
            }
        }

        val target = store.getById(log.targetId) ?:
            return I18n.t("原通道已删除，无法重发", "Original channel was deleted; cannot resend")
        val payload = ForwardPayload(
            sender = log.sender,
            body = log.body,
            timestamp = log.smsTimestamp,
            deviceLabel = prefs.deviceLabel,
            simLabel = log.simLabel,
            template = target.template.ifBlank { prefs.messageTemplate },
            code = VerificationCodeExtractor.extract(log.body)
        )
        return sendTo(
            target = target,
            payload = payload,
            sender = log.sender,
            preview = log.bodyPreview,
            smsTimestamp = log.smsTimestamp,
            simLabel = log.simLabel,
            logBody = if (prefs.storeBodyInLogs) log.body else ""
        ).error
    }

    suspend fun resendById(logId: Long): String? {
        val log = db.logDao().getById(logId) ?: return I18n.t("原日志已不存在", "Log entry no longer exists")
        return resend(log)
    }

    /** 记录未转发原因，避免规则/去重/限流静默吞掉短信导致排障困难 */
    private suspend fun logSkipped(
        reason: String,
        sender: String,
        body: String,
        timestamp: Long,
        simLabel: String
    ) {
        val safeBody = VerificationCodeMasker.apply(
            body, prefs.maskVerificationCode, prefs.customMaskRules
        )
        db.logDao().insert(
            LogEntity(
                timestamp = System.currentTimeMillis(),
                sender = sender,
                bodyPreview = if (prefs.storeBodyInLogs) safeBody.take(60) else I18n.t("（已隐藏）", "(hidden)"),
                targetName = I18n.t("转发流程", "Forwarding flow"),
                targetType = "SYSTEM",
                success = false,
                error = I18n.t("未转发：$reason", "Not forwarded: $reason"),
                body = if (prefs.storeBodyInLogs) safeBody else "",
                smsTimestamp = timestamp,
                simLabel = simLabel
            )
        )
    }

    /** 重试次数耗尽后记录彻底放弃的原因 */
    suspend fun logAbandoned(item: PendingEntity, error: String, maxRetries: Int = Preferences.DEFAULT_MAX_RETRIES) {
        logSkipped(I18n.t("重试 $maxRetries 次仍失败：$error",
            "Still failing after $maxRetries retries: $error"),
            item.sender, item.body, item.smsTimestamp, item.simLabel)
    }

    /** 记录派发阶段的异常（如数据库/加密错误），避免静默吞掉 */
    suspend fun logException(item: PendingEntity, throwable: Throwable?) {
        val message = throwable?.message ?: throwable?.javaClass?.simpleName ?: I18n.t("未知错误", "Unknown error")
        val safeBody = VerificationCodeMasker.apply(
            item.body, prefs.maskVerificationCode, prefs.customMaskRules
        )
        val logId = db.logDao().insert(
            LogEntity(
                timestamp = System.currentTimeMillis(),
                sender = item.sender,
                bodyPreview = if (prefs.storeBodyInLogs) safeBody.take(60) else I18n.t("（已隐藏）", "(hidden)"),
                targetName = I18n.t("转发流程", "Forwarding flow"),
                targetType = "SYSTEM",
                success = false,
                error = I18n.t("派发异常：${message.take(200)}", "Dispatch error: ${message.take(200)}"),
                body = if (prefs.storeBodyInLogs) safeBody else "",
                smsTimestamp = item.smsTimestamp,
                simLabel = item.simLabel
            )
        )
        if (prefs.notifyOnFailure) {
            NotificationHelper.notifyFailure(appContext, I18n.t("转发流程", "Forwarding flow"), item.sender, message, logId)
        }
    }

    private suspend fun sendTo(
        target: TargetEntity,
        payload: ForwardPayload,
        sender: String,
        preview: String,
        smsTimestamp: Long,
        simLabel: String,
        logBody: String? = null
    ): SendOutcome {
        val config = TargetConfig.fromJson(target.type, target.configJson)
        val forwarder = forwarderFor(target.type)
        val thrown = when {
            forwarder == null -> ForwardException(I18n.t("未知通道类型: ${target.type}", "Unknown channel type: ${target.type}"))
            config == null -> ForwardException(I18n.t("通道配置解析失败（密钥失效请重新编辑该通道）",
                "Channel config could not be parsed (key invalid; edit this channel again)"))
            !prefs.allowCleartext && target.configJson.contains("http://", ignoreCase = true) ->
                ForwardException(I18n.t("该通道使用明文 HTTP，已在设置中禁用「允许内网明文 HTTP」",
                    "Cleartext HTTP blocked by the Allow cleartext HTTP setting"))
            else -> runCatching { forwarder.send(config, payload) }.exceptionOrNull()
        }
        // 网关可能回显请求体（含短信正文），落库/通知前先抹掉正文片段
        val error = thrown?.message?.let { ErrorSanitizer.scrub(it, payload.body) }
        val retryable = thrown is ForwardException && thrown.retryable ||
            thrown is IOException && thrown !is ForwardException
        val logId = db.logDao().insert(
            LogEntity(
                timestamp = System.currentTimeMillis(),
                sender = sender,
                bodyPreview = preview,
                targetName = target.name,
                targetType = target.type,
                success = error == null,
                error = error.orEmpty(),
                targetId = target.id,
                body = logBody ?: payload.body,
                smsTimestamp = smsTimestamp,
                simLabel = simLabel
            )
        )
        if (error != null && prefs.notifyOnFailure) {
            NotificationHelper.notifyFailure(appContext, target.name, sender, error, logId)
        }
        return SendOutcome(error, retryable, logId)
    }
}
