package com.example.smsrelay.forwarder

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
}
