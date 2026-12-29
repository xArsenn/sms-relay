package com.github.xarsenn.smsrelay.forwarder

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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

    fun notifySimple(context: Context, title: String, text: String) = runCatching {
        if (!canNotify(context)) return@runCatching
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
}
