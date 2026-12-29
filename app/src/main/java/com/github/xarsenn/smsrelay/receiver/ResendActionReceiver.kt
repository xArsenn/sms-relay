package com.github.xarsenn.smsrelay.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.github.xarsenn.smsrelay.forwarder.ForwardDispatcher
import com.github.xarsenn.smsrelay.forwarder.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.github.xarsenn.smsrelay.ui.I18n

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
                        NotificationHelper.notifySimple(context.applicationContext, I18n.t("重发成功", "Resent"), I18n.t("该条短信已重新转发", "This message was forwarded again"))
                    } else {
                        NotificationHelper.notifySimple(context.applicationContext, I18n.t("重发失败", "Resend failed"), error)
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
