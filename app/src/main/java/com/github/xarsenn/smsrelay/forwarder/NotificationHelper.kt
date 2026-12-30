package com.github.xarsenn.smsrelay.forwarder

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.github.xarsenn.smsrelay.MainActivity
import com.github.xarsenn.smsrelay.R
import com.github.xarsenn.smsrelay.receiver.ResendActionReceiver
import com.github.xarsenn.smsrelay.ui.I18n

object NotificationHelper {
    private const val CHANNEL_ID = "sms_relay_errors"
    private const val NOTIFICATION_ID = 1001
    private const val RESULT_NOTIFICATION_ID = 1002
    private const val FOREGROUND_CHANNEL_ID = "sms_relay_service"
    private const val RESET_NOTIFICATION_ID = 1003
    const val FOREGROUND_ID = 2001
    private val HTTP_CODE = Regex("HTTP\\s+\\d{3}")
    private val URL_PATTERN = Regex("https?://\\S+")

    fun ensureChannel(context: Context) = runCatching {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return@runCatching
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return@runCatching
        val channel = NotificationChannel(
            CHANNEL_ID,
            I18n.t("转发失败提醒", "Forwarding failures"),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = I18n.t("短信转发失败时发出提醒，点击可打开应用或一键重发",
                "Alerts when forwarding fails; tap to open the app or resend")
            lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
        }
        manager.createNotificationChannel(channel)
    }

    private fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun flags(): Int = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    /** 通知只展示简短错误摘要，绝不把服务器响应原文（可能回显短信正文或密钥）放到锁屏上 */
    private fun briefError(error: String): String {
        val code = HTTP_CODE.find(error)?.value
        if (code != null) return code
        return error.lineSequence().firstOrNull().orEmpty()
            .replace(URL_PATTERN, I18n.t("(链接)", "(link)"))
            .take(60)
    }

    fun notifyFailure(context: Context, targetName: String, sender: String, error: String, logId: Long = 0) = runCatching {
        if (!canNotify(context)) return@runCatching
        ensureChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return@runCatching
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(context, 0, intent, flags())
        val summary = briefError(error)
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(I18n.t("短信转发失败：$targetName", "Forwarding failed: $targetName"))
            .setContentText(I18n.t("发件人 $sender · $summary", "From $sender · $summary"))
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                I18n.t("发件人：$sender\n失败原因：$summary", "From: $sender\nReason: $summary")
            ))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)

        if (logId > 0) {
            val actionIntent = Intent(context, ResendActionReceiver::class.java)
                .putExtra(ResendActionReceiver.EXTRA_LOG_ID, logId)
            val actionPi = PendingIntent.getBroadcast(context, logId.toInt(), actionIntent, flags())
            builder.addAction(R.drawable.ic_stat_notify, I18n.t("重发", "Resend"), actionPi)
        }
        manager.notify(NOTIFICATION_ID, builder.build())
    }

    fun notifySimple(context: Context, title: String, text: String) = runCatching {        if (!canNotify(context)) return@runCatching
        ensureChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return@runCatching
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(title)
            .setContentText(briefError(text).take(160))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(PendingIntent.getActivity(context, 0, intent, flags()))
            .setAutoCancel(true)
            .build()
        manager.notify(RESULT_NOTIFICATION_ID, notification)
    }

    /** 前台服务专用静默渠道：可在系统通知设置里单独隐藏，不影响服务运行。 */
    fun ensureForegroundChannel(context: Context) = runCatching {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return@runCatching
        if (manager.getNotificationChannel(FOREGROUND_CHANNEL_ID) != null) return@runCatching
        val channel = NotificationChannel(
            FOREGROUND_CHANNEL_ID,
            I18n.t("后台短信监听", "Background SMS watch"),
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = I18n.t("保持短信兜底监听运行；可关闭此渠道的通知显示",
                "Keeps the SMS fallback watcher alive; hiding this channel's notifications is safe")
            lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }

    /** 前台服务常驻通知：不含任何短信内容、发件人或通道信息。 */
    fun foregroundNotification(context: Context): android.app.Notification {
        ensureForegroundChannel(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return NotificationCompat.Builder(context, FOREGROUND_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(I18n.t("短信转发器正在运行", "SMS relay is running"))
            .setContentText(I18n.t("已启用短信兜底监听", "SMS fallback watch is active"))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(PendingIntent.getActivity(context, 10, intent, flags()))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    /** ROM 重置 MIUI 特殊权限时主动提醒，点击直达应用权限设置。 */
    fun notifyPermissionReset(context: Context) = runCatching {
        if (!canNotify(context)) return@runCatching
        ensureChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return@runCatching
        val intent = Intent(
            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(I18n.t("转发权限被系统重置", "Forwarding permissions were reset"))
            .setContentText(I18n.t("点击重新允许「通知类短信」与「自启动」",
                "Tap to re-allow Notification SMS and Autostart"))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(PendingIntent.getActivity(context, 11, intent, flags()))
            .setAutoCancel(true)
            .build()
        manager.notify(RESET_NOTIFICATION_ID, notification)
    }

    fun cancelPermissionReset(context: Context) = runCatching {
        context.getSystemService(NotificationManager::class.java)?.cancel(RESET_NOTIFICATION_ID)
    }
}
