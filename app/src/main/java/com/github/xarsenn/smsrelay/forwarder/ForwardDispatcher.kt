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
import com.github.xarsenn.smsrelay.worker.PendingQueueDrainer
import kotlinx.coroutines.flow.first
import java.io.IOException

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
            matched.isEmpty() -> "未命中任何启用规则，不会转发"
            names.isEmpty() -> "命中规则：${matched.joinToString("、")}\n但未勾选可用通道，不会转发"
            else -> "命中规则：${matched.joinToString("、")}\n将转发到：${names.joinToString("、")}"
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
            logSkipped("总开关已关闭", sender, body, timestamp, simLabel)
            return DispatchOutcome.Done
        }
        if (!prefs.isSenderAllowed(sender)) {
            logSkipped("发件人被白名单/黑名单过滤", sender, body, timestamp, simLabel)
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
            logSkipped("未命中启用规则或没有可用通道", sender, body, timestamp, simLabel)
            return DispatchOutcome.Done
        }

        if (prefs.isQuietNow(now)) return DispatchOutcome.DeferredQuiet
        if (!isRetry) {
            if (prefs.isDuplicate(sender, body, now)) {
                logSkipped("命中去重窗口（${prefs.dedupSeconds} 秒内重复短信）", sender, body, timestamp, simLabel)
                return DispatchOutcome.Done
            }
            if (!prefs.checkHourlyLimit(now)) {
                logSkipped("达到每小时转发上限（${prefs.hourlyLimit} 条）", sender, body, timestamp, simLabel)
                return DispatchOutcome.Done
            }
            prefs.recordDedup(sender, body, now)
        }

        val safeBody = VerificationCodeMasker.apply(
            body,
            prefs.maskVerificationCode,
            prefs.customMaskRules
        )
        val visibleBody = if (prefs.includeBody) safeBody else "（已隐藏正文，仅转发发件人与时间）"
        val preview = if (prefs.storeBodyInLogs && prefs.includeBody) visibleBody.take(60) else "（已隐藏）"
        val logBody = if (prefs.storeBodyInLogs) safeBody else ""
        val payload = ForwardPayload(
            sender = sender,
            body = visibleBody,
            timestamp = timestamp,
            deviceLabel = prefs.deviceLabel,
            simLabel = simLabel,
            template = prefs.messageTemplate
        )
        val retryableFailures = mutableListOf<Pair<Long, String>>()
        for (id in targetIds) {
            val target = targets[id] ?: continue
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
            body = "【测试】这是一条来自短信转发器的测试消息，说明通道配置正常。",
            timestamp = System.currentTimeMillis(),
            deviceLabel = prefs.deviceLabel,
            simLabel = "",
            template = target.template.ifBlank { prefs.messageTemplate }
        )
        sendTo(target, payload, "TEST", "测试消息", payload.timestamp, "")
    }

    /** 从历史日志手动重发，不改变原失败记录 */
    suspend fun resend(log: LogEntity): String? {
        if (log.body.isBlank()) return "该日志未保存正文，无法重发"
        val target = store.getById(log.targetId) ?: return "原通道已删除，无法重发"
        val payload = ForwardPayload(
            sender = log.sender,
            body = log.body,
            timestamp = log.smsTimestamp,
            deviceLabel = prefs.deviceLabel,
            simLabel = log.simLabel,
            template = target.template.ifBlank { prefs.messageTemplate }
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
        val log = db.logDao().getById(logId) ?: return "原日志已不存在"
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
                bodyPreview = if (prefs.storeBodyInLogs) safeBody.take(60) else "（已隐藏）",
                targetName = "转发流程",
                targetType = "SYSTEM",
                success = false,
                error = "未转发：$reason",
                body = if (prefs.storeBodyInLogs) safeBody else "",
                smsTimestamp = timestamp,
                simLabel = simLabel
            )
        )
    }

    /** 重试次数耗尽后记录彻底放弃的原因 */
    suspend fun logAbandoned(item: PendingEntity, error: String) {
        logSkipped("重试 ${PendingQueueDrainer.MAX_RETRIES} 次仍失败：$error",
            item.sender, item.body, item.smsTimestamp, item.simLabel)
    }

    /** 记录派发阶段的异常（如数据库/加密错误），避免静默吞掉 */
    suspend fun logException(item: PendingEntity, throwable: Throwable?) {
        val message = throwable?.message ?: throwable?.javaClass?.simpleName ?: "未知错误"
        val safeBody = VerificationCodeMasker.apply(
            item.body, prefs.maskVerificationCode, prefs.customMaskRules
        )
        val logId = db.logDao().insert(
            LogEntity(
                timestamp = System.currentTimeMillis(),
                sender = item.sender,
                bodyPreview = if (prefs.storeBodyInLogs) safeBody.take(60) else "（已隐藏）",
                targetName = "转发流程",
                targetType = "SYSTEM",
                success = false,
                error = "派发异常：${message.take(200)}",
                body = if (prefs.storeBodyInLogs) safeBody else "",
                smsTimestamp = item.smsTimestamp,
                simLabel = item.simLabel
            )
        )
        if (prefs.notifyOnFailure) {
            NotificationHelper.notifyFailure(appContext, "转发流程", item.sender, message, logId)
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
            forwarder == null -> ForwardException("未知通道类型: ${target.type}")
            config == null -> ForwardException("通道配置解析失败（密钥失效请重新编辑该通道）")
            !prefs.allowCleartext && target.configJson.contains("http://", ignoreCase = true) ->
                ForwardException("该通道使用明文 HTTP，已在设置中禁用「允许内网明文 HTTP」")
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
