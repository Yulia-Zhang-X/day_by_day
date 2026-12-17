package com.growtharchive.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface AiKeyStore {
    fun getApiKey(): String
    fun saveApiKey(key: String)
    fun clearApiKey()
}

class SecureAiKeyStore(context: Context) : AiKeyStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun getApiKey(): String {
        val encoded = prefs.getString(KEY_CIPHERTEXT, null) ?: return ""
        val ivEncoded = prefs.getString(KEY_IV, null) ?: return ""
        return runCatching {
            val key = getOrCreateKey() ?: return@runCatching ""
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val spec = GCMParameterSpec(128, Base64.decode(ivEncoded, Base64.NO_WRAP))
            cipher.init(Cipher.DECRYPT_MODE, key, spec)
            val plain = cipher.doFinal(Base64.decode(encoded, Base64.NO_WRAP))
            String(plain, Charsets.UTF_8).trim()
        }.getOrDefault("")
    }

    override fun saveApiKey(key: String) {
        val clean = key.trim()
        if (clean.isEmpty()) {
            clearApiKey()
            return
        }
        val secretKey = getOrCreateKey() ?: throw IllegalStateException("系统密钥库不可用，无法安全保存 API Key")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val encrypted = cipher.doFinal(clean.toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString(KEY_CIPHERTEXT, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .apply()
    }

    override fun clearApiKey() {
        prefs.edit().remove(KEY_CIPHERTEXT).remove(KEY_IV).apply()
    }

    private fun getOrCreateKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey) ?: run {
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            gen.init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            gen.generateKey()
        }
    }.getOrNull()

    companion object {
        private const val PREFS_NAME = "daybyday_ai_secure"
        private const val KEY_CIPHERTEXT = "ds_key_ct"
        private const val KEY_IV = "ds_key_iv"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "daybyday_deepseek_aes_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
