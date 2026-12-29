package com.github.xarsenn.smsrelay.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.github.xarsenn.smsrelay.data.Preferences
import java.util.concurrent.TimeUnit

/** 统一事件入队：短信、未接来电、低电量、开机通知都先落库再触发 WorkManager。 */
object EventEnqueuer {
    fun enqueue(
        context: Context,
        sender: String,
        body: String,
        timestamp: Long = System.currentTimeMillis(),
        simLabel: String = "",
        tag: String = "event"
    ) {
        val app = context.applicationContext
        val prefs = Preferences(app)
        if (!prefs.masterEnabled || prefs.isSenderBlocked(sender)) return
        if (body.isBlank()) return

        runCatching {
            PendingQueueDrainer(app).enqueue(sender, body.take(4000), timestamp, simLabel)

            val networkType = if (prefs.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
            val request = OneTimeWorkRequestBuilder<ForwardWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(networkType).build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                .build()
            val safeTag = tag.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(24)
            WorkManager.getInstance(app).enqueueUniqueWork(
                "smsrelay_${safeTag}_${timestamp}",
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}
