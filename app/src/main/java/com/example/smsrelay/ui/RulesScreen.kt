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
import androidx.compose.foundation.layout.width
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
import com.example.smsrelay.data.RuleEntity
import com.example.smsrelay.data.TargetEntity
import org.json.JSONArray

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RulesScreen(
    rules: List<RuleEntity>,
    targets: List<TargetEntity>,
    onSave: (RuleEntity) -> Unit,
    onDelete: (RuleEntity) -> Unit,
    onSimulate: () -> Unit
) {
    var editing by remember { mutableStateOf<RuleEntity?>(null) }
    var showEditor by remember { mutableStateOf(false) }

    Scaffold(
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = {
                editing = null
                showEditor = true
            }) { Text("新建规则") }
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Button(
                onClick = onSimulate,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            ) { Text("模拟收到一条测试短信") }
            Text(
                "规则按正则匹配发件人与正文；留空表示不限。命中后转发到所选通道。",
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
                                "发件人正则：${rule.senderPattern.ifBlank { "任意" }}",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "正文正则：${rule.bodyPattern.ifBlank { "任意" }}",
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

    val senderInvalid = sender.isNotBlank() && runCatching { Regex(sender) }.isFailure
    val bodyInvalid = body.isNotBlank() && runCatching { Regex(body) }.isFailure

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新建规则" else "编辑规则") },
        text = {
            Column {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("规则名称") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = sender, onValueChange = { sender = it },
                    label = { Text("发件人正则（留空=任意）") },
                    supportingText = if (senderInvalid) ({ Text("正则表达式不合法") }) else null,
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = body, onValueChange = { body = it },
                    label = { Text("正文正则（留空=任意）") },
                    supportingText = if (bodyInvalid) ({ Text("正则表达式不合法") }) else null,
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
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
                enabled = !senderInvalid && !bodyInvalid,
                onClick = {
                    onSave(
                        RuleEntity(
                            id = initial?.id ?: 0,
                            name = name.ifBlank { "未命名规则" },
                            senderPattern = sender.trim(),
                            bodyPattern = body.trim(),
                            targetIdsJson = JSONArray(selected.toList()).toString(),
                            enabled = enabled
                        )
                    )
                }
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
