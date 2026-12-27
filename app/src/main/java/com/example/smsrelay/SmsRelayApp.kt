package com.example.smsrelay

import android.app.Application
import com.example.smsrelay.forwarder.NotificationHelper
import com.example.smsrelay.worker.PendingScheduler

class SmsRelayApp : Application() {
    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannel(this)
        // 应用重启后检查待发队列，防止 WorkManager 调度丢失
        PendingScheduler.scheduleAfter(this, 3_000L)
    }
}
