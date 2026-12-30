package com.github.xarsenn.smsrelay

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.BatteryManager
import android.util.Log
import com.github.xarsenn.smsrelay.data.StatusDiagnostics
import com.github.xarsenn.smsrelay.forwarder.NotificationHelper
import com.github.xarsenn.smsrelay.worker.DeviceEventMonitor
import com.github.xarsenn.smsrelay.worker.MissedCallWatcher
import com.github.xarsenn.smsrelay.ui.I18n
import com.github.xarsenn.smsrelay.worker.PendingScheduler
import com.github.xarsenn.smsrelay.worker.SmsObserverService
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 记录未捕获异常到应用私有目录，方便在没有 adb 时从设置页复制崩溃堆栈。 */
object CrashLogger {
    private const val FILE_NAME = "crash.log"
    private const val MAX_BYTES = 32 * 1024

    fun install(context: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val text = buildString {
                    append("=== ")
                    append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date()))
                    append(" ===\n")
                    append("Thread: ").append(thread.name).append('\n')
                    append(Log.getStackTraceString(throwable))
                }
                val file = File(context.filesDir, FILE_NAME)
                val old = if (file.exists()) file.readText() else ""
                file.writeText((text + "\n" + old).take(MAX_BYTES))
                Log.e("SmsRelayCrash", text)
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun read(context: Context): String =
        runCatching { File(context.filesDir, FILE_NAME).readText() }.getOrDefault("")

    fun clear(context: Context) {
        runCatching { File(context.filesDir, FILE_NAME).delete() }
    }
}

class SmsRelayApp : Application() {
    private var batteryReceiver: BroadcastReceiver? = null
    private var callObserver: ContentObserver? = null

    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this)
        runCatching { I18n.apply(this) }
        runCatching { NotificationHelper.ensureChannel(this) }
        // 应用重启后检查待发队列，防止 WorkManager 调度丢失
        runCatching { PendingScheduler.scheduleAfter(this, 3_000L) }
        // 进程被拉起时尽量恢复兜底监听；后台启动前台服务受限时由 start() 内部捕获
        runCatching { SmsObserverService.start(this) }
        runCatching {
            if (!StatusDiagnostics.miuiNotificationSmsAllowed(this) ||
                !StatusDiagnostics.miuiAutoStartAllowed(this)
            ) NotificationHelper.notifyPermissionReset(this)
            else NotificationHelper.cancelPermissionReset(this)
        }

        // 进程存活期间监听电量变化，弥补系统 ACTION_BATTERY_LOW 在部分 Rom 上不触发的问题
        batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (level >= 0 && scale > 0) {
                    runCatching { DeviceEventMonitor.checkBattery(context, level * 100 / scale) }
                }
            }
        }
        runCatching {
            registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }

        // 补查最近 24 小时未接来电；通话记录变化时由 ContentObserver 实时补查
        runCatching { callObserver = MissedCallWatcher.registerObserver(this) }
        runCatching { MissedCallWatcher.check(this) }
    }
}
