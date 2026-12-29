package com.github.xarsenn.smsrelay.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [RuleEntity::class, TargetEntity::class, PendingEntity::class, LogEntity::class],
    version = SmsRelayMigrations.DB_VERSION,
    exportSchema = false
)
abstract class SmsRelayDatabase : RoomDatabase() {
    abstract fun ruleDao(): RuleDao
    abstract fun targetDao(): TargetDao
    abstract fun pendingDao(): PendingDao
    abstract fun logDao(): LogDao

    companion object {
        private val ALL_MIGRATIONS = SmsRelayMigrations.STEPS.map { step ->
            object : Migration(step.from, step.to) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    step.sql.forEach { db.execSQL(it) }
                }
            }
        }.toTypedArray()

        @Volatile
        private var INSTANCE: SmsRelayDatabase? = null

        fun get(context: Context): SmsRelayDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(
                context.applicationContext,
                SmsRelayDatabase::class.java,
                "sms_relay.db"
            ).addMigrations(*ALL_MIGRATIONS)
                .addCallback(object : RoomDatabase.Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        runCatching { db.execSQL(SmsRelayMigrations.DEFAULT_RULE_INSERT_SQL) }
                    }
                }).build().also { INSTANCE = it }
        }
    }
}
