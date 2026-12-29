package com.github.xarsenn.smsrelay.forwarder

import android.util.Base64
import com.github.xarsenn.smsrelay.data.BarkConfig
import com.github.xarsenn.smsrelay.data.DingtalkConfig
import com.github.xarsenn.smsrelay.data.ErrorSanitizer
import com.github.xarsenn.smsrelay.data.FeishuConfig
import com.github.xarsenn.smsrelay.data.GenericConfig
import com.github.xarsenn.smsrelay.data.NtfyConfig
import com.github.xarsenn.smsrelay.data.Preferences
import com.github.xarsenn.smsrelay.data.PushDeerConfig
import com.github.xarsenn.smsrelay.data.PushplusConfig
import com.github.xarsenn.smsrelay.data.ServerchanConfig
import com.github.xarsenn.smsrelay.data.TargetConfig
import com.github.xarsenn.smsrelay.data.TelegramConfig
import com.github.xarsenn.smsrelay.data.WecomAppConfig
import com.github.xarsenn.smsrelay.data.WecomConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import com.github.xarsenn.smsrelay.ui.I18n

data class ForwardPayload(
    val sender: String,
    val body: String,
    val timestamp: Long,
    val deviceLabel: String,
    val simLabel: String = "",
    val template: String = "",
    /** 从正文提取的验证码，供 {code} 变量使用；识别不到时为空串 */
    val code: String = ""
) {
    val timeText: String
        get() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date(timestamp))

    /** 按模板一次性替换变量，避免正文里包含占位符时被二次替换 */
    fun formatted(): String = render(template.ifBlank { Preferences.DEFAULT_TEMPLATE })

    fun render(tpl: String): String {
        val vars = mapOf(
            "{sender}" to sender,
            "{body}" to body,
            "{time}" to timeText,
            "{device}" to deviceLabel,
            "{sim}" to simLabel,
            "{code}" to code
        )
        return VARIABLES.replace(tpl) { vars[it.value] ?: it.value }
    }

    companion object {
        private val VARIABLES = Regex("\\{(sender|body|time|device|sim|code)\\}")
    }
}

class ForwardException(message: String, val retryable: Boolean = false) : IOException(message)

interface MessageForwarder {
    suspend fun send(config: TargetConfig, payload: ForwardPayload)
}

object Http {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()
}

private suspend fun postJson(url: String, json: String, extraHeaders: Map<String, String> = emptyMap()): String =
    withContext(Dispatchers.IO) {
        val body = json.toRequestBody("application/json; charset=utf-8".toMediaType())
        val builder = Request.Builder().url(url).post(body)
        extraHeaders.forEach { (k, v) -> builder.header(k, v) }
        Http.client.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw ForwardException("HTTP ${response.code}: ${ErrorSanitizer.sanitize(text)}", isRetryableStatus(response.code))
            }
            text
        }
    }

private suspend fun postText(url: String, text: String, extraHeaders: Map<String, String> = emptyMap()): String =
    withContext(Dispatchers.IO) {
        val body = text.toRequestBody("text/plain; charset=utf-8".toMediaType())
        val builder = Request.Builder().url(url).post(body)
        extraHeaders.forEach { (k, v) -> builder.header(k, v) }
        Http.client.newCall(builder.build()).execute().use { response ->
            val result = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw ForwardException("HTTP ${response.code}: ${ErrorSanitizer.sanitize(result)}", isRetryableStatus(response.code))
            }
            result
        }
    }

private suspend fun postForm(url: String, params: Map<String, String>): String =
    withContext(Dispatchers.IO) {
        val form = FormBody.Builder().apply {
            params.forEach { (k, v) -> add(k, v) }
        }.build()
        Http.client.newCall(Request.Builder().url(url).post(form).build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw ForwardException("HTTP ${response.code}: ${ErrorSanitizer.sanitize(text)}", isRetryableStatus(response.code))
            }
            text
        }
    }

