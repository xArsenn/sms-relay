package com.github.xarsenn.smsrelay.data

import java.util.Calendar
import java.util.TimeZone

/** 单规则时间窗与星期条件的纯逻辑实现，便于 JVM 单元测试。 */
object RuleSchedule {
    /** weekdays: 逗号分隔 1(周一)~7(周日)；留空表示每天 */
    fun parseWeekdays(value: String): Set<Int> = value
        .split(",", "，", ";", "；")
        .mapNotNull { it.trim().toIntOrNull() }
        .filter { it in 1..7 }
        .toSet()

    fun isActive(
        now: Long,
        startText: String,
        endText: String,
        weekdays: String,
        zone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        val cal = Calendar.getInstance(zone).apply { timeInMillis = now }
        val days = parseWeekdays(weekdays)
        if (days.isNotEmpty()) {
            val isoDay = when (cal.get(Calendar.DAY_OF_WEEK)) {
                Calendar.SUNDAY -> 7
                Calendar.MONDAY -> 1
                Calendar.TUESDAY -> 2
                Calendar.WEDNESDAY -> 3
                Calendar.THURSDAY -> 4
                Calendar.FRIDAY -> 5
                else -> 6
            }
            if (isoDay !in days) return false
        }
        if (startText.isBlank() || endText.isBlank()) return true
        return QuietHours.isQuiet(now, startText, endText, enabled = true, zone = zone)
    }
}
