package com.github.xarsenn.smsrelay

import com.github.xarsenn.smsrelay.data.SmsRelayMigrations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet

/**
 * 使用真实 SQLite 验证 v1 -> v2 -> v3 -> v4 的迁移 SQL。
 * 直接执行 [SmsRelayMigrations.STEPS]，与运行时 Room 走的是同一份语句。
 */
class RoomMigrationTest {

    @Test
    fun migrateV1ToV5PreservesDataAndProducesFinalSchema() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { conn ->
            createV1Schema(conn)
            insertV1Rows(conn)

            applySteps(conn, 1, 5)

            assertEquals(
                listOf("id", "name", "type", "configJson", "enabled", "template", "payload_template"),
                columns(conn, "targets")
            )
            assertEquals(
                listOf(
                    "id", "name", "senderPattern", "bodyPattern", "targetIdsJson", "enabled",
                    "match_mode", "priority", "stop_on_match", "sim_pattern",
                    "exclude_pattern", "match_logic", "time_start", "time_end", "weekdays", "group_name"
                ),
                columns(conn, "rules")
            )
            assertEquals(
                listOf(
                    "id", "sender", "body", "sms_timestamp", "sim_label", "created_at",
                    "retry_count", "next_retry_at", "retry_target_ids_json"
                ),
                columns(conn, "pending")
            )
            assertEquals(
                listOf(
                    "id", "timestamp", "sender", "bodyPreview", "targetName", "targetType",
                    "success", "error", "target_id", "body", "sms_timestamp", "sim_label"
                ),
                columns(conn, "logs")
            )

            // 旧数据完整保留，新增列使用安全默认值
            querySingle(conn, "SELECT name, template, payload_template FROM targets WHERE id = 1") { rs ->
                assertEquals("企业微信", rs.getString(1))
                assertEquals("", rs.getString(2))
                assertEquals("", rs.getString(3))
            }
            querySingle(conn, "SELECT name, match_mode, priority, stop_on_match, sim_pattern, exclude_pattern, match_logic, time_start, time_end, weekdays, group_name FROM rules WHERE id = 1") { rs ->
                assertEquals("验证码规则", rs.getString(1))
                assertEquals("REGEX", rs.getString(2))
                assertEquals(100, rs.getInt(3))
                assertEquals(0, rs.getInt(4))
                assertEquals("", rs.getString(5))
                assertEquals("", rs.getString(6))
                assertEquals("AND", rs.getString(7))
                assertEquals("", rs.getString(8))
                assertEquals("", rs.getString(9))
                assertEquals("", rs.getString(10))
                assertEquals("", rs.getString(11))
            }
            querySingle(conn, "SELECT target_id, body, sms_timestamp, sim_label FROM logs WHERE id = 1") { rs ->
                assertEquals(0, rs.getInt(1))
                assertEquals("", rs.getString(2))
                assertEquals(0, rs.getInt(3))
                assertEquals("", rs.getString(4))
            }
            assertNotNull(querySingle(conn, "SELECT COUNT(*) FROM pending") { it.getInt(1) })
            assertEquals(0, querySingle(conn, "SELECT COUNT(*) FROM pending") { it.getInt(1) })
        }
    }

    @Test
    fun migrateV2ToV4CreatesPendingQueueWithRetryColumns() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { conn ->
            createV1Schema(conn)
            applySteps(conn, 1, 2)

            conn.createStatement().use { st ->
                st.execute(
                    "INSERT INTO rules (name, senderPattern, bodyPattern, targetIdsJson, enabled, match_mode, priority, stop_on_match) " +
                        "VALUES ('银行通知', '', '', '[1]', 1, 'CONTAINS', 10, 1)"
                )
            }

            applySteps(conn, 2, 4)

            querySingle(conn, "SELECT match_mode, priority, stop_on_match, sim_pattern FROM rules WHERE id = 1") { rs ->
                assertEquals("CONTAINS", rs.getString(1))
                assertEquals(10, rs.getInt(2))
                assertEquals(1, rs.getInt(3))
                assertEquals("", rs.getString(4))
            }

            conn.createStatement().use { st ->
                st.execute(
                    "INSERT INTO pending (sender, body, sms_timestamp, sim_label, created_at, retry_count, next_retry_at, retry_target_ids_json) " +
                        "VALUES ('10086', '余额不足', 1700000000000, '卡 2', 1700000000001, 2, 1700000030000, '[1]')"
                )
            }
            querySingle(conn, "SELECT sender, sim_label, retry_count, next_retry_at, retry_target_ids_json FROM pending") { rs ->
                assertEquals("10086", rs.getString(1))
                assertEquals("卡 2", rs.getString(2))
                assertEquals(2, rs.getInt(3))
                assertEquals(1700000030000L, rs.getLong(4))
                assertEquals("[1]", rs.getString(5))
            }
        }
    }

    @Test
    fun migrateV3ToV4PreservesPendingRowsAndAddsDefaults() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { conn ->
            createV1Schema(conn)
            applySteps(conn, 1, 3)

            conn.createStatement().use { st ->
                st.execute(
                    "INSERT INTO pending (sender, body, sms_timestamp, sim_label, created_at) " +
                        "VALUES ('95588', '验证码 123456', 1700000000000, '卡 1', 1700000000001)"
                )
            }

            applySteps(conn, 3, 4)

            querySingle(conn, "SELECT sender, body, sim_label, retry_count, next_retry_at, retry_target_ids_json FROM pending") { rs ->
                assertEquals("95588", rs.getString(1))
                assertEquals("验证码 123456", rs.getString(2))
                assertEquals("卡 1", rs.getString(3))
                assertEquals(0, rs.getInt(4))
                assertEquals(0, rs.getLong(5))
                assertEquals("[]", rs.getString(6))
            }
            assertEquals(SmsRelayMigrations.DB_VERSION, 5)
        }
    }

    @Test
    fun migrateV4ToV5PreservesRulesAndAddsAdvancedColumns() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { conn ->
            createV1Schema(conn)
            applySteps(conn, 1, 4)
            conn.createStatement().use { st ->
                st.execute(
                    "INSERT INTO rules (name, senderPattern, bodyPattern, targetIdsJson, enabled, match_mode, priority, stop_on_match, sim_pattern) " +
                        "VALUES ('银行通知', '95588', '余额', '[1]', 1, 'CONTAINS', 5, 1, '卡 2')"
                )
            }
            applySteps(conn, 4, 5)
            querySingle(conn, "SELECT name, sim_pattern, exclude_pattern, match_logic, time_start, time_end, weekdays, group_name FROM rules") { rs ->
                assertEquals("银行通知", rs.getString(1))
                assertEquals("卡 2", rs.getString(2))
                assertEquals("", rs.getString(3))
                assertEquals("AND", rs.getString(4))
                assertEquals("", rs.getString(5))
                assertEquals("", rs.getString(6))
                assertEquals("", rs.getString(7))
                assertEquals("", rs.getString(8))
            }
        }
    }

    /** 复现 Room 首次建库（onCreate）时的严格表结构：NOT NULL 列均无 SQL DEFAULT。 */
    @Test
    fun freshDatabaseDefaultRuleInsertSatisfiesAllNotNullColumns() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { conn ->
            conn.createStatement().use { st ->
                st.execute(
                    "CREATE TABLE rules (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "name TEXT NOT NULL, sender_pattern TEXT NOT NULL, body_pattern TEXT NOT NULL, " +
                        "target_ids_json TEXT NOT NULL, enabled INTEGER NOT NULL, " +
                        "match_mode TEXT NOT NULL, priority INTEGER NOT NULL, stop_on_match INTEGER NOT NULL, " +
                        "sim_pattern TEXT NOT NULL, exclude_pattern TEXT NOT NULL, match_logic TEXT NOT NULL, " +
                        "time_start TEXT NOT NULL, time_end TEXT NOT NULL, weekdays TEXT NOT NULL, " +
                        "group_name TEXT NOT NULL)"
                )
            }
            assertEquals(
                listOf(
                    "id", "name", "sender_pattern", "body_pattern", "target_ids_json", "enabled",
                    "match_mode", "priority", "stop_on_match", "sim_pattern", "exclude_pattern",
                    "match_logic", "time_start", "time_end", "weekdays", "group_name"
                ),
                columns(conn, "rules")
            )
            conn.createStatement().use { st ->
                st.execute(SmsRelayMigrations.DEFAULT_RULE_INSERT_SQL)
            }
            querySingle(conn, "SELECT name, sim_pattern, match_logic, group_name FROM rules") { rs ->
                assertEquals("转发全部短信", rs.getString(1))
                assertEquals("", rs.getString(2))
                assertEquals("AND", rs.getString(3))
                assertEquals("", rs.getString(4))
            }
        }
    }

    private fun applySteps(conn: Connection, from: Int, to: Int) {
        var version = from
        while (version < to) {
            val step = SmsRelayMigrations.STEPS.firstOrNull { it.from == version }
                ?: throw IllegalStateException("Missing migration from $version")
            conn.createStatement().use { st -> step.sql.forEach { st.execute(it) } }
            version = step.to
        }
        assertEquals(to, version)
    }

    private fun createV1Schema(conn: Connection) {
        conn.createStatement().use { st ->
            st.execute(
                "CREATE TABLE targets (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "name TEXT NOT NULL, type TEXT NOT NULL, configJson TEXT NOT NULL, enabled INTEGER NOT NULL)"
            )
            st.execute(
                "CREATE TABLE rules (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "name TEXT NOT NULL, senderPattern TEXT NOT NULL, bodyPattern TEXT NOT NULL, " +
                    "targetIdsJson TEXT NOT NULL, enabled INTEGER NOT NULL)"
            )
            st.execute(
                "CREATE TABLE logs (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "timestamp INTEGER NOT NULL, sender TEXT NOT NULL, bodyPreview TEXT NOT NULL, " +
                    "targetName TEXT NOT NULL, targetType TEXT NOT NULL, success INTEGER NOT NULL, error TEXT NOT NULL)"
            )
        }
    }

    private fun insertV1Rows(conn: Connection) {
        conn.createStatement().use { st ->
            st.execute("INSERT INTO targets (name, type, configJson, enabled) VALUES ('企业微信', 'WECOM', '{}', 1)")
            st.execute("INSERT INTO rules (name, senderPattern, bodyPattern, targetIdsJson, enabled) VALUES ('验证码规则', '95\\d+', '验证码', '[1]', 1)")
            st.execute("INSERT INTO logs (timestamp, sender, bodyPreview, targetName, targetType, success, error) VALUES (1700000000000, '95588', '验证码', '企业微信', 'WECOM', 1, '')")
        }
    }

    private fun columns(conn: Connection, table: String): List<String> {
        val names = mutableListOf<String>()
        conn.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info(`$table`)").use { rs ->
                while (rs.next()) names += rs.getString("name")
            }
        }
        return names
    }

    private fun <T> querySingle(conn: Connection, sql: String, read: (ResultSet) -> T): T {
        conn.createStatement().use { st ->
            st.executeQuery(sql).use { rs ->
                if (!rs.next()) throw AssertionError("No row returned for: $sql")
                return read(rs)
            }
        }
    }
}
