package com.github.xarsenn.smsrelay.worker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.github.xarsenn.smsrelay.receiver.PendingAlarmReceiver
import java.util.concurrent.TimeUnit

/** 使用系统闹钟在免打扰结束 / 网络恢复 / 开机后可靠触发待发队列补发。 */
object PendingScheduler {
    private const val REQUEST_CODE = 4201

    fun scheduleAfter(context: Context, delayMillis: Long) {
        val delay = delayMillis.coerceIn(1_000L, TimeUnit.HOURS.toMillis(12))
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = pendingIntent(context)
        val triggerAt = System.currentTimeMillis() + delay
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                am.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        } catch (_: SecurityException) {
            // Android 12+ 未授予 SCHEDULE_EXACT_ALARM 时退化为非精确闹钟，仍会在免打扰结束后补发
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi) }
        }
    }

    fun scheduleAt(context: Context, triggerAtMillis: Long) {
        scheduleAfter(context, triggerAtMillis - System.currentTimeMillis())
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(pendingIntent(context))
    }

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, PendingAlarmReceiver::class.java)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags)
    }
}
