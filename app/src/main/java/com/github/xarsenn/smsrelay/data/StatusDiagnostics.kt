package com.github.xarsenn.smsrelay.data

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import androidx.core.content.ContextCompat

enum class StatusAction {
    SMS_PERMISSION, NOTIFICATION_PERMISSION, CALL_LOG_PERMISSION, BATTERY_OPTIMIZATION, EXACT_ALARM,
    MIUI_NOTIFICATION_SMS, MIUI_AUTO_START
}

data class StatusCheck(
    val title: String,
    val ok: Boolean,
    val detail: String,
    val action: StatusAction? = null
)

/** 一键自检：找出国产 Rom / 系统权限导致的转发失效原因 */
object StatusDiagnostics {
    fun exactAlarmGranted(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true

    /**
     * 读取 MIUI 自定义 appop；非 MIUI 设备或无该 op 时返回 null。
     * 仅 MODE_ALLOWED(0) / MODE_DEFAULT(3) 视为完全允许；MODE_FOREGROUND(4) 等
     * 表示「仅前台允许 / 后台受限」，后台短信广播仍可能被系统丢弃。
     */
    private fun miuiOpMode(context: Context, code: Int): Int? = runCatching {
        val ops = context.getSystemService(Context.APP_OPS_SERVICE) ?: return null
        val check = ops.javaClass.getMethod(
            "checkOperation", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java
        )
        check.invoke(ops, code, Process.myUid(), context.packageName) as? Int
    }.getOrNull()

    private fun miuiOpAllowed(context: Context, code: Int): Boolean {
        val mode = miuiOpMode(context, code) ?: return true
        return mode == 0 || mode == 3
    }

    private fun miuiOpDetail(context: Context, code: Int, allowedText: String, hint: String): Pair<Boolean, String> {
        val mode = miuiOpMode(context, code)
        if (mode == null || mode == 0 || mode == 3) return true to allowedText
        val restricted = if (mode == 4) "可能受限（仅前台允许，后台广播可能被拦截）" else "可能受限（appop mode=$mode）"
        return false to "$restricted，$hint"
    }

    /** OP_READ_NOTIFICATION_SMS(10018)：MIUI 对验证码/服务号短信的额外检查 */
    fun miuiNotificationSmsAllowed(context: Context): Boolean = miuiOpAllowed(context, 10018)

    /** OP_AUTO_START(10008)：MIUI 禁止广播拉起未运行进程时会直接丢弃短信 */
    fun miuiAutoStartAllowed(context: Context): Boolean = miuiOpAllowed(context, 10008)

    fun collect(
        context: Context,
        pendingCount: Int,
        targetCount: Int,
        boundRuleCount: Int
    ): List<StatusCheck> {
        val checks = mutableListOf<StatusCheck>()
        val smsOk = ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) ==
            PackageManager.PERMISSION_GRANTED
        checks += StatusCheck(
            "短信接收权限", smsOk,
            if (smsOk) "已授予，可以监听短信广播" else "未授予，无法接收短信",
            if (smsOk) null else StatusAction.SMS_PERMISSION
        )

        val (miuiSmsOk, miuiSmsDetail) = miuiOpDetail(
            context, 10018,
            "验证码/服务号短信可正常接收",
            "验证码短信可能被 MIUI 拦截，请在应用权限中开启「通知类短信」"
        )
        checks += StatusCheck(
            "MIUI 通知类短信", miuiSmsOk, miuiSmsDetail,
            if (miuiSmsOk) null else StatusAction.MIUI_NOTIFICATION_SMS
        )

        val (miuiAutoStartOk, miuiAutoDetail) = miuiOpDetail(
            context, 10008,
            "后台未运行时也能被短信广播拉起",
            "应用未在后台时短信广播可能被系统丢弃，请开启「自启动」"
        )
        checks += StatusCheck(
            "MIUI 自启动", miuiAutoStartOk, miuiAutoDetail,
            if (miuiAutoStartOk) null else StatusAction.MIUI_AUTO_START
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val notifOk = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            checks += StatusCheck(
                "通知权限", notifOk,
                if (notifOk) "失败提醒与一键重发可正常弹出" else "未授予，转发失败时不会有通知",
                if (notifOk) null else StatusAction.NOTIFICATION_PERMISSION
            )
        }

        if (Preferences(context).forwardMissedCalls) {
            val callOk = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) ==
                PackageManager.PERMISSION_GRANTED
            checks += StatusCheck(
                "通话记录权限", callOk,
                if (callOk) "已授予，可以转发未接来电" else "未授予，未接来电转发不会生效",
                if (callOk) null else StatusAction.CALL_LOG_PERMISSION
            )
        }

        val power = context.getSystemService(PowerManager::class.java)
        val batteryOk = power == null || power.isIgnoringBatteryOptimizations(context.packageName)
        checks += StatusCheck(
            "电池优化白名单", batteryOk,
            if (batteryOk) "已忽略电池优化" else "未加入白名单，后台广播/闹钟可能被拦截",
            if (batteryOk) null else StatusAction.BATTERY_OPTIMIZATION
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmOk = exactAlarmGranted(context)
            checks += StatusCheck(
                "精确闹钟权限", alarmOk,
                if (alarmOk) "免打扰结束后可准时补发" else "未授予，免打扰补发可能被系统延迟",
                if (alarmOk) null else StatusAction.EXACT_ALARM
            )
        }

        checks += StatusCheck(
            "转发通道", targetCount > 0,
            if (targetCount > 0) "已配置 $targetCount 个通道" else "尚未配置任何通道，请先到「通道」页添加"
        )
        checks += StatusCheck(
            "规则绑定", boundRuleCount > 0,
            if (boundRuleCount > 0) "有 $boundRuleCount 条启用规则已绑定通道" else "没有启用规则绑定可用通道，请到「规则」页勾选"
        )
        checks += StatusCheck(
            "待发队列", pendingCount == 0,
            if (pendingCount == 0) "无待补发短信" else "有 $pendingCount 条短信等待补发（免打扰或暂态失败）"
        )
        return checks
    }
}
