package com.github.xarsenn.smsrelay.worker

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.provider.Telephony
import android.util.Log
import androidx.core.content.ContextCompat
import com.github.xarsenn.smsrelay.data.Preferences
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 扫描系统短信库的新收件，作为 SMS_RECEIVED 广播之外的可靠兜底。
 *
 * 关键约束：
 * - 基线 lastObservedSmsId 只在判定/入队完成后推进，绝不在过滤之前落盘，
 *   否则被过滤掉的新短信会被永久标记为「已处理」，再也不会被扫到。
 * - 不依赖服务启动时间 startedAt；只按短信自身时间窗口（10 分钟）过滤历史，
 *   避免服务重启后把刚收到的短信误判为历史。
 * - 由 ContentObserver 与定时闹钟共同调用，互斥串行执行。
 */
object SmsScanner {
    private const val TAG = "SmsRelayScanner"
    private const val MAX_PER_PASS = 20
    private val SCAN_LOCK = Mutex()

    suspend fun scan(context: Context) = SCAN_LOCK.withLock {
        val app = context.applicationContext
        val prefs = Preferences(app)
        if (!prefs.masterEnabled || !prefs.observerFallbackEnabled) return@withLock
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.READ_SMS) !=
            PackageManager.PERMISSION_GRANTED
        ) return@withLock

        var lastId = prefs.lastObservedSmsId
        if (lastId < 0L) {
            // 首次启用：只记录当前最大 _id，不补发历史短信
            prefs.lastObservedSmsId = queryMaxId(app)
            return@withLock
        }

        val cursor = runCatching {
            app.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                null,
                "${Telephony.Sms.TYPE}=? AND ${Telephony.Sms._ID}>?",
                arrayOf("1", lastId.toString()),
                "${Telephony.Sms._ID} ASC"
            )
        }.onFailure { Log.e(TAG, "SMS provider query failed", it) }.getOrNull() ?: return@withLock

        cursor.use { c ->
            val idIdx = c.getColumnIndex(Telephony.Sms._ID)
            val addressIdx = c.getColumnIndex(Telephony.Sms.ADDRESS)
            val bodyIdx = c.getColumnIndex(Telephony.Sms.BODY)
            val dateIdx = c.getColumnIndex(Telephony.Sms.DATE)
            if (idIdx < 0 || bodyIdx < 0 || dateIdx < 0) return@use

            val subIdx = firstColumn(c, "sub_id", "subscription_id", "sim_id")
            val slotIdx = firstColumn(c, "slot_id", "phone_id", "slot")

            var scanned = 0
            var advanced = lastId
            val now = System.currentTimeMillis()
            while (c.moveToNext() && scanned < MAX_PER_PASS) {
                scanned++
                val id = c.getLong(idIdx)
                val sender = if (addressIdx >= 0) c.getString(addressIdx).orEmpty() else ""
                val body = c.getString(bodyIdx).orEmpty()
                val timestamp = c.getLong(dateIdx)
                if (!SmsScanPolicy.shouldProcess(sender, body, timestamp, now)) {
                    advanced = maxOf(advanced, id)
                    continue
                }
                if (!SmsIngestGuard.isNew(SmsIngestGuard.keyOf(sender, body, timestamp))) {
                    advanced = maxOf(advanced, id)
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
                advanced = maxOf(advanced, id)
                Log.i(TAG, "Fallback captured sms _id=$id")
            }
            // 基线在全部判定/入队之后才推进，保证任何被跳过的新短信下一轮仍可重试
            if (advanced > lastId) prefs.lastObservedSmsId = advanced
        }
    }

    private fun queryMaxId(context: Context): Long = runCatching {
        context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms._ID),
            null,
            null,
            "${Telephony.Sms._ID} DESC"
        )?.use { if (it.moveToFirst()) it.getLong(0) else 0L } ?: 0L
    }.getOrDefault(0L)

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
    const val MAX_AGE_MS = 10 * 60_000L

    fun shouldProcess(sender: String, body: String, timestamp: Long, now: Long): Boolean {
        if (sender.isBlank() || body.isBlank()) return false
        if (timestamp > now + 60_000L) return false
        return now - timestamp <= MAX_AGE_MS
    }

    fun advanceBaseline(current: Long, processedIds: List<Long>): Long =
        processedIds.fold(current) { max, id -> maxOf(max, id) }
}
