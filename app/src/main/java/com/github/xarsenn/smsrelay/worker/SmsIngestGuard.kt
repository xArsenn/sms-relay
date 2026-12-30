package com.github.xarsenn.smsrelay.worker

/**
 * 进程内去重：短信广播与短信内容观察者可能对同一条短信各触发一次。
 * 纯 Kotlin 实现（不依赖 Android），便于单测；只保留最近一小段时间的键，避免占用内存。
 */
object SmsIngestGuard {
    private const val WINDOW_MS = 60_000L
    private const val MAX_ENTRIES = 64
    private val seen = LinkedHashMap<String, Long>()

    /** 首次见到该键返回 true；同一键在窗口内重复出现返回 false。 */
    @Synchronized
    fun isNew(key: String, now: Long = System.currentTimeMillis()): Boolean {
        val iterator = seen.entries.iterator()
        while (iterator.hasNext()) {
            if (now - iterator.next().value > WINDOW_MS) iterator.remove()
        }
        if (seen.containsKey(key)) return false
        seen[key] = now
        while (seen.size > MAX_ENTRIES) seen.remove(seen.keys.first())
        return true
    }

    /** 广播时间取 PDU timestamp，观察者时间取短信库 date，按秒归一避免毫秒级差异。 */
    fun keyOf(sender: String, body: String, timestamp: Long): String =
        "${sender.trim()}|${body.trim()}|${timestamp / 1000L}"

    @Synchronized
    fun reset() {
        seen.clear()
    }
}
