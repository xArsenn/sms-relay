package com.github.xarsenn.smsrelay.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import com.github.xarsenn.smsrelay.ui.I18n

/** 使用 Android Keystore 中的 AES-256-GCM 密钥加密通道配置（密码、机器人密钥等）。 */
class SecretBox {
    class DecryptException(message: String) : GeneralSecurityException(message)

    private val alias = "sms_relay_config_key"

    private fun key(): SecretKey = runCatching {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return@runCatching it }
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(spec)
        generator.generateKey()
    }.getOrElse { throw DecryptException(I18n.t("本机加密密钥不可用：${it.message}", "Device encryption key unavailable: ${it.message}")) }

    fun encrypt(plain: String): String {
        if (plain.isEmpty() || plain.startsWith(PREFIX)) return plain
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val payload = cipher.iv + cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8))
        return PREFIX + Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    /** 兼容旧版本未加密的明文配置；密钥失效时抛出 DecryptException 而非让应用崩溃。 */
    fun decrypt(stored: String): String {
        if (!stored.startsWith(PREFIX)) return stored
        val raw = runCatching {
            Base64.decode(stored.substring(PREFIX.length), Base64.NO_WRAP)
        }.getOrElse { throw DecryptException(I18n.t("通道配置编码损坏", "Channel config encoding is corrupt")) }
        if (raw.size <= GCM_IV_LENGTH) throw DecryptException(I18n.t("通道配置数据不完整", "Channel config data is incomplete"))
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                key(),
                GCMParameterSpec(GCM_TAG_BITS, raw, 0, GCM_IV_LENGTH)
            )
            String(
                cipher.doFinal(raw, GCM_IV_LENGTH, raw.size - GCM_IV_LENGTH),
                StandardCharsets.UTF_8
            )
        } catch (e: GeneralSecurityException) {
            throw DecryptException(I18n.t("本机加密密钥已变化，无法读取该通道密钥，请重新编辑并保存",
            "Device key changed; this channel secret cannot be read. Edit and save it again."))
        }
    }

    companion object {
        private const val PREFIX = "ENC:"
        private const val GCM_IV_LENGTH = 12
        private const val GCM_TAG_BITS = 128
    }
}
