package com.ruhxmind.app.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Versioned, authenticated local encryption primitive for sensitive app payloads.
 *
 * The AES key is generated and retained by Android Keystore and is not exportable.
 * This protects data encrypted on this installation; it is NOT by itself a
 * multi-device end-to-end encryption protocol or a recovery mechanism.
 */
class LocalVaultCrypto(
    private val alias: String = DEFAULT_ALIAS
) {
    data class Envelope(
        val version: Int,
        val algorithm: String,
        val nonce: String,
        val ciphertext: String
    ) {
        fun toJson(): String = JSONObject()
            .put("version", version)
            .put("algorithm", algorithm)
            .put("nonce", nonce)
            .put("ciphertext", ciphertext)
            .toString()

        companion object {
            fun fromJson(json: String): Envelope {
                val value = JSONObject(json)
                return Envelope(
                    version = value.getInt("version"),
                    algorithm = value.getString("algorithm"),
                    nonce = value.getString("nonce"),
                    ciphertext = value.getString("ciphertext")
                )
            }
        }
    }

    fun encrypt(plaintext: ByteArray, associatedData: ByteArray): Envelope {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        cipher.updateAAD(associatedData)
        val ciphertext = cipher.doFinal(plaintext)
        return Envelope(
            version = FORMAT_VERSION,
            algorithm = ALGORITHM,
            nonce = Base64.encodeToString(cipher.iv, Base64.NO_WRAP),
            ciphertext = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        )
    }

    fun decrypt(envelope: Envelope, associatedData: ByteArray): ByteArray {
        require(envelope.version == FORMAT_VERSION) { "Unsupported encrypted payload version." }
        require(envelope.algorithm == ALGORITHM) { "Unsupported encryption algorithm." }
        val nonce = Base64.decode(envelope.nonce, Base64.NO_WRAP)
        require(nonce.size == GCM_NONCE_BYTES) { "Invalid AES-GCM nonce." }
        val ciphertext = Base64.decode(envelope.ciphertext, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, nonce))
        cipher.updateAAD(associatedData)
        return cipher.doFinal(ciphertext)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    companion object {
        private const val DEFAULT_ALIAS = "thieftether_local_vault_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val ALGORITHM = "AES-256-GCM"
        private const val FORMAT_VERSION = 1
        private const val GCM_NONCE_BYTES = 12
        private const val GCM_TAG_BITS = 128
    }
}
