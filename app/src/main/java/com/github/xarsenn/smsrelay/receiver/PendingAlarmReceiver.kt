package com.github.xarsenn.smsrelay.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.github.xarsenn.smsrelay.worker.PendingQueueDrainer
import com.github.xarsenn.smsrelay.worker.SmsScanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class PendingAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val app = context.applicationContext
                // 先扫一次新短信再消费队列：广播与 ContentObserver 同时失灵时仍能兜住
                runCatching { SmsScanner.scan(app) }
                runCatching { PendingQueueDrainer(app).drain() }
            } finally {
                pending.finish()
            }
        }
    }
}
