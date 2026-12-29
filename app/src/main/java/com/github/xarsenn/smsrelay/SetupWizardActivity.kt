package com.github.xarsenn.smsrelay

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import com.github.xarsenn.smsrelay.data.BarkConfig
import com.github.xarsenn.smsrelay.data.DingtalkConfig
import com.github.xarsenn.smsrelay.data.EmailConfig
import com.github.xarsenn.smsrelay.data.FeishuConfig
import com.github.xarsenn.smsrelay.data.NtfyConfig
import com.github.xarsenn.smsrelay.data.Preferences
import com.github.xarsenn.smsrelay.data.PushplusConfig
import com.github.xarsenn.smsrelay.data.RuleEntity
import com.github.xarsenn.smsrelay.data.ServerchanConfig
import com.github.xarsenn.smsrelay.data.SmsRelayDatabase
import com.github.xarsenn.smsrelay.data.TargetConfig
import com.github.xarsenn.smsrelay.data.TargetEntity
import com.github.xarsenn.smsrelay.data.TargetStore
import com.github.xarsenn.smsrelay.data.TargetType
import com.github.xarsenn.smsrelay.data.TelegramConfig
import com.github.xarsenn.smsrelay.data.UrlValidator
import com.github.xarsenn.smsrelay.data.WecomConfig
import com.github.xarsenn.smsrelay.forwarder.ForwardDispatcher
import com.github.xarsenn.smsrelay.ui.SmsRelayTheme
import com.github.xarsenn.smsrelay.ui.I18n
import com.github.xarsenn.smsrelay.ui.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray

