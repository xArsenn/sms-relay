package com.github.xarsenn.smsrelay.worker

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.github.xarsenn.smsrelay.data.LogEntity
import com.github.xarsenn.smsrelay.data.PendingEntity
import com.github.xarsenn.smsrelay.data.PendingMerger
import com.github.xarsenn.smsrelay.data.Preferences
import com.github.xarsenn.smsrelay.data.SmsRelayDatabase
import com.github.xarsenn.smsrelay.forwarder.DispatchOutcome
import com.github.xarsenn.smsrelay.forwarder.ForwardDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import com.github.xarsenn.smsrelay.ui.I18n

/** 消费持久化待发队列：免打扰、断网与临时失败时保留并安排补发。 */
class PendingQueueDrainer(context: Context) {
    private val appContext = context.applicationContext
    private val db = SmsRelayDatabase.get(appContext)
    private val prefs = Preferences(appContext)
    private val dispatcher = ForwardDispatcher(appContext)

    suspend fun drain(): Boolean = DRAIN_LOCK.withLock { drainLocked() }

    /** WorkManager 与多个闹钟可能并发触发，进程内串行消费，避免同一条短信被重复发送。 */
    private suspend fun drainLocked(): Boolean {
        if (!prefs.masterEnabled) {
            db.pendingDao().getDue().forEach { db.pendingDao().delete(it) }
            PendingScheduler.cancelAll(appContext)
            return false
        }
        val now = System.currentTimeMillis()
        if (prefs.isQuietNow(now)) {
            scheduleQuietEnd()
            return false
        }
        if (!hasNetwork()) {
            PendingScheduler.scheduleAfter(appContext, 120_000L, PendingScheduler.REASON_NETWORK)
            return false
        }
        val items = runCatching { db.pendingDao().getDue(now) }.getOrDefault(emptyList())
        if (items.isEmpty()) {
            PendingScheduler.scheduleAfter(appContext, SCAN_INTERVAL_MS, PendingScheduler.REASON_SCAN)
            cleanupLogs()
            cleanupQueue()
            return false
        }
        val groups = PendingMerger.merge(items, prefs.mergeWindowSeconds)
        for (group in groups) {
            val item = group.item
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
                group.extras.forEach { db.pendingDao().delete(it) }
                continue
            }
            when (val outcome = result.getOrDefault(DispatchOutcome.Done)) {
                DispatchOutcome.DeferredQuiet -> {
                    scheduleQuietEnd()
                    return false
                }
                is DispatchOutcome.RetryableFailure -> {
                    if (item.retryCount < prefs.maxRetries) {
                        val nextCount = item.retryCount + 1
                        val delay = backoffMillis(nextCount)
                        db.pendingDao().update(
                            item.copy(
                                retryCount = nextCount,
                                nextRetryAt = System.currentTimeMillis() + delay,
                                retryTargetIdsJson = JSONArray(outcome.failedTargetIds.toList()).toString()
                            )
                        )
                        PendingScheduler.scheduleAfter(appContext, delay, PendingScheduler.REASON_RETRY)
                        group.extras.forEach { db.pendingDao().delete(it) }
                    } else {
                        dispatcher.logAbandoned(item, outcome.error, prefs.maxRetries)
                        db.pendingDao().delete(item)
                        group.extras.forEach { db.pendingDao().delete(it) }
                    }
                }
                DispatchOutcome.Done -> {
                    db.pendingDao().delete(item)
                    group.extras.forEach { db.pendingDao().delete(it) }
                }
            }
        }
        // 队列仍有积压（例如超过单次 LIMIT 200，或消费期间有新短信入队）时继续调度，
        // 不能再无条件 cancel()，否则会清掉刚入队的兜底闹钟。
        if (runCatching { db.pendingDao().count() }.getOrDefault(0) > 0) {
            PendingScheduler.scheduleAfter(appContext, 3_000L, PendingScheduler.REASON_DRAIN)
        } else {
            PendingScheduler.scheduleAfter(appContext, SCAN_INTERVAL_MS, PendingScheduler.REASON_SCAN)
        }
        cleanupLogs()
        cleanupQueue()
        return false
    }

    private fun scheduleQuietEnd() {
        val end = prefs.quietEndMillis(System.currentTimeMillis())
        if (end > 0) PendingScheduler.scheduleAt(appContext, end + 3_000L, PendingScheduler.REASON_QUIET)
    }

    private fun hasNetwork(): Boolean {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        if (prefs.wifiOnly) {
            return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        }
        // 非仅 Wi-Fi 模式：只要有活跃网络就尝试发送，避免某些 VPN / 校园网缺少
        // NET_CAPABILITY_INTERNET 却被误判为无网；真正不可达时由 HTTP 层失败重试兜底。
        return true
    }

    private suspend fun cleanupLogs() {
        val days = prefs.logRetentionDays
        if (days > 0) {
            db.logDao().deleteOlderThan(System.currentTimeMillis() - days * 86_400_000L)
        }
        db.logDao().keepLatest(500)
    }

    /** 清理过期/超限队列，并写一条 SYSTEM 日志，避免这层丢弃成为排障盲区。 */
    private suspend fun cleanupQueue() {
        val before = runCatching { db.pendingDao().count() }.getOrDefault(0)
        val cutoff = System.currentTimeMillis() - MAX_PENDING_AGE_MS
        runCatching {
            db.pendingDao().deleteOlderThan(cutoff)
            db.pendingDao().keepLatest(MAX_PENDING)
        }
        val dropped = before - runCatching { db.pendingDao().count() }.getOrDefault(before)
        if (dropped > 0) {
            runCatching {
                db.logDao().insert(
                    LogEntity(
                        timestamp = System.currentTimeMillis(),
                        sender = I18n.t("转发流程", "Forwarding flow"),
                        bodyPreview = I18n.t("（已隐藏）", "(hidden)"),
                        targetName = I18n.t("转发流程", "Forwarding flow"),
                        targetType = "SYSTEM",
                        success = false,
                        error = I18n.t(
                            "队列清理：丢弃 $dropped 条超过 7 天或超出 500 条上限的待发短信",
                            "Queue cleanup: dropped $dropped messages older than 7 days or beyond the 500-item cap"
                        )
                    )
                )
            }
        }
    }

    /** 同步写入待发队列，保证在 WorkManager 调度之前已落库；强制在 IO 线程执行并限制最长等待时间。 */
    fun enqueue(sender: String, body: String, timestamp: Long, simLabel: String) {
        val inserted = runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(8_000L) {
                db.pendingDao().insert(
                    PendingEntity(
                        sender = sender,
                        body = body,
                        smsTimestamp = timestamp,
                        simLabel = simLabel
                    )
                )
            }
        } ?: throw IllegalStateException(I18n.t("待发队列写入超时", "Pending queue write timed out"))
        if (inserted < 0) throw IllegalStateException(I18n.t("待发队列写入失败", "Pending queue write failed"))
    }

    companion object {
        private val DRAIN_LOCK = Mutex()

        const val MAX_RETRIES = Preferences.DEFAULT_MAX_RETRIES
        const val MAX_PENDING = 500
        const val MAX_PENDING_AGE_MS = 7 * 86_400_000L
        /** 定时扫描短信库的间隔，兜底 MIUI 丢广播 / ContentObserver 不触发 */
        const val SCAN_INTERVAL_MS = 30_000L

        fun backoffMillis(retryCount: Int): Long = when (retryCount) {
            1 -> 30_000L
            2 -> 120_000L
            else -> 600_000L
        }
    }
}
