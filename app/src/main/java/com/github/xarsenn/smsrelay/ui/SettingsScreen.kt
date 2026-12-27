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
    onStatusAction: (StatusAction) -> Unit,
    onCheckStatus: ((List<StatusCheck>) -> Unit) -> Unit
) {
    var master by remember { mutableStateOf(preferences.masterEnabled) }
    var includeBody by remember { mutableStateOf(preferences.includeBody) }
    var wifiOnly by remember { mutableStateOf(preferences.wifiOnly) }
    var deviceLabel by remember { mutableStateOf(preferences.deviceLabel) }
    var notifyOnFailure by remember { mutableStateOf(preferences.notifyOnFailure) }
    var quietEnabled by remember { mutableStateOf(preferences.quietEnabled) }
    var quietStart by remember { mutableStateOf(preferences.quietStart) }
    var quietEnd by remember { mutableStateOf(preferences.quietEnd) }
    var hourlyLimit by remember { mutableStateOf(preferences.hourlyLimit.toString()) }
    var dedupSeconds by remember { mutableStateOf(preferences.dedupSeconds.toString()) }
    var messageTemplate by remember { mutableStateOf(preferences.messageTemplate) }
    var whitelistEnabled by remember { mutableStateOf(preferences.whitelistEnabled) }
    var whitelistText by remember { mutableStateOf(preferences.whitelistText) }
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
                SwitchRow("总开关", "关闭后不再转发任何短信", master) { checked ->
                    master = checked
                    preferences.masterEnabled = checked
                }
                Spacer(Modifier.height(12.dp))
                SwitchRow("转发短信正文", "关闭后只转发发件人、时间和设备名", includeBody) { checked ->
                    includeBody = checked
                    preferences.includeBody = checked
                }
                Spacer(Modifier.height(12.dp))
                SwitchRow("仅 Wi-Fi 下转发", "节省移动流量，需要网络就绪", wifiOnly) { checked ->
                    wifiOnly = checked
                    preferences.wifiOnly = checked
                }
                Spacer(Modifier.height(12.dp))
                SwitchRow("转发失败通知", "通道出错时弹出通知，可到日志页重发", notifyOnFailure) { checked ->
                    notifyOnFailure = checked
                    preferences.notifyOnFailure = checked
                }
                Spacer(Modifier.height(12.dp))
                SwitchRow("应用锁", "打开或切回应用时验证指纹 / 锁屏密码", appLock) { checked ->
                    appLock = checked
                    preferences.appLockEnabled = checked
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = deviceLabel,
                    onValueChange = {
                        deviceLabel = it
                        preferences.deviceLabel = it
                    },
                    label = { Text("设备备注（出现在转发消息中）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("免打扰与限流", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                SwitchRow("免打扰时段", "时段内暂缓转发，结束后自动补发", quietEnabled) { checked ->
                    quietEnabled = checked
                    preferences.quietEnabled = checked
                }
                if (quietEnabled) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = quietStart,
                            onValueChange = { quietStart = it; preferences.quietStart = it },
                            label = { Text("开始 HH:mm") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = quietEnd,
                            onValueChange = { quietEnd = it; preferences.quietEnd = it },
                            label = { Text("结束 HH:mm") },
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
                    label = { Text("每小时转发上限（0 = 不限）") },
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
                    label = { Text("去重时间窗口（秒，防重复投递）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("内容与过滤", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = messageTemplate,
                    onValueChange = { messageTemplate = it; preferences.messageTemplate = it },
                    label = { Text("全局消息模板") },
                    supportingText = { Text("可用变量：{sender} {body} {time} {device} {sim}") },
                    singleLine = false,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                SwitchRow("发件人白名单", "只转发包含下列关键字的发件人", whitelistEnabled) { checked ->
                    whitelistEnabled = checked
                    preferences.whitelistEnabled = checked
                }
                if (whitelistEnabled) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = whitelistText,
                        onValueChange = { whitelistText = it; preferences.whitelistText = it },
                        label = { Text("白名单关键字（每行或逗号分隔）") },
                        supportingText = { Text("如 10086、银行、快递，留空表示不限") },
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(10.dp))
                SwitchRow("验证码自动打码", "将短信中的 4~8 位验证码替换为 *，防止验证码泄露到群里", maskCode) { checked ->
                    maskCode = checked
                    preferences.maskVerificationCode = checked
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = customMaskRules,
                    onValueChange = { customMaskRules = it; preferences.customMaskRules = it },
                    label = { Text("自定义脱敏规则（每行 正则=>替换文本）") },
                    supportingText = { Text("例：\\d{17}[\\dX]=>身份证已打码") },
                    singleLine = false,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                SwitchRow("日志不保存正文", "关闭后日志只保留发件人与摘要，重发功能不可用", storeBodyInLogs.not()) { hide ->
                    storeBodyInLogs = !hide
                    preferences.storeBodyInLogs = !hide
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = logRetentionDays,
                    onValueChange = {
                        logRetentionDays = it
                        it.toIntOrNull()?.let { n -> preferences.logRetentionDays = n.coerceAtLeast(0) }
                    },
                    label = { Text("日志保留天数（0 = 不自动清理，上限 500 条）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("配置备份", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "导出的 JSON 会脱敏密码、机器人密钥、Webhook URL 中的 key/token 参数及认证请求头；导入同名通道时会保留本机原有密钥。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onExportConfig, modifier = Modifier.weight(1f)) {
                        Text("导出配置")
                    }
                    OutlinedButton(onClick = { showImport = true }, modifier = Modifier.weight(1f)) {
                        Text("导入配置")
                    }
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("运行状态自检", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Button(onClick = { onCheckStatus { statusChecks = it } }, modifier = Modifier.fillMaxWidth()) {
                    Text("立即检查转发链路")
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
                            TextButton(onClick = { onStatusAction(item.action) }) { Text("去设置") }
                        }
                    }
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("权限与保活", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    if (smsPermissionGranted) "短信读取权限：已授予" else "短信读取权限：未授予，无法接收短信",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (!smsPermissionGranted) {
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = onRequestSmsPermission) { Text("授予短信权限") }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "国产 Rom 的省电策略可能拦截后台广播，建议将本应用加入电池优化白名单，并允许后台运行与自启动。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Button(onClick = onRequestBatteryOptimization) { Text("申请忽略电池优化") }
            }
        }

        Text(
            "隐私说明：短信内容仅在本地处理并发送到你自己配置的邮箱 / 群机器人，不经过任何第三方中转服务器。SMTP 密码与机器人密钥使用 Android Keystore (AES-256-GCM) 加密后保存在本机。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    if (showImport) {
        AlertDialog(
            onDismissRequest = { showImport = false },
            title = { Text("导入配置") },
            text = {
                OutlinedTextField(
                    value = importText,
                    onValueChange = { importText = it },
                    label = { Text("粘贴导出的 JSON 配置") },
                    singleLine = false,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onImportConfig(importText)
                    importText = ""
                    showImport = false
                }) { Text("导入") }
            },
            dismissButton = { TextButton(onClick = { showImport = false }) { Text("取消") } }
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