/** 首次启动四步引导：权限 → 建通道 → 发测试 → 绑定规则，避免装完不会用 */
class SetupWizardActivity : ComponentActivity() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate)

    private fun finishWizard() {
        Preferences(this).wizardDone = true
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun openBatterySettings() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (_: ActivityNotFoundException) {
            toast(tr("请手动关闭电池优化", "Disable battery optimization manually"))
        }
    }

    private fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
            } catch (_: ActivityNotFoundException) {
                toast(tr("请到系统设置中允许精确闹钟", "Allow exact alarms in system settings"))
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val requestSms = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
        val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

        setContent {
            SmsRelayTheme {
                var step by remember { mutableIntStateOf(0) }
                var selectedType by remember { mutableStateOf(TargetType.WECOM) }
                var fields by remember { mutableStateOf(mapOf("smtpPort" to "465", "security" to "SSL", "serverUrl" to "https://api.day.app")) }
                var createdTarget by remember { mutableStateOf<TargetEntity?>(null) }
                var testResult by remember { mutableStateOf("") }
                var busy by remember { mutableStateOf(false) }

                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(tr("欢迎使用短信转发器", "Welcome to SMS Relay"), style = MaterialTheme.typography.headlineSmall)
                    LinearProgressIndicator(
                        progress = { (step + 1) / 4f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(tr("第 ${step + 1} / 4 步", "Step ${step + 1} / 4"), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)

                    when (step) {
                        0 -> PermissionStep(
                            onSms = { requestSms.launch(Manifest.permission.RECEIVE_SMS) },
                            onNotifications = {
                                if (Build.VERSION.SDK_INT >= 33) {
                                    requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                            onBattery = ::openBatterySettings,
                            onExactAlarm = ::openExactAlarmSettings
                        )
                        1 -> TargetStep(
                            selectedType = selectedType,
                            onTypeChange = { t ->
                                selectedType = t
                                fields = if (t == TargetType.EMAIL) mapOf("smtpPort" to "465", "security" to "SSL")
                                else if (t == TargetType.NTFY) mapOf("serverUrl" to "https://ntfy.sh")
                                else if (t == TargetType.BARK) mapOf("serverUrl" to "https://api.day.app")
                                else emptyMap()
                            },
                            fields = fields,
                            onFieldChange = { k, v -> fields = fields + (k to v) },
                            onSave = { config ->
                                busy = true
                                scope.launch {
                                    runCatching {
                                        val id = TargetStore(this@SetupWizardActivity).upsert(
                                            TargetEntity(
                                                name = I18n.label(TargetType.labels, TargetType.labelsEn, selectedType),
                                                type = selectedType,
                                                configJson = config.toJson()
                                            )
                                        )
                                        createdTarget = TargetEntity(
                                            id = id,
                                            name = I18n.label(TargetType.labels, TargetType.labelsEn, selectedType),
                                            type = selectedType,
                                            configJson = config.toJson()
                                        )
                                        busy = false
                                        step = 2
                                    }.onFailure {
                                        busy = false
                                        toast(tr("保存通道失败：${it.message}", "Could not save channel: ${it.message}"))
                                    }
                                }
                            },
                            busy = busy
                        )
                        2 -> TestStep(
                            target = createdTarget,
                            result = testResult,
                            busy = busy,
                            onTest = {
                                val target = createdTarget ?: return@TestStep
                                busy = true
                                scope.launch {
                                    testResult = runCatching {
                                        ForwardDispatcher(this@SetupWizardActivity).sendTest(target)
                                        tr("测试消息已发送，请到目标群 / 邮箱确认收到。", "Test sent. Check your group or inbox.")
                                    }.getOrElse { tr("发送失败：${it.message}", "Send failed: ${it.message}") }
                                    busy = false
                                }
                            }
                        )
                        3 -> BindStep(targetName = createdTarget?.name.orEmpty())
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = ::finishWizard, modifier = Modifier.weight(1f)) {
                            Text(tr("跳过引导", "Skip"))
                        }
                        if (step > 0) {
                            OutlinedButton(onClick = { step-- }, modifier = Modifier.weight(1f)) {
                                Text(tr("上一步", "Back"))
                            }
                        }
                        Button(
                            onClick = {
                                when (step) {
                                    0 -> step = 1
                                    1 -> toast(tr("请先填写必填项并保存通道", "Fill in the required fields and save the channel first"))
                                    2 -> step = 3
                                    3 -> {
                                        val target = createdTarget
                                        if (target != null) {
                                            scope.launch {
                                                runCatching {
                                                    val db = SmsRelayDatabase.get(this@SetupWizardActivity)
                                                    val rules = db.ruleDao().observeAll().first()
                                                    val defaultRule = rules.firstOrNull { it.name == "转发全部短信" }
                                                    val ids = (defaultRule?.targetIds() ?: emptyList()).toMutableSet()
                                                    ids.add(target.id)
                                                    if (defaultRule != null) {
                                                        db.ruleDao().upsert(defaultRule.copy(targetIdsJson = JSONArray(ids.toList()).toString()))
                                                    } else {
                                                        db.ruleDao().upsert(
                                                            RuleEntity(
                                                                name = "转发全部短信",
                                                                targetIdsJson = JSONArray(listOf(target.id)).toString()
                                                            )
                                                        )
                                                    }
                                                }
                                                finishWizard()
                                            }
                                        } else {
                                            finishWizard()
                                        }
                                    }
                                }
                            },
                            enabled = step != 1 && !busy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (step == 3) tr("完成并开始使用", "Finish and start") else tr("下一步", "Next"))
                        }
                    }
                }
            }
        }
    }

}

