package com.github.xarsenn.smsrelay.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import org.json.JSONArray
import org.json.JSONObject
import java.util.TimeZone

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
    const val WECOM_APP = "WECOM_APP"
    const val PUSHDEER = "PUSHDEER"

    val labels = mapOf(
        EMAIL to "邮箱 SMTP",
        WECOM to "企业微信群机器人",
        WECOM_APP to "企业微信应用消息",
        DINGTALK to "钉钉群机器人",
        FEISHU to "飞书群机器人",
        GENERIC to "自定义 Webhook",
        NTFY to "ntfy",
        TELEGRAM to "Telegram Bot",
        SERVERCHAN to "Server 酱",
        PUSHPLUS to "PushPlus",
        BARK to "Bark (iOS 推送)",
        PUSHDEER to "PushDeer"
    )

    val labelsEn = mapOf(
        EMAIL to "Email (SMTP)",
        WECOM to "WeCom group bot",
        WECOM_APP to "WeCom app message",
        DINGTALK to "DingTalk group bot",
        FEISHU to "Feishu group bot",
        GENERIC to "Custom Webhook",
        NTFY to "ntfy",
        TELEGRAM to "Telegram Bot",
        SERVERCHAN to "ServerChan",
        PUSHPLUS to "PushPlus",
        BARK to "Bark (iOS push)",
        PUSHDEER to "PushDeer"
    )

    val all = listOf(
        EMAIL, WECOM, WECOM_APP, DINGTALK, FEISHU, GENERIC, NTFY,
        TELEGRAM, SERVERCHAN, PUSHPLUS, BARK, PUSHDEER
    )
}

object RuleMode {
    const val REGEX = "REGEX"
    const val CONTAINS = "CONTAINS"
    val labels = mapOf(REGEX to "正则匹配", CONTAINS to "包含匹配")
    val labelsEn = mapOf(REGEX to "Regex", CONTAINS to "Contains")
}

