package com.github.xarsenn.smsrelay.worker

import android.content.Context
import com.github.xarsenn.smsrelay.data.Preferences
import com.github.xarsenn.smsrelay.ui.I18n

/** 低电量预警与开机提醒：复用统一待发队列与转发通道。 */
object DeviceEventMonitor {
    private val alertSender: String get() = I18n.t("设备提醒", "Device alert")

    fun checkBattery(context: Context, level: Int) {
        val prefs = Preferences(context)
        if (!prefs.lowBatteryEnabled || !prefs.masterEnabled) return
        if (level <= 0 || level > prefs.lowBatteryThreshold) return
        val now = System.currentTimeMillis()
        if (now - prefs.lastLowBatteryAlertAt < prefs.lowBatteryCooldownMinutes * 60_000L) return
        prefs.lastLowBatteryAlertAt = now
        EventEnqueuer.enqueue(
            context = context,
            sender = alertSender,
            body = I18n.t("低电量预警：当前电量 $level%，请及时充电以免备用机失联（${prefs.deviceLabel}）",
                "Low battery: $level%. Please charge to keep the relay online (${prefs.deviceLabel})."),
            timestamp = now,
            tag = "battery"
        )
    }

    fun notifyBoot(context: Context) {
        val prefs = Preferences(context)
        if (!prefs.notifyOnBoot || !prefs.masterEnabled) return
        val now = System.currentTimeMillis()
        if (now - prefs.lastBootNotifiedAt < 60_000L) return
        prefs.lastBootNotifiedAt = now
        EventEnqueuer.enqueue(
            context = context,
            sender = alertSender,
            body = I18n.t("设备已开机，短信转发调度已恢复（${prefs.deviceLabel}）",
                "Device booted; SMS relay scheduling restored (${prefs.deviceLabel})."),
            timestamp = now,
            tag = "boot"
        )
    }
}