@Composable
private fun PermissionStep(
    onSms: () -> Unit,
    onNotifications: () -> Unit,
    onBattery: () -> Unit,
    onExactAlarm: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tr("先放行系统限制", "Allow system permissions"), style = MaterialTheme.typography.titleMedium)
        Text(tr("短信转发需要系统权限与后台放行，可逐项点击授权，也可稍后在设置页补。", "Forwarding needs system permissions and background access. Grant them here or later in Settings."))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onSms, modifier = Modifier.fillMaxWidth()) { Text(tr("1. 授予接收短信权限", "1. Grant SMS permission")) }
                OutlinedButton(onClick = onNotifications, modifier = Modifier.fillMaxWidth()) { Text(tr("2. 授予通知权限", "2. Grant notification permission")) }
                OutlinedButton(onClick = onBattery, modifier = Modifier.fillMaxWidth()) { Text(tr("3. 忽略电池优化（国产机必做）", "3. Ignore battery optimization (required on Chinese ROMs)")) }
                OutlinedButton(onClick = onExactAlarm, modifier = Modifier.fillMaxWidth()) { Text(tr("4. 允许精确闹钟（免打扰补发）", "4. Allow exact alarms (quiet-hours catch-up)")) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TargetStep(
    selectedType: String,
    onTypeChange: (String) -> Unit,
    fields: Map<String, String>,
    onFieldChange: (String, String) -> Unit,
    onSave: (TargetConfig) -> Unit,
    busy: Boolean
) {
    val quickTypes = listOf(
        TargetType.WECOM, TargetType.DINGTALK, TargetType.FEISHU,
        TargetType.EMAIL, TargetType.NTFY, TargetType.TELEGRAM,
        TargetType.BARK, TargetType.SERVERCHAN, TargetType.PUSHPLUS
    )
    val url = fields["webhookUrl"].orEmpty().trim()
    val serverUrl = fields["serverUrl"].orEmpty().trim()
    val valid = when (selectedType) {
        TargetType.EMAIL -> !fields["smtpHost"].isNullOrBlank() && !fields["to"].isNullOrBlank() &&
            UrlValidator.validPort(fields["smtpPort"] ?: "465") != null
        TargetType.GENERIC -> UrlValidator.isHttpUrl(url)
        TargetType.NTFY -> UrlValidator.isHttpUrl(serverUrl) && !fields["topic"].isNullOrBlank()
        TargetType.BARK -> UrlValidator.isHttpUrl(serverUrl) && !fields["deviceKey"].isNullOrBlank()
        TargetType.TELEGRAM -> !fields["botToken"].isNullOrBlank() && !fields["chatId"].isNullOrBlank()
        TargetType.SERVERCHAN -> !fields["sendKey"].isNullOrBlank()
        TargetType.PUSHPLUS -> !fields["token"].isNullOrBlank()
        else -> UrlValidator.isHttpUrl(url) && url.startsWith("https://")
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("添加第一个转发通道", "Add your first channel"), style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            quickTypes.forEach { t ->
                FilterChip(selected = selectedType == t, onClick = { onTypeChange(t) },
                    label = { Text(I18n.label(TargetType.labels, TargetType.labelsEn, t)) })
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (selectedType) {
                    TargetType.EMAIL -> {
                        WizardField("smtpHost", tr("SMTP 服务器（如 smtp.qq.com）", "SMTP server (e.g. smtp.qq.com)"), fields, onFieldChange)
                        WizardField("smtpPort", tr("端口（465 / 587）", "Port (465 / 587)"), fields, onFieldChange, "465")
                        WizardField("username", tr("账号", "Account"), fields, onFieldChange)
                        WizardField("password", tr("密码 / 授权码", "Password / app-specific password"), fields, onFieldChange)
                        WizardField("to", tr("收件人邮箱", "Recipient"), fields, onFieldChange)
                    }
                    TargetType.NTFY -> {
                        WizardField("serverUrl", tr("ntfy 服务地址", "ntfy server"), fields, onFieldChange, "https://ntfy.sh")
                        WizardField("topic", tr("topic 名称", "Topic name"), fields, onFieldChange)
                    }
                    TargetType.TELEGRAM -> {
                        WizardField("botToken", "Bot Token", fields, onFieldChange)
                        WizardField("chatId", "Chat ID", fields, onFieldChange)
                    }
                    TargetType.BARK -> {
                        WizardField("serverUrl", tr("Bark 服务地址", "Bark server"), fields, onFieldChange, "https://api.day.app")
                        WizardField("deviceKey", "Device Key", fields, onFieldChange)
                    }
                    TargetType.SERVERCHAN -> WizardField("sendKey", "SendKey", fields, onFieldChange)
                    TargetType.PUSHPLUS -> WizardField("token", "Token", fields, onFieldChange)
                    TargetType.DINGTALK, TargetType.FEISHU -> {
                        WizardField("webhookUrl", tr("机器人 Webhook URL", "Bot Webhook URL"), fields, onFieldChange)
                        WizardField("secret", tr("加签 / 签名密钥（可选）", "Signing secret (optional)"), fields, onFieldChange)
                    }
                    else -> WizardField("webhookUrl", tr("机器人 Webhook URL", "Bot Webhook URL"), fields, onFieldChange)
                }
                Button(
                    onClick = {
                        val config: TargetConfig = when (selectedType) {
                            TargetType.EMAIL -> EmailConfig(
                                fields["smtpHost"].orEmpty().trim(),
                                UrlValidator.validPort(fields["smtpPort"]) ?: 465,
                                fields["security"] ?: "SSL",
                                fields["username"].orEmpty().trim(),
                                fields["password"].orEmpty(),
                                "", fields["to"].orEmpty().trim()
                            )
                            TargetType.NTFY -> NtfyConfig(serverUrl.ifBlank { "https://ntfy.sh" }, fields["topic"].orEmpty().trim())
                            TargetType.TELEGRAM -> TelegramConfig(fields["botToken"].orEmpty().trim(), fields["chatId"].orEmpty().trim())
                            TargetType.BARK -> BarkConfig(serverUrl.ifBlank { "https://api.day.app" }, fields["deviceKey"].orEmpty().trim())
                            TargetType.SERVERCHAN -> ServerchanConfig(fields["sendKey"].orEmpty().trim())
                            TargetType.PUSHPLUS -> PushplusConfig(fields["token"].orEmpty().trim())
                            TargetType.DINGTALK -> DingtalkConfig(url, fields["secret"].orEmpty().trim())
                            TargetType.FEISHU -> FeishuConfig(url, fields["secret"].orEmpty().trim())
                            TargetType.GENERIC -> com.github.xarsenn.smsrelay.data.GenericConfig(url)
                            else -> WecomConfig(url)
                        }
                        onSave(config)
                    },
                    enabled = valid && !busy,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(tr("保存通道", "Save channel")) }
            }
        }
    }
}

