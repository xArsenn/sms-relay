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
import com.github.xarsenn.smsrelay.data.RuleMode
import com.github.xarsenn.smsrelay.data.TargetEntity
import org.json.JSONArray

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
            }) { Text("新建规则") }
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                OutlinedButton(onClick = { showDryRun = true }, modifier = Modifier.weight(1f)) {
                    Text("规则试跑")
                }
                Button(onClick = onSimulate, modifier = Modifier.weight(1f)) {
                    Text("模拟测试短信")
                }
            }
            Text(
                "规则按优先级从小到大依次匹配，可选正则或包含模式；「命中即停」可阻止后续规则继续转发。",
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
                                    append(RuleMode.labels[rule.matchMode] ?: "正则匹配")
                                    append(" · 优先级 ${rule.priority}")
                                    if (rule.simPattern.isNotBlank()) append(" · ${rule.simPattern}")
                                    if (rule.stopOnMatch) append(" · 命中即停")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                "发件人：${rule.senderPattern.ifBlank { "任意" }}",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "正文：${rule.bodyPattern.ifBlank { "任意" }}",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            val targetNames = rule.targetIds().mapNotNull { id ->
                                targets.firstOrNull { it.id == id }?.name
                            }
                            Text(
                                "目标通道：${if (targetNames.isEmpty()) "未选择" else targetNames.joinToString("、")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(8.dp))
                            Row {
                                TextButton(onClick = {
                                    editing = rule
                                    showEditor = true
                                }) { Text("编辑") }
                                TextButton(onClick = { onDelete(rule) }) { Text("删除") }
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
        title = { Text("规则试跑（不会真的发送）") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(value = sender, onValueChange = { sender = it },
                    label = { Text("模拟发件人") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = body, onValueChange = { body = it },
                    label = { Text("模拟正文") }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text("模拟 SIM 卡：", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("卡 1", "卡 2", "").forEach { label ->
                        FilterChip(
                            selected = sim == label,
                            onClick = { sim = label },
                            label = { Text(label.ifBlank { "不限" }) }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Button(onClick = { onPreview(sender, body, sim) { result = it } },
                    modifier = Modifier.fillMaxWidth()) { Text("计算命中结果") }
                if (result.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(result, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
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
    var selected by remember { mutableStateOf(initial?.targetIds()?.toSet() ?: emptySet<Long>()) }
    var enabled by remember { mutableStateOf(initial?.enabled ?: true) }
    var matchMode by remember { mutableStateOf(initial?.matchMode ?: RuleMode.REGEX) }
    var priority by remember { mutableStateOf((initial?.priority ?: 100).toString()) }
    var stopOnMatch by remember { mutableStateOf(initial?.stopOnMatch ?: false) }
    var simPattern by remember { mutableStateOf(initial?.simPattern ?: "") }

    val senderInvalid = matchMode == RuleMode.REGEX && sender.isNotBlank() &&
        runCatching { Regex(sender) }.isFailure
    val bodyInvalid = matchMode == RuleMode.REGEX && body.isNotBlank() &&
        runCatching { Regex(body) }.isFailure
    val priorityInvalid = priority.toIntOrNull() == null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新建规则" else "编辑规则") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("规则名称") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Text("匹配方式：", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(RuleMode.REGEX, RuleMode.CONTAINS).forEach { mode ->
                        FilterChip(
                            selected = matchMode == mode,
                            onClick = { matchMode = mode },
                            label = { Text(RuleMode.labels[mode] ?: mode) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = sender, onValueChange = { sender = it },
                    label = {
                        Text(if (matchMode == RuleMode.CONTAINS) "发件人包含（留空=任意）" else "发件人正则（留空=任意）")
                    },
                    supportingText = if (senderInvalid) ({ Text("正则表达式不合法") }) else null,
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = body, onValueChange = { body = it },
                    label = {
                        Text(if (matchMode == RuleMode.CONTAINS) "正文包含（留空=任意）" else "正文正则（留空=任意）")
                    },
                    supportingText = if (bodyInvalid) ({ Text("正则表达式不合法") }) else null,
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = priority, onValueChange = { priority = it },
                    label = { Text("优先级（数字越小越先执行）") },
                    supportingText = if (priorityInvalid) ({ Text("请输入整数") }) else null,
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = simPattern, onValueChange = { simPattern = it },
                    label = { Text("SIM 卡条件（如 卡 1，多个用逗号分隔，留空=不限）") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = stopOnMatch, onCheckedChange = { stopOnMatch = it })
                    Text("命中即停（不再检查后续规则）")
                }
                Spacer(Modifier.height(4.dp))
                Text("转发到以下通道：", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(4.dp))
                if (targets.isEmpty()) {
                    Text("还没有配置通道，请先在「通道」页添加一个。", style = MaterialTheme.typography.bodySmall)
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
                    Text("启用此规则")
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !senderInvalid && !bodyInvalid && !priorityInvalid,
                onClick = {
                    onSave(
                        RuleEntity(
                            id = initial?.id ?: 0,
                            name = name.ifBlank { "未命名规则" },
                            senderPattern = sender.trim(),
                            bodyPattern = body.trim(),
                            targetIdsJson = JSONArray(selected.toList()).toString(),
                            enabled = enabled,
                            matchMode = matchMode,
                            priority = priority.toIntOrNull() ?: 100,
                            stopOnMatch = stopOnMatch,
                            simPattern = simPattern.trim()
                        )
                    )
                }
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
