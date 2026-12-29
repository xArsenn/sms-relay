package com.github.xarsenn.smsrelay.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.github.xarsenn.smsrelay.data.BarkConfig
import com.github.xarsenn.smsrelay.data.DingtalkConfig
import com.github.xarsenn.smsrelay.data.EmailConfig
import com.github.xarsenn.smsrelay.data.FeishuConfig
import com.github.xarsenn.smsrelay.data.GenericConfig
import com.github.xarsenn.smsrelay.data.NtfyConfig
import com.github.xarsenn.smsrelay.data.PushDeerConfig
import com.github.xarsenn.smsrelay.data.PushplusConfig
import com.github.xarsenn.smsrelay.data.ServerchanConfig
import com.github.xarsenn.smsrelay.data.TargetConfig
import com.github.xarsenn.smsrelay.data.TargetEntity
import com.github.xarsenn.smsrelay.data.TargetType
import com.github.xarsenn.smsrelay.data.TelegramConfig
import com.github.xarsenn.smsrelay.data.UrlValidator
import com.github.xarsenn.smsrelay.data.WecomAppConfig
import com.github.xarsenn.smsrelay.data.WecomConfig

@Composable
fun TargetsScreen(
    targets: List<TargetEntity>,
    decryptError: Boolean = false,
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
            }) { Text(tr("新建通道", "New target")) }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (decryptError) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text(tr("部分通道密钥无法解密", "Some channel secrets cannot be decrypted"), style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                tr("本机加密密钥已变化（常见于换机恢复或系统重置）。请点击对应通道的「编辑」，重新填入密码或机器人密钥并保存。", "The local encryption key changed (common after a device restore or reset). Tap Edit on the affected channel and re-enter its password or bot secret."),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            items(targets, key = { it.id }) { target ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(target.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    I18n.label(TargetType.labels, TargetType.labelsEn, target.type),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = target.enabled, onCheckedChange = {
                                onSave(target.copy(enabled = it))
                            })
                        }
                        if (target.template.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(tr("独立消息模板", "Channel-specific template"), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary)
                        }
                        Spacer(Modifier.height(8.dp))
                        Row {
                            TextButton(onClick = { onTest(target) }) { Text(tr("发送测试", "Test")) }
                            TextButton(onClick = {
                                editing = target
                                showEditor = true
                            }) { Text(tr("编辑", "Edit")) }
                            TextButton(onClick = { onDelete(target) }) { Text(tr("删除", "Delete")) }
                        }
                    }
                }
            }
            if (targets.isEmpty()) {
                item {
                    Text(
                        tr("还没有转发通道。点击右下角按钮，添加邮箱、企微群机器人/应用消息、钉钉/飞书群机器人、自定义 Webhook、ntfy、Telegram、Server 酱、PushPlus、Bark 或 PushDeer。", "No channels yet. Tap the button below to add email, WeCom bot/app, DingTalk or Feishu bot, custom Webhook, ntfy, Telegram, ServerChan, PushPlus, Bark or PushDeer."),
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
    if (target == null) return mapOf("smtpPort" to "465", "security" to "SSL", "serverUrl" to "https://ntfy.sh")
    return when (val c = TargetConfig.fromJson(target.type, target.configJson)) {
        is EmailConfig -> mapOf(
            "smtpHost" to c.smtpHost, "smtpPort" to c.smtpPort.toString(),
            "security" to c.security, "username" to c.username, "password" to c.password,
            "from" to c.from, "to" to c.to, "subject" to c.subject
        )
        is WecomConfig -> mapOf("webhookUrl" to c.webhookUrl)
        is WecomAppConfig -> mapOf(
            "corpId" to c.corpId, "secret" to c.secret, "agentId" to c.agentId, "toUser" to c.toUser
        )
        is DingtalkConfig -> mapOf("webhookUrl" to c.webhookUrl, "secret" to c.secret)
        is FeishuConfig -> mapOf("webhookUrl" to c.webhookUrl, "secret" to c.secret)
        is GenericConfig -> mapOf(
            "webhookUrl" to c.webhookUrl, "headers" to c.headers,
            "payloadTemplate" to c.payloadTemplate, "method" to c.method
        )
        is NtfyConfig -> mapOf("serverUrl" to c.serverUrl, "topic" to c.topic, "token" to c.token)
        is TelegramConfig -> mapOf("botToken" to c.botToken, "chatId" to c.chatId)
        is ServerchanConfig -> mapOf("sendKey" to c.sendKey)
        is PushplusConfig -> mapOf("token" to c.token, "topic" to c.topic)
        is BarkConfig -> mapOf(
            "serverUrl" to c.serverUrl, "deviceKey" to c.deviceKey, "title" to c.title,
            "sound" to c.sound, "icon" to c.icon, "group" to c.group,
            "isArchive" to if (c.isArchive) "1" else "0"
        )
        is PushDeerConfig -> mapOf("serverUrl" to c.serverUrl, "pushKey" to c.pushKey)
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
    var template by remember { mutableStateOf(initial?.template ?: "") }

    @Composable
    fun field(key: String, label: String, password: Boolean = false, singleLine: Boolean = true) {
        OutlinedTextField(
            value = fields[key].orEmpty(),
            onValueChange = { fields = fields + (key to it) },
            label = { Text(label) },
            singleLine = singleLine,
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
    }

    val url = fields["webhookUrl"].orEmpty().trim()
    val serverUrl = fields["serverUrl"].orEmpty().trim()
    val valid = when (type) {
        TargetType.EMAIL -> fields["smtpHost"].orBlank() && fields["to"].orBlank() &&
            UrlValidator.validPort(fields["smtpPort"]) != null
        TargetType.GENERIC -> UrlValidator.isHttpUrl(url)
        TargetType.NTFY -> UrlValidator.isHttpUrl(serverUrl) &&
            fields["topic"].orBlank()
        TargetType.TELEGRAM -> fields["botToken"].orBlank() && fields["chatId"].orBlank()
        TargetType.SERVERCHAN -> fields["sendKey"].orBlank()
        TargetType.PUSHPLUS -> fields["token"].orBlank()
        TargetType.BARK -> UrlValidator.isHttpUrl(serverUrl) && fields["deviceKey"].orBlank()
        TargetType.WECOM_APP -> fields["corpId"].orBlank() && fields["secret"].orBlank() &&
            fields["agentId"].orBlank()
        TargetType.PUSHDEER -> UrlValidator.isHttpUrl(serverUrl) &&
            fields["pushKey"].orBlank()
        else -> UrlValidator.isHttpUrl(url) && url.startsWith("https://")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) tr("新建转发通道", "New target") else tr("编辑转发通道", "Edit target")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text(tr("通道名称", "Channel name")) }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TargetType.all.forEach { t ->
                        FilterChip(
                            selected = type == t,
                            onClick = {
                                type = t
                                fields = when (t) {
                                    TargetType.EMAIL -> mapOf("smtpPort" to "465", "security" to "SSL")
                                    TargetType.NTFY -> mapOf("serverUrl" to "https://ntfy.sh")
                                    TargetType.BARK -> mapOf(
                                        "serverUrl" to "https://api.day.app",
                                        "group" to "SmsRelay"
                                    )
                                    TargetType.PUSHDEER -> mapOf("serverUrl" to "https://api2.pushdeer.com")
                                    TargetType.GENERIC -> mapOf("method" to "POST")
                                    else -> fields.filterKeys { it == "webhookUrl" }
                                }
                            },
                            label = { Text(I18n.label(TargetType.labels, TargetType.labelsEn, t)) }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                when (type) {
                    TargetType.EMAIL -> {
                        field("smtpHost", tr("SMTP 服务器（如 smtp.qq.com）", "SMTP server (e.g. smtp.qq.com)"))
                        field("smtpPort", tr("端口（SSL 465 / STARTTLS 587）", "Port (SSL 465 / STARTTLS 587)"))
                        Text(tr("加密方式：", "Encryption:"), style = MaterialTheme.typography.labelMedium)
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
                        field("username", tr("账号（邮箱地址）", "Account (email address)"))
                        field("password", tr("密码或授权码", "Password or app-specific password"), password = true)
                        field("from", tr("发件人邮箱（留空同账号）", "From address (blank = account)"))
                        field("to", tr("收件人邮箱（多个用逗号分隔）", "Recipients (comma-separated)"))
                        field("subject", tr("自定义邮件主题（留空=短信转发：{sender}）", "Custom subject (blank = SMS from {sender})"))
                    }
                    TargetType.WECOM -> field("webhookUrl", tr("企业微信机器人 Webhook URL", "WeCom bot Webhook URL"))
                    TargetType.WECOM_APP -> {
                        field("corpId", tr("企业 ID（CorpID）", "Corp ID (CorpID)"))
                        field("secret", tr("应用 Secret", "App Secret"), password = true)
                        field("agentId", tr("应用 AgentID", "App AgentID"))
                        field("toUser", tr("接收成员（默认 @all，多个用 | 分隔）", "Recipients (default @all, separate with |)"))
                    }
                    TargetType.DINGTALK -> {
                        field("webhookUrl", tr("钉钉机器人 Webhook URL", "DingTalk bot Webhook URL"))
                        field("secret", tr("加签密钥（未开启加签可留空）", "Signing secret (leave blank if signing is off)"))
                    }
                    TargetType.FEISHU -> {
                        field("webhookUrl", tr("飞书机器人 Webhook URL", "Feishu bot Webhook URL"))
                        field("secret", tr("签名密钥（未开启签名可留空）", "Signing secret (leave blank if signing is off)"))
                    }
                    TargetType.GENERIC -> {
                        field("webhookUrl", "Webhook URL")
                        Text(tr("请求方式：", "Method:"), style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("POST", "GET").forEach { m ->
                                FilterChip(
                                    selected = (fields["method"] ?: "POST") == m,
                                    onClick = { fields = fields + ("method" to m) },
                                    label = { Text(m) }
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        field("headers", tr("自定义请求头（每行 Key: Value，可留空）", "Custom headers (one Key: Value per line, optional)"), singleLine = false)
                        field("payloadTemplate", tr("自定义 JSON 请求体 / GET 查询参数（可留空，支持 {content} {sender} {body} {timestamp} {device} {sim}）", "Custom JSON body / GET params (optional; supports {content} {sender} {body} {timestamp} {device} {sim})"), singleLine = false)
                    }
                    TargetType.NTFY -> {
                        field("serverUrl", tr("ntfy 服务地址（如 https://ntfy.sh）", "ntfy server (e.g. https://ntfy.sh)"))
                        field("topic", tr("topic 名称", "Topic name"))
                        field("token", tr("访问令牌（可选）", "Access token (optional)"), password = true)
                    }
                    TargetType.TELEGRAM -> {
                        field("botToken", "Bot Token")
                        field("chatId", "Chat ID")
                    }
                    TargetType.SERVERCHAN -> field("sendKey", tr("Server 酱 SendKey", "ServerChan SendKey"))
                    TargetType.PUSHPLUS -> {
                        field("token", "PushPlus Token")
                        field("topic", tr("群组编码（可选）", "Group code (optional)"))
                    }
                    TargetType.BARK -> {
                        field("serverUrl", tr("Bark 服务地址（默认 https://api.day.app）", "Bark server (default https://api.day.app)"))
                        field("deviceKey", tr("Device Key（Bark App 中复制）", "Device Key (copy from the Bark app)"), password = true)
                        field("title", tr("通知标题（留空用默认标题）", "Notification title (blank = default)"))
                        field("sound", tr("推送音效（可选，如 bell、alarm）", "Sound (optional, e.g. bell, alarm)"))
                        field("icon", tr("通知图标 URL（可选）", "Notification icon URL (optional)"))
                        field("group", tr("通知分组（默认 SmsRelay）", "Notification group (default SmsRelay)"))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.Checkbox(
                                checked = fields["isArchive"] == "1",
                                onCheckedChange = { fields = fields + ("isArchive" to if (it) "1" else "0") }
                            )
                            Text(tr("自动归档到 Bark 历史记录", "Auto-archive in Bark history"))
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    TargetType.PUSHDEER -> {
                        field("serverUrl", tr("PushDeer 服务地址（默认 https://api2.pushdeer.com）", "PushDeer server (default https://api2.pushdeer.com)"))
                        field("pushKey", "PushDeer PushKey", password = true)
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = template, onValueChange = { template = it },
                    label = { Text(tr("通道独立模板（留空用全局模板）", "Channel template (blank = global template)")) },
                    supportingText = { Text(tr("变量：{sender} {body} {time} {device} {sim}", "Variables: {sender} {body} {time} {device} {sim}")) },
                    singleLine = false, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(checked = enabled, onCheckedChange = { enabled = it })
                    Text(tr("启用此通道", "Enable this channel"))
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
                            to = fields["to"].orEmpty().trim(),
                            subject = fields["subject"].orEmpty().trim()
                        )
                        TargetType.WECOM -> WecomConfig(url)
                        TargetType.WECOM_APP -> WecomAppConfig(
                            corpId = fields["corpId"].orEmpty().trim(),
                            secret = fields["secret"].orEmpty().trim(),
                            agentId = fields["agentId"].orEmpty().trim(),
                            toUser = fields["toUser"].orEmpty().trim().ifBlank { "@all" }
                        )
                        TargetType.DINGTALK -> DingtalkConfig(url, fields["secret"].orEmpty().trim())
                        TargetType.FEISHU -> FeishuConfig(url, fields["secret"].orEmpty().trim())
                        TargetType.GENERIC -> GenericConfig(
                            url, fields["headers"].orEmpty(), fields["payloadTemplate"].orEmpty(),
                            fields["method"] ?: "POST"
                        )
                        TargetType.NTFY -> NtfyConfig(
                            serverUrl, fields["topic"].orEmpty().trim(), fields["token"].orEmpty().trim()
                        )
                        TargetType.TELEGRAM -> TelegramConfig(
                            fields["botToken"].orEmpty().trim(), fields["chatId"].orEmpty().trim()
                        )
                        TargetType.SERVERCHAN -> ServerchanConfig(fields["sendKey"].orEmpty().trim())
                        TargetType.PUSHPLUS -> PushplusConfig(
                            fields["token"].orEmpty().trim(), fields["topic"].orEmpty().trim()
                        )
                        TargetType.BARK -> BarkConfig(
                            serverUrl = serverUrl,
                            deviceKey = fields["deviceKey"].orEmpty().trim(),
                            title = fields["title"].orEmpty().trim(),
                            sound = fields["sound"].orEmpty().trim(),
                            icon = fields["icon"].orEmpty().trim(),
                            group = fields["group"].orEmpty().trim().ifBlank { "SmsRelay" },
                            isArchive = fields["isArchive"] == "1"
                        )
                        TargetType.PUSHDEER -> PushDeerConfig(
                            serverUrl = serverUrl,
                            pushKey = fields["pushKey"].orEmpty().trim()
                        )
                        else -> WecomConfig(url)
                    }
                    onSave(
                        TargetEntity(
                            id = initial?.id ?: 0,
                            name = name.ifBlank { I18n.label(TargetType.labels, TargetType.labelsEn, type) },
                            type = type,
                            configJson = config.toJson(),
                            enabled = enabled,
                            template = template,
                            payloadTemplate = if (type == TargetType.GENERIC) fields["payloadTemplate"].orEmpty() else ""
                        )
                    )
                }
            ) { Text(tr("保存", "Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel")) } }
    )
}

private fun String?.orBlank(): Boolean = !this.isNullOrBlank()
