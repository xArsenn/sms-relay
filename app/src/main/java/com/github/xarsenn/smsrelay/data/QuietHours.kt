package com.github.xarsenn.smsrelay.data

import java.util.Calendar
import java.util.TimeZone

/** 免打扰时段的纯逻辑实现，便于单元测试（支持跨午夜时段） */
object QuietHours {
    fun parseTime(value: String): Int? {
        val parts = value.split(":")
        if (parts.size != 2) return null
        val h = parts[0].trim().toIntOrNull() ?: return null
        val m = parts[1].trim().toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    fun isQuiet(
        now: Long,
        startText: String,
        endText: String,
        enabled: Boolean = true,
        zone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        if (!enabled) return false
        val start = parseTime(startText) ?: return false
        val end = parseTime(endText) ?: return false
        if (start == end) return false
        val cal = Calendar.getInstance(zone).apply { timeInMillis = now }
        val current = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return if (start < end) current in start until end else current >= start || current < end
    }

    /** 返回免打扰结束的下一个时刻；当前不在免打扰时段时返回 0 */
    fun nextEndMillis(
        now: Long,
        startText: String,
        endText: String,
        zone: TimeZone = TimeZone.getDefault()
    ): Long {
        if (!isQuiet(now, startText, endText, true, zone)) return 0L
        val end = parseTime(endText) ?: return 0L
        val cal = Calendar.getInstance(zone).apply { timeInMillis = now }
        cal.set(Calendar.HOUR_OF_DAY, end / 60)
        cal.set(Calendar.MINUTE, end % 60)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        if (cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis
    }
}
