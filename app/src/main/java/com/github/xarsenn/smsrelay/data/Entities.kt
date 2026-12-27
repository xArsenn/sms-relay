package com.github.xarsenn.smsrelay.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import org.json.JSONArray
import org.json.JSONObject

object TargetType {
    const val EMAIL = "EMAIL"
    const val WECOM = "WECOM"
    const val DINGTALK = "DINGTALK"
    const val FEISHU = "FEISHU"
    const val GENERIC = "GENERIC"
    const val NTFY = "NTFY"
    const val TELEGRAM = "TELEGRAM"
    const val SERVERCHAN = "SERVERCHAN"
    const val PUSHPLUS = "PUSHPLUS"
    const val BARK = "BARK"

    val labels = mapOf(
        EMAIL to "邮箱 SMTP",
        WECOM to "企业微信群机器人",
        DINGTALK to "钉钉群机器人",
        FEISHU to "飞书群机器人",
        GENERIC to "自定义 Webhook",
        NTFY to "ntfy",
        TELEGRAM to "Telegram Bot",
        SERVERCHAN to "Server 酱",
        PUSHPLUS to "PushPlus",
        BARK to "Bark (iOS 推送)"
    )

    val all = listOf(EMAIL, WECOM, DINGTALK, FEISHU, GENERIC, NTFY, TELEGRAM, SERVERCHAN, PUSHPLUS, BARK)
}

object RuleMode {
    const val REGEX = "REGEX"
    const val CONTAINS = "CONTAINS"
    val labels = mapOf(REGEX to "正则匹配", CONTAINS to "包含匹配")
}

@Entity(tableName = "targets")
data class TargetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: String,
    val configJson: String,
    val enabled: Boolean = true,
    /** 通道独立的消息模板，留空则使用全局模板 */
    @ColumnInfo(name = "template") val template: String = "",
    /** 自定义 Webhook 的请求体模板，留空则使用默认 JSON */
    @ColumnInfo(name = "payload_template") val payloadTemplate: String = ""
)

@Entity(tableName = "rules")
data class RuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "sender_pattern") val senderPattern: String = "",
    @ColumnInfo(name = "body_pattern") val bodyPattern: String = "",
    @ColumnInfo(name = "target_ids_json") val targetIdsJson: String = "[]",
    val enabled: Boolean = true,
    @ColumnInfo(name = "match_mode") val matchMode: String = RuleMode.REGEX,
    /** 数字越小越先执行 */
    val priority: Int = 100,
    @ColumnInfo(name = "stop_on_match") val stopOnMatch: Boolean = false,
    /** SIM 卡条件，如「卡 1」或「卡 1,卡 2」，留空表示不限 */
    @ColumnInfo(name = "sim_pattern") val simPattern: String = ""
) {
    fun targetIds(): List<Long> = runCatching {
        val array = JSONArray(targetIdsJson)
        (0 until array.length()).map { array.getLong(it) }
    }.getOrDefault(emptyList())

    fun matches(sender: String, body: String, simLabel: String = ""): Boolean {
        val senderOk = matchField(senderPattern, sender)
        val bodyOk = matchField(bodyPattern, body)
        val simOk = simPattern.isBlank() || simPattern
            .split(",", "，", ";", "；")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .any { simLabel.contains(it, ignoreCase = true) }
        return senderOk && bodyOk && simOk
    }

    private fun matchField(pattern: String, value: String): Boolean {
        if (pattern.isBlank()) return true
        return if (matchMode == RuleMode.CONTAINS) {
            value.contains(pattern, ignoreCase = true)
        } else {
            runCatching { Regex(pattern).containsMatchIn(value) }.getOrDefault(false)
        }
    }
}

/** 免打扰 / 断网期间暂存的待发短信；数据库是唯一可信队列，进程死亡或重启都不会丢。 */
@Entity(tableName = "pending")
data class PendingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sender: String,
    val body: String,
    @ColumnInfo(name = "sms_timestamp") val smsTimestamp: Long,
    @ColumnInfo(name = "sim_label") val simLabel: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "retry_count") val retryCount: Int = 0,
    @ColumnInfo(name = "next_retry_at") val nextRetryAt: Long = 0,
    /** 仅重试上次失败的通道，避免已成功通道重复发送 */
    @ColumnInfo(name = "retry_target_ids_json") val retryTargetIdsJson: String = "[]"
) {
    fun retryTargetIds(): Set<Long> = runCatching {
        val array = JSONArray(retryTargetIdsJson)
        (0 until array.length()).map { array.getLong(it) }.toSet()
    }.getOrDefault(emptySet())
}

@Entity(tableName = "logs")
data class LogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val sender: String,
    @ColumnInfo(name = "body_preview") val bodyPreview: String,
    @ColumnInfo(name = "target_name") val targetName: String,
    @ColumnInfo(name = "target_type") val targetType: String,
    val success: Boolean,
    val error: String = "",
    /** 用于失败重发 */
    @ColumnInfo(name = "target_id") val targetId: Long = 0,
    /** 实际转发的正文（已按隐私设置处理） */
    val body: String = "",
    @ColumnInfo(name = "sms_timestamp") val smsTimestamp: Long = 0,
    @ColumnInfo(name = "sim_label") val simLabel: String = ""
)