@Composable
private fun WizardField(
    key: String,
    label: String,
    fields: Map<String, String>,
    onFieldChange: (String, String) -> Unit,
    fallback: String = ""
) {
    OutlinedTextField(
        value = fields[key] ?: fallback,
        onValueChange = { onFieldChange(key, it) },
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun TestStep(target: TargetEntity?, result: String, busy: Boolean, onTest: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tr("验证通道是否可用", "Verify the channel"), style = MaterialTheme.typography.titleMedium)
        Text(tr("将向「${target?.name ?: "所选通道"}」发送一条测试消息，确认密钥与网络配置正确。", "A test message will be sent to \"${target?.name ?: "the selected channel"}\" to verify the secret and network settings."))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Button(onClick = onTest, enabled = target != null && !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (busy) tr("发送中…", "Sending…") else tr("发送测试消息", "Send test"))
                }
                if (result.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(result, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun BindStep(targetName: String) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tr("最后一步：开始转发", "Last step: start forwarding"), style = MaterialTheme.typography.titleMedium)
        Text(tr("点击「完成」后，会自动把「$targetName」绑定到默认规则「转发全部短信」。之后所有收到的短信都会转发到该通道。", "Tapping Finish binds $targetName to the default Forward all SMS rule. Every incoming SMS will then go to that channel."))
        Text(
            tr("提示：验证码默认自动打码；可在设置页开启白名单、免打扰时段、隐藏正文等更精细的控制。", "Tip: verification codes are forwarded intact by default. Settings offers allowlists, quiet hours, hidden body and more."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
