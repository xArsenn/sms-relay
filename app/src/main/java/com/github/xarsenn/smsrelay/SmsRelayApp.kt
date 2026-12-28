package com.github.xarsenn.smsrelay

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.BatteryManager
import com.github.xarsenn.smsrelay.forwarder.NotificationHelper
import com.github.xarsenn.smsrelay.worker.DeviceEventMonitor
import com.github.xarsenn.smsrelay.worker.MissedCallWatcher
import com.github.xarsenn.smsrelay.ui.I18n
import com.github.xarsenn.smsrelay.worker.PendingScheduler

class SmsRelayApp : Application() {
    private var batteryReceiver: BroadcastReceiver? = null
    private var callObserver: ContentObserver? = null

    override fun onCreate() {
        super.onCreate()
        I18n.apply(this)
        NotificationHelper.ensureChannel(this)
        // 应用重启后检查待发队列，防止 WorkManager 调度丢失
        PendingScheduler.scheduleAfter(this, 3_000L)

        // 进程存活期间监听电量变化，弥补系统 ACTION_BATTERY_LOW 在部分 Rom 上不触发的问题
        batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (level >= 0 && scale > 0) {
                    DeviceEventMonitor.checkBattery(context, level * 100 / scale)
                }
            }
        }
        runCatching {
            registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }

        // 补查最近 24 小时未接来电；通话记录变化时由 ContentObserver 实时补查
        callObserver = MissedCallWatcher.registerObserver(this)
        MissedCallWatcher.check(this)
    }
}
