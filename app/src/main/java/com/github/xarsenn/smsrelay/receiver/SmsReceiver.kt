package com.github.xarsenn.smsrelay.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.github.xarsenn.smsrelay.data.Preferences
import com.github.xarsenn.smsrelay.worker.EventEnqueuer
import com.github.xarsenn.smsrelay.worker.SmsIngestGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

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
            .takeIf { it >= 0 } ?: intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_ID", -1)
        val slotIndex = intent.getIntExtra("android.telephony.extra.SLOT_INDEX", -1)
            .takeIf { it >= 0 } ?: intent.getIntExtra("slot", -1)

        // 与短信内容观察者共享进程内去重，避免广播与兜底同时触发造成重复投递
        if (!SmsIngestGuard.isNew(SmsIngestGuard.keyOf(sender, body, timestamp))) return

        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                runCatching {
                    val appContext = context.applicationContext
                    val prefs = Preferences(appContext)
                    EventEnqueuer.enqueue(
                        context = appContext,
                        sender = sender,
                        body = body,
                        timestamp = timestamp,
                        simLabel = prefs.simLabelFor(subId, slotIndex),
                        tag = sender.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(24)
                    )
                }
            } finally {
                pending.finish()
            }
        }
    }
}
