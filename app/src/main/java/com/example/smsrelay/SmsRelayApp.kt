package com.example.smsrelay

import android.app.Application
import com.example.smsrelay.forwarder.NotificationHelper

class SmsRelayApp : Application() {
    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannel(this)
    }
}
