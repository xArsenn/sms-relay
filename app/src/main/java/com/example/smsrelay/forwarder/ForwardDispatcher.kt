package com.example.smsrelay.forwarder

import android.content.Context
import com.example.smsrelay.data.LogEntity
import com.example.smsrelay.data.PendingEntity
import com.example.smsrelay.data.Preferences
import com.example.smsrelay.data.SmsRelayDatabase
import com.example.smsrelay.data.TargetConfig
import com.example.smsrelay.data.TargetEntity
import com.example.smsrelay.data.TargetStore
import com.example.smsrelay.data.TargetType
import kotlinx.coroutines.flow.first

class ForwardDispatcher(context: Context) {
    private val appContext = context.applicationContext
    private val db = SmsRelayDatabase.get(context)
    private val store = TargetStore(context)
    private val prefs = Preferences(context)

    private fun forwarderFor(type: String): MessageForwarder? = when (type) {
        TargetType.EMAIL -> SmtpForwarder
        TargetType.WECOM -> WecomForwarder
        TargetType.DINGTALK -> DingtalkForwarder
        TargetType.FEISHU -> FeishuForwarder
        TargetType.GENERIC -> GenericWebhookForwarder
        TargetType.NTFY -> NtfyForwarder
        TargetType.TELEGRAM -> TelegramForwarder
        TargetType.SERVERCHAN -> ServerchanForwarder
        TargetType.PUSHPLUS -> PushplusForwarder
        else -> null
    }

    /** 返回 true 表示因免打扰暂缓，调用方应保留待发队列；false 表示本次已处理完毕 */
    suspend fun dispatch(sender: String, body: String, timestamp: Long, simLabel: String = ""): Boolean {
        if (!prefs.masterEnabled) return false
        if (!prefs.isSenderAllowed(sender)) return false

        val rules = db.ruleDao().observeAll().first()
        val targets = store.observeAll().first().associateBy { it.id }
        val targetIds = LinkedHashSet<Long>()
        for (rule in rules) {
            if (!rule.enabled) continue
            if (rule.matches(sender, body)) {
                rule.targetIds().forEach { id ->
                    if (targets[id]?.enabled == true) targetIds.add(id)
                }
                if (rule.stopOnMatch) break
            }
        }
        if (targetIds.isEmpty()) return false

        val now = System.currentTimeMillis()
        if (prefs.isQuietNow(now)) return true
        // 先只读查重、再判断限流，最后才写入去重窗口，避免限流丢弃时误消耗去重条目
        if (prefs.isDuplicate(sender, body, now)) return false
        if (!prefs.checkHourlyLimit(now)) return false
        prefs.recordDedup(sender, body, now)

        val safeBody = if (prefs.maskVerificationCode) VerificationCodeMasker.mask(body) else body
        val visibleBody = if (prefs.includeBody) safeBody else "（已隐藏正文，仅转发发件人与时间）"
        val preview = if (prefs.includeBody) visibleBody.take(60) else "（已隐藏）"
        val logBody = if (prefs.storeBodyInLogs) safeBody else ""
        val payload = ForwardPayload(
            sender = sender,
            body = visibleBody,
            timestamp = timestamp,
            deviceLabel = prefs.deviceLabel,
            simLabel = simLabel,
            template = prefs.messageTemplate
        )
        for (id in targetIds) {
            val target = targets[id] ?: continue
            sendTo(
                target = target,
                payload = payload.copy(template = target.template.ifBlank { prefs.messageTemplate }),
                sender = sender,
                preview = preview,
                smsTimestamp = timestamp,
                simLabel = simLabel,
                logBody = logBody
            )
        }
        return false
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
        )
    }

    /** 记录派发阶段的异常（如数据库/加密错误），避免静默吞掉 */
    suspend fun logException(item: PendingEntity, throwable: Throwable?) {
        val message = throwable?.message ?: throwable?.javaClass?.simpleName ?: "未知错误"
        val safeBody = if (prefs.maskVerificationCode) VerificationCodeMasker.mask(item.body) else item.body
        db.logDao().insert(
            LogEntity(
                timestamp = System.currentTimeMillis(),
                sender = item.sender,
                bodyPreview = safeBody.take(60),
                targetName = "转发流程",
                targetType = "SYSTEM",
                success = false,
                error = "派发异常：$message",
                body = if (prefs.storeBodyInLogs) safeBody else "",
                smsTimestamp = item.smsTimestamp,
                simLabel = item.simLabel
            )
        )
        if (prefs.notifyOnFailure) {
            NotificationHelper.notifyFailure(appContext, "转发流程", item.sender, message)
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
    ): String? {
        val config = TargetConfig.fromJson(target.type, target.configJson)
        val forwarder = forwarderFor(target.type)
        val error = when {
            forwarder == null -> "未知通道类型: ${target.type}"
            config == null -> "通道配置解析失败（密钥失效请重新编辑该通道）"
            else -> runCatching { forwarder.send(config, payload) }.exceptionOrNull()?.message
        }
        db.logDao().insert(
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
            NotificationHelper.notifyFailure(appContext, target.name, sender, error)
        }
        return error
    }
}
