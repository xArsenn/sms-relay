package com.github.xarsenn.smsrelay.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.github.xarsenn.smsrelay.data.Preferences
import com.github.xarsenn.smsrelay.worker.ForwardWorker
import com.github.xarsenn.smsrelay.worker.PendingQueueDrainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val messages = runCatching { Telephony.Sms.Intents.getMessagesFromIntent(intent) }.getOrNull() ?: return
        if (messages.isEmpty()) return

        val sender = messages.first().displayOriginatingAddress ?: return
        val body = messages.joinToString("") { it.displayMessageBody.orEmpty() }
        if (body.isBlank()) return
        val timestamp = messages.first().timestampMillis.let { if (it > 0) it else System.currentTimeMillis() }
        val subId = intent.getIntExtra("subscription", -1)
        val slotIndex = intent.getIntExtra("android.telephony.extra.SLOT_INDEX", -1)
            .takeIf { it >= 0 } ?: intent.getIntExtra("slot", -1)

        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val appContext = context.applicationContext
                val prefs = Preferences(appContext)
                if (!prefs.masterEnabled) return@launch

                // 先落库，保证进程被杀 / 断网 / 免打扰时短信不丢
                val drainer = PendingQueueDrainer(appContext)
                drainer.enqueue(sender, body.take(4000), timestamp, prefs.simLabelFor(subId, slotIndex))

                val networkType = if (prefs.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
                val request = OneTimeWorkRequestBuilder<ForwardWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(networkType).build())
                    .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                    .build()

                val safeSender = sender.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(24)
                WorkManager.getInstance(appContext).enqueueUniqueWork(
                    "sms_${safeSender}_${timestamp}",
                    ExistingWorkPolicy.KEEP,
                    request
                )
            } finally {
                pending.finish()
            }
        }
    }
}
