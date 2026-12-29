package com.github.xarsenn.smsrelay.worker

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.github.xarsenn.smsrelay.data.PendingEntity
import com.github.xarsenn.smsrelay.data.Preferences
import com.github.xarsenn.smsrelay.data.SmsRelayDatabase
import com.github.xarsenn.smsrelay.forwarder.DispatchOutcome
import com.github.xarsenn.smsrelay.forwarder.ForwardDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONArray

/** 消费持久化待发队列：免打扰、断网与临时失败时保留并安排补发。 */
class PendingQueueDrainer(context: Context) {
    private val appContext = context.applicationContext
    private val db = SmsRelayDatabase.get(appContext)
    private val prefs = Preferences(appContext)
    private val dispatcher = ForwardDispatcher(appContext)

    suspend fun drain(): Boolean {
        if (!prefs.masterEnabled) {
            db.pendingDao().getDue().forEach { db.pendingDao().delete(it) }
            return false
        }
        val now = System.currentTimeMillis()
        if (prefs.isQuietNow(now)) {
            scheduleQuietEnd()
            return false
        }
        if (!hasNetwork()) {
            PendingScheduler.scheduleAfter(appContext, 120_000L)
            return false
        }
        val items = runCatching { db.pendingDao().getDue(now) }.getOrDefault(emptyList())
        if (items.isEmpty()) {
            PendingScheduler.cancel(appContext)
            cleanupLogs()
            return false
        }
        for (item in items) {
            val failedIds = item.retryTargetIds()
            val result = runCatching {
                dispatcher.dispatch(
                    sender = item.sender,
                    body = item.body,
                    timestamp = item.smsTimestamp,
                    simLabel = item.simLabel,
                    onlyTargetIds = failedIds,
                    isRetry = item.retryCount > 0
                )
            }
            if (result.isFailure) {
                dispatcher.logException(item, result.exceptionOrNull())
                db.pendingDao().delete(item)
                continue
            }
            when (val outcome = result.getOrDefault(DispatchOutcome.Done)) {
                DispatchOutcome.DeferredQuiet -> {
                    scheduleQuietEnd()
                    return false
                }
                is DispatchOutcome.RetryableFailure -> {
                    if (item.retryCount < MAX_RETRIES) {
                        val nextCount = item.retryCount + 1
                        val delay = backoffMillis(nextCount)
                        db.pendingDao().update(
                            item.copy(
                                retryCount = nextCount,
                                nextRetryAt = System.currentTimeMillis() + delay,
                                retryTargetIdsJson = JSONArray(outcome.failedTargetIds.toList()).toString()
                            )
                        )
                        PendingScheduler.scheduleAfter(appContext, delay)
                    } else {
                        db.pendingDao().delete(item)
                    }
                }
                DispatchOutcome.Done -> db.pendingDao().delete(item)
            }
        }
        cleanupLogs()
        return false
    }

    private fun scheduleQuietEnd() {
        val end = prefs.quietEndMillis(System.currentTimeMillis())
        if (end > 0) PendingScheduler.scheduleAt(appContext, end + 3_000L)
    }

    private fun hasNetwork(): Boolean {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        if (prefs.wifiOnly) {
            return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        }
        return true
    }

    private suspend fun cleanupLogs() {
        val days = prefs.logRetentionDays
        if (days > 0) {
            db.logDao().deleteOlderThan(System.currentTimeMillis() - days * 86_400_000L)
        }
        db.logDao().keepLatest(500)
    }

    /** 同步写入待发队列，保证在 WorkManager 调度之前已落库；强制在 IO 线程执行，避免主线程阻塞或数据库异常。 */
    fun enqueue(sender: String, body: String, timestamp: Long, simLabel: String) {
        runBlocking(Dispatchers.IO) {
            db.pendingDao().insert(
                PendingEntity(
                    sender = sender,
                    body = body,
                    smsTimestamp = timestamp,
                    simLabel = simLabel
                )
            )
        }
    }

    companion object {
        const val MAX_RETRIES = 3

        fun backoffMillis(retryCount: Int): Long = when (retryCount) {
            1 -> 30_000L
            2 -> 120_000L
            else -> 600_000L
        }
    }
}
