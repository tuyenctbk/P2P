package com.example.security

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedEnvelope(
    val ivBase64: String,
    val ciphertextBase64: String,
    val senderPubKeyBase64: String
)

/**
 * Provides real End-to-End Encryption for P2P Connect using:
 * - ECDH on NIST P-256 (secp256r1) for peer-to-peer shared secret agreement
 * - HKDF-SHA256 for domain-separated 256-bit session key derivation
 * - AES-256-GCM (96-bit random IV, 128-bit authentication tag) for messages and chunked file streams
 *
 * The local EC private key is wrapped with an Android Keystore AES-GCM key whenever supported.
 */
class P2PCryptoManager(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val secureRandom = SecureRandom()
    private val sessionKeyCache = ConcurrentHashMap<String, SecretKey>()

    private val localKeyPair: KeyPair = loadOrGenerateIdentityKeyPair()

    val myPublicKeyBase64: String = encodePublicKey(localKeyPair.public)
    val myShortFingerprint: String = computeKeyFingerprintShort(myPublicKeyBase64)

    fun isValidPublicKey(publicKeyBase64: String): Boolean {
        if (publicKeyBase64.isBlank()) return false
        return decodePublicKey(publicKeyBase64) != null
    }

    /**
     * Computes a deterministic symmetric Safety Number from both peers' EC public keys.
     * Both devices compute the exact same fingerprint regardless of who initiated the session.
     */
    fun computeSafetyNumber(peerPublicKeyBase64: String): String {
        if (peerPublicKeyBase64.isBlank()) return ""
        val pair = listOf(myPublicKeyBase64.trim(), peerPublicKeyBase64.trim()).sorted().joinToString("|")
        val digest = MessageDigest.getInstance("SHA-256").digest(pair.toByteArray(Charsets.UTF_8))
        return digest.take(16)
            .chunked(2)
            .joinToString(":") { bytes ->
                bytes.joinToString("") { "%02X".format(it) }
            }
    }

    fun computeKeyFingerprintShort(publicKeyBase64: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(publicKeyBase64.toByteArray(Charsets.UTF_8))
        return digest.take(4).joinToString("") { "%02X".format(it) }
    }

    fun deriveSessionKey(peerPublicKeyBase64: String): SecretKey? {
        val trimmed = peerPublicKeyBase64.trim()
        if (trimmed.isEmpty()) return null
        sessionKeyCache[trimmed]?.let { return it }

        return try {
            val peerPub = decodePublicKey(trimmed) ?: return null
            val keyAgreement = KeyAgreement.getInstance("ECDH")
            keyAgreement.init(localKeyPair.private)
            keyAgreement.doPhase(peerPub, true)
            val sharedSecret = keyAgreement.generateSecret()

            // Symmetric salt derived from sorted public keys binds both identities into HKDF
            val saltInput = listOf(myPublicKeyBase64, trimmed).sorted().joinToString("|").toByteArray(Charsets.UTF_8)
            val salt = MessageDigest.getInstance("SHA-256").digest(saltInput)
            val aesKeyBytes = hkdfSha256(
                ikm = sharedSecret,
                salt = salt,
                info = HKDF_INFO.toByteArray(Charsets.UTF_8),
                length = 32
            )
            SecretKeySpec(aesKeyBytes, "AES").also {
                sessionKeyCache[trimmed] = it
            }
        } catch (e: Exception) {
            Log.e(TAG, "ECDH session key derivation failed", e)
            null
        }
    }

    fun encryptText(plaintext: String, peerPublicKeyBase64: String): EncryptedEnvelope? {
        val sessionKey = deriveSessionKey(peerPublicKeyBase64) ?: return null
        return try {
            val iv = ByteArray(GCM_IV_LENGTH).also { secureRandom.nextBytes(it) }
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, sessionKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(HKDF_INFO.toByteArray(Charsets.UTF_8))
            val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            EncryptedEnvelope(
                ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP),
                ciphertextBase64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP),
                senderPubKeyBase64 = myPublicKeyBase64
            )
        } catch (e: Exception) {
            Log.e(TAG, "AES-GCM encryption failed", e)
            null
        }
    }

    fun decryptText(ivBase64: String, ciphertextBase64: String, senderPublicKeyBase64: String): String? {
        val sessionKey = deriveSessionKey(senderPublicKeyBase64) ?: return null
        return try {
            val iv = Base64.decode(ivBase64, Base64.DEFAULT)
            val ciphertext = Base64.decode(ciphertextBase64, Base64.DEFAULT)
            if (iv.size != GCM_IV_LENGTH) return null
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, sessionKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(HKDF_INFO.toByteArray(Charsets.UTF_8))
            val plain = cipher.doFinal(ciphertext)
            String(plain, Charsets.UTF_8)
        } catch (e: Exception) {
            Log.e(TAG, "AES-GCM decryption/authentication failed", e)
            null
        }
    }

    fun generateRandomBaseIv(): ByteArray = ByteArray(GCM_IV_LENGTH).also { secureRandom.nextBytes(it) }

    /**
     * Encrypts a single stream chunk using AES-256-GCM with a unique nonce derived from (baseIv XOR chunkIndex)
     * and AAD binding chunkIndex so chunks cannot be reordered or replayed.
     */
    fun encryptStreamChunk(
        plainBuffer: ByteArray,
        length: Int,
        sessionKey: SecretKey,
        baseIv: ByteArray,
        chunkIndex: Long
    ): ByteArray {
        val chunkIv = deriveChunkIv(baseIv, chunkIndex)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, sessionKey, GCMParameterSpec(GCM_TAG_BITS, chunkIv))
        cipher.updateAAD(ByteBuffer.allocate(8).putLong(chunkIndex).array())
        return cipher.doFinal(plainBuffer, 0, length)
    }

    fun decryptStreamChunk(
        encryptedBytes: ByteArray,
        sessionKey: SecretKey,
        baseIv: ByteArray,
        chunkIndex: Long
    ): ByteArray {
        val chunkIv = deriveChunkIv(baseIv, chunkIndex)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, sessionKey, GCMParameterSpec(GCM_TAG_BITS, chunkIv))
        cipher.updateAAD(ByteBuffer.allocate(8).putLong(chunkIndex).array())
        return cipher.doFinal(encryptedBytes)
    }

    private fun deriveChunkIv(baseIv: ByteArray, chunkIndex: Long): ByteArray {
        val iv = baseIv.copyOf(GCM_IV_LENGTH)
        val counter = ByteBuffer.allocate(8).putLong(chunkIndex).array()
        for (i in 0 until 8) {
            iv[GCM_IV_LENGTH - 8 + i] = (iv[GCM_IV_LENGTH - 8 + i].toInt() xor counter[i].toInt()).toByte()
        }
        return iv
    }

    private fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)

        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        val okm = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter: Byte = 1
        while (offset < length) {
            mac.reset()
            mac.update(t)
            mac.update(info)
            mac.update(counter)
            t = mac.doFinal()
            val toCopy = minOf(t.size, length - offset)
            System.arraycopy(t, 0, okm, offset, toCopy)
            offset += toCopy
            counter++
        }
        return okm
    }

    private fun loadOrGenerateIdentityKeyPair(): KeyPair {
        val savedPub = prefs.getString(KEY_PUB, null)
        val savedPrivWrapped = prefs.getString(KEY_PRIV_WRAPPED, null)
        val savedPrivIv = prefs.getString(KEY_PRIV_IV, null)
        val savedPrivLegacy = prefs.getString(KEY_PRIV_FALLBACK, null)

        if (!savedPub.isNullOrBlank()) {
            try {
                val pubKey = decodePublicKey(savedPub)
                val privBytes = when {
                    !savedPrivWrapped.isNullOrBlank() && !savedPrivIv.isNullOrBlank() ->
                        unwrapPrivateKeyWithKeystore(savedPrivWrapped, savedPrivIv)
                    !savedPrivLegacy.isNullOrBlank() ->
                        Base64.decode(savedPrivLegacy, Base64.DEFAULT)
                    else -> null
                }
                if (pubKey != null && privBytes != null) {
                    val keyFactory = KeyFactory.getInstance("EC")
                    val privKey = keyFactory.generatePrivate(PKCS8EncodedKeySpec(privBytes))
                    return KeyPair(pubKey, privKey)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Stored EC identity keypair could not be restored; regenerating", e)
            }
        }

        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"), secureRandom)
        val newPair = generator.generateKeyPair()
        persistIdentityKeyPair(newPair)
        return newPair
    }

    private fun persistIdentityKeyPair(pair: KeyPair) {
        val pubB64 = encodePublicKey(pair.public)
        val privBytes = pair.private.encoded
        val editor = prefs.edit().putString(KEY_PUB, pubB64)

        val wrapped = wrapPrivateKeyWithKeystore(privBytes)
        if (wrapped != null) {
            editor
                .putString(KEY_PRIV_WRAPPED, wrapped.first)
                .putString(KEY_PRIV_IV, wrapped.second)
                .remove(KEY_PRIV_FALLBACK)
        } else {
            // Fallback for environments without AndroidKeyStore support (e.g., JVM unit tests)
            editor.putString(KEY_PRIV_FALLBACK, Base64.encodeToString(privBytes, Base64.NO_WRAP))
        }
        editor.apply()
    }

    private fun getOrCreateKeystoreWrappingKey(): SecretKey? {
        return try {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            (ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey) ?: run {
                val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
                val spec = KeyGenParameterSpec.Builder(
                    KEYSTORE_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
                keyGen.init(spec)
                keyGen.generateKey()
            }
        } catch (e: Exception) {
            Log.w(TAG, "AndroidKeyStore unavailable, falling back to private app storage", e)
            null
        }
    }

    private fun wrapPrivateKeyWithKeystore(privBytes: ByteArray): Pair<String, String>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        return try {
            val masterKey = getOrCreateKeystoreWrappingKey() ?: return null
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, masterKey)
            val encrypted = cipher.doFinal(privBytes)
            Pair(
                Base64.encodeToString(encrypted, Base64.NO_WRAP),
                Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
            )
        } catch (e: Exception) {
            Log.w(TAG, "Keystore wrap failed", e)
            null
        }
    }

    private fun unwrapPrivateKeyWithKeystore(wrappedB64: String, ivB64: String): ByteArray? {
        return try {
            val masterKey = getOrCreateKeystoreWrappingKey() ?: return null
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            val iv = Base64.decode(ivB64, Base64.DEFAULT)
            cipher.init(Cipher.DECRYPT_MODE, masterKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(Base64.decode(wrappedB64, Base64.DEFAULT))
        } catch (e: Exception) {
            Log.w(TAG, "Keystore unwrap failed", e)
            null
        }
    }

    private fun encodePublicKey(publicKey: PublicKey): String {
        return Base64.encodeToString(publicKey.encoded, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun decodePublicKey(base64Key: String): PublicKey? {
        return try {
            val bytes = Base64.decode(base64Key, Base64.URL_SAFE or Base64.NO_WRAP)
            val keyFactory = KeyFactory.getInstance("EC")
            keyFactory.generatePublic(X509EncodedKeySpec(bytes))
        } catch (_: Exception) {
            try {
                val bytes = Base64.decode(base64Key, Base64.DEFAULT)
                val keyFactory = KeyFactory.getInstance("EC")
                keyFactory.generatePublic(X509EncodedKeySpec(bytes))
            } catch (e: Exception) {
                Log.w(TAG, "Invalid peer public key format", e)
                null
            }
        }
    }

    companion object {
        private const val TAG = "P2PCryptoManager"
        private const val PREFS_NAME = "p2p_e2ee_identity"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "p2p_connect_identity_wrap_key_v1"
        private const val KEY_PUB = "ec_public_key_b64"
        private const val KEY_PRIV_WRAPPED = "ec_private_key_wrapped"
        private const val KEY_PRIV_IV = "ec_private_key_iv"
        private const val KEY_PRIV_FALLBACK = "ec_private_key_fallback"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val HKDF_INFO = "P2PConnect-E2EE-v1"
        private const val GCM_IV_LENGTH = 12
        private const val GCM_TAG_BITS = 128
    }
}
