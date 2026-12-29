package com.github.xarsenn.smsrelay.data

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import com.github.xarsenn.smsrelay.ui.I18n

/** 业务层唯一通道存取入口：写库前加密 configJson，读出时解密；密钥失效时降级不崩溃。 */
class TargetStore(context: Context) {
    private val db = SmsRelayDatabase.get(context)
    private val box = SecretBox()
    private val _decryptError = MutableStateFlow(false)
    val decryptError: StateFlow<Boolean> = _decryptError.asStateFlow()

    fun observeAll(): Flow<List<TargetEntity>> =
        db.targetDao().observeAll().map { list -> list.map { safeDecrypt(it) } }

    suspend fun getById(id: Long): TargetEntity? =
        db.targetDao().getById(id)?.let { safeDecrypt(it) }

    suspend fun upsert(target: TargetEntity): Long {
        val id = db.targetDao().upsert(encrypt(target))
        _decryptError.value = false
        return id
    }

    suspend fun delete(target: TargetEntity) =
        db.targetDao().delete(target)

    private fun encrypt(target: TargetEntity): TargetEntity =
        target.copy(configJson = box.encrypt(target.configJson))

    private fun safeDecrypt(target: TargetEntity): TargetEntity = try {
        target.copy(configJson = box.decrypt(target.configJson))
    } catch (e: Exception) {
        _decryptError.value = true
        target.copy(
            name = I18n.t("${target.name}（密钥失效，请重新编辑）", "${target.name} (key invalid; edit again)"),
            configJson = "{}"
        )
    }
}
