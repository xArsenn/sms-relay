package com.github.xarsenn.smsrelay.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface RuleDao {
    @Query("SELECT * FROM rules ORDER BY priority ASC, id ASC")
    fun observeAll(): Flow<List<RuleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: RuleEntity): Long

    @Update
    suspend fun update(rule: RuleEntity)

    @Delete
    suspend fun delete(rule: RuleEntity)
}

@Dao
interface TargetDao {
    @Query("SELECT * FROM targets ORDER BY id ASC")
    fun observeAll(): Flow<List<TargetEntity>>

    @Query("SELECT * FROM targets WHERE id = :id")
    suspend fun getById(id: Long): TargetEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(target: TargetEntity): Long

    @Update
    suspend fun update(target: TargetEntity)

    @Delete
    suspend fun delete(target: TargetEntity)
}

@Dao
interface LogDao {
    @Query("SELECT * FROM logs ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecent(limit: Int = 200): Flow<List<LogEntity>>

    @Insert
    suspend fun insert(log: LogEntity): Long

    @Query("SELECT * FROM logs WHERE id = :id")
    suspend fun getById(id: Long): LogEntity?

    @Query("DELETE FROM logs")
    suspend fun clear()

    @Query("DELETE FROM logs WHERE timestamp < :before")
    suspend fun deleteOlderThan(before: Long)

    @Query("DELETE FROM logs WHERE id NOT IN (SELECT id FROM logs ORDER BY timestamp DESC LIMIT :keep)")
    suspend fun keepLatest(keep: Int)
}

@Dao
interface PendingDao {
    @Query("SELECT * FROM pending WHERE next_retry_at <= :now ORDER BY created_at ASC LIMIT 200")
    suspend fun getDue(now: Long = Long.MAX_VALUE): List<PendingEntity>

    @Insert
    suspend fun insert(item: PendingEntity): Long

    @Update
    suspend fun update(item: PendingEntity)

    @Delete
    suspend fun delete(item: PendingEntity)

    @Query("SELECT COUNT(*) FROM pending")
    suspend fun count(): Int

    @Query("DELETE FROM pending WHERE created_at < :before")
    suspend fun deleteOlderThan(before: Long)

    @Query("DELETE FROM pending WHERE id NOT IN (SELECT id FROM pending ORDER BY created_at DESC LIMIT :keep)")
    suspend fun keepLatest(keep: Int)
}
