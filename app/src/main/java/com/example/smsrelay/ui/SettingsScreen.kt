package com.example.smsrelay.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.smsrelay.data.Preferences

@Composable
fun SettingsScreen(
    preferences: Preferences,
    smsPermissionGranted: Boolean,
    onRequestSmsPermission: () -> Unit,
    onRequestBatteryOptimization: () -> Unit
) {
    var master by remember { mutableStateOf(preferences.masterEnabled) }
    var includeBody by remember { mutableStateOf(preferences.includeBody) }
    var wifiOnly by remember { mutableStateOf(preferences.wifiOnly) }
    var deviceLabel by remember { mutableStateOf(preferences.deviceLabel) }

    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)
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
            "隐私说明：短信内容仅在本地处理并发送到你自己配置的邮箱 / 群机器人，不经过任何第三方中转服务器。SMTP 密码与机器人密钥保存在本机 SharedPreferences 中。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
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
