package com.github.xarsenn.smsrelay.ui

import android.content.Context
import com.github.xarsenn.smsrelay.data.Preferences
import java.util.Locale

/** 轻量双语支持：SYSTEM 跟随系统语言，ZH / EN 强制指定。 */
object I18n {
    @Volatile
    private var language: String = "SYSTEM"

    fun apply(context: Context) {
        language = Preferences(context).language
        val locale = when (language) {
            "EN" -> Locale.ENGLISH
            "ZH" -> Locale.CHINESE
            else -> Locale.getDefault()
        }
        Locale.setDefault(locale)
    }

    fun setLanguage(context: Context, value: String) {
        Preferences(context).language = value
        apply(context)
    }

    fun isEnglish(): Boolean = when (language) {
        "EN" -> true
        "ZH" -> false
        else -> !Locale.getDefault().language.startsWith("zh", ignoreCase = true)
    }

    fun t(zh: String, en: String): String = if (isEnglish()) en else zh

    /** 数据层只存中文标签映射，英文映射由 UI 层按当前语言选择。 */
    fun label(zh: Map<String, String>, en: Map<String, String>, key: String): String =
        (if (isEnglish()) en[key] else zh[key]) ?: zh[key] ?: key
}

internal fun tr(zh: String, en: String): String = I18n.t(zh, en)
