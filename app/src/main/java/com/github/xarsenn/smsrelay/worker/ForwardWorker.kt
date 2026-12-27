package com.github.xarsenn.smsrelay.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class ForwardWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = runCatching {
        // 消费持久化待发队列；免打扰 / 断网时由 PendingScheduler 安排闹钟补发，不再空转重试
        PendingQueueDrainer(applicationContext).drain()
        Result.success()
    }.getOrElse { Result.retry() }
}
