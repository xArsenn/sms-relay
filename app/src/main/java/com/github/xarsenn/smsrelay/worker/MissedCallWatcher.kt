package com.github.xarsenn.smsrelay.worker

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import androidx.core.content.ContextCompat
import com.github.xarsenn.smsrelay.data.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.github.xarsenn.smsrelay.ui.I18n

/** 未接来电监听：读取通话记录中的未接来电并复用短信转发通道。 */
object MissedCallWatcher {
    private const val MAX_SEEN = 100
    private const val LOOKBACK_MS = 24 * 60 * 60 * 1000L

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) ==
            PackageManager.PERMISSION_GRANTED

    fun check(context: Context) {
        val app = context.applicationContext
        val prefs = Preferences(app)
        if (!prefs.forwardMissedCalls || !prefs.masterEnabled || !hasPermission(app)) return
        CoroutineScope(Dispatchers.Default).launch {
            runCatching { scan(app, prefs) }
        }
    }

    private fun scan(context: Context, prefs: Preferences) {
        val since = System.currentTimeMillis() - LOOKBACK_MS
        val cursor = runCatching {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DATE, CallLog.Calls.TYPE),
                "${CallLog.Calls.TYPE} = ? AND ${CallLog.Calls.DATE} > ?",
                arrayOf(CallLog.Calls.MISSED_TYPE.toString(), since.toString()),
                "${CallLog.Calls.DATE} DESC LIMIT 50"
            )
        }.getOrNull() ?: return
        val seen = runCatching {
            val arr = JSONArray(prefs.seenCallKeys)
            (0 until arr.length()).map { arr.optString(it) }.toMutableList()
        }.getOrDefault(mutableListOf())
        val formatter = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
        val newKeys = mutableListOf<String>()
        cursor.use { c ->
            val numberIdx = c.getColumnIndex(CallLog.Calls.NUMBER)
            val dateIdx = c.getColumnIndex(CallLog.Calls.DATE)
            while (c.moveToNext()) {
                val number = if (numberIdx >= 0) c.getString(numberIdx).orEmpty() else ""
                val date = if (dateIdx >= 0) c.getLong(dateIdx) else System.currentTimeMillis()
                if (number.isBlank()) continue
                val key = "$date|$number"
                if (seen.contains(key)) continue
                seen.add(0, key)
                newKeys.add(key)
                val time = formatter.format(Date(date))
                EventEnqueuer.enqueue(
                    context = context,
                    sender = I18n.t("未接来电 · $number", "Missed call · $number"),
                    body = I18n.t("未接来电：${number}，时间：$time", "Missed call: $number at $time"),
                    timestamp = date,
                    tag = "call"
                )
            }
        }
        while (seen.size > MAX_SEEN) seen.removeAt(seen.size - 1)
        if (newKeys.isNotEmpty()) {
            prefs.seenCallKeys = JSONArray(seen).toString()
        }
    }

    /** 进程存活期间监听通话记录变化；进程死后由应用启动/开机时的 check() 兜底。 */
    fun registerObserver(context: Context): ContentObserver {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                check(context)
            }
        }
        // 即使尚未授予权限也先注册，用户在设置中授予权限后无需重启即可生效
        runCatching {
            context.contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, observer)
        }
        return observer
    }
}