object RuleLogic {
    const val AND = "AND"
    const val OR = "OR"
    val labels = mapOf(AND to "且 (AND)", OR to "或 (OR)")
    val labelsEn = mapOf(AND to "AND", OR to "OR")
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
    @ColumnInfo(name = "sim_pattern") val simPattern: String = "",
    /** 排除条件：命中发件人或正文则不转发（如「退订」「广告」） */
    @ColumnInfo(name = "exclude_pattern") val excludePattern: String = "",
    /** 发件人与正文条件之间的组合方式：AND / OR */
    @ColumnInfo(name = "match_logic") val matchLogic: String = RuleLogic.AND,
    /** 单规则生效时段（HH:mm），留空表示全天；支持跨午夜 */
    @ColumnInfo(name = "time_start") val timeStart: String = "",
    @ColumnInfo(name = "time_end") val timeEnd: String = "",
    /** 生效星期，逗号分隔 1(周一)~7(周日)，留空表示每天 */
    @ColumnInfo(name = "weekdays") val weekdays: String = "",
    /** 规则分组名称，仅用于列表归类展示 */
    @ColumnInfo(name = "group_name") val groupName: String = ""
) {
    fun targetIds(): List<Long> = runCatching {
        val array = JSONArray(targetIdsJson)
        (0 until array.length()).map { array.getLong(it) }
    }.getOrDefault(emptyList())

    fun matches(
        sender: String,
        body: String,
        simLabel: String = "",
        now: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        val senderOk = matchField(senderPattern, sender)
        val bodyOk = matchField(bodyPattern, body)
        val positive = when {
            senderPattern.isBlank() && bodyPattern.isBlank() -> true
            senderPattern.isBlank() -> bodyOk
            bodyPattern.isBlank() -> senderOk
            matchLogic == RuleLogic.OR -> senderOk || bodyOk
            else -> senderOk && bodyOk
        }
        if (!positive) return false
        if (excludePattern.isNotBlank() &&
            (matchField(excludePattern, body) || matchField(excludePattern, sender))
        ) return false
        // 忽略空白差异：「卡1」「卡 1」「卡 1 Annie」都能匹配到实际 simLabel
        val normalizedSimLabel = simLabel.filter { !it.isWhitespace() }
        val simOk = simPattern.isBlank() || simPattern
            .split(",", "，", ";", "；")
            .map { it.filter { ch -> !ch.isWhitespace() } }
            .filter { it.isNotEmpty() }
            .any { normalizedSimLabel.contains(it, ignoreCase = true) }
        if (!simOk) return false
        return RuleSchedule.isActive(now, timeStart, timeEnd, weekdays, timeZone)
    }

    private fun matchField(pattern: String, value: String): Boolean {
        if (pattern.isBlank()) return true
        if (pattern.length > SafeRegex.MAX_PATTERN_LENGTH) return false
        return if (matchMode == RuleMode.CONTAINS) {
            value.contains(pattern, ignoreCase = true)
        } else {
            SafeRegex.containsMatchIn(pattern, value)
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
                    to = o.optString("to"),
                    subject = o.optString("subject")
                )
                TargetType.WECOM -> WecomConfig(o.optString("webhookUrl"))
                TargetType.WECOM_APP -> WecomAppConfig(
                    corpId = o.optString("corpId"),
                    secret = o.optString("secret"),
                    agentId = o.optString("agentId"),
                    toUser = o.optString("toUser", "@all")
                )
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
                    o.optString("payloadTemplate"),
                    o.optString("method", "POST")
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
                    o.optString("title"),
                    o.optString("sound"),
                    o.optString("icon"),
                    o.optString("group", "SmsRelay"),
                    o.optBoolean("isArchive", false)
                )
                TargetType.PUSHDEER -> PushDeerConfig(
                    o.optString("serverUrl", "https://api2.pushdeer.com"),
                    o.optString("pushKey")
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
    val to: String, // 多个收件人用逗号分隔
    val subject: String = "" // 自定义邮件主题，支持 {sender} {device} {time} {sim}
) : TargetConfig {
    override fun toJson(): String = JSONObject().apply {
        put("smtpHost", smtpHost)
        put("smtpPort", smtpPort)
        put("security", security)
        put("username", username)
        put("password", password)
        put("from", from)
        put("to", to)
        put("subject", subject)
    }.toString()

    fun recipients(): List<String> = to.split(",", "，")
        .map { it.trim() }.filter { it.contains("@") }
}

data class WecomConfig(val webhookUrl: String) : TargetConfig {
    override fun toJson(): String = JSONObject().put("webhookUrl", webhookUrl).toString()
}

data class WecomAppConfig(
    val corpId: String,
    val secret: String,
    val agentId: String,
    val toUser: String = "@all"
) : TargetConfig {
    override fun toJson(): String = JSONObject().apply {
        put("corpId", corpId)
        put("secret", secret)
        put("agentId", agentId)
        put("toUser", toUser)
    }.toString()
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
    val payloadTemplate: String = "",
    val method: String = "POST" // POST / GET
) : TargetConfig {
    override fun toJson(): String = JSONObject().apply {
        put("webhookUrl", webhookUrl)
        put("headers", headers)
        put("payloadTemplate", payloadTemplate)
        put("method", method)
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
    val title: String = "",
    val sound: String = "",
    val icon: String = "",
    val group: String = "SmsRelay",
    val isArchive: Boolean = false
) : TargetConfig {
    override fun toJson(): String = JSONObject().apply {
        put("serverUrl", serverUrl)
        put("deviceKey", deviceKey)
        put("title", title)
        put("sound", sound)
        put("icon", icon)
        put("group", group)
        put("isArchive", isArchive)
    }.toString()
}

data class PushDeerConfig(
    val serverUrl: String = "https://api2.pushdeer.com",
    val pushKey: String
) : TargetConfig {
    override fun toJson(): String = JSONObject().apply {
        put("serverUrl", serverUrl)
        put("pushKey", pushKey)
    }.toString()
}
