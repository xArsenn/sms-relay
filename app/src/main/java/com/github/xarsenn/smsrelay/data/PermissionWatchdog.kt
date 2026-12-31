package com.github.xarsenn.smsrelay.data

import android.content.Context
import android.util.Log
import com.github.xarsenn.smsrelay.forwarder.NotificationHelper

/**
 * MIUI 特殊权限（10018 通知类短信 / 10008 自启动）周期自检。
 *
 * 背景：MIUI 会在任意时刻（覆盖安装、系统更新、安全中心策略等，即使应用不升级）
 * 把这两个 appop 重置为 ignore，导致验证码短信既不投广播也读不到库，转发静默失效。
 * 原有检查只挂在应用启动 / 打开界面两处；应用常驻后台时权限中途被重置则永远无法感知。
 *
 * v2.3.0 起由 30 秒定时扫描驱动本看门狗：状态一翻转立即提醒，恢复后自动撤通知。
 */
object PermissionWatchdog {
    private const val TAG = "SmsRelayWatchdog"

    /** 状态翻转判定（可单测）：只在「允许 → 受限」提醒，「受限 → 允许」撤通知 */
    fun transition(prev: Boolean?, current: Boolean): WatchdogAction = when {
        prev == current -> WatchdogAction.NONE
        current -> WatchdogAction.CLEAR
        else -> WatchdogAction.ALERT
    }

    fun check(context: Context) {
        val app = context.applicationContext
        val prefs = Preferences(app)
        // StatusDiagnostics 对非 MIUI / 查询失败返回 null 并按允许处理，此处不会误报
        val allowed = StatusDiagnostics.miuiNotificationSmsAllowed(app) &&
            StatusDiagnostics.miuiAutoStartAllowed(app)
        val prev = prefs.miuiOpsAllowed
        when (transition(prev, allowed)) {
            WatchdogAction.ALERT -> {
                Log.w(TAG, "MIUI notification-sms/autostart permission reset to restricted; alerting")
                NotificationHelper.notifyPermissionReset(app)
            }
            WatchdogAction.CLEAR -> {
                Log.i(TAG, "MIUI special permissions restored")
                NotificationHelper.cancelPermissionReset(app)
            }
            WatchdogAction.NONE -> return
        }
        prefs.miuiOpsAllowed = allowed
    }
}

enum class WatchdogAction { NONE, ALERT, CLEAR }
