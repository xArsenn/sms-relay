package com.example.smsrelay.worker

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.smsrelay.data.PendingEntity
import com.example.smsrelay.data.Preferences
import com.example.smsrelay.data.SmsRelayDatabase
import com.example.smsrelay.forwarder.ForwardDispatcher

/** 消费持久化待发队列：免打扰与断网时保留，条件满足后自动补发。 */
class PendingQueueDrainer(context: Context) {
    private val appContext = context.applicationContext
    private val db = SmsRelayDatabase.get(appContext)
    private val prefs = Preferences(appContext)
    private val dispatcher = ForwardDispatcher(appContext)

    /** 返回 true 表示条件未满足且已安排闹钟补发，WorkManager 无需再重试 */
    suspend fun drain(): Boolean {
        if (!prefs.masterEnabled) {
            db.pendingDao().getAll().forEach { db.pendingDao().delete(it) }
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
        val items = runCatching { db.pendingDao().getAll() }.getOrDefault(emptyList())
        if (items.isEmpty()) {
            PendingScheduler.cancel(appContext)
            cleanupLogs()
            return false
        }
        for (item in items) {
            val result = runCatching {
                dispatcher.dispatch(item.sender, item.body, item.smsTimestamp, item.simLabel)
            }
            if (result.isFailure) {
                dispatcher.logException(item, result.exceptionOrNull())
                db.pendingDao().delete(item)
                continue
            }
            if (result.getOrDefault(false)) {
                scheduleQuietEnd()
                return false
            }
            db.pendingDao().delete(item)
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

    /** 供 newly received SMS 立即入队使用 */
    suspend fun enqueue(sender: String, body: String, timestamp: Long, simLabel: String) {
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
