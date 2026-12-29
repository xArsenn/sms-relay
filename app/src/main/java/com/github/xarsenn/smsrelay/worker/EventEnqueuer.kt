package com.github.xarsenn.smsrelay.worker

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.github.xarsenn.smsrelay.data.Preferences
import java.util.UUID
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

        // 立即安排 AlarmManager 兜底：国产 ROM / Doze 下 WorkManager 可能被挂起或延迟，
        // 仅靠 WorkManager 会造成短信长期积压在 pending 表中（直到打开 App 才集中补发）。
        // 放在入队之前，即使写库或调度抛异常，闹钟仍会检查队列。
        runCatching { PendingScheduler.scheduleAfter(app, 1_500L, PendingScheduler.REASON_ENQUEUE) }
            .onFailure { Log.e("SmsRelayEventEnqueuer", "兜底闹钟调度失败", it) }

        runCatching {
            PendingQueueDrainer(app).enqueue(sender, body.take(4000), timestamp, simLabel)

            val networkType = if (prefs.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
            val request = OneTimeWorkRequestBuilder<ForwardWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(networkType).build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                .build()
            // 唯一名包含随机 UUID，避免同一发件人相同毫秒的两条短信被 KEEP 吞掉调度
            val safeTag = tag.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(16)
            WorkManager.getInstance(app).enqueueUniqueWork(
                "smsrelay_${safeTag}_${UUID.randomUUID().toString().take(8)}",
                ExistingWorkPolicy.KEEP,
                request
            )
        }.onFailure { Log.e("SmsRelayEventEnqueuer", "事件入队或调度失败", it) }
    }
}
