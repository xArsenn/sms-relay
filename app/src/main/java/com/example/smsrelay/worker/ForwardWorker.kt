package com.example.smsrelay.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.smsrelay.forwarder.ForwardDispatcher

class ForwardWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = runCatching {
        val deferred = ForwardDispatcher(applicationContext).dispatch(
            sender = inputData.getString(KEY_SENDER).orEmpty(),
            body = inputData.getString(KEY_BODY).orEmpty(),
            timestamp = inputData.getLong(KEY_TIMESTAMP, System.currentTimeMillis()),
            simLabel = inputData.getString(KEY_SIM).orEmpty()
        )
        if (deferred) Result.retry() else Result.success()
    }.getOrElse { Result.failure() }

    companion object {
        const val KEY_SENDER = "sender"
        const val KEY_BODY = "body"
        const val KEY_TIMESTAMP = "timestamp"
        const val KEY_SIM = "sim"
    }
}
