package com.github.xarsenn.smsrelay.data

/**
 * 同一发件人在短时间窗口内的多条短信合并成一条转发，减少群机器人刷屏。
 * 纯 JVM 逻辑，便于单元测试；不参与重试中的条目，避免破坏「只重试失败通道」语义。
 */
object PendingMerger {
    data class Group(
        /** 合并后的条目（沿用主条目 id，正文为拼接结果） */
        val item: PendingEntity,
        /** 被并入的条目，派发结束后需要一并删除 */
        val extras: List<PendingEntity> = emptyList()
    )

    fun merge(items: List<PendingEntity>, windowSeconds: Int): List<Group> {
        if (windowSeconds <= 0) return items.map { Group(it) }
        val windowMs = windowSeconds.coerceAtMost(600) * 1000L
        val consumed = HashSet<Long>()
        val result = mutableListOf<Group>()
        for (item in items) {
            if (consumed.contains(item.id)) continue
            if (!isFresh(item)) {
                result += Group(item)
                continue
            }
            val group = items.filter { other ->
                other.id != item.id &&
                    !consumed.contains(other.id) &&
                    isFresh(other) &&
                    other.sender == item.sender &&
                    other.simLabel == item.simLabel &&
                    kotlin.math.abs(other.smsTimestamp - item.smsTimestamp) <= windowMs
            }
            if (group.isEmpty()) {
                result += Group(item)
                continue
            }
            val all = (listOf(item) + group).sortedBy { it.smsTimestamp }
            val primary = all.first()
            val extras = all.drop(1)
            consumed.addAll(all.map { it.id })
            result += Group(
                item = primary.copy(
                    body = all.joinToString("\n") { it.body },
                    smsTimestamp = all.last().smsTimestamp
                ),
                extras = extras
            )
        }
        return result
    }

    private fun isFresh(item: PendingEntity): Boolean =
        item.retryCount == 0 && item.retryTargetIds().isEmpty()
}
