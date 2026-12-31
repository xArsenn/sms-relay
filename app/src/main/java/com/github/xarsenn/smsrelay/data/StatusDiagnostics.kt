package com.github.xarsenn.smsrelay.data

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.util.Log
import androidx.core.content.ContextCompat
import com.github.xarsenn.smsrelay.ui.I18n

enum class StatusAction {
    SMS_PERMISSION, NOTIFICATION_PERMISSION, CALL_LOG_PERMISSION, BATTERY_OPTIMIZATION, EXACT_ALARM,
    MIUI_NOTIFICATION_SMS, MIUI_AUTO_START, READ_SMS_PERMISSION
}

data class StatusCheck(
    val title: String,
    val ok: Boolean,
    val detail: String,
    val action: StatusAction? = null
)

/** 一键自检：找出国产 Rom / 系统权限导致的转发失效原因 */
object StatusDiagnostics {
    private const val TAG = "SmsRelayStatus"

    fun exactAlarmGranted(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true

    /**
     * 读取 MIUI 自定义 appop；非 MIUI 设备或无该 op 时返回 null。
     * 仅 MODE_ALLOWED(0) / MODE_DEFAULT(3) 视为完全允许；MODE_FOREGROUND(4) 等
     * 表示「仅前台允许 / 后台受限」，后台短信广播仍可能被系统丢弃。
     *
     * AppOpsManager 没有 checkOperation 方法（那是 IAppOpsService 的），旧版反射必然
     * NoSuchMethodException 后静默按「允许」处理。这里按各 Android 版本实际存在的
     * 方法签名逐个尝试：int 签名优先，MIUI op 字符串名（如 "MIUIOP"）兜底。
     */
    private fun miuiOpMode(context: Context, code: Int): Int? {
        val ops = context.getSystemService(Context.APP_OPS_SERVICE) ?: return null
        val uid = Process.myUid()
        val pkg = context.packageName
        val candidates = listOf(
            Triple("checkOpNoThrow", arrayOf(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java), arrayOf(code, uid, pkg)),
            Triple("checkOp", arrayOf(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java), arrayOf(code, uid, pkg)),
            Triple("unsafeCheckOpNoThrow", arrayOf(String::class.java, Int::class.javaPrimitiveType, String::class.java), arrayOf("MIUIOP", uid, pkg)),
            Triple("checkOpNoThrow", arrayOf(String::class.java, Int::class.javaPrimitiveType, String::class.java), arrayOf("MIUIOP", uid, pkg))
        )
        for ((name, types, args) in candidates) {
            val result = runCatching {
                val method = ops.javaClass.getMethod(name, *types)
                method.invoke(ops, *args) as? Int
            }.onFailure {
                Log.d(TAG, "appop probe $name(${types.joinToString()}) unavailable: ${it.javaClass.simpleName}")
            }.getOrNull()
            if (result != null) {
                Log.d(TAG, "appop $code mode=$result via $name")
                return result
            }
        }
        Log.w(TAG, "no usable AppOpsManager check method found; treating op $code as unknown")
        return null
    }

    private fun miuiOpAllowed(context: Context, code: Int): Boolean {
        val mode = miuiOpMode(context, code) ?: return true
        return mode == 0 || mode == 3
    }

    private fun miuiOpDetail(context: Context, code: Int, allowedText: String, hint: String): Pair<Boolean, String> {
        val mode = miuiOpMode(context, code)
        if (mode == null || mode == 0 || mode == 3) return true to allowedText
        val restricted = if (mode == 4) {
            I18n.t("可能受限（仅前台允许，后台广播可能被拦截）", "Possibly restricted (foreground only; background broadcasts may be dropped)")
        } else {
            I18n.t("可能受限（appop mode=$mode）", "Possibly restricted (appop mode=$mode)")
        }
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
            I18n.t("短信接收权限", "SMS permission"), smsOk,
            if (smsOk) I18n.t("已授予，可以监听短信广播", "Granted; SMS broadcasts can be received")
            else I18n.t("未授予，无法接收短信", "Not granted; incoming SMS cannot be received"),
            if (smsOk) null else StatusAction.SMS_PERMISSION
        )

        val (miuiSmsOk, miuiSmsDetail) = miuiOpDetail(
            context, 10018,
            I18n.t("验证码/服务号短信可正常接收", "Verification and service SMS can be received"),
            I18n.t("验证码短信可能被 MIUI 拦截，请在应用权限中开启「通知类短信」",
                "MIUI may block OTP SMS; enable Notification SMS in app permissions")
        )
        checks += StatusCheck(
            I18n.t("MIUI 通知类短信", "MIUI notification SMS"), miuiSmsOk, miuiSmsDetail,
            if (miuiSmsOk) null else StatusAction.MIUI_NOTIFICATION_SMS
        )

        val (miuiAutoStartOk, miuiAutoDetail) = miuiOpDetail(
            context, 10008,
            I18n.t("后台未运行时也能被短信广播拉起", "SMS broadcasts can wake the app when it is not running"),
            I18n.t("应用未在后台时短信广播可能被系统丢弃，请开启「自启动」",
                "The system may drop SMS broadcasts; enable Autostart")
        )
        checks += StatusCheck(
            I18n.t("MIUI 自启动", "MIUI autostart"), miuiAutoStartOk, miuiAutoDetail,
            if (miuiAutoStartOk) null else StatusAction.MIUI_AUTO_START
        )

        if (Preferences(context).observerFallbackEnabled) {
            val readSmsOk = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) ==
                PackageManager.PERMISSION_GRANTED
            checks += StatusCheck(
                I18n.t("短信兜底采集", "SMS fallback capture"), readSmsOk,
                if (readSmsOk) I18n.t("已授予读取短信，广播被拦截时仍可转发",
                    "READ_SMS granted; forwarding survives blocked broadcasts")
                else I18n.t("未授予读取短信权限，兜底监听不会启动",
                    "READ_SMS not granted; the fallback watcher cannot start"),
                if (readSmsOk) null else StatusAction.READ_SMS_PERMISSION
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val notifOk = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            checks += StatusCheck(
                I18n.t("通知权限", "Notification permission"), notifOk,
                if (notifOk) I18n.t("失败提醒与一键重发可正常弹出", "Failure alerts and one-tap resend can be shown")
                else I18n.t("未授予，转发失败时不会有通知", "Not granted; no failure notifications will appear"),
                if (notifOk) null else StatusAction.NOTIFICATION_PERMISSION
            )
        }

        if (Preferences(context).forwardMissedCalls) {
            val callOk = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) ==
                PackageManager.PERMISSION_GRANTED
            checks += StatusCheck(
                I18n.t("通话记录权限", "Call log permission"), callOk,
                if (callOk) I18n.t("已授予，可以转发未接来电", "Granted; missed calls can be forwarded")
                else I18n.t("未授予，未接来电转发不会生效", "Not granted; missed-call forwarding is disabled"),
                if (callOk) null else StatusAction.CALL_LOG_PERMISSION
            )
        }

