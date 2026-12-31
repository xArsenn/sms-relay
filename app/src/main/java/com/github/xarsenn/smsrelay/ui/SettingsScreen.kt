package com.github.xarsenn.smsrelay.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.xarsenn.smsrelay.BuildConfig
import com.github.xarsenn.smsrelay.data.Preferences
import com.github.xarsenn.smsrelay.data.StatusAction
import com.github.xarsenn.smsrelay.data.StatusCheck

@Composable
fun SettingsScreen(
    preferences: Preferences,
    smsPermissionGranted: Boolean,
    onRequestSmsPermission: () -> Unit,
    onRequestBatteryOptimization: () -> Unit,
    onExportConfig: () -> Unit,
    onImportConfig: (String) -> Unit,
    onSaveConfigToFile: () -> Unit = {},
    onLoadConfigFromFile: () -> Unit = {},
    onStatusAction: (StatusAction) -> Unit,
    onCheckStatus: ((List<StatusCheck>) -> Unit) -> Unit,
    onAppearanceChanged: () -> Unit,
    onCopyCrashLog: () -> Unit = {},
    updateBusy: Boolean = false,
    updateMessage: String = "",
    updateReady: Boolean = false,
    onCheckUpdate: () -> Unit = {},
    onInstallUpdate: () -> Unit = {},
    onToggleObserverFallback: (Boolean) -> Unit = {}
) {
    var master by remember { mutableStateOf(preferences.masterEnabled) }
    var includeBody by remember { mutableStateOf(preferences.includeBody) }
    var wifiOnly by remember { mutableStateOf(preferences.wifiOnly) }
    var allowCleartext by remember { mutableStateOf(preferences.allowCleartext) }
    var observerFallback by remember { mutableStateOf(preferences.observerFallbackEnabled) }
    var deviceLabel by remember { mutableStateOf(preferences.deviceLabel) }
    var notifyOnFailure by remember { mutableStateOf(preferences.notifyOnFailure) }
    var quietEnabled by remember { mutableStateOf(preferences.quietEnabled) }
    var quietStart by remember { mutableStateOf(preferences.quietStart) }
    var quietEnd by remember { mutableStateOf(preferences.quietEnd) }
    var hourlyLimit by remember { mutableStateOf(preferences.hourlyLimit.toString()) }
    var dedupSeconds by remember { mutableStateOf(preferences.dedupSeconds.toString()) }
    var mergeWindow by remember { mutableStateOf(preferences.mergeWindowSeconds.toString()) }
    var maxRetries by remember { mutableStateOf(preferences.maxRetries.toString()) }
    var messageTemplate by remember { mutableStateOf(preferences.messageTemplate) }
    var simSlot1Name by remember { mutableStateOf(preferences.simSlot1Name) }
    var simSlot2Name by remember { mutableStateOf(preferences.simSlot2Name) }
    var whitelistEnabled by remember { mutableStateOf(preferences.whitelistEnabled) }
    var whitelistText by remember { mutableStateOf(preferences.whitelistText) }
    var blacklistEnabled by remember { mutableStateOf(preferences.blacklistEnabled) }
    var blacklistText by remember { mutableStateOf(preferences.blacklistText) }
    var forwardMissedCalls by remember { mutableStateOf(preferences.forwardMissedCalls) }
    var lowBatteryEnabled by remember { mutableStateOf(preferences.lowBatteryEnabled) }
    var lowBatteryThreshold by remember { mutableStateOf(preferences.lowBatteryThreshold.toString()) }
    var lowBatteryCooldown by remember { mutableStateOf(preferences.lowBatteryCooldownMinutes.toString()) }
    var notifyOnBoot by remember { mutableStateOf(preferences.notifyOnBoot) }
    var language by remember { mutableStateOf(preferences.language) }
    var themeMode by remember { mutableStateOf(preferences.themeMode) }
    var maskCode by remember { mutableStateOf(preferences.maskVerificationCode) }
    var customMaskRules by remember { mutableStateOf(preferences.customMaskRules) }
    var logRetentionDays by remember { mutableStateOf(preferences.logRetentionDays.toString()) }
    var statusChecks by remember { mutableStateOf(emptyList<StatusCheck>()) }
    var storeBodyInLogs by remember { mutableStateOf(preferences.storeBodyInLogs) }
    var appLock by remember { mutableStateOf(preferences.appLockEnabled) }
    var importText by remember { mutableStateOf("") }
    var showImport by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(tr("外观与语言", "Appearance & Language"), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(tr("界面语言", "App language"), style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("SYSTEM" to tr("跟随系统", "System"), "ZH" to "中文", "EN" to "English").forEach { (value, label) ->
                        FilterChip(
                            selected = language == value,
                            onClick = {
                                language = value
                                preferences.language = value
                                onAppearanceChanged()
                            },
                            label = { Text(label) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(tr("主题模式", "Theme"), style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "SYSTEM" to tr("跟随系统", "System"),
                        "LIGHT" to tr("浅色", "Light"),
                        "DARK" to tr("深色", "Dark")
                    ).forEach { (value, label) ->
                        FilterChip(
                            selected = themeMode == value,
                            onClick = {
                                themeMode = value
                                preferences.themeMode = value
                                onAppearanceChanged()
                            },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                SwitchRow(
                    tr("总开关", "Master switch"),
                    tr("关闭后不再转发任何消息", "Disable all forwarding when off"),
                    master
                ) { checked -> master = checked; preferences.masterEnabled = checked }
                Spacer(Modifier.height(12.dp))
                SwitchRow(
                    tr("转发短信正文", "Forward message body"),
                    tr("关闭后只转发发件人、时间和设备名", "Forward sender, time and device name only"),
                    includeBody
                ) { checked -> includeBody = checked; preferences.includeBody = checked }
                Spacer(Modifier.height(12.dp))
                SwitchRow(
                    tr("仅 Wi-Fi 下转发", "Wi-Fi only"),
                    tr("节省移动流量，需要网络就绪", "Save mobile data; requires an unmetered network"),
                    wifiOnly
                ) { checked -> wifiOnly = checked; preferences.wifiOnly = checked }
                Spacer(Modifier.height(12.dp))
                SwitchRow(
                    tr("允许内网明文 HTTP", "Allow cleartext HTTP"),
                    tr("自建 / 局域网 http:// 通道需要开启；明文传输有被窃听风险，建议仅在内网使用",
                        "Required for self-hosted http:// endpoints; cleartext can be intercepted on shared networks"),
                    allowCleartext
                ) { checked -> allowCleartext = checked; preferences.allowCleartext = checked }
                Spacer(Modifier.height(12.dp))
                SwitchRow(
                    tr("转发失败通知", "Failure notification"),
                    tr("通道出错时弹出通知，可到日志页重发", "Notify on channel errors; resend from Logs"),
                    notifyOnFailure
                ) { checked -> notifyOnFailure = checked; preferences.notifyOnFailure = checked }
                Spacer(Modifier.height(12.dp))
                SwitchRow(
                    tr("应用锁", "App lock"),
                    tr("打开或切回应用时验证指纹 / 锁屏密码", "Require fingerprint or device credential on launch"),
                    appLock
                ) { checked -> appLock = checked; preferences.appLockEnabled = checked }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = deviceLabel,
                    onValueChange = { deviceLabel = it; preferences.deviceLabel = it },
                    label = { Text(tr("设备备注（出现在转发消息中）", "Device label (shown in forwarded messages)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(tr("设备事件转发", "Device event forwarding"), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                SwitchRow(
                    tr("转发未接来电", "Forward missed calls"),
                    tr("需要授予通话记录权限，自动去重", "Requires Call Log permission; duplicates are filtered"),
                    forwardMissedCalls
                ) { checked -> forwardMissedCalls = checked; preferences.forwardMissedCalls = checked }
                Spacer(Modifier.height(12.dp))
                SwitchRow(
                    tr("低电量提醒", "Low battery alert"),
                    tr("备用机电量过低时发送预警，防止失联", "Alert when the spare phone battery runs low"),
                    lowBatteryEnabled
                ) { checked -> lowBatteryEnabled = checked; preferences.lowBatteryEnabled = checked }
                if (lowBatteryEnabled) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = lowBatteryThreshold,
                            onValueChange = {
                                lowBatteryThreshold = it
                                it.toIntOrNull()?.let { n -> preferences.lowBatteryThreshold = n }
                            },
                            label = { Text(tr("阈值 % (5-90)", "Threshold % (5-90)")) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = lowBatteryCooldown,
                            onValueChange = {
                                lowBatteryCooldown = it
                                it.toIntOrNull()?.let { n -> preferences.lowBatteryCooldownMinutes = n }
                            },
                            label = { Text(tr("冷却分钟", "Cooldown (min)")) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                SwitchRow(
                    tr("开机通知", "Boot notification"),
                    tr("设备重启后发送一条恢复通知", "Send a notice after the device boots"),
                    notifyOnBoot
                ) { checked -> notifyOnBoot = checked; preferences.notifyOnBoot = checked }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(tr("免打扰与限流", "Quiet hours & rate limit"), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                SwitchRow(
                    tr("免打扰时段", "Quiet hours"),
                    tr("时段内暂缓转发，结束后自动补发", "Defer forwarding and resend after quiet hours"),
                    quietEnabled
                ) { checked -> quietEnabled = checked; preferences.quietEnabled = checked }
                if (quietEnabled) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = quietStart,
                            onValueChange = { quietStart = it; preferences.quietStart = it },
                            label = { Text(tr("开始 HH:mm", "Start HH:mm")) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = quietEnd,
                            onValueChange = { quietEnd = it; preferences.quietEnd = it },
                            label = { Text(tr("结束 HH:mm", "End HH:mm")) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = hourlyLimit,
                    onValueChange = {
                        hourlyLimit = it
                        it.toIntOrNull()?.let { n -> preferences.hourlyLimit = n.coerceAtLeast(0) }
                    },
                    label = { Text(tr("每小时转发上限（0 = 不限）", "Hourly limit (0 = unlimited)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = dedupSeconds,
                    onValueChange = {
                        dedupSeconds = it
                        it.toIntOrNull()?.let { n -> preferences.dedupSeconds = n.coerceAtLeast(1) }
                    },
                    label = { Text(tr("去重时间窗口（秒，防重复投递）", "Deduplication window (seconds)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = mergeWindow,
                    onValueChange = {
                        mergeWindow = it
                        it.toIntOrNull()?.let { n -> preferences.mergeWindowSeconds = n.coerceIn(0, 600) }
                    },
                    label = { Text(tr("同发件人合并窗口（秒，0 = 关闭）", "Same-sender merge window (sec, 0 = off)")) },
                    supportingText = { Text(tr("窗口内同一号码的多条短信合并为一条转发，避免群机器人刷屏",
                        "Messages from the same sender inside the window are forwarded as one, reducing bot spam")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = maxRetries,
                    onValueChange = {
                        maxRetries = it
                        it.toIntOrNull()?.let { n -> preferences.maxRetries = n.coerceIn(0, 10) }
                    },
                    label = { Text(tr("临时失败最大重试次数（0 = 不重试）", "Max retries on temporary failure (0 = none)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(tr("内容与过滤", "Content & filters"), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = messageTemplate,
                    onValueChange = { messageTemplate = it; preferences.messageTemplate = it },
                    label = { Text(tr("全局消息模板", "Global message template")) },
                    supportingText = { Text(tr("可用变量：{sender} {body} {time} {device} {sim} {code}",
                        "Variables: {sender} {body} {time} {device} {sim} {code}")) },
                    singleLine = false,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(onClick = {
                    messageTemplate = Preferences.DEFAULT_TEMPLATE
                    preferences.messageTemplate = Preferences.DEFAULT_TEMPLATE
                }) {
                    Text(tr("恢复默认模板（短信正文在前）", "Reset to default (SMS body first)"))
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = simSlot1Name,
                        onValueChange = { simSlot1Name = it; preferences.simSlot1Name = it },
                        label = { Text(tr("卡 1 名称", "SIM 1 name")) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = simSlot2Name,
                        onValueChange = { simSlot2Name = it; preferences.simSlot2Name = it },
                        label = { Text(tr("卡 2 名称", "SIM 2 name")) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(10.dp))
                SwitchRow(
                    tr("发件人白名单", "Sender whitelist"),
                    tr("只转发包含下列关键字的发件人", "Only forward senders containing these keywords"),
                    whitelistEnabled
                ) { checked -> whitelistEnabled = checked; preferences.whitelistEnabled = checked }
                if (whitelistEnabled) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = whitelistText,
                        onValueChange = { whitelistText = it; preferences.whitelistText = it },
                        label = { Text(tr("白名单关键字（每行或逗号分隔）", "Allowed keywords (line or comma separated)")) },
                        supportingText = { Text(tr("如 10086、银行、快递，留空表示不限",
                            "e.g. 10086, bank, courier; blank means all")) },
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(10.dp))
                SwitchRow(
                    tr("发件人黑名单", "Sender blacklist"),
                    tr("命中任意关键字直接丢弃，优先级高于白名单与规则", "Drop matching senders before rules and whitelist"),
                    blacklistEnabled
                ) { checked -> blacklistEnabled = checked; preferences.blacklistEnabled = checked }
                if (blacklistEnabled) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = blacklistText,
                        onValueChange = { blacklistText = it; preferences.blacklistText = it },
                        label = { Text(tr("黑名单关键字（每行或逗号分隔）", "Blocked keywords (line or comma separated)")) },
                        supportingText = { Text(tr("如 1069、广告、退订", "e.g. 1069, ads, unsubscribe")) },
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(10.dp))
                SwitchRow(
                    tr("验证码自动打码", "Mask verification codes"),
                    tr("将短信中的 4~8 位验证码替换为 *，防止验证码泄露到群里",
                        "Replace 4-8 digit OTPs with * before forwarding"),
                    maskCode
                ) { checked -> maskCode = checked; preferences.maskVerificationCode = checked }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = customMaskRules,
                    onValueChange = { customMaskRules = it; preferences.customMaskRules = it },
                    label = { Text(tr("自定义脱敏规则（每行 正则=>替换文本）", "Custom redaction (regex=>replacement per line)")) },
                    supportingText = { Text(tr("例：\\d{17}[\\dX]=>身份证已打码", "e.g. \\\\d{17}[\\\\dX]=>ID redacted")) },
                    singleLine = false,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                SwitchRow(
                    tr("日志不保存正文", "Do not store bodies in logs"),
                    tr("关闭后日志只保留发件人与摘要，重发功能不可用",
                        "Keep only sender and preview; disables resend"),
                    storeBodyInLogs.not()
                ) { hide -> storeBodyInLogs = !hide; preferences.storeBodyInLogs = !hide }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = logRetentionDays,
                    onValueChange = {
                        logRetentionDays = it
                        it.toIntOrNull()?.let { n -> preferences.logRetentionDays = n.coerceAtLeast(0) }
                    },
                    label = { Text(tr("日志保留天数（0 = 不自动清理，上限 500 条）",
                        "Log retention days (0 = keep all, max 500 entries)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(tr("配置备份", "Backup & restore"), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    tr(
                        "导出的 JSON 会脱敏密码、机器人密钥、Webhook URL 中的 key/token 参数及认证请求头；导入同名通道时会保留本机原有密钥。",
                        "Exported JSON redacts passwords, bot secrets, URL key/token query parameters and auth headers. Importing keeps existing local secrets for matching targets."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onExportConfig, modifier = Modifier.weight(1f)) {
                        Text(tr("导出配置", "Export"))
                    }
                    OutlinedButton(onClick = { showImport = true }, modifier = Modifier.weight(1f)) {
                        Text(tr("导入配置", "Import"))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onSaveConfigToFile, modifier = Modifier.weight(1f)) {
                        Text(tr("存为文件", "Save to file"))
                    }
                    OutlinedButton(onClick = onLoadConfigFromFile, modifier = Modifier.weight(1f)) {
                        Text(tr("从文件导入", "Load from file"))
                    }
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(tr("运行状态自检", "Diagnostics"), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onCheckStatus { statusChecks = it } }, modifier = Modifier.weight(1f)) {
                        Text(tr("立即检查转发链路", "Check forwarding chain"))
                    }
                    OutlinedButton(onClick = onCopyCrashLog, modifier = Modifier.weight(1f)) {
                        Text(tr("复制崩溃日志", "Copy crash log"))
                    }
                }
                statusChecks.forEach { item ->
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${if (item.ok) "✓" else "!"} ${item.title}",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (item.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                            Text(item.detail, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (item.action != null) {
                            TextButton(onClick = { onStatusAction(item.action) }) {
                                Text(tr("去设置", "Fix"))
                            }
                        }
                    }
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(tr("权限与保活", "Permissions & battery"), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    if (smsPermissionGranted)
                        tr("短信读取权限：已授予", "SMS permission: granted")
                    else
                        tr("短信读取权限：未授予，无法接收短信", "SMS permission: denied"),
                    style = MaterialTheme.typography.bodyMedium
                )
                if (!smsPermissionGranted) {
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = onRequestSmsPermission) { Text(tr("授予短信权限", "Grant SMS permission")) }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    tr(
                        "国产 Rom 的省电策略可能拦截后台广播，建议将本应用加入电池优化白名单，并允许后台运行与自启动。",
                        "Aggressive battery optimizers may block background broadcasts. Add this app to the battery optimization allowlist and enable auto-start."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Button(onClick = onRequestBatteryOptimization) {
                    Text(tr("申请忽略电池优化", "Ignore battery optimization"))
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(tr("广播兜底采集", "Broadcast fallback"), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                SwitchRow(
                    tr("短信内容观察者兜底", "SMS content observer fallback"),
                    tr("系统拦截短信广播时从短信库补采；需「读取短信」权限与一条可隐藏的静默常驻通知",
                        "Captures SMS from the provider when broadcasts are blocked; needs READ_SMS and one silent, hideable notification"),
                    observerFallback
                ) { checked ->
                    observerFallback = checked
                    preferences.observerFallbackEnabled = checked
                    onToggleObserverFallback(checked)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    tr("关闭后仅依赖系统短信广播；国产 ROM 重置「通知类短信」或「自启动」权限时可能漏转。",
                        "When off, forwarding relies on broadcasts only; ROM permission resets may cause missed messages."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(tr("应用更新", "App updates"), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    tr("当前版本 v${BuildConfig.VERSION_NAME}（正式版）",
                        "Current version v${BuildConfig.VERSION_NAME} (stable)"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    tr(
                        "从 GitHub 正式发布页检查并下载新版 APK，下载完成后直接覆盖安装，不会丢失已配置的规则、通道和日志。",
                        "Checks GitHub Releases for a new APK and installs it in place. Your rules, targets and logs are kept."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onCheckUpdate,
                        enabled = !updateBusy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (updateBusy) tr("处理中…", "Working…")
                            else tr("检查更新", "Check for updates")
                        )
                    }
                    if (updateReady) {
                        Button(onClick = onInstallUpdate, modifier = Modifier.weight(1f)) {
                            Text(tr("立即安装", "Install now"))
                        }
                    }
                }
                if (updateMessage.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        updateMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Text(
            tr(
                "隐私说明：短信内容仅在本地处理并发送到你自己配置的邮箱 / 群机器人，不经过任何第三方中转服务器。SMTP 密码与机器人密钥使用 Android Keystore (AES-256-GCM) 加密后保存在本机。",
                "Privacy: messages are processed locally and sent only to your configured destinations. Secrets are encrypted with Android Keystore (AES-256-GCM) on device."
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    if (showImport) {
        AlertDialog(
            onDismissRequest = { showImport = false },
            title = { Text(tr("导入配置", "Import configuration")) },
            text = {
                OutlinedTextField(
                    value = importText,
                    onValueChange = { importText = it },
                    label = { Text(tr("粘贴导出的 JSON 配置", "Paste exported JSON")) },
                    singleLine = false,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onImportConfig(importText)
                    importText = ""
                    showImport = false
                }) { Text(tr("导入", "Import")) }
            },
            dismissButton = { TextButton(onClick = { showImport = false }) { Text(tr("取消", "Cancel")) } }
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
