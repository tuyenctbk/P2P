package com.example.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore wrapper for an optional user-supplied BYOK Gemini API key.
 * Keys are encrypted with AES-256-GCM inside MODE_PRIVATE preferences and are never logged.
 */
class ByokKeyStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val TAG = "ByokKeyStore"
        private const val PREFS_NAME = "p2p_byok_keystore_prefs"
        private const val KEY_ALIAS = "p2p_byok_aes_gcm_key_v1"
        private const val PREF_CIPHERTEXT = "byok_enc_blob"
        private const val PREF_IV = "byok_enc_iv"
        private const val PREF_ENABLED = "byok_enabled"
    }

    fun isByokConfigured(): Boolean {
        return prefs.getBoolean(PREF_ENABLED, false) && !prefs.getString(PREF_CIPHERTEXT, null).isNullOrBlank()
    }

    fun getMaskedKeyHint(): String {
        val raw = getDecryptedApiKey() ?: return ""
        return if (raw.length > 8) {
            "${raw.take(4)}••••••••${raw.takeLast(4)}"
        } else {
            "••••••••"
        }
    }

    fun saveApiKey(rawKey: String): Boolean {
        val cleaned = rawKey.trim()
        if (cleaned.length < 16) return false
        return try {
            val secretKey = getOrCreateKeystoreSecretKey()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val encrypted = cipher.doFinal(cleaned.toByteArray(StandardCharsets.UTF_8))
            prefs.edit()
                .putString(PREF_CIPHERTEXT, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .putString(PREF_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                .putBoolean(PREF_ENABLED, true)
                .apply()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to encrypt BYOK key in Keystore", e)
            false
        }
    }

    fun getDecryptedApiKey(): String? {
        if (!prefs.getBoolean(PREF_ENABLED, false)) return null
        val blobB64 = prefs.getString(PREF_CIPHERTEXT, null) ?: return null
        val ivB64 = prefs.getString(PREF_IV, null) ?: return null
        return try {
            val secretKey = getOrCreateKeystoreSecretKey()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            val decrypted = cipher.doFinal(Base64.decode(blobB64, Base64.NO_WRAP))
            String(decrypted, StandardCharsets.UTF_8).trim().ifBlank { null }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to decrypt stored BYOK key; clearing corrupt entry", e)
            clearApiKey()
            null
        }
    }

    fun clearApiKey() {
        prefs.edit()
            .remove(PREF_CIPHERTEXT)
            .remove(PREF_IV)
            .putBoolean(PREF_ENABLED, false)
            .apply()
    }

    private fun getOrCreateKeystoreSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }
}
