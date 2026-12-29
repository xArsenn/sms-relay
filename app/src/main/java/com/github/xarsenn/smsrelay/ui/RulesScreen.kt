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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.xarsenn.smsrelay.data.RuleEntity
import com.github.xarsenn.smsrelay.data.RuleLogic
import com.github.xarsenn.smsrelay.data.RuleMode
import com.github.xarsenn.smsrelay.data.TargetEntity
import org.json.JSONArray
import com.github.xarsenn.smsrelay.ui.I18n

private data class RulePreset(
    val name: String,
    val bodyPattern: String,
    val excludePattern: String = "",
    val groupName: String = ""
)

private val RULE_PRESETS = listOf(
    RulePreset("验证码", "(验证码|校验码|动态码|\\b\\d{6}\\b)", "退订|广告|营销", "验证码"),
    RulePreset("银行", "(银行|账户|余额|转账|扣款|消费|信用卡)", "广告|活动推荐", "金融"),
    RulePreset("物流", "(快递|物流|运单|派送|取件|菜鸟|顺丰)", "广告|评价有礼", "物流")
)

private val WEEKDAY_LABELS = listOf("一", "二", "三", "四", "五", "六", "日")
private val WEEKDAY_LABELS_EN = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

private fun weekdaysText(days: Set<Int>): String =
    if (I18n.isEnglish()) days.sorted().joinToString(", ") { WEEKDAY_LABELS_EN[it - 1] }
    else "周" + days.sorted().joinToString("") { WEEKDAY_LABELS[it - 1] }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RulesScreen(
    rules: List<RuleEntity>,
    targets: List<TargetEntity>,
    onSave: (RuleEntity) -> Unit,
    onDelete: (RuleEntity) -> Unit,
    onPreview: (String, String, String, (String) -> Unit) -> Unit,
    onSimulate: () -> Unit
) {
    var editing by remember { mutableStateOf<RuleEntity?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var showDryRun by remember { mutableStateOf(false) }

    Scaffold(
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = {
                editing = null
                showEditor = true
            }) { Text(tr("新建规则", "New rule")) }
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                OutlinedButton(onClick = { showDryRun = true }, modifier = Modifier.weight(1f)) {
                    Text(tr("规则试跑", "Dry run"))
                }
                Button(onClick = onSimulate, modifier = Modifier.weight(1f)) {
                    Text(tr("模拟测试短信", "Simulate SMS"))
                }
            }
            Text(
                tr("规则按优先级从小到大依次匹配，支持正则/包含、排除关键字、AND/OR 组合、生效时段与星期、分组管理；「命中即停」可阻止后续规则继续转发。", "Rules are matched by ascending priority: regex or substring, exclude keywords, AND/OR logic, active time window and weekdays, grouping. Stop-on-match prevents later rules from forwarding."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
            )
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(rules, key = { it.id }) { rule ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(rule.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                Switch(checked = rule.enabled, onCheckedChange = {
                                    onSave(rule.copy(enabled = it))
                                })
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                buildString {
                                    if (rule.groupName.isNotBlank()) append(tr("分组：${rule.groupName} · ", "Group: ${rule.groupName} · "))
                                    append(I18n.label(RuleMode.labels, RuleMode.labelsEn, rule.matchMode))
                                    append(tr(" · 优先级 ${rule.priority}", " · Priority ${rule.priority}"))
                                    if (rule.senderPattern.isNotBlank() && rule.bodyPattern.isNotBlank()) {
                                        append(" · ${I18n.label(RuleLogic.labels, RuleLogic.labelsEn, rule.matchLogic)}")
                                    }
                                    if (rule.simPattern.isNotBlank()) append(" · ${rule.simPattern}")
                                    if (rule.stopOnMatch) append(tr(" · 命中即停", " · Stop on match"))
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                tr("发件人：${rule.senderPattern.ifBlank { "任意" }}", "Sender: ${rule.senderPattern.ifBlank { "Any" }}"),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                tr("正文：${rule.bodyPattern.ifBlank { "任意" }}", "Body: ${rule.bodyPattern.ifBlank { "Any" }}"),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            if (rule.excludePattern.isNotBlank()) {
                                Text(
                                    tr("排除：${rule.excludePattern}", "Exclude: ${rule.excludePattern}"),
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                            val schedule = buildString {
                                if (rule.timeStart.isNotBlank() && rule.timeEnd.isNotBlank()) {
                                    append("${rule.timeStart}-${rule.timeEnd}")
                                }
                                val days = com.github.xarsenn.smsrelay.data.RuleSchedule.parseWeekdays(rule.weekdays)
                                if (days.isNotEmpty()) {
                                    if (isNotEmpty()) append(" · ")
                                    append(weekdaysText(days))
                                }
                            }
                            if (schedule.isNotBlank()) {
                                Text(tr("生效时间：$schedule", "Active: $schedule"), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            val targetNames = rule.targetIds().mapNotNull { id ->
                                targets.firstOrNull { it.id == id }?.name
                            }
                            Text(
                                tr("目标通道：${if (targetNames.isEmpty()) "未选择" else targetNames.joinToString("、")}", "Targets: ${if (targetNames.isEmpty()) "None" else targetNames.joinToString(", ")}"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(8.dp))
                            Row {
                                TextButton(onClick = {
                                    editing = rule
                                    showEditor = true
                                }) { Text(tr("编辑", "Edit")) }
                                TextButton(onClick = { onDelete(rule) }) { Text(tr("删除", "Delete")) }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDryRun) {
        DryRunDialog(onDismiss = { showDryRun = false }, onPreview = onPreview)
    }

    if (showEditor) {
        RuleEditorDialog(
            initial = editing,
            targets = targets,
            onDismiss = { showEditor = false },
            onSave = { rule ->
                onSave(rule)
                showEditor = false
            }
        )
    }
}

@Composable
private fun DryRunDialog(
    onDismiss: () -> Unit,
    onPreview: (String, String, String, (String) -> Unit) -> Unit
) {
    var sender by remember { mutableStateOf("10086") }
    var body by remember { mutableStateOf("【测试】您的验证码是 123456，请注意查收。") }
    var sim by remember { mutableStateOf("卡 1") }
    var result by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("规则试跑（不会真的发送）", "Rule dry run (no messages sent)")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(value = sender, onValueChange = { sender = it },
                    label = { Text(tr("模拟发件人", "Sender")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = body, onValueChange = { body = it },
                    label = { Text(tr("模拟正文", "Body")) }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text(tr("模拟 SIM 卡：", "SIM:"), style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("卡 1", "卡 2", "").forEach { label ->
                        FilterChip(
                            selected = sim == label,
                            onClick = { sim = label },
                            label = { Text(label.ifBlank { tr("不限", "Any") }) }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Button(onClick = { onPreview(sender, body, sim) { result = it } },
                    modifier = Modifier.fillMaxWidth()) { Text(tr("计算命中结果", "Evaluate matches")) }
                if (result.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(result, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("关闭", "Close")) } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleEditorDialog(
    initial: RuleEntity?,
    targets: List<TargetEntity>,
    onDismiss: () -> Unit,
    onSave: (RuleEntity) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var sender by remember { mutableStateOf(initial?.senderPattern ?: "") }
    var body by remember { mutableStateOf(initial?.bodyPattern ?: "") }
    var exclude by remember { mutableStateOf(initial?.excludePattern ?: "") }
    var matchLogic by remember { mutableStateOf(initial?.matchLogic ?: RuleLogic.AND) }
    var selected by remember { mutableStateOf(initial?.targetIds()?.toSet() ?: emptySet<Long>()) }
    var enabled by remember { mutableStateOf(initial?.enabled ?: true) }
    var matchMode by remember { mutableStateOf(initial?.matchMode ?: RuleMode.REGEX) }
    var priority by remember { mutableStateOf((initial?.priority ?: 100).toString()) }
    var stopOnMatch by remember { mutableStateOf(initial?.stopOnMatch ?: false) }
    var simPattern by remember { mutableStateOf(initial?.simPattern ?: "") }
    var timeStart by remember { mutableStateOf(initial?.timeStart ?: "") }
    var timeEnd by remember { mutableStateOf(initial?.timeEnd ?: "") }
    var weekdays by remember { mutableStateOf(initial?.weekdays ?: "") }
    var groupName by remember { mutableStateOf(initial?.groupName ?: "") }

    val senderInvalid = matchMode == RuleMode.REGEX && sender.isNotBlank() &&
        runCatching { Regex(sender) }.isFailure
    val bodyInvalid = matchMode == RuleMode.REGEX && body.isNotBlank() &&
        runCatching { Regex(body) }.isFailure
    val excludeInvalid = matchMode == RuleMode.REGEX && exclude.isNotBlank() &&
        runCatching { Regex(exclude) }.isFailure
    val priorityInvalid = priority.toIntOrNull() == null
    val selectedDays = com.github.xarsenn.smsrelay.data.RuleSchedule.parseWeekdays(weekdays)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) tr("新建规则", "New rule") else tr("编辑规则", "Edit rule")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(tr("一键套用模板：", "Quick presets:"), style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RULE_PRESETS.forEach { preset ->
                        FilterChip(
                            selected = body == preset.bodyPattern && groupName == preset.groupName,
                            onClick = {
                                name = preset.name
                                body = preset.bodyPattern
                                exclude = preset.excludePattern
                                groupName = preset.groupName
                                matchMode = RuleMode.REGEX
                            },
                            label = { Text(preset.name) }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text(tr("规则名称", "Rule name")) }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = groupName, onValueChange = { groupName = it },
                    label = { Text(tr("分组（可选，便于归类规则）", "Group (optional)")) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Text(tr("匹配方式：", "Match mode:"), style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(RuleMode.REGEX, RuleMode.CONTAINS).forEach { mode ->
                        FilterChip(
                            selected = matchMode == mode,
                            onClick = { matchMode = mode },
                            label = { Text(I18n.label(RuleMode.labels, RuleMode.labelsEn, mode)) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(tr("发件人与正文组合：", "Sender / body logic:"), style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(RuleLogic.AND, RuleLogic.OR).forEach { logic ->
                        FilterChip(
                            selected = matchLogic == logic,
                            onClick = { matchLogic = logic },
                            label = { Text(I18n.label(RuleLogic.labels, RuleLogic.labelsEn, logic)) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = sender, onValueChange = { sender = it },
                    label = {
                        Text(if (matchMode == RuleMode.CONTAINS) tr("发件人包含（留空=任意）", "Sender contains (blank = any)") else tr("发件人正则（留空=任意）", "Sender regex (blank = any)"))
                    },
                    supportingText = if (senderInvalid) ({ Text(tr("正则表达式不合法", "Invalid regex")) }) else null,
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = body, onValueChange = { body = it },
                    label = {
                        Text(if (matchMode == RuleMode.CONTAINS) tr("正文包含（留空=任意）", "Body contains (blank = any)") else tr("正文正则（留空=任意）", "Body regex (blank = any)"))
                    },
                    supportingText = if (bodyInvalid) ({ Text(tr("正则表达式不合法", "Invalid regex")) }) else null,
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = exclude, onValueChange = { exclude = it },
                    label = {
                        Text(if (matchMode == RuleMode.CONTAINS) tr("排除关键字（命中则不转发）", "Exclude keywords (drop on match)") else tr("排除正则（命中则不转发）", "Exclude regex (drop on match)"))
                    },
                    supportingText = if (excludeInvalid) ({ Text(tr("正则表达式不合法", "Invalid regex")) }) else null,
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = priority, onValueChange = { priority = it },
                    label = { Text(tr("优先级（数字越小越先执行）", "Priority (lower runs first)")) },
                    supportingText = if (priorityInvalid) ({ Text(tr("请输入整数", "Enter an integer")) }) else null,
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = simPattern, onValueChange = { simPattern = it },
                    label = { Text(tr("SIM 卡条件（如 卡 1，多个用逗号分隔，留空=不限）", "SIM condition (e.g. SIM 1, comma-separated, blank = any)")) },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Text(tr("单规则生效时段（留空=全天，支持跨午夜）：", "Active time window (blank = all day, overnight allowed):"), style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = timeStart, onValueChange = { timeStart = it },
                        label = { Text(tr("开始 HH:mm", "Start HH:mm")) }, singleLine = true, modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = timeEnd, onValueChange = { timeEnd = it },
                        label = { Text(tr("结束 HH:mm", "End HH:mm")) }, singleLine = true, modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(tr("生效星期（不选=每天）：", "Active weekdays (none = every day):"), style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    WEEKDAY_LABELS.forEachIndexed { idx, label ->
                        val day = idx + 1
                        FilterChip(
                            selected = day in selectedDays,
                            onClick = {
                                val next = if (day in selectedDays) selectedDays - day else selectedDays + day
                                weekdays = next.sorted().joinToString(",")
                            },
                            label = { Text(label) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = stopOnMatch, onCheckedChange = { stopOnMatch = it })
                    Text(tr("命中即停（不再检查后续规则）", "Stop on match (skip later rules)"))
                }
                Spacer(Modifier.height(4.dp))
                Text(tr("转发到以下通道：", "Forward via:"), style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(4.dp))
                if (targets.isEmpty()) {
                    Text(tr("还没有配置通道，请先在「通道」页添加一个。", "No channels yet. Add one on the Targets tab first."), style = MaterialTheme.typography.bodySmall)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        targets.forEach { target ->
                            FilterChip(
                                selected = selected.contains(target.id),
                                onClick = {
                                    selected = if (selected.contains(target.id)) selected - target.id
                                    else selected + target.id
                                },
                                label = { Text(target.name) }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = enabled, onCheckedChange = { enabled = it })
                    Text(tr("启用此规则", "Enable this rule"))
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !senderInvalid && !bodyInvalid && !excludeInvalid && !priorityInvalid,
                onClick = {
                    onSave(
                        RuleEntity(
                            id = initial?.id ?: 0,
                            name = name.ifBlank { tr("未命名规则", "Untitled rule") },
                            senderPattern = sender.trim(),
                            bodyPattern = body.trim(),
                            excludePattern = exclude.trim(),
                            matchLogic = matchLogic,
                            targetIdsJson = JSONArray(selected.toList()).toString(),
                            enabled = enabled,
                            matchMode = matchMode,
                            priority = priority.toIntOrNull() ?: 100,
                            stopOnMatch = stopOnMatch,
                            simPattern = simPattern.trim(),
                            timeStart = timeStart.trim(),
                            timeEnd = timeEnd.trim(),
                            weekdays = weekdays.trim(),
                            groupName = groupName.trim()
                        )
                    )
                }
            ) { Text(tr("保存", "Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel")) } }
    )
}
