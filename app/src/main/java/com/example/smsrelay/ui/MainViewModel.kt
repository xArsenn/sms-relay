package com.example.smsrelay.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.smsrelay.data.LogEntity
import com.example.smsrelay.data.Preferences
import com.example.smsrelay.data.RuleEntity
import com.example.smsrelay.data.SmsRelayDatabase
import com.example.smsrelay.data.TargetEntity
import com.example.smsrelay.forwarder.ForwardDispatcher
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(private val db: SmsRelayDatabase, private val context: Context) : ViewModel() {
    val preferences = Preferences(context)
    val rules = db.ruleDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val targets = db.targetDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val logs = db.logDao().observeRecent(200)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun saveRule(rule: RuleEntity) = viewModelScope.launch { db.ruleDao().upsert(rule) }
    fun deleteRule(rule: RuleEntity) = viewModelScope.launch { db.ruleDao().delete(rule) }
    fun saveTarget(target: TargetEntity) = viewModelScope.launch { db.targetDao().upsert(target) }
    fun deleteTarget(target: TargetEntity) = viewModelScope.launch { db.targetDao().delete(target) }
    fun clearLogs() = viewModelScope.launch { db.logDao().clear() }

    fun sendTest(target: TargetEntity, onResult: (String?) -> Unit) = viewModelScope.launch {
        val error = runCatching { ForwardDispatcher(context).sendTest(target) }
            .exceptionOrNull()?.message
        onResult(error)
    }

    fun simulateIncomingSms() = viewModelScope.launch {
        ForwardDispatcher(context).dispatch(
            sender = "10086",
            body = "【测试】这是一条模拟短信，用于验证当前规则与转发通道。",
            timestamp = System.currentTimeMillis()
        )
    }

    class Factory(private val context: Context) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            MainViewModel(SmsRelayDatabase.get(context), context) as T
    }
}
