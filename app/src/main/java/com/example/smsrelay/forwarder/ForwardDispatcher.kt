package com.example.smsrelay.forwarder

import android.content.Context
import com.example.smsrelay.data.LogEntity
import com.example.smsrelay.data.Preferences
import com.example.smsrelay.data.SmsRelayDatabase
import com.example.smsrelay.data.TargetConfig
import com.example.smsrelay.data.TargetEntity
import com.example.smsrelay.data.TargetType
import kotlinx.coroutines.flow.first

class ForwardDispatcher(context: Context) {
    private val db = SmsRelayDatabase.get(context)
    private val prefs = Preferences(context)

    private fun forwarderFor(type: String): MessageForwarder? = when (type) {
        TargetType.EMAIL -> SmtpForwarder
        TargetType.WECOM -> WecomForwarder
        TargetType.DINGTALK -> DingtalkForwarder
        TargetType.FEISHU -> FeishuForwarder
        TargetType.GENERIC -> GenericWebhookForwarder
        else -> null
    }

    suspend fun dispatch(sender: String, body: String, timestamp: Long) {
        if (!prefs.masterEnabled) return
        if (!prefs.shouldForward(sender, body, timestamp)) return

        val rules = db.ruleDao().observeAll().first()
        val targets = db.targetDao().observeAll().first().associateBy { it.id }
        val matchedRuleIds = rules.filter { it.enabled && it.matches(sender, body) }
        val targetIds = matchedRuleIds.flatMap { it.targetIds() }.distinct()
        if (targetIds.isEmpty()) return

        val visibleBody = if (prefs.includeBody) body else "（已隐藏正文，仅转发发件人与时间）"
        val payload = ForwardPayload(sender, visibleBody, timestamp, prefs.deviceLabel)
        val preview = if (prefs.includeBody) body.take(60) else "（已隐藏）"

        for (id in targetIds) {
            val target = targets[id] ?: continue
            if (!target.enabled) continue
            sendTo(target, payload, sender, preview)
        }
    }

    suspend fun sendTest(target: TargetEntity) {
        val payload = ForwardPayload(
            sender = "10086",
            body = "【测试】这是一条来自短信转发器的测试消息，说明通道配置正常。",
            timestamp = System.currentTimeMillis(),
            deviceLabel = prefs.deviceLabel
        )
        sendTo(target, payload, "TEST", "测试消息")
    }

    private suspend fun sendTo(
        target: TargetEntity,
        payload: ForwardPayload,
        sender: String,
        preview: String
    ) {
        val config = TargetConfig.fromJson(target.type, target.configJson)
        val forwarder = forwarderFor(target.type)
        val error = when {
            forwarder == null -> "未知通道类型: ${target.type}"
            config == null -> "通道配置解析失败"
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
                error = error.orEmpty()
            )
        )
    }
}