sealed interface TargetConfig {
    fun toJson(): String

    companion object {
        fun fromJson(type: String, json: String): TargetConfig? = runCatching {
            val o = JSONObject(json)
            when (type) {
                TargetType.EMAIL -> EmailConfig(
                    smtpHost = o.optString("smtpHost"),
                    smtpPort = o.optInt("smtpPort", 465),
                    security = o.optString("security", "SSL"),
                    username = o.optString("username"),
                    password = o.optString("password"),
                    from = o.optString("from", o.optString("username")),
                    to = o.optString("to")
                )
                TargetType.WECOM -> WecomConfig(o.optString("webhookUrl"))
                TargetType.DINGTALK -> DingtalkConfig(
                    o.optString("webhookUrl"),
                    o.optString("secret")
                )
                TargetType.FEISHU -> FeishuConfig(
                    o.optString("webhookUrl"),
                    o.optString("secret")
                )
                TargetType.GENERIC -> GenericConfig(
                    o.optString("webhookUrl"),
                    o.optString("headers"),
                    o.optString("payloadTemplate")
                )
                TargetType.NTFY -> NtfyConfig(
                    o.optString("serverUrl", "https://ntfy.sh"),
                    o.optString("topic"),
                    o.optString("token")
                )
                TargetType.TELEGRAM -> TelegramConfig(
                    o.optString("botToken"),
                    o.optString("chatId")
                )
                TargetType.SERVERCHAN -> ServerchanConfig(o.optString("sendKey"))
                TargetType.PUSHPLUS -> PushplusConfig(
                    o.optString("token"),
                    o.optString("topic")
                )
                TargetType.BARK -> BarkConfig(
                    o.optString("serverUrl", "https://api.day.app"),
                    o.optString("deviceKey"),
                    o.optString("title")
                )
                else -> null
            }
        }.getOrNull()
    }
}

data class EmailConfig(
    val smtpHost: String,
    val smtpPort: Int,
    val security: String, // SSL / STARTTLS / NONE
    val username: String,
    val password: String,
    val from: String,
    val to: String // 多个收件人用逗号分隔
) : TargetConfig {
    override fun toJson(): String = JSONObject().apply {
        put("smtpHost", smtpHost)
        put("smtpPort", smtpPort)
        put("security", security)
        put("username", username)
        put("password", password)
        put("from", from)
        put("to", to)
    }.toString()

    fun recipients(): List<String> = to.split(",", "，")
        .map { it.trim() }.filter { it.contains("@") }
}

data class WecomConfig(val webhookUrl: String) : TargetConfig {
    override fun toJson(): String = JSONObject().put("webhookUrl", webhookUrl).toString()
}

data class DingtalkConfig(val webhookUrl: String, val secret: String = "") : TargetConfig {
    override fun toJson(): String = JSONObject().apply {
        put("webhookUrl", webhookUrl)
        put("secret", secret)
    }.toString()
}

data class FeishuConfig(val webhookUrl: String, val secret: String = "") : TargetConfig {
    override fun toJson(): String = JSONObject().apply {
        put("webhookUrl", webhookUrl)
        put("secret", secret)
    }.toString()
}

data class GenericConfig(
    val webhookUrl: String,
    val headers: String = "",
    val payloadTemplate: String = ""
) : TargetConfig {
    override fun toJson(): String = JSONObject().apply {
        put("webhookUrl", webhookUrl)
        put("headers", headers)
        put("payloadTemplate", payloadTemplate)
    }.toString()
}

data class NtfyConfig(
    val serverUrl: String = "https://ntfy.sh",
    val topic: String,
    val token: String = ""
) : TargetConfig {
    override fun toJson(): String = JSONObject().apply {
        put("serverUrl", serverUrl)
        put("topic", topic)
        put("token", token)
    }.toString()
}

data class TelegramConfig(val botToken: String, val chatId: String) : TargetConfig {
    override fun toJson(): String = JSONObject().apply {
        put("botToken", botToken)
        put("chatId", chatId)
    }.toString()
}

data class ServerchanConfig(val sendKey: String) : TargetConfig {
    override fun toJson(): String = JSONObject().put("sendKey", sendKey).toString()
}

data class PushplusConfig(val token: String, val topic: String = "") : TargetConfig {
    override fun toJson(): String = JSONObject().apply {
        put("token", token)
        put("topic", topic)
    }.toString()
}

data class BarkConfig(
    val serverUrl: String = "https://api.day.app",
    val deviceKey: String,
    val title: String = ""
) : TargetConfig {
    override fun toJson(): String = JSONObject().apply {
        put("serverUrl", serverUrl)
        put("deviceKey", deviceKey)
        put("title", title)
    }.toString()
}
