package com.github.xarsenn.smsrelay.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

class Preferences(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("sms_relay_prefs", Context.MODE_PRIVATE)

    init {
        // v2.1.3：把旧版「元数据在前」的默认模板升级为「短信正文在前」。
        // 仅对从未自定义模板（或仍保存着旧默认模板）的用户生效，自定义模板原样保留。
        if (!prefs.getBoolean("template_migrated_v213", false)) {
            val stored = prefs.getString("message_template", null)
            if (stored == null || stored == LEGACY_DEFAULT_TEMPLATE) {
                prefs.edit().putString("message_template", DEFAULT_TEMPLATE).apply()
            }
            prefs.edit().putBoolean("template_migrated_v213", true).apply()
        }
    }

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

    /** 是否允许明文 HTTP 通道（内网/自建服务）；关闭后所有 http:// 目标会被拦截 */
    var allowCleartext: Boolean
        get() = prefs.getBoolean("allow_cleartext", true)
        set(value) = prefs.edit().putBoolean("allow_cleartext", value).apply()

    /** 广播被 ROM 拦截时，用短信内容观察者 + 前台服务兜底采集（需 READ_SMS） */
    var observerFallbackEnabled: Boolean
        get() = prefs.getBoolean("observer_fallback", true)
        set(value) = prefs.edit().putBoolean("observer_fallback", value).apply()

    /** 内容观察者已处理的最大短信 _id；仅作记录，不再作为扫描的唯一闸门 */
    var lastObservedSmsId: Long
        get() = prefs.getLong("last_observed_sms_id", -1L)
        set(value) = prefs.edit().putLong("last_observed_sms_id", value).apply()

    /** 上次权限自检时 MIUI 特殊权限（10018/10008）是否全部允许；null 表示尚未检查过 */
    var miuiOpsAllowed: Boolean?
        get() = prefs.getString("miui_ops_allowed", null)?.toBooleanStrictOrNull()
        set(value) {
            if (value == null) prefs.edit().remove("miui_ops_allowed").apply()
            else prefs.edit().putString("miui_ops_allowed", value.toString()).apply()
        }

    /** 兜底扫描已处理过的短信 _id：持久化去重，避免基线被污染时漏扫或重复转发 */
    fun getProcessedSmsIds(): Set<Long> = readKeyTimePairs("processed_sms_ids_json")
        .mapNotNull { it.first.toLongOrNull() }
        .toSet()

    fun markProcessedSmsIds(ids: Collection<Long>, now: Long = System.currentTimeMillis()) {
        if (ids.isEmpty()) return
        val maxEntries = 200
        val entries = readKeyTimePairs("processed_sms_ids_json").toMutableList()
        val existing = entries.map { it.first }.toMutableSet()
        ids.forEach { id ->
            val key = id.toString()
            if (existing.add(key)) entries.add(key to now)
        }
        while (entries.size > maxEntries) entries.removeAt(0)
        writeKeyTimePairs("processed_sms_ids_json", entries)
    }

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

    /** 同一发件人在该秒数窗口内的多条短信合并为一条转发；0 表示关闭 */
    var mergeWindowSeconds: Int
        get() = prefs.getInt("merge_window_seconds", 0)
        set(value) = prefs.edit().putInt("merge_window_seconds", value.coerceIn(0, 600)).apply()

    /** 临时失败的最大重试次数，0 表示失败即放弃 */
    var maxRetries: Int
        get() = prefs.getInt("max_retries", DEFAULT_MAX_RETRIES)
        set(value) = prefs.edit().putInt("max_retries", value.coerceIn(0, 10)).apply()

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

    /** 验证码自动打码，默认关闭以便完整转发验证码 */
    var maskVerificationCode: Boolean
        get() = prefs.getBoolean("mask_code", false)
        set(value) = prefs.edit().putBoolean("mask_code", value).apply()

    /** 卡槽别名，留空时仅显示「卡 1 / 卡 2」，可在设置页自定义 */
    var simSlot1Name: String
        get() = prefs.getString("sim_slot1_name", "") ?: ""
        set(value) = prefs.edit().putString("sim_slot1_name", value).apply()

    var simSlot2Name: String
        get() = prefs.getString("sim_slot2_name", "") ?: ""
        set(value) = prefs.edit().putString("sim_slot2_name", value).apply()

    /** 每行一条「正则=>替换文本」，用于打码身份证号、银行卡号等敏感信息 */
    var customMaskRules: String
        get() = prefs.getString("custom_mask_rules", "") ?: ""
        set(value) = prefs.edit().putString("custom_mask_rules", value).apply()

    /** 日志保留天数，0 表示不自动清理 */
    var logRetentionDays: Int
        get() = prefs.getInt("log_retention_days", 30)
        set(value) = prefs.edit().putInt("log_retention_days", value).apply()

    /** 关闭后日志只保留摘要，不将短信正文写入数据库 */
    var storeBodyInLogs: Boolean
        get() = prefs.getBoolean("store_body_in_logs", true)
        set(value) = prefs.edit().putBoolean("store_body_in_logs", value).apply()

    var wizardDone: Boolean
        get() = prefs.getBoolean("wizard_done", false)
        set(value) = prefs.edit().putBoolean("wizard_done", value).apply()

    var appLockEnabled: Boolean
        get() = prefs.getBoolean("app_lock_enabled", false)
        set(value) = prefs.edit().putBoolean("app_lock_enabled", value).apply()

    var blacklistEnabled: Boolean
        get() = prefs.getBoolean("blacklist_enabled", false)
        set(value) = prefs.edit().putBoolean("blacklist_enabled", value).apply()

    /** 每行或逗号分隔一个发件人关键字，命中任意关键字直接丢弃 */
    var blacklistText: String
        get() = prefs.getString("blacklist_text", "") ?: ""
        set(value) = prefs.edit().putString("blacklist_text", value).apply()

    var forwardMissedCalls: Boolean
        get() = prefs.getBoolean("forward_missed_calls", false)
        set(value) = prefs.edit().putBoolean("forward_missed_calls", value).apply()

    var lowBatteryEnabled: Boolean
        get() = prefs.getBoolean("low_battery_enabled", false)
        set(value) = prefs.edit().putBoolean("low_battery_enabled", value).apply()

    var lowBatteryThreshold: Int
        get() = prefs.getInt("low_battery_threshold", 20)
        set(value) = prefs.edit().putInt("low_battery_threshold", value.coerceIn(5, 90)).apply()

    var lowBatteryCooldownMinutes: Int
        get() = prefs.getInt("low_battery_cooldown_minutes", 60)
        set(value) = prefs.edit().putInt("low_battery_cooldown_minutes", value.coerceIn(1, 720)).apply()

    var notifyOnBoot: Boolean
        get() = prefs.getBoolean("notify_on_boot", false)
        set(value) = prefs.edit().putBoolean("notify_on_boot", value).apply()

    /** SYSTEM / ZH / EN */
    var language: String
        get() = prefs.getString("language", "SYSTEM") ?: "SYSTEM"
        set(value) = prefs.edit().putString("language", value).apply()

    /** SYSTEM / LIGHT / DARK */
    var themeMode: String
        get() = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"
        set(value) = prefs.edit().putString("theme_mode", value).apply()

    var lastLowBatteryAlertAt: Long
        get() = prefs.getLong("last_low_battery_alert_at", 0L)
        set(value) = prefs.edit().putLong("last_low_battery_alert_at", value).apply()

    var lastBootNotifiedAt: Long
        get() = prefs.getLong("last_boot_notified_at", 0L)
        set(value) = prefs.edit().putLong("last_boot_notified_at", value).apply()

    /** 已处理过的未接来电标识，防止进程重启后重复上报 */
    var seenCallKeys: String
        get() = prefs.getString("seen_call_keys", "[]") ?: "[]"
        set(value) = prefs.edit().putString("seen_call_keys", value).apply()

    fun whitelistEntries(): List<String> = whitelistText
        .split("\n", ",", "，", ";", "；")
        .map { it.trim() }.filter { it.isNotEmpty() }

    fun isSenderBlocked(sender: String): Boolean {
        if (!blacklistEnabled) return false
        return blacklistText.split("\n", ",", "，", ";", "；")
            .map { it.trim() }.filter { it.isNotEmpty() }
            .any { sender.contains(it, ignoreCase = true) }
    }

    fun isSenderAllowed(sender: String): Boolean {
        if (isSenderBlocked(sender)) return false
        if (!whitelistEnabled) return true
        val entries = whitelistEntries()
        if (entries.isEmpty()) return true
        return entries.any { sender.contains(it, ignoreCase = true) }
    }

    fun isQuietNow(now: Long = System.currentTimeMillis()): Boolean =
        QuietHours.isQuiet(now, quietStart, quietEnd, quietEnabled)

    /** 免打扰结束的下一个时刻（毫秒），用于安排定时补发；未开启免打扰时返回 0 */
    fun quietEndMillis(now: Long = System.currentTimeMillis()): Long =
        if (!quietEnabled) 0L else QuietHours.nextEndMillis(now, quietStart, quietEnd)

    /** 只读判断是否重复，不消耗去重窗口或限流配额。按目标通道区分，避免双卡同收时误拦未发过的通道 */
    fun isDuplicate(sender: String, body: String, now: Long, targetId: Long = 0L): Boolean {
        val windowMs = dedupSeconds.coerceAtLeast(1) * 1000L
        val key = dedupKey(sender, body, targetId)
        return readKeyTimePairs("dedup_recent_json")
            .filter { now - it.second < windowMs }
            .any { it.first == key }
    }

    /** 确认可以转发后写入去重窗口 */
    fun recordDedup(sender: String, body: String, now: Long, targetId: Long = 0L) {
        val windowMs = dedupSeconds.coerceAtLeast(1) * 1000L
        val maxItems = dedupHistory.coerceAtLeast(1)
        val key = dedupKey(sender, body, targetId)
        val entries = readKeyTimePairs("dedup_recent_json")
            .filter { now - it.second < windowMs }
            .toMutableList()
        if (entries.any { it.first == key }) return
        entries.add(key to now)
        while (entries.size > maxItems) entries.removeAt(0)
        writeKeyTimePairs("dedup_recent_json", entries)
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

    /**
     * 向系统查询 subId 对应的真实物理槽位。
     * 这是卡槽识别的权威来源：subId 数值大小与物理卡槽没有必然关系，
     * 旧版按 subId 排序猜槽位会把卡 1 / 卡 2 对调，且 MIUI 拦掉广播后无法自我纠正。
     */
    fun systemSlotFor(subId: Int): Int {
        if (subId < 0) return -1
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_PHONE_STATE)
            != PackageManager.PERMISSION_GRANTED
        ) return -1
        val slot = runCatching {
            val sm = appContext.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            sm?.activeSubscriptionInfoList
                ?.firstOrNull { it.subscriptionId == subId }
                ?.simSlotIndex
                ?: -1
        }.getOrDefault(-1)
        return if (slot in 0..1) slot else -1
    }

    private fun readSubSlotMap(): Map<Int, Int> = runCatching {
        val o = JSONObject(prefs.getString("sub_slot_map_json", "{}") ?: "{}")
        val keys = o.keys()
        val result = mutableMapOf<Int, Int>()
        while (keys.hasNext()) {
            val key = keys.next()
            result[key.toIntOrNull() ?: continue] = o.optInt(key, -1)
        }
        result.filterValues { it in 0..1 }
    }.getOrDefault(emptyMap())

    private fun writeSubSlotMap(map: Map<Int, Int>) {
        val o = JSONObject()
        map.forEach { (subId, slot) -> o.put(subId.toString(), slot) }
        prefs.edit().putString("sub_slot_map_json", o.toString()).apply()
    }

    /** 广播带到真实槽位时校准持久化映射，避免换卡 / subId 重注册后错位 */
    fun calibrateSubSlot(subId: Int, slotIndex: Int = -1) {
        val realSlot = if (slotIndex in 0..1) slotIndex else systemSlotFor(subId)
        if (subId < 0 || realSlot !in 0..1) return
        val current = readSubSlotMap()
        val (updated, _) = SimSlotMapper.resolve(current, subId, realSlot)
        if (updated != current) writeSubSlotMap(updated)
    }

    /** 优先用系统真实槽位，其次用广播槽位，最后才用持久化映射生成「卡 1 Annie」/「卡 2 JJ」 */
    fun simLabelFor(subId: Int, slotIndex: Int = -1): String {
        val current = readSubSlotMap()
        val realSlot = if (slotIndex in 0..1) slotIndex else systemSlotFor(subId)
        val (updated, slot) = SimSlotMapper.resolve(current, subId, realSlot)
        if (updated != current) writeSubSlotMap(updated)
        if (slot < 0) return ""
        val name = when (slot) {
            0 -> simSlot1Name
            1 -> simSlot2Name
            else -> ""
        }
        return if (name.isBlank()) "卡 ${slot + 1}" else "卡 ${slot + 1} $name"
    }

    fun exportPrefs(): JSONObject = JSONObject().apply {
        put("includeBody", includeBody)
        put("deviceLabel", deviceLabel)
        put("wifiOnly", wifiOnly)
        put("allowCleartext", allowCleartext)
        put("observerFallbackEnabled", observerFallbackEnabled)
        put("notifyOnFailure", notifyOnFailure)
        put("quietEnabled", quietEnabled)
        put("quietStart", quietStart)
        put("quietEnd", quietEnd)
        put("hourlyLimit", hourlyLimit)
        put("dedupSeconds", dedupSeconds)
        put("dedupHistory", dedupHistory)
        put("mergeWindowSeconds", mergeWindowSeconds)
        put("maxRetries", maxRetries)
        put("messageTemplate", messageTemplate)
        put("whitelistEnabled", whitelistEnabled)
        put("whitelistText", whitelistText)
        put("maskVerificationCode", maskVerificationCode)
        put("customMaskRules", customMaskRules)
        put("simSlot1Name", simSlot1Name)
        put("simSlot2Name", simSlot2Name)
        put("logRetentionDays", logRetentionDays)
        put("storeBodyInLogs", storeBodyInLogs)
        put("appLockEnabled", appLockEnabled)
        put("blacklistEnabled", blacklistEnabled)
        put("blacklistText", blacklistText)
        put("forwardMissedCalls", forwardMissedCalls)
        put("lowBatteryEnabled", lowBatteryEnabled)
        put("lowBatteryThreshold", lowBatteryThreshold)
        put("lowBatteryCooldownMinutes", lowBatteryCooldownMinutes)
        put("notifyOnBoot", notifyOnBoot)
        put("language", language)
        put("themeMode", themeMode)
    }

    fun importPrefs(o: JSONObject) {
        if (o.has("includeBody")) includeBody = o.optBoolean("includeBody", true)
        if (o.has("deviceLabel")) deviceLabel = o.optString("deviceLabel", deviceLabel)
        if (o.has("wifiOnly")) wifiOnly = o.optBoolean("wifiOnly", false)
        if (o.has("allowCleartext")) allowCleartext = o.optBoolean("allowCleartext", true)
        if (o.has("observerFallbackEnabled")) observerFallbackEnabled = o.optBoolean("observerFallbackEnabled", true)
        if (o.has("notifyOnFailure")) notifyOnFailure = o.optBoolean("notifyOnFailure", true)
        if (o.has("quietEnabled")) quietEnabled = o.optBoolean("quietEnabled", false)
        if (o.has("quietStart")) quietStart = o.optString("quietStart", "23:00")
        if (o.has("quietEnd")) quietEnd = o.optString("quietEnd", "07:00")
        if (o.has("hourlyLimit")) hourlyLimit = o.optInt("hourlyLimit", 0)
        if (o.has("dedupSeconds")) dedupSeconds = o.optInt("dedupSeconds", 10)
        if (o.has("dedupHistory")) dedupHistory = o.optInt("dedupHistory", 20)
        if (o.has("mergeWindowSeconds")) mergeWindowSeconds = o.optInt("mergeWindowSeconds", 0)
        if (o.has("maxRetries")) maxRetries = o.optInt("maxRetries", DEFAULT_MAX_RETRIES)
        if (o.has("messageTemplate")) messageTemplate = o.optString("messageTemplate", DEFAULT_TEMPLATE)
        if (o.has("whitelistEnabled")) whitelistEnabled = o.optBoolean("whitelistEnabled", false)
        if (o.has("whitelistText")) whitelistText = o.optString("whitelistText", "")
        if (o.has("maskVerificationCode")) maskVerificationCode = o.optBoolean("maskVerificationCode", false)
        if (o.has("customMaskRules")) customMaskRules = o.optString("customMaskRules", "")
        if (o.has("simSlot1Name")) simSlot1Name = o.optString("simSlot1Name", "")
        if (o.has("simSlot2Name")) simSlot2Name = o.optString("simSlot2Name", "")
        if (o.has("logRetentionDays")) logRetentionDays = o.optInt("logRetentionDays", 30)
        if (o.has("storeBodyInLogs")) storeBodyInLogs = o.optBoolean("storeBodyInLogs", true)
        if (o.has("appLockEnabled")) appLockEnabled = o.optBoolean("appLockEnabled", false)
        if (o.has("blacklistEnabled")) blacklistEnabled = o.optBoolean("blacklistEnabled", false)
        if (o.has("blacklistText")) blacklistText = o.optString("blacklistText", "")
        if (o.has("forwardMissedCalls")) forwardMissedCalls = o.optBoolean("forwardMissedCalls", false)
        if (o.has("lowBatteryEnabled")) lowBatteryEnabled = o.optBoolean("lowBatteryEnabled", false)
        if (o.has("lowBatteryThreshold")) lowBatteryThreshold = o.optInt("lowBatteryThreshold", 20)
        if (o.has("lowBatteryCooldownMinutes")) lowBatteryCooldownMinutes = o.optInt("lowBatteryCooldownMinutes", 60)
        if (o.has("notifyOnBoot")) notifyOnBoot = o.optBoolean("notifyOnBoot", false)
        if (o.has("language")) language = o.optString("language", "SYSTEM")
        if (o.has("themeMode")) themeMode = o.optString("themeMode", "SYSTEM")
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

    private fun dedupKey(sender: String, body: String, targetId: Long = 0L): String =
        dedupKeyForTarget(sender, body, targetId)

    companion object {
        const val DEFAULT_MAX_RETRIES = 3

        /** 去重键；按目标通道区分，保证双卡同收时未转发过的通道不会被误判为重复 */
        fun dedupKeyForTarget(sender: String, body: String, targetId: Long = 0L): String {
            val bytes = MessageDigest.getInstance("SHA-256")
                .digest("$sender|$body|$targetId".toByteArray(Charsets.UTF_8))
            return bytes.joinToString("") { "%02x".format(it) }.take(32)
        }

        /** 短信正文放第一位，发件人 / 时间 / 设备等信息放在后面，便于第一时间看到内容 */
        const val DEFAULT_TEMPLATE =
            "{body}\n\n———\n发件人：{sender}\n时间：{time}\n设备：{device} {sim}"

        /** v2.1.2 及之前的默认模板，仅用于一次性升级识别 */
        const val LEGACY_DEFAULT_TEMPLATE =
            "【短信转发 · {device} · {sim}】\n发件人：{sender}\n时间：{time}\n内容：\n{body}"
    }
}

/** 纯 Kotlin 的 subId↔卡槽解析策略，便于独立单测；不依赖系统 API 或排序猜测。 */
object SimSlotMapper {
    /** 返回更新后的映射和解析出的卡槽号（0/1，-1 表示未知） */
    fun resolve(map: Map<Int, Int>, subId: Int, slotIndex: Int = -1): Pair<Map<Int, Int>, Int> {
        if (subId < 0 && slotIndex !in 0..1) return map to -1
        if (slotIndex in 0..1) {
            // 广播给出了真实槽位：替换该槽位的旧 subId，保证 1:1 校准
            val updated = map.filter { it.value != slotIndex }.toMutableMap()
            if (subId >= 0) updated[subId] = slotIndex
            return updated to slotIndex
        }
        map[subId]?.let { return map to it }
        // 新 subId：占用尚未映射的槽位（优先卡 1，其次卡 2），避免排序错位
        val used = map.values.toSet()
        val free = listOf(0, 1).firstOrNull { it !in used } ?: return map to -1
        return (map + (subId to free)) to free
    }
}
