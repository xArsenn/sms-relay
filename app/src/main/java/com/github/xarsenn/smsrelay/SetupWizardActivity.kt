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
            toast("请手动关闭电池优化")
        }
    }

    private fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
            } catch (_: ActivityNotFoundException) {
                toast("请到系统设置中允许精确闹钟")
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
                    Text("欢迎使用短信转发器", style = MaterialTheme.typography.headlineSmall)
                    LinearProgressIndicator(
                        progress = { (step + 1) / 4f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("第 ${step + 1} / 4 步", style = MaterialTheme.typography.bodySmall,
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
                                                name = TargetType.labels[selectedType] ?: "主通道",
                                                type = selectedType,
                                                configJson = config.toJson()
                                            )
                                        )
                                        createdTarget = TargetEntity(
                                            id = id,
                                            name = TargetType.labels[selectedType] ?: "主通道",
                                            type = selectedType,
                                            configJson = config.toJson()
                                        )
                                        busy = false
                                        step = 2
                                    }.onFailure {
                                        busy = false
                                        toast("保存通道失败：${it.message}")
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
                                        "测试消息已发送，请到目标群 / 邮箱确认收到。"
                                    }.getOrElse { "发送失败：${it.message}" }
                                    busy = false
                                }
                            }
                        )
                        3 -> BindStep(targetName = createdTarget?.name.orEmpty())
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = ::finishWizard, modifier = Modifier.weight(1f)) {
                            Text("跳过引导")
                        }
                        if (step > 0) {
                            OutlinedButton(onClick = { step-- }, modifier = Modifier.weight(1f)) {
                                Text("上一步")
                            }
                        }
                        Button(
                            onClick = {
                                when (step) {
                                    0 -> step = 1
                                    1 -> toast("请先填写必填项并保存通道")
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
                            Text(if (step == 3) "完成并开始使用" else "下一步")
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
        Text("先放行系统限制", style = MaterialTheme.typography.titleMedium)
        Text("短信转发需要系统权限与后台放行，可逐项点击授权，也可稍后在设置页补。")
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onSms, modifier = Modifier.fillMaxWidth()) { Text("1. 授予接收短信权限") }
                OutlinedButton(onClick = onNotifications, modifier = Modifier.fillMaxWidth()) { Text("2. 授予通知权限") }
                OutlinedButton(onClick = onBattery, modifier = Modifier.fillMaxWidth()) { Text("3. 忽略电池优化（国产机必做）") }
                OutlinedButton(onClick = onExactAlarm, modifier = Modifier.fillMaxWidth()) { Text("4. 允许精确闹钟（免打扰补发）") }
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
        Text("添加第一个转发通道", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            quickTypes.forEach { t ->
                FilterChip(selected = selectedType == t, onClick = { onTypeChange(t) },
                    label = { Text(TargetType.labels[t] ?: t) })
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (selectedType) {
                    TargetType.EMAIL -> {
                        WizardField("smtpHost", "SMTP 服务器（如 smtp.qq.com）", fields, onFieldChange)
                        WizardField("smtpPort", "端口（465 / 587）", fields, onFieldChange, "465")
                        WizardField("username", "账号", fields, onFieldChange)
                        WizardField("password", "密码 / 授权码", fields, onFieldChange)
                        WizardField("to", "收件人邮箱", fields, onFieldChange)
                    }
                    TargetType.NTFY -> {
                        WizardField("serverUrl", "ntfy 服务地址", fields, onFieldChange, "https://ntfy.sh")
                        WizardField("topic", "topic 名称", fields, onFieldChange)
                    }
                    TargetType.TELEGRAM -> {
                        WizardField("botToken", "Bot Token", fields, onFieldChange)
                        WizardField("chatId", "Chat ID", fields, onFieldChange)
                    }
                    TargetType.BARK -> {
                        WizardField("serverUrl", "Bark 服务地址", fields, onFieldChange, "https://api.day.app")
                        WizardField("deviceKey", "Device Key", fields, onFieldChange)
                    }
                    TargetType.SERVERCHAN -> WizardField("sendKey", "SendKey", fields, onFieldChange)
                    TargetType.PUSHPLUS -> WizardField("token", "Token", fields, onFieldChange)
                    TargetType.DINGTALK, TargetType.FEISHU -> {
                        WizardField("webhookUrl", "机器人 Webhook URL", fields, onFieldChange)
                        WizardField("secret", "加签 / 签名密钥（可选）", fields, onFieldChange)
                    }
                    else -> WizardField("webhookUrl", "机器人 Webhook URL", fields, onFieldChange)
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
                ) { Text("保存通道") }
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
        Text("验证通道是否可用", style = MaterialTheme.typography.titleMedium)
        Text("将向「${target?.name ?: "所选通道"}」发送一条测试消息，确认密钥与网络配置正确。")
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Button(onClick = onTest, enabled = target != null && !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (busy) "发送中…" else "发送测试消息")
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
        Text("最后一步：开始转发", style = MaterialTheme.typography.titleMedium)
        Text("点击「完成」后，会自动把「$targetName」绑定到默认规则「转发全部短信」。之后所有收到的短信都会转发到该通道。")
        Text(
            "提示：验证码默认自动打码；可在设置页开启白名单、免打扰时段、隐藏正文等更精细的控制。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
