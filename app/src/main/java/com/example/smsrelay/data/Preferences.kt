package com.example.smsrelay.data

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Calendar
import java.util.Locale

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

    var notifyOnFailure: Boolean
        get() = prefs.getBoolean("notify_on_failure", true)
        set(value) = prefs.edit().putBoolean("notify_on_failure", value).apply()

    var quietEnabled: Boolean
        get() = prefs.getBoolean("quiet_enabled", false)
        set(value) = prefs.edit().putBoolean("quiet_enabled", value).apply()

    var quietStart: String
        get() = prefs.getString("quiet_start", "23:00") ?: "23:00"
        set(value) = prefs.edit().putString("quiet_start", value).apply()

    var quietEnd: String
        get() = prefs.getString("quiet_end", "07:00") ?: "07:00"
        set(value) = prefs.edit().putString("quiet_end", value).apply()

    /** 每小时最多转发条数，0 表示不限 */
    var hourlyLimit: Int
        get() = prefs.getInt("hourly_limit", 0)
        set(value) = prefs.edit().putInt("hourly_limit", value).apply()

    var dedupSeconds: Int
        get() = prefs.getInt("dedup_seconds", 10)
        set(value) = prefs.edit().putInt("dedup_seconds", value).apply()

    var dedupHistory: Int
        get() = prefs.getInt("dedup_history", 20)
        set(value) = prefs.edit().putInt("dedup_history", value).apply()

    var messageTemplate: String
        get() = prefs.getString("message_template", DEFAULT_TEMPLATE) ?: DEFAULT_TEMPLATE
        set(value) = prefs.edit().putString("message_template", value).apply()

    var whitelistEnabled: Boolean
        get() = prefs.getBoolean("whitelist_enabled", false)
        set(value) = prefs.edit().putBoolean("whitelist_enabled", value).apply()

    /** 每行或逗号分隔一个发件人关键字，命中任意一个才转发 */
    var whitelistText: String
        get() = prefs.getString("whitelist_text", "") ?: ""
        set(value) = prefs.edit().putString("whitelist_text", value).apply()

    fun whitelistEntries(): List<String> = whitelistText
        .split("\n", ",", "，", ";", "；")
        .map { it.trim() }.filter { it.isNotEmpty() }

    fun isSenderAllowed(sender: String): Boolean {
        if (!whitelistEnabled) return true
        val entries = whitelistEntries()
        if (entries.isEmpty()) return true
        return entries.any { sender.contains(it, ignoreCase = true) }
    }

    fun isQuietNow(now: Long = System.currentTimeMillis()): Boolean {
        if (!quietEnabled) return false
        val cal = Calendar.getInstance(Locale.CHINA).apply { timeInMillis = now }
        val current = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val start = parseTime(quietStart) ?: return false
        val end = parseTime(quietEnd) ?: return false
        return if (start <= end) current in start until end else current >= start || current < end
    }

    /** 滑动时间窗口去重，解决「只记最后一条」在两条短信交替到达时失效的问题 */
    fun shouldForward(sender: String, body: String, now: Long): Boolean {
        val windowMs = dedupSeconds.coerceAtLeast(1) * 1000L
        val maxItems = dedupHistory.coerceAtLeast(1)
        val key = hash("$sender|$body")
        val entries = readKeyTimePairs("dedup_recent_json")
            .filter { now - it.second < windowMs }
            .toMutableList()
        if (entries.any { it.first == key }) return false
        entries.add(key to now)
        while (entries.size > maxItems) entries.removeAt(0)
        writeKeyTimePairs("dedup_recent_json", entries)
        return true
    }

    /** 每小时转发条数上限，返回 false 表示应暂停转发 */
    fun checkHourlyLimit(now: Long = System.currentTimeMillis()): Boolean {
        val limit = hourlyLimit
        if (limit <= 0) return true
        val recent = readKeyTimePairs("rate_ts_json")
            .map { it.second }
            .filter { now - it < 3_600_000L }
            .toMutableList()
        if (recent.size >= limit) return false
        recent.add(now)
        writeKeyTimePairs("rate_ts_json", recent.map { "" to it })
        return true
    }

    /** 根据广播中的 subscriptionId 映射为「卡 1 / 卡 2」，无需 READ_PHONE_STATE 权限 */
    fun simLabelFor(subId: Int): String {
        if (subId < 0) return ""
        val arr = runCatching { JSONArray(prefs.getString("known_subs_json", "[]") ?: "[]") }
            .getOrDefault(JSONArray())
        val known = (0 until arr.length()).map { arr.optInt(it) }.toMutableList()
        if (!known.contains(subId)) {
            known.add(subId)
            prefs.edit().putString("known_subs_json", JSONArray(known).toString()).apply()
        }
        known.sort()
        return "卡 ${known.indexOf(subId) + 1}"
    }

    fun exportPrefs(): JSONObject = JSONObject().apply {
        put("includeBody", includeBody)
        put("deviceLabel", deviceLabel)
        put("wifiOnly", wifiOnly)
        put("notifyOnFailure", notifyOnFailure)
        put("quietEnabled", quietEnabled)
        put("quietStart", quietStart)
        put("quietEnd", quietEnd)
        put("hourlyLimit", hourlyLimit)
        put("dedupSeconds", dedupSeconds)
        put("dedupHistory", dedupHistory)
        put("messageTemplate", messageTemplate)
        put("whitelistEnabled", whitelistEnabled)
        put("whitelistText", whitelistText)
    }

    fun importPrefs(o: JSONObject) {
        if (o.has("includeBody")) includeBody = o.optBoolean("includeBody", true)
        if (o.has("deviceLabel")) deviceLabel = o.optString("deviceLabel", deviceLabel)
        if (o.has("wifiOnly")) wifiOnly = o.optBoolean("wifiOnly", false)
        if (o.has("notifyOnFailure")) notifyOnFailure = o.optBoolean("notifyOnFailure", true)
        if (o.has("quietEnabled")) quietEnabled = o.optBoolean("quietEnabled", false)
        if (o.has("quietStart")) quietStart = o.optString("quietStart", "23:00")
        if (o.has("quietEnd")) quietEnd = o.optString("quietEnd", "07:00")
        if (o.has("hourlyLimit")) hourlyLimit = o.optInt("hourlyLimit", 0)
        if (o.has("dedupSeconds")) dedupSeconds = o.optInt("dedupSeconds", 10)
        if (o.has("dedupHistory")) dedupHistory = o.optInt("dedupHistory", 20)
        if (o.has("messageTemplate")) messageTemplate = o.optString("messageTemplate", DEFAULT_TEMPLATE)
        if (o.has("whitelistEnabled")) whitelistEnabled = o.optBoolean("whitelistEnabled", false)
        if (o.has("whitelistText")) whitelistText = o.optString("whitelistText", "")
    }

    private fun readKeyTimePairs(key: String): List<Pair<String, Long>> = runCatching {
        val arr = JSONArray(prefs.getString(key, "[]") ?: "[]")
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            o.optString("k") to o.optLong("t")
        }
    }.getOrDefault(emptyList())

    private fun writeKeyTimePairs(key: String, items: List<Pair<String, Long>>) {
        val arr = JSONArray()
        items.forEach { (k, t) -> arr.put(JSONObject().put("k", k).put("t", t)) }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    private fun hash(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun parseTime(value: String): Int? {
        val parts = value.split(":")
        if (parts.size != 2) return null
        val h = parts[0].trim().toIntOrNull() ?: return null
        val m = parts[1].trim().toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    companion object {
        const val DEFAULT_TEMPLATE =
            "【短信转发 · {device}】\n发件人：{sender}\n时间：{time}\n内容：\n{body}"
    }
}
