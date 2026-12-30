package com.github.xarsenn.smsrelay.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.unit.dp
import com.github.xarsenn.smsrelay.data.LogEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LogsScreen(
    logs: List<LogEntity>,
    onClear: () -> Unit,
    onRetryPending: () -> Unit,
    onResend: (LogEntity) -> Unit,
    onExportCsv: (String) -> Unit
) {
    // Compose 可观察 locale：切换系统语言时时间格式会随之刷新
    val locale = LocalLocale.current.platformLocale
    var confirmClear by remember { mutableStateOf(false) }
    var filter by remember { mutableIntStateOf(0) } // 0 全部 / 1 成功 / 2 失败
    var query by remember { mutableStateOf("") }

    val successCount = logs.count { it.success }
    val skippedCount = logs.count { !it.success && it.targetType == "SYSTEM" }
    val failCount = logs.size - successCount - skippedCount
    val keyword = query.trim()
    val visible = logs.filter { log ->
        val statusOk = when (filter) {
            1 -> log.success
            2 -> !log.success && log.targetType != "SYSTEM"
            else -> true
        }
        statusOk && (keyword.isBlank() ||
            log.sender.contains(keyword, ignoreCase = true) ||
            log.bodyPreview.contains(keyword, ignoreCase = true) ||
            log.targetName.contains(keyword, ignoreCase = true) ||
            log.error.contains(keyword, ignoreCase = true))
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(tr("转发日志", "Forwarding logs"), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f))
            TextButton(onClick = { onExportCsv(buildLogCsv(logs)) }) { Text(tr("导出 CSV", "CSV")) }
            TextButton(onClick = onRetryPending) { Text(tr("补发待发", "Resend queue")) }
            TextButton(onClick = { confirmClear = true }) { Text(tr("清空", "Clear")) }
        }
        Text(
            tr("共 ${logs.size} 条 · 成功 $successCount · 失败 $failCount · 跳过 $skippedCount",
                "Total ${logs.size} · Success $successCount · Failed $failCount · Skipped $skippedCount"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(tr("搜索发件人 / 正文 / 通道 / 错误", "Search sender / body / target / error")) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 16.dp)) {
            listOf(tr("全部", "All"), tr("成功", "Success"), tr("失败", "Failed")).forEachIndexed { index, label ->
                FilterChip(selected = filter == index, onClick = { filter = index }, label = { Text(label) })
            }
        }
        LazyColumn(
            modifier = Modifier.padding(top = 8.dp).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(visible, key = { it.id }) { log ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Row {
                            val skipped = !log.success && log.targetType == "SYSTEM"
                            Text(
                                when {
                                    log.success -> tr("成功", "Success")
                                    skipped -> tr("跳过", "Skipped")
                                    else -> tr("失败", "Failed")
                                },
                                color = when {
                                    log.success -> MaterialTheme.colorScheme.primary
                                    skipped -> MaterialTheme.colorScheme.onSurfaceVariant
                                    else -> MaterialTheme.colorScheme.error
                                },
                                style = MaterialTheme.typography.labelLarge
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                SimpleDateFormat("MM-dd HH:mm:ss", locale).format(Date(log.timestamp)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "${log.sender}${if (log.simLabel.isNotBlank()) " · ${log.simLabel}" else ""} → ${log.targetName}",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            log.bodyPreview,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (log.error.isNotBlank()) {
                            Text(
                                "${tr("错误", "Error")}：${log.error}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        TextButton(onClick = { onResend(log) }) { Text(tr("重发", "Resend")) }
                    }
                }
            }
            if (visible.isEmpty()) {
                item {
                    Text(
                        tr("暂无符合条件的转发记录。收到短信或点击「发送测试」后会出现在这里。",
                            "No matching logs yet. They appear after an SMS arrives or a test is sent."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(tr("清空日志", "Clear logs")) },
            text = { Text(tr("确定删除全部转发记录吗？规则与通道配置不受影响。",
                "Delete all forwarding logs? Rules and targets are unaffected.")) },
            confirmButton = {
                TextButton(onClick = {
                    onClear()
                    confirmClear = false
                }) { Text(tr("确定", "OK")) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(tr("取消", "Cancel")) } }
        )
    }
}

private fun buildLogCsv(logs: List<LogEntity>): String {
    fun escape(value: String): String = "\"${value.replace("\"", "\"\"").replace("\r", " ").replace("\n", " ")}\""
    val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
    return buildString {
        append("timestamp,sender,sim,target,status,error,body_preview\n")
        logs.forEach { log ->
            append(fmt.format(Date(log.timestamp))).append(',')
            append(escape(log.sender)).append(',')
            append(escape(log.simLabel)).append(',')
            append(escape(log.targetName)).append(',')
            append(if (log.success) "success" else "failed").append(',')
            append(escape(log.error)).append(',')
            append(escape(log.bodyPreview)).append('\n')
        }
    }
}
