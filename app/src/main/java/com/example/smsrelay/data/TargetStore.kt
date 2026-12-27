package com.example.smsrelay.data

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 业务层唯一通道存取入口：写库前加密 configJson，读出时解密。 */
class TargetStore(context: Context) {
    private val db = SmsRelayDatabase.get(context)
    private val box = SecretBox()

    fun observeAll(): Flow<List<TargetEntity>> =
        db.targetDao().observeAll().map { list -> list.map { decrypt(it) } }

    suspend fun getById(id: Long): TargetEntity? =
        db.targetDao().getById(id)?.let { decrypt(it) }

    suspend fun upsert(target: TargetEntity): Long =
        db.targetDao().upsert(encrypt(target))

    suspend fun delete(target: TargetEntity) =
        db.targetDao().delete(target)

    private fun encrypt(target: TargetEntity): TargetEntity =
        target.copy(configJson = box.encrypt(target.configJson))

    private fun decrypt(target: TargetEntity): TargetEntity =
        target.copy(configJson = box.decrypt(target.configJson))
}
