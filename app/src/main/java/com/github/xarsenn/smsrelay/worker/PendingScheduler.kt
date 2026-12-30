package com.github.xarsenn.smsrelay.worker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.github.xarsenn.smsrelay.receiver.PendingAlarmReceiver
import java.util.concurrent.TimeUnit

/** 使用系统闹钟在入队 / 免打扰结束 / 网络恢复 / 开机后可靠触发待发队列补发。 */
object PendingScheduler {
    private const val REQUEST_CODE_BASE = 4201

    /** 不同调度来源使用独立 PendingIntent，避免互相覆盖 */
    const val REASON_ENQUEUE = 0
    const val REASON_RETRY = 1
    const val REASON_QUIET = 2
    const val REASON_NETWORK = 3
    const val REASON_BOOT = 4
    const val REASON_DRAIN = 5
    /** 定时扫描短信库，防止 MIUI 丢广播且 ContentObserver 未触发时漏收新短信 */
    const val REASON_SCAN = 6

    fun scheduleAfter(context: Context, delayMillis: Long, reason: Int = REASON_RETRY) {
        val delay = delayMillis.coerceIn(1_000L, TimeUnit.HOURS.toMillis(12))
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = pendingIntent(context, reason)
        val triggerAt = System.currentTimeMillis() + delay
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        } catch (_: SecurityException) {
            // Android 12+ 未授予 SCHEDULE_EXACT_ALARM 时退化为非精确闹钟，仍会在免打扰结束后补发
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi) }
        }
    }

    fun scheduleAt(context: Context, triggerAtMillis: Long, reason: Int = REASON_QUIET) {
        scheduleAfter(context, triggerAtMillis - System.currentTimeMillis(), reason)
    }

    fun cancel(context: Context, reason: Int = REASON_RETRY) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(pendingIntent(context, reason))
    }

    fun cancelAll(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        for (reason in REASON_ENQUEUE..REASON_SCAN) {
            am.cancel(pendingIntent(context, reason))
        }
    }

    private fun pendingIntent(context: Context, reason: Int): PendingIntent {
        val intent = Intent(context, PendingAlarmReceiver::class.java)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, REQUEST_CODE_BASE + reason, intent, flags)
    }
}
