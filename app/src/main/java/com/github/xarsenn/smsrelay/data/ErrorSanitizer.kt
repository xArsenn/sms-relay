package com.github.xarsenn.smsrelay.data

import org.json.JSONObject

/** 统一清洗写入日志/通知的错误文本：隐藏 URL 凭据、长令牌与可能回显的短信正文。 */
object ErrorSanitizer {
    private val URL_PATTERN = Regex("https?://\\S+")
    private val OPAQUE_TOKEN = Regex("[A-Za-z0-9_-]{24,}")
    private val SAFE_JSON_FIELDS = listOf("errcode", "code", "errmsg", "msg", "message", "error", "status")

    /** 只保留可解读的错误码/短提示，绝不把响应原文搬进日志。 */
    fun sanitize(text: String): String {
        if (text.isBlank()) return "无响应内容"
        val json = runCatching { JSONObject(text.trim()) }.getOrNull()
        if (json != null) {
            val parts = SAFE_JSON_FIELDS.mapNotNull { key ->
                json.optString(key, "").takeIf { it.isNotBlank() && it.length <= 120 }
            }
            return if (parts.isEmpty()) "JSON 响应（内容已隐藏）" else parts.joinToString(" · ").take(120)
        }
        return text.replace(URL_PATTERN, "(链接)")
            .replace(OPAQUE_TOKEN, "(已隐藏)")
            .lineSequence().firstOrNull().orEmpty()
            .trim().take(80)
            .ifBlank { "非结构化响应（内容已隐藏）" }
    }

    /** 网关若回显了短信正文，从错误文本里抹掉整段及开头的辨识片段。 */
    fun scrub(text: String, secret: String): String {
        if (text.isBlank() || secret.isBlank()) return text
        var result = text.replace(secret, "(正文已隐藏)")
        if (secret.length >= 12) {
            result = result.replace(secret.take(20), "(正文已隐藏)")
        }
        return result
    }
}
