package com.github.xarsenn.smsrelay.data

/**
 * 从短信正文提取验证码，供 {code} 模板变量使用。
 * 纯 JVM 逻辑，不做网络/数据库操作；识别不了时返回空串，绝不猜测。
 */
object VerificationCodeExtractor {
    private val LABELED = Regex(
        "(?i)(验证码|校验码|动态码|动态密码|确认码|一次性密码|短信码|口令|code|otp|passcode)" +
            "[^0-9]{0,12}([0-9]{4,8})"
    )
    private val REVERSED = Regex(
        "(?i)([0-9]{4,8})[^0-9]{0,8}(?:为|是|即|系)?[^0-9]{0,6}" +
            "(验证码|校验码|动态码|动态密码|确认码|短信码|口令|code|otp|passcode)"
    )
    private val STANDALONE = Regex("(?<![0-9])([0-9]{4,8})(?![0-9])")

    private const val MAX_INPUT = 4_000

    fun extract(body: String): String {
        if (body.isBlank()) return ""
        val text = body.take(MAX_INPUT)
        LABELED.find(text)?.let { return it.groupValues[2] }
        REVERSED.find(text)?.let { return it.groupValues[1] }
        // 无关键词时，只有唯一一个 4~8 位数字串才当作验证码，避免误取订单号/金额/时间
        val candidates = STANDALONE.findAll(text).map { it.groupValues[1] }.distinct().toList()
        return if (candidates.size == 1) candidates.first() else ""
    }
}
