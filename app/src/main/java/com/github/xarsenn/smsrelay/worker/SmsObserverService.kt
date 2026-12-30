package com.github.xarsenn.smsrelay.worker

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Telephony
import android.util.Log
import androidx.core.content.ContextCompat
import com.github.xarsenn.smsrelay.data.Preferences
import com.github.xarsenn.smsrelay.forwarder.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 短信内容观察者兜底：
 *
 * 部分国产 ROM（尤其是澎湃 OS 的 OP_READ_NOTIFICATION_SMS / OP_AUTO_START）会在入队阶段
 * 直接丢弃 SMS_RECEIVED 广播，应用完全收不到通知。短信一定会被写入系统短信库，
 * 因此这里用前台服务常驻 ContentObserver 监听 content://sms，把新增收件短信送入
 * 与广播完全相同的 EventEnqueuer 转发链路。
 *
 * 首次启动只记录当前最大 _id，不补发历史短信；两种入口由 SmsIngestGuard 做进程内去重，
 * PendingQueueDrainer 转发时还有 Preferences.isDuplicate 二次去重。
 */
class SmsObserverService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val drainLock = Mutex()
    private val handler = Handler(Looper.getMainLooper())
    private var observer: ContentObserver? = null
    // 只处理服务启动前后一小段时间内到达的短信，避免首次注册时把短信库里的历史短信补发一遍
    @Volatile
    private var startedAt = System.currentTimeMillis()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        runCatching {
            NotificationHelper.ensureForegroundChannel(this)
            startForeground(NotificationHelper.FOREGROUND_ID, NotificationHelper.foregroundNotification(this))
        }.onFailure {
            Log.e(TAG, "Unable to start foreground service", it)
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startedAt = System.currentTimeMillis()
        val prefs = Preferences(this)
        if (!prefs.observerFallbackEnabled) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "READ_SMS not granted; observer service stopped")
            stopSelf()
            return START_NOT_STICKY
        }
        registerObserver()
        scope.launch { seedBaselineIfNeeded() }
        return START_STICKY
    }

    private fun registerObserver() {
        if (observer != null) return
        val callback = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                scope.launch { drainNewMessages() }
            }
        }
        observer = callback
        runCatching {
            contentResolver.registerContentObserver(Telephony.Sms.CONTENT_URI, true, callback)
        }.onFailure {
            observer = null
            Log.e(TAG, "Unable to register SMS ContentObserver", it)
        }
    }

    /** 首次启用时把基线设为当前最大 _id，避免把历史短信重新转发一遍。 */
    private suspend fun seedBaselineIfNeeded() = drainLock.withLock {
        val prefs = Preferences(this)
        if (prefs.lastObservedSmsId >= 0L) return@withLock
        prefs.lastObservedSmsId = queryMaxId()
        Log.i(TAG, "Observer baseline sms _id=${prefs.lastObservedSmsId}")
    }

    private fun queryMaxId(): Long = runCatching {
        contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms._ID),
            null,
            null,
            "${Telephony.Sms._ID} DESC"
        )?.use { if (it.moveToFirst()) it.getLong(0) else 0L } ?: 0L
    }.getOrDefault(0L)

    private suspend fun drainNewMessages() = drainLock.withLock {
        val prefs = Preferences(this)
        var lastId = prefs.lastObservedSmsId
        if (lastId < 0L) {
            lastId = queryMaxId()
            prefs.lastObservedSmsId = lastId
            return@withLock
        }
        val cursor = runCatching {
            contentResolver.query(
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
            if (idIdx < 0 || bodyIdx < 0 || dateIdx < 0) return@withLock
            val subIdx = firstColumn(c, "sub_id", "subscription_id", "sim_id")
            val slotIdx = firstColumn(c, "slot_id", "phone_id", "slot")

            var handled = 0
            while (c.moveToNext() && handled < MAX_PER_PASS) {
                handled++
                val id = c.getLong(idIdx)
                if (id > lastId) {
                    lastId = id
                    // 立刻落盘：即使进程随后被杀，也不会重复转发
                    prefs.lastObservedSmsId = lastId
                }
                val sender = if (addressIdx >= 0) c.getString(addressIdx).orEmpty() else ""
                val body = c.getString(bodyIdx).orEmpty()
                val timestamp = c.getLong(dateIdx)
                if (sender.isBlank() || body.isBlank()) continue
                // 历史短信（含 _id 乱序/基线偏低时扫到的旧记录）一律忽略
                if (timestamp < startedAt - 30_000L) continue
                if (System.currentTimeMillis() - timestamp > MAX_AGE_MS) continue
                if (!SmsIngestGuard.isNew(SmsIngestGuard.keyOf(sender, body, timestamp))) continue

                val subId = if (subIdx >= 0) c.getInt(subIdx) else -1
                val slot = if (slotIdx >= 0) c.getInt(slotIdx) else -1
                val simLabel = prefs.simLabelFor(subId, slot)
                EventEnqueuer.enqueue(
                    context = this@SmsObserverService,
                    sender = sender,
                    body = body.take(4000),
                    timestamp = timestamp,
                    simLabel = simLabel,
                    tag = sender.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(24)
                )
                Log.i(TAG, "Fallback captured sms _id=$id")
            }
        }
    }

    private fun firstColumn(cursor: Cursor, vararg names: String): Int {
        for (name in names) {
            val idx = cursor.getColumnIndex(name)
            if (idx >= 0) return idx
        }
        return -1
    }

    override fun onDestroy() {
        observer?.let { runCatching { contentResolver.unregisterContentObserver(it) } }
        observer = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "SmsRelayObserver"
        private const val MAX_AGE_MS = 10 * 60_000L
        private const val MAX_PER_PASS = 20

        /** 仅在权限齐备且用户开启兜底时启动；后台启动受限时由调用方捕获异常。 */
        fun start(context: Context) {
            val app = context.applicationContext
            if (!Preferences(app).observerFallbackEnabled) return
            if (ContextCompat.checkSelfPermission(app, Manifest.permission.READ_SMS) !=
                PackageManager.PERMISSION_GRANTED
            ) return
            runCatching {
                ContextCompat.startForegroundService(app, Intent(app, SmsObserverService::class.java))
            }.onFailure { Log.w(TAG, "Foreground service start not allowed now", it) }
        }

        fun stop(context: Context) {
            runCatching { context.applicationContext.stopService(Intent(context, SmsObserverService::class.java)) }
        }
    }
}
