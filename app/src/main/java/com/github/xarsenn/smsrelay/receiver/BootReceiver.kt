package com.github.xarsenn.smsrelay.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.github.xarsenn.smsrelay.worker.PendingScheduler

/** 开机 / 时区变化后恢复待发队列的定时补发，防止系统重启时闹钟丢失。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_TIMEZONE_CHANGED &&
            action != Intent.ACTION_TIME_CHANGED
        ) return
        PendingScheduler.scheduleAfter(context, 5_000L)
    }
}
