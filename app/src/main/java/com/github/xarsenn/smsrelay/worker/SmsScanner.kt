package com.github.xarsenn.smsrelay.worker

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.provider.Telephony
import android.util.Log
import androidx.core.content.ContextCompat
import com.github.xarsenn.smsrelay.data.PermissionWatchdog
import com.github.xarsenn.smsrelay.data.Preferences
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 扫描系统短信库的新收件，作为 SMS_RECEIVED 广播之外的可靠兜底。
 *
 * 关键约束（v2.1.9）：
 * - 不再依赖单调递增的 lastObservedSmsId 作为唯一闸门。旧版若把基线推过头，
 *   后续所有新短信都会被 `_id > lastId` 永远漏掉。
 * - 改为按短信自身时间窗口（最近 15 分钟）扫描，并用持久化的已处理 _id 集合去重，
 *   无论基线停在哪里都能捞回窗口内的新短信，且不会重复转发。
 * - 由 ContentObserver 与 30 秒定时闹钟共同调用，互斥串行执行。
 */
object SmsScanner {
    private const val TAG = "SmsRelayScanner"
    private const val MAX_PER_PASS = 20
    private val SCAN_LOCK = Mutex()

    suspend fun scan(context: Context) = SCAN_LOCK.withLock {
        val app = context.applicationContext
        // 每 30 秒扫描时顺带自检 MIUI 特殊权限，权限被 ROM 重置时立即告警（v2.3.0）
        runCatching { PermissionWatchdog.check(app) }
            .onFailure { Log.w(TAG, "permission watchdog failed", it) }
        val prefs = Preferences(app)
        if (!prefs.masterEnabled || !prefs.observerFallbackEnabled) return@withLock
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.READ_SMS) !=
            PackageManager.PERMISSION_GRANTED
        ) return@withLock

        val now = System.currentTimeMillis()
        val since = now - SmsScanPolicy.MAX_AGE_MS
        val cursor = runCatching {
            app.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                null,
                "${Telephony.Sms.TYPE}=? AND ${Telephony.Sms.DATE}>?",
                arrayOf("1", since.toString()),
                "${Telephony.Sms._ID} ASC"
            )
        }.onFailure { Log.e(TAG, "SMS provider query failed", it) }.getOrNull() ?: return@withLock

        val processed = prefs.getProcessedSmsIds()
        val newlyProcessed = ArrayList<Long>()
        var maxId = Long.MIN_VALUE
        var scanned = 0

        cursor.use { c ->
            val idIdx = c.getColumnIndex(Telephony.Sms._ID)
            val addressIdx = c.getColumnIndex(Telephony.Sms.ADDRESS)
            val bodyIdx = c.getColumnIndex(Telephony.Sms.BODY)
            val dateIdx = c.getColumnIndex(Telephony.Sms.DATE)
            if (idIdx < 0 || bodyIdx < 0 || dateIdx < 0) return@use

            val subIdx = firstColumn(c, "sub_id", "subscription_id", "sim_id")
            val slotIdx = firstColumn(c, "slot_id", "phone_id", "slot")

            while (c.moveToNext() && scanned < MAX_PER_PASS) {
                scanned++
                val id = c.getLong(idIdx)
                maxId = maxOf(maxId, id)
                if (id in processed) continue
                val sender = if (addressIdx >= 0) c.getString(addressIdx).orEmpty() else ""
                val body = c.getString(bodyIdx).orEmpty()
                val timestamp = c.getLong(dateIdx)
                if (!SmsScanPolicy.shouldProcess(sender, body, timestamp, now)) {
                    newlyProcessed += id
                    continue
                }
                if (!SmsIngestGuard.isNew(SmsIngestGuard.keyOf(sender, body, timestamp))) {
                    newlyProcessed += id
                    continue
                }
                val subId = if (subIdx >= 0) c.getInt(subIdx) else -1
                val slot = if (slotIdx >= 0) c.getInt(slotIdx) else -1
                val simLabel = prefs.simLabelFor(subId, slot)
                EventEnqueuer.enqueue(
                    context = app,
                    sender = sender,
                    body = body.take(4000),
                    timestamp = timestamp,
                    simLabel = simLabel,
                    tag = sender.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(24)
                )
                newlyProcessed += id
                Log.i(TAG, "Fallback captured sms _id=$id")
            }
        }
        // 判定/入队完成后才记录已处理 id；任何异常都不会让新短信被永久标记
        prefs.markProcessedSmsIds(newlyProcessed, now)
        if (maxId > prefs.lastObservedSmsId) prefs.lastObservedSmsId = maxId
        Log.d(TAG, "scan window=${SmsScanPolicy.MAX_AGE_MS}ms scanned=$scanned new=${newlyProcessed.size} baseline=${prefs.lastObservedSmsId}")
    }

    private fun firstColumn(cursor: Cursor, vararg names: String): Int {
        for (name in names) {
            val idx = cursor.getColumnIndex(name)
            if (idx >= 0) return idx
        }
        return -1
    }
}

/** 可独立单测的扫描判定与基线推进策略，保证「被过滤的短信不会推进基线」。 */
object SmsScanPolicy {
    /** 兜底扫描窗口：15 分钟，兼顾 MIUI 长时间丢广播与避免补发过旧短信 */
    const val MAX_AGE_MS = 15 * 60_000L

    fun shouldProcess(sender: String, body: String, timestamp: Long, now: Long): Boolean {
        if (sender.isBlank() || body.isBlank()) return false
        if (timestamp > now + 60_000L) return false
        return now - timestamp <= MAX_AGE_MS
    }

    fun advanceBaseline(current: Long, processedIds: List<Long>): Long =
        processedIds.fold(current) { max, id -> maxOf(max, id) }
}
