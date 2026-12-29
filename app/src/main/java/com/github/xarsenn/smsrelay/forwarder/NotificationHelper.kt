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

object NotificationHelper {
    private const val CHANNEL_ID = "sms_relay_errors"
    private const val NOTIFICATION_ID = 1001
    private const val RESULT_NOTIFICATION_ID = 1002

    fun ensureChannel(context: Context) = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return@runCatching
        val manager = context.getSystemService(NotificationManager::class.java) ?: return@runCatching
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return@runCatching
        val channel = NotificationChannel(
            CHANNEL_ID,
            "转发失败提醒",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply { description = "短信转发失败时发出提醒，点击可打开应用或一键重发" }
        manager.createNotificationChannel(channel)
    }

    private fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun flags(): Int = PendingIntent.FLAG_UPDATE_CURRENT or
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0

    fun notifyFailure(context: Context, targetName: String, sender: String, error: String, logId: Long = 0) = runCatching {
        if (!canNotify(context)) return@runCatching
        ensureChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return@runCatching
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(context, 0, intent, flags())
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle("短信转发失败：$targetName")
            .setContentText("发件人 $sender · ${error.take(120)}")
            .setStyle(NotificationCompat.BigTextStyle().bigText("发件人：$sender\n失败原因：$error"))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)

        if (logId > 0) {
            val actionIntent = Intent(context, ResendActionReceiver::class.java)
                .putExtra(ResendActionReceiver.EXTRA_LOG_ID, logId)
            val actionPi = PendingIntent.getBroadcast(context, logId.toInt(), actionIntent, flags())
            builder.addAction(R.drawable.ic_stat_notify, "重发", actionPi)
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
            .setContentText(text.take(160))
            .setContentIntent(PendingIntent.getActivity(context, 0, intent, flags()))
            .setAutoCancel(true)
            .build()
        manager.notify(RESULT_NOTIFICATION_ID, notification)
    }
}
