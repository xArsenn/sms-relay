package com.example.smsrelay.forwarder

import android.util.Base64
import com.example.smsrelay.data.FeishuConfig
import com.example.smsrelay.data.GenericConfig
import com.example.smsrelay.data.TargetConfig
import com.example.smsrelay.data.WecomConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    val deviceLabel: String
) {
    fun formatted(): String = buildString {
        appendLine("【短信转发 · $deviceLabel】")
        appendLine("发件人：$sender")
        appendLine("时间：${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date(timestamp))}")
        appendLine("内容：")
        append(body)
    }
}

class ForwardException(message: String) : IOException(message)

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
                throw ForwardException("HTTP ${response.code}: ${text.take(200)}")
            }
            text
        }
    }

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

object WecomForwarder : MessageForwarder {
    override suspend fun send(config: TargetConfig, payload: ForwardPayload) {
        require(config is WecomConfig)
        val content = truncateUtf8(payload.formatted(), 2000)
        val json = JSONObject()
            .put("msgtype", "text")
            .put("text", JSONObject().put("content", content))
            .toString()
        val response = postJson(config.webhookUrl, json)
        val o = JSONObject(response)
        if (o.optInt("errcode", -1) != 0) {
            throw ForwardException("企业微信返回: ${o.optString("errmsg", response)}")
        }
    }
}

object DingtalkForwarder : MessageForwarder {
    override suspend fun send(config: TargetConfig, payload: ForwardPayload) {
        require(config is com.example.smsrelay.data.DingtalkConfig)
        val url = if (config.secret.isBlank()) {
            config.webhookUrl
        } else {
            val timestamp = System.currentTimeMillis().toString()
            val stringToSign = "$timestamp\n${config.secret}"
            val sign = URLEncoder.encode(
                hmacBase64(stringToSign.toByteArray(StandardCharsets.UTF_8), ByteArray(0)),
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
        val o = JSONObject(response)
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
            val sign = hmacBase64(ByteArray(0), stringToSign.toByteArray(StandardCharsets.UTF_8))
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
        val o = JSONObject(response)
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
        val json = JSONObject()
            .put("content", payload.formatted())
            .put("sender", payload.sender)
            .put("body", payload.body)
            .put("timestamp", payload.timestamp)
            .put("device", payload.deviceLabel)
            .toString()
        postJson(config.webhookUrl, json, headers)
    }
}
