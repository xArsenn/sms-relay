package com.example.smsrelay.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [RuleEntity::class, TargetEntity::class, PendingEntity::class, LogEntity::class],
    version = 3,
    exportSchema = false
)
abstract class SmsRelayDatabase : RoomDatabase() {
    abstract fun ruleDao(): RuleDao
    abstract fun targetDao(): TargetDao
    abstract fun pendingDao(): PendingDao
    abstract fun logDao(): LogDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE rules ADD COLUMN match_mode TEXT NOT NULL DEFAULT 'REGEX'")
                db.execSQL("ALTER TABLE rules ADD COLUMN priority INTEGER NOT NULL DEFAULT 100")
                db.execSQL("ALTER TABLE rules ADD COLUMN stop_on_match INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE targets ADD COLUMN template TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE targets ADD COLUMN payload_template TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE logs ADD COLUMN target_id INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE logs ADD COLUMN body TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE logs ADD COLUMN sms_timestamp INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE logs ADD COLUMN sim_label TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `pending` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`sender` TEXT NOT NULL, " +
                        "`body` TEXT NOT NULL, " +
                        "`sms_timestamp` INTEGER NOT NULL, " +
                        "`sim_label` TEXT NOT NULL DEFAULT '', " +
                        "`created_at` INTEGER NOT NULL)"
                )
            }
        }

        @Volatile
        private var INSTANCE: SmsRelayDatabase? = null

        fun get(context: Context): SmsRelayDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(
                context.applicationContext,
                SmsRelayDatabase::class.java,
                "sms_relay.db"
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .addCallback(object : RoomDatabase.Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            "INSERT INTO rules " +
                                "(name, sender_pattern, body_pattern, target_ids_json, enabled, match_mode, priority, stop_on_match) " +
                                "VALUES ('转发全部短信', '', '', '[]', 1, 'REGEX', 100, 0)"
                        )
                    }
                }).build().also { INSTANCE = it }
        }
    }
}
