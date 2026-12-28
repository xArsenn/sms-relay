package com.github.xarsenn.smsrelay.data

/**
 * Room 数据库迁移 SQL 的唯一来源。
 *
 * 不依赖 Android framework，因此 JVM 单元测试可以用 sqlite-jdbc
 * 执行与运行时完全相同的语句，避免测试里复制 SQL 造成漂移。
 */
object SmsRelayMigrations {
    const val DB_VERSION = 5

    data class Step(val from: Int, val to: Int, val sql: List<String>)

    val MIGRATION_1_2 = listOf(
        "ALTER TABLE rules ADD COLUMN match_mode TEXT NOT NULL DEFAULT 'REGEX'",
        "ALTER TABLE rules ADD COLUMN priority INTEGER NOT NULL DEFAULT 100",
        "ALTER TABLE rules ADD COLUMN stop_on_match INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE targets ADD COLUMN template TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE targets ADD COLUMN payload_template TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE logs ADD COLUMN target_id INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE logs ADD COLUMN body TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE logs ADD COLUMN sms_timestamp INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE logs ADD COLUMN sim_label TEXT NOT NULL DEFAULT ''"
    )

    val MIGRATION_2_3 = listOf(
        "CREATE TABLE IF NOT EXISTS `pending` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`sender` TEXT NOT NULL, " +
            "`body` TEXT NOT NULL, " +
            "`sms_timestamp` INTEGER NOT NULL, " +
            "`sim_label` TEXT NOT NULL DEFAULT '', " +
            "`created_at` INTEGER NOT NULL)"
    )

    val MIGRATION_3_4 = listOf(
        "ALTER TABLE rules ADD COLUMN sim_pattern TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE pending ADD COLUMN retry_count INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE pending ADD COLUMN next_retry_at INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE pending ADD COLUMN retry_target_ids_json TEXT NOT NULL DEFAULT '[]'"
    )

    val MIGRATION_4_5 = listOf(
        "ALTER TABLE rules ADD COLUMN exclude_pattern TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE rules ADD COLUMN match_logic TEXT NOT NULL DEFAULT 'AND'",
        "ALTER TABLE rules ADD COLUMN time_start TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE rules ADD COLUMN time_end TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE rules ADD COLUMN weekdays TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE rules ADD COLUMN group_name TEXT NOT NULL DEFAULT ''"
    )

    val STEPS = listOf(
        Step(1, 2, MIGRATION_1_2),
        Step(2, 3, MIGRATION_2_3),
        Step(3, 4, MIGRATION_3_4),
        Step(4, 5, MIGRATION_4_5)
    )
}
