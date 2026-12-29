package com.github.xarsenn.smsrelay.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.github.xarsenn.smsrelay.forwarder.ForwardDispatcher
import com.github.xarsenn.smsrelay.forwarder.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 通知栏「重发」按钮点击后直接重发对应日志，无需打开 App */
class ResendActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val logId = intent.getLongExtra(EXTRA_LOG_ID, -1)
        if (logId <= 0) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                runCatching {
                    val error = ForwardDispatcher(context.applicationContext).resendById(logId)
                    if (error == null) {
                        NotificationHelper.notifySimple(context.applicationContext, "重发成功", "该条短信已重新转发")
                    } else {
                        NotificationHelper.notifySimple(context.applicationContext, "重发失败", error)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val EXTRA_LOG_ID = "log_id"
    }
}
