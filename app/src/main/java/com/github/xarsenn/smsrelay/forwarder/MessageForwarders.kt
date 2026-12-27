package com.github.xarsenn.smsrelay.forwarder

import android.util.Base64
import com.github.xarsenn.smsrelay.data.BarkConfig
import com.github.xarsenn.smsrelay.data.DingtalkConfig
import com.github.xarsenn.smsrelay.data.FeishuConfig
import com.github.xarsenn.smsrelay.data.GenericConfig
import com.github.xarsenn.smsrelay.data.NtfyConfig
import com.github.xarsenn.smsrelay.data.Preferences
import com.github.xarsenn.smsrelay.data.PushplusConfig
import com.github.xarsenn.smsrelay.data.ServerchanConfig
import com.github.xarsenn.smsrelay.data.TargetConfig
import com.github.xarsenn.smsrelay.data.TelegramConfig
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

data class ForwardPayload(
    val sender: String,
    val body: String,
    val timestamp: Long,
    val deviceLabel: String,
    val simLabel: String = "",
    val template: String = ""
) {
    val timeText: String
        get() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date(timestamp))

    /** 按模板一次性替换变量，避免正文里包含占位符时被二次替换 */
    fun formatted(): String {
        val tpl = template.ifBlank { Preferences.DEFAULT_TEMPLATE }
        val vars = mapOf(
            "{sender}" to sender,
            "{body}" to body,
            "{time}" to timeText,
            "{device}" to deviceLabel,
            "{sim}" to simLabel
        )
        return VARIABLES.replace(tpl) { vars[it.value] ?: it.value }
    }

    companion object {
        private val VARIABLES = Regex("\\{(sender|body|time|device|sim)\\}")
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
                throw ForwardException("HTTP ${response.code}: ${text.take(200)}", isRetryableStatus(response.code))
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
                throw ForwardException("HTTP ${response.code}: ${result.take(200)}", isRetryableStatus(response.code))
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
                throw ForwardException("HTTP ${response.code}: ${text.take(200)}", isRetryableStatus(response.code))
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
        throw ForwardException("$platform 返回非 JSON 响应: ${text.take(160).ifBlank { "(空响应)" }}")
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
        val o = parseResponseObject(response, "企业微信")
        if (o.optInt("errcode", -1) != 0) {
            throw ForwardException("企业微信返回: ${o.optString("errmsg", response)}")
        }
    }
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
        val o = parseResponseObject(response, "钉钉")
        if (o.optInt("errcode", -1) != 0) {
            throw ForwardException("钉钉返回: ${o.optString("errmsg", response)}")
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
        val o = parseResponseObject(response, "飞书")
        if (o.optInt("code", -1) != 0 && o.optString("status") != "success") {
            throw ForwardException("飞书返回: ${o.optString("msg", response)}")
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
        val json = if (config.payloadTemplate.isNotBlank()) {
            val vars = mapOf(
                "{content}" to jsonEscape(payload.formatted()),
                "{sender}" to jsonEscape(payload.sender),
                "{body}" to jsonEscape(payload.body),
                "{timestamp}" to payload.timestamp.toString(),
                "{device}" to jsonEscape(payload.deviceLabel),
                "{sim}" to jsonEscape(payload.simLabel)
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
                .toString()
        }
        postJson(config.webhookUrl, json, headers)
    }

    private val PAYLOAD_VARS = Regex("\\{(content|sender|body|timestamp|device|sim)\\}")
}

object NtfyForwarder : MessageForwarder {
    override suspend fun send(config: TargetConfig, payload: ForwardPayload) {
        require(config is NtfyConfig)
        val base = config.serverUrl.trim().trimEnd('/')
        val topic = config.topic.trim().trim('/')
        require(topic.isNotEmpty()) { "ntfy topic 不能为空" }
        val headers = mutableMapOf(
            "Title" to "短信转发 · ${payload.deviceLabel}",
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
            throw ForwardException("Telegram 返回: ${o.optString("description", response)}")
        }
    }
}

object ServerchanForwarder : MessageForwarder {
    override suspend fun send(config: TargetConfig, payload: ForwardPayload) {
        require(config is ServerchanConfig)
        val url = "https://sctapi.ftqq.com/${config.sendKey.trim()}.send"
        val title = "短信转发 · ${payload.deviceLabel} · ${payload.sender}"
        val response = postForm(url, mapOf("title" to title, "desp" to payload.formatted()))
        val o = parseResponseObject(response, "Server 酱")
        if (o.optInt("code", -1) != 0) {
            throw ForwardException("Server 酱返回: ${o.optString("message", response)}")
        }
    }
}

object PushplusForwarder : MessageForwarder {
    override suspend fun send(config: TargetConfig, payload: ForwardPayload) {
        require(config is PushplusConfig)
        val json = JSONObject()
            .put("token", config.token.trim())
            .put("title", "短信转发 · ${payload.deviceLabel}")
            .put("content", payload.formatted())
            .apply { if (config.topic.isNotBlank()) put("topic", config.topic.trim()) }
            .toString()
        val response = postJson("https://www.pushplus.plus/send", json)
        val o = parseResponseObject(response, "PushPlus")
        if (o.optInt("code", -1) != 200) {
            throw ForwardException("PushPlus 返回: ${o.optString("msg", response)}")
        }
    }
}

object BarkForwarder : MessageForwarder {
    override suspend fun send(config: TargetConfig, payload: ForwardPayload) {
        require(config is BarkConfig)
        val base = config.serverUrl.trim().trimEnd('/')
        val key = config.deviceKey.trim().trim('/')
        require(key.isNotEmpty()) { "Bark Device Key 不能为空" }
        val json = JSONObject()
            .put("title", config.title.ifBlank { "短信转发 · ${payload.deviceLabel}" })
            .put("body", truncateUtf8(payload.formatted(), 4000))
            .put("group", "SmsRelay")
            .toString()
        val response = postJson("$base/$key", json)
        val o = parseResponseObject(response, "Bark")
        if (o.optInt("code", -1) != 200) {
            throw ForwardException("Bark 返回: ${o.optString("message", response)}")
        }
    }
}
