package com.example.smsrelay.data

import android.content.Context
import android.os.Build

class Preferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("sms_relay_prefs", Context.MODE_PRIVATE)

    var masterEnabled: Boolean
        get() = prefs.getBoolean("master_enabled", true)
        set(value) = prefs.edit().putBoolean("master_enabled", value).apply()

    var includeBody: Boolean
        get() = prefs.getBoolean("include_body", true)
        set(value) = prefs.edit().putBoolean("include_body", value).apply()

    var deviceLabel: String
        get() = prefs.getString("device_label", Build.MODEL) ?: Build.MODEL
        set(value) = prefs.edit().putString("device_label", value).apply()

    var wifiOnly: Boolean
        get() = prefs.getBoolean("wifi_only", false)
        set(value) = prefs.edit().putBoolean("wifi_only", value).apply()

    /** 简单去重：同一发件人+正文在短时间内只转发一次，避免部分机型重复投递 */
    fun shouldForward(sender: String, body: String, now: Long): Boolean {
        val key = "$sender|$body"
        val last = prefs.getString("last_key", "") ?: ""
        val ts = prefs.getLong("last_ts", 0L)
        if (key == last && now - ts < 10_000L) return false
        prefs.edit().putString("last_key", key).putLong("last_ts", now).apply()
        return true
    }
}