private suspend fun getText(url: String, extraHeaders: Map<String, String> = emptyMap()): String =
    withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url).get()
        extraHeaders.forEach { (k, v) -> builder.header(k, v) }
        Http.client.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw ForwardException("HTTP ${response.code}: ${ErrorSanitizer.sanitize(text)}", isRetryableStatus(response.code))
            }
            text
        }
    }

private fun isRetryableStatus(code: Int): Boolean = code >= 500 || code == 429 || code == 408

/** 按 UTF-8 字节数截断，避免超出企业微信/钉钉的正文长度限制 */
private fun truncateUtf8(text: String, maxBytes: Int): String {
    val bytes = text.toByteArray(StandardCharsets.UTF_8)
    if (bytes.size <= maxBytes) return text
    var end = maxBytes
    while (end > 0 && (bytes[end].toInt() and 0xC0) == 0x80) end--
    return String(bytes, 0, end, StandardCharsets.UTF_8) + "…"
}

private fun hmacBase64(key: ByteArray, data: ByteArray): String {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(key, "HmacSHA256"))
    return Base64.encodeToString(mac.doFinal(data), Base64.NO_WRAP)
}

private fun jsonEscape(value: String): String {
    val quoted = JSONObject.quote(value)
    return quoted.substring(1, quoted.length - 1)
}

/** 部分机器人网关在异常时返回 HTML 或空响应，转成可读错误而不是原始 JSONException */
private fun parseResponseObject(text: String, platform: String): JSONObject =
    runCatching { JSONObject(text) }.getOrElse {
        throw ForwardException(I18n.t(
            "$platform 返回非 JSON 响应: ${text.take(160).ifBlank { "(空响应)" }}",
            "$platform returned a non-JSON response: ${text.take(160).ifBlank { "(empty response)" }}"
        ))
    }

object WecomForwarder : MessageForwarder {
    override suspend fun send(config: TargetConfig, payload: ForwardPayload) {
        require(config is WecomConfig)
        val content = truncateUtf8(payload.formatted(), 2000)
        val json = JSONObject()
            .put("msgtype", "text")
            .put("text", JSONObject().put("content", content))
            .toString()
        val response = postJson(config.webhookUrl, json)
        val o = parseResponseObject(response, I18n.t("企业微信", "WeCom"))
        if (o.optInt("errcode", -1) != 0) {
            throw ForwardException(I18n.t("企业微信返回: ${o.optString("errmsg", response)}",
                "WeCom returned: ${o.optString("errmsg", response)}"))
        }
    }
}

/** 企业微信应用消息：先获取 access_token（内存缓存），再调用 message/send */
object WecomAppForwarder : MessageForwarder {
    private const val API = "https://qyapi.weixin.qq.com/cgi-bin"
    private var cachedCorpId = ""
    private var cachedSecret = ""
    private var cachedToken = ""
    private var cachedExpiresAt = 0L

    private suspend fun accessToken(corpId: String, secret: String): String {
        val now = System.currentTimeMillis()
        synchronized(this) {
            if (corpId == cachedCorpId && secret == cachedSecret && now < cachedExpiresAt && cachedToken.isNotBlank()) {
                return cachedToken
            }
        }
        val url = "$API/gettoken?corpid=${encode(corpId)}&corpsecret=${encode(secret)}"
        val o = parseResponseObject(getText(url), I18n.t("企业微信应用", "WeCom app"))
        val token = o.optString("access_token")
        if (o.optInt("errcode", -1) != 0 || token.isBlank()) {
            throw ForwardException(I18n.t("企业微信获取 token 失败: ${o.optString("errmsg", "未知错误")}",
                "WeCom token request failed: ${o.optString("errmsg", "unknown error")}"))
        }
        synchronized(this) {
            cachedCorpId = corpId
            cachedSecret = secret
            cachedToken = token
            cachedExpiresAt = now + (o.optLong("expires_in", 7200) - 120).coerceAtLeast(60) * 1000L
        }
        return token
    }

