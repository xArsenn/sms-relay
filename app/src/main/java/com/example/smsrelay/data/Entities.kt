package com.example.smsrelay.data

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

    val labels = mapOf(
        EMAIL to "邮箱 SMTP",
        WECOM to "企业微信群机器人",
        DINGTALK to "钉钉群机器人",
        FEISHU to "飞书群机器人",
        GENERIC to "自定义 Webhook"
    )

    val all = listOf(EMAIL, WECOM, DINGTALK, FEISHU, GENERIC)
}

@Entity(tableName = "targets")
data class TargetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: String,
    val configJson: String,
    val enabled: Boolean = true
)

@Entity(tableName = "rules")
data class RuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val senderPattern: String = "",
    val bodyPattern: String = "",
    val targetIdsJson: String = "[]",
    val enabled: Boolean = true
) {
    fun targetIds(): List<Long> = runCatching {
        val array = JSONArray(targetIdsJson)
        (0 until array.length()).map { array.getLong(it) }
    }.getOrDefault(emptyList())

    fun matches(sender: String, body: String): Boolean {
        val senderOk = senderPattern.isBlank() ||
            runCatching { Regex(senderPattern).containsMatchIn(sender) }.getOrDefault(false)
        val bodyOk = bodyPattern.isBlank() ||
            runCatching { Regex(bodyPattern).containsMatchIn(body) }.getOrDefault(false)
        return senderOk && bodyOk
    }
}

@Entity(tableName = "logs")
data class LogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val sender: String,
    val bodyPreview: String,
    val targetName: String,
    val targetType: String,
    val success: Boolean,
    val error: String = ""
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
                    o.optString("headers")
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

data class GenericConfig(val webhookUrl: String, val headers: String = "") : TargetConfig {
    override fun toJson(): String = JSONObject().apply {
        put("webhookUrl", webhookUrl)
        put("headers", headers)
    }.toString()
}
