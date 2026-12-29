package com.github.xarsenn.smsrelay.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.github.xarsenn.smsrelay.worker.DeviceEventMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 系统低电量广播；进程存活时另由 Application 动态监听 ACTION_BATTERY_CHANGED 补充阈值判断。 */
class BatteryAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BATTERY_LOW) return
        val level = intent.getIntExtra("level", -1)
        val scale = intent.getIntExtra("scale", 100)
        val percent = if (level >= 0 && scale > 0) level * 100 / scale else 10
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                runCatching { DeviceEventMonitor.checkBattery(context.applicationContext, percent) }
            } finally {
                pending.finish()
            }
        }
    }
}
