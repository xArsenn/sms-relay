package com.github.xarsenn.smsrelay.data

import java.util.concurrent.TimeUnit

/**
 * 用户自定义正则的统一安全边界：限制模式长度、输入长度，并在匹配过程中按时间预算中断。
 * JVM 的 java.util.regex 通过 CharSequence.charAt() 逐个读取输入，因此在输入上包一层
 * 「到期即抛异常」的 CharSequence 就能可靠终止灾难性回溯，且不需要额外线程。
 */
object SafeRegex {
    const val MAX_PATTERN_LENGTH = 300
    private const val MAX_INPUT_LENGTH = 8_000
    private const val TIMEOUT_MS = 300L

    private class RegexTimeout : RuntimeException()

    private class GuardedCharSequence(
        private val text: String,
        private val deadlineNanos: Long
    ) : CharSequence {
        override val length: Int get() = text.length
        override fun get(index: Int): Char {
            if (System.nanoTime() - deadlineNanos >= 0) throw RegexTimeout()
            return text[index]
        }
        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
            GuardedCharSequence(text.substring(startIndex, endIndex), deadlineNanos)
        override fun toString(): String = text
    }

    private fun guarded(value: String): CharSequence {
        val text = if (value.length > MAX_INPUT_LENGTH) value.take(MAX_INPUT_LENGTH) else value
        return GuardedCharSequence(text, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT_MS))
    }

    fun containsMatchIn(pattern: String, value: String): Boolean {
        if (pattern.isBlank() || pattern.length > MAX_PATTERN_LENGTH) return false
        return runCatching { Regex(pattern).containsMatchIn(guarded(value)) }.getOrDefault(false)
    }

    /** replacement 作为字面量返回，不会触发 $1 形式的组引用解析。 */
    fun literalReplace(pattern: String, value: String, replacement: String): String {
        if (pattern.isBlank() || pattern.length > MAX_PATTERN_LENGTH) return value
        return runCatching {
            Regex(pattern).replace(guarded(value)) { replacement }.toString()
        }.getOrDefault(value)
    }
}