        val power = context.getSystemService(PowerManager::class.java)
        val batteryOk = power == null || power.isIgnoringBatteryOptimizations(context.packageName)
        checks += StatusCheck(
            I18n.t("电池优化白名单", "Battery optimization"), batteryOk,
            if (batteryOk) I18n.t("已忽略电池优化", "Battery optimization is ignored")
            else I18n.t("未加入白名单，后台广播/闹钟可能被拦截", "Not whitelisted; background broadcasts/alarms may be blocked"),
            if (batteryOk) null else StatusAction.BATTERY_OPTIMIZATION
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmOk = exactAlarmGranted(context)
            checks += StatusCheck(
                I18n.t("精确闹钟权限", "Exact alarm permission"), alarmOk,
                if (alarmOk) I18n.t("免打扰结束后可准时补发", "Quiet-hours catch-up will run on time")
                else I18n.t("未授予，免打扰补发可能被系统延迟", "Not granted; quiet-hours catch-up may be delayed"),
                if (alarmOk) null else StatusAction.EXACT_ALARM
            )
        }

        checks += StatusCheck(
            I18n.t("转发通道", "Forwarding channels"), targetCount > 0,
            if (targetCount > 0) I18n.t("已配置 $targetCount 个通道", "$targetCount channels configured")
            else I18n.t("尚未配置任何通道，请先到「通道」页添加", "No channels yet; add one on the Channels tab")
        )
        checks += StatusCheck(
            I18n.t("规则绑定", "Rule bindings"), boundRuleCount > 0,
            if (boundRuleCount > 0) I18n.t("有 $boundRuleCount 条启用规则已绑定通道", "$boundRuleCount enabled rules are bound to channels")
            else I18n.t("没有启用规则绑定可用通道，请到「规则」页勾选", "No enabled rule has usable channels; check the Rules tab")
        )
        checks += StatusCheck(
            I18n.t("待发队列", "Pending queue"), pendingCount == 0,
            if (pendingCount == 0) I18n.t("无待补发短信", "No messages waiting")
            else I18n.t("有 $pendingCount 条短信等待补发（免打扰或暂态失败）", "$pendingCount messages waiting (quiet hours or temporary failure)")
        )
        return checks
    }
}
