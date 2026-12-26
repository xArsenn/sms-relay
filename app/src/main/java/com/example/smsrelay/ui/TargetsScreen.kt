package com.example.smsrelay.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.smsrelay.data.DingtalkConfig
import com.example.smsrelay.data.EmailConfig
import com.example.smsrelay.data.FeishuConfig
import com.example.smsrelay.data.GenericConfig
import com.example.smsrelay.data.TargetConfig
import com.example.smsrelay.data.TargetEntity
import com.example.smsrelay.data.TargetType
import com.example.smsrelay.data.WecomConfig

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TargetsScreen(
    targets: List<TargetEntity>,
    onSave: (TargetEntity) -> Unit,
    onDelete: (TargetEntity) -> Unit,
    onTest: (TargetEntity) -> Unit
) {
    var editing by remember { mutableStateOf<TargetEntity?>(null) }
    var showEditor by remember { mutableStateOf(false) }

    Scaffold(
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = {
                editing = null
                showEditor = true
            }) { Text("新建通道") }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(targets, key = { it.id }) { target ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(target.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    TargetType.labels[target.type] ?: target.type,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = target.enabled, onCheckedChange = {
                                onSave(target.copy(enabled = it))
                            })
                        }
                        Spacer(Modifier.height(8.dp))
                        Row {
                            TextButton(onClick = { onTest(target) }) { Text("发送测试") }
                            TextButton(onClick = {
                                editing = target
                                showEditor = true
                            }) { Text("编辑") }
                            TextButton(onClick = { onDelete(target) }) { Text("删除") }
                        }
                    }
                }
            }
            if (targets.isEmpty()) {
                item {
                    Text(
                        "还没有转发通道。点击右下角按钮，添加邮箱或企业微信 / 钉钉 / 飞书群机器人。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (showEditor) {
        TargetEditorDialog(
            initial = editing,
            onDismiss = { showEditor = false },
            onSave = { target ->
                onSave(target)
                showEditor = false
            }
        )
    }
}

private fun fieldsFrom(target: TargetEntity?): Map<String, String> {
    if (target == null) return mapOf("smtpPort" to "465", "security" to "SSL")
    return when (val c = TargetConfig.fromJson(target.type, target.configJson)) {
        is EmailConfig -> mapOf(
            "smtpHost" to c.smtpHost, "smtpPort" to c.smtpPort.toString(),
            "security" to c.security, "username" to c.username, "password" to c.password,
            "from" to c.from, "to" to c.to
        )
        is WecomConfig -> mapOf("webhookUrl" to c.webhookUrl)
        is DingtalkConfig -> mapOf("webhookUrl" to c.webhookUrl, "secret" to c.secret)
        is FeishuConfig -> mapOf("webhookUrl" to c.webhookUrl, "secret" to c.secret)
        is GenericConfig -> mapOf("webhookUrl" to c.webhookUrl, "headers" to c.headers)
        else -> emptyMap()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TargetEditorDialog(
    initial: TargetEntity?,
    onDismiss: () -> Unit,
    onSave: (TargetEntity) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var type by remember { mutableStateOf(initial?.type ?: TargetType.WECOM) }
    var enabled by remember { mutableStateOf(initial?.enabled ?: true) }
    var fields by remember { mutableStateOf(fieldsFrom(initial)) }

    fun field(key: String, label: String, password: Boolean = false) {
        OutlinedTextField(
            value = fields[key].orEmpty(),
            onValueChange = { fields = fields + (key to it) },
            label = { Text(label) },
            singleLine = true,
            visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
    }

    val url = fields["webhookUrl"].orEmpty().trim()
    val valid = when (type) {
        TargetType.EMAIL -> fields["smtpHost"].orBlank() && fields["to"].orBlank() &&
            fields["smtpPort"].orEmpty().toIntOrNull() != null
        TargetType.GENERIC -> url.startsWith("http://") || url.startsWith("https://")
        else -> url.startsWith("https://")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新建转发通道" else "编辑转发通道") },
        text = {
            Column {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("通道名称") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TargetType.all.forEach { t ->
                        FilterChip(
                            selected = type == t,
                            onClick = {
                                type = t
                                fields = if (t == TargetType.EMAIL) mapOf("smtpPort" to "465", "security" to "SSL")
                                else mapOf("webhookUrl" to fields["webhookUrl"].orEmpty())
                            },
                            label = { Text(TargetType.labels[t] ?: t) }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                when (type) {
                    TargetType.EMAIL -> {
                        field("smtpHost", "SMTP 服务器（如 smtp.qq.com）")
                        field("smtpPort", "端口（SSL 465 / STARTTLS 587）")
                        Text("加密方式：", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("SSL", "STARTTLS", "NONE").forEach { s ->
                                FilterChip(
                                    selected = fields["security"] == s,
                                    onClick = { fields = fields + ("security" to s) },
                                    label = { Text(s) }
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        field("username", "账号（邮箱地址）")
                        field("password", "密码或授权码", password = true)
                        field("from", "发件人邮箱（留空同账号）")
                        field("to", "收件人邮箱（多个用逗号分隔）")
                    }
                    TargetType.WECOM -> field("webhookUrl", "企业微信机器人 Webhook URL")
                    TargetType.DINGTALK -> {
                        field("webhookUrl", "钉钉机器人 Webhook URL")
                        field("secret", "加签密钥（未开启加签可留空）")
                    }
                    TargetType.FEISHU -> {
                        field("webhookUrl", "飞书机器人 Webhook URL")
                        field("secret", "签名密钥（未开启签名可留空）")
                    }
                    TargetType.GENERIC -> {
                        field("webhookUrl", "Webhook URL")
                        field("headers", "自定义请求头（每行 Key: Value，可留空）")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    val config: TargetConfig = when (type) {
                        TargetType.EMAIL -> EmailConfig(
                            smtpHost = fields["smtpHost"].orEmpty().trim(),
                            smtpPort = fields["smtpPort"].orEmpty().trim().toIntOrNull() ?: 465,
                            security = fields["security"] ?: "SSL",
                            username = fields["username"].orEmpty().trim(),
                            password = fields["password"].orEmpty(),
                            from = fields["from"].orEmpty().trim(),
                            to = fields["to"].orEmpty().trim()
                        )
                        TargetType.WECOM -> WecomConfig(url)
                        TargetType.DINGTALK -> DingtalkConfig(url, fields["secret"].orEmpty().trim())
                        TargetType.FEISHU -> FeishuConfig(url, fields["secret"].orEmpty().trim())
                        TargetType.GENERIC -> GenericConfig(url, fields["headers"].orEmpty())
                        else -> WecomConfig(url)
                    }
                    onSave(
                        TargetEntity(
                            id = initial?.id ?: 0,
                            name = name.ifBlank { TargetType.labels[type] ?: "通道" },
                            type = type,
                            configJson = config.toJson(),
                            enabled = enabled
                        )
                    )
                }
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

private fun String?.orBlank(): Boolean = !this.isNullOrBlank()
