package com.github.xarsenn.smsrelay.forwarder

import com.github.xarsenn.smsrelay.data.SafeRegex

/** 将短信中的验证码数字打码，避免验证码被转发到群聊造成账号风险。 */
object VerificationCodeMasker {
    private val CODE_AFTER_KEYWORD = Regex(
        "(?i)(验证码|校验码|动态码|动态密码|确认码|一次性密码|短信码|口令|" +
            "verification\\s*code|security\\s*code|one-time\\s*(?:code|password)|\\botp\\b)" +
            "[^0-9A-Za-z]{0,12}([0-9]{4,8})"
    )
    private val CODE_BEFORE_KEYWORD = Regex(
        "(?i)\\b([0-9]{6})\\b[^0-9\\n]{0,8}(?:为|是|即|系)?[^0-9\\n]{0,4}(验证码|动态码|口令)"
    )

    fun mask(text: String): String {
        var result = CODE_AFTER_KEYWORD.replace(text) { m ->
            m.value.replace(m.groupValues[2], "*".repeat(m.groupValues[2].length))
        }
        result = CODE_BEFORE_KEYWORD.replace(result) { m ->
            m.value.replace(m.groupValues[1], "*".repeat(m.groupValues[1].length))
        }
        return result
    }

    fun containsCode(text: String): Boolean = mask(text) != text

    /** 应用用户自定义脱敏规则，每行格式「正则=>替换文本」，非法正则自动跳过 */
    fun maskCustom(text: String, rules: String): String {
        if (rules.isBlank()) return text
        var result = text
        rules.lines().forEach { line ->
            val idx = line.indexOf("=>")
            if (idx <= 0) return@forEach
            val pattern = line.substring(0, idx).trim()
            val replacement = line.substring(idx + 2).trim()
            if (pattern.isEmpty() || pattern.length > SafeRegex.MAX_PATTERN_LENGTH) return@forEach
            // 字面量替换 + 长度/耗时限制，避免 $ 组引用异常与灾难性回溯拖死后台派发
            result = SafeRegex.literalReplace(pattern, result, replacement)
        }
        return result
    }

    /** 内置验证码打码 + 自定义脱敏 */
    fun apply(text: String, maskCode: Boolean, customRules: String): String {
        val afterCode = if (maskCode) mask(text) else text
        return maskCustom(afterCode, customRules)
    }
}
