package com.github.xarsenn.smsrelay.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.github.xarsenn.smsrelay.worker.DeviceEventMonitor
import com.github.xarsenn.smsrelay.worker.MissedCallWatcher
import com.github.xarsenn.smsrelay.worker.PendingScheduler
import com.github.xarsenn.smsrelay.worker.SmsObserverService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 开机 / 时区变化后恢复待发队列的定时补发，并补查未接来电、上报开机提醒。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != Intent.ACTION_TIMEZONE_CHANGED &&
            action != Intent.ACTION_TIME_CHANGED
        ) return
        PendingScheduler.scheduleAfter(context, 5_000L)
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            runCatching { SmsObserverService.start(context.applicationContext) }
        }
        if (action == Intent.ACTION_BOOT_COMPLETED) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.Default).launch {
                try {
                    runCatching { DeviceEventMonitor.notifyBoot(context.applicationContext) }
                    runCatching { MissedCallWatcher.check(context.applicationContext) }
                } finally {
                    pending.finish()
                }
            }
        }
    }
}
