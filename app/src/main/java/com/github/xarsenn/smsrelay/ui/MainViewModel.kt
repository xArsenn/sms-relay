package com.github.xarsenn.smsrelay.ui

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.github.xarsenn.smsrelay.data.ConfigBackup
import com.github.xarsenn.smsrelay.data.LogEntity
import com.github.xarsenn.smsrelay.data.Preferences
import com.github.xarsenn.smsrelay.data.RuleEntity
import com.github.xarsenn.smsrelay.data.SmsRelayDatabase
import com.github.xarsenn.smsrelay.data.StatusCheck
import com.github.xarsenn.smsrelay.data.StatusDiagnostics
import com.github.xarsenn.smsrelay.data.TargetEntity
import com.github.xarsenn.smsrelay.data.TargetStore
import com.github.xarsenn.smsrelay.forwarder.ForwardDispatcher
import com.github.xarsenn.smsrelay.worker.PendingQueueDrainer
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.github.xarsenn.smsrelay.ui.I18n

class MainViewModel(private val db: SmsRelayDatabase, context: Context) : ViewModel() {
    // 只持有 applicationContext，不会泄漏 Activity；Lint 的 StaticFieldLeak 为误报
    @Suppress("StaticFieldLeak")
    private val context = context.applicationContext
    val preferences = Preferences(context)
    private val store = TargetStore(context)
    val settingsVersion = mutableIntStateOf(0)

    // 各界面直接读取 StateFlow.value（而非 collectAsState），必须使用 Eagerly
    // 才会启动上游 Room Flow，否则列表永远停留在初始空值。
    val rules = db.ruleDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val targets = store.observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val decryptError = store.decryptError
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val logs = db.logDao().observeRecent(500)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun saveRule(rule: RuleEntity) = viewModelScope.launch {
        runCatching { db.ruleDao().upsert(rule) }
    }
    fun deleteRule(rule: RuleEntity) = viewModelScope.launch {
        runCatching { db.ruleDao().delete(rule) }
    }
    fun saveTarget(target: TargetEntity) = viewModelScope.launch {
        runCatching { store.upsert(target) }
    }
    fun deleteTarget(target: TargetEntity) = viewModelScope.launch {
        runCatching { store.delete(target) }
    }
    fun clearLogs() = viewModelScope.launch {
        runCatching { db.logDao().clear() }
    }

    fun retryPending() = viewModelScope.launch {
        runCatching { PendingQueueDrainer(context).drain() }
    }

    fun previewRules(sender: String, body: String, simLabel: String, onResult: (String) -> Unit) =
        viewModelScope.launch {
            val result = runCatching {
                ForwardDispatcher(context).previewRules(sender, body, simLabel)
            }.getOrElse { tr("试跑失败：${it.message}", "Dry run failed: ${it.message}") }
            onResult(result)
        }

    fun runDiagnostics(onResult: (List<StatusCheck>) -> Unit) = viewModelScope.launch {
        val pendingCount = runCatching { db.pendingDao().count() }.getOrDefault(0)
        val enabledTargets = targets.value.filter { it.enabled }.map { it.id }.toSet()
        val boundRules = rules.value.count { rule ->
            rule.enabled && rule.targetIds().any { it in enabledTargets }
        }
        onResult(
            StatusDiagnostics.collect(
                context,
                pendingCount = pendingCount,
                targetCount = enabledTargets.size,
                boundRuleCount = boundRules
            )
        )
    }

    fun sendTest(target: TargetEntity, onResult: (String?) -> Unit) = viewModelScope.launch {
        val error = runCatching { ForwardDispatcher(context).sendTest(target) }
            .exceptionOrNull()?.message
        onResult(error)
    }

    fun resend(log: LogEntity, onResult: (String?) -> Unit) = viewModelScope.launch {
        val error = runCatching { ForwardDispatcher(context).resend(log) }
            .exceptionOrNull()?.message
        onResult(error)
    }

    fun exportConfig(): String = ConfigBackup.exportJson(rules.value, targets.value, preferences)

    fun importConfig(json: String, onResult: (String?) -> Unit) = viewModelScope.launch {
        val message = runCatching { ConfigBackup.importJson(json, db, store, preferences) }
            .getOrElse { tr("导入失败：${it.message}", "Import failed: ${it.message}") }
        settingsVersion.intValue++
        onResult(message)
    }

    fun simulateIncomingSms() = viewModelScope.launch {
        runCatching {
            ForwardDispatcher(context).dispatch(
                sender = "10086",
                body = tr("【测试】这是一条模拟短信，用于验证当前规则与转发通道。",
                    "[Test] A simulated SMS to verify current rules and channels."),
                timestamp = System.currentTimeMillis(),
                simLabel = "卡 1"
            )
        }
    }

    class Factory(private val context: Context) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            MainViewModel(SmsRelayDatabase.get(context), context) as T
    }
}