    override suspend fun send(config: TargetConfig, payload: ForwardPayload) {
        require(config is WecomAppConfig)
        val corpId = config.corpId.trim()
        val secret = config.secret.trim()
        val agentId = config.agentId.trim()
        require(corpId.isNotEmpty() && secret.isNotEmpty() && agentId.isNotEmpty()) {
            I18n.t("企业微信应用消息需要 CorpID、Secret 与 AgentID", "WeCom app requires CorpID, Secret and AgentID")
        }
        val token = accessToken(corpId, secret)
        val json = JSONObject()
            .put("touser", config.toUser.ifBlank { "@all" }.trim())
            .put("msgtype", "text")
            .put("agentid", agentId)
            .put("text", JSONObject().put("content", truncateUtf8(payload.formatted(), 2000)))
            .put("safe", 0)
            .toString()
        val response = postJson("$API/message/send?access_token=${encode(token)}", json)
        val o = parseResponseObject(response, I18n.t("企业微信应用", "WeCom app"))
        if (o.optInt("errcode", -1) != 0) {
            // token 过期时清缓存，下次重新获取
            if (o.optInt("errcode") == 40014 || o.optInt("errcode") == 42001) {
                synchronized(this) { cachedToken = "" }
            }
            throw ForwardException(I18n.t("企业微信应用返回: ${o.optString("errmsg", response)}",
                "WeCom app returned: ${o.optString("errmsg", response)}"))
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}

object DingtalkForwarder : MessageForwarder {
    override suspend fun send(config: TargetConfig, payload: ForwardPayload) {
        require(config is DingtalkConfig)
        val url = if (config.secret.isBlank()) {
            config.webhookUrl
        } else {
            val timestamp = System.currentTimeMillis().toString()
            val stringToSign = "$timestamp\n${config.secret}"
            val sign = URLEncoder.encode(
                hmacBase64(
                    config.secret.toByteArray(StandardCharsets.UTF_8),
                    stringToSign.toByteArray(StandardCharsets.UTF_8)
                ),
                "UTF-8"
            )
            val sep = if (config.webhookUrl.contains("?")) "&" else "?"
            "${config.webhookUrl}${sep}timestamp=$timestamp&sign=$sign"
        }
        val json = JSONObject()
            .put("msgtype", "text")
            .put("text", JSONObject().put("content", truncateUtf8(payload.formatted(), 15000)))
            .toString()
        val response = postJson(url, json)
        val o = parseResponseObject(response, I18n.t("钉钉", "DingTalk"))
        if (o.optInt("errcode", -1) != 0) {
            throw ForwardException(I18n.t("钉钉返回: ${o.optString("errmsg", response)}",
                "DingTalk returned: ${o.optString("errmsg", response)}"))
        }
    }
}

object FeishuForwarder : MessageForwarder {
    override suspend fun send(config: TargetConfig, payload: ForwardPayload) {
        require(config is FeishuConfig)
        val headers = if (config.secret.isBlank()) {
            emptyMap()
        } else {
            val timestamp = System.currentTimeMillis().toString()
            val stringToSign = "$timestamp\n${config.secret}"
            val sign = hmacBase64(
                config.secret.toByteArray(StandardCharsets.UTF_8),
                stringToSign.toByteArray(StandardCharsets.UTF_8)
            )
            mapOf(
                "X-Lark-Request-Timestamp" to timestamp,
                "X-Lark-Signature" to sign
            )
        }
        val json = JSONObject()
            .put("msg_type", "text")
            .put("content", JSONObject().put("text", truncateUtf8(payload.formatted(), 15000)))
            .toString()
        val response = postJson(config.webhookUrl, json, headers)
        val o = parseResponseObject(response, I18n.t("飞书", "Feishu"))
        if (o.optInt("code", -1) != 0 && o.optString("status") != "success") {
            throw ForwardException(I18n.t("飞书返回: ${o.optString("msg", response)}",
                "Feishu returned: ${o.optString("msg", response)}"))
        }
    }
}

object GenericWebhookForwarder : MessageForwarder {
    override suspend fun send(config: TargetConfig, payload: ForwardPayload) {
        require(config is GenericConfig)
        val headers = config.headers.lines().mapNotNull { line ->
            val idx = line.indexOf(':')
            if (idx > 0) line.substring(0, idx).trim() to line.substring(idx + 1).trim() else null
        }.toMap()
        if (config.method.equals("GET", ignoreCase = true)) {
            val query = if (config.payloadTemplate.isNotBlank()) {
                GET_VARS.replace(config.payloadTemplate) { vars ->
                    when (vars.value) {
                        "{content}" -> encode(payload.formatted())
                        "{sender}" -> encode(payload.sender)
                        "{body}" -> encode(payload.body)
                        "{timestamp}" -> encode(payload.timestamp.toString())
                        "{device}" -> encode(payload.deviceLabel)
                        "{sim}" -> encode(payload.simLabel)
                        "{code}" -> encode(payload.code)
                        else -> vars.value
                    }
                }
            } else {
                listOf(
                    "content" to payload.formatted(),
                    "sender" to payload.sender,
                    "body" to payload.body,
                    "timestamp" to payload.timestamp.toString(),
                    "device" to payload.deviceLabel,
                    "sim" to payload.simLabel,
                    "code" to payload.code
                ).joinToString("&") { (k, v) -> "$k=${encode(v)}" }
            }
            val sep = if (config.webhookUrl.contains("?")) "&" else "?"
            getText("${config.webhookUrl}$sep$query", headers)
            return
        }
        val json = if (config.payloadTemplate.isNotBlank()) {
            val vars = mapOf(
                "{content}" to jsonEscape(payload.formatted()),
                "{sender}" to jsonEscape(payload.sender),
                "{body}" to jsonEscape(payload.body),
                "{timestamp}" to payload.timestamp.toString(),
                "{device}" to jsonEscape(payload.deviceLabel),
                "{sim}" to jsonEscape(payload.simLabel),
                "{code}" to jsonEscape(payload.code)
            )
            PAYLOAD_VARS.replace(config.payloadTemplate) { vars[it.value] ?: it.value }
        } else {
            JSONObject()
                .put("content", payload.formatted())
                .put("sender", payload.sender)
                .put("body", payload.body)
                .put("timestamp", payload.timestamp)
                .put("device", payload.deviceLabel)
                .put("sim", payload.simLabel)
                .put("code", payload.code)
                .toString()
        }
        postJson(config.webhookUrl, json, headers)
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
    private val GET_VARS = Regex("\\{(content|sender|body|timestamp|device|sim|code)\\}")

    private val PAYLOAD_VARS = Regex("\\{(content|sender|body|timestamp|device|sim|code)\\}")
}

object NtfyForwarder : MessageForwarder {
    override suspend fun send(config: TargetConfig, payload: ForwardPayload) {
        require(config is NtfyConfig)
        val base = config.serverUrl.trim().trimEnd('/')
        val topic = config.topic.trim().trim('/')
        require(topic.isNotEmpty()) { I18n.t("ntfy topic 不能为空", "ntfy topic cannot be empty") }
        val headers = mutableMapOf(
            "Title" to I18n.t("短信转发 · ${payload.deviceLabel}", "SMS Relay · ${payload.deviceLabel}"),
            "Tags" to "message"
        )
        if (config.token.isNotBlank()) headers["Authorization"] = "Bearer ${config.token.trim()}"
        postText("$base/$topic", truncateUtf8(payload.formatted(), 4000), headers)
    }
}

object TelegramForwarder : MessageForwarder {
    override suspend fun send(config: TargetConfig, payload: ForwardPayload) {
        require(config is TelegramConfig)
        val url = "https://api.telegram.org/bot${config.botToken.trim()}/sendMessage"
        val json = JSONObject()
            .put("chat_id", config.chatId.trim())
            .put("text", truncateUtf8(payload.formatted(), 4000))
            .toString()
        val response = postJson(url, json)
        val o = parseResponseObject(response, "Telegram")
        if (!o.optBoolean("ok", false)) {
            throw ForwardException(I18n.t("Telegram 返回: ${o.optString("description", response)}",
                "Telegram returned: ${o.optString("description", response)}"))
        }
    }
}

object ServerchanForwarder : MessageForwarder {
    override suspend fun send(config: TargetConfig, payload: ForwardPayload) {
        require(config is ServerchanConfig)
        val url = "https://sctapi.ftqq.com/${config.sendKey.trim()}.send"
        val title = I18n.t("短信转发 · ${payload.deviceLabel} · ${payload.sender}",
            "SMS Relay · ${payload.deviceLabel} · ${payload.sender}")
        val response = postForm(url, mapOf("title" to title, "desp" to payload.formatted()))
        val o = parseResponseObject(response, I18n.t("Server 酱", "ServerChan"))
        if (o.optInt("code", -1) != 0) {
            throw ForwardException(I18n.t("Server 酱返回: ${o.optString("message", response)}",
                "ServerChan returned: ${o.optString("message", response)}"))
        }
    }
}

object PushplusForwarder : MessageForwarder {
    override suspend fun send(config: TargetConfig, payload: ForwardPayload) {
        require(config is PushplusConfig)
        val json = JSONObject()
            .put("token", config.token.trim())
            .put("title", I18n.t("短信转发 · ${payload.deviceLabel}", "SMS Relay · ${payload.deviceLabel}"))
            .put("content", payload.formatted())
            .apply { if (config.topic.isNotBlank()) put("topic", config.topic.trim()) }
            .toString()
        val response = postJson("https://www.pushplus.plus/send", json)
        val o = parseResponseObject(response, "PushPlus")
        if (o.optInt("code", -1) != 200) {
            throw ForwardException(I18n.t("PushPlus 返回: ${o.optString("msg", response)}",
                "PushPlus returned: ${o.optString("msg", response)}"))
        }
    }
}

object BarkForwarder : MessageForwarder {
    override suspend fun send(config: TargetConfig, payload: ForwardPayload) {
        require(config is BarkConfig)
        val base = config.serverUrl.trim().trimEnd('/')
        val key = config.deviceKey.trim().trim('/')
        require(key.isNotEmpty()) { I18n.t("Bark Device Key 不能为空", "Bark device key cannot be empty") }
        val json = JSONObject()
            .put("title", config.title.ifBlank {
                I18n.t("短信转发 · ${payload.deviceLabel}", "SMS Relay · ${payload.deviceLabel}")
            })
            .put("body", truncateUtf8(payload.formatted(), 4000))
            .put("group", config.group.ifBlank { "SmsRelay" })
            .apply {
                if (config.sound.isNotBlank()) put("sound", config.sound.trim())
                if (config.icon.isNotBlank()) put("icon", config.icon.trim())
                if (config.isArchive) put("isArchive", 1)
            }
            .toString()
        val response = postJson("$base/$key", json)
        val o = parseResponseObject(response, "Bark")
        if (o.optInt("code", -1) != 200) {
            throw ForwardException(I18n.t("Bark 返回: ${o.optString("message", response)}",
                "Bark returned: ${o.optString("message", response)}"))
        }
    }
}

/** PushDeer 开源推送：GET /message/push?pushkey=...&text=... */
object PushDeerForwarder : MessageForwarder {
    override suspend fun send(config: TargetConfig, payload: ForwardPayload) {
        require(config is PushDeerConfig)
        val base = config.serverUrl.trim().trimEnd('/')
        val key = config.pushKey.trim()
        require(key.isNotEmpty()) { I18n.t("PushDeer PushKey 不能为空", "PushDeer push key cannot be empty") }
        val url = "$base/message/push?pushkey=${URLEncoder.encode(key, "UTF-8")}" +
            "&text=${URLEncoder.encode(truncateUtf8(payload.formatted(), 4000), "UTF-8")}&type=text"
        val response = getText(url)
        val o = parseResponseObject(response, "PushDeer")
        if (o.optInt("code", -1) != 0) {
            throw ForwardException(I18n.t("PushDeer 返回: ${o.optString("error", response)}",
                "PushDeer returned: ${o.optString("error", response)}"))
        }
    }
}
