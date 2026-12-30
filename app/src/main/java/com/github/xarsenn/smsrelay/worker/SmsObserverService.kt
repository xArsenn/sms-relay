package com.github.xarsenn.smsrelay.worker

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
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

/**
 * 短信内容观察者兜底：
 *
 * 部分国产 ROM（尤其是澎湃 OS 的 OP_READ_NOTIFICATION_SMS / OP_AUTO_START）会在入队阶段
 * 直接丢弃 SMS_RECEIVED 广播，应用完全收不到通知。短信一定会被写入系统短信库，
 * 因此这里用前台服务常驻 ContentObserver 监听 content://sms，把新增收件短信送入
 * 与广播完全相同的 EventEnqueuer 转发链路。
 *
 * 实际扫描逻辑在 SmsScanner，ContentObserver 与定时闹钟共用同一实现。
 */
class SmsObserverService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val handler = Handler(Looper.getMainLooper())
    private var observer: ContentObserver? = null
    private var foregroundStarted = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        runCatching {
            NotificationHelper.ensureForegroundChannel(this)
            startForeground(NotificationHelper.FOREGROUND_ID, NotificationHelper.foregroundNotification(this))
            foregroundStarted = true
        }.onFailure {
            Log.e(TAG, "Unable to start foreground service", it)
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!foregroundStarted) {
            stopSelf()
            return START_NOT_STICKY
        }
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
        scope.launch { SmsScanner.scan(this@SmsObserverService) }
        return START_STICKY
    }

    private fun registerObserver() {
        if (observer != null) return
        val callback = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                scope.launch { SmsScanner.scan(this@SmsObserverService) }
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

    override fun onDestroy() {
        observer?.let { runCatching { contentResolver.unregisterContentObserver(it) } }
        observer = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "SmsRelayObserver"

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
