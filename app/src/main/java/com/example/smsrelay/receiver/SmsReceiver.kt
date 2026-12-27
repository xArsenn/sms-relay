package com.example.smsrelay.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.example.smsrelay.data.Preferences
import com.example.smsrelay.worker.ForwardWorker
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

        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val prefs = Preferences(context)
                if (!prefs.masterEnabled) return@launch

                val input = Data.Builder()
                    .putString(ForwardWorker.KEY_SENDER, sender)
                    .putString(ForwardWorker.KEY_BODY, body.take(4000))
                    .putLong(ForwardWorker.KEY_TIMESTAMP, timestamp)
                    .putString(ForwardWorker.KEY_SIM, prefs.simLabelFor(subId))
                    .build()

                val networkType = if (prefs.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
                val request = OneTimeWorkRequestBuilder<ForwardWorker>()
                    .setInputData(input)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(networkType).build())
                    .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                    .build()

                val safeSender = sender.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(24)
                WorkManager.getInstance(context).enqueueUniqueWork(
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
